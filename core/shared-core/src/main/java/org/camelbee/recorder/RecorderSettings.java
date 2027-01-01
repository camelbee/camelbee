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

package org.camelbee.recorder;

import java.util.Set;

/**
 * What the recorder writes, and the name it writes under.
 *
 * @param bodies         whether bodies and headers are written too. They are masked like everywhere else.
 * @param maxBodyLength  longest body to write, in characters; zero or less for no limit of its own.
 * @param excludedRoutes ids of routes whose flows are not written, such as a timer that runs all the time.
 * @param service        the name of the application.
 * @param version        the version of the application, or null.
 * @param instance       tells the running copies of the application apart; null makes one up at the first event.
 */
public record RecorderSettings(boolean bodies, int maxBodyLength, Set<String> excludedRoutes, String service,
                               String version, String instance) {

  /** Longest body written when nothing else is configured. */
  public static final int DEFAULT_MAX_BODY_LENGTH = 10_000;

  /** Copies the routes, so that the settings cannot change later. */
  public RecorderSettings {
    excludedRoutes = Set.copyOf(excludedRoutes);
  }
}
