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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Redacts the text of sensitive XML elements, {@code <key ...>value</key>}, namespaced or not.
 *
 * <p>A scanner rather than one regular expression, for two reasons. The value may be wrapped in
 * CDATA or sit beside a comment, and a pattern that stops at the next {@code <} never saw those, so
 * {@code <password><![CDATA[...]]></password>} went out in the clear. And a single pattern has to
 * search for the closing {@code >} again from every {@code <}, which is quadratic on malformed
 * markup: 100 KB of unclosed tags held the calling thread for seconds.
 *
 * <p>Only leaf elements are redacted: one that contains a nested element is not descended into, as
 * {@link Masker} documents.
 */
final class XmlElementRedactor {

  private static final String CDATA_START = "<![CDATA[";
  private static final String COMMENT_START = "<!--";

  /** An opening tag up to the end of its name - group 1 is the local name, without any prefix. */
  private static final Pattern OPENING_NAME = Pattern.compile(
      "<\\s*(?:" + Masker.KEY + ":)?(" + Masker.KEY + ")");

  /** A whole closing tag - group 1 is the local name, without any prefix. */
  private static final Pattern CLOSING_TAG = Pattern.compile(
      "</\\s*(?:" + Masker.KEY + ":)?(" + Masker.KEY + ")\\s*>");

  private XmlElementRedactor() {
    // static helper
  }

  /**
   * Replaces the content of every sensitive leaf element with {@link Masker#MASK}.
   *
   * @param input     the document, or any text that may contain one.
   * @param sensitive decides, from the local name, whether an element must be redacted.
   * @return the redacted text; the same instance when nothing was sensitive.
   */
  static String redact(String input, Predicate<String> sensitive) {
    // nothing can be redacted without a closing tag, and this runs for every traced message
    if (!input.contains("</")) {
      return input;
    }

    final Matcher opening = OPENING_NAME.matcher(input);
    final Matcher closing = CLOSING_TAG.matcher(input);
    final ContentScanner content = new ContentScanner(input);
    final StringBuilder redacted = new StringBuilder();

    int copiedTo = 0;
    int from = 0;
    // what follows the tag ending at tagEnd; kept because unclosed tags all share the same one
    int tagEnd = -1;
    int contentEnd = -1;
    boolean closed = false;

    while (opening.find(from)) {
      from = opening.end();

      if (!sensitive.test(opening.group(1))) {
        continue;
      }

      if (tagEnd < from) {
        tagEnd = input.indexOf('>', from);
        if (tagEnd < 0) {
          break;
        }
        contentEnd = content.contentEnd(tagEnd + 1);
        closed = closing.region(contentEnd, input.length()).lookingAt();
      }

      if (closed && closing.group(1).equalsIgnoreCase(opening.group(1))) {
        redacted.append(input, copiedTo, tagEnd + 1).append(Masker.MASK);
        copiedTo = contentEnd;
        from = closing.end();
      }
    }

    return copiedTo == 0 ? input : redacted.append(input, copiedTo, input.length()).toString();
  }

  /**
   * Finds where the content of an element ends, skipping CDATA sections and comments.
   *
   * <p>Remembers what it has already scanned. A section can itself contain text that looks like
   * further elements and sections, and rescanning from each of those would be quadratic again.
   */
  private static final class ContentScanner {

    private final String input;
    private final Terminator cdataEnd;
    private final Terminator commentEnd;
    /** Content end by the position just after a section, for every section skipped so far. */
    private final Map<Integer, Integer> resolved = new HashMap<>();

    ContentScanner(String input) {
      this.input = input;
      this.cdataEnd = new Terminator(input, "]]>");
      this.commentEnd = new Terminator(input, "-->");
    }

    /** Index of the first {@code <} that is real markup, or the input length when there is none. */
    int contentEnd(int from) {
      final List<Integer> passed = new ArrayList<>();
      int position = from;
      Integer end = null;

      while (end == null) {
        final int next = input.indexOf('<', position);

        if (next < 0) {
          end = input.length();
        } else if (input.startsWith(CDATA_START, next)) {
          position = cdataEnd.endAfter(next + CDATA_START.length());
        } else if (input.startsWith(COMMENT_START, next)) {
          position = commentEnd.endAfter(next + COMMENT_START.length());
        } else {
          end = next;
        }

        if (end == null) {
          end = resolved.get(position);
          passed.add(position);
        }
      }

      for (Integer section : passed) {
        resolved.put(section, end);
      }
      return end;
    }
  }

  /** Finds the next occurrence of one terminator, reusing the last answer while it still holds. */
  private static final class Terminator {

    private final String input;
    private final String text;
    private int searchedFrom = -1;
    private int foundAt = -1;

    Terminator(String input, String text) {
      this.input = input;
      this.text = text;
    }

    /** Index just past the next terminator, or the input length when the section never ends. */
    int endAfter(int from) {
      if (from < searchedFrom || from > foundAt) {
        final int index = input.indexOf(text, from);
        searchedFrom = from;
        foundAt = index < 0 ? input.length() : index;
      }
      return Math.min(foundAt + text.length(), input.length());
    }
  }
}
