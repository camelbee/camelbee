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

package org.camelbee.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.exchange.MessageEventType;
import org.camelbee.debugger.model.exchange.MessageType;
import org.junit.jupiter.api.Test;

/**
 * The flows an agent gets must be the ones the user sees in the waterfall. {@code
 * sharedFlows.test.ts} in the UI reads the same two files. The messages were recorded from the
 * standalone sample; the last few were added by hand.
 */
class FlowsTest {

  @Test
  void areTheSameAsInTheUi() throws IOException {
    final List<Message> messages = read("messages.json").stream()
        .map(message -> toMessage((JsonObject) message)).toList();

    final Map<String, String> actual = new TreeMap<>();
    Flows.of(messages).forEach(flow -> actual.put(flow.exchangeId(), describe(flow.failed(),
        flow.steps().stream().map(FlowsTest::describe).toList())));

    final Map<String, String> expected = new TreeMap<>();
    read("expected.json").forEach(flow -> {
      final JsonObject object = (JsonObject) flow;
      expected.put(object.getString("exchangeId"), describe((boolean) object.get("failed"),
          ((JsonArray) object.get("steps")).stream().map(String::valueOf).toList()));
    });

    assertThat(actual).isNotEmpty().isEqualTo(expected);
  }

  private static String describe(boolean failed, List<String> steps) {
    return (failed ? "failed\n" : "ok\n") + String.join("\n", steps);
  }

  private static String describe(Flows.Step step) {
    final Message message = step.message();
    return "%s %s %d %s".formatted(message.getExchangeId(), message.getEndpoint(), step.timeTaken(),
        step.failed() ? "failed" : "ok");
  }

  private static Message toMessage(JsonObject json) {
    final Message message = new Message(json.getString("exchangeId"),
        MessageEventType.valueOf(json.getString("exchangeEventType")), null, null, json.getString("routeId"),
        json.getString("endpoint"), json.getString("endpointId"), MessageType.valueOf(json.getString("messageType")),
        json.getString("exception"), ((Number) json.get("timeTaken")).longValue());
    message.setParentExchangeId(json.getString("parentExchangeId"));
    return message;
  }

  private static JsonArray read(String name) throws IOException {
    try (Reader reader = new InputStreamReader(
        FlowsTest.class.getResourceAsStream("/flows/" + name), StandardCharsets.UTF_8)) {
      return (JsonArray) Jsoner.deserialize(reader);
    } catch (org.apache.camel.util.json.DeserializationException e) {
      throw new IOException(e);
    }
  }
}
