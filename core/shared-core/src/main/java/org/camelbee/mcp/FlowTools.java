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

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.mcp.Flows.Flow;
import org.camelbee.mcp.Flows.Step;

/** The tools that look into the recorded messages. */
final class FlowTools {

  static final int MAX_FLOWS = 100;
  static final int MAX_STEPS = 200;
  static final int MAX_CHARACTERS = 100_000;

  private static final int DEFAULT_FLOWS = 20;
  private static final int DEFAULT_CHARACTERS = 10_000;

  /** Enough of an error to recognise it; get_message has all of it. */
  private static final int ERROR_CHARACTERS = 500;

  private static final String EXCHANGE_ID = "exchangeId";
  private static final String MESSAGE_ID = "messageId";
  private static final String ROUTE_ID = "routeId";
  private static final String LIMIT = "limit";
  private static final String FROM_STEP = "fromStep";
  private static final String ERROR = "error";
  private static final String FAILED = "failed";

  private FlowTools() {
  }

  static McpTool find(DebuggerAccess debugger) {
    return new McpTool("find_flows", "Find recorded flows",
        "Lists the recorded flows, the newest first. A flow is one request with everything it started. "
            + "Use get_flow for the steps of one of them.",
        Arguments.schema()
            .flag("failedOnly", "only flows in which something failed")
            .text(ROUTE_ID, "only flows that went through this route")
            .text("text", "only flows with this text in a body, header or error")
            .number(LIMIT, "how many flows, at most " + MAX_FLOWS + ", normally " + DEFAULT_FLOWS)
            .build(),
        true, arguments -> {
          final boolean failedOnly = Boolean.TRUE.equals(Arguments.flag(arguments, "failedOnly"));
          final String routeId = Arguments.text(arguments, ROUTE_ID);
          final String text = Arguments.text(arguments, "text");
          final int limit = Arguments.number(arguments, LIMIT, DEFAULT_FLOWS, 1, MAX_FLOWS);
          final RouteNames names = debugger.routeNames();

          final List<Flow> found = Flows.of(List.copyOf(debugger.messages().getMessageList())).stream()
              .filter(flow -> !failedOnly || flow.failed())
              .filter(flow -> routeId == null || wentThrough(flow, routeId, names))
              .filter(flow -> text == null || contains(flow, text.toLowerCase(Locale.ROOT)))
              .toList();

          final JsonArray flows = new JsonArray();
          found.stream().limit(limit).forEach(flow -> flows.add(summary(flow, names)));
          final JsonObject result = new JsonObject();
          result.put("found", found.size());
          result.put("flows", flows);
          return result;
        });
  }

  static McpTool get(DebuggerAccess debugger) {
    return new McpTool("get_flow", "Steps of a flow",
        "All steps of one flow in the order they started, with the time each one took and its error. "
            + "The steps of exchanges it started, for example with a wireTap, are included. Use "
            + "get_message for the body and headers of a step.",
        Arguments.schema()
            .text(EXCHANGE_ID, "the id of the flow, or of any exchange in it")
            .number(FROM_STEP, "where to continue in a flow with more than " + MAX_STEPS + " steps")
            .require(EXCHANGE_ID).build(),
        true, arguments -> {
          final String exchangeId = Arguments.requiredText(arguments, EXCHANGE_ID);
          final RouteNames names = debugger.routeNames();
          final Flow flow = flowOf(debugger, exchangeId);

          final int from = Arguments.number(arguments, FROM_STEP, 1, 1, Integer.MAX_VALUE);
          final int to = (int) Math.min(flow.steps().size(), from - 1L + MAX_STEPS);

          final JsonArray steps = new JsonArray();
          for (int i = from - 1; i < to; i++) {
            steps.add(describe(i + 1, flow.steps().get(i), names));
          }
          final JsonObject result = summary(flow, names);
          result.put("steps", steps);
          if (to < flow.steps().size()) {
            result.put("nextFromStep", to + 1);
          }
          return result;
        });
  }

  static McpTool message(DebuggerAccess debugger) {
    return new McpTool("get_message", "One message",
        "The body, headers and error of one recorded message. Private values are replaced by ***.",
        Arguments.schema()
            .number(MESSAGE_ID, "the id of the message, from get_flow")
            .number("maxCharacters", "where to cut the body, at most " + MAX_CHARACTERS + ", normally "
                + DEFAULT_CHARACTERS + "; three dots follow when it was cut")
            .require(MESSAGE_ID).build(),
        true, arguments -> {
          final Message message = byId(debugger, Arguments.number(arguments, MESSAGE_ID));
          final int max = Arguments.number(arguments, "maxCharacters", DEFAULT_CHARACTERS, 1, MAX_CHARACTERS);
          final String body = message.getMessageBody();

          final JsonObject result = new JsonObject();
          result.put(MESSAGE_ID, message.getId());
          result.put(EXCHANGE_ID, message.getExchangeId());
          result.put("kind", String.valueOf(message.getMessageType()));
          result.put(ROUTE_ID, debugger.routeNames().idOf(message.getRouteId()));
          result.put("endpoint", message.getEndpoint());
          result.put("time", Instant.ofEpochMilli(Flows.time(message)).toString());
          result.put("timeTakenMs", message.getTimeTaken());
          result.put("body", Arguments.cut(body, max));
          result.put("bodyIsCut", body != null && body.length() > max);
          result.put("headers", Arguments.cut(message.getHeaders(), max));
          result.put(ERROR, Arguments.cut(message.getException(), max));
          return result;
        });
  }

  /** The flow that an exchange belongs to. */
  static Flow flowOf(DebuggerAccess debugger, String exchangeId) {
    return Flows.of(List.copyOf(debugger.messages().getMessageList())).stream()
        .filter(flow -> flow.messages().stream().anyMatch(message -> message.getExchangeId().equals(exchangeId)))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException(
            "There is no recorded flow with this exchangeId. Use find_flows."));
  }

  static Message byId(DebuggerAccess debugger, Long id) {
    if (id == null) {
      throw new IllegalArgumentException("messageId is missing");
    }
    return debugger.messages().getMessageList().stream()
        .filter(message -> message.getId() == id)
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException(
            "There is no recorded message with this id. The messages may have been cleared."));
  }

  private static JsonObject summary(Flow flow, RouteNames names) {
    final JsonObject json = new JsonObject();
    json.put(EXCHANGE_ID, flow.exchangeId());
    json.put(ROUTE_ID, names.idOf(flow.entryRoute()));
    json.put("started", Instant.ofEpochMilli(flow.start()).toString());
    json.put("durationMs", flow.end() - flow.start());
    json.put("stepCount", flow.steps().size());
    json.put("completed", flow.completed());
    json.put(FAILED, flow.failed());
    if (flow.failed()) {
      json.put("errorWasHandled", flow.completed() && !flow.endedWithError());
      json.put(ERROR, Arguments.cut(flow.error(), ERROR_CHARACTERS));
    }
    return json;
  }

  private static JsonObject describe(int number, Step step, RouteNames names) {
    final Message message = step.message();
    final JsonObject json = new JsonObject();
    json.put("step", number);
    json.put(EXCHANGE_ID, message.getExchangeId());
    json.put(ROUTE_ID, names.idOf(message.getRouteId()));
    json.put("endpoint", message.getEndpoint());
    if (message.getEndpointId() != null) {
      json.put("nodeId", message.getEndpointId());
    }
    if (step.response() == null) {
      json.put("status", "no answer yet");
    } else {
      json.put("status", step.failed() ? FAILED : "ok");
      json.put("timeTakenMs", step.timeTaken());
      json.put("responseMessageId", step.response().getId());
    }
    if (step.request() != null) {
      json.put("requestMessageId", step.request().getId());
    }
    if (message.getException() != null) {
      json.put(ERROR, Arguments.cut(message.getException(), ERROR_CHARACTERS));
    }
    return json;
  }

  private static boolean wentThrough(Flow flow, String routeId, RouteNames names) {
    return flow.messages().stream().anyMatch(message -> routeId.equals(names.idOf(message.getRouteId()))
        || routeId.equals(names.idOf(message.getEndpoint())));
  }

  private static boolean contains(Flow flow, String text) {
    return flow.messages().stream().anyMatch(message -> contains(message.getMessageBody(), text)
        || contains(message.getHeaders(), text) || contains(message.getException(), text));
  }

  private static boolean contains(String value, String lowerCaseText) {
    return value != null && value.toLowerCase(Locale.ROOT).contains(lowerCaseText);
  }
}
