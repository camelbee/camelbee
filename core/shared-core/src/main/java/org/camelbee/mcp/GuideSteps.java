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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.route.CamelRoute;

/**
 * The steps of a review or a tutorial, as an agent sent them.
 *
 * @param steps   what was sent, checked and not too long.
 * @param leftOut the routes that no step is about.
 */
record GuideSteps(List<JsonObject> steps, List<String> leftOut) {

  static final int MAX_STEPS = 50;
  static final int SHORT_TEXT = 200;

  static final String TITLE = "title";
  static final String TEXT = "text";
  static final String ROUTE_ID = "routeId";
  static final String STEPS = "steps";
  static final String DESIGN_TEXT = "designText";
  static final String MESSAGE_ID = "messageId";
  static final String CODE = "code";
  static final String CODE_TITLE = "codeTitle";

  private static final String DESIGN_DOCUMENT = "designDocument";
  private static final int MAX_TEXT = 2000;
  private static final int MAX_DESIGN_TEXT = 4000;
  private static final int MAX_BODY = 2000;
  private static final int MAX_CODE = 6000;

  /** How the agent has to send a step; what the text is for differs. */
  static Arguments schema(String textDescription) {
    return Arguments.schema()
        .text(TITLE, "a short name")
        .text(TEXT, textDescription)
        .text(ROUTE_ID, "the route it is about, from get_routes; leave out when it is not about one route")
        .text(DESIGN_DOCUMENT, "the design document and chapter this comes from")
        .text(DESIGN_TEXT, "the part of that document that matters here, word for word")
        .require(TITLE, TEXT);
  }

  static GuideSteps read(DebuggerAccess debugger, JsonObject arguments) {
    if (!(arguments.get(STEPS) instanceof JsonArray array) || array.isEmpty() || array.size() > MAX_STEPS) {
      throw new IllegalArgumentException("steps must be a list of 1 to " + MAX_STEPS + " steps");
    }
    final Set<String> left = new LinkedHashSet<>();
    debugger.routes().getCamelRoutes().stream().map(CamelRoute::getId).forEach(left::add);
    final Set<String> known = Set.copyOf(left);

    final List<JsonObject> steps = new ArrayList<>();
    for (Object item : array) {
      if (!(item instanceof JsonObject step)) {
        throw new IllegalArgumentException("Each step must be an object with a title and a text");
      }
      final JsonObject read = new JsonObject();
      read.put(TITLE, Arguments.cut(Arguments.requiredText(step, TITLE), SHORT_TEXT));
      read.put(TEXT, Arguments.cut(Arguments.requiredText(step, TEXT), MAX_TEXT));
      final String routeId = Arguments.text(step, ROUTE_ID);
      if (routeId != null) {
        if (!known.contains(routeId)) {
          throw new IllegalArgumentException("There is no route with the id " + routeId + ". Use get_routes.");
        }
        left.remove(routeId);
        read.put(ROUTE_ID, routeId);
      }
      putText(step, DESIGN_DOCUMENT, SHORT_TEXT, read);
      putText(step, DESIGN_TEXT, MAX_DESIGN_TEXT, read);
      if (Arguments.text(step, CODE) != null) {
        UiTools.checkCodeEnabled(debugger);
        putText(step, CODE, MAX_CODE, read);
        putText(step, CODE_TITLE, SHORT_TEXT, read);
      }
      final Long messageId = Arguments.number(step, MESSAGE_ID);
      if (messageId != null) {
        read.put("message", describe(FlowTools.byId(debugger, messageId)));
      }
      steps.add(read);
    }
    return new GuideSteps(List.copyOf(steps), List.copyOf(left));
  }

  /** A copy, so that it can still be shown after the messages were cleared. It is masked already. */
  private static JsonObject describe(Message message) {
    final JsonObject json = new JsonObject();
    json.put("id", message.getId());
    json.put("type", String.valueOf(message.getMessageType()));
    json.put("endpoint", message.getEndpoint());
    json.put("body", Arguments.cut(message.getMessageBody(), MAX_BODY));
    json.put("exception", Arguments.cut(message.getException(), MAX_BODY));
    return json;
  }

  private static void putText(JsonObject from, String name, int max, JsonObject to) {
    final String text = Arguments.text(from, name);
    if (text != null) {
      to.put(name, Arguments.cut(text, max));
    }
  }
}
