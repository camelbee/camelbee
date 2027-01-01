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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.exchange.MessageEventType;
import org.camelbee.debugger.model.exchange.MessageType;

/**
 * Puts the recorded messages of a request together: which answer belongs to which step, and which
 * exchanges belong to one flow.
 *
 * <p>The UI does the same in {@code waterfall.ts} and {@code messageMatching.ts}. Both are tested
 * with the messages in {@code flows/messages.json}, so that they keep giving the same answer.
 */
final class Flows {

  private Flows() {
  }

  /** One step: a message that was sent, and its answer. One of them can be missing, not both. */
  record Step(Message request, Message response) {

    /** The most complete of the two. */
    Message message() {
      return response != null ? response : request;
    }

    /** The message that decides the place of the step: the one that was recorded first. */
    Message first() {
      return request != null ? request : response;
    }

    boolean failed() {
      return response != null && response.getMessageType() == MessageType.ERROR_RESPONSE;
    }

    long timeTaken() {
      return response == null ? 0 : Math.max(0, response.getTimeTaken());
    }
  }

  /**
   * A request and everything it started, in the order it happened.
   *
   * @param exchangeId the exchange it began with.
   * @param messages   all its messages.
   * @param steps      its steps.
   */
  record Flow(String exchangeId, List<Message> messages, List<Step> steps) {

    boolean failed() {
      return steps.stream().anyMatch(Step::failed) || endedWithError();
    }

    /** False for a flow with a failed step that the application handled. */
    boolean endedWithError() {
      return messages.stream().anyMatch(message -> message.getExchangeEventType() == MessageEventType.COMPLETED
          && message.getMessageType() == MessageType.ERROR_RESPONSE);
    }

    boolean completed() {
      return messages.stream().anyMatch(message -> message.getExchangeEventType() == MessageEventType.COMPLETED
          && message.getExchangeId().equals(exchangeId));
    }

    /** The last exception text, or null. */
    String error() {
      String error = null;
      for (Message message : messages) {
        if (message.getException() != null) {
          error = message.getException();
        }
      }
      return error;
    }

    /** The name of the route it came in through, or null. */
    String entryRoute() {
      return messages.stream()
          .filter(message -> message.getExchangeId().equals(exchangeId) && message.getRouteId() != null)
          .findFirst().map(Message::getRouteId).orElse(null);
    }

    long start() {
      return messages.stream().mapToLong(message -> time(message) - message.getTimeTaken()).min().orElse(0);
    }

    long end() {
      return messages.stream().mapToLong(Flows::time).max().orElse(0);
    }
  }

  /** The numbers of all messages from one route, or null from outside, to one endpoint. */
  record Connection(String route, String endpoint, int exchanges, int errors, Long averageMs, Long longestMs, int attempts) {
  }

  static long time(Message message) {
    return Long.parseLong(message.getTimeStamp());
  }

  /** The flows, the newest first. */
  static List<Flow> of(List<Message> messages) {
    final Map<String, String> parents = new HashMap<>();
    messages.forEach(message -> {
      if (parents.get(message.getExchangeId()) == null) {
        parents.put(message.getExchangeId(), message.getParentExchangeId());
      }
    });

    final Map<String, String> roots = new HashMap<>();
    final Map<String, List<Message>> byRoot = new LinkedHashMap<>();
    for (Message message : messages) {
      final String root = roots.computeIfAbsent(message.getExchangeId(), id -> rootOf(id, parents));
      byRoot.computeIfAbsent(root, id -> new ArrayList<>()).add(message);
    }

    final List<Flow> flows = new ArrayList<>();
    byRoot.forEach((root, own) -> flows.add(new Flow(root, own, stepsOf(own))));
    Collections.reverse(flows);
    return flows;
  }

  /** A parent without messages, for example because it was not recorded, does not hide its child. */
  private static String rootOf(String exchangeId, Map<String, String> parents) {
    final Set<String> seen = new HashSet<>();
    String current = exchangeId;
    while (seen.add(current)) {
      final String parent = parents.get(current);
      if (parent == null || !parents.containsKey(parent)) {
        break;
      }
      current = parent;
    }
    return current;
  }

  /**
   * Pairs each message with its answer. An answer belongs to the last one without an answer that
   * the same exchange sent to the same endpoint, so every retry is a step of its own.
   */
  static List<Step> stepsOf(List<Message> messages) {
    final Map<String, List<Integer>> open = new HashMap<>();
    final List<Step> steps = new ArrayList<>();

    for (Message message : messages) {
      if (message.getEndpoint() == null) {
        continue;
      }
      final List<Integer> waiting = open.computeIfAbsent(
          message.getExchangeId() + '\n' + message.getEndpoint(), key -> new ArrayList<>());

      if (message.getExchangeEventType() == MessageEventType.SENDING) {
        waiting.add(steps.size());
        steps.add(new Step(message, null));
      } else if (message.getExchangeEventType() == MessageEventType.SENT) {
        if (waiting.isEmpty()) {
          steps.add(new Step(null, message));
        } else {
          final int index = waiting.remove(waiting.size() - 1);
          steps.set(index, new Step(steps.get(index).request(), message));
        }
      }
    }
    return steps;
  }

  /**
   * The numbers per connection, the slowest first. As in the UI, times of 0 ms do not count for the
   * average, and it is only a retry when the same exchange sent more than once and had an error.
   */
  static List<Connection> connections(List<Message> messages, RouteNames names) {
    final Map<List<String>, List<Message>> groups = new LinkedHashMap<>();
    for (Message message : messages) {
      if (message.getEndpoint() != null && (message.getExchangeEventType() == MessageEventType.SENDING
          || message.getExchangeEventType() == MessageEventType.SENT)) {
        groups.computeIfAbsent(
            Arrays.asList(names.idOf(message.getRouteId()), message.getEndpoint()),
            key -> new ArrayList<>()).add(message);
      }
    }

    final List<Connection> connections = new ArrayList<>();
    groups.forEach((key, group) -> connections.add(connection(key, group)));
    connections.sort(Comparator.comparing(Connection::longestMs, Comparator.nullsFirst(Comparator.naturalOrder())).reversed());
    return connections;
  }

  private static Connection connection(List<String> key, Collection<Message> messages) {
    final Map<String, Integer> requests = new HashMap<>();
    final Set<String> exchanges = new HashSet<>();
    final Set<String> failed = new HashSet<>();
    int errors = 0;
    long total = 0;
    long timed = 0;
    long longest = 0;

    for (Message message : messages) {
      exchanges.add(message.getExchangeId());
      if (message.getMessageType() == MessageType.REQUEST) {
        requests.merge(message.getExchangeId(), 1, Integer::sum);
      } else if (message.getMessageType() == MessageType.ERROR_RESPONSE) {
        errors += 1;
        failed.add(message.getExchangeId());
      }
      if (message.getExchangeEventType() == MessageEventType.SENT && message.getTimeTaken() > 0) {
        total += message.getTimeTaken();
        timed += 1;
        longest = Math.max(longest, message.getTimeTaken());
      }
    }

    final int attempts = failed.stream().mapToInt(id -> requests.getOrDefault(id, 0)).max().orElse(0);
    return new Connection(key.get(0), key.get(1), exchanges.size(), errors,
        timed == 0 ? null : Math.round((double) total / timed), timed == 0 ? null : longest,
        attempts > 1 ? attempts : 0);
  }
}
