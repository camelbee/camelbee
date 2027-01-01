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

package org.camelbee.masking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Redaction is the one feature here where a silent failure is worse than no feature at all: a mask
 * that quietly misses gives false confidence about what a traced body contains. So these tests are
 * written to catch a miss, not to confirm a hit - most of them assert the secret is ABSENT from the
 * output rather than that some expected string is present.
 */
class MaskerTest {

  private static final Masker DEFAULTS = Masker.withDefaults();

  /** The text as a JSON string literal, quotes included. */
  private static String asJsonString(String text) {
    return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
  }

  @Nested
  @DisplayName("header keys")
  class HeaderKeys {

    @Test
    @DisplayName("redacts the obvious ones")
    void redactsKnownKeys() {
      assertThat(DEFAULTS.isSensitiveKey("password")).isTrue();
      assertThat(DEFAULTS.isSensitiveKey("Authorization")).isTrue();
      assertThat(DEFAULTS.isSensitiveKey("token")).isTrue();
    }

    @Test
    @DisplayName("ignores case and separators, so X-Api-Key matches a configured apikey")
    void ignoresCaseAndSeparators() {
      assertThat(DEFAULTS.isSensitiveKey("X-Api-Key")).isTrue();
      assertThat(DEFAULTS.isSensitiveKey("api_key")).isTrue();
      assertThat(DEFAULTS.isSensitiveKey("APIKEY")).isTrue();
      assertThat(DEFAULTS.isSensitiveKey("Credit-Card")).isTrue();
    }

    @Test
    @DisplayName("matches keys that merely contain a configured one")
    void matchesSubstrings() {
      assertThat(DEFAULTS.isSensitiveKey("userPassword")).isTrue();
      assertThat(DEFAULTS.isSensitiveKey("oldPasswordConfirm")).isTrue();
    }

    @Test
    @DisplayName("leaves ordinary headers alone")
    void leavesOrdinaryHeadersAlone() {
      assertThat(DEFAULTS.isSensitiveKey("Content-Type")).isFalse();
      assertThat(DEFAULTS.isSensitiveKey("CamelHttpMethod")).isFalse();
      assertThat(DEFAULTS.isSensitiveKey("breadcrumbId")).isFalse();
    }

    @Test
    @DisplayName("null and disabled are handled without throwing")
    void nullAndDisabled() {
      assertThat(DEFAULTS.isSensitiveKey(null)).isFalse();
      assertThat(Masker.disabled().isSensitiveKey("password")).isFalse();
    }
  }

  @Nested
  @DisplayName("json bodies")
  class JsonBodies {

    @Test
    @DisplayName("redacts a string value without touching the key")
    void redactsStringValue() {
      String masked = DEFAULTS.maskBody("{\"user\":\"ege\",\"password\":\"hunter2\"}");

      assertThat(masked).doesNotContain("hunter2");
      assertThat(masked).contains("\"password\"");
      assertThat(masked).contains("\"user\":\"ege\"");
    }

    @Test
    @DisplayName("redacts numeric and boolean values too")
    void redactsNonStringValues() {
      String masked = DEFAULTS.maskBody("{\"cardNumber\":4111111111111111,\"pin\":1234}");

      assertThat(masked).doesNotContain("4111111111111111");
      assertThat(masked).doesNotContain("1234");
    }

    @Test
    @DisplayName("redacts a number with an exponent as a whole")
    void redactsExponents() {
      assertThat(DEFAULTS.maskBody("{\"pin\":12.5e-3,\"otp\":1E5,\"n\":1e5}"))
          .isEqualTo("{\"pin\":***,\"otp\":***,\"n\":1e5}");
    }

    @Test
    @DisplayName("survives whitespace and pretty printing")
    void survivesFormatting() {
      String masked = DEFAULTS.maskBody("{\n  \"password\" : \"hunter2\"\n}");

      assertThat(masked).doesNotContain("hunter2");
    }

    @Test
    @DisplayName("redacts every occurrence, not just the first")
    void redactsEveryOccurrence() {
      String masked = DEFAULTS.maskBody(
          "[{\"password\":\"one\"},{\"password\":\"two\"},{\"token\":\"three\"}]");

      assertThat(masked).doesNotContain("one").doesNotContain("two").doesNotContain("three");
    }

    @Test
    @DisplayName("a value containing an escaped quote does not break out of the match")
    void handlesEscapedQuotes() {
      String masked = DEFAULTS.maskBody("{\"password\":\"hun\\\"ter2\",\"user\":\"ege\"}");

      assertThat(masked).doesNotContain("hun\\\"ter2");
      assertThat(masked).contains("ege");
    }

    @Test
    @DisplayName("a very long string value does not overflow the stack")
    void handlesLongStringValues() {
      // a Base64 attachment is enough: matching the value one character per repetition recursed
      // once per character, and the StackOverflowError cost the whole traced message
      String attachment = "x".repeat(1_000_000);
      String escaped = "\\n\\\"".repeat(250_000);

      assertThat(DEFAULTS.maskBody(
          "{\"attachment\":\"" + attachment + "\",\"password\":\"hunter2\"}"))
          .isEqualTo("{\"attachment\":\"" + attachment + "\",\"password\":\"***\"}");
      assertThat(DEFAULTS.maskBody("{\"note\":\"" + escaped + "\",\"password\":\"hunter2\"}"))
          .isEqualTo("{\"note\":\"" + escaped + "\",\"password\":\"***\"}");
      assertThat(DEFAULTS.maskBody("{\"password\":\"" + escaped + "\",\"user\":\"ege\"}"))
          .isEqualTo("{\"password\":\"***\",\"user\":\"ege\"}");
    }

    @Test
    @DisplayName("redacts json carried as text inside a json string, however deeply nested")
    void redactsStringifiedJson() {
      // leaked: the inner quotes are escaped, so the whole inner document read as one plain string.
      // This is what every SNS notification delivered through SQS looks like.
      assertThat(DEFAULTS.maskBody("{\"Message\":\"{\\\"user\\\":\\\"ege\\\",\\\"password\\\":\\\"hunter2\\\"}\"}"))
          .isEqualTo("{\"Message\":\"{\\\"user\\\":\\\"ege\\\",\\\"password\\\":\\\"***\\\"}\"}");

      // quotes and backslashes inside the value, at its end too, must not end it early or late
      for (String value : List.of("hunter2", "", "hun\\\"ter2", "hunter2\\\\", "\\\"", "a\\\\\\\"b")) {
        String body = "{\n \"password\" :\n \"" + value + "\", \"pin\": 1234, \"user\": \"e\\\"ge\"}";
        String expected = "{\n \"password\" :\n \"***\", \"pin\": ***, \"user\": \"e\\\"ge\"}";
        for (int depth = 1; depth <= 4; depth++) {
          body = asJsonString(body);
          expected = asJsonString(expected);
          assertThat(DEFAULTS.maskBody(body)).as("depth %d of <%s>", depth, value).isEqualTo(expected);
        }
      }
    }

    @Test
    @DisplayName("redacts stringified json that was cut off, without breaking the json around it")
    void redactsTruncatedStringifiedJson() {
      assertThat(DEFAULTS.maskBody("{\"log\":\"{\\\"password\\\":\\\"hunt\",\"user\":\"ege\"}"))
          .isEqualTo("{\"log\":\"{\\\"password\\\":\\\"***\",\"user\":\"ege\"}");
    }

    @Test
    @DisplayName("leaves stringified json with nothing sensitive, or a nested value, as it is")
    void leavesOtherStringifiedJsonAlone() {
      for (String inner : List.of("{\"author\":\"Coltrane\"}", "{\"credential\":{\"user\":\"ege\"}}",
          "say \"password\" twice", "C:\\temp\\new")) {
        String body = "{\"Message\":" + asJsonString(inner) + "}";
        assertThat(DEFAULTS.maskBody(body)).isEqualTo(body);
      }
    }

    @Test
    @DisplayName("leaves a body with nothing sensitive byte-identical")
    void leavesCleanBodiesAlone() {
      String body = "{\"name\":\"Coltrane\",\"instrument\":\"Sax\"}";

      assertThat(DEFAULTS.maskBody(body)).isEqualTo(body);
    }
  }

  @Nested
  @DisplayName("other shapes")
  class OtherShapes {

    @Test
    @DisplayName("redacts a bearer token that has no key in front of it")
    void redactsBareBearerToken() {
      String token = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJlZ2UifQ.c2lnbmF0dXJl_-x==";

      assertThat(DEFAULTS.maskBody("Bearer " + token)).isEqualTo("Bearer ***");
      assertThat(DEFAULTS.maskBody("sent: bearer  " + token + " to the server"))
          .isEqualTo("sent: bearer  *** to the server");
    }

    @Test
    @DisplayName("leaves a sentence with the word bearer in it alone")
    void leavesTheWordBearerAlone() {
      String body = "The bearer certificate belongs to the bearer of this letter.";

      assertThat(DEFAULTS.maskBody(body)).isEqualTo(body);
    }

    @Test
    @DisplayName("leaves a bearer token alone when the configured keys have nothing to do with tokens")
    void leavesBearerTokenWithOtherKeys() {
      String body = "Bearer eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJlZ2UifQ";

      assertThat(new Masker(true, List.of("iban")).maskBody(body)).isEqualTo(body);
    }

    @Test
    @DisplayName("redacts xml elements, including namespaced ones")
    void redactsXml() {
      String masked = DEFAULTS.maskBody("<user><name>ege</name><password>hunter2</password></user>");
      assertThat(masked).doesNotContain("hunter2").contains("ege");

      String ns = DEFAULTS.maskBody("<ns:credential>abc</ns:credential>");
      assertThat(ns).doesNotContain("abc");
    }

    @Test
    @DisplayName("redacts an xml value wrapped in cdata or sitting beside a comment")
    void redactsCdata() {
      // leaked: the value pattern stopped at the next '<', which is the CDATA marker itself
      assertThat(DEFAULTS.maskBody("<u><password><![CDATA[hunter2]]></password><n>ege</n></u>"))
          .isEqualTo("<u><password>***</password><n>ege</n></u>");
      assertThat(DEFAULTS.maskBody("<password>a<![CDATA[hun</password>ter2]]>b</password>"))
          .isEqualTo("<password>***</password>");
      assertThat(DEFAULTS.maskBody("<password><!-- old -->hunter2</password>"))
          .isEqualTo("<password>***</password>");
      // '<!-->' opens a comment, it does not also close it
      assertThat(DEFAULTS.maskBody("<password><!--></password>hunter2--></password>"))
          .isEqualTo("<password>***</password>");
    }

    @Test
    @DisplayName("redacts xml carried inside cdata or a comment")
    void redactsXmlInsideCdata() {
      // a SOAP envelope commonly carries its payload as CDATA, so that text must be searched too
      assertThat(DEFAULTS.maskBody("<s><![CDATA[<u><password>hunter2</password></u>]]></s>"))
          .isEqualTo("<s><![CDATA[<u><password>***</password></u>]]></s>");
      assertThat(DEFAULTS.maskBody("<pin><!-- <password><![CDATA[hunter2]]></password> --><a/></pin>"))
          .doesNotContain("hunter2");
    }

    @Test
    @DisplayName("leaves ordinary cdata, and an element with nested elements, as they are")
    void leavesOtherXmlAlone() {
      for (String body : List.of("<note><![CDATA[a < b]]></note>",
          "<credential><user>ege</user></credential>", "<password>unclosed", "<password")) {
        assertThat(DEFAULTS.maskBody(body)).isEqualTo(body);
      }
    }

    @Test
    @DisplayName("redacting an xml attribute does not swallow the rest of the document")
    void boundsAttributeValues() {
      // an attribute value has no '&' or whitespace before the end of the body, so an unbounded
      // value pattern consumed everything after it: '<user password=***' and the element, its text
      // and its closing tag were simply gone from the trace.
      String masked = DEFAULTS.maskBody("<user password=\"hunter2\">ege</user>");

      assertThat(masked).doesNotContain("hunter2");
      assertThat(masked).isEqualTo("<user password=\"***\">ege</user>");
    }

    @Test
    @DisplayName("redacts form-encoded and query-string values")
    void redactsFormEncoded() {
      String masked = DEFAULTS.maskBody("user=ege&password=hunter2&remember=true");

      assertThat(masked).doesNotContain("hunter2");
      assertThat(masked).contains("user=ege");
      assertThat(masked).contains("remember=true");
    }

    @Test
    @DisplayName("redacts key=value carried inside a json string, and leaves that json valid")
    void redactsKeyValueInsideJsonString() {
      // an attribute leaked: its escaped quote was taken for the whole value, '\"' became '***"', and
      // the secret after it stayed. A bare value was redacted, but took the backslash of the closing
      // quote with it, which ended the surrounding string early.
      assertThat(DEFAULTS.maskBody("{\"x\":\"<u password=\\\"hunter2\\\"/>\"}"))
          .isEqualTo("{\"x\":\"<u password=\\\"***\\\"/>\"}");
      assertThat(DEFAULTS.maskBody("{\"m\":\"{\\\"u\\\":\\\"/a?password=hunter2\\\"}\"}"))
          .isEqualTo("{\"m\":\"{\\\"u\\\":\\\"/a?password=***\\\"}\"}");

      for (String value : List.of("hunter2", "hun\\ter2", "hunter2\\", "hunter2\\\\")) {
        String attribute = "<u id=\"1\" password=\"" + value + "\" name=\"ege\">text</u>";
        String expected = "<u id=\"1\" password=\"***\" name=\"ege\">text</u>";
        for (int depth = 1; depth <= 4; depth++) {
          attribute = asJsonString(attribute);
          expected = asJsonString(expected);
          assertThat(DEFAULTS.maskBody(attribute)).as("depth %d of %s", depth, value).isEqualTo(expected);
        }
      }

      String url = "{\"a\":\"/a?password=hunter2\",\"b\":\"/b?token=hunter2&x=1\",\"c\":\"ege\"}";
      String expectedUrl = "{\"a\":\"/a?password=***\",\"b\":\"/b?token=***&x=1\",\"c\":\"ege\"}";
      for (int depth = 0; depth <= 4; depth++) {
        assertThat(DEFAULTS.maskBody(url)).as("depth %d", depth).isEqualTo(expectedUrl);
        url = asJsonString(url);
        expectedUrl = asJsonString(expectedUrl);
      }
    }

    @Test
    @DisplayName("an attribute cut off inside a json string is redacted up to the end of that string")
    void redactsTruncatedAttributeInsideJsonString() {
      assertThat(DEFAULTS.maskBody("{\"log\":\"<u password=\\\"hunt\",\"user\":\"ege\"}"))
          .isEqualTo("{\"log\":\"<u password=\\\"***\",\"user\":\"ege\"}");
      // the cut value itself ends in a backslash, which must not go on to escape the outer quote
      assertThat(DEFAULTS.maskBody("{\"log\":\"<u password=\\\"hunt\\\\\",\"user\":\"ege\"}"))
          .isEqualTo("{\"log\":\"<u password=\\\"***\",\"user\":\"ege\"}");
    }

    @Test
    @DisplayName("an empty key= at the end of a json string does not swallow what follows the string")
    void leavesJsonIntactAfterEmptyKeyValue() {
      // the quote that closes the string was taken for the one that opens the value, so the value
      // became '","' - an empty password is what a failed login looks like, so this is ordinary
      for (String body : List.of(
          "{\"body\":\"user=bob&password=\",\"next\":\"x\"}",
          "{\"body\":\"user=bob\npassword=\" ,\n \"next\":\"x\"}".replace("bob\n", "bob\\n"),
          "{\"a\":{\"body\":\"password=\"},\"next\":\"x\"}",
          "[{\"body\":\"password=\"}, {\"next\":\"x\"}]",
          "[\"password=\",\"x\"]",
          "{\"body\":\"password=\"}")) {
        String text = body;
        String expected = body.replace("password=", "password=***");
        for (int depth = 0; depth <= 3; depth++) {
          assertThat(DEFAULTS.maskBody(text)).as("depth %d", depth).isEqualTo(expected);
          text = asJsonString(text);
          expected = asJsonString(expected);
        }
      }
      assertThat(DEFAULTS.maskBody("\"password=\"")).isEqualTo("\"password=***\"");
    }

    @Test
    @DisplayName("redacts a quoted value that starts like the JSON behind an empty one")
    void redactsQuotedValuesThatStartWithBrackets() {
      for (String start : List.of("},{", "],[", "} , [", "]},{")) {
        final String text = "login password=\"" + start + "hunter2\" action=\"x\"";
        assertThat(DEFAULTS.maskBody(text)).isEqualTo("login password=\"***\" action=\"x\"");
        assertThat(DEFAULTS.maskBody("{\"log\":" + asJsonString(text) + "}")).doesNotContain("hunter2");
      }
    }

    @Test
    @DisplayName("keeps an array intact when an object follows an empty key= in it")
    void leavesArrayIntactAfterEmptyKeyValue() {
      assertThat(DEFAULTS.maskBody("[\"a=1&password=\",{\"b\":\"c\"}]"))
          .isEqualTo("[\"a=1&password=***\",{\"b\":\"c\"}]");
    }

    @Test
    @DisplayName("redacts a quoted value behind an unquoted one that runs into its key")
    void redactsQuotedValueBehindBareOne() {
      for (String text : List.of("password=x\ntoken=\"hunter2\"\nuser=ege", "password=x\r\nport=1\r\ntoken=\"hunter2\"",
          "password=x\ntoken='hunter2'", "password=x\ntoken=\"},{hunter2\"", "password=x;token=\"hunter2\"")) {
        String body = text;
        for (int depth = 0; depth <= 3; depth++) {
          assertThat(DEFAULTS.maskBody(body)).as("depth %d of %s", depth, text).contains("password=***").doesNotContain("hunter2");
          body = asJsonString(body);
        }
      }
      assertThat(DEFAULTS.maskBody("{\"k\":" + asJsonString("password=x\ntoken=\"hunter2\"\nuser=ege") + ",\"z\":1}"))
          .isEqualTo("{\"k\":\"password=***\\\"***\\\"\\nuser=ege\",\"z\":1}");
    }

    @Test
    @DisplayName("keeps the json intact when an unquoted value ends with a sensitive key=")
    void leavesJsonIntactAfterBareValueEndingWithKey() {
      for (String text : List.of("password=my-secret=", "password=x\ntoken=")) {
        assertThat(DEFAULTS.maskBody("{\"k\":" + asJsonString(text) + ",\"next\":\"y\"}"))
            .isEqualTo("{\"k\":\"password=***\",\"next\":\"y\"}");
      }
    }

    @Test
    @DisplayName("a quoted value that starts like the end of a json string is still redacted")
    void redactsQuotedValuesThatLookLikeJson() {
      for (String value : List.of(",hunter2", "}hunter2", "},hunter2", "]", ", hunter2", "")) {
        assertThat(DEFAULTS.maskBody("<u password=\"" + value + "\" name=\"ege\"/>"))
            .isEqualTo("<u password=\"***\" name=\"ege\"/>");
      }
    }

    @Test
    @DisplayName("keeps the single quotes of a value that ends where a double-quoted string does")
    void keepsSingleQuotes() {
      assertThat(DEFAULTS.maskBody("{\"m\":\"token='hunter2'\"}")).isEqualTo("{\"m\":\"token='***'\"}");
    }

    @Test
    @DisplayName("redacts a key=value that sits inside the value of another key")
    void redactsNestedKeyValue() {
      assertThat(DEFAULTS.maskBody("url=https://host/a?password=hunter2&user=ege"))
          .isEqualTo("url=https://host/a?password=***&user=ege");
      assertThat(DEFAULTS.maskBody("<a msg=\"token=hunter2\"/>")).isEqualTo("<a msg=\"token=***\"/>");
    }

    @Test
    @DisplayName("a backslash before a key, or in a value, never makes it redact less")
    void treatsAmbiguousBackslashesAsSensitive() {
      assertThat(DEFAULTS.maskBody("dir\\token=hunter2")).isEqualTo("dir\\token=***");
      assertThat(DEFAULTS.maskBody("password=hun\\nter2")).isEqualTo("password=***");
    }

    @Test
    @DisplayName("a trailing backslash in an ordinary form value is redacted with the rest")
    void redactsTrailingBackslash() {
      assertThat(DEFAULTS.maskBody("password=hunter2\\&user=ege")).isEqualTo("password=***&user=ege");
      assertThat(DEFAULTS.maskBody("password=hunter2\\")).isEqualTo("password=***");
    }

    @Test
    @DisplayName("plain text with no recognisable shape is returned unchanged")
    void plainTextUnchanged() {
      // documents the limit honestly: there is nothing to key off, so nothing is claimed
      String body = "the password is hunter2";

      assertThat(DEFAULTS.maskBody(body)).isEqualTo(body);
    }

    @Test
    @DisplayName("null and empty bodies are handled")
    void nullAndEmpty() {
      assertThat(DEFAULTS.maskBody(null)).isNull();
      assertThat(DEFAULTS.maskBody("")).isEmpty();
    }
  }

  /**
   * Masking runs on the thread handling the exchange, so a slow body stalls the route itself. Each
   * of these took from seconds to effectively forever; the limit is generous because the point is
   * to catch a return to quadratic behaviour, not to measure.
   */
  @Nested
  @DisplayName("time taken on large bodies")
  class LargeBodies {

    private void assertMasksQuickly(String body) {
      assertTimeoutPreemptively(Duration.ofSeconds(10), () -> DEFAULTS.maskBody(body));
    }

    @Test
    @DisplayName("a padded base64url value, which reads as one key of thousands of words")
    void base64Url() {
      byte[] attachment = new byte[300_001];
      new Random(1).nextBytes(attachment);
      String encoded = Base64.getUrlEncoder().encodeToString(attachment);
      assertThat(encoded).endsWith("=");

      assertMasksQuickly("{\"attachment\":\"" + encoded + "\"}");
      assertMasksQuickly(encoded);
    }

    @Test
    @DisplayName("long runs of backslashes and stringified fields that never close")
    void escapedJson() {
      assertMasksQuickly("\\".repeat(1_000_000));
      assertMasksQuickly("pin=" + "\\".repeat(1_000_000) + "\"");
      assertMasksQuickly("pin=\\\"".repeat(150_000));
      assertMasksQuickly("a=".repeat(300_000));
      assertMasksQuickly("\"pin: " + "\\\"pin: ".repeat(100_000));
      assertMasksQuickly("\\npin: ".repeat(100_000));
      assertMasksQuickly("\\\"pin\\\":\\\"".repeat(100_000));
      assertMasksQuickly("\\\"pin\\\":\\\"" + "\\\\\\\"pin\\\\\\\":\\\\\\\"".repeat(60_000));
    }

    @Test
    @DisplayName("a key followed by nothing but blanks")
    void blankLineValue() {
      assertMasksQuickly("note:" + " ".repeat(300_000));
      assertMasksQuickly("password:" + "\t".repeat(300_000) + "\nuser: ege");
    }

    @Test
    @DisplayName("malformed xml full of tags or sections that never close")
    void malformedXml() {
      assertMasksQuickly("<a ".repeat(300_000));
      assertMasksQuickly("<pin ".repeat(200_000) + ">x</");
      assertMasksQuickly("<pin><![CDATA[".repeat(70_000) + "]]>");
      assertMasksQuickly("<pin><![CDATA[".repeat(36_000) + "]]>" + "<![CDATA[]]>".repeat(42_000));
    }
  }

  @Nested
  @DisplayName("key matching")
  class KeyMatching {

    @Test
    @DisplayName("a configured key matches a whole word, not a substring of a longer one")
    void matchesWholeWordsOnly() {
      // 'auth' inside 'author', 'secret' inside 'secretary', 'pin' inside 'shipping'. These are
      // ordinary business fields: redacting them protects nothing and destroys exactly the data the
      // trace exists to show, which is a worse failure here than a miss would be elsewhere.
      assertThat(DEFAULTS.isSensitiveKey("Author")).isFalse();
      assertThat(DEFAULTS.isSensitiveKey("secretary")).isFalse();
      assertThat(DEFAULTS.isSensitiveKey("X-Shipping-Id")).isFalse();

      assertThat(DEFAULTS.maskBody("{\"author\":\"Coltrane\"}")).contains("Coltrane");
      assertThat(DEFAULTS.maskBody("{\"shippingAddress\":\"Main St 5\"}")).contains("Main St 5");
      assertThat(DEFAULTS.maskBody("<shippingCost>12.50</shippingCost>")).contains("12.50");
      assertThat(DEFAULTS.maskBody("author=Coltrane&shipping=express"))
          .contains("author=Coltrane").contains("shipping=express");
    }

    @Test
    @DisplayName("still matches a configured key that is one word of a compound key")
    void matchesCompoundKeys() {
      assertThat(DEFAULTS.isSensitiveKey("userPassword")).isTrue();
      assertThat(DEFAULTS.isSensitiveKey("password_confirmation")).isTrue();
      assertThat(DEFAULTS.maskBody("{\"userPassword\":\"hunter2\"}")).doesNotContain("hunter2");
    }

    @Test
    @DisplayName("a body key obeys the same separator rules as a header key")
    void bodyKeysHonourSeparators() {
      // these leaked: the body patterns searched for the literal 'apikey', so the snake_case and
      // kebab-case spellings went out untouched while the header path redacted the very same name.
      // snake_case is the majority convention in JSON APIs, so this was not an edge case.
      assertThat(DEFAULTS.maskBody("{\"api_key\":\"abc\"}")).doesNotContain("abc");
      assertThat(DEFAULTS.maskBody("{\"access-key\":\"abc\"}")).doesNotContain("abc");
      assertThat(DEFAULTS.maskBody("{\"credit_card\":\"4111\"}")).doesNotContain("4111");
      assertThat(DEFAULTS.maskBody("<credit-card>4111</credit-card>")).doesNotContain("4111");
      assertThat(DEFAULTS.maskBody("api_key=abc&access-key=def"))
          .doesNotContain("abc").doesNotContain("def");
    }

    @Test
    @DisplayName("an acronym run splits where the next word starts")
    void splitsAcronyms() {
      assertThat(DEFAULTS.isSensitiveKey("APIKey")).isTrue();
      assertThat(DEFAULTS.isSensitiveKey("SSNValue")).isTrue();
    }
  }

  @Nested
  @DisplayName("line-oriented bodies")
  class LineOrientedBodies {

    @Test
    @DisplayName("redacts a raw http header block captured as a body")
    void redactsHttpHeaderBlock() {
      // the case that justifies handling 'key: value' at all - a proxied or dumped request carries
      // the single highest-value secret in the default list as plain text
      String masked = DEFAULTS.maskBody("GET /orders HTTP/1.1\nHost: api.example.com\n"
          + "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9\nAccept: application/json");

      assertThat(masked).doesNotContain("eyJhbGciOiJIUzI1NiJ9");
      assertThat(masked).contains("Host: api.example.com");
      assertThat(masked).contains("Accept: application/json");
    }

    @Test
    @DisplayName("redacts an indented yaml value")
    void redactsYaml() {
      String masked = DEFAULTS.maskBody("datasource:\n  username: ege\n  password: hunter2\n");

      assertThat(masked).doesNotContain("hunter2");
      assertThat(masked).contains("username: ege");
    }

    @Test
    @DisplayName("redacts key=value lines of a text carried inside a json string")
    void redactsKeyValueLinesInsideJsonString() {
      // leaked: the line break is written out as '\\n' there, so the key read as 'npassword' - and the
      // value of the line before ran on across it
      for (String lineBreak : List.of("\n", "\r\n", "\n\t")) {
        String body = "user=ege" + lineBreak + "password=hunter2";
        String expected = "user=ege" + lineBreak + "password=***";
        for (int depth = 0; depth <= 4; depth++) {
          assertThat(DEFAULTS.maskBody("{\"log\":" + asJsonString(body) + ",\"id\":\"7\"}"))
              .isEqualTo("{\"log\":" + asJsonString(expected) + ",\"id\":\"7\"}");
          body = asJsonString(body);
          expected = asJsonString(expected);
        }
      }
    }

    @Test
    @DisplayName("redacts key: value lines of a text carried inside a json string, first line included")
    void redactsColonLinesInsideJsonString() {
      String body = "password: hunter2\nHost: example.com\nAuthorization: Bearer hun\"ter\\n2\n  pin:1234";
      String expected = "password: ***\nHost: example.com\nAuthorization: ***\n  pin:***";
      for (int depth = 0; depth <= 4; depth++) {
        assertThat(DEFAULTS.maskBody("{\"log\":" + asJsonString(body) + ",\"id\":\"7\"}")).as("depth %d", depth)
            .isEqualTo("{\"log\":" + asJsonString(expected) + ",\"id\":\"7\"}");
        body = asJsonString(body);
        expected = asJsonString(expected);
      }
    }

    @Test
    @DisplayName("leaves a single-line json string that merely contains a colon alone")
    void leavesSingleLineJsonStringsAlone() {
      // only text with several lines is read as lines: a validation message or a scope is not a
      // secret, and redacting it would remove what the trace is being read for
      for (String text : List.of("password: must not be blank", "auth:read", "C:\\temp\\new",
          "first line\nplease rotate the password: it is stale", "credential:\n  user: ege")) {
        String body = "{\"message\":" + asJsonString(text) + "}";
        assertThat(DEFAULTS.maskBody(body)).isEqualTo(body);
      }
    }

    @Test
    @DisplayName("leaves a sentence that merely contains a colon alone")
    void leavesProseAlone() {
      // why the pattern is anchored to the start of a line rather than matching any colon: an
      // unanchored rule redacts the tail of ordinary prose, which is why payload tracers usually
      // decline to handle this shape at all
      String body = "please rotate the password: it expired last week";

      assertThat(DEFAULTS.maskBody(body)).isEqualTo(body);
    }

    @Test
    @DisplayName("a url is not mistaken for a key: value pair")
    void leavesUrlsAlone() {
      String body = "see http://host:8080/path for details";

      assertThat(DEFAULTS.maskBody(body)).isEqualTo(body);
    }
  }

  @Nested
  @DisplayName("configuration")
  class Configuration {

    @Test
    @DisplayName("a custom key list replaces the defaults entirely")
    void customKeysReplaceDefaults() {
      Masker custom = new Masker(true, List.of("nationalId"));

      assertThat(custom.isSensitiveKey("nationalId")).isTrue();
      // the caller asked for this list, so 'password' is genuinely not masked - documented, not a bug
      assertThat(custom.isSensitiveKey("password")).isFalse();
    }

    @Test
    @DisplayName("a blank property falls back to the defaults rather than masking nothing")
    void blankFallsBackToDefaults() {
      assertThat(Masker.parseKeys(null)).isEqualTo(Masker.DEFAULT_KEYS);
      assertThat(Masker.parseKeys("   ")).isEqualTo(Masker.DEFAULT_KEYS);
    }

    @Test
    @DisplayName("parses a comma-separated list, trimming as it goes")
    void parsesList() {
      assertThat(Masker.parseKeys(" password , nationalId ,,secret "))
          .containsExactly("password", "nationalId", "secret");
    }

    @Test
    @DisplayName("disabled masks nothing at all")
    void disabledMasksNothing() {
      String body = "{\"password\":\"hunter2\"}";

      assertThat(Masker.disabled().maskBody(body)).isEqualTo(body);
    }

    @Test
    @DisplayName("regex metacharacters in a configured key cannot break the pattern")
    void quotesConfiguredKeys() {
      Masker custom = new Masker(true, List.of("a.b(c"));

      // must not throw, and must not match everything
      assertThat(custom.maskBody("{\"user\":\"ege\"}")).contains("ege");
    }
  }
}
