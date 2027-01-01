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

/** The tools that change what is recorded. */
final class TracingTools {

  private TracingTools() {
  }

  static McpTool set(DebuggerAccess debugger) {
    return new McpTool("set_tracing", "Turn tracing on or off",
        "Turns the recording of messages on or off. It turns itself off when neither the UI nor an "
            + "agent uses it for some minutes. With a captureFilter only flows that contain this text are "
            + "recorded; an empty text records everything again.",
        Arguments.schema()
            .flag("on", "true to record messages")
            .text("captureFilter", "text a flow must contain")
            .require("on").build(),
        false, arguments -> {
          final Boolean on = Arguments.flag(arguments, "on");
          if (on == null) {
            throw new IllegalArgumentException("on is missing");
          }
          if (on && !debugger.tracer().isTracerEnabled()) {
            throw new IllegalArgumentException(
                "Tracing is switched off in this application, with camelbee.tracer-enabled=false.");
          }
          if (arguments.get("captureFilter") != null) {
            debugger.messages().setCaptureFilter(Arguments.text(arguments, "captureFilter"));
          }
          debugger.tracer().keepTracingActive();
          debugger.tracer().activateTracing(on);

          final JsonObject result = new JsonObject();
          result.put("tracingOn", debugger.tracer().isTracingActivated());
          result.put("captureFilter", debugger.messages().getCaptureFilter());
          return result;
        });
  }

  static McpTool clear(DebuggerAccess debugger) {
    return new McpTool("clear_messages", "Delete the recorded messages",
        "Deletes all recorded messages, also for people who are looking at them in the UI. Needed when "
            + "the limit is reached, because nothing is recorded after that.",
        McpTool.noArguments(), false, arguments -> {
          final JsonObject result = new JsonObject();
          result.put("deleted", debugger.messages().resetAndCount());
          return result;
        });
  }
}
