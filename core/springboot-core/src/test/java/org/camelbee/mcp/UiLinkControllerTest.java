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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;

/** How the answers of {@link UiLink} become Spring responses. */
class UiLinkControllerTest {

  private final UiLink uiLink = mock(UiLink.class);
  private final UiLinkController controller = new UiLinkController(uiLink);

  @Test
  void passesOnStatusAndBody() throws IOException {
    when(uiLink.link(any())).thenReturn(McpResponse.json(200, "{\"enabled\":true}"));

    final var response = controller.link(new MockHttpServletRequest());

    assertEquals(200, response.getStatusCode().value());
    assertEquals(MediaType.APPLICATION_JSON, response.getHeaders().getContentType());
    assertEquals("{\"enabled\":true}", response.getBody());
  }

  @Test
  void answersWithoutABody() throws IOException {
    when(uiLink.code(any())).thenReturn(McpResponse.empty(404));

    final var response = controller.code(new MockHttpServletRequest());

    assertEquals(404, response.getStatusCode().value());
    assertFalse(response.hasBody());
  }
}
