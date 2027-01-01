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

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.camelbee.debugger.model.route.CamelRoute;
import org.camelbee.debugger.model.route.CamelRouteOutput;

/** The route diagram as JSON and back, with the names {@code /camelbee/routes} uses. */
final class RoutesJson {

  private static final String ID = "id";
  private static final String OUTPUTS = "outputs";

  /** Deeper than any real route; the text can come from anybody who can write to the log. */
  private static final int MAX_DEPTH = 100;

  private RoutesJson() {
  }

  static JsonArray write(List<CamelRoute> routes) {
    final JsonArray array = new JsonArray();
    for (CamelRoute route : routes) {
      final JsonObject json = new JsonObject();
      put(json, ID, route.getId());
      put(json, "input", route.getInput());
      put(json, "rest", route.getRest());
      put(json, "errorHandler", route.getErrorHandler());
      put(json, "routeDescription", route.getRouteDescription());
      json.put(OUTPUTS, writeOutputs(route.getOutputs()));
      array.add(json);
    }
    return array;
  }

  private static JsonArray writeOutputs(List<CamelRouteOutput> outputs) {
    final JsonArray array = new JsonArray();
    if (outputs == null) {
      return array;
    }
    for (CamelRouteOutput output : outputs) {
      final JsonObject json = new JsonObject();
      put(json, ID, output.getId());
      put(json, "description", output.getDescription());
      put(json, "delimiter", output.getDelimiter());
      put(json, "type", output.getType());
      put(json, "nodeDescription", output.getNodeDescription());
      json.put(OUTPUTS, writeOutputs(output.getOutputs()));
      array.add(json);
    }
    return array;
  }

  private static void put(JsonObject json, String name, Object value) {
    if (value != null) {
      json.put(name, value);
    }
  }

  static List<CamelRoute> read(Object routes) {
    final List<CamelRoute> result = new ArrayList<>();
    for (Map<?, ?> route : objects(routes)) {
      result.add(new CamelRoute(text(route, ID), text(route, "input"), readOutputs(route.get(OUTPUTS), 1),
          route.get("rest") instanceof Boolean rest ? rest : null, text(route, "errorHandler"),
          text(route, "routeDescription")));
    }
    return result;
  }

  private static List<CamelRouteOutput> readOutputs(Object outputs, int depth) {
    final List<CamelRouteOutput> result = new ArrayList<>();
    if (depth > MAX_DEPTH) {
      return result;
    }
    for (Map<?, ?> output : objects(outputs)) {
      result.add(new CamelRouteOutput(text(output, ID), text(output, "description"), text(output, "delimiter"),
          text(output, "type"), readOutputs(output.get(OUTPUTS), depth + 1), text(output, "nodeDescription")));
    }
    return result;
  }

  private static List<Map<?, ?>> objects(Object value) {
    final List<Map<?, ?>> result = new ArrayList<>();
    if (value instanceof Collection<?> items) {
      for (Object item : items) {
        if (item instanceof Map<?, ?> map) {
          result.add(map);
        }
      }
    }
    return result;
  }

  private static String text(Map<?, ?> json, String name) {
    return json.get(name) instanceof String text ? text : null;
  }
}
