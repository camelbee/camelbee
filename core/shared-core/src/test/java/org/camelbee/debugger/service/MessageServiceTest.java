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
package org.camelbee.debugger.service;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.exchange.MessageEventType;
import org.camelbee.debugger.model.exchange.MessageListWithInfo;
import org.camelbee.debugger.model.exchange.MessageType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MessageServiceTest {

  private MessageService messageService;

  @BeforeEach
  void setUp() {
    messageService = new MessageService(1000);
  }

  private Message createTestMessage(String exchangeId) {
    return new Message(exchangeId, MessageEventType.SENT, "body", "headers",
        "routeId", "endpoint", "endpointId", MessageType.REQUEST, null);
  }

  @Test
  void getMessagesFromShouldReturnDefensiveCopy() {
    // Arrange
    messageService.addMessage(createTestMessage("exchange-1"));

    // Act
    MessageListWithInfo result = messageService.getMessagesFrom(0, -1, -1);

    // Assert
    assertEquals(1, result.getMessages().size());
    result.getMessages().clear();
    assertEquals(1, messageService.getMessageList().size());
  }

  @Test
  void getMessagesFromShouldReturnEmptyWhenVersionsMatch() {
    // Arrange
    messageService.addMessage(createTestMessage("exchange-1"));
    MessageListWithInfo firstCall = messageService.getMessagesFrom(0, -1, -1);
    long addVersion = firstCall.getInfo().getAddVersion();
    long resetVersion = firstCall.getInfo().getResetVersion();

    // Act
    MessageListWithInfo result = messageService.getMessagesFrom(1, addVersion, resetVersion);

    // Assert
    assertTrue(result.getMessages().isEmpty());
  }

  @Test
  void getMessagesFromShouldReturnMessagesWhenVersionChanged() {
    // Arrange
    messageService.addMessage(createTestMessage("exchange-1"));
    MessageListWithInfo firstCall = messageService.getMessagesFrom(0, -1, -1);
    long addVersion = firstCall.getInfo().getAddVersion();
    long resetVersion = firstCall.getInfo().getResetVersion();

    messageService.addMessage(createTestMessage("exchange-2"));

    // Act
    MessageListWithInfo result = messageService.getMessagesFrom(1, addVersion, resetVersion);

    // Assert
    assertEquals(1, result.getMessages().size());
    assertEquals("exchange-2", result.getMessages().get(0).getExchangeId());
  }

  @Test
  void resetShouldIncrementResetVersionAndClearMessages() {
    // Arrange
    messageService.addMessage(createTestMessage("exchange-1"));
    messageService.addMessage(createTestMessage("exchange-2"));
    long resetVersionBefore = messageService.getMessagesFrom(0, -1, -1).getInfo().getResetVersion();

    // Act
    messageService.reset();

    // Assert
    assertTrue(messageService.getMessageList().isEmpty());
    long resetVersionAfter = messageService.getMessagesFrom(0, -1, -1).getInfo().getResetVersion();
    assertEquals(resetVersionBefore + 1, resetVersionAfter);
  }

  @Test
  void addMessageShouldIncrementAddVersion() {
    // Arrange
    long addVersionBefore = messageService.getMessagesFrom(0, -1, -1).getInfo().getAddVersion();

    // Act
    messageService.addMessage(createTestMessage("exchange-1"));

    // Assert
    long addVersionAfter = messageService.getMessagesFrom(0, -1, -1).getInfo().getAddVersion();
    assertEquals(addVersionBefore + 1, addVersionAfter);
  }

  /**
   * Roadmap #12 (message-cap warning): once the cap is hit, further messages are
   * still silently dropped (unchanged behavior) but {@code capReached} now flags
   * it so the UI can warn instead of appearing idle (README-camel421-notes.md,
   * FINAL ROADMAP v2).
   */
  @Test
  void capReachedIsFalseUntilCapIsHit() {
    MessageService capped = new MessageService(2);

    capped.addMessage(createTestMessage("exchange-1"));
    assertFalse(capped.getMessageListInfo().isCapReached());

    capped.addMessage(createTestMessage("exchange-2"));
    assertFalse(capped.getMessageListInfo().isCapReached());
  }

  @Test
  void capReachedBecomesTrueOnceMaxTracedMessageCountIsExceeded() {
    MessageService capped = new MessageService(2);
    capped.addMessage(createTestMessage("exchange-1"));
    capped.addMessage(createTestMessage("exchange-2"));

    // This third message is silently dropped (existing behavior, unchanged) ...
    capped.addMessage(createTestMessage("exchange-3"));

    // ... but is now surfaced via the flag instead of being invisible.
    assertEquals(2, capped.getMessageList().size());
    assertTrue(capped.getMessageListInfo().isCapReached());
  }

  @Test
  void resetClearsCapReachedFlag() {
    MessageService capped = new MessageService(1);
    capped.addMessage(createTestMessage("exchange-1"));
    capped.addMessage(createTestMessage("exchange-2")); // dropped, sets capReached
    assertTrue(capped.getMessageListInfo().isCapReached());

    capped.reset();

    assertFalse(capped.getMessageListInfo().isCapReached());
  }

  /** Polls like a browser tab: keeps its messages, and sends its position and last versions. */
  private static final class Tab {

    private final List<Message> messages = new ArrayList<>();
    private long addVersion = -1;
    private long resetVersion = -1;

    void poll(MessageService service) {
      MessageListWithInfo answer = service.getMessagesFrom(messages.size(), addVersion, resetVersion);
      if (resetVersion != -1 && resetVersion != answer.getInfo().getResetVersion()) {
        messages.clear();
      }
      messages.addAll(answer.getMessages());
      addVersion = answer.getInfo().getAddVersion();
      resetVersion = answer.getInfo().getResetVersion();
    }

    List<String> exchangeIds() {
      return messages.stream().map(Message::getExchangeId).toList();
    }
  }

  private void addExchanges(MessageService service, String prefix, int count) {
    for (int i = 1; i <= count; i++) {
      service.addMessage(createTestMessage(prefix + i));
    }
  }

  @Test
  void clientGetsWholeNewListWhenAnotherOneCleared() {
    Tab tab = new Tab();
    addExchanges(messageService, "old-", 2);
    tab.poll(messageService);

    messageService.reset();
    addExchanges(messageService, "new-", 4);
    tab.poll(messageService);
    assertEquals(List.of("new-1", "new-2", "new-3", "new-4"), tab.exchangeIds());

    addExchanges(messageService, "later-", 1);
    tab.poll(messageService);
    assertEquals(List.of("new-1", "new-2", "new-3", "new-4", "later-1"), tab.exchangeIds());
  }

  @Test
  void clientNoticesClearWhenNewListIsShorterThanItsPosition() {
    Tab tab = new Tab();
    addExchanges(messageService, "old-", 5);
    tab.poll(messageService);

    messageService.reset();
    addExchanges(messageService, "new-", 2);
    tab.poll(messageService);

    assertEquals(List.of("new-1", "new-2"), tab.exchangeIds());
  }

  @Test
  void clientNoticesRestartOfTheApplication() throws InterruptedException {
    Tab tab = new Tab();
    addExchanges(messageService, "old-", 2);
    tab.poll(messageService);

    Thread.sleep(5);
    MessageService restarted = new MessageService(1000);
    addExchanges(restarted, "new-", 4);
    tab.poll(restarted);

    assertEquals(List.of("new-1", "new-2", "new-3", "new-4"), tab.exchangeIds());
  }

  @Test
  void messagesAreNumberedAndNumbersAreNotReusedAfterReset() {
    addExchanges(messageService, "a-", 2);
    final long first = messageService.getMessageList().get(0).getId();
    assertEquals(List.of(first, first + 1), messageService.getMessageList().stream().map(Message::getId).toList());

    messageService.reset();
    addExchanges(messageService, "b-", 2);
    assertEquals(List.of(first + 2, first + 3), messageService.getMessageList().stream().map(Message::getId).toList());
  }

  @Test
  void parallelMessagesKeepIdsInListOrderAndStayWithinTheCap() {
    MessageService capped = new MessageService(500);

    IntStream.range(0, 2000).parallel()
        .forEach(i -> capped.addMessage(createTestMessage("exchange-" + i)));

    final long first = capped.getMessageList().get(0).getId();
    assertEquals(LongStream.range(first, first + 500).boxed().toList(),
        capped.getMessageList().stream().map(Message::getId).toList());
    assertTrue(capped.getMessageListInfo().isCapReached());
  }

  @Test
  void remembersNothingMoreOnceTheCapIsReached() throws ReflectiveOperationException {
    MessageService capped = new MessageService(2);
    capped.setCaptureFilter("body");
    addExchanges(capped, "a-", 50);

    for (String name : List.of("matchedExchanges", "parentByExchange")) {
      final Field field = MessageService.class.getDeclaredField(name);
      field.setAccessible(true);
      final Object remembered = field.get(capped);
      assertTrue((remembered instanceof Map<?, ?> map ? map.size() : ((Collection<?>) remembered).size()) <= 3, name);
    }
    capped.reset();
    addExchanges(capped, "b-", 1);
    assertEquals(1, capped.getMessageList().size());
  }

  private Message messageWithBody(String body) {
    return new Message("exchange-1", MessageEventType.SENT, body, null,
        "routeId", "endpoint", "endpointId", MessageType.REQUEST, null);
  }

  @Test
  void recordingStopsAtTotalSizeUntilReset() {
    MessageService limited = new MessageService(1000, "10KB");

    limited.addMessage(messageWithBody("x".repeat(4000)));
    limited.addMessage(messageWithBody("x".repeat(4000)));
    assertFalse(limited.getMessageListInfo().isCapReached());

    limited.addMessage(messageWithBody("x".repeat(4000)));
    // fits in what is left, but would hide that the one before it is missing
    limited.addMessage(messageWithBody("x"));
    assertEquals(2, limited.getMessageList().size());
    assertTrue(limited.getMessageListInfo().isCapReached());

    limited.reset();
    limited.addMessage(messageWithBody("x".repeat(4000)));
    limited.addMessage(messageWithBody("x".repeat(4000)));
    assertEquals(2, limited.getMessageList().size());
    assertFalse(limited.getMessageListInfo().isCapReached());
  }

  @Test
  void textThatNeedsTwoBytesPerCharacterCountsDouble() {
    MessageService limited = new MessageService(1000, "10KB");

    limited.addMessage(messageWithBody("\u4e2d".repeat(4000)));
    limited.addMessage(messageWithBody("\u4e2d".repeat(4000)));

    assertEquals(1, limited.getMessageList().size());
  }

  @Test
  void headersAndExceptionCountToo() {
    MessageService limited = new MessageService(1000, "10KB");

    limited.addMessage(new Message("exchange-1", MessageEventType.SENT, null, "h".repeat(6000),
        "routeId", "endpoint", "endpointId", MessageType.ERROR_RESPONSE, "e".repeat(6000)));

    assertTrue(limited.getMessageList().isEmpty());
  }

  @Test
  void zeroMeansNoTotalSizeLimit() {
    MessageService unlimited = new MessageService(1000, "0");

    for (int i = 0; i < 600; i++) {
      unlimited.addMessage(messageWithBody("x".repeat(100_000)));
    }

    assertEquals(600, unlimited.getMessageList().size());
  }

  @Test
  void defaultTotalSizeIsFiftyMegabytes() {
    for (int i = 0; i < 600; i++) {
      messageService.addMessage(messageWithBody("x".repeat(100_000)));
    }

    assertEquals(50 * 1024 * 1024 / 100_500, messageService.getMessageList().size());
  }

  @Test
  void neverKeepsMoreThanTenThousandMessages() {
    MessageService service = new MessageService(30_000);

    addExchanges(service, "exchange-", 10_001);

    assertEquals(10_000, service.getMessageList().size());
    assertTrue(service.getMessageListInfo().isCapReached());
  }

  @Test
  void idsGoOnAfterARestart() throws InterruptedException {
    final Message before = createTestMessage("a");
    new MessageService(10).addMessage(before);
    Thread.sleep(5);
    final Message after = createTestMessage("b");
    new MessageService(10).addMessage(after);

    assertTrue(after.getId() > before.getId());
  }
}
