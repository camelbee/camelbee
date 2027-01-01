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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import java.util.Properties;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.camelbee.recorder.EventLog;
import org.camelbee.recorder.EventRecorder;
import org.camelbee.recorder.RecordedStep;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** The recorder in a running application: what it writes to the log can be read back. */
class RecorderIntegrationTest {

  @Test
  @DisplayName("a request is in the log, although nobody was tracing")
  void recordsWithoutTracing() throws Exception {
    final ListAppender<ILoggingEvent> written = new ListAppender<>();
    written.start();
    final Logger logger = (Logger) LoggerFactory.getLogger(EventRecorder.LOGGER_NAME);
    logger.setLevel(Level.INFO);
    logger.addAppender(written);
    try (DefaultCamelContext context = new DefaultCamelContext()) {
      final Properties properties = new Properties();
      properties.put("camelbee.recorder.enabled", "true");
      properties.put("camelbee.recorder.bodies", "true");
      properties.put("camelbee.recorder.service-name", "orders");
      context.getPropertiesComponent().setInitialProperties(properties);
      CamelBee.attach(context);
      context.addRoutes(new RouteBuilder() {

        @Override
        public void configure() {
          from("direct:recorderTest").routeId("recorderTest").to("direct:recorderNext").id("toNext");
          from("direct:recorderNext").routeId("recorderNext").to("log:recorder").id("toLog");
        }
      });
      context.start();
      context.createProducerTemplate().requestBodyAndHeader("direct:recorderTest",
          "{\"password\":\"hidden-one\",\"n\":1}", "transactionId", "ORDER-4711");
    } finally {
      logger.detachAppender(written);
    }
    final List<String> lines = written.list.stream().map(ILoggingEvent::getFormattedMessage).toList();

    final EventLog log = new EventLog();
    lines.forEach(log::add);
    final List<RecordedStep> steps = log.steps();

    assertThat(steps).extracting(RecordedStep::service).contains("orders").containsOnly("orders");
    assertThat(steps).extracting(RecordedStep::transactionId).containsOnly("ORDER-4711");
    assertThat(steps).extracting(step -> step.message().getEndpointId()).contains("toNext", "toLog");
    assertThat(log.topologies().get(steps.get(0).topology()).getFramework()).startsWith("Standalone");
    assertThat(log.unreadable()).isZero();
    assertThat(lines).noneMatch(line -> line.contains("hidden-one"));
  }
}
