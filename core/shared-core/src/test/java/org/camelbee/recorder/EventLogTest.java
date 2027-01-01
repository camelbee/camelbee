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

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.JsonObject;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.exchange.MessageEventType;
import org.camelbee.debugger.model.exchange.MessageType;
import org.camelbee.debugger.model.route.CamelBeeContext;
import org.camelbee.debugger.model.route.CamelRoute;
import org.camelbee.debugger.model.route.CamelRouteOutput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What is written to the log comes back the same, also when the log is long, mixed up or damaged. */
class EventLogTest {

  private final List<String> lines = new ArrayList<>();
  private final AtomicLong now = new AtomicLong(1_000_000);
  private final Exchange exchange = new DefaultExchange(new DefaultCamelContext());

  private static CamelBeeContext application(int routes) {
    final List<CamelRoute> all = new ArrayList<>();
    for (int i = 0; i < routes; i++) {
      all.add(new CamelRoute("route" + i, "direct://in" + i, List.of(
          new CamelRouteOutput("choice" + i, "Choice[a \"quoted\" text]", null, "choice", List.of(
              new CamelRouteOutput("to" + i, "To[http://stock/items]", null, "to", List.of(), "asks the stock")))),
          false, "direct:error", "route " + i));
    }
    return new CamelBeeContext(all, "orders", "jvm", "-Dsecret=1", "gc", "Quarkus", "4.24.0");
  }

  private EventRecorder recorder(boolean bodies, int maxBodyLength, int routes, String instance) {
    return new EventRecorder(new RecorderSettings(bodies, maxBodyLength, Set.of("heartbeat"), "orders", "1.4.0", instance),
        () -> application(routes), lines::add, now::get);
  }

  private static Message message(String body, String error) {
    return new Message("ex-1", MessageEventType.SENT, body, "a : b\n", "route0", "http://stock/items", "to0",
        error == null ? MessageType.RESPONSE : MessageType.ERROR_RESPONSE, error, 12, 1_798_725_900_123L);
  }

  private EventLog read() {
    final EventLog log = new EventLog();
    lines.forEach(log::add);
    return log;
  }

  @Test
  @DisplayName("a step comes back as it was")
  void step() {
    exchange.getMessage().setHeader("transactionId", "ORDER-4711");
    final Message message = message("{\"name\":\"Zoë \\\\ 🐝\",\n\"n\":1}", "it failed");
    message.setParentExchangeId("ex-0");
    recorder(true, 0, 2, "pod-1").record(exchange, message);

    final EventLog log = read();
    final RecordedStep step = log.steps().get(0);
    assertThat(step).extracting(RecordedStep::service, RecordedStep::version, RecordedStep::instance,
        RecordedStep::transactionId, RecordedStep::complete, RecordedStep::bodySize)
        .containsExactly("orders", "1.4.0", "pod-1", "ORDER-4711", true, 0);
    assertThat(step.message()).usingRecursiveComparison().isEqualTo(message);
    assertThat(log.topologies().get(step.topology())).usingRecursiveComparison()
        .ignoringFields("jvm", "jvmInputParameters", "garbageCollectors").isEqualTo(application(2));
    assertThat(String.join("", lines)).doesNotContain("-Dsecret");
  }

  @ParameterizedTest
  @ValueSource(strings = {"x", "\"", "\\", "/", "é", "🐝", "\u0001", "{\"a\":\"b/c\"}\n"})
  @DisplayName("no line is too long for a container log, and a long text comes back whole")
  void longText(String piece) {
    final String body = piece.repeat(40_000 / piece.length());
    recorder(true, 0, 200, "pod-1").record(exchange, message(body, null));

    assertThat(lines).hasSizeGreaterThan(4).allSatisfy(line -> {
      final JsonObject layout = new JsonObject();
      layout.put("message", line);
      assertThat(layout.toJson().getBytes(StandardCharsets.UTF_8)).hasSizeLessThan(13_000);
    });
    Collections.shuffle(lines, new Random(1));
    final EventLog log = read();
    assertThat(log.steps()).singleElement().satisfies(step -> {
      assertThat(step.message().getMessageBody()).isEqualTo(body);
      assertThat(step.complete()).isTrue();
      assertThat(log.topologies().get(step.topology()).getRoutes()).hasSize(200);
    });
    assertThat(log.unreadable()).isZero();
  }

  @Test
  @DisplayName("a missing part is reported, and the step is still there")
  void missingPart() {
    recorder(true, 0, 1, "pod-1").record(exchange, message("x".repeat(40_000), null));
    lines.remove(lines.size() - 1);

    assertThat(read().steps()).singleElement().satisfies(step -> {
      assertThat(step.complete()).isFalse();
      assertThat(step.message().getMessageBody()).isNull();
      assertThat(step.message().getEndpoint()).isEqualTo("http://stock/items");
    });
  }

  @Test
  @DisplayName("without bodies there are none in the log, and no headers")
  void withoutBodies() {
    recorder(false, 0, 1, "pod-1").record(exchange, message("private", "it failed"));

    assertThat(String.join("", lines)).doesNotContain("private").doesNotContain("headers").contains("it failed");
    assertThat(read().steps().get(0).complete()).isTrue();
  }

  @Test
  @DisplayName("a long body is cut, and its size is kept")
  void cutsBody() {
    recorder(true, 5, 1, "pod-1").record(exchange, message("1234🐝6789", null));

    assertThat(read().steps().get(0)).satisfies(step -> {
      assertThat(step.message().getMessageBody()).isEqualTo("1234");
      assertThat(step.bodySize()).isEqualTo(10);
    });
  }

  @Test
  @DisplayName("copies of an application are kept apart, and doubled lines count once")
  void severalInstances() {
    recorder(true, 0, 1, "pod-1").record(exchange, message("one", null));
    recorder(true, 0, 1, "pod-2").record(exchange, message("two", null));
    lines.addAll(List.copyOf(lines));

    assertThat(read().steps()).extracting(step -> step.instance() + step.message().getMessageBody())
        .containsExactlyInAnyOrder("pod-1one", "pod-2two");
  }

  @Test
  @DisplayName("the diagram is written once, and again after a day")
  void diagramOnceADay() {
    final EventRecorder recorder = recorder(true, 0, 1, "pod-1");
    recorder.record(exchange, message("a", null));
    recorder.record(exchange, message("b", null));
    assertThat(lines).filteredOn(line -> line.contains("\"kind\":\"routes\"")).hasSize(1);

    now.addAndGet(EventRecorder.ROUTES_INTERVAL);
    recorder.record(exchange, message("c", null));
    assertThat(lines).filteredOn(line -> line.contains("\"kind\":\"routes\"")).hasSize(2);
    assertThat(read().topologies()).hasSize(1);
  }

  @Test
  @DisplayName("flows of an excluded route are not written")
  void excludedRoute() {
    ((DefaultExchange) exchange).getExchangeExtension().setFromRouteId("heartbeat");
    recorder(true, 0, 1, "pod-1").record(exchange, message("a", null));
    assertThat(lines).isEmpty();
  }

  @Test
  @DisplayName("an error in the recorder does not reach the route")
  void neverFails() {
    final EventRecorder broken = new EventRecorder(new RecorderSettings(true, 0, Set.of(), "orders", null, null),
        () -> {
          throw new IllegalStateException("no routes");
        }, lines::add, now::get);

    broken.record(exchange, message("a", null));
    broken.record(exchange, null);
    broken.record(exchange, message("b", null));
    assertThat(read().steps()).extracting(step -> step.message().getMessageBody()).containsExactly("b");
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "camelbee-event {", "camelbee-event {}", "camelbee-event {\"v\":99,\"kind\":\"step\",\"seq\":1}",
      "camelbee-event {\"v\":1,\"kind\":\"other\",\"seq\":1}", "camelbee-event {\"v\":1,\"kind\":\"step\",\"seq\":1}",
      "camelbee-event {\"v\":1,\"kind\":\"step\",\"seq\":1,\"ts\":\"x\",\"ex\":5,\"event\":\"SENT\",\"type\":\"RESPONSE\"}"})
  @DisplayName("a damaged or made-up line is counted and left out")
  void damagedLine(String line) {
    final EventLog log = new EventLog();
    assertThat(log.add(line)).isFalse();
    assertThat(log.unreadable()).isEqualTo(1);
    assertThat(log.steps()).isEmpty();
    assertThat(log.topologies()).isEmpty();
  }

  @Test
  @DisplayName("other lines of the log are ignored")
  void otherLines() {
    final EventLog log = new EventLog();
    assertThat(log.add("Started in 2 seconds")).isFalse();
    assertThat(log.add(null)).isFalse();
    assertThat(log.unreadable()).isZero();
  }
}
