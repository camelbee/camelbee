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

package org.camelbee.security;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Which request paths the guard applies to, shared by the Quarkus and Spring Boot filters so they
 * cannot drift. Standalone guards its own router's routes instead, and uses only the token helpers.
 *
 * <p>Two things must stay reachable without a token, for opposite reasons. The login endpoint,
 * because a caller has no token yet. And the UI shell - {@code index.html} and its assets - because
 * a browser has to load the application before it can show a login form. Serving the shell discloses
 * only that CamelBee is installed; every byte of data sits behind the paths listed here.
 */
public final class AuthPaths {

  public static final String AUTHORIZATION_HEADER = "Authorization";

  public static final String BEARER_PREFIX = "Bearer ";

  /** Carries the rolling token back, so an active caller's idle window keeps moving. */
  public static final String REFRESHED_TOKEN_HEADER = "X-CamelBee-Token";

  /**
   * The data endpoints. Everything here needs a token; anything not here does not.
   *
   * <p>Listed one by one rather than derived from the request by stripping a base path, so that a
   * new endpoint is protected only when someone adds it here deliberately - the opposite default
   * would silently expose a path that no longer matched a pattern.
   */
  private static final List<String> PROTECTED_PATHS = List.of(
      "/camelbee/routes",
      "/camelbee/messages",
      "/camelbee/tracer",
      "/camelbee/ui/");

  /** Servers decode once; the extra rounds only make the guard stricter, and bound the work. */
  private static final int MAX_DECODE_ROUNDS = 3;

  private AuthPaths() {
  }

  /**
   * Whether a request path requires a token.
   *
   * <p>The guard sees the path as the client wrote it, while the framework cleans it up before it
   * picks an endpoint. {@code /camelbee;x=1/routes}, {@code //camelbee/routes} and
   * {@code /camelbee/%72outes} can all reach {@code /camelbee/routes}, so the path is cleaned the
   * same way before it is compared. It is searched rather than matched from the start, because
   * under a context path or root path it begins with something else, as in
   * {@code /app/camelbee/routes}. Where runtimes differ this errs towards asking for a token, so an
   * application's own path that contains one of these, as in {@code /camelbee/routes-export}, needs
   * one too.
   *
   * @param path the request path, possibly null.
   * @return true when the path is one of the data endpoints.
   */
  public static boolean isProtected(String path) {
    if (path == null) {
      return false;
    }
    // Both orders, because servers differ: /camelbee;a%2Fmessages is /camelbee to one that drops the
    // parameter first, and /camelbee/messages to one that decodes first.
    return containsProtectedPath(canonicalize(path, true)) || containsProtectedPath(canonicalize(path, false));
  }

  private static boolean containsProtectedPath(String canonical) {
    return PROTECTED_PATHS.stream().anyMatch(canonical::contains);
  }

  /**
   * Reduces the spellings of a path to one: no matrix parameters, percent-encoding, backslashes,
   * empty or dot segments, and lower case.
   *
   * @param path            the path as the client sent it.
   * @param parametersFirst whether matrix parameters are dropped before decoding or after it.
   */
  private static String canonicalize(String path, boolean parametersFirst) {
    String current = path;
    for (int round = 0; round < MAX_DECODE_ROUNDS; round++) {
      final String decoded = percentDecode(parametersFirst ? removeMatrixParameters(current) : current);
      if (decoded.equals(current)) {
        break;
      }
      current = decoded;
    }

    final Deque<String> segments = new ArrayDeque<>();
    for (String segment : removeMatrixParameters(current.replace('\\', '/')).split("/")) {
      if ("..".equals(segment)) {
        segments.pollLast();
      } else if (!segment.isEmpty() && !".".equals(segment)) {
        segments.addLast(segment);
      }
    }
    return ("/" + String.join("/", segments)).toLowerCase(Locale.ROOT);
  }

  /** Drops everything from a {@code ;} up to the next slash. */
  private static String removeMatrixParameters(String path) {
    final StringBuilder result = new StringBuilder(path.length());
    boolean inParameter = false;
    for (int i = 0; i < path.length(); i++) {
      final char c = path.charAt(i);
      if (c == '/') {
        inParameter = false;
      } else if (c == ';') {
        inParameter = true;
      }
      if (!inParameter) {
        result.append(c);
      }
    }
    return result.toString();
  }

  /**
   * Decodes {@code %XX} escapes and leaves malformed ones as they are, where {@code URLDecoder}
   * would throw. One char per byte is enough: the paths compared against are plain ASCII.
   */
  private static String percentDecode(String path) {
    final StringBuilder result = new StringBuilder(path.length());
    for (int i = 0; i < path.length(); i++) {
      final char c = path.charAt(i);
      if (c == '%' && i + 2 < path.length()) {
        final int high = Character.digit(path.charAt(i + 1), 16);
        final int low = Character.digit(path.charAt(i + 2), 16);
        if (high >= 0 && low >= 0) {
          result.append((char) (high * 16 + low));
          i += 2;
          continue;
        }
      }
      result.append(c);
    }
    return result.toString();
  }

  /**
   * Extracts the token from an Authorization header.
   *
   * @param header the header value, possibly null.
   * @return the token, or null when the header is missing or not a bearer token.
   */
  public static String bearerToken(String header) {
    if (header == null || !header.startsWith(BEARER_PREFIX)) {
      return null;
    }
    return header.substring(BEARER_PREFIX.length());
  }
}
