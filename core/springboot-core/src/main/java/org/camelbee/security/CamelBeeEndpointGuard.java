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

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.camelbee.debugger.controller.AuthController;
import org.camelbee.mcp.McpController;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.handler.MappedInterceptor;

/**
 * Asks for a token at the endpoint itself, as a second check after {@link CamelBeeAuthFilter}.
 *
 * <p>Every controller of CamelBee is guarded, so a new one is by default. Not {@link AuthController},
 * where the token comes from, and {@link McpController}, where agents use a token of their own.
 */
@Configuration
public class CamelBeeEndpointGuard {

  private static final Set<String> GUARDED_PACKAGES = Set.of(AuthController.class.getPackageName(), McpController.class.getPackageName());

  /** Spring MVC applies every {@link MappedInterceptor} bean to all its handler mappings. */
  @Bean
  static MappedInterceptor camelBeeEndpointInterceptor(AuthService authService) {
    return new MappedInterceptor(null, new Interceptor(authService));
  }

  private record Interceptor(AuthService authService) implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
      if (!authService.isEnabled() || !(handler instanceof HandlerMethod method) || !isGuarded(method.getBeanType())) {
        return true;
      }
      final String token = AuthPaths.bearerToken(request.getHeader(AuthPaths.AUTHORIZATION_HEADER));
      if (authService.verifyAndRefresh(token).isPresent()) {
        return true;
      }
      response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
      response.setContentType("application/json");
      response.getWriter().write("{\"error\":\"unauthorized\"}");
      return false;
    }

    private static boolean isGuarded(Class<?> controller) {
      return GUARDED_PACKAGES.contains(controller.getPackageName())
          && !AuthController.class.isAssignableFrom(controller)
          && !McpController.class.isAssignableFrom(controller);
    }
  }
}
