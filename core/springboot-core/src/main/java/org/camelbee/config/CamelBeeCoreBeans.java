/*
 * Copyright 2023 Rahmi Ege Karaosmanoglu
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.camelbee.config;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.apache.camel.CamelContext;
import org.camelbee.debugger.service.MessageService;
import org.camelbee.debugger.service.RouteContextService;
import org.camelbee.logging.LoggingService;
import org.camelbee.mcp.DebuggerAccess;
import org.camelbee.mcp.McpServer;
import org.camelbee.mcp.RouteCode;
import org.camelbee.mcp.UiLink;
import org.camelbee.recorder.EventRecorder;
import org.camelbee.security.AuthService;
import org.camelbee.tracers.ExchangeCompletedEventTracer;
import org.camelbee.tracers.ExchangeCreatedEventTracer;
import org.camelbee.tracers.ExchangeSendingEventTracer;
import org.camelbee.tracers.ExchangeSentEventTracer;
import org.camelbee.tracers.TracerService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;

/**
 * Makes the framework-neutral engine in {@code camelbee-core} available as Spring beans.
 *
 * <p>The engine classes carry no Spring annotations, so that one implementation can serve Quarkus,
 * Spring Boot and plain {@code camel-main}. That means the DI graph has to be declared somewhere,
 * and this is the Spring Boot half of it: configuration is read here and passed to plain
 * constructors.
 *
 * <p>Defaults are repeated here rather than left to the constructors deliberately - they are part of
 * the published configuration contract and must stay identical across the three runtimes. The
 * matching Quarkus class declares the same values.
 *
 * <p><b>This class must stay component-scannable.</b> The documented setup is
 * {@code @ComponentScan(basePackages = {"org.camelbee", ...})}, and before the extraction the engine
 * classes carried their own stereotypes and were picked up by exactly that scan. They no longer do,
 * so this class is what the scan has to find instead - were it invisible, every existing Spring Boot
 * application would start failing to autowire {@code TracerService}.
 *
 * <p>{@link CamelBeeTracingConfiguration} imports it for the other case: a sliced route test that
 * lists its configuration classes explicitly and never scans at all.
 * {@code CamelBeeTracingConfigurationTest} guards both halves.
 */
@Configuration
public class CamelBeeCoreBeans {

  @Bean
  LoggingService loggingService() {
    return new LoggingService();
  }

  @Bean
  MessageService messageService(
      @Value("${camelbee.tracer-max-messages-count:1000}") long maxTracedMessageCount,
      @Value("${camelbee.tracer-max-total-size:" + MessageService.DEFAULT_MAX_TOTAL_SIZE + "}") String maxTotalSize) {
    return new MessageService(maxTracedMessageCount, maxTotalSize);
  }

  /**
   * Builds the topology service.
   *
   * <p>Placeholder resolution goes through Spring's {@code Environment}, which is what this core
   * used before the engine was extracted - deliberately preserved rather than switched to Camel's
   * own {@code PropertiesComponent}, so the extraction changes no behaviour.
   *
   * @param camelContext the context whose routes are published.
   * @param environment  the Spring environment.
   * @return the topology service.
   */
  @Bean
  RouteContextService routeContextService(CamelContext camelContext, Environment environment) {
    return new RouteContextService(camelContext,
        key -> Optional.ofNullable(environment.getProperty(key)));
  }

  @Bean
  ExchangeCreatedEventTracer exchangeCreatedEventTracer() {
    return new ExchangeCreatedEventTracer();
  }

  @Bean
  ExchangeSendingEventTracer exchangeSendingEventTracer(MessageService messageService,
      RouteContextService routeContextService) {
    return new ExchangeSendingEventTracer(messageService, routeContextService);
  }

  @Bean
  ExchangeSentEventTracer exchangeSentEventTracer() {
    return new ExchangeSentEventTracer();
  }

  @Bean
  ExchangeCompletedEventTracer exchangeCompletedEventTracer() {
    return new ExchangeCompletedEventTracer();
  }

  /**
   * Builds the tracer service.
   *
   * @param loggingEnabled  whether traced messages are written to the application log.
   * @param tracerEnabled   whether tracing may be armed at all.
   * @param tracerIdleTime  how long tracing stays armed without UI activity, in milliseconds.
   * @param createdTracer   the created-event tracer.
   * @param sendingTracer   the sending-event tracer.
   * @param sentTracer      the sent-event tracer.
   * @param completedTracer the completed-event tracer.
   * @param messageService  the message store.
   * @param loggingService  the structured logger.
   * @param camelContext    the application.
   * @param routes          its routes.
   * @param environment     the settings of the application.
   * @return the tracer service.
   */
  @Bean
  @SuppressWarnings("java:S107")
  TracerService tracerService(
      @Value("${camelbee.logging-enabled:false}") boolean loggingEnabled,
      @Value("${camelbee.tracer-enabled:false}") boolean tracerEnabled,
      @Value("${camelbee.tracer-max-idle-time:300000}") long tracerIdleTime,
      ExchangeCreatedEventTracer createdTracer,
      ExchangeSendingEventTracer sendingTracer,
      ExchangeSentEventTracer sentTracer,
      ExchangeCompletedEventTracer completedTracer,
      MessageService messageService,
      LoggingService loggingService,
      CamelContext camelContext,
      RouteContextService routes,
      Environment environment) {
    final TracerService tracerService = new TracerService(loggingEnabled, tracerEnabled, tracerIdleTime, createdTracer,
        sendingTracer, sentTracer, completedTracer, messageService, loggingService);
    tracerService.setRecorder(EventRecorder.create(key -> Optional.ofNullable(environment.getProperty(key)), camelContext, routes, "SpringBoot - "
        + org.springframework.boot.SpringBootVersion.getVersion()));
    return tracerService;
  }

  /**
   * Builds the authentication gate.
   *
   * <p>Enabled by default. With no password configured, {@link AuthService} generates one and logs
   * it rather than falling back to a fixed default - a documented default credential protects
   * nobody while looking as though it does.
   *
   * @param enabled  whether the endpoints require a token.
   * @param username the login name.
   * @param password the password; empty means "generate one and log it".
   * @param timeout  the idle window in milliseconds.
   * @return the auth service.
   */
  @Bean
  AuthService authService(
      @Value("${camelbee.auth-enabled:true}") boolean enabled,
      @Value("${camelbee.username:camelbee}") String username,
      @Value("${camelbee.password:}") String password,
      @Value("${camelbee.session-timeout:120000}") long timeout) {
    return enabled ? new AuthService(true, username, password, timeout) : AuthService.disabled();
  }

  /**
   * Builds the connection between the UI and AI agents, which also shows the code of routes. Both
   * parts are off by default, and stay off without a login.
   *
   * @param mcpEnabled    whether agents may connect.
   * @param codeEnabled   whether the code and settings of routes may be shown.
   * @param voiceEnabled  whether the chat offers the microphone and reading aloud.
   * @param authEnabled   whether the UI has a login.
   * @param camelContext  the application.
   * @param routes        its routes.
   * @param tracerService the tracer.
   * @param environment   the settings of the application.
   * @return the link.
   */
  @Bean
  @SuppressWarnings("java:S107")
  UiLink uiLink(
      @Value("${camelbee.mcp.enabled:false}") boolean mcpEnabled,
      @Value("${camelbee.code-enabled:false}") boolean codeEnabled,
      @Value("${camelbee.voice-enabled:true}") boolean voiceEnabled,
      @Value("${camelbee.auth-enabled:true}") boolean authEnabled,
      CamelContext camelContext, RouteContextService routes, TracerService tracerService,
      ConfigurableEnvironment environment) {
    return UiLink.create(mcpEnabled, codeEnabled, voiceEnabled, authEnabled, new RouteCode(camelContext, routes,
        key -> Optional.ofNullable(environment.getProperty(key)), () -> propertyNames(environment)), tracerService);
  }

  private static Set<String> propertyNames(ConfigurableEnvironment environment) {
    final Set<String> names = new TreeSet<>();
    for (PropertySource<?> source : environment.getPropertySources()) {
      if (source instanceof EnumerablePropertySource<?> enumerable) {
        names.addAll(List.of(enumerable.getPropertyNames()));
      }
    }
    return names;
  }

  /**
   * Builds the MCP server that AI agents connect to. Off by default.
   *
   * @param enabled        whether agents may connect.
   * @param token          the token they have to send; empty means "generate one and log it".
   * @param canSend        whether they may send messages to routes.
   * @param camelContext   the application.
   * @param tracerService  the tracer.
   * @param messageService the recorded messages.
   * @param routes         the routes.
   * @param uiLink         the connection to the UI.
   * @return the MCP server.
   */
  @Bean
  McpServer mcpServer(
      @Value("${camelbee.mcp.enabled:false}") boolean enabled,
      @Value("${camelbee.mcp.token:}") String token,
      @Value("${camelbee.mcp.trigger-enabled:false}") boolean canSend,
      CamelContext camelContext, TracerService tracerService, MessageService messageService,
      RouteContextService routes, UiLink uiLink) {
    final String framework = "SpringBoot - " + org.springframework.boot.SpringBootVersion.getVersion();
    return McpServer.create(enabled, token, canSend,
        new DebuggerAccess(camelContext, framework, tracerService, messageService, routes, uiLink));
  }
}
