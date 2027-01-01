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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.apache.camel.Exchange;
import org.apache.camel.StreamCache;
import org.apache.commons.lang3.StringUtils;
import org.camelbee.masking.Masker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * ExchangeUtils.
 */
public class ExchangeUtils {

  /**
   * The logger.
   */
  private static final Logger LOGGER = LoggerFactory.getLogger(ExchangeUtils.class);

  /** Stand-in recorded instead of a body when body capture is switched off. */
  public static final String BODY_NOT_CAPTURED = "[body not captured]";

  /**
   * Headers in which the servlet component passes on its own Java objects. Their text says nothing about the
   * message, and it contains the whole request address, where a value is not masked by its name.
   */
  private static final Set<String> SERVLET_OBJECTS = Set.of("CamelHttpServletRequest", "CamelHttpServletResponse");

  /** Characters of a body kept in a traced message unless the application configures its own cap. */
  public static final int DEFAULT_MAX_BODY_LENGTH = 100_000;

  /**
   * Redaction applied to everything read here, which is the only place headers and bodies enter a
   * traced Message.
   *
   * <p>Starts masking with the default keys rather than starting open, so an application whose
   * configuration is never applied - a wiring mistake, a runtime that boots the tracer differently -
   * fails closed. That matches how the rest of CamelBee is configured: off, or safe, unless
   * explicitly turned on.
   */
  private static volatile Masker masker = Masker.withDefaults();

  /**
   * Whether bodies are captured at all. Unlike masking, turning this off is a guarantee rather than
   * a best effort, because no body text is ever read.
   */
  private static volatile boolean bodyCaptureEnabled = true;

  /**
   * Longest body text kept, in characters; zero or less keeps bodies whole.
   *
   * <p>The message cap bounds how MANY messages are retained, not how large they are: without this, a
   * 10 MB attachment is stored again for every hop it passes, and all of it is sent to the UI.
   */
  private static volatile int maxBodyLength = DEFAULT_MAX_BODY_LENGTH;

  private ExchangeUtils() {
    // Private constructor
  }

  /**
   * Applies the configured redaction with the default body length cap.
   *
   * @param configuredMasker the masker to use.
   * @param captureBodies    whether bodies may be captured at all.
   */
  public static void configureMasking(Masker configuredMasker, boolean captureBodies) {
    configureMasking(configuredMasker, captureBodies, DEFAULT_MAX_BODY_LENGTH);
  }

  /**
   * Applies the configured redaction and body length cap. Called once during startup.
   *
   * @param configuredMasker the masker to use.
   * @param captureBodies    whether bodies may be captured at all.
   * @param bodyLengthCap    longest body text to keep, in characters; zero or less for no cap.
   */
  public static void configureMasking(Masker configuredMasker, boolean captureBodies, int bodyLengthCap) {
    masker = configuredMasker;
    bodyCaptureEnabled = captureBodies;
    maxBodyLength = bodyLengthCap;
  }

  /** Visible for the tracers that need to know whether a body was suppressed rather than empty. */
  public static boolean isBodyCaptureEnabled() {
    return bodyCaptureEnabled;
  }

  /**
   * The configured masker, for the URI redaction path.
   *
   * <p>Endpoint URIs are redacted by {@link UriSanitizer} rather than here, because they are not
   * read through this class - the topology builds them from the route model and the tracers take
   * them from the event. They must still honour the same {@code camelbee.masked-keys}, so the
   * masker is shared rather than duplicated.
   *
   * @return the configured masker, never null.
   */
  public static Masker getMasker() {
    return masker;
  }

  /**
   * Return all the headers concatenated.
   *
   * @param exchange The exchange.
   * @return String The headers.
   */
  public static String getHeaders(Exchange exchange) {
    var headerMap = exchange.getIn().getHeaders();
    if (headerMap == null || headerMap.isEmpty()) {
      return StringUtils.EMPTY;
    }

    var headers = new StringBuilder();
    // masked by key, which is exact - the name is known here, so nothing is being guessed
    headerMap.forEach((p, q) -> {
      if (!SERVLET_OBJECTS.contains(p)) {
        headers
            .append(p)
            .append(":")
            .append(masker.isSensitiveKey(String.valueOf(p)) ? Masker.MASK : q)
            .append("\n");
      }
    });
    return headers.toString();
  }

  /**
   * Reads all kind of bodies and convert to string, redacted and cut to the configured length.
   *
   * @param exchange The Exchange.
   * @return String body.
   */
  @SuppressWarnings("java:S3740")
  public static String readBodyAsString(Exchange exchange, boolean resetBefore) {
    if (!bodyCaptureEnabled) {
      return BODY_NOT_CAPTURED;
    }
    try {
      boolean useMessage = exchange.getMessage() != null && exchange.getMessage().getBody() != null;

      Object bodyObject = useMessage
          ? exchange.getMessage().getBody()
          : exchange.getIn().getBody();

      if (bodyObject == null) {
        return null;
      }

      if (bodyObject instanceof StreamCache streamCache) {
        return maskAndLimit(processStreamCache(streamCache, resetBefore));
      }
      if (bodyObject instanceof List<?> list) {
        return maskAndLimit(buildListString(list));
      }
      String converted = itemToString(bodyObject);
      if (converted != null) {
        return maskAndLimit(converted);
      }
      // Fallback: Camel's type converter handles JAXB, XML Document, etc.
      return maskAndLimit(useMessage
          ? exchange.getMessage().getBody(String.class)
          : exchange.getIn().getBody(String.class));

    } catch (Exception e) {
      LOGGER.warn("Could not read Exchange body: {}", exchange, e);
      return StringUtils.EMPTY;
    }
  }

  /**
   * Redacts a body, then cuts it to {@link #maxBodyLength}.
   *
   * <p><strong>The order matters.</strong> Cutting first can split a sensitive value, and a value
   * without its closing quote or tag no longer matches the masking patterns - so the first half of a
   * password would be recorded in the clear.
   *
   * <p>The length reported is that of the redacted text, so it gives nothing away about the values
   * that were removed.
   */
  private static String maskAndLimit(String body) {
    return limit(masker.maskBody(body));
  }

  /**
   * Redacts the text of an exception, then cuts it like a body.
   *
   * <p>Such a text quotes whatever failed: the URL of a call with its query, or a piece of the
   * payload that could not be read. So it gets the redaction of a URI as well as that of a body. Like
   * body masking this is best effort: a value that has no key in front of it is not recognised.
   *
   * @param text the exception message, possibly null.
   * @return the redacted text, at most as long as a body may be.
   */
  public static String maskExceptionText(String text) {
    return limit(masker.maskBody(masker.maskUri(text)));
  }

  private static String limit(String masked) {
    final int limit = maxBodyLength;

    if (masked == null || limit <= 0 || masked.length() <= limit) {
      return masked;
    }

    // never keep half of a surrogate pair: it is not a character and does not encode as UTF-8
    final int end = Character.isHighSurrogate(masked.charAt(limit - 1)) ? limit - 1 : limit;
    return masked.substring(0, end) + "... [truncated, " + masked.length() + " chars total]";
  }

  private static String buildListString(List<?> list) {
    StringBuilder sb = new StringBuilder("[");
    for (int i = 0; i < list.size(); i++) {
      if (i > 0) {
        sb.append(", ");
      }
      Object item = list.get(i);
      if (item instanceof StreamCache sc) {
        try {
          sb.append(processStreamCache(sc, false));
        } catch (IOException e) {
          sb.append(item);
        }
      } else {
        String converted = itemToString(item);
        sb.append(converted != null ? converted : item);
      }
    }
    sb.append("]");
    return sb.toString();
  }

  /**
   * Converts known scalar body types to String without side effects.
   * Returns null for unknown types so callers can apply their own fallback.
   *
   * <p>Written with {@code instanceof} rather than a pattern switch so this module compiles at
   * {@code release=17}: the cores are published for consumers still on JDK 17 (see the
   * {@code java.version} note in this module's POM). It also makes a null item return null instead
   * of throwing - a pattern switch without a {@code case null} label throws NPE on a null selector,
   * which {@link #buildListString} could hit on a list containing nulls.</p>
   */
  private static String itemToString(Object item) {
    if (item instanceof String str) {
      return str;
    }
    if (item instanceof byte[] bytes) {
      return new String(bytes, StandardCharsets.UTF_8);
    }
    if (item instanceof ByteBuffer bb) {
      return readByteBuffer(bb);
    }
    return null;
  }

  private static String readByteBuffer(ByteBuffer buffer) {
    ByteBuffer dup = buffer.duplicate();
    byte[] bytes = new byte[dup.remaining()];
    dup.get(bytes);
    return new String(bytes, StandardCharsets.UTF_8);
  }

  private static String processStreamCache(StreamCache streamCache, boolean resetBefore) throws IOException {
    if (resetBefore) {
      streamCache.reset();
    }

    ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
    streamCache.writeTo(byteArrayOutputStream);
    String body = byteArrayOutputStream.toString(StandardCharsets.UTF_8);
    streamCache.reset();

    return body;
  }

}
