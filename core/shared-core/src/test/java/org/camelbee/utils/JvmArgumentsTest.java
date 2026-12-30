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

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JvmArgumentsTest {

  @Test
  @DisplayName("secrets passed as system properties are masked, everything else is shown")
  void masksSecrets() {
    assertThat(JvmArguments.describe(List.of("-Xmx256m", "-Dcamelbee.password=s3cret", "-Dmy.api-key=a=b",
        "-Djavax.net.ssl.keyStorePassword=changeit", "-Dcamelbee.username=camelbee", "-Dverbose",
        "-Ddb.url=postgresql://app:hunter2@db/orders")))
        .isEqualTo("-Xmx256m, -Dcamelbee.password=***, -Dmy.api-key=***, -Djavax.net.ssl.keyStorePassword=***, "
            + "-Dcamelbee.username=camelbee, -Dverbose, -Ddb.url=postgresql://app:***@db/orders");
  }

  @Test
  @DisplayName("reads the arguments of the running JVM")
  void describesThisJvm() {
    assertThat(JvmArguments.describe()).isNotNull();
  }
}
