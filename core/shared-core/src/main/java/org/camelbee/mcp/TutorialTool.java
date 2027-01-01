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

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/** {@code start_tutorial}: explains the application step by step; see {@link Tutorial}. */
final class TutorialTool {

  private TutorialTool() {
  }

  static McpTool create(DebuggerAccess debugger) {
    return new McpTool("start_tutorial", "Explain this service step by step",
        "Shows the user a tutorial in the CamelBee UI about what this service does, one step at a time, with the "
            + "route, its code and a real message next to it. Use it when they ask to explain the service. First "
            + "read get_routes, the source and the design documents in the project, and find_flows for a recorded "
            + "request. Begin with what the service is for and who uses it. Then follow one request: where it comes "
            + "in, what each route does, which systems it calls, and what happens on an error. Give each step the "
            + "messageId of the real message, from get_flow. Without a recorded request, offer to send one with "
            + "send_to_route, or go on without. When the project has tests, end with how it is tested, one step "
            + "for each kind of test: what really runs, what is replaced by a mock, and how the test sees what "
            + "arrived in the other systems. Show a short piece of a real test in code, and close with what no "
            + "test checks. Follow the guide of the project for this when it has one. Write for somebody who does not know the service: short, plain "
            + "sentences without markdown, because the text can be read aloud. Say so when you are not sure. The "
            + "user can ask for the details of a step in the chat; tutorialStep on their screen tells which one they see.",
        Arguments.schema()
            .text(GuideSteps.TITLE, "the name of the service")
            .list(GuideSteps.STEPS, "1 to " + GuideSteps.MAX_STEPS + " steps, about 5 to 15 is best",
                GuideSteps.schema("the explanation, a few sentences")
                    .number(GuideSteps.MESSAGE_ID, "a recorded message that shows it, from the steps of get_flow")
                    .text(GuideSteps.CODE, "a piece of source from the project that is not a route, such as a test; needs "
                        + "camelbee.code-enabled")
                    .text(GuideSteps.CODE_TITLE, "the name of the file of code")
                    .build())
            .require(GuideSteps.TITLE, GuideSteps.STEPS).build(),
        false, arguments -> {
          UiTools.checkEnabled(debugger);
          final Tutorial tutorial = debugger.ui().startTutorial(id -> Tutorial.create(debugger, id, arguments));

          final JsonObject command = new JsonObject();
          command.put("what", "tutorial");
          command.put("guide", tutorial.id());
          command.put("step", 1);
          final JsonObject result = new JsonObject();
          result.put("openTabs", debugger.ui().show(command));
          result.put("steps", tutorial.steps().size());
          result.put("routesNotExplained", new JsonArray(tutorial.notExplained()));
          return result;
        });
  }
}
