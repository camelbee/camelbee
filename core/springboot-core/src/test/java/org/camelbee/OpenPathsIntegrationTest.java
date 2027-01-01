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
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

/** The two settings that close CamelBee, in a running application. */
class OpenPathsIntegrationTest {

  @SpringBootApplication
  static class OpenPathsTestApplication {
  }

  private final HttpClient client = HttpClient.newHttpClient();

  private int status(ConfigurableApplicationContext application, String path) throws Exception {
    final String port = application.getEnvironment().getProperty("local.server.port");
    return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Accept", "text/html,*/*")
        .build(), HttpResponse.BodyHandlers.discarding()).statusCode();
  }

  private static ConfigurableApplicationContext start(boolean context, boolean ui) {
    return SpringApplication.run(OpenPathsTestApplication.class, "--server.port=0",
        "--spring.main.allow-bean-definition-overriding=true", "--camelbee.context-enabled=" + context,
        "--camelbee.ui-enabled=" + ui);
  }

  @Test
  @DisplayName("context-enabled=false closes the screens too, ui-enabled=false only the screens")
  void closes() throws Exception {
    try (ConfigurableApplicationContext application = start(true, true)) {
      assertThat(status(application, "/camelbee/index.html")).isEqualTo(200);
      assertThat(status(application, "/camelbee/routes")).isEqualTo(401);
    }
    try (ConfigurableApplicationContext application = start(true, false)) {
      for (String path : new String[]{"/camelbee/index.html", "/camelbee/", "/camelbee/settings"}) {
        assertThat(status(application, path)).as(path).isEqualTo(404);
      }
      assertThat(status(application, "/camelbee/auth/status")).isEqualTo(200);
      assertThat(status(application, "/camelbee/routes")).isEqualTo(401);
    }
    try (ConfigurableApplicationContext application = start(false, true)) {
      for (String path : new String[]{"/camelbee/index.html", "/camelbee/", "/camelbee/settings", "/camelbee/routes", "/camelbee/auth/status"}) {
        assertThat(status(application, path)).as(path).isEqualTo(404);
      }
    }
  }
}
