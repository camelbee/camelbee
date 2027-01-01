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

import io.vertx.core.http.HttpServerRequest;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;
import java.util.Set;
import org.camelbee.debugger.controller.AuthController;
import org.camelbee.mcp.McpController;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Asks for a token at the endpoint itself, as a second check after {@link CamelBeeAuthFilter}.
 *
 * <p>Every controller of CamelBee is guarded, so a new one is by default. Not {@link AuthController},
 * where the token comes from, and {@link McpController}, where agents use a token of their own.
 */
@Provider
@Priority(Priorities.AUTHENTICATION)
public class CamelBeeEndpointGuard implements ContainerRequestFilter {

  private static final Set<String> GUARDED_PACKAGES = Set.of(AuthController.class.getPackageName(), McpController.class.getPackageName());

  @Inject
  AuthService authService;

  @Context
  ResourceInfo resourceInfo;

  @Context
  HttpServerRequest httpRequest;

  @ConfigProperty(name = "camelbee.context-enabled", defaultValue = "true")
  boolean contextEnabled = true;

  @Override
  public void filter(ContainerRequestContext request) {
    if (!contextEnabled && isCamelBee(resourceInfo.getResourceClass())) {
      request.abortWith(Response.status(Response.Status.NOT_FOUND).build());
      return;
    }
    if (!isGuarded(resourceInfo.getResourceClass())) {
      return;
    }
    if (!usesPlainPath(request)) {
      request.abortWith(Response.status(Response.Status.BAD_REQUEST).build());
      return;
    }
    if (!authService.isEnabled()) {
      return;
    }
    final String token = AuthPaths.bearerToken(request.getHeaderString(AuthPaths.AUTHORIZATION_HEADER));
    if (authService.verifyAndRefresh(token).isEmpty()) {
      request.abortWith(Response.status(Response.Status.UNAUTHORIZED)
          .type(MediaType.APPLICATION_JSON)
          .entity("{\"error\":\"unauthorized\"}")
          .build());
    }
  }

  /**
   * Whether the request used the endpoint's plain path. CamelBee's own clients always do, so
   * anything else is refused. Matrix parameters are refused too: no endpoint takes any.
   */
  private boolean usesPlainPath(ContainerRequestContext request) {
    final String seen = httpRequest.path();
    final String matched = request.getUriInfo().getRequestUri().getRawPath();
    return httpRequest.uri().startsWith("/") && seen.indexOf(';') < 0 && AuthPaths.isProtected(seen)
        && matched.endsWith(seen);
  }

  private static boolean isCamelBee(Class<?> resource) {
    return resource != null && GUARDED_PACKAGES.contains(resource.getPackageName());
  }

  private static boolean isGuarded(Class<?> resource) {
    return isCamelBee(resource)
        && !AuthController.class.isAssignableFrom(resource)
        && !McpController.class.isAssignableFrom(resource);
  }
}
