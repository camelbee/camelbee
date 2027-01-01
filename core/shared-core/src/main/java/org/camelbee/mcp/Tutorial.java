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

import java.util.List;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;

/**
 * An agent explains the application to the user, step by step in the UI. CamelBee adds which routes
 * were not explained. It says nothing about whether the code is good; that is a {@link Review}.
 */
record Tutorial(long id, String title, List<JsonObject> steps, List<String> notExplained) {

  static Tutorial create(DebuggerAccess debugger, long id, JsonObject arguments) {
    final String title = Arguments.cut(Arguments.requiredText(arguments, GuideSteps.TITLE), GuideSteps.SHORT_TEXT);
    final GuideSteps sent = GuideSteps.read(debugger, arguments);
    return new Tutorial(id, title, sent.steps(), sent.leftOut());
  }

  JsonObject json() {
    final JsonObject json = new JsonObject();
    json.put("id", id);
    json.put(GuideSteps.TITLE, title);
    json.put(GuideSteps.STEPS, new JsonArray(steps));
    json.put("notExplained", new JsonArray(notExplained));
    return json;
  }
}
