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

package org.camelbee.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.util.Map;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.exchange.MessageEventType;
import org.camelbee.debugger.model.exchange.MessageType;
import org.camelbee.debugger.service.MessageService;
import org.junit.jupiter.api.Test;

/** Proves that {@code camelbee.tracer-max-total-size} is read, not just defaulted. */
@QuarkusTest
@TestProfile(TracerMaxTotalSizeTest.SmallSizeProfile.class)
class TracerMaxTotalSizeTest {

  public static class SmallSizeProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
      return Map.of("camelbee.tracer-max-total-size", "5KB");
    }
  }

  @Inject
  MessageService messageService;

  @Test
  void configuredSizeIsUsed() {
    messageService.reset();
    recordMessageOfThreeKilobytes();
    recordMessageOfThreeKilobytes();

    assertThat(messageService.getMessageList()).hasSize(1);
    assertThat(messageService.getMessageListInfo().isCapReached()).isTrue();
  }

  private void recordMessageOfThreeKilobytes() {
    messageService.addMessage(new Message("exchange-1", MessageEventType.SENT, "x".repeat(3000), null,
        "route1", "direct:x", "to1", MessageType.REQUEST, null));
  }
}
