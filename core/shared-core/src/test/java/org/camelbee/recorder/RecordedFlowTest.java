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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.UnitOfWorkFactory;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.route.CamelBeeContext;
import org.camelbee.debugger.service.MessageService;
import org.camelbee.debugger.service.RouteContextService;
import org.camelbee.logging.CamelBeeUnitOfWork;
import org.camelbee.logging.LoggingService;
import org.camelbee.notifier.CamelBeeEventNotifier;
import org.camelbee.tracers.ExchangeCompletedEventTracer;
import org.camelbee.tracers.ExchangeCreatedEventTracer;
import org.camelbee.tracers.ExchangeSendingEventTracer;
import org.camelbee.tracers.ExchangeSentEventTracer;
import org.camelbee.tracers.NodeIdInterceptStrategy;
import org.camelbee.tracers.PollInterceptStrategy;
import org.camelbee.tracers.TracerService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A flow that is read back from the log is the one somebody would have seen live. */
class RecordedFlowTest {

  private record Result(List<Message> live, List<RecordedStep> recorded) {
  }

  private static Result run(boolean tracing, boolean recording, Map<String, Object> headers) throws Exception {
    final MessageService messages = new MessageService(1000);
    final List<String> lines = Collections.synchronizedList(new ArrayList<>());
    try (DefaultCamelContext context = new DefaultCamelContext()) {
      final RouteContextService routes = new RouteContextService(context);
      final TracerService tracer = new TracerService(false, true, 60_000, new ExchangeCreatedEventTracer(),
          new ExchangeSendingEventTracer(messages, routes), new ExchangeSentEventTracer(),
          new ExchangeCompletedEventTracer(), messages, new LoggingService());
      tracer.activateTracing(tracing);
      if (recording) {
        tracer.setRecorder(new EventRecorder(new RecorderSettings(true, 0, Set.of(), "orders", null, "pod-1"),
            () -> new CamelBeeContext(routes.getCamelRoutes(), "orders", null, null, null, "test", "4"), lines::add,
            System::currentTimeMillis));
      }
      context.getManagementStrategy().addEventNotifier(new CamelBeeEventNotifier(tracer));
      context.getCamelContextExtension().addContextPlugin(UnitOfWorkFactory.class, CamelBeeUnitOfWork::new);
      context.getCamelContextExtension().addInterceptStrategy(new NodeIdInterceptStrategy(tracer));
      context.getCamelContextExtension().addInterceptStrategy(new PollInterceptStrategy(tracer));
      context.addRoutes(new RouteBuilder() {

        @Override
        public void configure() {
          onException(IllegalStateException.class).handled(true).to("direct:error").id("toHandler");
          from("direct:start").routeId("start")
              .to("direct:check").id("toCheck")
              .multicast().to("mock:a").id("toA").to("direct:b").id("toRouteB").end()
              .split(body().tokenize(",")).to("mock:item").id("toItem").end()
              .throwException(new IllegalStateException("no stock"));
          from("direct:check").routeId("check").to("mock:check").id("toMock");
          from("direct:b").routeId("b").to("mock:b").id("toB");
          from("direct:error").routeId("error").to("mock:error").id("toError");
        }
      });
      context.start();
      final ProducerTemplate template = context.createProducerTemplate();
      template.requestBodyAndHeaders("direct:start", "one,two", headers);
    }
    final EventLog log = new EventLog();
    lines.forEach(log::add);
    assertThat(log.unreadable()).isZero();
    return new Result(List.copyOf(messages.getMessageList()), log.steps());
  }

  /** The steps without what differs between two runs: times, and ids, which are numbered instead. */
  private static List<String> shape(List<Message> messages) {
    final Map<String, Integer> numbers = new HashMap<>();
    return messages.stream().map(m -> String.join(" ", m.getExchangeEventType().name(), m.getMessageType().name(),
        m.getRouteId(), m.getEndpoint(), m.getEndpointId(), m.getMessageBody(), m.getException(),
        number(numbers, m.getExchangeId()), number(numbers, m.getParentExchangeId()))).toList();
  }

  private static String number(Map<String, Integer> numbers, String id) {
    return id == null ? "-" : numbers.computeIfAbsent(id, k -> numbers.size()).toString();
  }

  private static List<Message> messages(Result result) {
    return result.recorded().stream().map(RecordedStep::message).toList();
  }

  @Test
  @DisplayName("recorded and live are the same when somebody is tracing")
  void sameAsLive() throws Exception {
    final Result result = run(true, true, Map.of());

    assertThat(result.live()).hasSizeGreaterThan(15);
    assertThat(messages(result)).usingRecursiveComparison().ignoringFields("id").isEqualTo(result.live());
  }

  @Test
  @DisplayName("nobody has to be tracing: the recorded flow has the same steps")
  void sameWithoutTracing() throws Exception {
    final Result result = run(false, true, Map.of());

    assertThat(result.live()).isEmpty();
    assertThat(shape(messages(result))).isEqualTo(shape(run(true, false, Map.of()).live()));
  }

  @Test
  @DisplayName("every step knows the received transaction id, its request and that of the caller")
  void ids() throws Exception {
    final List<RecordedStep> steps = run(false, true, Map.of("transactionId", "ORDER-4711", "requestId", "caller-1")).recorded();

    assertThat(steps).extracting(RecordedStep::transactionId).containsOnly("ORDER-4711");
    assertThat(steps).extracting(RecordedStep::callerRequestId).containsOnly("caller-1");
    assertThat(steps).extracting(RecordedStep::requestId).doesNotContainNull().doesNotContain("caller-1");
    assertThat(steps.stream().map(RecordedStep::requestId).distinct()).hasSize(1);
  }

  @Test
  @DisplayName("without a received id every step still has the one CamelBee makes, the first message too")
  void generatedId() throws Exception {
    final List<RecordedStep> steps = run(false, true, Map.of()).recorded();

    assertThat(steps).extracting(RecordedStep::transactionId).doesNotContainNull();
    assertThat(steps.stream().map(RecordedStep::transactionId).distinct()).hasSize(1);
    assertThat(steps.get(1).message().getHeaders()).doesNotContain("transactionId");
  }
}
