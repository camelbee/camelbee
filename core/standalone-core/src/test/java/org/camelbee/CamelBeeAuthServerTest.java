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

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.main.Main;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Proves the guard on a real management server. {@code CamelBeeHttpEndpointsAuthTest} calls the
 * handlers directly, so it cannot see how the router matches a path.
 */
class CamelBeeAuthServerTest {

  private static final String ORIGIN = "http://localhost:5173";

  private static Main main;

  private static String server;

  @BeforeAll
  static void start() throws Exception {
    final int port;
    try (ServerSocket socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    server = "http://localhost:" + port;

    main = new Main();
    main.configure().addRoutesBuilder(new RouteBuilder() {

      @Override
      public void configure() {
        from("direct:ping").routeId("pingRoute").to("log:ping");
      }
    });
    main.addOverrideProperty("camel.management.port", String.valueOf(port));
    main.addOverrideProperty("camelbee.context-enabled", "true");
    main.addOverrideProperty("camelbee.tracer-enabled", "true");
    main.addOverrideProperty("camelbee.auth-enabled", "true");
    main.addOverrideProperty("camelbee.username", "camelbee");
    main.addOverrideProperty("camelbee.password", "s3cret");
    main.addOverrideProperty("camelbee.cors-allowed-origin", ORIGIN);
    CamelBee.register(main);
    main.start();
  }

  @AfterAll
  static void stop() {
    main.stop();
  }

  private static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static HttpRequest.Builder to(String path) {
    return HttpRequest.newBuilder(URI.create(server + path));
  }

  @Test
  @DisplayName("the MCP server for AI agents is off unless it is switched on")
  void mcpIsOffByDefault() throws Exception {
    McpEndpointCheck.isNotThere(server);
  }

  @Test
  @DisplayName("the API needs a token, and the token from a login opens it")
  void tokenOpensTheApi() throws Exception {
    assertThat(send(to("/camelbee/routes")).statusCode()).isEqualTo(401);

    String login = send(to("/camelbee/auth/login").header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(
        "{\"username\":\"camelbee\",\"password\":\"s3cret\"}"))).body();
    String token = login.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");

    HttpResponse<String> routes = send(to("/camelbee/routes").header("Authorization", "Bearer " + token));
    assertThat(routes.statusCode()).isEqualTo(200);
    // the marker HostilePaths looks for, so that test cannot pass by searching for the wrong text
    assertThat(routes.body()).contains("\"routes\":[").contains("pingRoute");
  }

  @Test
  @DisplayName("no odd spelling of any endpoint reads, changes or deletes anything without a token")
  void hostilePathsStayClosed() throws Exception {
    assertThat(HostilePaths.findOpen(server, "")).isEmpty();
  }

  @Test
  @DisplayName("another site cannot use up the login attempts, because it can only send text/plain")
  void textPlainLoginsAreNotCounted() throws Exception {
    for (int i = 0; i < 6; i++) {
      assertThat(send(to("/camelbee/auth/login").header("Content-Type", "text/plain")
          .POST(HttpRequest.BodyPublishers.ofString("{}"))).statusCode()).isEqualTo(415);
    }
    tokenOpensTheApi();
  }

  @Test
  @DisplayName("a browser on the configured origin can preflight, and can read a 401")
  void configuredOriginWorksWithLoginOn() throws Exception {
    HttpResponse<String> refused = send(to("/camelbee/routes").header("Origin", ORIGIN));
    assertThat(refused.statusCode()).isEqualTo(401);
    assertThat(refused.headers().firstValue("Access-Control-Allow-Origin")).contains(ORIGIN);

    HttpResponse<String> preflight = send(to("/camelbee/routes").header("Origin", ORIGIN)
        .header("Access-Control-Request-Method", "GET").header("Access-Control-Request-Headers", "authorization")
        .method("OPTIONS", HttpRequest.BodyPublishers.noBody()));
    assertThat(preflight.statusCode()).isBetween(200, 204);
    assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).contains(ORIGIN);
  }
}
