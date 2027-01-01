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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.net.SocketAddress;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** How the answers of the shared classes become JAX-RS responses. */
@ExtendWith(MockitoExtension.class)
class McpControllersTest {

  private final InputStream body = new ByteArrayInputStream(new byte[0]);

  @Mock
  private McpServer mcpServer;

  @Mock
  private UiLink uiLink;

  @Mock
  private HttpServerRequest request;

  @InjectMocks
  private McpController mcpController;

  @InjectMocks
  private UiLinkController uiLinkController;

  @Test
  void passesOnStatusHeadersAndBody() {
    when(request.remoteAddress()).thenReturn(SocketAddress.inetSocketAddress(4711, "10.0.0.7"));
    when(mcpServer.handle(any())).thenReturn(new McpResponse(401, Map.of("WWW-Authenticate", "Bearer"), "{}"));

    final Response response = mcpController.post(body, request);

    assertEquals(401, response.getStatus());
    assertEquals("Bearer", response.getHeaderString("WWW-Authenticate"));
    assertEquals(MediaType.APPLICATION_JSON_TYPE, response.getMediaType());
    assertEquals("{}", response.getEntity());
  }

  @Test
  void answersWithoutABodyAndForAnUnknownAddress() {
    when(mcpServer.handle(any())).thenReturn(McpResponse.empty(202));

    final Response response = mcpController.post(body, request);

    assertEquals(202, response.getStatus());
    assertNull(response.getMediaType());
    assertFalse(response.hasEntity());
  }

  @Test
  void hasNoStreamAndNoSession() {
    assertEquals(404, mcpController.get().getStatus());
    when(mcpServer.isEnabled()).thenReturn(true);
    assertEquals(405, mcpController.get().getStatus());
    assertEquals(405, mcpController.delete().getStatus());
  }

  @Test
  void answersTheUi() {
    when(uiLink.link(same(body))).thenReturn(McpResponse.json(200, "{\"enabled\":true}"));
    when(uiLink.code(same(body))).thenReturn(McpResponse.empty(404));

    assertEquals("{\"enabled\":true}", uiLinkController.link(body).getEntity());
    final Response code = uiLinkController.code(body);
    assertEquals(404, code.getStatus());
    assertFalse(code.hasEntity());
  }

  @Test
  void createsBothAtStartup() {
    mcpController.onStart(null);
    uiLinkController.onStart(null);
    verify(mcpServer).isEnabled();
    verify(uiLink).isEnabled();
  }
}
