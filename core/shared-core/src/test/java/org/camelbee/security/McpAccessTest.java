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
import static org.camelbee.security.McpAccess.Decision.ALLOWED;
import static org.camelbee.security.McpAccess.Decision.BLOCKED;
import static org.camelbee.security.McpAccess.Decision.FORBIDDEN;
import static org.camelbee.security.McpAccess.Decision.UNAUTHORIZED;

import org.junit.jupiter.api.Test;

class McpAccessTest {

  private static final String TOKEN = "a-token-of-more-than-24-characters";
  private static final String GOOD = "Bearer " + TOKEN;

  private final McpAccess access = new McpAccess(TOKEN);

  @Test
  void onlyTheRightTokenIsAllowed() {
    assertThat(access.check(null, GOOD, "10.0.0.1")).isEqualTo(ALLOWED);
    assertThat(access.check(null, "Bearer x", "10.0.0.1")).isEqualTo(UNAUTHORIZED);
    assertThat(access.check(null, TOKEN, "10.0.0.1")).isEqualTo(UNAUTHORIZED);
    assertThat(access.check(null, "Bearer ", "10.0.0.1")).isEqualTo(UNAUTHORIZED);
    assertThat(access.check(null, null, "10.0.0.1")).isEqualTo(UNAUTHORIZED);
  }

  @Test
  void webPageIsRefusedEvenWithTheRightToken() {
    assertThat(access.check("http://localhost:8080", GOOD, "10.0.0.1")).isEqualTo(FORBIDDEN);
    assertThat(access.check("null", GOOD, "10.0.0.1")).isEqualTo(FORBIDDEN);
  }

  @Test
  void clientHasToWaitAfterTooManyWrongTokens() {
    for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) {
      assertThat(access.check(null, "Bearer x" + i, "10.0.0.1", 1000)).isEqualTo(UNAUTHORIZED);
    }
    assertThat(access.check(null, GOOD, "10.0.0.1", 1000)).isEqualTo(BLOCKED);
    assertThat(access.check(null, GOOD, "10.0.0.2", 1000)).isEqualTo(ALLOWED);
    assertThat(access.check(null, GOOD, "10.0.0.1", 1000 + LoginThrottle.WAIT_MILLIS)).isEqualTo(ALLOWED);
  }

  @Test
  void requestWithoutTokenIsNotCountedAsGuess() {
    for (int i = 0; i < 20; i++) {
      access.check(null, null, "10.0.0.1", 1000);
    }
    assertThat(access.check(null, GOOD, "10.0.0.1", 1000)).isEqualTo(ALLOWED);
  }

  @Test
  void withoutConfiguredTokenNothingObviousOpensIt() {
    final McpAccess generated = new McpAccess(" ");

    assertThat(generated.check(null, "Bearer ", "a")).isEqualTo(UNAUTHORIZED);
    assertThat(generated.check(null, "Bearer  ", "b")).isEqualTo(UNAUTHORIZED);
    assertThat(generated.check(null, "Bearer null", "c")).isEqualTo(UNAUTHORIZED);
  }
}
