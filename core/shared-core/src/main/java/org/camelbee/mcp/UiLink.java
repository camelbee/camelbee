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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongFunction;
import java.util.function.LongSupplier;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.camelbee.tracers.TracerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Connects the UI and the AI agent, so that both look at the same thing.
 *
 * <p>The UI calls {@link #link} every few seconds while MCP is on. It tells what the user has on the
 * screen, and gets back what the agent wants to show and the answers to the user's questions. There
 * is no connection to the agent itself: an MCP server can only answer. "Active" therefore means that
 * an agent asked something in the last minutes.
 *
 * <p>Everything here needs the login of the UI, and only works when that login is on: it carries
 * text from one side to the other, and nobody else should be able to write it. Only known fields of
 * a limited size are kept, in memory, for a small number of tabs and questions.
 */
public class UiLink {

  /** Path of the call the UI makes every few seconds. */
  public static final String LINK_PATH = "/camelbee/ui/link";

  /** Path of the code and settings of a route. */
  public static final String CODE_PATH = "/camelbee/ui/code";

  static final int MAX_REQUEST_BYTES = 16 * 1024;
  static final int MAX_TABS = 10;
  static final int MAX_QUESTIONS = 20;
  /** What the agent wants to show and no tab has shown yet; the tabs take them one by one. */
  static final int MAX_COMMANDS = 10;
  static final int MAX_ANSWER_CHARACTERS = 50_000;
  /** Each one keeps a thread of the web server busy. */
  static final int MAX_WAITING = 3;
  /** A question goes to a waiting agent again when it comes back without an answer, but not forever. */
  static final int MAX_DELIVERIES = 3;

  static final long AGENT_ACTIVE_MILLIS = Duration.ofMinutes(5).toMillis();
  /** A tab in the background may only call once a minute. */
  static final long TAB_OPEN_MILLIS = Duration.ofMinutes(2).toMillis();
  /** Older ones are not shown any more, for example to somebody who opens the UI later. */
  static final long COMMAND_MILLIS = Duration.ofMinutes(2).toMillis();
  /** Between two calls of a waiting agent there is a short gap, in which it still counts as listening. */
  static final long LISTENING_MILLIS = Duration.ofSeconds(15).toMillis();
  private static final long WAIT_STEP_MILLIS = 1000;

  private static final Logger LOGGER = LoggerFactory.getLogger(UiLink.class);

  private static final int SHORT_TEXT = 200;
  private static final int LONG_TEXT = 2000;

  private static final String QUESTION_ID = "id";

  /** The text fields the UI may send about the screen, and their longest value. */
  private static final Map<String, Integer> SCREEN_TEXTS = Map.of("page", SHORT_TEXT, "filter", SHORT_TEXT);
  private static final List<String> SCREEN_NUMBERS = List.of("timelinePosition", "timelineTotal", "reviewStep", "tutorialStep");
  private static final Map<String, Integer> SELECTION_TEXTS = Map.of(
      "type", SHORT_TEXT, "routeId", SHORT_TEXT, "exchangeId", SHORT_TEXT, "endpoint", LONG_TEXT);
  private static final List<String> SELECTION_NUMBERS = List.of("messageId", "exchanges", "errors", "attemptsWithRetries", "averageMs", "longestMs");

  private final boolean enabled;
  private final RouteCode routeCode;
  private final boolean voiceEnabled;
  private final TracerService tracerService;
  private final LongSupplier clock;

  private final Object lock = new Object();
  private final Map<String, Tab> tabs = new HashMap<>();
  private final Deque<Question> questions = new ArrayDeque<>();
  private final Deque<Command> commands = new ArrayDeque<>();
  private long commandNumber;
  private volatile long lastAgentCall;
  /** Agents that wait for a question, the newest last. */
  private final List<Object> waiting = new ArrayList<>();
  private long lastWaitEnd;
  private long listeningSince;
  private long lastQuestion;
  /** The guided review, or null when there is none. */
  private Review review;
  /** The tutorial, or null when there is none. */
  private Tutorial tutorial;

  /** What a browser tab shows; {@code opened} is its first call, {@code seen} its last one, {@code touched} its last change. */
  private record Tab(JsonObject screen, long opened, long seen, long touched) {
  }

  /** Something the agent wants to show. */
  private static final class Command {

    private final JsonObject wanted;
    private final long number;
    private final long time;
    private boolean seen;
    /** The late tab that got it, or null; see {@link #isFor}. */
    private String lateTab;

    Command(JsonObject wanted, long number, long time) {
      this.wanted = wanted;
      this.number = number;
      this.time = time;
    }
  }

  /** A question of the user, with what was on the screen then; {@code answer} is null while it is open. */
  private record Question(String id, JsonObject question, JsonObject screen, JsonObject answer, int deliveries) {

    /** The question ids start with the id of the tab that asked. */
    String tab() {
      return id.substring(0, Math.max(0, id.lastIndexOf('-')));
    }
  }

  UiLink(boolean enabled, RouteCode routeCode, boolean voiceEnabled, TracerService tracerService, LongSupplier clock) {
    this.enabled = enabled;
    this.routeCode = routeCode;
    this.voiceEnabled = voiceEnabled;
    this.tracerService = tracerService;
    this.clock = clock;
    // from the clock, so that a tab that was open before a restart does not miss the next one
    this.commandNumber = clock.getAsLong();
  }

  /**
   * Creates the link for an application.
   *
   * @param mcpEnabled    whether agents may connect.
   * @param codeEnabled   whether the UI and agents may see the code and settings of routes.
   * @param voiceEnabled  whether the chat of the UI offers the microphone and reading aloud.
   * @param loginEnabled  whether the UI has a login; without one everything stays off.
   * @param routeCode     reads the code and settings.
   * @param tracerService the tracer.
   * @return the link.
   */
  public static UiLink create(boolean mcpEnabled, boolean codeEnabled, boolean voiceEnabled, boolean loginEnabled,
      RouteCode routeCode, TracerService tracerService) {
    if ((mcpEnabled || codeEnabled) && !loginEnabled) {
      LOGGER.warn("CamelBee: the login is off, so the UI does not work together with AI agents and does "
          + "not show code or settings. Set camelbee.auth-enabled=true to use them.");
    }
    return new UiLink(mcpEnabled && loginEnabled, codeEnabled && loginEnabled ? routeCode : null,
        voiceEnabled, tracerService, System::currentTimeMillis);
  }

  /** The code and settings of the routes, or null when they may not be shown. */
  RouteCode routeCode() {
    return routeCode;
  }

  /**
   * Answers the regular call of the UI.
   *
   * @param body what the tab shows, as JSON.
   * @return what is new for this tab. When the link is off it says only that.
   */
  public McpResponse link(InputStream body) {
    final JsonObject answer = new JsonObject();
    answer.put("enabled", enabled);
    answer.put("codeEnabled", routeCode != null);
    if (!enabled) {
      return McpResponse.json(200, Jsoner.serialize(answer));
    }

    final JsonObject request = read(body);
    if (request == null) {
      return badRequest();
    }

    final long now = clock.getAsLong();
    synchronized (lock) {
      if (request.get("tab") instanceof String tab && tab.length() <= SHORT_TEXT) {
        remember(tab, request, now);
        ask(tab, request);
        addAnswers(tab, request.get("waitingFor"), answer);
        final long shown = request.get("lastCommand") instanceof Number number ? number.longValue() : 0;
        commands.removeIf(command -> now - command.time > COMMAND_MILLIS);
        commands.stream().filter(command -> command.number > shown && isFor(tab, command)).findFirst()
            .ifPresent(command -> answer.put("command", command.wanted));
      }
    }
    addReview(request, answer);
    addTutorial(request, answer);
    answer.put("voiceEnabled", voiceEnabled);
    answer.put("tracingOn", tracerService.isTracingActivated());
    answer.put("agentActive", isAgentActive());
    answer.put("agentListening", isAgentListening());
    return McpResponse.json(200, Jsoner.serialize(answer));
  }

  /**
   * Answers a request for the code of a route.
   *
   * @param body the route id, as JSON.
   * @return the code and settings.
   */
  public McpResponse code(InputStream body) {
    if (routeCode == null) {
      return McpResponse.empty(404);
    }
    final JsonObject request = read(body);
    if (request == null || !(request.get("routeId") instanceof String routeId)) {
      return badRequest();
    }
    try {
      return McpResponse.json(200, Jsoner.serialize(routeCode.describe(routeId)));
    } catch (IllegalArgumentException e) {
      return McpResponse.json(404, "{\"error\":\"unknown route\"}");
    }
  }

  /** Whether the UI and an agent can work together. */
  public boolean isEnabled() {
    return enabled;
  }

  void agentCalled() {
    lastAgentCall = clock.getAsLong();
  }

  boolean isAgentActive() {
    final long last = lastAgentCall;
    return last > 0 && clock.getAsLong() - last <= AGENT_ACTIVE_MILLIS || isAgentListening();
  }

  /** Asks the open tabs to show something, and returns how many there are. */
  int show(JsonObject wanted) {
    synchronized (lock) {
      final Object guide = wanted.get("guide");
      final Long current = "tutorial".equals(wanted.get("what")) ? idOf(tutorial) : idOf(review);
      if (guide != null && !guide.equals(current)) {
        throw new IllegalArgumentException("Another " + wanted.get("what") + " was started in the meantime.");
      }
      commandNumber += 1;
      wanted.put("number", commandNumber);
      commands.addLast(new Command(wanted, commandNumber, clock.getAsLong()));
      if (commands.size() > MAX_COMMANDS) {
        commands.removeFirst();
      }
      return openTabs();
    }
  }

  private static Long idOf(Review review) {
    return review == null ? null : Long.valueOf(review.id());
  }

  private static Long idOf(Tutorial tutorial) {
    return tutorial == null ? null : Long.valueOf(tutorial.id());
  }

  /**
   * Begins a review, in place of the one there was.
   *
   * @param create  makes it, with the id it gets.
   * @param replace whether what the user said about the old one may be thrown away.
   */
  Review startReview(LongFunction<Review> create, boolean replace) {
    synchronized (lock) {
      if (review != null && review.hasMarks() && !replace) {
        throw new IllegalArgumentException("The user has already judged steps of the review that is open. Read them "
            + "with get_review. Ask the user before you replace it with replace=true.");
      }
      final long now = clock.getAsLong();
      review = create.apply(review == null ? now : Math.max(now, review.id() + 1));
      forgetSteps("review");
      return review;
    }
  }

  /** The guided review, or null when there is none. */
  Review review() {
    synchronized (lock) {
      return review;
    }
  }

  /** Begins a tutorial, in place of the one there was. */
  Tutorial startTutorial(LongFunction<Tutorial> create) {
    synchronized (lock) {
      final long now = clock.getAsLong();
      tutorial = create.apply(tutorial == null ? now : Math.max(now, tutorial.id() + 1));
      forgetSteps("tutorial");
      return tutorial;
    }
  }

  /** What the agent wanted to show of the old one would open another step in the new one. */
  private void forgetSteps(String what) {
    commands.removeIf(command -> what.equals(command.wanted.get("what")));
  }

  /** The tutorial, or null when there is none. */
  Tutorial tutorial() {
    synchronized (lock) {
      return tutorial;
    }
  }

  private void addTutorial(JsonObject request, JsonObject answer) {
    final Tutorial current = tutorial();
    if (current != null
        && !(request.get("tutorial") instanceof Number known && known.longValue() == current.id())) {
      answer.put("tutorial", current.json());
    }
  }

  /** The guide is long, so a tab only gets it when it does not have it yet. */
  private void addReview(JsonObject request, JsonObject answer) {
    final Review current = review();
    if (current == null) {
      return;
    }
    current.mark(request.get("mark"));
    if (!(request.get("review") instanceof Number known) || known.longValue() != current.id()) {
      answer.put("review", current.guide());
    }
    answer.put("reviewState", current.state());
  }

  /** What the user looks at, in the tab that was used last. */
  JsonObject screen() {
    synchronized (lock) {
      final JsonObject result = new JsonObject();
      result.put("openTabs", openTabs());
      tabs.values().stream().max(Comparator.comparingLong(Tab::touched)).ifPresent(tab -> {
        result.put("secondsSinceLastChange", (clock.getAsLong() - tab.touched()) / 1000);
        result.put("screen", tab.screen());
      });
      return result;
    }
  }

  /** The questions that wait for an answer, the oldest first. */
  JsonArray openQuestions() {
    synchronized (lock) {
      final JsonArray open = new JsonArray();
      questions.stream().filter(question -> question.answer() == null)
          .forEach(question -> open.add(question.question()));
      return open;
    }
  }

  /**
   * Waits until the user asks something, so that an agent can answer without being told to look.
   *
   * <p>With more than one waiting, the newest gets the question: the others are often calls whose
   * agent is gone.
   *
   * @param millis   how long to wait at most.
   * @param stopping whether the application is stopping, which ends the wait.
   * @return the questions, each with the screen it was asked on; empty when there was none.
   */
  JsonArray awaitQuestions(long millis, BooleanSupplier stopping) {
    final Object me = new Object();
    final long end = System.nanoTime() + Duration.ofMillis(millis).toNanos();
    synchronized (lock) {
      if (waiting.size() >= MAX_WAITING) {
        throw new IllegalArgumentException("Too many agents are waiting already. Use get_ui_questions.");
      }
      if (!isAgentListening()) {
        listeningSince = clock.getAsLong();
      }
      waiting.add(me);
      try {
        JsonArray found = deliver(true);
        while (found.isEmpty() && !stopping.getAsBoolean()) {
          final long left = Duration.ofNanos(end - System.nanoTime()).toMillis();
          if (left <= 0) {
            break;
          }
          lock.wait(Math.min(left, WAIT_STEP_MILLIS));
          if (waiting.get(waiting.size() - 1) == me) {
            found = deliver(false);
          }
        }
        return found;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return new JsonArray();
      } finally {
        waiting.remove(me);
        lastWaitEnd = clock.getAsLong();
      }
    }
  }

  /** Whether an agent waits for the user to write. */
  boolean isAgentListening() {
    synchronized (lock) {
      return !waiting.isEmpty() || lastWaitEnd > 0 && clock.getAsLong() - lastWaitEnd <= LISTENING_MILLIS;
    }
  }

  /** How long the agent has been listening without a question. */
  long idleMinutes() {
    synchronized (lock) {
      return Duration.ofMillis(clock.getAsLong() - Math.max(listeningSince, lastQuestion)).toMinutes();
    }
  }

  /**
   * The open questions the agent does not have yet; with {@code again}, also the ones it left open.
   * Not those of a closed tab, because nobody would see the answer.
   */
  private JsonArray deliver(boolean again) {
    openTabs();
    final JsonArray found = new JsonArray();
    final List<Question> updated = new ArrayList<>();
    for (Question question : questions) {
      final Tab tab = tabs.get(question.tab());
      if (tab != null && question.answer() == null && question.deliveries() < (again ? MAX_DELIVERIES : 1)) {
        final JsonObject withScreen = new JsonObject(question.question());
        withScreen.put("screen", question.screen());
        found.add(withScreen);
        updated.add(new Question(question.id(), question.question(), question.screen(), null,
            question.deliveries() + 1));
      } else {
        updated.add(question);
      }
    }
    questions.clear();
    questions.addAll(updated);
    return found;
  }

  void answer(String questionId, JsonObject answer) {
    synchronized (lock) {
      final List<Question> updated = new ArrayList<>(questions);
      for (int i = 0; i < updated.size(); i++) {
        final Question question = updated.get(i);
        if (question.id().equals(questionId)) {
          answer.put(QUESTION_ID, questionId);
          if (question.answer() != null) {
            throw new IllegalArgumentException("This question already has an answer.");
          }
          updated.set(i, new Question(questionId, question.question(), question.screen(), answer,
              question.deliveries()));
          questions.clear();
          questions.addAll(updated);
          return;
        }
      }
    }
    throw new IllegalArgumentException("There is no question with this id. Use get_ui_questions.");
  }

  /**
   * Whether a tab should show the command: every tab that was open when the agent asked for it. When
   * none of these came to get it, the first one that opens later does. Without this, a page that is
   * reloaded would jump to something the user has already seen.
   */
  private boolean isFor(String tab, Command command) {
    if (tabs.get(tab).opened() <= command.time) {
      command.seen = true;
      return true;
    }
    // only the newest: steps that belong together make no sense when some of them are gone
    if (command != commands.peekLast()) {
      return false;
    }
    if (!command.seen) {
      command.seen = true;
      command.lateTab = tab;
    }
    return tab.equals(command.lateTab);
  }

  private int openTabs() {
    final long now = clock.getAsLong();
    tabs.values().removeIf(tab -> now - tab.seen() > TAB_OPEN_MILLIS);
    return tabs.size();
  }

  private static JsonObject screenOf(JsonObject from) {
    final JsonObject screen = pick(from.get("screen"), SCREEN_TEXTS, SCREEN_NUMBERS);
    if (from.get("screen") instanceof JsonObject sent && sent.get("selected") instanceof JsonObject selected) {
      screen.put("selected", pick(selected, SELECTION_TEXTS, SELECTION_NUMBERS));
    }
    return screen;
  }

  private void remember(String id, JsonObject request, long now) {
    final JsonObject screen = screenOf(request);
    final Tab before = tabs.get(id);
    tabs.put(id, new Tab(screen, before != null ? before.opened() : now, now,
        before != null && before.screen().equals(screen) ? before.touched() : now));
    if (openTabs() > MAX_TABS) {
      tabs.entrySet().stream().filter(entry -> !entry.getKey().equals(id)).min(Comparator.comparingLong(entry -> entry.getValue().touched()))
          .map(Map.Entry::getKey).ifPresent(tabs::remove);
    }
  }

  private void ask(String tab, JsonObject request) {
    if (!(request.get("question") instanceof JsonObject sent) || !(sent.get(QUESTION_ID) instanceof String id)
        || questions.stream().anyMatch(question -> question.id().equals(id))) {
      return;
    }
    final JsonObject question = pick(sent,
        Map.of(QUESTION_ID, SHORT_TEXT, "kind", SHORT_TEXT, "routeId", SHORT_TEXT, "text", LONG_TEXT), List.of());
    questions.addLast(new Question(String.valueOf(question.get(QUESTION_ID)), question,
        sent.containsKey("screen") ? screenOf(sent) : tabs.get(tab).screen(), null, 0));
    if (questions.size() > MAX_QUESTIONS) {
      questions.removeFirst();
    }
    lastQuestion = clock.getAsLong();
    lock.notifyAll();
  }

  /**
   * Adds what happened to the questions the tab still waits for. Only those, because an answer can
   * be long and the tab calls every few seconds.
   */
  private void addAnswers(String tab, Object waitingFor, JsonObject result) {
    if (!(waitingFor instanceof JsonArray ids)) {
      return;
    }
    final JsonArray answers = new JsonArray();
    final JsonArray read = new JsonArray();
    // such as after a restart; without this the tab would wait for ever
    ids.stream().filter(id -> id instanceof String text && text.startsWith(tab + '-')
        && questions.stream().noneMatch(question -> question.id().equals(text)))
        .limit(MAX_QUESTIONS).forEach(id -> {
          final JsonObject lost = new JsonObject();
          lost.put(QUESTION_ID, id);
          lost.put("lost", true);
          answers.add(lost);
        });
    for (Question question : questions) {
      if (question.tab().equals(tab) && ids.contains(question.id())) {
        if (question.answer() != null) {
          answers.add(question.answer());
        } else if (question.deliveries() > 0) {
          read.add(question.id());
        }
      }
    }
    if (!answers.isEmpty()) {
      result.put("answers", answers);
    }
    if (!read.isEmpty()) {
      result.put("read", read);
    }
  }

  /** Takes over the known fields only, and nothing that is too long. */
  private static JsonObject pick(Object from, Map<String, Integer> texts, List<String> numbers) {
    final JsonObject result = new JsonObject();
    if (from instanceof JsonObject source) {
      texts.forEach((name, max) -> {
        if (source.get(name) instanceof String text) {
          result.put(name, Arguments.cut(text, max));
        }
      });
      numbers.forEach(name -> {
        if (source.get(name) instanceof Number number) {
          result.put(name, number);
        }
      });
    }
    return result;
  }

  private static JsonObject read(InputStream body) {
    try {
      final byte[] bytes = body == null ? new byte[0] : body.readNBytes(MAX_REQUEST_BYTES + 1);
      return bytes.length <= MAX_REQUEST_BYTES
          && Jsoner.deserialize(new String(bytes, StandardCharsets.UTF_8)) instanceof JsonObject json ? json : null;
    } catch (IOException | DeserializationException e) {
      LOGGER.debug("CamelBee: unreadable request of the UI", e);
      return null;
    }
  }

  private static McpResponse badRequest() {
    return McpResponse.json(400, "{\"error\":\"bad request\"}");
  }
}
