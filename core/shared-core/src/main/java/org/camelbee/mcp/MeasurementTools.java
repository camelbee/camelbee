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

package org.camelbee.mcp;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.lang.management.OperatingSystemMXBean;
import java.util.List;
import org.apache.camel.Route;
import org.apache.camel.api.management.ManagedCamelContext;
import org.apache.camel.api.management.mbean.ManagedRouteMBean;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.camelbee.utils.ExchangeUtils;

/** The tools with numbers: from the recorded messages, and from the application itself. */
final class MeasurementTools {

  private static final int DEFAULT_CONNECTIONS = 20;
  private static final int MAX_CONNECTIONS = 200;

  private MeasurementTools() {
  }

  static McpTool statistics(DebuggerAccess debugger) {
    return new McpTool("get_statistics", "Statistics of the recorded messages",
        "For each route and endpoint it sent to: the number of exchanges and errors, the average and "
            + "longest time in ms, and retries. The slowest first. Only recorded messages count.",
        Arguments.schema()
            .number("limit", "how many connections, at most " + MAX_CONNECTIONS + ", normally " + DEFAULT_CONNECTIONS)
            .build(),
        true, arguments -> {
          final int limit = Arguments.number(arguments, "limit", DEFAULT_CONNECTIONS, 1, MAX_CONNECTIONS);
          final List<Flows.Connection> all = Flows.connections(
              List.copyOf(debugger.messages().getMessageList()), debugger.routeNames());

          final JsonArray connections = new JsonArray();
          all.stream().limit(limit).forEach(connection -> {
            final JsonObject json = new JsonObject();
            json.put("routeId", connection.route());
            json.put("endpoint", connection.endpoint());
            json.put("exchanges", connection.exchanges());
            json.put("errors", connection.errors());
            json.put("averageMs", connection.averageMs());
            json.put("longestMs", connection.longestMs());
            json.put("attemptsWithRetries", connection.attempts());
            connections.add(json);
          });
          final JsonObject result = new JsonObject();
          result.put("found", all.size());
          result.put("connections", connections);
          return result;
        });
  }

  static McpTool metrics(DebuggerAccess debugger) {
    return new McpTool("get_metrics", "Metrics of the application",
        "CPU, memory, garbage collection and threads at this moment, and for each route the exchanges "
            + "since it started. Call it twice to see a change.",
        McpTool.noArguments(), true, arguments -> {
          final JsonObject result = new JsonObject();
          result.put("cpu", cpu());
          result.put("heap", heap());
          result.put("garbageCollection", garbageCollection());
          result.put("threads", ManagementFactory.getThreadMXBean().getThreadCount());
          addRoutes(debugger, result);
          return result;
        });
  }

  static McpTool health(DebuggerAccess debugger) {
    return new McpTool("get_health", "Health of the application",
        "The health checks of Camel, with the reason when one is down. Checks of Quarkus or Spring Boot "
            + "themselves are not included.",
        McpTool.noArguments(), true, arguments -> {
          boolean up = true;
          final JsonArray checks = new JsonArray();
          for (HealthCheck.Result check : HealthCheckHelper.invoke(debugger.camelContext())) {
            final JsonObject json = new JsonObject();
            json.put("check", check.getCheck().getId());
            json.put("state", String.valueOf(check.getState()));
            check.getMessage().ifPresent(message -> json.put("reason", ExchangeUtils.maskExceptionText(message)));
            check.getError().ifPresent(error -> json.put("error", ExchangeUtils.maskExceptionText(error.toString())));
            checks.add(json);
            up &= check.getState() != HealthCheck.State.DOWN;
          }
          final JsonObject result = new JsonObject();
          result.put("up", up);
          result.put("checks", checks);
          return result;
        });
  }

  private static JsonObject cpu() {
    final OperatingSystemMXBean system = ManagementFactory.getOperatingSystemMXBean();
    final JsonObject cpu = new JsonObject();
    cpu.put("processors", system.getAvailableProcessors());
    if (system instanceof com.sun.management.OperatingSystemMXBean details) {
      cpu.put("applicationPercent", percent(details.getProcessCpuLoad()));
      cpu.put("machinePercent", percent(details.getCpuLoad()));
    }
    return cpu;
  }

  /** Null when Java does not know it yet, which it tells with a negative number. */
  private static Long percent(double load) {
    return load < 0 ? null : Math.round(load * 100);
  }

  private static JsonObject heap() {
    final MemoryUsage usage = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
    final JsonObject heap = new JsonObject();
    heap.put("usedMb", megabytes(usage.getUsed()));
    heap.put("maxMb", usage.getMax() < 0 ? null : megabytes(usage.getMax()));
    return heap;
  }

  private static long megabytes(long bytes) {
    return bytes / (1024 * 1024);
  }

  private static JsonArray garbageCollection() {
    final JsonArray collectors = new JsonArray();
    for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
      final JsonObject json = new JsonObject();
      json.put("name", collector.getName());
      json.put("count", collector.getCollectionCount());
      json.put("totalMs", collector.getCollectionTime());
      collectors.add(json);
    }
    return collectors;
  }

  /** These numbers come from Camel's management module, which an application does not need to have. */
  private static void addRoutes(DebuggerAccess debugger, JsonObject result) {
    final ManagedCamelContext managed = debugger.camelContext().getCamelContextExtension()
        .getContextPlugin(ManagedCamelContext.class);

    final JsonArray routes = new JsonArray();
    for (Route route : debugger.camelContext().getRoutes()) {
      final ManagedRouteMBean bean = managed == null ? null : managed.getManagedRoute(route.getId());
      if (bean != null) {
        routes.add(numbersOf(route.getId(), bean));
      }
    }
    result.put("routes", routes);
    if (routes.isEmpty()) {
      result.put("routesNote", "No numbers per route: add camel-management to the application to get them.");
    }
  }

  private static JsonObject numbersOf(String routeId, ManagedRouteMBean bean) {
    final JsonObject json = new JsonObject();
    json.put("routeId", routeId);
    try {
      json.put("total", bean.getExchangesTotal());
      json.put("completed", bean.getExchangesCompleted());
      json.put("failed", bean.getExchangesFailed());
      json.put("averageMs", bean.getMeanProcessingTime());
      json.put("longestMs", bean.getMaxProcessingTime());
    } catch (Exception e) {
      // the route was removed while we were reading
      json.put("note", "not available");
    }
    return json;
  }
}
