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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * Uses the MCP endpoint of a running application over HTTP, the way an AI agent does.
 *
 * <p>The protocol itself is tested in the shared module. This proves what is different per runtime:
 * that the endpoint is there, that headers, status and body arrive, and that the settings are read.
 */
final class McpEndpointCheck {

  static final String TOKEN = "a-token-of-more-than-24-characters";

  private static final HttpClient HTTP = HttpClient.newHttpClient();

  private McpEndpointCheck() {
  }

  private static HttpRequest.Builder to(String server) {
    return HttpRequest.newBuilder(URI.create(server + "/camelbee/mcp"))
        .header("Accept", "application/json, text/event-stream");
  }

  private static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static HttpRequest.Builder call(String server, String method, String params) {
    return to(server).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(
        "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"" + method + "\",\"params\":{" + params + "}}"));
  }

  static void worksWithToken(String server, String framework) throws Exception {
    final String bearer = "Bearer " + TOKEN;

    final HttpResponse<String> initialized = send(call(server, "initialize",
        "\"protocolVersion\":\"2025-11-25\",\"capabilities\":{}").header("Authorization", bearer));
    assertThat(initialized.statusCode()).isEqualTo(200);
    assertThat(initialized.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
    assertThat(initialized.body()).startsWith("{").contains("\"protocolVersion\":\"2025-11-25\"");

    final HttpResponse<String> notified = send(to(server).header("Authorization", bearer)
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}")));
    assertThat(notified.statusCode()).isEqualTo(202);
    assertThat(notified.body()).isEmpty();

    final HttpResponse<String> overview = send(call(server, "tools/call",
        "\"name\":\"get_overview\",\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"2026-07-28\","
            + "\"io.modelcontextprotocol/clientCapabilities\":{}}")
        .header("Authorization", bearer).header("MCP-Protocol-Version", "2026-07-28")
        .header("Mcp-Method", "tools/call").header("Mcp-Name", "get_overview"));
    assertThat(overview.statusCode()).isEqualTo(200);
    assertThat(overview.body()).contains(framework, "camelVersion", "\"resultType\":\"complete\"");
  }

  static void refusesEverythingElse(String server) throws Exception {
    final HttpResponse<String> withoutToken = send(call(server, "tools/list", ""));
    assertThat(withoutToken.statusCode()).isEqualTo(401);
    assertThat(withoutToken.headers().firstValue("WWW-Authenticate")).contains("Bearer");

    assertThat(send(call(server, "tools/list", "").header("Authorization", "Bearer " + TOKEN)
        .header("Origin", "http://evil.example")).statusCode()).isEqualTo(403);
    assertThat(send(to(server).header("Authorization", "Bearer " + TOKEN).header("Content-Type", "text/plain")
        .POST(HttpRequest.BodyPublishers.ofString("{}"))).statusCode()).isEqualTo(415);
    // an older client asks for a stream this way, and has to hear that there is none
    assertThat(send(to(server).header("Authorization", "Bearer " + TOKEN).GET()).statusCode()).isEqualTo(405);
    assertThat(send(to(server).header("Authorization", "Bearer " + TOKEN).DELETE()).statusCode()).isEqualTo(405);
  }

  static void isNotThere(String server) throws Exception {
    assertThat(send(call(server, "tools/list", "").header("Authorization", "Bearer " + TOKEN)).statusCode())
        .isEqualTo(404);
    assertThat(send(to(server).GET()).statusCode()).isEqualTo(404);
  }
}
