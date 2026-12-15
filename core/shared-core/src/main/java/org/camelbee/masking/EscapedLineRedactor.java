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

package org.camelbee.masking;

import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Redacts {@code key: value} lines of a text that is carried inside a JSON string, such as a log
 * excerpt or a raw HTTP header block.
 *
 * <p>The line breaks are written out there, as {@code \n}, so to a pattern anchored at line starts
 * the whole text is one line. Each further level of nesting doubles the backslashes of a line break:
 * 1, 2, 4, ... The break in front of a key therefore tells how deep the text is nested, and with
 * that where its lines and the text itself end.
 *
 * <p>A string of a single line is left alone. Read as a line, {@code "password: must not be blank"}
 * would be a secret, and messages like that are what a trace is read for.
 */
final class EscapedLineRedactor {

  /**
   * A key at the start of a line. Group 1 is the backslashes of the line break before it or, on the
   * first line, group 2 those of the quote that opens the text; group 3 is the key.
   */
  private static final Pattern LINE = Pattern.compile(
      "(?<!\\\\)(?:(\\\\++)[nr]|(\\\\*+)\")(?:[ \\t]|\\\\++t)*+(" + Masker.KEY + ")[ \\t]*+:(?:[ \\t]|\\\\++t)*+");

  private EscapedLineRedactor() {
    // static helper
  }

  /**
   * Replaces the value of every sensitive line with {@link Masker#MASK}.
   *
   * @param input     the document, or any text that may contain one.
   * @param sensitive decides, from the key, whether a line must be redacted.
   * @return the redacted text; the same instance when nothing was sensitive.
   */
  static String redact(String input, Predicate<String> sensitive) {
    // without a written-out line break there is only one line, and this runs for every traced message
    if (!input.contains("\\n") && !input.contains("\\r")) {
      return input;
    }

    final Matcher line = LINE.matcher(input);
    final StringBuilder redacted = new StringBuilder();

    int copiedTo = 0;
    int from = 0;

    while (line.find(from)) {
      from = line.end();

      if (!sensitive.test(line.group(3))) {
        continue;
      }

      final boolean firstLine = line.group(1) == null;
      // any backslashes of the text itself come in multiples of twice this, hence the lowest bit
      final int lineBreak = Integer.lowestOneBit(firstLine ? line.group(2).length() + 1 : line.group(1).length());
      final int valueEnd = valueEnd(input, from, lineBreak);

      if (valueEnd > from && (!firstLine || isLineBreak(input, valueEnd))) {
        redacted.append(input, copiedTo, from).append(Masker.MASK);
        copiedTo = valueEnd;
        from = valueEnd;
      }
    }

    return copiedTo == 0 ? input : redacted.append(input, copiedTo, input.length()).toString();
  }

  /**
   * Finds the end of a line: the next line break of the same depth, the end of the text around it,
   * or a real line break, which no JSON string can contain.
   *
   * @param input     the text being redacted.
   * @param from      index of the first character of the value.
   * @param lineBreak number of backslashes a line break has at this depth.
   * @return the index of whatever ends the line, including the backslashes that belong to it.
   */
  private static int valueEnd(String input, int from, int lineBreak) {
    int position = from;

    while (position < input.length()) {
      final int afterBackslashes = skipBackslashes(input, position);
      if (afterBackslashes == input.length()) {
        return afterBackslashes;
      }

      final char next = input.charAt(afterBackslashes);
      final int own = (afterBackslashes - position) % (2 * lineBreak);
      final boolean ends = switch (next) {
        case '\n', '\r' -> true;
        case 'n', 'r' -> own == lineBreak;
        // a quote belonging to the text is escaped once more than the one that ends it
        case '"' -> own != 2 * lineBreak - 1;
        default -> false;
      };

      if (ends) {
        return position;
      }
      position = afterBackslashes + 1;
    }

    return position;
  }

  private static boolean isLineBreak(String input, int position) {
    final int next = skipBackslashes(input, position);
    return next > position && next < input.length() && (input.charAt(next) == 'n' || input.charAt(next) == 'r');
  }

  private static int skipBackslashes(String input, int from) {
    int position = from;
    while (position < input.length() && input.charAt(position) == '\\') {
      position++;
    }
    return position;
  }
}
