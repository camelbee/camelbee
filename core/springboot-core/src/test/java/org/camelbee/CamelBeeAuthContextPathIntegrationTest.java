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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/**
 * The guard has to hold when the application is served under a context path, where the request URI
 * no longer starts with {@code /camelbee}.
 */
@SpringBootTest(
    classes = CamelBeeAuthIntegrationTest.AuthTestApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
// Camel allows one CamelServlet per JVM, so the context has to go before the next class starts its own.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
    "server.servlet.context-path=/app",
    // the older matcher reads paths differently; the default one is covered by CamelBeeAuthIntegrationTest
    "spring.mvc.pathmatch.matching-strategy=ant_path_matcher",
    "camelbee.context-enabled=true",
    "camelbee.tracer-enabled=true",
    "camelbee.auth-enabled=true",
    "camelbee.username=camelbee",
    "camelbee.password=s3cret",
    "camelbee.cors.origins=http://localhost:5173",
    "spring.main.allow-bean-definition-overriding=true",
})
class CamelBeeAuthContextPathIntegrationTest {

  private static final HttpClient HTTP = HttpClient.newHttpClient();

  @LocalServerPort
  private int port;

  private int status(String path) throws Exception {
    return HTTP.send(HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString()).statusCode();
  }

  @Test
  @DisplayName("the API needs a token under a context path too")
  void apiRequiresATokenUnderContextPath() throws Exception {
    assertThat(status("/app/camelbee/routes")).isEqualTo(401);
    assertThat(status("/app/camelbee/messages?index=0&addVersion=-1&resetVersion=-1")).isEqualTo(401);
  }

  @Test
  @DisplayName("no odd spelling of any endpoint reads, changes or deletes anything without a token")
  void hostilePathsStayClosed() throws Exception {
    assertThat(HostilePaths.findOpen("http://localhost:" + port, "/app")).isEmpty();
  }

  @Test
  @DisplayName("a token opens the API under a context path, so the 401s above are for real endpoints")
  void tokenOpensTheApi() throws Exception {
    HttpRequest login = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/app/camelbee/auth/login"))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"camelbee\",\"password\":\"s3cret\"}"))
        .build();
    String token = HTTP.send(login, HttpResponse.BodyHandlers.ofString()).body()
        .replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");

    HttpRequest routes = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/app/camelbee/routes"))
        .header("Authorization", "Bearer " + token).GET().build();
    HttpResponse<String> response = HTTP.send(routes, HttpResponse.BodyHandlers.ofString());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"routes\":[");
  }

  @Test
  @DisplayName("a browser on the configured origin can preflight, and can read a 401; others cannot")
  void onlyTheConfiguredOriginIsLetIn() throws Exception {
    for (String path : new String[]{"/camelbee/routes", "/camelbee/auth/login"}) {
      HttpResponse<String> allowed = preflight(path, "http://localhost:5173");
      assertThat(allowed.statusCode()).as(path).isBetween(200, 204);
      assertThat(allowed.headers().firstValue("Access-Control-Allow-Origin")).contains("http://localhost:5173");
      assertThat(allowed.headers().firstValue("Access-Control-Allow-Headers").orElse("").toLowerCase())
          .contains("authorization");

      assertThat(preflight(path, "https://www.camelbee.io").headers().firstValue("Access-Control-Allow-Origin"))
          .isEmpty();
    }

    HttpResponse<String> refused = HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/app" + "/camelbee/routes"))
        .header("Origin", "http://localhost:5173").GET().build(), HttpResponse.BodyHandlers.ofString());
    assertThat(refused.statusCode()).isEqualTo(401);
    assertThat(refused.headers().firstValue("Access-Control-Allow-Origin")).contains("http://localhost:5173");
    assertThat(refused.headers().firstValue("Access-Control-Expose-Headers").orElse("").toLowerCase())
        .contains("x-camelbee-token");
  }

  private HttpResponse<String> preflight(String path, String origin) throws Exception {
    return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/app" + path))
        .header("Origin", origin).header("Access-Control-Request-Method", "POST")
        .header("Access-Control-Request-Headers", "authorization,content-type")
        .method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
  }

  @Test
  @DisplayName("the login status stays public under a context path")
  void authStatusStaysPublic() throws Exception {
    assertThat(status("/app/camelbee/auth/status")).isEqualTo(200);
  }
}
