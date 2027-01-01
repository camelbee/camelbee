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

import java.io.InputStream;
import java.util.function.UnaryOperator;

/**
 * An HTTP request to the MCP endpoint, without anything of the web framework that received it.
 *
 * @param header returns the value of a header, or null; the name is not case-sensitive.
 * @param client the address the request came from, or null when unknown.
 * @param body   the body; only read after the token was checked.
 */
public record McpRequest(UnaryOperator<String> header, String client, InputStream body) {
}
