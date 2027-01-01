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

package org.camelbee;

import static org.assertj.core.api.Assertions.assertThat;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.camelbee.recorder.EventLog;
import org.camelbee.recorder.EventRecorder;
import org.camelbee.recorder.RecordedStep;
import org.jboss.logmanager.Logger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The recorder in a running application: what it writes to the log can be read back. */
@QuarkusTest
@TestProfile(RecorderIntegrationTest.RecorderProfile.class)
class RecorderIntegrationTest {

  /** With the recorder on, and nobody tracing. */
  public static class RecorderProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
      return Map.of(
          "camelbee.recorder.enabled", "true",
          "camelbee.recorder.bodies", "true",
          "camelbee.recorder.service-name", "orders",
          "quarkus.log.category.\"" + EventRecorder.LOGGER_NAME + "\".level", "INFO");
    }
  }

  private static final class Lines extends Handler {

    private final List<String> texts = new CopyOnWriteArrayList<>();

    @Override
    public void publish(LogRecord line) {
      texts.add(line.getMessage());
    }

    @Override
    public void flush() {
      // nothing is buffered
    }

    @Override
    public void close() {
      // nothing is open
    }
  }

  @Inject
  CamelContext camelContext;

  @Test
  @DisplayName("a request is in the log, although nobody was tracing")
  void recordsWithoutTracing() throws Exception {
    camelContext.addRoutes(new RouteBuilder() {

      @Override
      public void configure() {
        from("direct:recorderTest").routeId("recorderTest").to("direct:recorderNext").id("toNext");
        from("direct:recorderNext").routeId("recorderNext").to("log:recorder").id("toLog");
      }
    });
    final Logger logger = Logger.getLogger(EventRecorder.LOGGER_NAME);
    final Lines lines = new Lines();
    logger.addHandler(lines);
    try {
      camelContext.createProducerTemplate().requestBodyAndHeader("direct:recorderTest",
          "{\"password\":\"hidden-one\",\"n\":1}", "transactionId", "ORDER-4711");
    } finally {
      logger.removeHandler(lines);
    }

    final EventLog log = new EventLog();
    lines.texts.forEach(log::add);
    final List<RecordedStep> steps = log.steps();

    assertThat(steps).extracting(RecordedStep::service).contains("orders").containsOnly("orders");
    assertThat(steps).extracting(RecordedStep::transactionId).containsOnly("ORDER-4711");
    assertThat(steps).extracting(step -> step.message().getEndpointId()).contains("toNext", "toLog");
    assertThat(log.topologies().get(steps.get(0).topology()).getFramework()).startsWith("Quarkus");
    assertThat(log.unreadable()).isZero();
    assertThat(lines.texts).noneMatch(line -> line.contains("hidden-one"));
  }
}
