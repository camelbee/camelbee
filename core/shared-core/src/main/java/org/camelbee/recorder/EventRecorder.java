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

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.util.json.JsonObject;
import org.camelbee.config.PropertyResolver;
import org.camelbee.constants.CamelBeeConstants;
import org.camelbee.debugger.model.exchange.Message;
import org.camelbee.debugger.model.route.CamelBeeContext;
import org.camelbee.debugger.service.RouteContextService;
import org.camelbee.logging.LoggingAttribute;
import org.camelbee.logging.TransactionIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes every step of every flow to the log, so that the CamelBee Debugger can show later what
 * happened, also when nobody was tracing at that moment.
 *
 * <p>It never disturbs a route: whatever goes wrong here is counted and reported, and the message
 * goes on.
 */
public final class EventRecorder {

  /** The logger of the events, so that they can be given a file or index of their own. */
  public static final String LOGGER_NAME = "org.camelbee.recorder";

  /** The diagram is written again after this time: logs are deleted while an application runs on. */
  static final long ROUTES_INTERVAL = 24L * 60 * 60 * 1000;

  private static final String PREFIX = "camelbee.recorder.";

  private static final long REPORT_INTERVAL = 60_000;

  private static final Logger LOGGER = LoggerFactory.getLogger(EventRecorder.class);

  private final RecorderSettings settings;
  private final Supplier<CamelBeeContext> application;
  private final Consumer<String> output;
  private final LongSupplier clock;

  private final AtomicLong sequence = new AtomicLong();
  private final AtomicLong failures = new AtomicLong();
  private final AtomicLong nextReport = new AtomicLong();

  private volatile long nextRoutes;
  private volatile String instance;
  private volatile String topology;

  /**
   * Constructor.
   *
   * @param settings    what to write.
   * @param application gives the application with its routes, when they are needed.
   */
  public EventRecorder(RecorderSettings settings, Supplier<CamelBeeContext> application) {
    this(settings, application, LoggerFactory.getLogger(LOGGER_NAME)::info, System::currentTimeMillis);
    if (LoggerFactory.getLogger(LOGGER_NAME).isInfoEnabled()) {
      LOGGER.info("CamelBee recorder is on, {} bodies and headers.", settings.bodies() ? "with" : "without");
    } else {
      LOGGER.warn("CamelBee recorder is on, but writes nothing: set the log level of {} to INFO.", LOGGER_NAME);
    }
  }

  EventRecorder(RecorderSettings settings, Supplier<CamelBeeContext> application, Consumer<String> output,
      LongSupplier clock) {
    this.settings = settings;
    this.application = application;
    this.output = output;
    this.clock = clock;
    this.instance = settings.instance();
  }

  /**
   * Creates the recorder when {@code camelbee.recorder.enabled} is true.
   *
   * @param properties   the settings of the application.
   * @param camelContext the application.
   * @param routes       its routes.
   * @param framework    the framework it runs on, for people to read.
   * @return the recorder, or null when it is off.
   */
  public static EventRecorder create(PropertyResolver properties, CamelContext camelContext, RouteContextService routes,
      String framework) {
    if (!flag(properties, "enabled")) {
      return null;
    }
    final int maxBodyLength = first(properties, PREFIX + "max-body-length").map(EventRecorder::length)
        .orElse(RecorderSettings.DEFAULT_MAX_BODY_LENGTH);
    final Set<String> excluded = properties.resolve(PREFIX + "exclude-routes").stream()
        .flatMap(value -> Arrays.stream(value.split(","))).map(String::trim).filter(route -> !route.isEmpty())
        .collect(Collectors.toSet());
    final String service = first(properties, PREFIX + "service-name", "quarkus.application.name",
        "spring.application.name", "camel.main.name").orElseGet(camelContext::getName);
    final String version = first(properties, PREFIX + "service-version", "quarkus.application.version",
        "spring.application.version").orElse(null);
    return new EventRecorder(new RecorderSettings(flag(properties, "bodies"), maxBodyLength, excluded, service, version, null),
        () -> new CamelBeeContext(routes.getCamelRoutes(), camelContext.getName(), null, null, null, framework,
            camelContext.getVersion()));
  }

  private static boolean flag(PropertyResolver properties, String name) {
    return properties.resolve(PREFIX + name).map(value -> Boolean.parseBoolean(value.trim())).orElse(false);
  }

  private static int length(String value) {
    try {
      return Integer.parseInt(value.trim());
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException(PREFIX + "max-body-length must be a number, but was: " + value, e);
    }
  }

  private static Optional<String> first(PropertyResolver properties, String... names) {
    return Arrays.stream(names).map(properties::resolve).flatMap(Optional::stream)
        .filter(value -> !value.isBlank()).findFirst();
  }

  /**
   * Writes one step.
   *
   * @param exchange the exchange it belongs to.
   * @param message  what was traced; null when there was nothing to trace.
   */
  public void record(Exchange exchange, Message message) {
    if (message == null) {
      return;
    }
    try {
      final String from = exchange.getFromRouteId();
      if (from != null && settings.excludedRoutes().contains(from)) {
        return;
      }
      if (clock.getAsLong() >= nextRoutes) {
        writeRoutes();
      }
      EventFormat.lines(head(exchange, message), values(message)).forEach(output);
    } catch (RuntimeException e) {
      report(e);
    }
  }

  private JsonObject start(String kind) {
    final JsonObject json = new JsonObject();
    json.put(EventFormat.FORMAT, EventFormat.VERSION);
    json.put(EventFormat.KIND, kind);
    put(json, EventFormat.SERVICE, settings.service());
    put(json, EventFormat.SERVICE_VERSION, settings.version());
    put(json, EventFormat.INSTANCE, instance);
    json.put(EventFormat.SEQUENCE, sequence.incrementAndGet());
    return json;
  }

  private JsonObject head(Exchange exchange, Message message) {
    final JsonObject json = start(EventFormat.KIND_STEP);
    json.put(EventFormat.TIME, Long.parseLong(message.getTimeStamp()));
    put(json, EventFormat.TRANSACTION, transactionId(exchange));
    put(json, EventFormat.REQUEST, exchange.getProperty(CamelBeeConstants.REQUEST_ID, String.class));
    put(json, EventFormat.CALLER_REQUEST, exchange.getProperty(CamelBeeConstants.CALLER_REQUEST_ID, String.class));
    put(json, EventFormat.EXCHANGE, message.getExchangeId());
    put(json, EventFormat.PARENT_EXCHANGE, message.getParentExchangeId());
    put(json, EventFormat.EVENT, message.getExchangeEventType().name());
    put(json, EventFormat.TYPE, message.getMessageType().name());
    put(json, EventFormat.ROUTE, message.getRouteId());
    put(json, EventFormat.ENDPOINT, message.getEndpoint());
    put(json, EventFormat.ENDPOINT_ID, message.getEndpointId());
    json.put(EventFormat.MILLIS, message.getTimeTaken());
    put(json, EventFormat.TOPOLOGY, topology);
    return json;
  }

  private JsonObject values(Message message) {
    final JsonObject json = new JsonObject();
    put(json, EventFormat.ERROR, message.getException());
    if (settings.bodies()) {
      put(json, EventFormat.HEADERS, message.getHeaders());
      final String body = message.getMessageBody();
      final int limit = settings.maxBodyLength();
      if (body != null && limit > 0 && body.length() > limit) {
        json.put(EventFormat.BODY_SIZE, body.length());
        // not between the two halves of one character
        final int end = Character.isHighSurrogate(body.charAt(limit - 1)) ? limit - 1 : limit;
        json.put(EventFormat.BODY, body.substring(0, end));
      } else {
        put(json, EventFormat.BODY, body);
      }
    }
    return json;
  }

  /**
   * The id as the message carries it now: for some interfaces it is inside the message, and the route
   * sets it after CamelBee has already made one.
   */
  private static String transactionId(Exchange exchange) {
    final String current = TransactionIds.clean(
        exchange.getMessage().getHeader(LoggingAttribute.TRANSACTION_ID.getAttributeName(), String.class));
    return current != null ? current : exchange.getProperty(CamelBeeConstants.TRANSACTION_ID, String.class);
  }

  private synchronized void writeRoutes() {
    final long now = clock.getAsLong();
    if (now < nextRoutes) {
      return;
    }
    // first, so that an application whose routes cannot be read does not try it for every message
    nextRoutes = now + ROUTES_INTERVAL;
    if (instance == null) {
      // not earlier: in a native application the constructor can run while the image is built.
      // The host is not enough, because after a restart the same one starts counting again.
      final String host = System.getenv("HOSTNAME");
      instance = (host == null || host.isBlank() ? "app" : host) + '-' + UUID.randomUUID().toString().substring(0, 8);
    }
    final CamelBeeContext context = application.get();
    final JsonObject values = new JsonObject();
    values.put(EventFormat.ROUTES, RoutesJson.write(context.getRoutes()));
    topology = UUID.nameUUIDFromBytes(values.toJson().getBytes(StandardCharsets.UTF_8)).toString();

    final JsonObject head = start(EventFormat.KIND_ROUTES);
    head.put(EventFormat.TIME, now);
    head.put(EventFormat.TOPOLOGY, topology);
    put(head, EventFormat.NAME, context.getName());
    put(head, EventFormat.FRAMEWORK, context.getFramework());
    put(head, EventFormat.CAMEL_VERSION, context.getCamelVersion());
    final List<String> lines = EventFormat.lines(head, values);
    lines.forEach(output);
  }

  private void report(RuntimeException e) {
    final long count = failures.incrementAndGet();
    final long now = clock.getAsLong();
    final long next = nextReport.get();
    if (now >= next && nextReport.compareAndSet(next, now + REPORT_INTERVAL)) {
      LOGGER.warn("CamelBee recorder could not write an event, {} since the start.", count, e);
    }
  }

  private static void put(JsonObject json, String name, Object value) {
    if (value != null) {
      json.put(name, value);
    }
  }
}
