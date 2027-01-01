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

package org.camelbee.logging;

/** The rules for a transaction id that comes from outside. */
public final class TransactionIds {

  /** Long enough for every known format, and short enough for a log line. */
  static final int MAX_LENGTH = 128;

  private TransactionIds() {
  }

  /**
   * Makes a received id safe for the log. Any format is fine, such as a UUID, {@code ORDER-4711} or a
   * trace id; only line breaks and other control characters are removed, and a very long one is cut.
   *
   * @param received the id as received, possibly null.
   * @return the id, or null when nothing is left.
   */
  public static String clean(String received) {
    if (received == null) {
      return null;
    }
    final StringBuilder id = new StringBuilder();
    received.strip().codePoints()
        .filter(c -> !Character.isISOControl(c) && c != 0x2028 && c != 0x2029)
        .limit(MAX_LENGTH)
        .forEach(id::appendCodePoint);
    return id.toString().isBlank() ? null : id.toString();
  }
}
