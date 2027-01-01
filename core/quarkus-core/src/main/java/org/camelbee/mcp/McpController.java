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
import io.vertx.core.http.HttpServerRequest;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import java.io.InputStream;

/**
 * The endpoint AI agents connect to. Everything, the check of the token included, happens in
 * {@link McpServer}.
 */
@Path("/")
@IfBuildProperty(name = "camelbee.context-enabled", stringValue = "true")
public class McpController {

  @Inject
  McpServer mcpServer;

  /** Creates the server at startup, so that a generated token and its warnings are in the log before it is needed. */
  void onStart(@Observes StartupEvent event) {
    mcpServer.isEnabled();
  }

  /**
   * Answers a request of an agent.
   *
   * @param body    the body.
   * @param request the request, for the headers and the address it came from.
   * @return the answer.
   */
  @POST
  @Path(McpServer.PATH)
  @Consumes(McpResponse.CONTENT_TYPE)
  public Response post(InputStream body, @Context HttpServerRequest request) {
    final String client = request.remoteAddress() == null ? null : request.remoteAddress().hostAddress();
    // A lambda, not a method reference: that would refer to a class of Vert.x 5, and Quarkus 3 has Vert.x 4.
    final McpResponse answer = mcpServer.handle(new McpRequest(name -> request.getHeader(name), client, body));

    final Response.ResponseBuilder response = Response.status(answer.status());
    answer.headers().forEach(response::header);
    if (answer.body() != null) {
      response.type(McpResponse.CONTENT_TYPE).entity(answer.body());
    }
    return response.build();
  }

  /** There is no stream to listen to, and no session to end. */
  @GET
  @Path(McpServer.PATH)
  public Response get() {
    return Response.status(mcpServer.isEnabled() ? 405 : 404).build();
  }

  /** See {@link #get()}. */
  @DELETE
  @Path(McpServer.PATH)
  public Response delete() {
    return get();
  }
}
