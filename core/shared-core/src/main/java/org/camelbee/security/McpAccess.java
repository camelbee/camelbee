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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides whether a request may use the MCP endpoint, which AI agents connect to.
 *
 * <p>The token is separate from the UI login, for two reasons. A UI session ends after some hours,
 * which an agent's configuration cannot follow. And a token of its own can be replaced without
 * locking people out. It is required even when {@code camelbee.auth-enabled} is false.
 */
public class McpAccess {

  /** How a request is answered. */
  public enum Decision {
    ALLOWED,
    /** The request comes from a web page. */
    FORBIDDEN,
    /** No token, or not the right one. */
    UNAUTHORIZED,
    /** Too many wrong tokens from this client; the token was not looked at. */
    BLOCKED
  }

  private static final Logger LOGGER = LoggerFactory.getLogger(McpAccess.class);

  private static final int RECOMMENDED_TOKEN_LENGTH = 24;

  private final byte[] token;

  private final LoginThrottle throttle = new LoginThrottle();

  /**
   * Constructor.
   *
   * @param token the token an agent has to send. Blank generates one and logs it, so that switching
   *              MCP on never means an open endpoint.
   */
  public McpAccess(String token) {
    final String used;
    if (token == null || token.isBlank()) {
      used = UUID.randomUUID().toString();
      LOGGER.warn("CamelBee MCP server is protected. Generated token: {}", used);
      LOGGER.warn("Set camelbee.mcp.token (or CAMELBEE_MCP_TOKEN) to use your own. Without it the "
          + "token changes with every restart, and every replica has another one.");
    } else {
      used = token.trim();
      if (used.length() < RECOMMENDED_TOKEN_LENGTH) {
        LOGGER.warn("camelbee.mcp.token is short. Use a random one of at least {} characters.",
            RECOMMENDED_TOKEN_LENGTH);
      }
    }
    this.token = used.getBytes(StandardCharsets.UTF_8);
  }

  /**
   * Checks one request.
   *
   * @param origin        the {@code Origin} header, or null.
   * @param authorization the {@code Authorization} header, or null.
   * @param client        the address the request came from, or null when unknown.
   * @return the decision.
   */
  public Decision check(String origin, String authorization, String client) {
    return check(origin, authorization, client, System.currentTimeMillis());
  }

  Decision check(String origin, String authorization, String client, long now) {
    /*
     Only browsers send an Origin, and agents are not web pages. Comparing it with the Host header
     would not help: a page that points its own domain name to this server has the same value in both.
     */
    if (origin != null) {
      return Decision.FORBIDDEN;
    }

    final String key = LoginThrottle.keyOf(client);
    // One step, or a burst of parallel attempts would all be checked before the first one is counted.
    synchronized (throttle) {
      if (throttle.isBlocked(key, now)) {
        return Decision.BLOCKED;
      }
      final String candidate = AuthPaths.bearerToken(authorization);
      if (candidate == null) {
        return Decision.UNAUTHORIZED; // nothing was guessed, so nothing is counted
      }
      if (MessageDigest.isEqual(token, candidate.getBytes(StandardCharsets.UTF_8))) {
        throttle.succeeded(key);
        return Decision.ALLOWED;
      }
      throttle.failed(key, now);
    }
    LOGGER.warn("CamelBee: wrong MCP token from {}", key);
    return Decision.UNAUTHORIZED;
  }
}
