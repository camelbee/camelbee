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

import java.util.List;
import java.util.Locale;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.camelbee.debugger.model.route.CamelRoute;
import org.camelbee.debugger.model.route.CamelRouteOutput;

/** {@code get_routes}: the routes and what they send to. */
final class RoutesTool {

  private RoutesTool() {
  }

  static McpTool create(DebuggerAccess debugger) {
    return new McpTool("get_routes", "Routes of the application",
        "Lists the Camel routes: where each one starts and which endpoints it sends to. Give a routeId "
            + "to get only that route.",
        Arguments.schema().text("routeId", "only this route").build(), true, arguments -> {
          final String routeId = Arguments.text(arguments, "routeId");
          final List<CamelRoute> found = debugger.routes().getCamelRoutes().stream()
              .filter(route -> routeId == null || routeId.equals(route.getId()))
              .toList();
          if (found.isEmpty() && routeId != null) {
            throw new IllegalArgumentException("There is no route with the id " + routeId);
          }

          final JsonArray routes = new JsonArray();
          found.forEach(route -> routes.add(describe(route)));
          final JsonObject result = new JsonObject();
          result.put("routes", routes);
          return result;
        });
  }

  private static JsonObject describe(CamelRoute route) {
    final JsonArray outputs = new JsonArray();
    for (CamelRouteOutput output : route.getOutputs()) {
      final JsonObject target = new JsonObject();
      target.put("nodeId", output.getId());
      target.put("type", typeOf(output));
      target.put("target", RouteNames.inside(output.getDescription()));
      outputs.add(target);
    }

    final JsonObject json = new JsonObject();
    json.put("routeId", route.getId());
    json.put("from", RouteNames.inside(route.getInput()));
    json.put("rest", Boolean.TRUE.equals(route.getRest()));
    json.put("sendsTo", outputs);
    if (route.getRouteDescription() != null) {
      json.put("description", route.getRouteDescription());
    }
    if (route.getErrorHandler() != null) {
      json.put("errorHandler", route.getErrorHandler());
    }
    return json;
  }

  /** {@code org.apache.camel.model.RecipientListDefinition} to {@code recipientList}. */
  private static String typeOf(CamelRouteOutput output) {
    final String type = output.getType();
    final String name = type.substring(type.lastIndexOf('.') + 1).replace("Definition", "");
    return name.substring(0, 1).toLowerCase(Locale.ROOT) + name.substring(1);
  }
}
