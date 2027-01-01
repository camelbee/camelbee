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
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.exchange.MessageType;

/**
 * A guided review of the application: what an agent wants a person to look at, and what that person
 * thinks of it.
 *
 * <p>An agent that wrote the code does not see its own blind spots. So CamelBee adds what it knows
 * itself: the routes the agent left out, and which routes never ran or never failed. And only the
 * UI can say that something is good, never an agent.
 */
final class Review {

  static final String GOOD = "good";
  static final String PROBLEM = "problem";

  private static final int MAX_TEXT = 2000;

  private static final String TITLE = GuideSteps.TITLE;
  private static final String ROUTE_ID = GuideSteps.ROUTE_ID;
  private static final String STEPS = GuideSteps.STEPS;
  private static final String STATUS = "status";
  private static final String COMMENT = "comment";

  private final DebuggerAccess debugger;
  private final long id;
  private final String title;
  private final List<JsonObject> steps;
  private final Set<Object> reviewed;
  private final Mark[] marks;
  /** Kept here, because the user can clear the recorded messages during the review. */
  private final Set<String> ran = new HashSet<>();
  private final Set<String> failed = new HashSet<>();

  /** What the user thinks of a step. */
  private record Mark(String status, String comment) {
  }

  Review(DebuggerAccess debugger, long id, JsonObject arguments) {
    this.debugger = debugger;
    this.id = id;
    this.title = Arguments.cut(Arguments.requiredText(arguments, TITLE), GuideSteps.SHORT_TEXT);
    this.steps = withLeftOut(GuideSteps.read(debugger, arguments));
    this.reviewed = steps.stream().map(step -> step.get(ROUTE_ID)).filter(Objects::nonNull).collect(Collectors.toSet());
    this.marks = new Mark[steps.size()];
  }

  private static List<JsonObject> withLeftOut(GuideSteps sent) {
    final List<JsonObject> all = new ArrayList<>(sent.steps());
    for (String routeId : sent.leftOut()) {
      final JsonObject step = new JsonObject();
      step.put(TITLE, routeId);
      step.put(ROUTE_ID, routeId);
      step.put("leftOut", true);
      all.add(step);
    }
    return List.copyOf(all);
  }

  long id() {
    return id;
  }

  int size() {
    return steps.size();
  }

  long leftOut() {
    return steps.stream().filter(step -> step.containsKey("leftOut")).count();
  }

  /** What stays the same during the review. */
  JsonObject guide() {
    final JsonObject guide = new JsonObject();
    guide.put("id", id);
    guide.put(TITLE, title);
    guide.put(STEPS, new JsonArray(steps));
    return guide;
  }

  /** The marks of the user and what CamelBee has seen of each step, in the order of the steps. */
  synchronized JsonObject state() {
    lookAtMessages();
    final JsonArray states = new JsonArray();
    for (int i = 0; i < marks.length; i++) {
      states.add(stateOf(i));
    }
    final JsonObject state = new JsonObject();
    state.put("id", id);
    state.put(STEPS, states);
    return state;
  }

  /** Both together, for the agent. */
  synchronized JsonObject result() {
    lookAtMessages();
    final JsonArray all = new JsonArray();
    int good = 0;
    int problems = 0;
    for (int i = 0; i < marks.length; i++) {
      final JsonObject step = new JsonObject();
      step.put("step", i + 1);
      step.putAll(steps.get(i));
      // the agent sent these itself
      step.remove(GuideSteps.TEXT);
      step.remove(GuideSteps.DESIGN_TEXT);
      step.putAll(stateOf(i));
      all.add(step);
      if (marks[i] != null) {
        good += GOOD.equals(marks[i].status()) ? 1 : 0;
        problems += PROBLEM.equals(marks[i].status()) ? 1 : 0;
      }
    }
    final JsonObject result = new JsonObject();
    result.put(TITLE, title);
    result.put("good", good);
    result.put("problems", problems);
    result.put("notReviewed", marks.length - good - problems);
    result.put(STEPS, all);
    return result;
  }

  private JsonObject stateOf(int index) {
    final JsonObject state = new JsonObject();
    final Object routeId = steps.get(index).get(ROUTE_ID);
    if (routeId != null) {
      state.put("hasRun", ran.contains(routeId));
      state.put("hasFailed", failed.contains(routeId));
    }
    final Mark mark = marks[index];
    if (mark != null) {
      state.put(STATUS, mark.status());
      if (mark.comment() != null) {
        state.put(COMMENT, mark.comment());
      }
    }
    return state;
  }

  synchronized boolean hasMarks() {
    for (Mark mark : marks) {
      if (mark != null) {
        return true;
      }
    }
    return false;
  }

  /** Takes over a mark from the UI. Another status than the known ones takes the mark away. */
  synchronized void mark(Object sent) {
    if (!(sent instanceof JsonObject mark)
        || !(mark.get("review") instanceof Number review) || review.longValue() != id
        || !(mark.get("step") instanceof Number step) || step.intValue() < 0 || step.intValue() >= marks.length) {
      return;
    }
    final Object status = mark.get(STATUS);
    if (!GOOD.equals(status) && !PROBLEM.equals(status)) {
      marks[step.intValue()] = null;
      return;
    }
    final String comment = mark.get(COMMENT) instanceof String text && !text.isBlank() ? text : null;
    marks[step.intValue()] = new Mark((String) status, Arguments.cut(comment, MAX_TEXT));
  }

  /** A route can have run without sending anything itself, so the messages sent to it count as well. */
  private void lookAtMessages() {
    final RouteNames names = debugger.routeNames();
    for (Message message : List.copyOf(debugger.messages().getMessageList())) {
      final boolean isError = message.getMessageType() == MessageType.ERROR_RESPONSE;
      for (String name : new String[]{message.getRouteId(), message.getEndpoint()}) {
        final String routeId = names.idOf(name);
        // only the routes of the review: other names can be addresses, and there can be many of them
        if (routeId != null && reviewed.contains(routeId)) {
          ran.add(routeId);
          if (isError) {
            failed.add(routeId);
          }
        }
      }
    }
  }
}
