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
 * Redacts sensitive fields of JSON that is itself carried as text inside a JSON string, as in
 * <code>{"Message":"{\"password\":\"...\"}"}</code> - the shape an SNS message has when it arrives
 * through SQS.
 *
 * <p>There every quote of the inner document is escaped, so the plain JSON pattern sees one ordinary
 * string and no field. Each further level of nesting escapes the quotes and backslashes of the
 * previous one again, which is why a quote has 1, 3, 7, ... backslashes in front of it. That count
 * is what tells the quotes of one level from those of another, and it is all this relies on: the
 * text is never decoded, so everything that is not redacted stays exactly as it was.
 */
final class EscapedJsonRedactor {

  /** Blanks between the parts of a field, which may be escaped themselves when pretty printed. */
  private static final String BLANKS = "(?:\\s|\\\\++[nrt])*+";

  /**
   * {@code \"key\" :} - groups 1 and 3 are the backslashes before either quote, group 2 is the key.
   * The lookbehind makes group 1 the whole run, and keeps a long run from being tried repeatedly.
   */
  private static final Pattern FIELD = Pattern.compile(
      "(?<!\\\\)(\\\\++)\"(" + Masker.KEY + ")(\\\\++)\"" + BLANKS + ":" + BLANKS);

  /** A value that is not a string, an object or an array. */
  private static final Pattern LITERAL = Pattern.compile("-?\\d[\\d.eE+\\-]*+|true|false|null");

  private EscapedJsonRedactor() {
    // static helper
  }

  /**
   * Replaces the value of every sensitive escaped field with {@link Masker#MASK}.
   *
   * @param input     the document, or any text that may contain one.
   * @param sensitive decides, from the key, whether a field must be redacted.
   * @return the redacted text; the same instance when nothing was sensitive.
   */
  static String redact(String input, Predicate<String> sensitive) {
    // most bodies carry no escaped quote, and this runs for every traced message
    if (!input.contains("\\\"")) {
      return input;
    }

    final Matcher field = FIELD.matcher(input);
    final Matcher literal = LITERAL.matcher(input);
    final StringBuilder redacted = new StringBuilder();

    int copiedTo = 0;
    int from = 0;

    while (field.find(from)) {
      final String escape = field.group(1);

      if (!escape.equals(field.group(3)) || !isNestingDepth(escape.length())) {
        from = field.start(2);
        continue;
      }

      from = field.end();

      if (!sensitive.test(field.group(2))) {
        continue;
      }

      final String quote = escape + '"';

      if (input.startsWith(quote, from)) {
        final int contentStart = from + quote.length();
        final int contentEnd = contentEnd(input, contentStart, escape.length());
        if (contentEnd >= 0) {
          redacted.append(input, copiedTo, contentStart).append(Masker.MASK);
          copiedTo = contentEnd;
          from = contentEnd;
        }
      } else if (literal.region(from, input.length()).lookingAt()) {
        redacted.append(input, copiedTo, from).append(Masker.MASK);
        copiedTo = literal.end();
        from = copiedTo;
      }
    }

    return copiedTo == 0 ? input : redacted.append(input, copiedTo, input.length()).toString();
  }

  /** Whether this many backslashes can stand before a quote: 1, 3, 7, ... - one less than a power of two. */
  private static boolean isNestingDepth(int backslashes) {
    return (backslashes & (backslashes + 1)) == 0;
  }

  /**
   * Finds where a string value ends, not counting its closing quote or the backslashes before it.
   *
   * <p>A quote inside the value is escaped once more than the value's own quotes. The modulo takes
   * out backslashes belonging to the value, which come in multiples of that longer run. Any other
   * count is a quote of an enclosing level, meaning the inner document was cut off: the value ends
   * there as well, rather than being let through because it was never closed.
   *
   * @param input        the text being redacted.
   * @param contentStart index of the first character of the value.
   * @param depth        number of backslashes before the value's own quotes.
   * @return the end of the value, or -1 when no quote follows at all.
   */
  private static int contentEnd(String input, int contentStart, int depth) {
    final int cycle = 2 * (depth + 1);
    int quote = input.indexOf('"', contentStart);

    while (quote >= 0) {
      int backslashes = 0;
      while (quote - backslashes > contentStart && input.charAt(quote - backslashes - 1) == '\\') {
        backslashes++;
      }

      final int own = backslashes % cycle;
      if (own == depth) {
        return quote - depth;
      }
      if (own != cycle - 1) {
        return quote - backslashes;
      }
      quote = input.indexOf('"', quote + 1);
    }

    return -1;
  }
}
