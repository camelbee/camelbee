package org.camelbee.debugger.model.exchange;

import static org.assertj.core.api.Assertions.assertThat;

import org.camelbee.masking.Masker;
import org.camelbee.utils.ExchangeUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The text of an exception is redacted and cut like a body: it often quotes a URL or the payload. */
class MessageExceptionMaskingTest {

  /** The settings are process-wide, so put the defaults back for whichever test runs next. */
  @AfterEach
  void restoreDefaults() {
    ExchangeUtils.configureMasking(Masker.withDefaults(), true);
  }

  private static String recorded(String exception) {
    return new Message("ex-1", MessageEventType.SENT, "body", "headers", "route1", "direct:x", "to1",
        MessageType.ERROR_RESPONSE, exception).getException();
  }

  @Test
  void queryOfFailedCallIsRedacted() {
    assertThat(recorded("HTTP operation failed invoking http://pay.example/v1?token=s3cr3t&id=42 with statusCode: 401"))
        .doesNotContain("s3cr3t")
        .contains("http://pay.example/v1?token=***", "id=42", "statusCode: 401");
  }

  @Test
  void passwordInConnectionUrlIsRedacted() {
    assertThat(recorded("Cannot connect to amqp://camel:s3cr3t@broker:5672"))
        .doesNotContain("s3cr3t")
        .contains("broker:5672");
  }

  @Test
  void quotedPayloadIsRedacted() {
    assertThat(recorded("Cannot read {\"id\":7,\"password\":\"s3cr3t\"} at line 1"))
        .doesNotContain("s3cr3t")
        .contains("\"id\":7", "at line 1");
  }

  @Test
  void configuredKeysAreUsed() {
    ExchangeUtils.configureMasking(new Masker(true, Masker.parseKeys("email")), true);

    assertThat(recorded("Rejected {\"email\":\"ann@example.com\"}")).doesNotContain("ann@example.com");
  }

  @Test
  void longTextIsCutAfterRedaction() {
    ExchangeUtils.configureMasking(Masker.withDefaults(), true, 20);

    assertThat(recorded("{\"password\":\"s3cr3t-s3cr3t-s3cr3t\"} was refused"))
        .doesNotContain("s3cr3t")
        .contains("... [truncated, ");
  }

  @Test
  void ordinaryTextIsUnchanged() {
    final String text = "java.net.ConnectException: Connection refused: localhost/127.0.0.1:5432";

    assertThat(recorded(text)).isEqualTo(text);
    assertThat(recorded(null)).isNull();
    assertThat(recorded("")).isEmpty();
  }

  @Test
  void maskingSwitchedOffKeepsText() {
    ExchangeUtils.configureMasking(Masker.disabled(), true);

    assertThat(recorded("token=s3cr3t")).isEqualTo("token=s3cr3t");
  }
}
