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

import org.apache.camel.util.json.JsonObject;
import org.camelbee.debugger.model.exchange.MessageListInfo;

/** {@code get_overview}: what application this is, and whether there is anything to look at. */
final class OverviewTool {

  private OverviewTool() {
  }

  static McpTool create(DebuggerAccess debugger) {

    return new McpTool("get_overview", "Overview of the application",
        "Tells which Camel application this is, whether tracing is on, and how many messages are "
            + "recorded. Start here. Messages are only recorded while tracing is on.",
        McpTool.noArguments(), true, arguments -> {
          final MessageListInfo messages = debugger.messages().getMessageListInfo();

          final JsonObject overview = new JsonObject();
          overview.put("application", debugger.camelContext().getName());
          overview.put("framework", debugger.framework());
          overview.put("camelVersion", debugger.camelContext().getVersion());
          overview.put("camelBeeVersion", McpServer.VERSION);
          overview.put("routes", debugger.camelContext().getRoutesSize());
          overview.put("tracingOn", debugger.tracer().isTracingActivated());
          overview.put("recordedMessages", messages.getCount());
          overview.put("messageLimitReached", messages.isCapReached());
          overview.put("openQuestionsInUi", debugger.ui().openQuestions().size());
          return overview;
        });
  }
}
