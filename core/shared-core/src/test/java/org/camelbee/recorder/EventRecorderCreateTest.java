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

package org.camelbee.recorder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.exchange.MessageEventType;
import org.camelbee.debugger.model.exchange.MessageType;
import org.camelbee.debugger.service.RouteContextService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** The settings of the recorder, which are the same on every framework. */
class EventRecorderCreateTest {

  private final Logger logger = (Logger) LoggerFactory.getLogger(EventRecorder.LOGGER_NAME);
  private final ListAppender<ILoggingEvent> written = new ListAppender<>();
  private final DefaultCamelContext context = new DefaultCamelContext();
  private final Map<String, String> properties = new HashMap<>(Map.of("camelbee.recorder.enabled", "true"));

  @BeforeEach
  void listen() {
    written.start();
    logger.addAppender(written);
  }

  @AfterEach
  void stopListening() {
    logger.detachAppender(written);
  }

  private EventRecorder create() {
    return EventRecorder.create(key -> Optional.ofNullable(properties.get(key)), context,
        new RouteContextService(context), "test");
  }

  private RecordedStep writeAndRead() {
    final EventRecorder recorder = create();
    written.list.clear();
    recorder.record(new DefaultExchange(context), new Message("ex-1", MessageEventType.SENT, "x".repeat(20_000),
        "a : b\n", "route", "mock:a", "to1", MessageType.RESPONSE, null));
    final EventLog log = new EventLog();
    written.list.forEach(event -> log.add(event.getFormattedMessage()));
    assertThat(log.topologies()).hasSize(1);
    return log.steps().get(0);
  }

  @Test
  @DisplayName("it is off unless it is switched on")
  void offByDefault() {
    properties.clear();
    assertThat(create()).isNull();
    properties.put("camelbee.recorder.enabled", "false");
    assertThat(create()).isNull();
  }

  @Test
  @DisplayName("by default there are no bodies and no headers in the log")
  void noBodiesByDefault() {
    assertThat(writeAndRead().message()).satisfies(message -> {
      assertThat(message.getMessageBody()).isNull();
      assertThat(message.getHeaders()).isNull();
    });
  }

  @Test
  @DisplayName("bodies are cut at 10000 characters, or where the setting says")
  void bodies() {
    properties.put("camelbee.recorder.bodies", "true");
    assertThat(writeAndRead().message().getMessageBody()).hasSize(10_000);
    properties.put("camelbee.recorder.max-body-length", "7");
    assertThat(writeAndRead().message().getMessageBody()).hasSize(7);
    properties.put("camelbee.recorder.max-body-length", "many");
    assertThatThrownBy(this::create).hasMessage("camelbee.recorder.max-body-length must be a number, but was: many");
  }

  @Test
  @DisplayName("the name comes from the framework, unless it is set; every start counts as a new copy")
  void names() {
    properties.put("spring.application.name", "orders");
    final RecordedStep first = writeAndRead();
    assertThat(first.service()).isEqualTo("orders");

    properties.putAll(Map.of("camelbee.recorder.service-name", "stock", "camelbee.recorder.service-version", "2"));
    final RecordedStep second = writeAndRead();
    assertThat(List.of(second.service(), second.version())).containsExactly("stock", "2");
    assertThat(second.instance()).isNotBlank().isNotEqualTo(first.instance());
  }
}
