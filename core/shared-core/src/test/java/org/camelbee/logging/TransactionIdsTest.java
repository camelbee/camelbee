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

package org.camelbee.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class TransactionIdsTest {

  @ParameterizedTest
  @ValueSource(strings = {"6f1c2a9e-1111-4222-8333-444455556666", "0190a5d0-7b3c-7def-8abc-1234567890ab", "ORDER-4711",
      "01J1ZK8W0Q3V5N8T2R6Y9B4C7D", "4bf92f3577b34da6a3ce929d0e0e4736"})
  @DisplayName("every format stays as it was received")
  void keepsFormat(String id) {
    assertThat(TransactionIds.clean(id)).isEqualTo(id);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "  ", "\n\r"})
  @DisplayName("nothing useful gives no id")
  void nothing(String id) {
    assertThat(TransactionIds.clean(id)).isNull();
  }

  @Test
  @DisplayName("an id cannot start a new line in the log, and is not endless")
  void safeForTheLog() {
    assertThat(TransactionIds.clean(" a\r\nERROR b\u2028c ")).isEqualTo("aERROR bc");
    assertThat(TransactionIds.clean("x".repeat(500))).hasSize(TransactionIds.MAX_LENGTH);
  }
}
