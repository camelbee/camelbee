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
import static org.mockito.Mockito.mock;

import org.apache.camel.CamelContext;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.exchange.MessageEventType;
import org.camelbee.debugger.model.exchange.MessageType;
import org.camelbee.debugger.service.MessageService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Proves that {@code camelbee.tracer-max-total-size} is read, not just defaulted. */
class TracerMaxTotalSizeTest {

  private final ApplicationContextRunner runner = new ApplicationContextRunner()
      .withBean(CamelContext.class, () -> mock(CamelContext.class))
      .withUserConfiguration(CamelBeeCoreBeans.class);

  private static int recordedOfTwo(MessageService messageService) {
    for (int i = 0; i < 2; i++) {
      messageService.addMessage(new Message("exchange-1", MessageEventType.SENT, "x".repeat(3000), null,
          "route1", "direct:x", "to1", MessageType.REQUEST, null));
    }
    return messageService.getMessageList().size();
  }

  @Test
  void configuredSizeIsUsed() {
    runner.withPropertyValues("camelbee.tracer-max-total-size=5KB")
        .run(context -> assertThat(recordedOfTwo(context.getBean(MessageService.class))).isEqualTo(1));
  }

  @Test
  void defaultHasRoomForBoth() {
    runner.run(context -> assertThat(recordedOfTwo(context.getBean(MessageService.class))).isEqualTo(2));
  }

  @Test
  void valueThatIsNotASizeStopsTheStartAndNamesTheSetting() {
    runner.withPropertyValues("camelbee.tracer-max-total-size=lots")
        .run(context -> assertThat(context).getFailure()
            .hasRootCauseMessage("camelbee.tracer-max-total-size must be a size such as 50MB, "
                + "or 0 for no limit, but was: lots"));
  }
}
