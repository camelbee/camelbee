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

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.camelbee.config.DataSize;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.exchange.MessageListInfo;
import org.camelbee.debugger.model.exchange.MessageListWithInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * MessageService with dual version control for reset and addition operations.
 */
public class MessageService {

  private static final Logger LOGGER = LoggerFactory.getLogger(MessageService.class);

  /** The most messages that can be kept. A higher setting only makes the UI slow. */
  public static final long MAX_MESSAGE_COUNT = 10_000;

  /** Memory for the traced messages unless the application configures its own limit. */
  public static final String DEFAULT_MAX_TOTAL_SIZE = "50MB";

  /** Name of the setting for {@link #maxTotalSize}. */
  private static final String MAX_TOTAL_SIZE_KEY = "camelbee.tracer-max-total-size";

  /** Estimate for what a message needs besides its body, headers and exception text. */
  private static final int MESSAGE_OVERHEAD = 500;

  private final long maxTracedMessageCount;

  /**
   * Most memory for the traced messages together, in bytes; zero for no limit.
   *
   * <p>The count alone does not protect the application: 10,000 messages are 20 MB with small bodies
   * and more than 1 GB with large ones.
   */
  private final long maxTotalSize;

  /** Estimated memory of the recorded messages, guarded by {@link #lock}. */
  private long totalSize = 0;

  private List<Message> messageList = new CopyOnWriteArrayList<>();

  /**
   * Version that increments when the list is reset (cleared).
   *
   * <p>Starts at the time this instance started rather than at zero, so that a client which was
   * polling before a restart sees another version and does not go on from its old position.
   */
  private final AtomicLong resetVersion = new AtomicLong(System.currentTimeMillis());

  // Version that increments when messages are added
  private final AtomicLong addVersion = new AtomicLong(0);

  /**
   * The id of the last recorded message. Not reset, and from the clock at the start, so that an id
   * never means another message, not even in a browser tab from before a restart. In microseconds, or
   * a busy application could be ahead of the clock; JavaScript can still count that far.
   */
  private long lastMessageId = System.currentTimeMillis() * 1000;

  /**
   * Guards the list together with its versions and ids: ids have to be in list order, and a client
   * must not get the versions of one state with the messages of another.
   */
  private final Object lock = new Object();

  private volatile Instant lastModified = Instant.now();
  private volatile Instant lastResetTime = Instant.now();

  // True once one of the two limits has been hit; nothing more is recorded until the next reset
  private volatile boolean capReached = false;

  /** Sentinel: ConcurrentHashMap cannot hold a null value, and "no parent" must be remembered. */
  private static final String NO_PARENT = "";

  /**
   * Write-once parent per exchange - see {@link #applyRememberedParent(Message)}.
   *
   * <p>Bounded by insertion order rather than left to grow. Before the capture filter existed this
   * only grew when a message was actually recorded, so the message cap bounded it too; now it has to
   * learn the parent of exchanges whose messages are DROPPED, otherwise a filtered flow's children
   * could not be recognised. In a production app with a narrow filter that is most exchanges, for as
   * long as tracing stays on.
   */
  private final Map<String, String> parentByExchange = Collections.synchronizedMap(
      new LinkedHashMap<>(16, 0.75f, false) {

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
          return size() > PARENT_MEMORY_LIMIT;
        }
      });

  /**
   * How many exchange parents to remember. Generous - the cost is one short string pair each - but
   * finite, so a long tracing session cannot grow without bound.
   */
  private static final int PARENT_MEMORY_LIMIT = 50_000;

  /**
   * Substring every captured message must contain, or null to capture everything.
   *
   * <p>Applied at capture rather than in the UI. Client-side filtering hides messages that were
   * already recorded, which in production is exactly the wrong way round: the point is to keep the
   * one transaction under investigation and never record the rest.
   *
   * <p>Matched against the text AFTER masking, so a value that redaction removes cannot be filtered
   * on. That is deliberate - being able to search by a secret would defeat masking.
   */
  private volatile String captureFilter;

  /**
   * Exchanges known to belong to a filtered flow. Only matches land here, so with a narrow filter it
   * stays small - which is the whole point of filtering at capture.
   */
  private final Set<String> matchedExchanges = ConcurrentHashMap.newKeySet();

  public List<Message> getMessageList() {
    return messageList;
  }

  /**
   * Constructor with the default limit for the total size.
   *
   * @param maxTracedMessageCount The maxTracedMessageCount.
   */
  public MessageService(
      long maxTracedMessageCount) {
    this(maxTracedMessageCount, DEFAULT_MAX_TOTAL_SIZE);
  }

  /**
   * Constructor.
   *
   * @param maxTracedMessageCount most messages to keep; more than {@link #MAX_MESSAGE_COUNT} is
   *                              lowered to that.
   * @param maxTotalSize          most memory for all messages, such as {@code 50MB}; 0 for no limit.
   */
  public MessageService(long maxTracedMessageCount, String maxTotalSize) {
    if (maxTracedMessageCount > MAX_MESSAGE_COUNT) {
      LOGGER.warn("camelbee.tracer-max-messages-count is {}, but at most {} messages are kept.",
          maxTracedMessageCount, MAX_MESSAGE_COUNT);
    }
    this.maxTracedMessageCount = Math.min(maxTracedMessageCount, MAX_MESSAGE_COUNT);
    this.maxTotalSize = DataSize.parse(MAX_TOTAL_SIZE_KEY, maxTotalSize);
  }

  /**
   * Add message to the messageList for the CamelBee WebGl application.
   * Increments the addVersion to track new messages.
   *
   * @param message The message.
   */
  public void addMessage(Message message) {
    // nothing is recorded any more until the next reset, so nothing has to be remembered either
    if (message == null || capReached) {
      return;
    }
    /*
     Before the filter: parentage must be pinned even for a message that is about to be dropped,
     because a later child of this exchange is recognised through it.
     */
    applyRememberedParent(message);

    // searching a long text takes time, so outside the lock
    final String filter = captureFilter;
    final boolean isKnown = matchedExchanges.contains(message.getExchangeId());
    final boolean matches = !isKnown && containsFilter(message, filter);
    final long size = sizeOf(message);

    synchronized (lock) {
      // the filter can have changed in the meantime; then what was found above is about the old one
      final boolean isSure = !isKnown && Objects.equals(filter, captureFilter);
      if (!shouldCapture(message, () -> isSure ? matches : containsFilter(message, captureFilter))) {
        return;
      }
      // once stopped it stays stopped: a smaller message that still fits would leave a hidden gap
      if (!capReached && maxTracedMessageCount > messageList.size()
          && (maxTotalSize == 0 || totalSize + size <= maxTotalSize)) {
        totalSize += size;
        lastMessageId += 1;
        message.setId(lastMessageId);
        messageList.add(message);
        addVersion.incrementAndGet();
        lastModified = Instant.now();
      } else {
        capReached = true;
      }
    }
  }

  private static long sizeOf(Message message) {
    return MESSAGE_OVERHEAD + sizeOf(message.getMessageBody()) + sizeOf(message.getHeaders())
        + sizeOf(message.getException());
  }

  /** What the text needs in memory: Java stores it in one byte per character when all of them fit. */
  private static long sizeOf(String text) {
    if (text == null) {
      return 0;
    }
    for (int i = 0; i < text.length(); i++) {
      if (text.charAt(i) > 0xFF) {
        return 2L * text.length();
      }
    }
    return text.length();
  }

  /**
   * Pins an exchange's parent to whatever was resolved for its FIRST traced message, and forces
   * every later message of that exchange to agree.
   *
   * <p>The tracers resolve the parent from exchange properties, which are only trustworthy the
   * first time an exchange is seen. Camel's aggregating EIPs copy a branch's properties back onto
   * the original when merging results: {@code MulticastProcessor} guards its correlation id against
   * that, but {@code PollEnricher} does not - so after {@code pollEnrich} drains a queue that a
   * {@code wireTap} fed, the ORIGINAL exchange carries its own descendant's correlation id and
   * would otherwise report that descendant as its parent. That is a cycle, and it splits one
   * request into a dozen unrelated flows in the UI.
   *
   * <p>Deciding once, here, is what makes it safe: the first message of an exchange is emitted
   * before any of its branches exist, so nothing has flowed back yet. Bounded by
   * {@code maxTracedMessageCount} (there cannot be more exchanges than messages) and cleared by
   * {@link #reset()}.
   *
   * @param message the message about to be recorded; its parent is rewritten in place.
   */
  private void applyRememberedParent(Message message) {
    final String remembered = parentByExchange.computeIfAbsent(
        message.getExchangeId(),
        exchangeId -> message.getParentExchangeId() == null ? NO_PARENT : message.getParentExchangeId());

    message.setParentExchangeId(NO_PARENT.equals(remembered) ? null : remembered);
  }

  /**
   * Sets the substring a message must contain to be recorded at all.
   *
   * <p>Clears what has matched so far, so changing the filter starts a clean investigation rather
   * than continuing to collect the previous one's flows.
   *
   * @param filter the substring, or null/blank to record everything.
   */
  public void setCaptureFilter(String filter) {
    synchronized (lock) {
      this.captureFilter = filter == null || filter.isBlank() ? null : filter.toLowerCase(Locale.ROOT);
      matchedExchanges.clear();
    }
  }

  /** The active capture filter, or null when everything is recorded. */
  public String getCaptureFilter() {
    return captureFilter;
  }

  /**
   * Whether this message belongs to a flow the filter selected.
   *
   * <p>Matching is per exchange, not per message: once anything in an exchange matches, the rest of
   * that exchange is kept, and so are its children. A wireTap branch rarely repeats the id its
   * parent was matched on, and recording half a flow would be worse than recording none of it.
   *
   * <p>Known limit: messages of an exchange emitted BEFORE the matching one are not recovered. In
   * practice the identifying value is in the body from the first message, so the match happens
   * there; buffering to cover the rest would mean holding unbounded unmatched traffic in memory,
   * which is the opposite of what this feature is for.
   *
   * @param matches whether the message itself contains the filter; only asked when that matters.
   */
  private boolean shouldCapture(Message message, BooleanSupplier matches) {
    if (captureFilter == null) {
      return true;
    }

    final String exchangeId = message.getExchangeId();

    if (matchedExchanges.contains(exchangeId)) {
      return true;
    }

    final String parentExchangeId = message.getParentExchangeId();

    if (parentExchangeId != null && matchedExchanges.contains(parentExchangeId)) {
      matchedExchanges.add(exchangeId);
      return true;
    }

    if (matches.getAsBoolean()) {
      matchedExchanges.add(exchangeId);
      return true;
    }

    return false;
  }

  private static boolean containsFilter(Message message, String filter) {
    return filter != null
        && (containsIgnoreCase(message.getMessageBody(), filter) || containsIgnoreCase(message.getHeaders(), filter));
  }

  private static boolean containsIgnoreCase(String text, String lowerCaseNeedle) {
    return text != null && text.toLowerCase(Locale.ROOT).contains(lowerCaseNeedle);
  }

  /**
   * Reset the message list and increment the reset version.
   * This also resets the addVersion to 0 as we're starting fresh.
   */
  public void reset() {
    resetAndCount();
  }

  /**
   * As {@link #reset()}.
   *
   * @return how many messages were deleted.
   */
  public int resetAndCount() {
    synchronized (lock) {
      final int count = messageList.size();
      messageList.clear();
      totalSize = 0;
      parentByExchange.clear();
      matchedExchanges.clear();
      resetVersion.incrementAndGet();
      addVersion.set(0); // Reset add version when list is cleared
      lastModified = Instant.now();
      lastResetTime = Instant.now();
      capReached = false;
      return count;
    }
  }

  /**
   * Returns messages starting from the specified index along with version info.
   *
   * <p>The index only means something in the list the client knows. When that list was cleared since,
   * by another browser tab for example, the client gets the new list from its start.
   *
   * @param fromIndex    The index to start retrieving messages from (0-based)
   * @param addVersion   The addVersion of the client's last answer, or -1.
   * @param resetVersion The resetVersion of the client's last answer, or -1.
   * @return MessageListWithInfo containing messages and metadata
   */
  public MessageListWithInfo getMessagesFrom(int fromIndex, long addVersion, long resetVersion) {
    final MessageListInfo info;
    final Message[] snapshot;

    // messageList is a CopyOnWriteArrayList; subList() returns a live view that throws
    // ConcurrentModificationException if addMessage() mutates the list while it's in use.
    // toArray() is an atomic snapshot, so slice that instead.
    synchronized (lock) {
      info = getMessageListInfo();
      snapshot = getMessageList().toArray(new Message[0]);
    }

    List<Message> messages = new ArrayList<>();

    final boolean cleared = info.getResetVersion() != resetVersion;

    if (cleared || info.getAddVersion() != addVersion) {
      final int start = cleared ? 0 : fromIndex;

      if (start >= 0 && start < snapshot.length) {
        messages = new ArrayList<>(Arrays.asList(snapshot).subList(start, snapshot.length));
      }
    }

    return new MessageListWithInfo(messages, info);
  }

  /**
   * Returns metadata about the message list including counts, versions, and timestamps.
   *
   * @return MessageListInfo containing metadata
   */
  public MessageListInfo getMessageListInfo() {
    List<Message> messages = getMessageList();
    return new MessageListInfo(
        messages.size(),
        resetVersion.get(),
        addVersion.get(),
        lastModified,
        lastResetTime,
        capReached
    );
  }
}
