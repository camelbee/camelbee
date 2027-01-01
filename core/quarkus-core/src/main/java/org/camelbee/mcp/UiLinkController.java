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

import io.quarkus.arc.properties.IfBuildProperty;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;
import java.io.InputStream;

/**
 * The calls the UI makes to work together with an AI agent. They need the login of the UI, as the
 * other endpoints do. Everything happens in {@link UiLink}.
 */
@Path("/")
@IfBuildProperty(name = "camelbee.context-enabled", stringValue = "true")
public class UiLinkController {

  @Inject
  UiLink uiLink;

  /** Creates it at startup, so that a warning about the settings is in the log from the beginning. */
  void onStart(@Observes StartupEvent event) {
    uiLink.isEnabled();
  }

  @POST
  @Path(UiLink.LINK_PATH)
  @Consumes(McpResponse.CONTENT_TYPE)
  public Response link(InputStream body) {
    return respond(uiLink.link(body));
  }

  @POST
  @Path(UiLink.CODE_PATH)
  @Consumes(McpResponse.CONTENT_TYPE)
  public Response code(InputStream body) {
    return respond(uiLink.code(body));
  }

  private static Response respond(McpResponse answer) {
    final Response.ResponseBuilder response = Response.status(answer.status());
    if (answer.body() != null) {
      response.type(McpResponse.CONTENT_TYPE).entity(answer.body());
    }
    return response.build();
  }
}
