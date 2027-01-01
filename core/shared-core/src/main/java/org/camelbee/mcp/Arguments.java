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

package org.camelbee.mcp;

import java.math.BigDecimal;
import java.util.Arrays;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * Describes and reads the arguments of a tool. The schema only tells the agent what to send, so
 * every value is checked again when it is read.
 */
final class Arguments {

  private final JsonObject properties = new JsonObject();
  private final JsonArray required = new JsonArray();

  private Arguments() {
  }

  static Arguments schema() {
    return new Arguments();
  }

  Arguments text(String name, String description) {
    return add(name, "string", description);
  }

  /** The text, or null when it is missing or blank. */
  static String text(JsonObject arguments, String name) {
    final Object value = arguments.get(name);
    if (value == null) {
      return null;
    }
    if (!(value instanceof String text)) {
      throw new IllegalArgumentException(name + " must be a text");
    }
    return text.isBlank() ? null : text;
  }

  Arguments number(String name, String description) {
    return add(name, "integer", description);
  }

  /** The number, moved into the allowed range. */
  static int number(JsonObject arguments, String name, int defaultValue, int min, int max) {
    final Long value = number(arguments, name);
    return value == null ? defaultValue : (int) Math.min(max, Math.max(min, value));
  }

  /** The number, or null when it is missing. */
  static Long number(JsonObject arguments, String name) {
    final Object value = arguments.get(name);
    if (value == null) {
      return null;
    }
    if (!(value instanceof Number number)) {
      throw new IllegalArgumentException(name + " must be a number");
    }
    try {
      return new BigDecimal(number.toString()).longValueExact();
    } catch (ArithmeticException | NumberFormatException e) {
      throw new IllegalArgumentException(name + " must be a whole number", e);
    }
  }

  Arguments flag(String name, String description) {
    return add(name, "boolean", description);
  }

  /** The value, or null when it is missing. */
  static Boolean flag(JsonObject arguments, String name) {
    final Object value = arguments.get(name);
    if (value != null && !(value instanceof Boolean)) {
      throw new IllegalArgumentException(name + " must be true or false");
    }
    return (Boolean) value;
  }

  Arguments object(String name, String description) {
    return add(name, "object", description);
  }

  /** A list of objects, each described by its own schema. */
  Arguments list(String name, String description, JsonObject item) {
    add(name, "array", description);
    ((JsonObject) properties.get(name)).put("items", item);
    return this;
  }

  Arguments choice(String name, String description, String... values) {
    add(name, "string", description);
    ((JsonObject) properties.get(name)).put("enum", new JsonArray(Arrays.asList(values)));
    return this;
  }

  Arguments require(String... names) {
    required.addAll(Arrays.asList(names));
    return this;
  }

  JsonObject build() {
    final JsonObject schema = McpTool.noArguments();
    schema.put("properties", properties);
    if (!required.isEmpty()) {
      schema.put("required", required);
    }
    return schema;
  }

  private Arguments add(String name, String type, String description) {
    final JsonObject property = new JsonObject();
    property.put("type", type);
    property.put("description", description);
    properties.put(name, property);
    return this;
  }

  static String requiredText(JsonObject arguments, String name) {
    final String text = text(arguments, name);
    if (text == null) {
      throw new IllegalArgumentException(name + " is missing");
    }
    return text;
  }

  /** At most this many characters, followed by three dots when there were more. */
  static String cut(String text, int max) {
    if (text == null || text.length() <= max) {
      return text;
    }
    // not through the middle of a character that takes two places, such as an emoji
    final int end = max > 0 && Character.isHighSurrogate(text.charAt(max - 1)) ? max - 1 : max;
    return text.substring(0, end) + "...";
  }
}
