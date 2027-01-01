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
import org.apache.camel.main.Main;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The setting that closes the screens, in a running application. */
class OpenPathsIntegrationTest {

  private static int status(int port, String path) throws Exception {
    return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Accept", "text/html,*/*").build(), HttpResponse.BodyHandlers.discarding()).statusCode();
  }

  @Test
  @DisplayName("ui-enabled=false closes only the screens")
  void closesScreens() throws Exception {
    final int port;
    try (ServerSocket socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    final Main main = new Main();
    main.addOverrideProperty("camel.management.port", String.valueOf(port));
    main.addOverrideProperty("camelbee.context-enabled", "true");
    main.addOverrideProperty("camelbee.ui-enabled", "false");
    CamelBee.register(main);
    main.start();
    try {
      for (String path : new String[]{"/camelbee/index.html", "/camelbee/", "/camelbee/settings"}) {
        assertThat(status(port, path)).as(path).isEqualTo(404);
      }
      assertThat(status(port, "/camelbee/auth/status")).isEqualTo(200);
      assertThat(status(port, "/camelbee/routes")).isEqualTo(401);
    } finally {
      main.stop();
    }
  }
}
