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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.camelbee.tracers.TracerService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The limits of what the UI may store, and how long it stays. */
class UiLinkTest {

  private static final long LISTENING_GAP = 10_000;

  private final AtomicLong now = new AtomicLong(1_000_000);
  private final TracerService tracer = mock(TracerService.class);
  private final UiLink link = new UiLink(true, null, true, tracer, now::get);

  private static InputStream body(String json) {
    return new ByteArrayInputStream(json.replace('\'', '"').getBytes(StandardCharsets.UTF_8));
  }

  private JsonObject call(String json) {
    return Jsoner.deserialize(link.link(body(json)).body(), new JsonObject());
  }

  private static int openTabs(UiLink link) {
    return ((Number) link.screen().get("openTabs")).intValue();
  }

  @Test
  void switchedOffItReadsAndStoresNothing() {
    final InputStream untouchable = new InputStream() {

      @Override
      public int read() {
        throw new AssertionError("body was read");
      }
    };
    final UiLink off = UiLink.create(false, false, true, true, mock(RouteCode.class), tracer);

    assertThat(off.link(untouchable).body()).contains("\"enabled\":false", "\"codeEnabled\":false");
    assertThat(off.code(untouchable).status()).isEqualTo(404);
    assertThat(openTabs(off)).isZero();
    verifyNoInteractions(tracer);
  }

  @Test
  void tellsWhetherVoiceIsAllowed() {
    final UiLink silent = UiLink.create(true, false, false, true, mock(RouteCode.class), tracer);
    assertThat(link.link(body("{'tab':'a'}")).body()).contains("\"voiceEnabled\":true");
    assertThat(silent.link(body("{'tab':'a'}")).body()).contains("\"voiceEnabled\":false");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "[]", "not json", "'text'"})
  void refusesWhatItCannotRead(String json) {
    assertThat(link.link(body(json)).status()).isEqualTo(400);
  }

  @Test
  void refusesABodyThatIsTooLarge() {
    assertThat(link.link(body("{'tab':'" + "x".repeat(UiLink.MAX_REQUEST_BYTES) + "'}")).status()).isEqualTo(400);
  }

  @Test
  void keepsOnlyKnownFieldsOfALimitedSize() {
    call("{'tab':'a','screen':{'page':'debugger','filter':'" + "f".repeat(500) + "','secret':'x','timelineTotal':'many',"
        + "'timelinePosition':3,'selected':{'type':'message','messageId':7,'body':'private'}}}");

    final String screen = link.screen().toJson();
    assertThat(screen).contains("debugger", "f".repeat(200) + "...").doesNotContain("f".repeat(201));
    assertThat(screen).doesNotContain("secret", "private", "many").contains("\"messageId\":7", "\"timelinePosition\":3");
  }

  @Test
  void theTabThatChangedLastCounts() {
    call("{'tab':'a','screen':{'page':'metrics'}}");
    now.addAndGet(1000);
    call("{'tab':'b','screen':{'page':'debugger'}}");
    now.addAndGet(3000);
    // still open, but the user did nothing there
    call("{'tab':'a','screen':{'page':'metrics'}}");

    assertThat(link.screen().toJson()).contains("debugger").contains("\"secondsSinceLastChange\":3");
    assertThat(openTabs(link)).isEqualTo(2);
  }

  @Test
  void forgetsClosedTabsAndKeepsASmallNumber() {
    for (int i = 0; i < UiLink.MAX_TABS + 5; i++) {
      now.addAndGet(1);
      call("{'tab':'t" + i + "'}");
    }
    assertThat(openTabs(link)).isEqualTo(UiLink.MAX_TABS);

    now.addAndGet(UiLink.TAB_OPEN_MILLIS + 1);
    assertThat(openTabs(link)).isZero();
    assertThat(link.screen()).doesNotContainKey("screen");
  }

  @Test
  void anOldCommandIsNotShownAnyMore() {
    link.show(new JsonObject());
    assertThat(call("{'tab':'a'}")).containsKey("command");
    now.addAndGet(UiLink.COMMAND_MILLIS + 1);
    assertThat(call("{'tab':'a'}")).doesNotContainKey("command");
  }

  @Test
  void commandsAreShownOneByOneAndTheOldestGoFirstWhenThereAreTooMany() {
    call("{'tab':'a'}");
    for (int i = 0; i < UiLink.MAX_COMMANDS + 2; i++) {
      final JsonObject wanted = new JsonObject();
      wanted.put("step", i);
      link.show(wanted);
    }
    final List<Object> steps = new ArrayList<>();
    long last = 0;
    while (call("{'tab':'a','lastCommand':" + last + "}").get("command") instanceof JsonObject command) {
      steps.add(((Number) command.get("step")).intValue());
      last = ((Number) command.get("number")).longValue();
    }
    assertThat(steps).containsExactly(2, 3, 4, 5, 6, 7, 8, 9, 10, 11);
  }

  @Test
  void everyTabThatIsOpenShowsACommandButNotAPageThatIsReloaded() {
    call("{'tab':'a'}");
    call("{'tab':'b'}");
    link.show(new JsonObject());
    now.addAndGet(1);
    assertThat(call("{'tab':'a'}")).containsKey("command");
    assertThat(call("{'tab':'b'}")).containsKey("command");
    // a reload gives the page a new id
    assertThat(call("{'tab':'a-reloaded'}")).doesNotContainKey("command");
  }

  @Test
  void theFirstTabThatOpensLaterShowsACommandNobodyHasSeen() {
    call("{'tab':'closed'}");
    link.show(new JsonObject());
    final JsonObject newest = new JsonObject();
    newest.put("note", "newest");
    link.show(newest);
    now.addAndGet(1);
    // not the steps before it
    assertThat((JsonObject) call("{'tab':'late'}").get("command")).containsEntry("note", "newest");
    // again, in case the answer got lost
    assertThat(call("{'tab':'late'}")).containsKey("command");
    assertThat(call("{'tab':'later'}")).doesNotContainKey("command");
  }

  @Test
  void aCommandAfterARestartHasAHigherNumber() {
    final JsonObject before = new JsonObject();
    link.show(before);
    now.addAndGet(1000);
    final JsonObject after = new JsonObject();
    new UiLink(true, null, true, tracer, now::get).show(after);

    assertThat(((Number) after.get("number")).longValue()).isGreaterThan(((Number) before.get("number")).longValue());
  }

  @Test
  void anAgentIsActiveForSomeMinutes() {
    assertThat(call("{'tab':'a'}")).containsEntry("agentActive", false);
    link.agentCalled();
    assertThat(call("{'tab':'a'}")).containsEntry("agentActive", true);
    now.addAndGet(UiLink.AGENT_ACTIVE_MILLIS + 1);
    assertThat(call("{'tab':'a'}")).containsEntry("agentActive", false);
  }

  private JsonArray await(long millis) {
    return link.awaitQuestions(millis, () -> false);
  }

  private void untilListening() throws InterruptedException {
    for (int i = 0; i < 100 && !link.isAgentListening(); i++) {
      Thread.sleep(50);
    }
    assertThat(link.isAgentListening()).isTrue();
  }

  private void ask(String id) {
    call("{'tab':'a','question':{'id':'" + id + "','kind':'chat','text':'hello'}}");
  }

  @Test
  void aWaitingAgentGetsAQuestionRightAway() throws Exception {
    final CompletableFuture<JsonArray> waiting = CompletableFuture.supplyAsync(() -> await(30_000));
    untilListening();
    ask("a-1");
    assertThat(waiting.get(5, TimeUnit.SECONDS)).hasSize(1);
  }

  @Test
  void theNewestWaitingAgentGetsTheQuestion() throws Exception {
    // the first call can belong to an agent that is gone
    final CompletableFuture<JsonArray> gone = CompletableFuture.supplyAsync(() -> await(4000));
    untilListening();
    Thread.sleep(200);
    final CompletableFuture<JsonArray> newest = CompletableFuture.supplyAsync(() -> await(30_000));
    Thread.sleep(300);
    ask("a-1");
    assertThat(newest.get(5, TimeUnit.SECONDS)).hasSize(1);
    assertThat(gone.get(10, TimeUnit.SECONDS)).isEmpty();
  }

  @Test
  void aQuestionWithoutAnAnswerComesBackButNotForever() {
    ask("a-1");
    for (int i = 0; i < UiLink.MAX_DELIVERIES; i++) {
      assertThat(await(1)).hasSize(1);
    }
    assertThat(await(1)).isEmpty();
    assertThat(link.openQuestions()).hasSize(1);
  }

  @Test
  void aQuestionOfAClosedTabIsNotDelivered() {
    ask("a-1");
    now.addAndGet(UiLink.TAB_OPEN_MILLIS + 1);
    assertThat(await(1)).isEmpty();
  }

  @Test
  void theUiSeesThatTheAgentReadAQuestion() {
    ask("a-1");
    assertThat(call("{'tab':'a','waitingFor':['a-1']}")).doesNotContainKey("read");
    await(1);
    assertThat(call("{'tab':'a','waitingFor':['a-1']}").get("read")).hasToString("[a-1]");
    assertThat(call("{'tab':'b','waitingFor':['a-1']}")).doesNotContainKey("read");
  }

  @Test
  void aQuestionKeepsTheScreenItWasAskedOn() {
    call("{'tab':'a','screen':{'page':'debugger','filter':'first'},'question':{'id':'a-1','kind':'chat','text':'why?'}}");
    call("{'tab':'a','screen':{'page':'debugger','filter':'second'}}");
    for (int i = 0; i < 2; i++) {
      assertThat(await(1).toJson()).contains("first").doesNotContain("second");
    }
    assertThat(link.screen().toJson()).contains("second");

    // the user went on before the question was sent
    call("{'tab':'a','screen':{'page':'debugger','filter':'later'},'question':{'id':'a-2','kind':'chat','text':'and this?',"
        + "'screen':{'page':'debugger','filter':'then','secret':'x'}}}");
    assertThat(await(1).toJson()).contains("then").doesNotContain("later", "secret");
  }

  @Test
  void aStepOfAnEarlierGuideIsNotShownInTheNewOne() {
    call("{'tab':'a'}");
    for (String what : List.of("review", "tutorial", "metrics")) {
      final JsonObject wanted = new JsonObject();
      wanted.put("what", what);
      link.show(wanted);
    }
    link.startReview(id -> mock(Review.class), true);
    link.startTutorial(id -> mock(Tutorial.class));
    assertThat(link.link(body("{'tab':'a'}")).body()).contains("\"what\":\"metrics\"");
  }

  @Test
  void aTabHearsThatItsQuestionIsGone() {
    ask("a-1");
    assertThat(call("{'tab':'a','waitingFor':['a-1','a-2']}").get("answers")).hasToString("[{id=a-2, lost=true}]");
    assertThat(call("{'tab':'b','waitingFor':['a-2', 7]}")).doesNotContainKey("answers");
  }

  @Test
  void waitingEndsWhenTheApplicationStops() {
    assertThat(link.awaitQuestions(30_000, () -> true)).isEmpty();
  }

  @Test
  void onlyAFewAgentsCanWait() throws Exception {
    final AtomicBoolean stop = new AtomicBoolean();
    final List<CompletableFuture<JsonArray>> waiting = new ArrayList<>();
    final ExecutorService threads = Executors.newCachedThreadPool();
    for (int i = 0; i < UiLink.MAX_WAITING; i++) {
      waiting.add(CompletableFuture.supplyAsync(() -> link.awaitQuestions(30_000, stop::get), threads));
    }
    untilListening();
    Thread.sleep(500);
    assertThatThrownBy(() -> await(1)).hasMessageContaining("Too many");
    stop.set(true);
    waiting.forEach(CompletableFuture::join);
    threads.shutdown();
    assertThat(await(1)).isEmpty();
  }

  @Test
  void countsHowLongNobodyWrote() {
    await(1);
    now.addAndGet(LISTENING_GAP);
    await(1);
    now.addAndGet(LISTENING_GAP);
    await(1);
    assertThat(link.idleMinutes()).isZero();
    for (int i = 0; i < 6; i++) {
      now.addAndGet(LISTENING_GAP);
      await(1);
    }
    assertThat(link.idleMinutes()).isEqualTo(1);
    ask("a-1");
    assertThat(link.idleMinutes()).isZero();

    now.addAndGet(UiLink.LISTENING_MILLIS + 1);
    assertThat(link.isAgentListening()).isFalse();
  }

  @Test
  void keepsASmallNumberOfQuestionsAndEachOnlyOnce() {
    for (int i = 0; i < UiLink.MAX_QUESTIONS + 5; i++) {
      call("{'tab':'a','question':{'id':'a-" + i + "','kind':'ask','text':'why'}}");
      call("{'tab':'a','question':{'id':'a-" + i + "','kind':'ask','text':'why'}}");
    }
    assertThat(link.openQuestions()).hasSize(UiLink.MAX_QUESTIONS);
    assertThat(link.openQuestions().toJson()).doesNotContain("\"a-4\"").contains("\"a-24\"");
  }
}
