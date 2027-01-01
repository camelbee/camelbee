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

import java.util.function.Function;
import org.apache.camel.util.json.JsonObject;

/**
 * Something an AI agent can do through the MCP server.
 *
 * @param name        the name the agent calls it by.
 * @param title       the name shown to people.
 * @param description tells the agent when to use it.
 * @param inputSchema JSON schema of the arguments.
 * @param readOnly    whether it leaves the application and the debugger as they are.
 * @param openWorld   whether it can reach other systems.
 * @param handler     does the work. It gets the arguments, never null, and returns a JSON value. An
 *                    {@link IllegalArgumentException} is shown to the agent, so that it can correct
 *                    its arguments; the text of any other exception is not.
 */
public record McpTool(String name, String title, String description, JsonObject inputSchema,
                      boolean readOnly, boolean openWorld, Function<JsonObject, Object> handler) {

  /** A tool that does not reach outside the application. */
  McpTool(String name, String title, String description, JsonObject inputSchema, boolean readOnly,
      Function<JsonObject, Object> handler) {
    this(name, title, description, inputSchema, readOnly, false, handler);
  }

  /** The schema of a tool that takes no arguments. */
  static JsonObject noArguments() {
    final JsonObject schema = new JsonObject();
    schema.put("type", "object");
    schema.put("additionalProperties", false);
    return schema;
  }

  JsonObject describe() {
    final JsonObject annotations = new JsonObject();
    annotations.put("readOnlyHint", readOnly);
    annotations.put("openWorldHint", openWorld);

    final JsonObject tool = new JsonObject();
    tool.put("name", name);
    tool.put("title", title);
    tool.put("description", description);
    tool.put("inputSchema", inputSchema);
    tool.put("annotations", annotations);
    return tool;
  }
}
