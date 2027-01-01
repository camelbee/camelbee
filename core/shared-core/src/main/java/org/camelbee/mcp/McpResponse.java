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

import java.util.Map;

/**
 * The HTTP answer of the MCP endpoint.
 *
 * @param status  the HTTP status.
 * @param headers headers to set, besides the content type.
 * @param body    the JSON body, or null for none.
 */
public record McpResponse(int status, Map<String, String> headers, String body) {

  /** Content type of every body. */
  public static final String CONTENT_TYPE = "application/json";

  static McpResponse empty(int status) {
    return new McpResponse(status, Map.of(), null);
  }

  static McpResponse json(int status, String body) {
    return new McpResponse(status, Map.of(), body);
  }
}
