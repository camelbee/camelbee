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

import org.camelbee.debugger.model.exchange.Message;

/**
 * One step, read back from the log.
 *
 * @param service         the application that wrote it.
 * @param version         its version, or null.
 * @param instance        the running copy of it, or null.
 * @param sequence        counts all lines of that copy, so a gap means that lines are missing.
 * @param transactionId   the transaction at that moment, or null.
 * @param requestId       the request in this application, or null.
 * @param callerRequestId the request in the application that called this one, or null when unknown.
 * @param topology        which route diagram belongs to it, or null.
 * @param bodySize        the size of the body before it was cut, or 0 when it is complete.
 * @param complete        false when a part of its text is missing from the log.
 * @param message         the step as the UI knows it.
 */
public record RecordedStep(String service, String version, String instance, long sequence, String transactionId,
                           String requestId, String callerRequestId, String topology, int bodySize, boolean complete, Message message) {
}
