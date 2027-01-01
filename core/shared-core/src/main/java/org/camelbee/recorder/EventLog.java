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
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.exchange.MessageEventType;
import org.camelbee.debugger.model.exchange.MessageType;
import org.camelbee.debugger.model.route.CamelBeeContext;

/**
 * Reads back what {@link EventRecorder} wrote. Lines may come in any order, more than once, and with
 * others in between; some may be missing.
 *
 * <p>Anybody who gets a text into a log can make up an event. So everything in it is data: a line that
 * is not understood is counted and left out, and never stops the rest. Not safe for several threads.
 */
public final class EventLog {

  /** One line: the copy of the application that wrote it, and its number there. */
  private record Key(String service, String instance, long sequence) {
  }

  private final Map<Key, JsonObject> heads = new LinkedHashMap<>();
  private final Map<Key, Map<Integer, String>> parts = new HashMap<>();
  private int unreadable;

  /**
   * Adds the text of one log message.
   *
   * @param text the text, with anything in front of the event.
   * @return false when there is no event in it.
   */
  public boolean add(String text) {
    final int start = text == null ? -1 : text.indexOf(EventFormat.MARKER + "{");
    if (start < 0) {
      return false;
    }
    final boolean kept = read(text.substring(start + EventFormat.MARKER.length()).strip());
    if (!kept) {
      unreadable++;
    }
    return kept;
  }

  private boolean read(String event) {
    try {
      return Jsoner.deserialize(event) instanceof JsonObject json && keep(json);
    } catch (DeserializationException | RuntimeException e) {
      // a line that was cut or changed; the caller counts it
      return false;
    }
  }

  private boolean keep(JsonObject json) {
    final Long format = number(json, EventFormat.FORMAT);
    final Long sequence = number(json, EventFormat.SEQUENCE);
    final String kind = text(json, EventFormat.KIND);
    if (format == null || format > EventFormat.VERSION || sequence == null || kind == null) {
      return false;
    }
    final Key key = new Key(text(json, EventFormat.SERVICE), text(json, EventFormat.INSTANCE), sequence);
    switch (kind) {
      case EventFormat.KIND_PART -> {
        final Long part = number(json, EventFormat.PART);
        final String data = text(json, EventFormat.DATA);
        if (part == null || data == null) {
          return false;
        }
        parts.computeIfAbsent(key, k -> new TreeMap<>()).putIfAbsent(part.intValue(), data);
      }
      case EventFormat.KIND_ROUTES -> heads.putIfAbsent(key, json);
      case EventFormat.KIND_STEP -> {
        if (step(key, json) == null) {
          return false;
        }
        heads.putIfAbsent(key, json);
      }
      default -> {
        return false;
      }
    }
    return true;
  }

  /** How many lines looked like an event but could not be read, for example because they were cut. */
  public int unreadable() {
    return unreadable;
  }

  /** All steps. Those of one copy of an application are in the order it wrote them, all others by time. */
  public List<RecordedStep> steps() {
    final Map<String, List<RecordedStep>> byInstance = new LinkedHashMap<>();
    heads.forEach((key, json) -> {
      if (EventFormat.KIND_STEP.equals(json.get(EventFormat.KIND))) {
        byInstance.computeIfAbsent(key.service() + '\n' + key.instance(), k -> new ArrayList<>()).add(step(key, json));
      }
    });
    record Timed(long time, RecordedStep step) {
    }

    final List<Timed> all = new ArrayList<>();
    byInstance.values().forEach(steps -> {
      steps.sort(Comparator.comparingLong(RecordedStep::sequence));
      // two threads can take a number and a time in a different order; the number decides
      long time = Long.MIN_VALUE;
      for (RecordedStep step : steps) {
        time = Math.max(time, Long.parseLong(step.message().getTimeStamp()));
        all.add(new Timed(time, step));
      }
    });
    // stable, so steps of one copy with the same time keep their order
    all.sort(Comparator.comparingLong(Timed::time));
    return withIds(all.stream().map(Timed::step).toList());
  }

  /** A call from Java code, by a ProducerTemplate, is written before CamelBee has made the ids. */
  private static List<RecordedStep> withIds(List<RecordedStep> steps) {
    final Map<List<String>, RecordedStep> known = new HashMap<>();
    steps.stream().filter(step -> step.requestId() != null).forEach(step -> known.putIfAbsent(exchange(step), step));
    return steps.stream().map(step -> {
      final RecordedStep other = known.get(exchange(step));
      if (step.requestId() != null || other == null) {
        return step;
      }
      return new RecordedStep(step.service(), step.version(), step.instance(), step.sequence(),
          step.transactionId() != null ? step.transactionId() : other.transactionId(), other.requestId(),
          other.callerRequestId(), step.topology(), step.bodySize(), step.complete(), step.message());
    }).toList();
  }

  private static List<String> exchange(RecordedStep step) {
    return Arrays.asList(step.service(), step.instance(), step.message().getExchangeId());
  }

  /** The route diagrams that were found completely, by the name the steps use for them. */
  public Map<String, CamelBeeContext> topologies() {
    final Map<String, CamelBeeContext> result = new LinkedHashMap<>();
    heads.forEach((key, json) -> {
      final String topology = text(json, EventFormat.TOPOLOGY);
      if (!EventFormat.KIND_ROUTES.equals(json.get(EventFormat.KIND)) || topology == null) {
        return;
      }
      final JsonObject values = values(key, json);
      if (values != null) {
        result.putIfAbsent(topology, new CamelBeeContext(RoutesJson.read(values.get(EventFormat.ROUTES)),
            text(json, EventFormat.NAME), null, null, null, text(json, EventFormat.FRAMEWORK),
            text(json, EventFormat.CAMEL_VERSION)));
      }
    });
    return result;
  }

  /** The fields that can be long, or null when a part of them is missing. */
  private JsonObject values(Key key, JsonObject head) {
    final Long count = number(head, EventFormat.PARTS);
    if (count == null) {
      return head;
    }
    final Map<Integer, String> found = parts.getOrDefault(key, Map.of());
    final StringBuilder text = new StringBuilder();
    for (int i = 1; i <= count; i++) {
      if (found.get(i) == null) {
        return null;
      }
      text.append(found.get(i));
    }
    try {
      return Jsoner.deserialize(text.toString()) instanceof JsonObject values ? values : null;
    } catch (DeserializationException | RuntimeException e) {
      return null;
    }
  }

  /** The step, or null when something is missing that every step has. */
  private RecordedStep step(Key key, JsonObject json) {
    final Long time = number(json, EventFormat.TIME);
    final String exchange = text(json, EventFormat.EXCHANGE);
    final MessageEventType event = constant(MessageEventType.class, text(json, EventFormat.EVENT));
    final MessageType type = constant(MessageType.class, text(json, EventFormat.TYPE));
    if (time == null || exchange == null || event == null || type == null) {
      return null;
    }
    final JsonObject found = values(key, json);
    final JsonObject values = found != null ? found : new JsonObject();
    final Long millis = number(json, EventFormat.MILLIS);
    final Long bodySize = number(values, EventFormat.BODY_SIZE);

    final Message message = new Message(exchange, event, text(values, EventFormat.BODY),
        text(values, EventFormat.HEADERS), text(json, EventFormat.ROUTE), text(json, EventFormat.ENDPOINT),
        text(json, EventFormat.ENDPOINT_ID), type, text(values, EventFormat.ERROR), millis == null ? 0 : millis, time);
    message.setParentExchangeId(text(json, EventFormat.PARENT_EXCHANGE));
    return new RecordedStep(key.service(), text(json, EventFormat.SERVICE_VERSION), key.instance(), key.sequence(),
        text(json, EventFormat.TRANSACTION), text(json, EventFormat.REQUEST), text(json, EventFormat.CALLER_REQUEST),
        text(json, EventFormat.TOPOLOGY), bodySize == null ? 0 : bodySize.intValue(), found != null, message);
  }

  private static <E extends Enum<E>> E constant(Class<E> type, String name) {
    for (E value : type.getEnumConstants()) {
      if (value.name().equals(name)) {
        return value;
      }
    }
    return null;
  }

  private static String text(JsonObject json, String name) {
    return json.get(name) instanceof String text ? text : null;
  }

  private static Long number(JsonObject json, String name) {
    return json.get(name) instanceof Number number ? number.longValue() : null;
  }
}
