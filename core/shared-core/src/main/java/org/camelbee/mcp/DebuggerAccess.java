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

import org.apache.camel.CamelContext;
import org.camelbee.debugger.service.MessageService;
import org.camelbee.debugger.service.RouteContextService;
import org.camelbee.tracers.TracerService;

/**
 * The parts of a running application that the tools work with.
 *
 * @param camelContext the application.
 * @param framework    name and version of the framework it runs on.
 * @param tracer       the tracer.
 * @param messages     the recorded messages.
 * @param routes       the routes.
 * @param ui           the connection to the UI.
 */
public record DebuggerAccess(CamelContext camelContext, String framework, TracerService tracer,
                             MessageService messages, RouteContextService routes, UiLink ui) {

  RouteNames routeNames() {
    return new RouteNames(routes.getCamelRoutes());
  }
}
