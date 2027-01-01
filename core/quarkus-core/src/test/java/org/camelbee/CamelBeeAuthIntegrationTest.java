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

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.spi.Bean;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.inject.Inject;
import jakarta.ws.rs.HttpMethod;
import jakarta.ws.rs.Path;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.camelbee.security.AuthPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Proves the guard is actually in the request path on Quarkus.
 *
 * <p>Mirrors {@code springboot-core}'s test of the same name, assertion for assertion, so a
 * behavioural difference between the two runtimes shows up as one of them failing.
 *
 * <p>The Quarkus half matters for a reason the Spring one does not: the API is JAX-RS but the UI is
 * static content served outside JAX-RS, so the guard is a Vert.x filter rather than a
 * {@code ContainerRequestFilter}. A filter registered at the wrong layer would still let every unit
 * test pass while protecting nothing.
 */
@QuarkusTest
@TestProfile(CamelBeeAuthIntegrationTest.AuthEnabledProfile.class)
class CamelBeeAuthIntegrationTest {

  /** Build-time gating again - see {@code CamelBeeHttpApiIntegrationTest.ApiEnabledProfile}. */
  public static class AuthEnabledProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
      return Map.of(
          "camelbee.context-enabled", "true",
          "camelbee.tracer-enabled", "true",
          "camelbee.auth-enabled", "true",
          "camelbee.username", "camelbee",
          "camelbee.password", "s3cret");
    }
  }

  private static final HttpClient HTTP = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(5)).build();

  @Inject
  BeanManager beanManager;

  private String baseUrl() {
    return "http://localhost:" + System.getProperty("quarkus.http.test-port", "8081");
  }

  private HttpResponse<String> get(String path, String token) throws IOException, InterruptedException {
    HttpRequest.Builder request = HttpRequest.newBuilder()
        .uri(URI.create(baseUrl() + path)).GET();
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> login(String username, String password) throws IOException, InterruptedException {
    return HTTP.send(HttpRequest.newBuilder()
        .uri(URI.create(baseUrl() + "/camelbee/auth/login"))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(
            "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
        .build(), HttpResponse.BodyHandlers.ofString());
  }

  @Test
  @DisplayName("the MCP server for AI agents is off unless it is switched on")
  void mcpIsOffByDefault() throws Exception {
    McpEndpointCheck.isNotThere(baseUrl());
  }

  @Test
  @DisplayName("the topology is not readable without a token")
  void topologyRequiresAToken() throws Exception {
    assertThat(get("/camelbee/routes", null).statusCode()).isEqualTo(401);
  }

  @Test
  @DisplayName("traced messages are not readable without a token")
  void messagesRequireAToken() throws Exception {
    assertThat(get("/camelbee/messages", null).statusCode()).isEqualTo(401);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "/camelbee;x=1/routes",
      "/camelbee;a%2Fb/routes",
      "//camelbee/routes",
      "/camelbee//routes",
      "/camelbee/./routes",
      "/x/../camelbee/routes",
      "/%63amelbee/routes",
      "/camelbee/%72outes",
      "/camelbee/routes;x=1",
      "/camelbee;x=1/messages?index=0&addVersion=-1&resetVersion=-1",
      "/camelbee/%6dessages?index=0&addVersion=-1&resetVersion=-1",
      "//camelbee/messages?index=0&addVersion=-1&resetVersion=-1"
  })
  @DisplayName("a path spelled differently does not get around the login")
  void alternativeSpellingsStayProtected(String path) throws Exception {
    HttpResponse<String> response = get(path, null);

    // 401 from the guard, or 400/404 when the framework itself refuses the spelling - never data
    assertThat(response.statusCode()).isIn(400, 401, 404);
  }

  @Test
  @DisplayName("no odd spelling of any endpoint reads, changes or deletes anything without a token")
  void hostilePathsStayClosed() throws Exception {
    assertThat(HostilePaths.findOpen(baseUrl(), "")).isEmpty();
  }

  private static String fullPath(Method method) {
    Path own = method.getAnnotation(Path.class);
    return ("/" + method.getDeclaringClass().getAnnotation(Path.class).value() + "/" + (own == null ? "" : own.value()))
        .replaceAll("/+", "/");
  }

  @Test
  @DisplayName("every CamelBee endpoint is either protected or listed here as public")
  void everyEndpointIsAccountedFor() {
    Set<String> open = beanManager.getBeans(Object.class, Any.Literal.INSTANCE).stream()
        .map(Bean::getBeanClass)
        .filter(type -> type.getName().startsWith("org.camelbee.") && type.isAnnotationPresent(Path.class))
        .flatMap(type -> Arrays.stream(type.getMethods()))
        .filter(method -> method.isAnnotationPresent(Path.class) || Arrays.stream(method.getAnnotations())
            .anyMatch(annotation -> annotation.annotationType().isAnnotationPresent(HttpMethod.class)))
        .map(CamelBeeAuthIntegrationTest::fullPath)
        .filter(path -> !AuthPaths.isProtected(path))
        .collect(Collectors.toSet());

    assertThat(open).containsExactlyInAnyOrder("/camelbee/auth/login", "/camelbee/auth/status",
        // checks a token of its own, see McpEndpointIntegrationTest
        "/camelbee/mcp");
  }

  @Test
  @DisplayName("tracing cannot be switched on without a token - the API is not read-only")
  void tracerCannotBeArmedWithoutAToken() throws Exception {
    HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder()
        .uri(URI.create(baseUrl() + "/camelbee/tracer/status"))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString("\"ACTIVE\""))
        .build(), HttpResponse.BodyHandlers.ofString());

    assertThat(response.statusCode())
        .as("an unauthenticated caller must not be able to start capturing traffic")
        .isEqualTo(401);
  }

  @Test
  @DisplayName("a wrong password does not yield a token")
  void wrongPasswordIsRejected() throws Exception {
    assertThat(login("camelbee", "wrong").statusCode()).isEqualTo(401);
    assertThat(login("nobody", "s3cret").statusCode()).isEqualTo(401);
  }

  @Test
  @DisplayName("logging in yields a token that opens the API")
  void loginGrantsAccess() throws Exception {
    HttpResponse<String> login = login("camelbee", "s3cret");
    assertThat(login.statusCode()).isEqualTo(200);

    String token = ((JsonObject) Jsoner.deserialize(login.body())).getString("token");
    assertThat(token).isNotEmpty();

    HttpResponse<String> routes = get("/camelbee/routes", token);
    assertThat(routes.statusCode()).isEqualTo(200);
    assertThat(routes.headers().firstValue("X-CamelBee-Token"))
        .as("the rolling token keeps an active session alive")
        .isPresent();
  }

  @Test
  @DisplayName("a garbage token is refused")
  void garbageTokenIsRefused() throws Exception {
    assertThat(get("/camelbee/routes", "not-a-real-token").statusCode()).isEqualTo(401);
  }

  @Test
  @DisplayName("auth status is readable without a token, so the UI knows to show a login form")
  void authStatusIsPublic() throws Exception {
    HttpResponse<String> response = get("/camelbee/auth/status", null);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(((JsonObject) Jsoner.deserialize(response.body())).getBoolean("authEnabled")).isTrue();
  }
}
