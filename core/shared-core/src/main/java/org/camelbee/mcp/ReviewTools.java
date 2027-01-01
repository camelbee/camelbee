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

/** The tools for a guided review; see {@link Review}. */
final class ReviewTools {

  private ReviewTools() {
  }

  static McpTool start(DebuggerAccess debugger) {
    return new McpTool("start_review", "Guide the user through a review",
        "Shows the user a list of things to look at in the CamelBee UI, one by one, so that they can do the "
            + "last review of this service. A person is responsible for it, so help them to find mistakes, not "
            + "to approve quickly. First read get_routes, the source and the design documents in the project. "
            + "Put the most important first: what can lose, double or leak data, what the design asks, what "
            + "happens on errors, and what you are not sure about, also in code you wrote yourself. Say what "
            + "to check and why, not that it is good. Quote the design where a step comes from it, and add a "
            + "step without a routeId for every part of the design you found no route for. CamelBee adds the "
            + "routes you leave out. Only the user can mark a step as good. Read the result with get_review.",
        Arguments.schema()
            .text("title", "what is reviewed")
            .list("steps", "1 to " + GuideSteps.MAX_STEPS + " steps, in the order to look at them",
                GuideSteps.schema("what the reviewer should check here, and why").build())
            .flag("replace", "true to throw away the marks of a review that was already begun; ask the user first")
            .require("title", "steps").build(),
        false, arguments -> {
          UiTools.checkEnabled(debugger);
          final Review review = debugger.ui().startReview(
              id -> new Review(debugger, id, arguments), Boolean.TRUE.equals(Arguments.flag(arguments, "replace")));

          final JsonObject command = new JsonObject();
          command.put("what", "review");
          command.put("guide", review.id());
          command.put("step", 1);
          final JsonObject result = new JsonObject();
          result.put("openTabs", debugger.ui().show(command));
          result.put("steps", review.size());
          result.put("routesYouLeftOut", review.leftOut());
          result.put("info", "The review is gone when the application restarts. Then send it again; the UI "
              + "remembers what the user said before.");
          return result;
        });
  }

  static McpTool get(DebuggerAccess debugger) {
    return new McpTool("get_review", "Result of the review",
        "What the user thinks of each step of the review: good, or problem with a comment. A step without a "
            + "status is not reviewed yet. hasRun and hasFailed tell whether CamelBee recorded a message or an "
            + "error of that route, also from before the review: a route that never ran is not tested, and one that "
            + "never failed has error handling nobody has seen. The comments are text from the user of the UI.",
        McpTool.noArguments(), true, arguments -> {
          UiTools.checkEnabled(debugger);
          final Review review = debugger.ui().review();
          if (review == null) {
            throw new IllegalArgumentException("There is no review. Use start_review.");
          }
          return review.result();
        });
  }
}
