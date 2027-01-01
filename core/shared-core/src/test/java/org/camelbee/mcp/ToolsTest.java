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
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.camelbee.config.PropertyResolver;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.service.MessageService;
import org.camelbee.debugger.service.RouteContextService;
import org.camelbee.logging.LoggingService;
import org.camelbee.notifier.CamelBeeEventNotifier;
import org.camelbee.tracers.ExchangeCompletedEventTracer;
import org.camelbee.tracers.ExchangeCreatedEventTracer;
import org.camelbee.tracers.ExchangeSendingEventTracer;
import org.camelbee.tracers.ExchangeSentEventTracer;
import org.camelbee.tracers.NodeIdInterceptStrategy;
import org.camelbee.tracers.TracerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** The tools against a real Camel application with real recorded messages. */
class ToolsTest {

  private static final String TOKEN = "a-token-of-more-than-24-characters";

  private DefaultCamelContext context;
  private MessageService messages;
  private TracerService tracer;
  private UiLink ui;
  private McpServer server;

  @BeforeEach
  void start() throws Exception {
    context = new DefaultCamelContext();
    final Properties settings = new Properties();
    settings.put("shop.queue", "orders");
    settings.put("shop.password", "s3cret-value");
    settings.put("shop.url", "http://user:hidden-pw@shop/api");
    settings.put("camel.component.mock.lazy-start-producer", "false");
    settings.put("camel.component.mock.api-key", "key-value");
    settings.put("camel.component.kafka.brokers", "not-of-this-route");
    settings.put("other.setting", "not-of-this-route");
    context.getPropertiesComponent().setInitialProperties(settings);

    messages = new MessageService(1000);
    final RouteContextService routes = new RouteContextService(context);
    tracer = spy(new TracerService(false, true, 60_000, new ExchangeCreatedEventTracer(),
        new ExchangeSendingEventTracer(messages, routes), new ExchangeSentEventTracer(),
        new ExchangeCompletedEventTracer(), messages, new LoggingService()));
    context.getCamelContextExtension().addInterceptStrategy(new NodeIdInterceptStrategy(tracer));
    context.getManagementStrategy().addEventNotifier(new CamelBeeEventNotifier(tracer));
    context.addRoutes(new RouteBuilder() {

      @Override
      public void configure() {
        from("direct:order").routeId("orderRoute").description("Takes an order")
            .setHeader("Authorization", constant("Bearer literal-token"))
            .setVariable("password", constant("variable-pw"))
            .setProperty("note", constant("{{db.password:default-pw}} {{shop.name:my-shop}}"))
            .setProperty("apiKey", constant("quoted\"-pw"))
            .to("direct:store").id("callStore")
            .to("mock:{{shop.queue}}?password={{shop.password}}&retainFirst={{shop.keep:5}}").id("callQueue")
            .to("log:x?marker={{shop.url}}");
        from("direct:store").routeId("storeRoute").to("mock:db");
        from("direct:broken").routeId("brokenRoute").process(exchange -> {
          throw new IllegalStateException("no stock");
        });
        from("direct:retry").routeId("retryRoute")
            .onException(IllegalStateException.class).maximumRedeliveries(2).redeliveryDelay(0).handled(true).end()
            .to("mock:warehouse").id("callWarehouse");
      }
    });
    context.getEndpoint("mock:warehouse", MockEndpoint.class).whenAnyExchangeReceived(exchange -> {
      throw new IllegalStateException("warehouse is closed");
    });
    context.start();
    tracer.activateTracing(true);
    tracer.keepTracingActive();

    ui = UiLink.create(true, true, true, true, new RouteCode(context, routes,
        PropertyResolver.fromCamelContext(context),
        () -> context.getPropertiesComponent().loadProperties().stringPropertyNames()), tracer);
    server = McpServer.create(true, TOKEN, true, new DebuggerAccess(context, "Test", tracer, messages, routes, ui));
  }

  @AfterEach
  void stop() {
    context.stop();
  }

  private void send(String endpoint, String body) {
    try (var template = context.createProducerTemplate()) {
      template.send(endpoint, exchange -> exchange.getMessage().setBody(body));
    } catch (java.io.IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private JsonObject raw(String tool, String arguments) {
    final McpResponse response = server.handle(new McpRequest(
        Map.of("Authorization", "Bearer " + TOKEN)::get, "10.0.0.1", new ByteArrayInputStream(
            ("{\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool + "\",\"arguments\":"
                + arguments.replace('\'', '"') + "}}").getBytes(StandardCharsets.UTF_8))));
    return (JsonObject) json(response.body()).get("result");
  }

  private static JsonObject json(String text) {
    return Jsoner.deserialize(text, new JsonObject());
  }

  private JsonObject call(String tool, String arguments) {
    final JsonObject result = raw(tool, arguments);
    assertThat(result).as(result.toJson()).containsEntry("isError", false);
    return json(text(result));
  }

  private String error(String tool, String arguments) {
    final JsonObject result = raw(tool, arguments);
    assertThat(result).as(result.toJson()).containsEntry("isError", true);
    return text(result);
  }

  private static String text(JsonObject result) {
    return (String) ((JsonObject) ((JsonArray) result.get("content")).get(0)).get("text");
  }

  private static List<JsonObject> list(JsonObject json, String key) {
    return ((JsonArray) json.get(key)).stream().map(JsonObject.class::cast).toList();
  }

  private static long number(JsonObject json, String key) {
    return ((Number) json.get(key)).longValue();
  }

  private JsonObject link(String body) {
    return json(ui.link(new ByteArrayInputStream(body.replace('\'', '"').getBytes(StandardCharsets.UTF_8))).body());
  }

  @Test
  void listsRoutesWithoutPrivateValues() {
    final JsonObject all = call("get_routes", "{}");
    assertThat(list(all, "routes")).hasSize(4);

    final JsonObject route = list(call("get_routes", "{'routeId':'orderRoute'}"), "routes").get(0);
    assertThat(route).containsEntry("from", "direct:order").containsEntry("description", "Takes an order");
    assertThat(list(route, "sendsTo").get(0)).containsEntry("nodeId", "callStore").containsEntry("type", "to")
        .containsEntry("target", "direct:store");
    assertThat(all.toJson()).doesNotContain("s3cret-value", "hidden-pw");

    assertThat(error("get_routes", "{'routeId':'nope'}")).contains("nope");
  }

  @Test
  void findsAFlowAndItsSteps() {
    send("direct:order", "first order 4711");
    send("direct:order", "second order 4712");

    final JsonObject found = call("find_flows", "{'text':'ORDER 4711'}");
    assertThat(number(found, "found")).isEqualTo(1);
    final JsonObject flow = list(found, "flows").get(0);
    assertThat(flow).containsEntry("failed", false).containsEntry("completed", true).doesNotContainKey("error");

    final JsonObject details = call("get_flow", "{'exchangeId':'" + flow.get("exchangeId") + "'}");
    final List<JsonObject> steps = list(details, "steps");
    // mock:db is inside the call of direct:store, so it comes after it
    assertThat(steps).extracting(step -> step.get("endpoint")).filteredOn(e -> !"direct://order".equals(e))
        .element(0).isEqualTo("direct://store");
    assertThat(steps).allSatisfy(step -> assertThat(step).containsEntry("status", "ok"));
    final JsonObject db = steps.stream().filter(step -> "mock://db".equals(step.get("endpoint"))).findFirst().orElseThrow();
    assertThat(db).containsEntry("routeId", "storeRoute");

    final JsonObject message = call("get_message", "{'messageId':" + db.get("requestMessageId") + "}");
    assertThat(message).containsEntry("body", "first order 4711").containsEntry("bodyIsCut", false)
        .containsEntry("routeId", "storeRoute").containsEntry("kind", "REQUEST");
    assertThat((String) message.get("headers")).doesNotContain("literal-token");
    assertThat(call("get_message", "{'messageId':" + db.get("requestMessageId") + ",'maxCharacters':5}"))
        .containsEntry("body", "first...").containsEntry("bodyIsCut", true);
  }

  @Test
  void newestFlowFirstAndNoMoreThanAsked() {
    for (int i = 1; i <= 3; i++) {
      send("direct:store", "number " + i);
    }
    final JsonObject result = call("find_flows", "{'limit':2,'routeId':'storeRoute'}");
    assertThat(number(result, "found")).isEqualTo(3);
    assertThat(list(result, "flows")).hasSize(2);

    final String newest = (String) list(result, "flows").get(0).get("exchangeId");
    assertThat(messages.getMessageList().get(messages.getMessageList().size() - 1).getExchangeId()).isEqualTo(newest);
    assertThat(number(call("find_flows", "{'routeId':'orderRoute'}"), "found")).isZero();
  }

  @Test
  void findsFailedFlows() {
    send("direct:store", "fine");
    send("direct:broken", "bad");

    final List<JsonObject> failed = list(call("find_flows", "{'failedOnly':true}"), "flows");
    assertThat(failed).hasSize(1);
    assertThat(failed.get(0)).containsEntry("errorWasHandled", false);
    assertThat((String) failed.get(0).get("error")).contains("no stock");
  }

  @Test
  void aHandledErrorIsShownAsHandledAndRetriesAreCounted() {
    send("direct:retry", "bad");

    final JsonObject flow = list(call("find_flows", "{'failedOnly':true}"), "flows").get(0);
    assertThat(flow).containsEntry("errorWasHandled", true);

    final JsonObject connection = list(call("get_statistics", "{}"), "connections").stream()
        .filter(c -> "mock://warehouse".equals(c.get("endpoint"))).findFirst().orElseThrow();
    assertThat(connection).containsEntry("routeId", "retryRoute");
    assertThat(number(connection, "exchanges")).isEqualTo(1);
    assertThat(number(connection, "errors")).isEqualTo(3);
    assertThat(number(connection, "attemptsWithRetries")).isEqualTo(3);
  }

  @Test
  void wrongArgumentsAreExplained() {
    assertThat(error("get_flow", "{}")).isEqualTo("exchangeId is missing");
    assertThat(error("get_flow", "{'exchangeId':'nope'}")).contains("find_flows");
    assertThat(error("get_message", "{'messageId':'one'}")).isEqualTo("messageId must be a number");
    assertThat(error("get_message", "{'messageId':1.5}")).isEqualTo("messageId must be a whole number");
    assertThat(error("get_message", "{'messageId':99999}")).contains("no recorded message");
    assertThat(Arguments.cut("a\uD83D\uDC1D", 2)).isEqualTo("a...");
    assertThat(error("find_flows", "{'failedOnly':'yes'}")).isEqualTo("failedOnly must be true or false");
    assertThat(error("find_flows", "{'text':1}")).isEqualTo("text must be a text");
    assertThat(error("set_tracing", "{}")).isEqualTo("on is missing");
  }

  @Test
  void turnsTracingOnAndOffAndClears() {
    assertThat(call("set_tracing", "{'on':false}")).containsEntry("tracingOn", false);
    send("direct:store", "not recorded");
    assertThat(messages.getMessageList()).isEmpty();

    assertThat(call("set_tracing", "{'on':true,'captureFilter':'keep'}")).containsEntry("captureFilter", "keep");
    send("direct:store", "skip this");
    assertThat(messages.getMessageList()).isEmpty();
    send("direct:store", "keep this");
    assertThat(messages.getMessageList()).isNotEmpty();
    assertThat(call("set_tracing", "{'on':true,'captureFilter':''}").get("captureFilter")).isNull();

    assertThat(number(call("clear_messages", "{}"), "deleted")).isPositive();
    assertThat(messages.getMessageList()).isEmpty();
  }

  @Test
  void tracingThatIsNotAllowedStaysOff() {
    final TracerService off = new TracerService(false, false, 60_000, null, null, null, null, messages, null);
    final McpTool tool = TracingTools.set(new DebuggerAccess(context, "Test", off, messages, null, ui));
    final JsonObject on = new JsonObject();
    on.put("on", true);
    assertThatThrownBy(() -> tool.handler().apply(on)).hasMessageContaining("camelbee.tracer-enabled");
    assertThat(off.isTracingActivated()).isFalse();
  }

  @Test
  void givesMetricsAndHealth() {
    final JsonObject metrics = call("get_metrics", "{}");
    assertThat(number((JsonObject) metrics.get("heap"), "usedMb")).isPositive();
    assertThat(number(metrics, "threads")).isPositive();
    assertThat(metrics).containsKeys("cpu", "garbageCollection", "routes");
    assertThat(list(metrics, "routes").isEmpty()).isEqualTo(metrics.containsKey("routesNote"));

    assertThat(call("get_health", "{}")).containsEntry("up", true);
  }

  @Test
  void showsTheCodeAndSettingsOfARouteWithoutPrivateValues() {
    final JsonObject code = call("get_route_code", "{'routeId':'orderRoute'}");

    assertThat(code.toJson()).doesNotContain("s3cret-value", "hidden-pw", "literal-token", "variable-pw", "default-pw", "quoted", "key-value",
        "not-of-this-route");
    assertThat((String) code.get("code")).contains("direct:order", "direct:store", "{{shop.queue}}");
    assertThat(list(code, "settings")).extracting(s -> s.get("key") + "=" + s.get("value")).contains(
        "shop.queue=orders", "shop.password=***", "shop.keep=5", "camel.component.mock.api-key=***",
        "camel.component.mock.lazy-start-producer=false");
    assertThat(error("get_route_code", "{'routeId':'nope'}")).contains("nope");
  }

  @Test
  void codeIsOnlyShownWhenThatIsSwitchedOn() {
    final UiLink withoutCode = UiLink.create(true, false, true, true, mock(RouteCode.class), tracer);
    final McpTool tool = UiTools.code(new DebuggerAccess(context, "Test", tracer, messages, null, withoutCode));

    assertThatThrownBy(() -> tool.handler().apply(new JsonObject())).hasMessageContaining("camelbee.code-enabled");
    assertThat(withoutCode.code(null).status()).isEqualTo(404);
  }

  @Test
  void agentShowsAMessageInTheUi() {
    send("direct:store", "look");
    final Message message = messages.getMessageList().get(1);

    assertThat(number(call("show_in_ui", "{'what':'metrics'}"), "openTabs")).isZero();
    final JsonObject metrics = (JsonObject) link("{'tab':'a'}").get("command");
    assertThat(metrics).containsEntry("what", "metrics");
    assertThat(number(call("show_in_ui",
        "{'what':'message','messageId':" + message.getId() + ",'note':'this one'}"), "openTabs")).isEqualTo(1);

    final JsonObject answer = link("{'tab':'a','lastCommand':" + metrics.get("number") + "}");
    assertThat(answer).containsEntry("agentActive", true).containsEntry("tracingOn", true);
    final JsonObject command = (JsonObject) answer.get("command");
    assertThat(command).containsEntry("what", "message").containsEntry("note", "this one")
        .containsEntry("exchangeId", message.getExchangeId());
    assertThat(link("{'tab':'a','lastCommand':" + command.get("number") + "}")).doesNotContainKey("command");
  }

  @Test
  void agentCanOnlyShowWhatExists() {
    assertThat(error("show_in_ui", "{'what':'route','routeId':'nope'}")).contains("nope");
    assertThat(error("show_in_ui", "{'what':'flow','exchangeId':'nope'}")).contains("find_flows");
    assertThat(error("show_in_ui", "{'what':'everything'}")).contains("what must be");
    assertThat(error("show_in_ui", "{'what':'connection','routeId':'orderRoute'}")).isEqualTo("endpoint is missing");
    send("direct:store", "x");
    final String exchangeId = messages.getMessageList().get(0).getExchangeId();
    call("show_in_ui", "{'what':'flow','exchangeId':'" + exchangeId + "'}");
    call("show_in_ui", "{'what':'route','routeId':'orderRoute'}");
    call("show_in_ui", "{'what':'connection','routeId':'orderRoute','endpoint':'mock:db'}");
  }

  @Test
  void agentOpensTheCodeOfARoute() {
    assertThat(error("show_in_ui", "{'what':'code'}")).isEqualTo("routeId is missing");
    assertThat(error("show_in_ui", "{'what':'code','routeId':'nope'}")).contains("nope");
    assertThat(error("show_in_ui", "{'what':'code','routeId':'orderRoute','code':'"
        + "x".repeat(UiLink.MAX_ANSWER_CHARACTERS + 1) + "'}")).contains("code is longer than");

    link("{'tab':'a'}");
    assertThat(shown("{'what':'code','routeId':'orderRoute','title':'ignored'}"))
        .containsEntry("what", "code").containsEntry("routeId", "orderRoute").doesNotContainKeys("code", "title");
    assertThat(shown("{'what':'settings','routeId':'orderRoute'}")).containsEntry("what", "settings");
    assertThat(shown("{'what':'code','routeId':'orderRoute','title':'OrderRoute.java','code':'class OrderRoute'}"))
        .containsEntry("title", "OrderRoute.java").containsEntry("code", "class OrderRoute");
  }

  @Test
  void agentMarksTheFailingLinesAndSuggestsAChange() {
    link("{'tab':'a'}");
    final String source = "'what':'code','routeId':'orderRoute','code':'a\\nb\\nc'";
    assertThat(shown("{" + source + ",'firstLine':40,'failingFrom':41,'suggestion':'a\\nB\\nc'}"))
        .containsEntry("suggestion", "a\nB\nc")
        .hasEntrySatisfying("firstLine", line -> assertThat(line.toString()).isEqualTo("40"))
        .hasEntrySatisfying("failingFrom", line -> assertThat(line.toString()).isEqualTo("41"))
        .hasEntrySatisfying("failingTo", line -> assertThat(line.toString()).isEqualTo("41"));
    assertThat(shown("{" + source + "}")).doesNotContainKeys("firstLine", "failingFrom", "failingTo", "suggestion");

    for (String wrong : List.of("'failingFrom':4", "'failingFrom':0", "'failingFrom':3,'failingTo':2",
        "'failingFrom':2,'failingTo':4", "'firstLine':40,'failingFrom':2")) {
      assertThat(error("show_in_ui", "{" + source + "," + wrong + "}")).contains("must be between");
    }
    assertThat(error("show_in_ui", "{'what':'code','routeId':'orderRoute','suggestion':'x'}"))
        .contains("code is missing");
    assertThat(error("show_in_ui", "{" + source + ",'suggestion':'"
        + "x".repeat(UiLink.MAX_ANSWER_CHARACTERS + 1) + "'}")).contains("suggestion is longer than");

    link("{'tab':'a','lastCommand':" + lastCommand + ",'question':{'id':'a-1','kind':'chat','text':'why?'}}");
    call("answer_ui_question", "{'questionId':'a-1','text':'here','code':'a\\nb','failingFrom':2,'suggestion':'a'}");
    assertThat(list(link("{'tab':'a','lastCommand':" + lastCommand + ",'waitingFor':['a-1']}"), "answers").get(0))
        .containsEntry("text", "here").containsEntry("suggestion", "a").containsKey("failingTo");
  }

  @Test
  void agentUsesTheOtherControlsOfTheUi() {
    link("{'tab':'a'}");
    // nothing is recorded, so there is no message to wait for
    assertThat(shown("{'what':'waterfall'}")).containsEntry("what", "waterfall").doesNotContainKeys("messageId", "maximize");
    tracer.activateTracing(true);
    send("direct:store", "look");
    final List<Message> recorded = messages.getMessageList();
    final long last = recorded.get(recorded.size() - 1).getId();

    assertThat(number(shown("{'what':'waterfall','maximize':true}"), "messageId")).isEqualTo(last);
    assertThat(shown("{'what':'waterfall','maximize':true}")).containsEntry("maximize", true);
    assertThat(shown("{'what':'filter','text':'" + "x".repeat(300) + "'}").get("text").toString()).hasSizeLessThan(210);
    assertThat(shown("{'what':'filter'}")).containsEntry("text", "");
    assertThat(number(shown("{'what':'timeline','messageId':" + recorded.get(0).getId() + "}"), "messageId"))
        .isEqualTo(recorded.get(0).getId());
    assertThat(error("show_in_ui", "{'what':'timeline'}")).contains("messageId");
    assertThat(shown("{'what':'metrics_diagram'}")).containsEntry("what", "metrics_diagram");
    assertThat(shown("{'what':'close'}")).containsEntry("what", "close");
  }

  private long lastCommand;

  /** What the UI gets to do after the agent called show_in_ui. */
  private JsonObject shown(String arguments) {
    final JsonObject before = (JsonObject) link("{'tab':'a','lastCommand':" + lastCommand + "}").get("command");
    assertThat(before).isNull();
    call("show_in_ui", arguments);
    final JsonObject command = (JsonObject) link("{'tab':'a','lastCommand':" + lastCommand + "}").get("command");
    lastCommand = ((Number) command.get("number")).longValue();
    return command;
  }

  @Test
  void agentSeesTheScreenAndAnswersAQuestion() {
    link("{'tab':'a','screen':{'page':'debugger','selected':{'type':'connection','averageMs':12}},"
        + "'question':{'id':'a-1','kind':'java','routeId':'orderRoute'}}");

    final JsonObject screen = call("get_ui_selection", "{}");
    assertThat(number(screen, "openTabs")).isEqualTo(1);
    assertThat(((JsonObject) screen.get("screen")).toJson()).contains("connection", "12");

    assertThat(number(call("get_overview", "{}"), "openQuestionsInUi")).isEqualTo(1);
    assertThat(list(call("get_ui_questions", "{}"), "questions").get(0)).containsEntry("routeId", "orderRoute");
    assertThat(error("answer_ui_question", "{'questionId':'a-1'}")).contains("text or code");
    assertThat(error("answer_ui_question", "{'questionId':'a-9','text':'x'}")).contains("no question");
    call("answer_ui_question", "{'questionId':'a-1','title':'OrderRoute.java','code':'class OrderRoute'}");

    assertThat(list(link("{'tab':'a','waitingFor':['a-1']}"), "answers").get(0)).containsEntry("code", "class OrderRoute")
        .containsEntry("id", "a-1");
    assertThat(link("{'tab':'b','waitingFor':['a-1']}")).doesNotContainKey("answers");
    // the tab has it now, so it is not sent again every few seconds
    assertThat(link("{'tab':'a','waitingFor':[]}")).doesNotContainKey("answers");
    assertThat(error("answer_ui_question", "{'questionId':'a-1','text':'again'}")).contains("already");
    assertThat(list(call("get_ui_questions", "{}"), "questions")).isEmpty();
  }

  @Test
  void anAgentWaitsForWhatTheUserWrites() {
    link("{'tab':'a','screen':{'page':'debugger','selected':{'type':'route','routeId':'orderRoute'}},"
        + "'question':{'id':'a-x1','kind':'chat','text':'why is this one slow?'}}");

    final JsonObject answer = call("wait_for_ui_questions", "{'seconds':5}");
    final JsonObject question = list(answer, "questions").get(0);
    assertThat(question).containsEntry("text", "why is this one slow?").containsEntry("kind", "chat");
    assertThat(((JsonObject) question.get("screen")).toJson()).contains("orderRoute");
    assertThat((String) answer.get("next")).contains("answer_ui_question");

    call("answer_ui_question", "{'questionId':'a-x1','text':'the database'}");
    final JsonObject nothing = call("wait_for_ui_questions", "{'seconds':1}");
    assertThat(list(nothing, "questions")).isEmpty();
    assertThat((String) nothing.get("next")).startsWith("Nothing yet");
  }

  @Test
  void anAgentThatOnlyWaitsDoesNotKeepTracingOn() {
    clearInvocations(tracer);
    call("wait_for_ui_questions", "{'seconds':1}");
    verify(tracer, never()).keepTracingActive();
    assertThat(link("{'tab':'a'}")).containsEntry("agentListening", true).containsEntry("agentActive", true);
    call("get_overview", "{}");
    verify(tracer).keepTracingActive();
  }

  @Test
  void withoutALoginTheUiPartIsOff() {
    final UiLink open = UiLink.create(true, true, true, false, mock(RouteCode.class), tracer);
    assertThat(json(open.link(null).body())).containsEntry("enabled", false).containsEntry("codeEnabled", false);

    server = McpServer.create(true, TOKEN, true, new DebuggerAccess(context, "Test", tracer, messages,
        new RouteContextService(context), open));
    assertThat(error("show_in_ui", "{'what':'metrics'}")).contains("camelbee.auth-enabled");
    assertThat(number(call("get_overview", "{}"), "openQuestionsInUi")).isZero();
  }

  @Nested
  class GuidedReview {

    private static final String STEPS = "'title':'Orders','steps':["
        + "{'title':'Stores once','text':'Can an order be stored twice?','routeId':'storeRoute',"
        + "'designDocument':'HLD 3.2','designText':'An order is stored exactly once.'},"
        + "{'title':'Cancel','text':'The design asks for this','designText':'A customer can cancel.'}]";

    private JsonObject sync(String more) {
      return link("{'tab':'a','lastCommand':" + lastCommand + more + "}");
    }

    private long start() {
      sync("");
      final JsonObject started = call("start_review", "{" + STEPS + "}");
      // orderRoute, brokenRoute and retryRoute are not in the guide
      assertThat(number(started, "routesYouLeftOut")).isEqualTo(3);
      assertThat(number(started, "steps")).isEqualTo(5);
      final JsonObject answer = sync("");
      final JsonObject command = (JsonObject) answer.get("command");
      assertThat(command).containsEntry("what", "review");
      lastCommand = ((Number) command.get("number")).longValue();
      return ((Number) ((JsonObject) answer.get("review")).get("id")).longValue();
    }

    @Test
    void showsTheStepsAndTheRoutesTheAgentLeftOut() {
      assertThat(sync("")).doesNotContainKeys("review", "reviewState");
      final long id = start();

      final List<JsonObject> steps = list((JsonObject) sync("").get("review"), "steps");
      assertThat(steps.get(0)).containsEntry("title", "Stores once").containsEntry("routeId", "storeRoute")
          .containsEntry("designDocument", "HLD 3.2").doesNotContainKey("leftOut");
      assertThat(steps.get(1)).containsEntry("designText", "A customer can cancel.").doesNotContainKey("routeId");
      assertThat(steps.subList(2, 5)).allSatisfy(step -> assertThat(step).containsEntry("leftOut", true))
          .extracting(step -> step.get("routeId")).containsExactlyInAnyOrder("orderRoute", "brokenRoute", "retryRoute");
      assertThat(sync(",'review':" + id)).doesNotContainKey("review").containsKey("reviewState");
    }

    @Test
    void onlyTheUserMarksSteps() {
      final long id = start();
      final String mark = ",'review':" + id + ",'mark':{'review':" + id + ",'step':";
      sync(mark + "0,'status':'good'}");
      final JsonObject state = (JsonObject) sync(mark + "1,'status':'problem','comment':'Not built'}").get("reviewState");
      assertThat(list(state, "steps").get(0)).containsEntry("status", "good");

      final JsonObject result = call("get_review", "{}");
      assertThat(number(result, "good")).isEqualTo(1);
      assertThat(number(result, "problems")).isEqualTo(1);
      assertThat(number(result, "notReviewed")).isEqualTo(3);
      assertThat(list(result, "steps").get(1)).containsEntry("status", "problem").containsEntry("comment", "Not built");

      // the agent may not throw that away without asking
      assertThat(error("start_review", "{" + STEPS + "}")).contains("replace=true");
      sync(mark + "1,'status':null}");
      assertThat(number(call("get_review", "{}"), "problems")).isZero();
      call("start_review", "{" + STEPS + ",'replace':true}");
      assertThat(number(call("get_review", "{}"), "good")).isZero();

      // meant for the old review, or for a step that does not exist
      sync(mark + "0,'status':'good'}");
      final long newId = ((Number) ((JsonObject) sync("").get("review")).get("id")).longValue();
      for (String wrong : List.of("-1", "5", "'x'")) {
        sync(",'mark':{'review':" + newId + ",'step':" + wrong + ",'status':'good'}");
      }
      assertThat(number(call("get_review", "{}"), "good")).isZero();
    }

    @Test
    void tellsWhichRoutesRanAndFailedAlsoAfterClearing() {
      start();
      assertThat(list(call("get_review", "{}"), "steps").get(0))
          .containsEntry("hasRun", false).containsEntry("hasFailed", false);

      // storeRoute is called by orderRoute
      send("direct:order", "x");
      send("direct:broken", "x");
      sync("");
      call("clear_messages", "{}");

      assertThat(list(call("get_review", "{}"), "steps")).allSatisfy(step -> {
        final Object routeId = step.get("routeId");
        if (routeId == null) {
          assertThat(step).doesNotContainKeys("hasRun", "hasFailed");
        } else {
          assertThat(step).as(step.toJson()).containsEntry("hasRun", !"retryRoute".equals(routeId))
              .containsEntry("hasFailed", "brokenRoute".equals(routeId));
        }
      });
    }

    @Test
    void refusesAReviewThatIsNotComplete() {
      assertThat(error("get_review", "{}")).contains("start_review");
      assertThat(error("show_in_ui", "{'what':'review'}")).contains("start_review");
      assertThat(error("start_review", "{'title':'x','steps':[]}")).contains("1 to 50");
      assertThat(error("start_review", "{'title':'x','steps':['a']}")).contains("must be an object");
      assertThat(error("start_review", "{'title':'x','steps':[{'title':'a'}]}")).isEqualTo("text is missing");
      assertThat(error("start_review", "{'title':'x','steps':[{'title':'a','text':'b','routeId':'nope'}]}")).contains("nope");
      assertThat(error("start_review", "{'title':'x','steps':[" + "{'title':'a','text':'b'},".repeat(50)
          + "{'title':'a','text':'b'}]}")).contains("1 to 50");
    }

    @Test
    void opensAStep() {
      start();
      assertThat(shown("{'what':'review','step':3}")).containsEntry("what", "review")
          .hasEntrySatisfying("guide", guide -> assertThat(guide.toString()).isEqualTo(String.valueOf(ui.review().id())))
          .hasEntrySatisfying("step", step -> assertThat(step.toString()).isEqualTo("3"));
      // chosen just before another review was started
      final JsonObject late = new JsonObject();
      late.put("what", "review");
      late.put("guide", ui.review().id() - 1);
      assertThatThrownBy(() -> ui.show(late)).hasMessageContaining("Another review was started");
      assertThat(shown("{'what':'review','step':99}"))
          .hasEntrySatisfying("step", step -> assertThat(step.toString()).isEqualTo("5"));
    }
  }

  @Nested
  class GuidedTutorial {

    @Test
    void explainsTheServiceWithRealMessages() {
      send("direct:order", "{\"id\":4711,\"password\":\"p1\"}");
      final long messageId = messages.getMessageList().stream()
          .filter(message -> message.getEndpoint() != null && message.getMessageBody() != null)
          .findFirst().orElseThrow().getId();
      link("{'tab':'a'}");
      final JsonObject started = call("start_tutorial", "{'title':'Orders','steps':["
          + "{'title':'What it is for','text':'It stores orders.'},"
          + "{'title':'An order comes in','text':'It takes the order.','routeId':'orderRoute','messageId':" + messageId + "}]}");
      assertThat((JsonArray) started.get("routesNotExplained"))
          .containsExactlyInAnyOrder("storeRoute", "brokenRoute", "retryRoute");

      // the user can clear them during the tutorial
      call("clear_messages", "{}");
      final JsonObject answer = link("{'tab':'a'}");
      assertThat((JsonObject) answer.get("command")).containsEntry("what", "tutorial");
      final JsonObject tutorial = (JsonObject) answer.get("tutorial");
      assertThat((JsonArray) tutorial.get("notExplained")).hasSize(3);
      final List<JsonObject> steps = list(tutorial, "steps");
      assertThat(steps).hasSize(2);
      assertThat(steps.get(0)).doesNotContainKeys("message", "routeId");
      assertThat((JsonObject) steps.get(1).get("message")).containsKeys("id", "endpoint")
          .hasEntrySatisfying("body", body -> assertThat((String) body).contains("4711").doesNotContain("p1"));

      assertThat(link("{'tab':'a','tutorial':" + tutorial.get("id") + "}")).doesNotContainKey("tutorial");
      call("start_tutorial", "{'title':'Again','steps':[{'title':'a','text':'b'}]}");
      assertThat((JsonObject) link("{'tab':'a','tutorial':" + tutorial.get("id") + "}").get("tutorial"))
          .containsEntry("title", "Again");
    }

    @Test
    void aStepCanShowATest() {
      call("start_tutorial", "{'title':'x','steps':[{'title':'Unit tests','text':'Without backends.',"
          + "'code':'weaveById','codeTitle':'OrderTest.java'},{'title':'a','text':'b','codeTitle':'no code'}]}");
      final List<JsonObject> steps = list((JsonObject) link("{'tab':'a'}").get("tutorial"), "steps");
      assertThat(steps.get(0)).containsEntry("code", "weaveById").containsEntry("codeTitle", "OrderTest.java");
      assertThat(steps.get(1)).doesNotContainKeys("code", "codeTitle");
    }

    @Test
    void theAgentKnowsAndChoosesTheStep() {
      assertThat(error("show_in_ui", "{'what':'tutorial'}")).contains("start_tutorial");
      assertThat(error("start_tutorial", "{'title':'x','steps':[{'title':'a','text':'b','messageId':99}]}"))
          .contains("no recorded message");
      link("{'tab':'a','screen':{'page':'debugger','tutorialStep':2}}");
      assertThat((JsonObject) call("get_ui_selection", "{}").get("screen")).containsKey("tutorialStep");
      call("start_tutorial", "{'title':'x','steps':[{'title':'a','text':'b'},{'title':'c','text':'d'}]}");
      lastCommand = ((Number) ((JsonObject) link("{'tab':'a'}").get("command")).get("number")).longValue();
      assertThat(shown("{'what':'tutorial','step':2}")).containsEntry("what", "tutorial")
          .hasEntrySatisfying("step", step -> assertThat(step.toString()).isEqualTo("2"));
    }
  }

  @Nested
  class SendToRoute {

    @Test
    void sendsAMessageAndReturnsTheResultAndTheFlow() {
      context.getEndpoint("mock:db", MockEndpoint.class).whenAnyExchangeReceived(exchange -> exchange.getMessage().setBody("stored " + exchange.getMessage()
          .getBody(String.class)
          + " for " + exchange.getMessage().getHeader("customer") + " password=secret1"));

      final JsonObject result = call("send_to_route",
          "{'routeId':'storeRoute','body':'order 1','headers':{'customer':42,'token':'abc'}}");

      assertThat(result).containsEntry("finished", true).containsEntry("failed", false)
          .containsEntry("body", "stored order 1 for 42 password=***").doesNotContainKey("info");
      assertThat(result.toJson()).doesNotContain("abc");
      final JsonObject flow = call("get_flow", "{'exchangeId':'" + result.get("exchangeId") + "'}");
      assertThat(flow).containsEntry("routeId", "storeRoute");
    }

    @Test
    void returnsTheErrorOfTheRoute() {
      assertThat(call("send_to_route", "{'routeId':'brokenRoute','body':'x'}")).containsEntry("failed", true)
          .containsEntry("error", "java.lang.IllegalStateException: no stock").doesNotContainKey("body");
      assertThat(call("send_to_route", "{'routeId':'retryRoute'}")).containsEntry("failed", false)
          .containsEntry("handledError", "java.lang.IllegalStateException: warehouse is closed");
    }

    @Test
    void saysThatTheMessageIsNotRecordedWhenTracingIsOff() {
      tracer.activateTracing(false);
      assertThat((String) call("send_to_route", "{'routeId':'storeRoute'}").get("info")).contains("set_tracing");
    }

    @Test
    void doesNotWaitLongerThanAsked() throws Exception {
      final CountDownLatch slow = new CountDownLatch(1);
      context.getEndpoint("mock:db", MockEndpoint.class).whenAnyExchangeReceived(exchange -> slow.await());
      try {
        for (int i = 0; i < 4; i++) {
          assertThat(call("send_to_route", "{'routeId':'storeRoute','waitSeconds':1}"))
              .containsEntry("finished", false).containsKey("exchangeId").doesNotContainKey("body");
        }
        assertThat(error("send_to_route", "{'routeId':'storeRoute'}")).contains("Too many");
      } finally {
        slow.countDown();
      }
      final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
      while (raw("send_to_route", "{'routeId':'brokenRoute'}").get("isError").equals(true)) {
        assertThat(System.nanoTime()).as("the messages that were waiting are never done").isLessThan(deadline);
        Thread.sleep(20);
      }
    }

    @Test
    void onlyAcceptsDirectAndSedaRoutes() throws Exception {
      context.addRoutes(new RouteBuilder() {

        @Override
        public void configure() {
          from("timer:tick?delay=600000").routeId("timerRoute").to("mock:db");
          from("seda:queue").routeId("sedaRoute").to("mock:db");
        }
      });

      assertThat(error("send_to_route", "{'routeId':'timerRoute'}")).contains("direct: or seda:");
      assertThat(call("send_to_route", "{'routeId':'sedaRoute'}")).containsEntry("finished", true);
      for (String notARoute : List.of("nope", "direct:store", "file:/tmp", "log:x")) {
        assertThat(error("send_to_route", "{'routeId':'" + notARoute + "'}")).contains("no running route");
      }
    }

    @Test
    void refusesHeadersOfCamelAndWrongArguments() {
      for (String header : List.of("CamelFileName", "camelHttpUri", " CamelSqlQuery", "org.apache.camel.x", "CAMELx",
          "kafka.OVERRIDE_TOPIC", "To", "bcc", "JMSReplyTo")) {
        assertThat(error("send_to_route", "{'routeId':'storeRoute','headers':{'" + header + "':'x'}}"))
            .contains("not allowed");
      }
      assertThat(error("send_to_route", "{'routeId':'storeRoute','headers':{'a':{'b':1}}}")).contains("header a");
      assertThat(error("send_to_route", "{'routeId':'storeRoute','headers':'a=b'}")).contains("headers must be");
      assertThat(error("send_to_route", "{'routeId':'storeRoute','body':{'a':1}}")).contains("body must be a text");
      assertThat(error("send_to_route", "{'body':'x'}")).contains("routeId is missing");
      context.getEndpoint("mock:db", MockEndpoint.class).expectedMessageCount(0);
      assertThat(context.getEndpoint("mock:db", MockEndpoint.class).getReceivedCounter()).isZero();
    }

    @Test
    void isOffUntilItIsSwitchedOn() {
      server = McpServer.create(true, TOKEN, false, new DebuggerAccess(context, "Test", tracer, messages,
          new RouteContextService(context), ui));

      assertThat(error("send_to_route", "{'routeId':'storeRoute','body':'x'}"))
          .contains("camelbee.mcp.trigger-enabled=true");
      assertThat(context.getEndpoint("mock:db", MockEndpoint.class).getReceivedCounter()).isZero();
    }
  }
}
