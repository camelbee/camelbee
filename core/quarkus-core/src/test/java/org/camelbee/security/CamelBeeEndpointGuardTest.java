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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.vertx.core.http.HttpServerRequest;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.net.URI;
import org.camelbee.debugger.controller.AuthController;
import org.camelbee.debugger.controller.ContextController;
import org.camelbee.debugger.controller.TracerController;
import org.camelbee.mcp.McpController;
import org.camelbee.mcp.UiLinkController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

/** The endpoint guard on its own, since the path filter normally refuses a request before it. */
class CamelBeeEndpointGuardTest {

  private final AuthService authService = new AuthService(true, "camelbee", "s3cret", 60_000);
  private final ContainerRequestContext request = mock(ContainerRequestContext.class);

  private String seenPath = "/camelbee/routes";
  private boolean contextEnabled = true;

  private void call(AuthService auth, Class<?> resource, String authorization) {
    CamelBeeEndpointGuard guard = new CamelBeeEndpointGuard();
    guard.authService = auth;
    guard.contextEnabled = contextEnabled;
    guard.resourceInfo = mock(ResourceInfo.class);
    doReturn(resource).when(guard.resourceInfo).getResourceClass();
    when(request.getHeaderString("Authorization")).thenReturn(authorization);
    guard.httpRequest = mock(HttpServerRequest.class);
    when(guard.httpRequest.uri()).thenReturn(seenPath);
    when(guard.httpRequest.path()).thenReturn(seenPath);
    UriInfo uriInfo = mock(UriInfo.class);
    when(uriInfo.getRequestUri()).thenReturn(URI.create("http://localhost/camelbee/routes"));
    when(request.getUriInfo()).thenReturn(uriInfo);
    guard.filter(request);
  }

  @ParameterizedTest
  @ValueSource(classes = {ContextController.class, TracerController.class, UiLinkController.class})
  @DisplayName("a data endpoint without a token is refused")
  void refusesWithoutToken(Class<?> resource) {
    call(authService, resource, null);

    ArgumentCaptor<Response> response = ArgumentCaptor.forClass(Response.class);
    verify(request).abortWith(response.capture());
    assertThat(response.getValue().getStatus()).isEqualTo(401);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/", "/x", "/x/camelbee/routes", "/camelbee;x=1/routes"})
  @DisplayName("anything but the plain path of the endpoint is refused")
  void refusesAnotherPath(String seen) {
    seenPath = seen;
    call(AuthService.disabled(), ContextController.class, null);

    ArgumentCaptor<Response> response = ArgumentCaptor.forClass(Response.class);
    verify(request).abortWith(response.capture());
    assertThat(response.getValue().getStatus()).isEqualTo(400);
  }

  @ParameterizedTest
  @ValueSource(classes = {ContextController.class, TracerController.class, UiLinkController.class, AuthController.class,
      McpController.class})
  @DisplayName("every endpoint of CamelBee can be closed when the application starts")
  void closesEveryEndpoint(Class<?> resource) {
    contextEnabled = false;
    call(authService, resource, "Bearer " + authService.issueToken());

    ArgumentCaptor<Response> response = ArgumentCaptor.forClass(Response.class);
    verify(request).abortWith(response.capture());
    assertThat(response.getValue().getStatus()).isEqualTo(404);
  }

  @Test
  @DisplayName("closing CamelBee leaves the endpoints of the application alone")
  void leavesApplicationOpen() {
    contextEnabled = false;
    call(authService, String.class, null);
    verify(request, never()).abortWith(any());
  }

  @Test
  @DisplayName("a tampered token is refused")
  void refusesTamperedToken() {
    call(authService, ContextController.class, "Bearer " + authService.issueToken() + "x");
    verify(request).abortWith(any());
  }

  @Test
  @DisplayName("a valid token passes")
  void acceptsValidToken() {
    call(authService, ContextController.class, "Bearer " + authService.issueToken());
    verify(request, never()).abortWith(any());
  }

  @ParameterizedTest
  @ValueSource(classes = {AuthController.class, McpController.class, String.class})
  @DisplayName("the login endpoint and the application's own endpoints need no token")
  void leavesOthersOpen(Class<?> resource) {
    call(authService, resource, null);
    verify(request, never()).abortWith(any());
  }

  @Test
  @DisplayName("with authentication off, or no matched resource, the guard is transparent")
  void transparentWhenNothingToGuard() {
    call(AuthService.disabled(), ContextController.class, null);
    call(authService, null, null);
    verify(request, never()).abortWith(any());
  }
}
