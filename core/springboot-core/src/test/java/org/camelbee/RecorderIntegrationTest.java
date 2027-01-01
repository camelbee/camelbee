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

import java.util.List;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.camelbee.recorder.EventLog;
import org.camelbee.recorder.RecordedStep;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/** The recorder in a running application: what it writes to the log can be read back. */
@SpringBootTest(classes = RecorderIntegrationTest.RecorderTestApplication.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {
    "camelbee.recorder.enabled=true",
    "camelbee.recorder.bodies=true",
    "camelbee.recorder.service-name=orders",
    "spring.main.allow-bean-definition-overriding=true",
})
class RecorderIntegrationTest {

  @SpringBootApplication
  static class RecorderTestApplication {
  }

  @Autowired
  private CamelContext camelContext;

  @Test
  @DisplayName("a request is in the log, although nobody was tracing")
  void recordsWithoutTracing(CapturedOutput output) throws Exception {
    camelContext.addRoutes(new RouteBuilder() {

      @Override
      public void configure() {
        from("direct:recorderTest").routeId("recorderTest").to("direct:recorderNext").id("toNext");
        from("direct:recorderNext").routeId("recorderNext").to("log:recorder").id("toLog");
      }
    });
    camelContext.createProducerTemplate().requestBodyAndHeader("direct:recorderTest", "{\"password\":\"hidden-one\",\"n\":1}",
        "transactionId", "ORDER-4711");

    final EventLog log = new EventLog();
    output.getAll().lines().forEach(log::add);
    final List<RecordedStep> steps = log.steps();

    assertThat(steps).extracting(RecordedStep::service).contains("orders").containsOnly("orders");
    assertThat(steps).extracting(RecordedStep::transactionId).containsOnly("ORDER-4711");
    assertThat(steps).extracting(step -> step.message().getEndpointId()).contains("toNext", "toLog");
    assertThat(log.topologies().get(steps.get(0).topology()).getFramework()).startsWith("SpringBoot");
    assertThat(log.unreadable()).isZero();
    assertThat(output.getAll().lines().filter(line -> line.contains("camelbee-event"))).noneMatch(line -> line.contains("hidden-one"));
  }
}
