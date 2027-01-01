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

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Guards the CamelBee endpoints on Spring Boot.
 *
 * <p>A servlet filter rather than Spring Security: it is the one place both the REST controllers and
 * the UI's static resources under {@code static/camelbee} pass through, and it adds no dependency.
 * An application that already uses Spring Security can leave {@code camelbee.auth-enabled=false} and
 * put its own {@code SecurityFilterChain} in front of {@code /camelbee/**} instead - the core README
 * describes that.
 */
@Component
public class CamelBeeAuthFilter extends OncePerRequestFilter {

  private final AuthService authService;

  /** Origins other than the application's own whose pages may call the API. None by default. */
  private final Set<String> corsOrigins;

  private final OpenPaths openPaths;

  /**
   * Constructor.
   *
   * @param authService    the token logic.
   * @param corsOrigins    the allowed origins, comma-separated.
   * @param contextEnabled whether there is anything under {@code /camelbee}.
   * @param uiEnabled      whether the screens are there.
   */
  public CamelBeeAuthFilter(AuthService authService, @Value("${camelbee.cors.origins:}") Set<String> corsOrigins,
      @Value("${camelbee.context-enabled:false}") boolean contextEnabled,
      @Value("${camelbee.ui-enabled:true}") boolean uiEnabled) {
    this.authService = authService;
    this.openPaths = new OpenPaths(contextEnabled, uiEnabled);
    this.corsOrigins = corsOrigins;
  }

  /**
   * Handles the cross-origin half here rather than in Spring MVC, because a 401 is written before
   * Spring MVC runs, and a browser hides a response without these headers from the page.
   *
   * @return true when this was a preflight request and is now answered.
   */
  private boolean answerCors(HttpServletRequest request, HttpServletResponse response) {
    final String requested = request.getHeader(HttpHeaders.ORIGIN);
    // the configured value goes into the response, never the text the caller sent
    final String origin = corsOrigins.stream().filter(allowed -> allowed.equals(requested)).findFirst().orElse(null);
    if (origin == null
        || !request.getRequestURI().startsWith(request.getContextPath() + "/camelbee/")) {
      return false;
    }
    response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin);
    response.addHeader(HttpHeaders.VARY, HttpHeaders.ORIGIN);
    response.setHeader(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, AuthPaths.REFRESHED_TOKEN_HEADER);
    if (!CorsUtils.isPreFlightRequest(request)) {
      return false;
    }
    response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, "GET, POST, DELETE");
    response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, "Authorization, Content-Type");
    response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    return true;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain chain) throws ServletException, IOException {

    if (openPaths.isClosed(request.getRequestURI(), request.getContextPath())) {
      response.setStatus(HttpServletResponse.SC_NOT_FOUND);
      return;
    }

    if (answerCors(request, response)) {
      return;
    }

    if (!authService.isEnabled() || !AuthPaths.isProtected(request.getRequestURI())) {
      chain.doFilter(request, response);
      return;
    }

    final String token = AuthPaths.bearerToken(request.getHeader(AuthPaths.AUTHORIZATION_HEADER));
    final var refreshed = authService.verifyAndRefresh(token);

    if (refreshed.isEmpty()) {
      // Written here rather than delegated, so nothing downstream can produce a body for an
      // unauthenticated caller.
      response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
      response.setContentType("application/json");
      response.getWriter().write("{\"error\":\"unauthorized\"}");
      return;
    }

    response.setHeader(AuthPaths.REFRESHED_TOKEN_HEADER, refreshed.get());
    chain.doFilter(request, response);
  }
}
