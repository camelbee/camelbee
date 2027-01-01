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

package org.camelbee.recorder;

import java.util.ArrayList;
import java.util.List;
import org.apache.camel.util.json.JsonObject;

/**
 * How an event looks in the log: a marker, and the event as JSON, in the text of a log message. Only
 * that text is needed to read it back, whatever a log system makes of the other fields.
 *
 * <p>Container runtimes split lines at 16 KB, and not every collector joins them again. So a line
 * stays well below that, also after a JSON log layout has escaped it once more. What does not fit
 * goes on in lines of its own.
 */
final class EventFormat {

  /** What every line starts with, and what to search for. */
  static final String MARKER = "camelbee-event ";

  /** Goes up when a reader of the old version would misread the new one. */
  static final int VERSION = 1;

  static final String FORMAT = "v";
  static final String KIND = "kind";
  static final String KIND_STEP = "step";
  static final String KIND_PART = "part";
  static final String KIND_ROUTES = "routes";

  static final String SERVICE = "svc";
  static final String SERVICE_VERSION = "ver";
  static final String INSTANCE = "inst";
  static final String SEQUENCE = "seq";
  static final String TIME = "ts";
  static final String TRANSACTION = "tx";
  static final String REQUEST = "req";
  static final String CALLER_REQUEST = "callerReq";
  static final String EXCHANGE = "ex";
  static final String PARENT_EXCHANGE = "parentEx";
  static final String EVENT = "event";
  static final String TYPE = "type";
  static final String ROUTE = "route";
  static final String ENDPOINT = "endpoint";
  static final String ENDPOINT_ID = "endpointId";
  static final String MILLIS = "ms";
  static final String ERROR = "error";
  static final String HEADERS = "headers";
  static final String BODY = "body";
  static final String BODY_SIZE = "bodySize";
  static final String TOPOLOGY = "topo";
  static final String NAME = "name";
  static final String FRAMEWORK = "framework";
  static final String CAMEL_VERSION = "camel";
  static final String ROUTES = "routes";

  /** In the first line: how many lines follow. In such a line: which one it is, from 1. */
  static final String PARTS = "parts";
  static final String PART = "part";
  static final String DATA = "data";

  /** Longest line in bytes, as it ends up in a JSON log. */
  static final int MAX_LINE = 12_000;

  /** What a part may take for its data; the rest is for its other fields. */
  private static final int MAX_DATA = 10_500;

  /** A character that is written as an escape sequence, or takes several bytes. */
  private static final int ESCAPED = 8;

  private EventFormat() {
  }

  /**
   * Writes an event as one line, or as several when it is long.
   *
   * @param head   the fields that are always in the first line, so that it can be searched.
   * @param values the fields that can be long.
   * @return the lines.
   */
  static List<String> lines(JsonObject head, JsonObject values) {
    final JsonObject complete = new JsonObject(head);
    complete.putAll(values);
    final String line = MARKER + complete.toJson();
    if (size(line, 1) <= MAX_LINE) {
      return List.of(line);
    }

    final List<String> data = split(values.toJson());
    final List<String> lines = new ArrayList<>();
    final JsonObject first = new JsonObject(head);
    first.put(PARTS, data.size());
    lines.add(MARKER + first.toJson());
    for (int i = 0; i < data.size(); i++) {
      final JsonObject part = new JsonObject();
      part.put(FORMAT, VERSION);
      part.put(KIND, KIND_PART);
      for (String field : List.of(SERVICE, INSTANCE, SEQUENCE, TRANSACTION, TOPOLOGY)) {
        if (head.get(field) != null) {
          part.put(field, head.get(field));
        }
      }
      part.put(PART, i + 1);
      part.put(DATA, data.get(i));
      lines.add(MARKER + part.toJson());
    }
    return lines;
  }

  private static List<String> split(String text) {
    final List<String> parts = new ArrayList<>();
    int start = 0;
    int size = 0;
    for (int i = 0; i < text.length(); i++) {
      final int next = size(text.charAt(i), 2);
      // never between the two halves of one character, such as an emoji
      if (size + next > MAX_DATA && !Character.isLowSurrogate(text.charAt(i))) {
        parts.add(text.substring(start, i));
        start = i;
        size = 0;
      }
      size += next;
    }
    parts.add(text.substring(start));
    return parts;
  }

  private static int size(String text, int escapes) {
    int size = 0;
    for (int i = 0; i < text.length(); i++) {
      size += size(text.charAt(i), escapes);
    }
    return size;
  }

  /** The most bytes a character can take after it was put in a JSON text one or more times. */
  private static int size(char c, int escapes) {
    if (c == '"' || c == '\\') {
      return 1 << escapes;
    }
    if (c == '/') {
      return 1 + (1 << (escapes - 1));
    }
    return c < ' ' || c > '~' ? ESCAPED : 1;
  }
}
