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

import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Which spellings of a path the guard recognises as a data endpoint. */
class AuthPathsTest {

  @ParameterizedTest
  @ValueSource(strings = {
      "/camelbee/routes", "/camelbee/messages", "/camelbee/tracer/status", "/camelbee/tracer/filter",
      "/camelbee/ui/link", "/camelbee/ui/code", "/camelbee/ui//link", "/camelbee/u%69/code",
      // matrix parameters, also with an encoded slash inside, or an encoded semicolon
      "/camelbee;x=1/routes", "/camelbee/routes;x=1", "/camelbee;a%2Fb/routes", "/camelbee%3Bx/routes",
      "/;x/camelbee/routes",
      // an encoded slash that only counts when the server decodes before it drops the parameter
      "/camelbee;a%2Fmessages", "/app;a%2Fcamelbee%2Froutes",
      // empty and dot segments
      "//camelbee/routes", "/camelbee//routes", "/camelbee/./routes", "/x/../camelbee/routes",
      "/camelbee/x/../routes", "/camelbee/x;/%2e%2e/routes", "/../camelbee/routes",
      // percent-encoding, once and twice
      "/%63amelbee/routes", "/camelbee/%72outes", "/camelbee%2Froutes", "/camelbee/%2572outes",
      // backslashes and case
      "/camelbee\\routes", "/camelbee%5Croutes", "/camelbee%3Bx%5Croutes", "/CamelBee/Routes",
      // context path or root path
      "/app/camelbee/routes", "/app;x/camelbee/%6dessages"})
  @DisplayName("every spelling of a data endpoint needs a token")
  void protectsEverySpelling(String path) {
    assertThat(AuthPaths.isProtected(path)).isTrue();
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {
      "/", "/camelbee", "/camelbee/", "/camelbee/index.html", "/camelbee/assets/index.js",
      "/camelbee/auth/login", "/camelbee/auth/status", "/app/camelbee/auth/login",
      // the application's own endpoints, including ones with unusual paths
      "/routes", "/api/orders;v=2/routes", "/files/100%", "/files/%zz", "/files/a%20b", "/camelbee/routes/../auth/login"})
  @DisplayName("the login, the UI shell and the application's own paths stay open")
  void leavesOtherPathsOpen(String path) {
    assertThat(AuthPaths.isProtected(path)).isFalse();
  }

  @Test
  @DisplayName("combinations of harmless-looking changes do not hide an endpoint")
  void protectsRandomCombinations() {
    final String[] separators = {"/", "//", "/./", "/x/../", "/;a=b/", "/x;a/..;c/", "%2F", "/%2e/", "%5C"};
    final String[] parameters = {"", ";", ";x=1", "%3Bx"};
    final Random random = new Random(422);

    for (int i = 0; i < 20_000; i++) {
      final StringBuilder path = new StringBuilder(random.nextBoolean() ? "" : "/app");
      for (String segment : new String[]{"camelbee", random.nextBoolean() ? "routes" : "messages"}) {
        path.append(separators[random.nextInt(separators.length)]);
        for (char c : segment.toCharArray()) {
          path.append(random.nextInt(4) == 0 ? "%" + Integer.toHexString(c) : String.valueOf(c));
        }
        path.append(parameters[random.nextInt(parameters.length)]);
      }
      assertThat(AuthPaths.isProtected(path.toString())).as(path.toString()).isTrue();
    }
  }

  @Test
  @DisplayName("a deeply nested encoding ends quickly")
  void nestedEncodingIsBounded() {
    assertThat(AuthPaths.isProtected("/%" + "25".repeat(50_000) + "63amelbee/routes")).isFalse();
  }
}
