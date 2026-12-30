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

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Slows down password guessing: after a few failed logins a client has to wait.
 *
 * <p>Counted per client address, so that one caller guessing does not lock everybody out. Behind a
 * proxy every client can share one address, and then they share the wait too; sessions that are
 * already open are never affected. State is per replica and bounded.
 */
final class LoginThrottle {

  static final int MAX_FAILURES = 5;

  static final long WAIT_MILLIS = 60_000;

  private static final int MAX_CLIENTS = 10_000;

  private static final int MAX_KEY_LENGTH = 64;

  private record Failures(int count, long lastAt) {
  }

  private final Map<String, Failures> byClient = new LinkedHashMap<>() {

    @Override
    protected boolean removeEldestEntry(Map.Entry<String, Failures> eldest) {
      return size() > MAX_CLIENTS;
    }
  };

  /**
   * What a client is counted as: its address, or the /64 network for IPv6, since one client usually
   * owns all of that. Cut short, because behind a proxy the address can be text the client sent.
   */
  static String keyOf(String address) {
    if (address == null) {
      return "unknown";
    }
    if (address.indexOf(':') >= 0) {
      try {
        // A text with a colon is only ever parsed, never looked up in DNS.
        final byte[] bytes = InetAddress.getByName(address).getAddress();
        if (bytes.length == 16) {
          return HexFormat.of().formatHex(bytes, 0, 8) + "/64";
        }
      } catch (UnknownHostException e) {
        return shorten(address); // not an address, so counted as the text it is
      }
    }
    return shorten(address);
  }

  private static String shorten(String text) {
    return text.length() > MAX_KEY_LENGTH ? text.substring(0, MAX_KEY_LENGTH) : text;
  }

  synchronized boolean isBlocked(String client, long now) {
    final Failures failures = byClient.get(client);
    if (failures == null) {
      return false;
    }
    if (now - failures.lastAt() >= WAIT_MILLIS) {
      byClient.remove(client);
      return false;
    }
    return failures.count() >= MAX_FAILURES;
  }

  synchronized void failed(String client, long now) {
    final Failures before = byClient.remove(client);
    byClient.put(client, new Failures(before == null ? 1 : before.count() + 1, now));
  }

  synchronized void succeeded(String client) {
    byClient.remove(client);
  }
}
