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

package org.camelbee.config;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a size such as {@code 50MB} from the configuration, the same way on every runtime.
 */
public final class DataSize {

  private static final Pattern SIZE = Pattern.compile("(\\d{1,12})\\s*(B|KB|MB|GB)?", Pattern.CASE_INSENSITIVE);

  private DataSize() {
    // Private constructor
  }

  /**
   * Converts a configured size to bytes. One KB is 1024 bytes; a number without a unit is in bytes.
   *
   * @param key  the name of the setting, for the error message.
   * @param size the configured value, for example {@code 50MB}.
   * @return the size in bytes.
   * @throws IllegalArgumentException when the value is not a size.
   */
  public static long parse(String key, String size) {
    final Matcher matcher = SIZE.matcher(size == null ? "" : size.trim());

    if (!matcher.matches()) {
      throw new IllegalArgumentException(
          key + " must be a size such as 50MB, or 0 for no limit, but was: " + size);
    }

    final long value = Long.parseLong(matcher.group(1));
    final String unit = matcher.group(2) == null ? "B" : matcher.group(2).toUpperCase(Locale.ROOT);

    try {
      return Math.multiplyExact(value, switch (unit) {
        case "GB" -> 1024L * 1024 * 1024;
        case "MB" -> 1024L * 1024;
        case "KB" -> 1024L;
        default -> 1L;
      });
    } catch (ArithmeticException e) {
      throw new IllegalArgumentException(key + " is too large: " + size, e);
    }
  }
}
