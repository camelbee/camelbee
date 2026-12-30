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

package org.camelbee.utils;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.stream.Collectors;
import org.camelbee.masking.Masker;

/** The JVM's start arguments as the UI shows them, without the secrets they may carry. */
public final class JvmArguments {

  private static final Masker MASKER = Masker.withDefaults();

  private JvmArguments() {
  }

  /** Returns the arguments of this JVM, comma-separated. */
  public static String describe() {
    return describe(ManagementFactory.getRuntimeMXBean().getInputArguments());
  }

  static String describe(List<String> arguments) {
    return arguments.stream().map(JvmArguments::mask).collect(Collectors.joining(", "));
  }

  private static String mask(String argument) {
    final int equals = argument.indexOf('=');
    if (argument.startsWith("-D") && equals > 0 && MASKER.isSensitiveKey(argument.substring(2, equals))) {
      return argument.substring(0, equals + 1) + Masker.MASK;
    }
    return MASKER.maskUri(argument);
  }
}
