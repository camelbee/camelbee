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

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * The endpoint AI agents connect to. Everything, the check of the token included, happens in
 * {@link McpServer}.
 */
@RestController
@ConditionalOnProperty(value = "camelbee.context-enabled", havingValue = "true")
public class McpController {

  private final McpServer mcpServer;

  public McpController(McpServer mcpServer) {
    this.mcpServer = mcpServer;
  }

  /**
   * Answers a request of an agent.
   *
   * @param request the request.
   * @return the answer.
   * @throws IOException when the body cannot be read.
   */
  @PostMapping(value = McpServer.PATH, consumes = McpResponse.CONTENT_TYPE)
  public ResponseEntity<String> post(HttpServletRequest request) throws IOException {
    final McpResponse answer = mcpServer.handle(
        new McpRequest(request::getHeader, request.getRemoteAddr(), request.getInputStream()));

    final ResponseEntity.BodyBuilder response = ResponseEntity.status(answer.status());
    answer.headers().forEach(response::header);
    return answer.body() == null
        ? response.build()
        : response.contentType(MediaType.APPLICATION_JSON).body(answer.body());
  }

  /** There is no stream to listen to, and no session to end. */
  @RequestMapping(value = McpServer.PATH, method = {RequestMethod.GET, RequestMethod.DELETE})
  public ResponseEntity<Void> notSupported() {
    return ResponseEntity.status(mcpServer.isEnabled() ? 405 : 404).build();
  }
}
