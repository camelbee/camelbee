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

package org.camelbee;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plays the user in the UI and an AI agent at the same time, against a running application.
 *
 * <p>The rules are tested in the shared module. This proves what is different per runtime: that the
 * two endpoints are there, need the login, and that the settings of the application are found.
 */
final class UiLinkCheck {

  static final String PASSWORD = "a-password-for-this-test";

  private static final HttpClient HTTP = HttpClient.newHttpClient();

  private UiLinkCheck() {
  }

  private static HttpResponse<String> post(String url, String token, String body) throws Exception {
    final HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body.replace('\'', '"')));
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static String agent(String server, String tool, String arguments) throws Exception {
    final HttpResponse<String> response = post(server + "/camelbee/mcp", McpEndpointCheck.TOKEN,
        "{'jsonrpc':'2.0','id':1,'method':'tools/call','params':{'name':'" + tool + "','arguments':" + arguments + "}}");
    assertThat(response.statusCode()).isEqualTo(200);
    return response.body().replace("\\\"", "\"");
  }

  private static String find(String text, String pattern) {
    final Matcher matcher = Pattern.compile(pattern).matcher(text);
    assertThat(matcher.find()).as(text).isTrue();
    return matcher.group(1);
  }

  static void uiAndAgentWorkTogether(String server) throws Exception {
    final String link = server + "/camelbee/ui/link";
    assertThat(post(link, null, "{}").statusCode()).isEqualTo(401);
    assertThat(post(link, McpEndpointCheck.TOKEN, "{}").statusCode()).as("the token of an agent").isEqualTo(401);
    assertThat(post(server + "/camelbee/ui/code", null, "{}").statusCode()).isEqualTo(401);

    final String login = find(post(server + "/camelbee/auth/login", null,
        "{'username':'camelbee','password':'" + PASSWORD + "'}").body(), "\"token\"\\s*:\\s*\"([^\"]+)\"");

    final HttpResponse<String> first = post(link, login, "{'tab':'a','screen':{'page':'debugger','filter':'4711'}}");
    assertThat(first.statusCode()).isEqualTo(200);
    assertThat(first.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
    assertThat(first.body()).contains("\"enabled\":true", "\"codeEnabled\":true");

    assertThat(agent(server, "get_ui_selection", "{}")).contains("4711");
    agent(server, "show_in_ui", "{'what':'metrics','note':'look at the memory'}");
    assertThat(post(link, login, "{'tab':'a'}").body()).contains("look at the memory", "\"agentActive\":true");

    aWaitingAgentStopsNobodyElse(server, link, login);
  }

  /** The agent waits inside a request, which must not keep the web server from answering others. */
  private static void aWaitingAgentStopsNobodyElse(String server, String link, String login) throws Exception {
    final CompletableFuture<String> waiting = CompletableFuture.supplyAsync(() -> {
      try {
        return agent(server, "wait_for_ui_questions", "{'seconds':30}");
      } catch (Exception e) {
        throw new CompletionException(e);
      }
    });
    Thread.sleep(500);
    final long start = System.nanoTime();
    for (int i = 0; i < 10; i++) {
      agent(server, "get_overview", "{}");
      assertThat(post(link, login, "{'tab':'a'}").body()).contains("\"agentListening\":true");
    }
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(10));
    assertThat(waiting).isNotDone();

    post(link, login, "{'tab':'a','question':{'id':'a-1','kind':'chat','text':'why did it fail?'}}");
    assertThat(waiting.get(5, TimeUnit.SECONDS)).contains("why did it fail?");
    agent(server, "answer_ui_question", "{'questionId':'a-1','text':'no stock'}");
    assertThat(post(link, login, "{'tab':'a','waitingFor':['a-1']}").body()).contains("no stock");
  }

  /** Every tool that only reads has to work with the libraries of this runtime. */
  static void everyReadingToolAnswers(String server) throws Exception {
    for (String tool : new String[]{"get_overview", "get_routes", "find_flows", "get_statistics", "get_metrics",
        "get_health", "get_ui_questions"}) {
      assertThat(agent(server, tool, "{}")).as(tool).contains("\"isError\":false");
    }
  }

  static void codeAndSettingsAreShown(String server, String routeId, String setting, String secret) throws Exception {
    final String code = agent(server, "get_route_code", "{'routeId':'" + routeId + "'}");
    assertThat(code).contains("\"isError\":false", setting).doesNotContain(secret);
  }

  static void isOffWithoutALogin(String server) throws Exception {
    assertThat(post(server + "/camelbee/ui/link", null, "{'tab':'a'}").body())
        .contains("\"enabled\":false", "\"codeEnabled\":false").doesNotContain("agentActive");
    assertThat(post(server + "/camelbee/ui/code", null, "{'routeId':'a'}").statusCode()).isEqualTo(404);
  }
}
