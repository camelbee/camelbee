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

package org.camelbee.security;

import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import org.camelbee.debugger.controller.ContextController;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Guards the CamelBee endpoints on Quarkus.
 *
 * <p><strong>A Vert.x filter rather than a JAX-RS one.</strong> The REST API is JAX-RS, but the UI is
 * static content under {@code META-INF/resources/camelbee} served by Quarkus itself - a
 * {@code ContainerRequestFilter} never sees it. Since the whole point is that unauthenticated
 * callers get nothing, the guard has to sit where both paths pass, which is the Vert.x layer.
 *
 * <p>Registered through the {@link Filters} CDI event, which needs no extension beyond
 * {@code quarkus-vertx-http} - already on the classpath transitively via RESTEasy.
 */
@ApplicationScoped
public class CamelBeeAuthFilter {

  /**
   * Runs before the handlers it protects; higher priority means earlier in Quarkus filters. Just
   * below the 300 of Quarkus' own CORS filter, which has to answer a browser's preflight request -
   * that never carries a token - and add its headers to a 401. It only acts when the application
   * turns on {@code quarkus.http.cors}.
   */
  private static final int PRIORITY = 290;

  @Inject
  AuthService authService;

  /** There only when the application was built with {@code camelbee.context-enabled=true}. */
  @Inject
  Instance<ContextController> endpoints;

  /** Can close at the start what was built in. True when missing: Camel K sets it for the build only. */
  @ConfigProperty(name = "camelbee.context-enabled", defaultValue = "true")
  boolean contextEnabled;

  @ConfigProperty(name = "camelbee.ui-enabled", defaultValue = "true")
  boolean uiEnabled;

  @ConfigProperty(name = "quarkus.http.root-path", defaultValue = "/")
  String rootPath;

  OpenPaths openPaths = OpenPaths.ALL;

  /**
   * Registers the guard.
   *
   * @param filters the Quarkus filter registry.
   */
  public void register(@Observes Filters filters) {
    // Creates the service now: deriving its key is slow, and the first request runs on the event loop.
    authService.isEnabled();
    openPaths = new OpenPaths(contextEnabled && endpoints.isResolvable(), uiEnabled);
    filters.register(this::filter, PRIORITY);
  }

  /**
   * Whether the request has to carry a token.
   *
   * <p>Anything that is not a plain path is treated as protected.
   */
  private static boolean needsToken(HttpServerRequest request) {
    final String target = request.uri();
    return target == null || !target.startsWith("/") || AuthPaths.isProtected(request.path());
  }

  void filter(RoutingContext ctx) {
    if (openPaths.isClosed(ctx.request().path(), rootPath)) {
      ctx.response().setStatusCode(404).end();
      return;
    }
    if (!authService.isEnabled() || !needsToken(ctx.request())) {
      ctx.next();
      return;
    }

    final String token = AuthPaths.bearerToken(ctx.request().getHeader(AuthPaths.AUTHORIZATION_HEADER));

    authService.verifyAndRefresh(token).ifPresentOrElse(
        refreshed -> {
          ctx.response().putHeader(AuthPaths.REFRESHED_TOKEN_HEADER, refreshed);
          ctx.next();
        },
        () -> ctx.response().setStatusCode(401)
            .putHeader("Content-Type", "application/json")
            .end("{\"error\":\"unauthorized\"}"));
  }
}
