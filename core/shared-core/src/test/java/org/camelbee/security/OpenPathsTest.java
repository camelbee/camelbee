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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OpenPathsTest {

  private final OpenPaths nothing = new OpenPaths(false, true);
  private final OpenPaths noScreens = new OpenPaths(true, false);

  @ParameterizedTest
  @ValueSource(strings = {"/camelbee", "/camelbee/", "/camelbee/index.html", "/camelbee/assets/index-1.js", "/camelbee/settings",
      "//camelbee/index.html", "/x/../camelbee/index.html", "/%63amelbee/index.html"})
  @DisplayName("the screens are closed by both settings")
  void screens(String path) {
    assertThat(nothing.isClosed(path, "/")).isTrue();
    assertThat(noScreens.isClosed(path, "/")).isTrue();
    assertThat(OpenPaths.ALL.isClosed(path, "/")).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/camelbee/routes", "/camelbee/messages", "/camelbee/tracer/status", "/camelbee/auth/login",
      "/camelbee/mcp", "/camelbee/ui/link"})
  @DisplayName("without the screens, data, login and agents still work")
  void data(String path) {
    assertThat(nothing.isClosed(path, null)).isTrue();
    assertThat(noScreens.isClosed(path, null)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/", "/orders", "/camelbee-service/orders", "/camelbeehive", "/api/camelbee/orders"})
  @DisplayName("addresses of the application itself are never closed")
  void application(String path) {
    assertThat(nothing.isClosed(path, "")).isFalse();
    assertThat(noScreens.isClosed(path, "")).isFalse();
  }

  @Test
  @DisplayName("it also works below the base path of an application")
  void basePath() {
    assertThat(nothing.isClosed("/shop/camelbee/routes", "/shop/")).isTrue();
    assertThat(noScreens.isClosed("/shop/camelbee/routes", "/shop/")).isFalse();
    assertThat(noScreens.isClosed("/shop/camelbee/index.html", "/shop")).isTrue();
    assertThat(nothing.isClosed("/camelbee/orders", "/camelbee")).isFalse();
    assertThat(nothing.isClosed(null, "/shop")).isFalse();
  }
}
