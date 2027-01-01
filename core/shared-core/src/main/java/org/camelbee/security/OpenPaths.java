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

package org.camelbee.security;

import org.camelbee.http.UiPaths;

/**
 * Which addresses of CamelBee an application offers. What is closed answers 404, as if CamelBee were
 * not there.
 *
 * @param endpoints whether there is anything at all under {@code /camelbee} (camelbee.context-enabled).
 * @param ui        whether the screens are there too (camelbee.ui-enabled).
 */
public record OpenPaths(boolean endpoints, boolean ui) {

  /** Everything is open. */
  public static final OpenPaths ALL = new OpenPaths(true, true);

  /**
   * Whether a request has to be answered with 404.
   *
   * @param path     the path of the request as the client wrote it, possibly null.
   * @param basePath what comes before {@code /camelbee} in this application; empty, {@code /} or null for nothing.
   * @return true when the path belongs to a closed part of CamelBee.
   */
  public boolean isClosed(String path, String basePath) {
    if (path == null || endpoints && ui) {
      return false;
    }
    final String base = basePath == null || basePath.isBlank() ? "" : basePath;
    return closes(AuthPaths.canonicalize(path, true), AuthPaths.canonicalize(base, true))
        || closes(AuthPaths.canonicalize(path, false), AuthPaths.canonicalize(base, false));
  }

  private boolean closes(String path, String base) {
    final String start = "/".equals(base) ? UiPaths.UI_PREFIX : base + UiPaths.UI_PREFIX;
    if (!path.equals(start) && !path.startsWith(start + "/")) {
      return false;
    }
    return !endpoints || !UiPaths.isApi(path.substring(start.length() - UiPaths.UI_PREFIX.length()));
  }
}
