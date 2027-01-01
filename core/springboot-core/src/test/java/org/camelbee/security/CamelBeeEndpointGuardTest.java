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
import static org.mockito.Mockito.mock;

import org.camelbee.debugger.controller.AuthController;
import org.camelbee.debugger.controller.ContextController;
import org.camelbee.debugger.controller.TracerController;
import org.camelbee.mcp.McpController;
import org.camelbee.mcp.UiLinkController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

/** The endpoint guard on its own, since the path filter normally refuses a request before it. */
class CamelBeeEndpointGuardTest {

  private final AuthService authService = new AuthService(true, "camelbee", "s3cret", 60_000);
  private final MockHttpServletResponse response = new MockHttpServletResponse();

  private boolean passes(AuthService auth, Object handler, String authorization) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest();
    if (authorization != null) {
      request.addHeader("Authorization", authorization);
    }
    return CamelBeeEndpointGuard.camelBeeEndpointInterceptor(auth).preHandle(request, response, handler);
  }

  private static HandlerMethod methodOf(Class<?> controller) throws NoSuchMethodException {
    return new HandlerMethod(mock(controller), Object.class.getMethod("toString"));
  }

  @ParameterizedTest
  @ValueSource(classes = {ContextController.class, TracerController.class, UiLinkController.class})
  @DisplayName("a data endpoint without a token is refused, whatever the path was")
  void refusesWithoutToken(Class<?> controller) throws Exception {
    assertThat(passes(authService, methodOf(controller), null)).isFalse();
    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getContentAsString()).isEqualTo("{\"error\":\"unauthorized\"}");
  }

  @Test
  @DisplayName("a tampered token is refused and a valid one passes")
  void checksTheToken() throws Exception {
    String token = "Bearer " + authService.issueToken();
    assertThat(passes(authService, methodOf(ContextController.class), token + "x")).isFalse();
    assertThat(passes(authService, methodOf(ContextController.class), token)).isTrue();
  }

  @Test
  @DisplayName("the login endpoint and the application's own handlers need no token")
  void leavesOthersOpen() throws Exception {
    assertThat(passes(authService, methodOf(AuthController.class), null)).isTrue();
    // checks a token of its own
    assertThat(passes(authService, methodOf(McpController.class), null)).isTrue();
    assertThat(passes(authService, new HandlerMethod(new StringBuilder(), "toString"), null)).isTrue();
    assertThat(passes(authService, new Object(), null)).isTrue();
  }

  @Test
  @DisplayName("with authentication off the guard is transparent")
  void transparentWhenDisabled() throws Exception {
    assertThat(passes(AuthService.disabled(), methodOf(ContextController.class), null)).isTrue();
  }
}
