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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.camelbee.debugger.model.route.CamelRoute;

/**
 * Finds the route a traced message came from. The tracer names a route that was called by another
 * one by its address, such as {@code direct:order}, and an agent knows it by its id.
 */
final class RouteNames {

  private final Map<String, String> idByInput = new HashMap<>();

  RouteNames(List<CamelRoute> routes) {
    routes.forEach(route -> idByInput.put(normalize(inside(route.getInput())), route.getId()));
  }

  /** The route id, or the given name when no route has it as its address. */
  String idOf(String name) {
    return name == null ? null : idByInput.getOrDefault(normalize(name), name);
  }

  /** {@code From[direct:order]} to {@code direct:order}. */
  static String inside(String description) {
    final int start = description.indexOf('[');
    return start >= 0 && description.endsWith("]")
        ? description.substring(start + 1, description.length() - 1)
        : description;
  }

  /** The parameters and slashes can differ between the caller and the route that is called. */
  private static String normalize(String uri) {
    final int query = uri.indexOf('?');
    return (query < 0 ? uri : uri.substring(0, query)).replace("//", "");
  }
}
