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

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Asks a running application for its data in many odd spellings of the API paths, without a token.
 *
 * <p>Comparing paths one by one only covers the spellings somebody thought of. A real server is
 * asked instead, with matrix parameters, encoded characters, dot segments and doubled slashes mixed
 * into the paths, to confirm none of them slips past the login. The seed is fixed, so a failure can
 * be repeated.
 */
final class HostilePaths {

  private static final int VARIANTS = 400;

  private static final String[][] ENDPOINTS = {
      {"GET", "/camelbee/routes", ""},
      {"GET", "/camelbee/messages", "?index=0&addVersion=-1&resetVersion=-1"},
      {"DELETE", "/camelbee/messages", ""},
      {"POST", "/camelbee/tracer/status", ""},
      {"POST", "/camelbee/tracer/filter", ""},
      {"POST", "/camelbee/ui/link", ""},
      {"POST", "/camelbee/ui/code", ""}};

  private static final String[] SEPARATORS = {"//", "/./", "/x/../", "/%2e/", "/x/%2e%2e/", "/;/", "/;a=b/",
      "/x;/../", "/x;a/..;b/", "%2F", "%5C", "/x%2F..%2F"};

  private static final String[] SUFFIXES = {";", ";x=1", ";a%2Fb", ";%2F", "%3Bx", ";jsessionid=1", "%20", "%00", "."};

  /** What the API answers with when a request gets through; none of it occurs in the UI shell. */
  private static final String[] DATA = {"\"routes\":[", "\"messages\":[", "deleted.", "tracing status updated",
      "capture filter ", "codeEnabled"};

  private HostilePaths() {
  }

  /**
   * Sends the variants and returns the ones that were answered with data.
   *
   * @param server the scheme, host and port.
   * @param prefix the context or root path, empty for none.
   * @return a line per request that got past the login, empty when the guard held.
   */
  static List<String> findOpen(String server, String prefix) throws IOException, InterruptedException {
    final HttpClient http = HttpClient.newHttpClient();
    final Random random = new Random(422);
    final List<String> open = new ArrayList<>();

    for (int i = 0; i < VARIANTS; i++) {
      final String[] endpoint = ENDPOINTS[i % ENDPOINTS.length];
      final String path = i < ENDPOINTS.length ? prefix + endpoint[1] : respell(prefix + endpoint[1], random);

      final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(server + path + endpoint[2]));
      if ("POST".equals(endpoint[0])) {
        final boolean json = endpoint[1].endsWith("status");
        request.header("Content-Type", json ? "application/json" : "text/plain")
            .POST(HttpRequest.BodyPublishers.ofString(json ? "\"INACTIVE\"" : ""));
      } else {
        request.method(endpoint[0], HttpRequest.BodyPublishers.noBody());
      }

      final HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
      if (hasData(response.body())) {
        open.add(endpoint[0] + " " + path + " -> " + response.statusCode());
      }
    }
    return open;
  }

  private static boolean hasData(String response) {
    return Arrays.stream(DATA).anyMatch(response::contains);
  }

  private static String respell(String path, Random random) {
    String result = path;
    for (int change = 0; change <= random.nextInt(3); change++) {
      final List<Integer> slashes = new ArrayList<>();
      for (int i = 0; i < result.length(); i++) {
        if (result.charAt(i) == '/') {
          slashes.add(i);
        }
      }
      final int slash = slashes.get(random.nextInt(slashes.size()));
      switch (random.nextInt(3)) {
        case 0 -> result = result.substring(0, slash) + SEPARATORS[random.nextInt(SEPARATORS.length)]
            + result.substring(slash + 1);
        case 1 -> {
          final int end = slash == 0 ? result.length() : slash;
          result = result.substring(0, end) + SUFFIXES[random.nextInt(SUFFIXES.length)] + result.substring(end);
        }
        default -> {
          final int at = random.nextInt(result.length());
          if (Character.isLetter(result.charAt(at)) && (at == 0 || result.charAt(at - 1) != '%')
              && (at < 2 || result.charAt(at - 2) != '%')) {
            result = result.substring(0, at) + "%" + Integer.toHexString(result.charAt(at)) + result.substring(at + 1);
          }
        }
      }
    }
    // a separator at the very start may have replaced the slash that makes this a path
    return result.startsWith("/") ? result : "/" + result;
  }
}
