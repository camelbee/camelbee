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

import org.apache.camel.CamelContext;
import org.camelbee.debugger.service.MessageService;

/**
 * Immutable holder of CamelBee configuration flags for the standalone runtime.
 *
 * <p>Replaces the per-framework config injection (Spring {@code @Value} / MicroProfile
 * {@code @ConfigProperty}) with values resolved from Camel's PropertiesComponent, so the
 * same {@code camelbee.*} keys work via application.properties, system properties, env, etc.
 */
public final class CamelBeeConfig {

  private final boolean contextEnabled;
  private final boolean tracerEnabled;
  private final boolean loggingEnabled;
  private final boolean notifierEnabled;
  private final boolean routeConfigurerEnabled;
  private final boolean metricsEnabled;
  private final long tracerMaxIdleTime;
  private final long tracerMaxMessagesCount;
  private final String tracerMaxTotalSize;
  private final boolean maskingEnabled;
  private final String maskedKeys;
  private final boolean tracerBodyEnabled;
  private final int tracerMaxBodyLength;
  private final boolean authEnabled;
  private final String authUsername;
  private final String authPassword;
  private final long authSessionTimeout;
  private final String corsAllowedOrigin;
  private final boolean mcpEnabled;
  private final String mcpToken;
  private final boolean mcpTriggerEnabled;
  private final boolean codeEnabled;
  private final boolean voiceEnabled;
  private final boolean uiEnabled;

  @SuppressWarnings("java:S107")
  private CamelBeeConfig(boolean contextEnabled, boolean tracerEnabled, boolean loggingEnabled,
      boolean notifierEnabled, boolean routeConfigurerEnabled, boolean metricsEnabled,
      long tracerMaxIdleTime, long tracerMaxMessagesCount, String tracerMaxTotalSize,
      boolean maskingEnabled, String maskedKeys, boolean tracerBodyEnabled,
      int tracerMaxBodyLength,
      boolean authEnabled, String authUsername, String authPassword, long authSessionTimeout,
      String corsAllowedOrigin, boolean mcpEnabled, String mcpToken, boolean mcpTriggerEnabled,
      boolean codeEnabled, boolean voiceEnabled, boolean uiEnabled) {
    this.contextEnabled = contextEnabled;
    this.tracerEnabled = tracerEnabled;
    this.loggingEnabled = loggingEnabled;
    this.notifierEnabled = notifierEnabled;
    this.routeConfigurerEnabled = routeConfigurerEnabled;
    this.metricsEnabled = metricsEnabled;
    this.tracerMaxIdleTime = tracerMaxIdleTime;
    this.tracerMaxMessagesCount = tracerMaxMessagesCount;
    this.tracerMaxTotalSize = tracerMaxTotalSize;
    this.maskingEnabled = maskingEnabled;
    this.maskedKeys = maskedKeys;
    this.tracerBodyEnabled = tracerBodyEnabled;
    this.tracerMaxBodyLength = tracerMaxBodyLength;
    this.authEnabled = authEnabled;
    this.authUsername = authUsername;
    this.authPassword = authPassword;
    this.authSessionTimeout = authSessionTimeout;
    this.corsAllowedOrigin = corsAllowedOrigin;
    this.mcpEnabled = mcpEnabled;
    this.mcpToken = mcpToken;
    this.mcpTriggerEnabled = mcpTriggerEnabled;
    this.codeEnabled = codeEnabled;
    this.voiceEnabled = voiceEnabled;
    this.uiEnabled = uiEnabled;
  }

  /**
   * Builds the configuration from the given CamelContext's resolved properties, applying the
   * same defaults as the Quarkus/Spring Boot cores: everything that exposes the debug surface
   * (topology, tracing) fails closed - off unless explicitly turned on - so an application that
   * forgets to set {@code camelbee.*} in a given environment doesn't silently expose it there.
   *
   * @param camelContext the CamelContext whose PropertiesComponent supplies the values.
   * @return the resolved configuration.
   */
  public static CamelBeeConfig from(CamelContext camelContext) {
    return new CamelBeeConfig(
        resolveBoolean(camelContext, "camelbee.context-enabled", false),
        resolveBoolean(camelContext, "camelbee.tracer-enabled", false),
        resolveBoolean(camelContext, "camelbee.logging-enabled", false),
        resolveBoolean(camelContext, "camelbee.notifier-enabled", true),
        resolveBoolean(camelContext, "camelbee.route-configurer-enabled", true),
        resolveBoolean(camelContext, "camelbee.metrics-enabled", true),
        resolveLong(camelContext, "camelbee.tracer-max-idle-time", 300000L),
        resolveLong(camelContext, "camelbee.tracer-max-messages-count", 1000L),
        resolveString(camelContext, "camelbee.tracer-max-total-size", MessageService.DEFAULT_MAX_TOTAL_SIZE),
        /*
         Masking defaults to ON, unlike every other switch here. The rest fail closed by staying
         off; this one fails closed by staying on - forgetting to configure it must not be the
         thing that leaks a password into a traced body.
         */
        resolveBoolean(camelContext, "camelbee.masking-enabled", true),
        resolveString(camelContext, "camelbee.masked-keys", null),
        resolveBoolean(camelContext, "camelbee.tracer-body-enabled", true),
        resolveInt(camelContext, "camelbee.tracer-max-body-length", 100000),
        /*
         Authentication defaults ON. With no password configured, AuthService generates one and logs
         it - deliberately not a fixed default, which would be a published credential and therefore
         no protection at all.
         */
        resolveBoolean(camelContext, "camelbee.auth-enabled", true),
        resolveString(camelContext, "camelbee.username", "camelbee"),
        resolveString(camelContext, "camelbee.password", null),
        resolveLong(camelContext, "camelbee.session-timeout", 120000L),
        // Empty by default: CORS stays closed unless the UI dev server needs it.
        resolveString(camelContext, "camelbee.cors-allowed-origin", null),
        // AI agents connect only when somebody switches this on.
        resolveBoolean(camelContext, "camelbee.mcp.enabled", false),
        resolveString(camelContext, "camelbee.mcp.token", null),
        resolveBoolean(camelContext, "camelbee.mcp.trigger-enabled", false),
        resolveBoolean(camelContext, "camelbee.code-enabled", false),
        // Only offers it: each user still has to switch it on in the browser.
        resolveBoolean(camelContext, "camelbee.voice-enabled", true),
        resolveBoolean(camelContext, "camelbee.ui-enabled", true));
  }

  private static String resolveString(CamelContext camelContext, String key, String defaultValue) {
    return camelContext.getPropertiesComponent().resolveProperty(key).orElse(defaultValue);
  }

  private static boolean resolveBoolean(CamelContext camelContext, String key, boolean defaultValue) {
    return camelContext.getPropertiesComponent().resolveProperty(key)
        .map(Boolean::parseBoolean).orElse(defaultValue);
  }

  private static int resolveInt(CamelContext camelContext, String key, int defaultValue) {
    return camelContext.getPropertiesComponent().resolveProperty(key)
        .map(Integer::parseInt).orElse(defaultValue);
  }

  private static long resolveLong(CamelContext camelContext, String key, long defaultValue) {
    return camelContext.getPropertiesComponent().resolveProperty(key)
        .map(Long::parseLong).orElse(defaultValue);
  }

  public boolean isContextEnabled() {
    return contextEnabled;
  }

  public boolean isTracerEnabled() {
    return tracerEnabled;
  }

  public boolean isLoggingEnabled() {
    return loggingEnabled;
  }

  public boolean isNotifierEnabled() {
    return notifierEnabled;
  }

  public boolean isRouteConfigurerEnabled() {
    return routeConfigurerEnabled;
  }

  public boolean isMetricsEnabled() {
    return metricsEnabled;
  }

  public long getTracerMaxIdleTime() {
    return tracerMaxIdleTime;
  }

  public long getTracerMaxMessagesCount() {
    return tracerMaxMessagesCount;
  }

  public boolean isMaskingEnabled() {
    return maskingEnabled;
  }

  /** Comma-separated key list, or null to use {@code Masker.DEFAULT_KEYS}. */
  public String getMaskedKeys() {
    return maskedKeys;
  }

  public boolean isTracerBodyEnabled() {
    return tracerBodyEnabled;
  }

  /** Most memory for all traced messages together, such as {@code 50MB}; 0 means no limit. */
  public String getTracerMaxTotalSize() {
    return tracerMaxTotalSize;
  }

  /** Longest body text kept per traced message, in characters; zero or less means no cap. */
  public int getTracerMaxBodyLength() {
    return tracerMaxBodyLength;
  }

  /** Whether the UI and agents may see the code and settings of routes. */
  public boolean isCodeEnabled() {
    return codeEnabled;
  }

  /** Whether the chat of the UI offers the microphone and reading aloud. */
  public boolean isVoiceEnabled() {
    return voiceEnabled;
  }

  /** Whether the screens are served; the REST API does not depend on it. */
  public boolean isUiEnabled() {
    return uiEnabled;
  }

  public boolean isMcpEnabled() {
    return mcpEnabled;
  }

  /** The token an AI agent has to send; null means "generate one and log it". */
  public String getMcpToken() {
    return mcpToken;
  }

  /** Whether an AI agent may send messages to routes. */
  public boolean isMcpTriggerEnabled() {
    return mcpTriggerEnabled;
  }

  public boolean isAuthEnabled() {
    return authEnabled;
  }

  public String getAuthUsername() {
    return authUsername;
  }

  public String getAuthPassword() {
    return authPassword;
  }

  public long getAuthSessionTimeout() {
    return authSessionTimeout;
  }

  public String getCorsAllowedOrigin() {
    return corsAllowedOrigin;
  }
}
