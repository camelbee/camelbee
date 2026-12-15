package org.camelbee.utils;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.camel.Exchange;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.camelbee.masking.Masker;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * Covers the body-conversion branches of {@link ExchangeUtils#readBodyAsString} (List, byte[] and
 * ByteBuffer payloads) using a real exchange.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ExchangeUtilsExtraTest {

  private DefaultCamelContext camelContext;

  @BeforeAll
  void start() {
    camelContext = new DefaultCamelContext();
    camelContext.start();
  }

  @AfterAll
  void stop() {
    camelContext.stop();
  }

  /** The cap is process-wide, so put the defaults back for whichever test runs next. */
  @AfterEach
  void restoreDefaults() {
    ExchangeUtils.configureMasking(Masker.withDefaults(), true);
  }

  private Exchange exchangeWithBody(Object body) {
    Exchange exchange = new DefaultExchange(camelContext);
    exchange.getMessage().setBody(body);
    return exchange;
  }

  @Test
  void readsByteArrayBodyAsUtf8String() {
    Exchange exchange = exchangeWithBody("hello".getBytes(StandardCharsets.UTF_8));
    assertThat(ExchangeUtils.readBodyAsString(exchange, false)).isEqualTo("hello");
  }

  @Test
  void readsByteBufferBody() {
    Exchange exchange = exchangeWithBody(ByteBuffer.wrap("buf".getBytes(StandardCharsets.UTF_8)));
    assertThat(ExchangeUtils.readBodyAsString(exchange, false)).isEqualTo("buf");
  }

  @Test
  void readsListBodyAsBracketedString() {
    Exchange exchange = exchangeWithBody(List.of("a", "b"));
    assertThat(ExchangeUtils.readBodyAsString(exchange, false)).isEqualTo("[a, b]");
  }

  @Test
  void readsListBodyWithByteArrayItem() {
    Exchange exchange = exchangeWithBody(
        List.of("a".getBytes(StandardCharsets.UTF_8), "b"));
    assertThat(ExchangeUtils.readBodyAsString(exchange, false)).isEqualTo("[a, b]");
  }

  @Test
  void nullBodyReturnsNull() {
    Exchange exchange = new DefaultExchange(camelContext);
    assertThat(ExchangeUtils.readBodyAsString(exchange, false)).isNull();
  }

  @Test
  void readsStreamCacheBody() {
    Exchange exchange = exchangeWithBody(new InputStreamCache("stream".getBytes(StandardCharsets.UTF_8)));
    assertThat(ExchangeUtils.readBodyAsString(exchange, false)).isEqualTo("stream");
  }

  @Test
  void readsListBodyWithStreamCacheAndNonConvertibleItems() {
    Exchange exchange = exchangeWithBody(List.of(
        new InputStreamCache("sc".getBytes(StandardCharsets.UTF_8)),
        Integer.valueOf(42)));
    // StreamCache item is read; the non-convertible Integer falls back to its toString().
    assertThat(ExchangeUtils.readBodyAsString(exchange, false)).isEqualTo("[sc, 42]");
  }

  private String readWithCap(Object body, int cap) {
    ExchangeUtils.configureMasking(Masker.withDefaults(), true, cap);
    return ExchangeUtils.readBodyAsString(exchangeWithBody(body), false);
  }

  @Test
  void cutsABodyLongerThanTheCapAndSaysSo() {
    assertThat(readWithCap("0123456789", 4)).isEqualTo("0123... [truncated, 10 chars total]");
    assertThat(readWithCap("0123456789".getBytes(StandardCharsets.UTF_8), 4)).startsWith("0123...");
    assertThat(readWithCap(List.of("abc", "def"), 4)).startsWith("[abc...");
    assertThat(readWithCap(new InputStreamCache("0123456789".getBytes(StandardCharsets.UTF_8)), 4))
        .startsWith("0123...");
  }

  @Test
  void leavesABodyWithinTheCapAlone() {
    assertThat(readWithCap("0123456789", 10)).isEqualTo("0123456789");
  }

  @Test
  void zeroOrNegativeCapKeepsBodiesWhole() {
    String body = "x".repeat(ExchangeUtils.DEFAULT_MAX_BODY_LENGTH + 1);

    assertThat(readWithCap(body, 0)).isEqualTo(body);
    assertThat(readWithCap(body, -1)).isEqualTo(body);
  }

  @Test
  void capsAtTheDefaultWhenNothingIsConfigured() {
    ExchangeUtils.configureMasking(Masker.withDefaults(), true);
    String body = "x".repeat(ExchangeUtils.DEFAULT_MAX_BODY_LENGTH + 1);

    assertThat(ExchangeUtils.readBodyAsString(exchangeWithBody(body), false))
        .isEqualTo("x".repeat(100_000) + "... [truncated, 100001 chars total]");
  }

  @Test
  void aSecretStraddlingTheCapIsNotLeaked() {
    // cut first and the password loses its closing quote or tag, no pattern matches it, and its
    // first characters are recorded in the clear - so try every possible cut point, in every shape
    List<String> bodies = List.of(
        "{\"user\":\"ege\",\"password\":\"hunter2\"}",
        "<r><user>ege</user><password>hunter2</password></r>",
        "<r user=\"ege\" password=\"hunter2\">text</r>",
        "user=ege&password=hunter2&x=1",
        "Host: example\npassword: hunter2\nx: 1");

    for (String body : bodies) {
      for (int cap = 1; cap <= body.length(); cap++) {
        assertThat(readWithCap(body, cap)).as("cap %d of %s", cap, body).doesNotContain("hu");
      }
    }
  }

  @Test
  void neverKeepsHalfOfASurrogatePair() {
    assertThat(readWithCap("ab\uD83D\uDC1Dcd", 3)).isEqualTo("ab... [truncated, 6 chars total]");
    assertThat(readWithCap("ab\uD83D\uDC1Dcd", 4)).startsWith("ab\uD83D\uDC1D...");
  }
}
