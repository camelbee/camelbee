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
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The calls the UI makes to work together with an AI agent. They need the login of the UI, as the
 * other endpoints do. Everything happens in {@link UiLink}.
 */
@RestController
@CrossOrigin(origins = {"${camelbee.cors.origins:}"})
@ConditionalOnProperty(value = "camelbee.context-enabled", havingValue = "true")
public class UiLinkController {

  private final UiLink uiLink;

  public UiLinkController(UiLink uiLink) {
    this.uiLink = uiLink;
  }

  @PostMapping(value = UiLink.LINK_PATH, consumes = McpResponse.CONTENT_TYPE)
  public ResponseEntity<String> link(HttpServletRequest request) throws IOException {
    return respond(uiLink.link(request.getInputStream()));
  }

  @PostMapping(value = UiLink.CODE_PATH, consumes = McpResponse.CONTENT_TYPE)
  public ResponseEntity<String> code(HttpServletRequest request) throws IOException {
    return respond(uiLink.code(request.getInputStream()));
  }

  private static ResponseEntity<String> respond(McpResponse answer) {
    final ResponseEntity.BodyBuilder response = ResponseEntity.status(answer.status());
    return answer.body() == null
        ? response.build()
        : response.contentType(MediaType.APPLICATION_JSON).body(answer.body());
  }
}
