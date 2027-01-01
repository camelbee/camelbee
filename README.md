# CamelBee — Apache Camel monitoring and debugging, embedded in your application

CamelBee asks the running application what its Camel routes are — every endpoint, and how they connect —
and draws it as a live topology in an **embedded UI, served from your application's own HTTP port**. Turn on
the tracer from that UI and the traffic becomes visible too: messages animate along the graph, every hop
lands as a bar in a latency waterfall, and each request and response is there to read.

One dependency. No agent, no collector, no external service — and tracing is switched on and off from the
UI, without a redeploy. Works on **Quarkus**, **Spring Boot**, **Camel K** and **standalone Camel**, on
your laptop and in SIT, UAT or a pod in the cluster.

> **On Spring Boot or Quarkus, but not using Camel?** Your service almost certainly still does
> integration work — REST clients, scheduled jobs, queue listeners, retries, mappers — spread across
> classes with no picture of how they fit together, and no way to watch a request move through them
> without adding log statements and redeploying. Written as Camel routes with CamelBee added, that same
> logic reports its own topology, and switching on the tracer shows the next requests hop by hop — in the
> environment where it breaks, without standing up a tracing backend first. Camel is the routing engine;
> CamelBee is what makes it something you can see.

![Debugger Page](images/debugger_page.png)

## Table of Contents

- [Why](#why)
- [Features](#features)
  - [Route Visualization](#route-visualization)
  - [Message Tracing & Debugging](#message-tracing--debugging)
  - [Latency Waterfall](#latency-waterfall)
  - [Debug Together with an AI Agent](#debug-together-with-an-ai-agent)
  - [Safe to Run Outside Development](#safe-to-run-outside-development)
  - [Health Monitoring](#health-monitoring)
  - [Real-time Metrics](#real-time-metrics)
  - [Metrics Charts](#metrics-charts)
  - [Settings](#settings)
- [Project Structure](#project-structure)
- [Getting Started](#getting-started)
  - [Option 1: Add the Core Library as a Dependency (Recommended)](#option-1-add-the-core-library-as-a-dependency-recommended)
  - [Option 2: Use a CamelBee Starter as Parent (New projects only)](#option-2-use-a-camelbee-starter-as-parent-new-projects-only)
  - [Option 3: Build a Custom Core Library (Custom Java/Camel Versions)](#option-3-build-a-custom-core-library-custom-javacamel-versions)
  - [Running CamelBee Outside Development](#running-camelbee-outside-development)
  - [All configuration properties](#all-configuration-properties)
  - [Securing the CamelBee Endpoints](#securing-the-camelbee-endpoints)
  - [Recording to the Log](#recording-to-the-log)
  - [Debugging with an AI Agent](#debugging-with-an-ai-agent)
  - [Detailed Documentation](#detailed-documentation)
- [License](#license)

## Why

Integrations are increasingly written by AI agents, and a whole one now arrives in a single commit —
code you did not write, in a codebase you are still expected to own. Reading it line by line tells you
what the code *says*, and slowly: it does not tell you what actually crossed each route boundary, which
endpoint was really called, or what your service sent to its backends. Closing that cognitive gap by
reading is the slow path.

CamelBee closes it a different way. You look at the topology the running application reports and see how
everything is wired at once. Then you ask the agent to trigger a scenario — and watch the messages flow
through it: each hop as a bar in the waterfall, in the order it happened, with the request and response
of every backend call and the time each one took. A few scenarios later you know what the integration
does, far sooner than reading it would have told you. The same applies to inherited routes, where nobody
left is sure what the flow does either.

And because it is served from the application's own HTTP port, you can do this where it matters —
SIT, UAT, a pod in the cluster — not only on a laptop. Tracing starts off, is enabled from the UI
without a restart, switches itself off when idle, and redacts sensitive values at the point of capture,
so it is safe to leave in place.

## Features

### Route Visualization
- Effortlessly visualize complex Camel routes and their interconnections as an interactive topology graph for a better understanding of your microservice architecture.
- Gain a clear overview of message routing and flow paths within your application, with color-coded routes and animated dashed lines showing message traversal.

### Message Tracing & Debugging
- Trace messages as they traverse through Camel routes, enabling real-time debugging and issue identification.
- Inspect full request and response message contents including headers and body in the side panel.
- Detect bottlenecks, errors, or unexpected behavior in your message processing.
- Navigate through the debugging session's timeline using the timeline bar at the bottom, moving back and forth to thoroughly analyze the process flow.
- Follow a request across the exchanges it spawns: `wireTap`, `multicast`, `split`, `recipientList` and `seda` branches are linked back to the exchange that started them instead of appearing as unrelated traffic.
- See failures even on routes started by a consumer (timer, file, JMS), where there is no caller for the error to be reported to.
- Filter traced messages to focus on specific routes or endpoints.

![Message Tracing](images/debugger_messages.png)

### Latency Waterfall
- See where the time actually went: every hop is drawn as a bar positioned by when it started and sized by how long it took.
- Branches are nested under the request that spawned them, so one request reads as one flow rather than a dozen disconnected entries.
- Retry delays and poll timeouts are obvious at a glance — a wide parent bar over near-instant children is waiting, not working.
- Click a bar to select that connection on the topology graph, or click a connection on the graph to highlight and scroll to its bars. The two views stay in step.

![Latency Waterfall](images/debugger_waterfall.png)

Selecting a connection on the topology highlights its bars, and selecting a bar selects the
connection — the two views stay in step.

![Waterfall linked to the topology](images/debugger_waterfall_linked.png)

Retries show up before you open anything. The amber `↻` badge on a connection counts the
**attempts**, while the message count beside it stays at 1 — one exchange, delivered three
times. Here `invokeFlakyRoute → flakyTargetRoute` reads `1` and `↻3`, with the failed
attempts drawn as red edges and the one that finally succeeded in green.

![Retry count on the topology](images/debugger_retry_badge.png)

The waterfall then shows what those attempts cost. `direct://invokeFlaky` is a wide 416ms
bar sitting above three near-instant attempts on `direct://flakyTarget` — two red, then a
blue one that succeeds. The parent was not working for 416ms; it was waiting out two
redelivery delays. `direct://invokeAlwaysFailsDlq` shows the other ending: retries
exhausted, then the `direct://deadLetter` tail. Both flows were started by a timer, so
there was no caller for the failure to be reported to.

![Retries and dead-lettering in the waterfall](images/debugger_retries.png)

### Debug Together with an AI Agent
- Connect Claude Code, Cursor or another AI agent to a **running application** and ask: "order 4711 failed, what happened?"
- The agent finds the failed flow, and **opens the exact message in your CamelBee UI** with a note. You keep looking at the same screen, and you can switch this off at any time.
- Every box of the diagram can show the **code and settings** of its route, and you can ask the agent about it.
- Off by default. The agent needs its own token and sees only what is left after masking.

### Safe to Run Outside Development
- Tracing starts **off**, and once on it stops itself after a configurable period of inactivity, so it cannot be left running by accident.
- Sensitive values in headers and bodies are **redacted by default** — passwords, tokens, API keys, card numbers and more — with a configurable key list.
- Bodies can be excluded from capture entirely when even best-effort redaction is not enough.
- Trace a **single transaction** in a busy application: give CamelBee an order id or correlation id and it records only the flow containing it, along with the branches that flow spawns. Everything else is never recorded at all.

![Trace a single transaction](images/debugger_capture_filter.png)

### Health Monitoring
- View the health status of your microservice at a glance with the built-in health panel, showing context name, framework version, Camel version, JVM, and garbage collector information.
- Inspect detailed health check results in a modal dialog displaying the full health JSON response including camel-context, camel-routes, and camel-consumers status.

![Health Panel](images/debugger_health.png)

### Real-time Metrics
- Monitor Camel microservices with essential metrics and variables, ensuring the health and performance of your application.
- Browse all available metrics in a detailed modal view, or filter metrics by keyword to quickly find the data you need.
- Visualize route exchange counts and traffic flow across your topology.

![Filtered Metrics](images/metrics_filtered_metrics.png)

### Metrics Charts
- Track CPU usage, GC average pauses, JVM memory usage (heap used vs heap max), and thread counts (live, daemon, peak) over time with real-time charts.
- Toggle between the topology view and charts view on the metrics page.

![Metrics Charts](images/metrics_charts.png)

### Settings
- Configure health and metrics URLs, refresh rates, metrics history duration, max characters in a text field, and theme (light/dark).

![Settings](images/settings_page.png)


---

## Project Structure

The project is structured as follows:

```shell
camelbee/
|-- common/                              # Shared build config (checkstyle, spotbugs, formatter)
|-- core/
|   |-- shared-core/                     # camelbee-core: the framework-neutral engine
|   |-- quarkus-core/                    # Quarkus-specific core module
|   |   |-- README.md
|   |-- springboot-core/                 # Spring Boot-specific core module
|   |   |-- README.md
|   |-- standalone-core/                 # Plain Camel (camel-main) core module
|   |   |-- README.md
|   |-- quarkus-core-camelk/             # quarkus-core's sources, built against Camel K's platform
|   |   |-- README.md
|-- dependencies/
|   |-- quarkus/                         # Quarkus BOM/dependency management
|   |-- springboot/                      # Spring Boot BOM/dependency management
|   |-- quarkus-camelk/                  # BOM pinned to the platform Camel K runs
|   |-- standalone/                      # Standalone (camel-main) BOM/dependency management
|-- examples/
|   |-- allcomponent-quarkus-sample/     # Quarkus example project
|   |   |-- README.md
|   |-- allcomponent-springboot-sample/  # Spring Boot example project
|   |   |-- README.md
|   |-- allcomponent-standalone-sample/  # Standalone (camel-main) example project
|   |   |-- README.md
|   |-- allcomponent-camelk-sample/      # Camel K integration sample (kamel CLI, not a Maven module)
|   |   |-- README.md
|   |-- core-only-quarkus-sample/        # Option 1 wiring test, oldest supported Quarkus
|   |   |-- README.md
|   |-- core-only-springboot-sample/     # Option 1 wiring test, oldest supported Spring Boot
|   |   |-- README.md
|   |-- core-only-standalone-sample/     # Option 1 wiring test, oldest supported Camel
|   |   |-- README.md
|-- parent/                              # Parent POM with shared build config
|-- security/
|   |-- quarkus-security/               # Quarkus security module
|   |-- springboot-security/            # Spring Boot security module
|-- starters/
|   |-- camelbee-quarkus-starter/       # Quarkus starter (use as parent)
|   |-- camelbee-springboot-starter/    # Spring Boot starter (use as parent)
|   |-- camelbee-standalone-starter/    # Standalone starter (use as parent)
|-- ui/                                  # Embedded React UI (route visualization, tracing, metrics)
|-- README.md
```

- `common`: Shared build configuration (Checkstyle, SpotBugs, formatter profiles) unpacked by the parent POM during the build.
- `core`: Contains the core modules for CamelBee that provide route tracing, event notification, and REST endpoints.
  - `shared-core` (`camelbee-core`): The framework-neutral engine — tracer, event notifier, intercept strategies, topology extraction, redaction and structured logging. It has no DI or HTTP layer of its own and scopes Camel as `provided`; the three runtime cores below depend on it and add only the wiring. See [How CamelBee works](docs/how-it-works.md).
  - `quarkus-core`: Quarkus-specific core module.
  - `springboot-core`: Spring Boot-specific core module.
  - `standalone-core`: Core module for plain standalone Camel applications (`camel-main`, no Spring Boot or Quarkus).
  - `quarkus-core-camelk`: Owns no sources — it recompiles `quarkus-core` and `shared-core` against the platform the Apache Camel K runtime pins (Quarkus 3.15.4 / Camel Quarkus 3.15.3), producing `camelbee-quarkus-core-camelk` for use from a Camel K integration modeline.
- `dependencies`: BOM (Bill of Materials) modules for dependency version management.
- `security`: Optional modules providing reusable JWT validation Camel routes (JWKS fetching/caching, token validation, authorization utilities).
  - `quarkus-security`: JWT validation routes for Camel Quarkus.
  - `springboot-security`: JWT validation routes for Camel Spring Boot.
- `starters`: Starter modules to use as parent projects for quick integration.
  - `camelbee-quarkus-starter`: Quarkus starter parent project.
  - `camelbee-springboot-starter`: Spring Boot starter parent project.
  - `camelbee-standalone-starter`: Standalone starter parent project.
- `ui`: Embedded React-based UI that is bundled into the core libraries and served directly from your application at the `/camelbee` path. Provides route visualization, message tracing, debugging with timeline replay, filtering, and metrics.
- `examples`: Example projects demonstrating the usage of CamelBee. Two families, differing in **how
  they integrate** and in **how much they show**:

  | Sample | Integrates via | Stack | Shows |
  |---|---|---|---|
  | `allcomponent-quarkus-sample` | Starter as parent (Option 2) | This project's | A wide, EIP-rich topology across many Camel components |
  | `allcomponent-springboot-sample` | Starter as parent (Option 2) | This project's | Same, for Spring Boot |
  | `allcomponent-standalone-sample` | Starter as parent (Option 2) | This project's | Same, for plain `camel-main` |
  | `allcomponent-camelk-sample` | `camelbee-quarkus-core-camelk` via modeline | Camel K's | The same infra-free topology as the standalone sample, in one integration file (`kamel` CLI, not a Maven module) |
  | `core-only-quarkus-sample` | Core as a dependency (Option 1) | **Oldest supported** | Nothing — deliberately minimal. A wiring test |
  | `core-only-springboot-sample` | Core as a dependency (Option 1) | **Oldest supported** | Same |
  | `core-only-standalone-sample` | Core as a dependency (Option 1) | **Oldest supported** | Same |

  The `allcomponent-*` samples are the ones to read to learn CamelBee. The `core-only-*` samples
  exist to be *run*: they are the only coverage of the Option 1 path, and pinning them to the floor
  is what keeps the version table above honest. See their READMEs.

Each subproject has its own README file for detailed information specific to that project.

> **Curious what it actually does inside your application?**
> [How CamelBee works](docs/how-it-works.md) covers the event notifier, the intercept strategies,
> what is stored and what never is, and how the UI reads it.

## Getting Started

> **Configuration in one place:** the snippets below show the minimum to get running. Every property
> CamelBee reads, with defaults, is listed in
> [All configuration properties](#all-configuration-properties).


There are three ways to integrate CamelBee into your project:

### Option 1: Add the Core Library as a Dependency (Recommended)

The recommended way for existing microservices. Add the CamelBee core library directly as a dependency from Maven Central — no local build needed, and it works alongside your existing parent POM.

> **Supported versions.** The core libraries are built for **JDK 17+** and declare their framework
> dependencies as `provided`, so **your** BOM decides every Camel / Spring Boot / Quarkus version —
> CamelBee adds nothing to your dependency graph but itself. You do not need to match the versions
> this project is built against, and you do not need to build a custom jar to stay on an older stack.
>
> | Artifact | Minimum |
> |---|---|
> | `camelbee-springboot-core` | **Camel 4.8+** · Spring Boot as your Camel release pairs with it (4.8 → 3.3, 4.16 → 3.5, 4.22 → 4.1, 4.24 → 4.2) |
> | `camelbee-quarkus-core` | **Quarkus 3.15 LTS+** |
> | `camelbee-standalone-core` | **Camel 4.12+** |
> | all of the above | **JDK 17+** |
>
> Each is proved on every build by `examples/core-only-*-sample`, which pin exactly these versions.
> Below them, see [Option 3](#option-3-build-a-custom-core-library-custom-javacamel-versions).

**For Quarkus:**

*Example: [core-only-quarkus-sample](examples/core-only-quarkus-sample/README.md)*

Add the CamelBee core dependency:
```xml
<dependency>
  <groupId>io.camelbee</groupId>
  <artifactId>camelbee-quarkus-core</artifactId>
  <version>5.0.0</version>
</dependency>
```

Then add the following to your `application.yaml`:
```yaml
camelbee:
  notifier-enabled: true
  route-configurer-enabled: true
  context-enabled: true
  tracer-enabled: true
  tracer-max-idle-time: 60000
  tracer-max-messages-count: 10000
  tracer-max-body-length: 100000
  tracer-max-total-size: 50MB
  logging-enabled: true
  # A login is required by default. Set a password (or CAMELBEE_PASSWORD), or set
  # auth-enabled: false to leave it open (see Securing the CamelBee Endpoints).
  auth-enabled: true
  username: camelbee
  password: change-me
  # Sensitive values are redacted at the point of capture. Setting masked-keys REPLACES
  # the 19 built-in keys rather than adding to them, so list every key you still want;
  # set tracer-body-enabled: false to never capture bodies at all.
  masking-enabled: true
  # masked-keys: password,passwd,secret,token,authorization,auth,apikey,accesskey,privatekey,credential,creditcard,cardnumber,cardno,cvv,cvc,iban,ssn,pin,otp,nationalId
  tracer-body-enabled: true

quarkus:
  http:
    port: 8080
  micrometer:
    export:
      prometheus:
        path: /metrics
  index-dependency:
    camelbeecore:
      group-id: io.camelbee
      artifact-id: camelbee-quarkus-core
```

**For Spring Boot:**

*Example: [core-only-springboot-sample](examples/core-only-springboot-sample/README.md)*

Add the CamelBee core dependency. `spring-boot-starter-web` and `camel-spring-boot-starter` are
`provided` — declare them yourself (at your own versions) if they aren't already in your POM:
```xml
<dependency>
  <groupId>io.camelbee</groupId>
  <artifactId>camelbee-springboot-core</artifactId>
  <version>5.0.0</version>
</dependency>
<!-- supplied by your application, at your versions -->
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-web</artifactId>
</dependency>
<dependency>
  <groupId>org.apache.camel.springboot</groupId>
  <artifactId>camel-spring-boot-starter</artifactId>
</dependency>
```

Then add the following to your `application.yaml`:
```yaml
camelbee:
  notifier-enabled: true
  route-configurer-enabled: true
  context-enabled: true
  tracer-enabled: true
  tracer-max-idle-time: 60000
  tracer-max-messages-count: 10000
  tracer-max-body-length: 100000
  tracer-max-total-size: 50MB
  logging-enabled: true
  # A login is required by default. Set a password (or CAMELBEE_PASSWORD), or set
  # auth-enabled: false to leave it open (see Securing the CamelBee Endpoints).
  auth-enabled: true
  username: camelbee
  password: change-me
  # Sensitive values are redacted at the point of capture. Setting masked-keys REPLACES
  # the 19 built-in keys rather than adding to them, so list every key you still want;
  # set tracer-body-enabled: false to never capture bodies at all.
  masking-enabled: true
  # masked-keys: password,passwd,secret,token,authorization,auth,apikey,accesskey,privatekey,credential,creditcard,cardnumber,cardno,cvv,cvc,iban,ssn,pin,otp,nationalId
  tracer-body-enabled: true

management:
  server:
    port: 8080
  security:
    enabled: false
  endpoints:
    web:
      exposure:
        include: '*'
      base-path: /
      path-mapping:
        prometheus: metrics
        metrics: metrics-default
```

Also add `org.camelbee` to your `@ComponentScan` to pick up CamelBee beans:
```java
@SpringBootApplication
@ComponentScan(basePackages = {"org.camelbee", "your.application.package"})
public class YourApplication {
    public static void main(String[] args) {
        SpringApplication.run(YourApplication.class, args);
    }
}
```

**For Standalone (plain Camel / `camel-main`, no Spring Boot or Quarkus):**

*Example: [core-only-standalone-sample](examples/core-only-standalone-sample/README.md)*

> **Note:** For standalone projects without an existing parent POM, the starter (Option 2) is the recommended path — it brings `camel-platform-http-main` and Micrometer/Prometheus metrics automatically.

Add the CamelBee core dependency, together with `camel-platform-http-main` (CamelBee uses the camel-main management server to expose its UI and API):
```xml
<dependency>
  <groupId>io.camelbee</groupId>
  <artifactId>camelbee-standalone-core</artifactId>
  <version>5.0.0</version>
</dependency>
<dependency>
  <groupId>org.apache.camel</groupId>
  <artifactId>camel-platform-http-main</artifactId>
</dependency>
```

Unlike Quarkus and Spring Boot, there is no dependency-injection container to auto-configure — attach CamelBee explicitly before the context starts:
```java
import org.apache.camel.main.Main;
import org.camelbee.CamelBee;

public final class Application {

  public static void main(String[] args) throws Exception {
    Main main = new Main();
    main.configure().addRoutesBuilder(new MyRoutes());
    // attach CamelBee monitoring (endpoints + tracer + notifier)
    CamelBee.register(main);
    main.run(args);
  }
}
```

Then add the following to your `application.properties`:
```properties
camelbee.notifier-enabled = true
camelbee.route-configurer-enabled = true
camelbee.context-enabled = true
camelbee.tracer-enabled = true
camelbee.tracer-max-idle-time = 60000
camelbee.tracer-max-messages-count = 10000
camelbee.tracer-max-body-length = 100000
camelbee.tracer-max-total-size = 50MB
camelbee.metrics-enabled = true
camelbee.logging-enabled = false
# A login is required by default. Set a password (or CAMELBEE_PASSWORD), or set
# auth-enabled = false to leave it open (see Securing the CamelBee Endpoints).
camelbee.auth-enabled = true
camelbee.username = camelbee
camelbee.password = change-me
# Sensitive values are redacted at the point of capture. Setting masked-keys REPLACES
# the 19 built-in keys rather than adding to them, so list every key you still want;
# set tracer-body-enabled = false to never capture bodies at all.
camelbee.masking-enabled = true
# camelbee.masked-keys = password,passwd,secret,token,authorization,auth,apikey,accesskey,privatekey,credential,creditcard,cardnumber,cardno,cvv,cvc,iban,ssn,pin,otp,nationalId
camelbee.tracer-body-enabled = true

# the application's own platform-http server (your routes)
camel.server.enabled = true
camel.server.host = 0.0.0.0
camel.server.port = 8080
```

`CamelBee.register(...)` enables the camel-main management server on port `8081` by default, and serves the CamelBee UI, REST API, and Prometheus metrics (at `/observe/metrics`) there — separate from your application's own routes, so they never appear in the route topology or message tracer.

**For Camel K:**

*Example: [allcomponent-camelk-sample](examples/allcomponent-camelk-sample/README.md)*

Camel K runs integrations on the **Camel Quarkus** runtime, but pins an older Camel than this project's main build (Camel 4.8.5 vs 4.24). Use `camelbee-quarkus-core-camelk` — the same sources built against Camel K's baseline. Declare everything in your integration file's modeline (the core's CDI beans are auto-discovered because the jar ships a Jandex index):

```java
// camel-k: dependency=mvn:io.camelbee:camelbee-quarkus-core-camelk:5.0.0
// camel-k: dependency=camel:direct
// camel-k: dependency=camel:log
// camel-k: build-property=camelbee.context-enabled=true
// camel-k: build-property=camelbee.tracer-enabled=true
// camel-k: property=camelbee.tracer-enabled=true
// camel-k: trait=service.enabled=true
```

The REST/Jackson stack comes transitively with this core, so it does not need declaring. Declare every component you use explicitly, though: Camel K's auto-detection reads URIs at the `from(...)`/`to(...)` call site and misses any built from a constant, which then fails at runtime rather than at build time.

The **default operator image works** — this core is built for JDK 17, so the `-21-jdk` operator flavour is no longer required.

Run it with `kamel run YourRoute.java`, then expose the HTTP port (e.g. `kubectl port-forward svc/your-route 8080:80`) and open `http://localhost:8080/camelbee`. See the [Camel K sample](examples/allcomponent-camelk-sample/README.md) for a complete, cluster-verified integration and a full local setup walkthrough.

**Then call the route configurer from every `RouteBuilder`.** This is required, not optional: it
installs the intercept strategies that record per-node hops and `poll()` / `pollEnrich()` edges, and
turns on stream caching and the MDC unit of work. It must run before the routes are reified, so make
it the first statement in `configure()`. Without it CamelBee starts and draws the topology, but
message tracing and the waterfall are incomplete.

```java
public class YourRoute extends RouteBuilder {

  private final CamelBeeRouteConfigurer camelBeeRouteConfigurer;

  public YourRoute(CamelBeeRouteConfigurer camelBeeRouteConfigurer) {
    this.camelBeeRouteConfigurer = camelBeeRouteConfigurer;
  }

  @Override
  public void configure() {
    camelBeeRouteConfigurer.configureRoute(this);
    // ... your routes
  }
}
```

> On **standalone** (`camel-main`) there is no configurer - `CamelBee.register(main)` does the same
> work before the context starts.

### Option 2: Use a CamelBee Starter as Parent (New projects only)
> **What you get.** The starter pins the whole stack — you do not choose these, and overriding them
> is not supported:
>
> | Starter | Pins |
> |---|---|
> | `camelbee-springboot-starter` | Spring Boot 4.2.1 · Camel 4.24.0 |
> | `camelbee-standalone-starter` | Camel 4.24.0 |
> | `camelbee-quarkus-starter` | Quarkus 4.0.2.1 · Camel 4.24.0 (the platform decides the Camel version) |
>
> All three starters use the same Camel version: the one the Quarkus platform ships. A new Camel release reaches CamelBee when Quarkus adopts it, typically a few weeks after Camel publishes it.
>
> That is the trade-off against [Option 1](#option-1-add-the-core-library-as-a-dependency-recommended): the starter decides your framework versions, so
> your stack moves when CamelBee releases. If you need to stay on your own versions, use the core as
> a dependency instead.


Only suitable for new projects without an existing parent POM. The starters are available on Maven Central and automatically include the core library, embedded UI, and all required dependencies — including all dependency version management. No local build needed.

**For Quarkus:**

*Example: [allcomponent-quarkus-sample](examples/allcomponent-quarkus-sample/README.md)*

```xml
<parent>
  <groupId>io.camelbee</groupId>
  <artifactId>camelbee-quarkus-starter</artifactId>
  <version>5.0.0</version>
</parent>
```

Then add the following to your `application.yaml`:
```yaml
camelbee:
  notifier-enabled: true
  route-configurer-enabled: true
  context-enabled: true
  tracer-enabled: true
  tracer-max-idle-time: 60000
  tracer-max-messages-count: 10000
  tracer-max-body-length: 100000
  tracer-max-total-size: 50MB
  logging-enabled: true
  # A login is required by default. Set a password (or CAMELBEE_PASSWORD), or set
  # auth-enabled: false to leave it open (see Securing the CamelBee Endpoints).
  auth-enabled: true
  username: camelbee
  password: change-me
  # Sensitive values are redacted at the point of capture. Setting masked-keys REPLACES
  # the 19 built-in keys rather than adding to them, so list every key you still want;
  # set tracer-body-enabled: false to never capture bodies at all.
  masking-enabled: true
  # masked-keys: password,passwd,secret,token,authorization,auth,apikey,accesskey,privatekey,credential,creditcard,cardnumber,cardno,cvv,cvc,iban,ssn,pin,otp,nationalId
  tracer-body-enabled: true

quarkus:
  http:
    port: 8080
  micrometer:
    export:
      prometheus:
        path: /metrics
  index-dependency:
    camelbeecore:
      group-id: io.camelbee
      artifact-id: camelbee-quarkus-core
```

**For Spring Boot:**

*Example: [allcomponent-springboot-sample](examples/allcomponent-springboot-sample/README.md)*

```xml
<parent>
  <groupId>io.camelbee</groupId>
  <artifactId>camelbee-springboot-starter</artifactId>
  <version>5.0.0</version>
</parent>
```

Then add the following to your `application.yaml`:
```yaml
camelbee:
  notifier-enabled: true
  route-configurer-enabled: true
  context-enabled: true
  tracer-enabled: true
  tracer-max-idle-time: 60000
  tracer-max-messages-count: 10000
  tracer-max-body-length: 100000
  tracer-max-total-size: 50MB
  logging-enabled: true
  # A login is required by default. Set a password (or CAMELBEE_PASSWORD), or set
  # auth-enabled: false to leave it open (see Securing the CamelBee Endpoints).
  auth-enabled: true
  username: camelbee
  password: change-me
  # Sensitive values are redacted at the point of capture. Setting masked-keys REPLACES
  # the 19 built-in keys rather than adding to them, so list every key you still want;
  # set tracer-body-enabled: false to never capture bodies at all.
  masking-enabled: true
  # masked-keys: password,passwd,secret,token,authorization,auth,apikey,accesskey,privatekey,credential,creditcard,cardnumber,cardno,cvv,cvc,iban,ssn,pin,otp,nationalId
  tracer-body-enabled: true

management:
  server:
    port: 8080
  security:
    enabled: false
  endpoints:
    web:
      exposure:
        include: '*'
      base-path: /
      path-mapping:
        prometheus: metrics
        metrics: metrics-default
```

Also add `org.camelbee` to your `@ComponentScan` to pick up CamelBee beans:
```java
@SpringBootApplication
@ComponentScan(basePackages = {"org.camelbee", "your.application.package"})
public class YourApplication {
    public static void main(String[] args) {
        SpringApplication.run(YourApplication.class, args);
    }
}
```

**For Standalone (plain Camel / `camel-main`, no Spring Boot or Quarkus):**

*Example: [allcomponent-standalone-sample](examples/allcomponent-standalone-sample/README.md)*

```xml
<parent>
  <groupId>io.camelbee</groupId>
  <artifactId>camelbee-standalone-starter</artifactId>
  <version>5.0.0</version>
</parent>
```

The starter automatically includes `camel-platform-http-main` and Micrometer/Prometheus support. As with Option 1, attach CamelBee explicitly before the context starts:
```java
import org.apache.camel.main.Main;
import org.camelbee.CamelBee;

public final class Application {

  public static void main(String[] args) throws Exception {
    Main main = new Main();
    main.configure().addRoutesBuilder(new MyRoutes());
    // attach CamelBee monitoring (endpoints + tracer + notifier)
    CamelBee.register(main);
    main.run(args);
  }
}
```

Then add the following to your `application.properties`:
```properties
camelbee.notifier-enabled = true
camelbee.route-configurer-enabled = true
camelbee.context-enabled = true
camelbee.tracer-enabled = true
camelbee.tracer-max-idle-time = 60000
camelbee.tracer-max-messages-count = 10000
camelbee.tracer-max-body-length = 100000
camelbee.tracer-max-total-size = 50MB
camelbee.metrics-enabled = true
camelbee.logging-enabled = false
# A login is required by default. Set a password (or CAMELBEE_PASSWORD), or set
# auth-enabled = false to leave it open (see Securing the CamelBee Endpoints).
camelbee.auth-enabled = true
camelbee.username = camelbee
camelbee.password = change-me
# Sensitive values are redacted at the point of capture. Setting masked-keys REPLACES
# the 19 built-in keys rather than adding to them, so list every key you still want;
# set tracer-body-enabled = false to never capture bodies at all.
camelbee.masking-enabled = true
# camelbee.masked-keys = password,passwd,secret,token,authorization,auth,apikey,accesskey,privatekey,credential,creditcard,cardnumber,cardno,cvv,cvc,iban,ssn,pin,otp,nationalId
camelbee.tracer-body-enabled = true

# the application's own platform-http server (your routes)
camel.server.enabled = true
camel.server.host = 0.0.0.0
camel.server.port = 8080
```

For working examples using the starters, see the [camelbee-examples](https://github.com/camelbee/camelbee-examples) repository.

### Option 3: Build a Custom Core Library (Custom Java/Camel Versions)

**Most projects do not need this.** The published cores already run on JDK 17+ and across a wide
Camel range (see the version table in [Option 1](#option-1-add-the-core-library-as-a-dependency-recommended)) —
Option 1 works without building anything.

Use this only if you are **below** the supported floor (JDK 16 or older, Camel older than 4.8, or
older than 4.12 for standalone), or you need a patched build. Build the core independently with the
provided `pom-custom.xml` and add it as a dependency.

**For Quarkus:** build with `mvn -f pom-custom.xml clean install` in `core/quarkus-core/`, then add:
```xml
<dependency>
  <groupId>io.camelbee</groupId>
  <artifactId>camelbee-quarkus-core-custom</artifactId>
  <version>5.0.0</version>
</dependency>
```

Then add the following to your `application.yaml`:
```yaml
camelbee:
  notifier-enabled: true
  route-configurer-enabled: true
  context-enabled: true
  tracer-enabled: true
  tracer-max-idle-time: 60000
  tracer-max-messages-count: 10000
  tracer-max-body-length: 100000
  tracer-max-total-size: 50MB
  logging-enabled: true
  # A login is required by default. Set a password (or CAMELBEE_PASSWORD), or set
  # auth-enabled: false to leave it open (see Securing the CamelBee Endpoints).
  auth-enabled: true
  username: camelbee
  password: change-me
  # Sensitive values are redacted at the point of capture. Setting masked-keys REPLACES
  # the 19 built-in keys rather than adding to them, so list every key you still want;
  # set tracer-body-enabled: false to never capture bodies at all.
  masking-enabled: true
  # masked-keys: password,passwd,secret,token,authorization,auth,apikey,accesskey,privatekey,credential,creditcard,cardnumber,cardno,cvv,cvc,iban,ssn,pin,otp,nationalId
  tracer-body-enabled: true

quarkus:
  http:
    port: 8080
  micrometer:
    export:
      prometheus:
        path: /metrics
  index-dependency:
    camelbeecore:
      group-id: io.camelbee
      artifact-id: camelbee-quarkus-core-custom
```

**For Spring Boot:** build with `mvn -f pom-custom.xml clean install` in `core/springboot-core/`, then add:
```xml
<dependency>
  <groupId>io.camelbee</groupId>
  <artifactId>camelbee-springboot-core-custom</artifactId>
  <version>5.0.0</version>
</dependency>
```

Then add the following to your `application.yaml`:
```yaml
camelbee:
  notifier-enabled: true
  route-configurer-enabled: true
  context-enabled: true
  tracer-enabled: true
  tracer-max-idle-time: 60000
  tracer-max-messages-count: 10000
  tracer-max-body-length: 100000
  tracer-max-total-size: 50MB
  logging-enabled: true
  # A login is required by default. Set a password (or CAMELBEE_PASSWORD), or set
  # auth-enabled: false to leave it open (see Securing the CamelBee Endpoints).
  auth-enabled: true
  username: camelbee
  password: change-me
  # Sensitive values are redacted at the point of capture. Setting masked-keys REPLACES
  # the 19 built-in keys rather than adding to them, so list every key you still want;
  # set tracer-body-enabled: false to never capture bodies at all.
  masking-enabled: true
  # masked-keys: password,passwd,secret,token,authorization,auth,apikey,accesskey,privatekey,credential,creditcard,cardnumber,cardno,cvv,cvc,iban,ssn,pin,otp,nationalId
  tracer-body-enabled: true

management:
  server:
    port: 8080
  security:
    enabled: false
  endpoints:
    web:
      exposure:
        include: '*'
      base-path: /
      path-mapping:
        prometheus: metrics
        metrics: metrics-default
```

Also add `org.camelbee` to your `@ComponentScan` to pick up CamelBee beans:
```java
@SpringBootApplication
@ComponentScan(basePackages = {"org.camelbee", "your.application.package"})
public class YourApplication {
    public static void main(String[] args) {
        SpringApplication.run(YourApplication.class, args);
    }
}
```

**For Standalone (plain Camel / `camel-main`, no Spring Boot or Quarkus):** build with `mvn -f pom-custom.xml clean install` in `core/standalone-core/`, then add:
```xml
<dependency>
  <groupId>io.camelbee</groupId>
  <artifactId>camelbee-standalone-core-custom</artifactId>
  <version>5.0.0</version>
</dependency>
<dependency>
  <groupId>org.apache.camel</groupId>
  <artifactId>camel-platform-http-main</artifactId>
</dependency>
```

Wiring and `application.properties` configuration are the same as in Option 1 above — attach CamelBee explicitly with `CamelBee.register(main)` before the context starts.

Once your application is running, the CamelBee UI is available at: `http://localhost:8080/camelbee/` (Quarkus/Spring Boot) or `http://localhost:8081/camelbee/` (Standalone, served on the camel-main management server). Its pages can be bookmarked, shared and reloaded — every runtime answers a client-side route such as `/camelbee/settings` with the application itself.

### Running CamelBee Outside Development

The snippets above are enough to get started, and the production-safety defaults are already correct
— tracing starts off, stops itself when idle, and sensitive values are redacted without any
configuration. Four further properties are available when you need them:

```properties
# redact configured keys out of traced headers and bodies (default: true)
camelbee.masking-enabled = true
# your own comma-separated key list, replacing the built-in one
camelbee.masked-keys = password,passwd,secret,token,authorization,auth,apikey,accesskey,privatekey,credential,creditcard,cardnumber,cardno,cvv,cvc,iban,ssn,pin,otp,nationalId
# never capture body text at all - the only hard guarantee (default: true)
camelbee.tracer-body-enabled = true
# characters of each body kept after redaction, a longer one is cut; 0 keeps it whole (default: 100000)
camelbee.tracer-max-body-length = 100000
camelbee.tracer-max-total-size = 50MB
```

To trace one transaction in a busy application, type an order id or correlation id into the amber
**Only trace containing…** box in the toolbar before starting tracing: only the flow containing it is
recorded, along with the branches that flow spawns.

See [Using CamelBee in Production](https://github.com/camelbee/camelbee/blob/main/docs/camelbee_userguide.md#using-camelbee-in-production)
in the User Guide, and the Configuration section of your runtime's core README, for what these
guarantee and — just as importantly — what they do not.

### All configuration properties

Every property CamelBee reads, with its default. The snippets above show only what you need to get
started; nothing else has to be set. Same names on all runtimes — `camelbee.*` in
`application.properties`, or nested under `camelbee:` in `application.yaml`.

| Property | Default | What it does |
|---|---|---|
| `camelbee.context-enabled` | `false` | Serves everything under `/camelbee`: the UI, the REST API, the login and the access for AI agents. When `false`, all of it answers 404; logging, recording and metrics go on. On Quarkus it has to be `true` during the build; you can then still close it per environment with `CAMELBEE_CONTEXT_ENABLED=false`. |
| `camelbee.notifier-enabled` | `true` | Event notifier behind message tracing and the waterfall. |
| `camelbee.route-configurer-enabled` | `true` | Attaches the interceptors that record hops. |
| `camelbee.tracer-enabled` | `false` | Enables the tracer at startup. Off by design — turn it on from the UI instead, no restart needed. |
| `camelbee.tracer-max-idle-time` | `300000` | Milliseconds of inactivity before the tracer switches itself off. |
| `camelbee.tracer-max-messages-count` | `1000` | Cap on retained traced messages, at most `10000`; the UI warns when it is hit. |
| `camelbee.tracer-body-enabled` | `true` | Set `false` to never capture body text at all — the only hard guarantee. |
| `camelbee.tracer-max-body-length` | `100000` | Characters of each body kept, after redaction; a longer body is cut and marked `... [truncated, N chars total]`, in the UI and the log alike. The capture filter, the UI search and the logged `size` see only the part that was kept. Does not affect headers. `0` or less keeps bodies whole. |
| `camelbee.tracer-max-total-size` | `50MB` | Memory for all traced messages together (estimate). When it is reached, recording stops and the UI warns, as with the message count. `0` for no limit. |
| `camelbee.mcp.enabled` | `false` | Lets AI agents use the debugger, at `/camelbee/mcp`. See [Debugging with an AI Agent](#debugging-with-an-ai-agent). |
| `camelbee.mcp.token` | *(none)* | The token an agent has to send. Set it, or via `CAMELBEE_MCP_TOKEN`; use a random one of at least 24 characters. Blank means one is generated at startup and logged. |
| `camelbee.mcp.trigger-enabled` | `false` | Lets an agent also send test messages to `direct:` and `seda:` routes. What the route does really happens, so only use this for development and test. |
| `camelbee.code-enabled` | `false` | Shows the code and settings of a route in the UI, with a button on every box of the diagram. Needs the login. |
| `camelbee.voice-enabled` | `true` | Offers the microphone and "Read answers aloud" in the chat with an AI agent. Each user still has to switch them on. `false` removes both for everybody. |
| `camelbee.ui-enabled` | `true` | Set `false` to leave out the screens (404). The data, the login and the access for AI agents stay. |
| `camelbee.recorder.enabled` | `false` | Writes every step to the log, also when nobody is tracing, so that a problem can be looked at later. See [Recording to the Log](#recording-to-the-log). |
| `camelbee.recorder.bodies` | `false` | Also writes bodies and headers, masked. |
| `camelbee.recorder.max-body-length` | `10000` | Characters of each body the recorder writes. `0` or less for no limit of its own. |
| `camelbee.recorder.exclude-routes` | *(none)* | Comma-separated route ids whose flows are not recorded, such as a timer that runs every second. |
| `camelbee.recorder.service-name`, `camelbee.recorder.service-version` | *(from the framework)* | The name and version in the recorded events. |
| `camelbee.masking-enabled` | `true` | Redacts sensitive values out of traced headers, bodies and exception texts at the point of capture. |
| `camelbee.masked-keys` | *(19 built-in keys)* | Comma-separated list that **replaces** the built-in one, rather than adding to it: `password, passwd, secret, token, authorization, auth, apikey, accesskey, privatekey, credential, creditcard, cardnumber, cardno, cvv, cvc, iban, ssn, pin, otp`. A key is matched whole-word and separator-insensitively, so `apikey` covers `X-Api-Key`, `api_key` and `apiKey`, and `userPassword` is caught by `password` - but `shipping` is not caught by `pin`. |
| `camelbee.auth-enabled` | `true` | Requires a login for the UI and REST API. Leave on outside a laptop. |
| `camelbee.username` | `camelbee` | Login user when authentication is on. |
| `camelbee.password` | *(none)* | Login password. Set it, or via `CAMELBEE_PASSWORD`. Blank means one is generated at startup and logged. Use a long random one: whoever gets hold of a token can test passwords against it offline. |
| `camelbee.session-timeout` | `120000` | Milliseconds a UI session stays valid. |
| `camelbee.logging-enabled` | `false` | Structured request/response logging alongside tracing. |
| `camelbee.metrics-enabled` | `true` | Standalone only — exposes the Prometheus scrape on the management server. |
| `camelbee.cors-allowed-origin` | *(none)* | Standalone only — allows a browser origin other than the app's own. |
| `camelbee.cors.origins` | *(none)* | Spring Boot only — comma-separated browser origins other than the app's own. On Quarkus, use `quarkus.http.cors.*` and add `X-CamelBee-Token` to `quarkus.http.cors.exposed-headers`. |

JWT validation for **your own** routes is a separate, optional module with its own
`camelbee.security.*` properties — see the [security README](security/README.md).

The **capture filter** ("Only trace containing…") is deliberately not a property: it is set at
runtime from the UI or the REST API, so you can narrow to one transaction without a restart.

### Securing the CamelBee Endpoints

Once `camelbee.context-enabled` is set, CamelBee publishes its UI and REST API under `/camelbee` —
on your application's own port for Quarkus and Spring Boot, and on the camel-main management server
(default `8081`) for standalone.

**Since 4.0 those endpoints require a login by default.** `camelbee.auth-enabled` defaults to `true`,
and nothing is readable without a token.

![Login screen](images/login_screen.png)

That default exists because the API is not read-only. `GET /camelbee/routes` returns the full route
topology including internal hostnames and queue names; `POST /camelbee/tracer/status` **turns tracing
on**, so without a gate a caller can enable capture themselves and then read the traffic; and
`GET /camelbee/messages` returns captured bodies, headers and error text. Redaction governs *what is
recorded*, authentication governs *who may read it* — you want both.

| Property | Default | Meaning |
| --- | --- | --- |
| `camelbee.auth-enabled` | **`true`** | Require a login. Setting it `false` logs a warning at startup. |
| `camelbee.username` | `camelbee` | The login name. Not a secret. |
| `camelbee.password` | *(generated)* | Blank means one is generated at startup and written to the log. |
| `camelbee.session-timeout` | `120000` (2 min) | Idle window. Each request re-issues the token, so an active session never expires and an abandoned one does. The UI's own contact with an AI agent does not count. |

**Five wrong passwords from one address block its logins for a minute** (HTTP 429). Behind a proxy that
hides client addresses, everyone shares that wait. Sessions that are already open are not affected.
If your application trusts forwarded headers, make sure the proxy **overwrites** `X-Forwarded-For`
rather than adding to it; otherwise a caller can invent a new address for every attempt.

**There is deliberately no default password.** A documented default protects nobody while looking as
though it does, so with none configured CamelBee generates one per start and logs it:

```text
WARN  CamelBee UI is protected. Generated password for user 'camelbee': f1d4a6a2-4478-49a9-90e7-…
WARN  Set camelbee.password (or CAMELBEE_PASSWORD) to use your own. Note that each replica
      generates its own, so a multi-instance deployment must configure one.
```

Zero config on a laptop — you read it from your own log. For anything shared, set one and keep it out
of the file:

```properties
camelbee.username = ${CAMELBEE_USERNAME:camelbee}
camelbee.password = ${CAMELBEE_PASSWORD:}
```

Three limits worth stating plainly. One shared credential is a **gate, not an identity** — no
per-user audit, no revocation before expiry; if you need SSO, set `camelbee.auth-enabled=false` and
put your host framework's security in front of `/camelbee/**` instead. **Use TLS**, or the password
and token are readable in transit. And the **UI shell loads without a token** by necessity, since a
browser must load the application before it can show a login form — every byte of *data* is behind
the guard.

> Authentication is defence in depth, not a licence to publish a debugging interface. Keep
> `/camelbee` off the public edge — an internal address, a VPN or a port-forward — with the login as
> the second line rather than the only one.

Per-runtime detail, including how to use your own security instead and how to remove the endpoints
altogether, is in the **Securing the CamelBee endpoints** section of your core README:
[Quarkus](https://github.com/camelbee/camelbee/blob/main/core/quarkus-core/README.md#securing-the-camelbee-endpoints) ·
[Spring Boot](https://github.com/camelbee/camelbee/blob/main/core/springboot-core/README.md#securing-the-camelbee-endpoints) ·
[Standalone](https://github.com/camelbee/camelbee/blob/main/core/standalone-core/README.md#securing-the-camelbee-endpoints)

### Recording to the Log

The tracer keeps messages in memory, and only while somebody is looking. For a problem that a tester
reports an hour later, switch on the recorder in SIT and UAT:

```yaml
camelbee:
  recorder:
    enabled: true
    bodies: true      # optional: bodies and headers too, masked
```

- Every step becomes a log line that starts with `camelbee-event`, followed by JSON, from the logger
  `org.camelbee.recorder`. That logger has to be on `INFO`; CamelBee warns at the start when it is not.
- The route diagram is written with the first event, and again once a day.
- A line stays below 12 KB. Longer messages go on in the next lines.
- It works with everything under `/camelbee` closed (`camelbee.context-enabled=false`).
- Masking is the same as for the tracer, and as with every mask it is best effort. Think about who can
  read your logs, and how long they are kept, before you switch on `bodies`. Not meant for production.

**Transaction ids** keep the format they have: a received `transactionId` header can be a UUID of any
version, `ORDER-4711` or a trace id, up to 128 characters. Without one, CamelBee makes a UUID.

### Debugging with an AI Agent

CamelBee can act as an MCP server, so that an AI agent can use the debugger of a running application.
It is off by default. Turn it on with:

```properties
camelbee.context-enabled = true
camelbee.mcp.enabled = true
camelbee.mcp.token = ${CAMELBEE_MCP_TOKEN:}
# optional: the code button on the boxes of the diagram
camelbee.code-enabled = true
```

Then connect your agent. The address is `/camelbee/mcp`, on the same port as the CamelBee UI.

**A project from the CamelBee generator or archetype** has all of this for Claude Code, OpenCode, Codex and Cursor. Start your
agent in its folder and type `/cb-connect` (`$cb-connect` in Codex): it starts the service, helps you to connect and gives you
the login of the UI.

**Any other project:** copy the files for your agent from [docs/ai-agents](docs/ai-agents), once. If you already have such
a file, add the contents to it.

| Agent | Copy | To |
|---|---|---|
| Claude Code | `claude-code/mcp.json` | `.mcp.json` |
| | `claude-code/settings.json` | `.claude/settings.json` |
| | `claude-code/camelbee-listen.sh` | `.claude/` |
| | `headers.sh` | `.camelbee/` |
| Codex | `codex.toml` | `.codex/config.toml` |
| | `headers.sh` | `.camelbee/` |
| OpenCode | `opencode.json` | `opencode.json` |
| Cursor | `cursor.json` | `.cursor/mcp.json` |

They let the agent use the debugger, but it has to ask you before it sends a test message. Put your token in the files
that they read, and keep these out of Git:

```bash
mkdir -p .camelbee
echo "CAMELBEE_MCP_TOKEN=YOUR_TOKEN" > .camelbee/agent.env   # Claude Code and Codex
printf YOUR_TOKEN > .camelbee/token                          # OpenCode
printf '.camelbee/agent.env\n.camelbee/token\n' >> .gitignore
```

Cursor takes the token from the environment variable `CAMELBEE_MCP_TOKEN`, so start it from a terminal that has it. The files use
port 8080; change the address if yours is different. For Claude Code you can also set `CAMELBEE_MCP_URL`.

Start your application with the same token, and then your agent in the folder of your project. When the application was started
later, connect again: with `/mcp` and **Reconnect** in Claude Code, or by starting the other agents again.

**Another agent:** add an MCP server of type HTTP with that address and the header `Authorization: Bearer YOUR_TOKEN`.

"Failed" or a 401 means that the application is not running, or that the token is missing or wrong.

Start the agent in the folder of your project, so that it can also read the source code. Then ask, for example:

- "Order 4711 failed. Find out why and show it to me in CamelBee."
- "Which backend is the slowest?"
- "Explain this service to me step by step."
- "Prepare a review of this service for me. The design is in `docs/hld.md`."

**In a test environment (SIT, UAT)** the agent is just as useful: a tester reports a problem, and the agent finds the request, the
failing code and the cause. Everything is off by default, so you decide per environment:

| | Your computer | SIT, UAT | Production |
|---|---|---|---|
| `camelbee.mcp.enabled` | on | on while you need it | **never** |
| `camelbee.mcp.trigger-enabled` (test messages) | if you like | leave it off: the systems behind it are shared | **never** |
| `camelbee.code-enabled` | on | if you like | off |

- Use a different long random token for each environment, from your secret store, and keep the login of the UI on.
- Don't open `/camelbee` to the internet. The simplest way in is a tunnel, for example
  `kubectl port-forward pod/YOUR_POD 8080:8080`. Your agent then connects to `localhost` as always. It also keeps you on one pod,
  and that matters: each pod only knows its own messages.
- Only with test data. What the agent reads goes to the company behind its AI model, and masking only hides the fields it knows.
  Ask in your company whether that is allowed.
- Check out the version of the source code that runs there, or the agent explains the wrong code.

**What the agent explains in a tutorial** comes from your project. CamelBee tells it how to build a tutorial: what the
service is for, one request from start to end, and how it is tested. Projects from the generator or archetype also have a
guide about their own tests. In any other project the agent works with what it finds, so add your own guide to `CLAUDE.md`
or `AGENTS.md` when you want more, for example:

```markdown
## When you explain this service
- Start with docs/architecture.md.
- Unit tests: `*Test`, backends are replaced with AdviceWith. Integration tests: `*IT`, with Testcontainers.
- Mention what is not tested: the nightly batch.
```

**To chat from the UI** with Claude Code and the files above, just write: it answers by itself. Tell another agent once:
"listen to CamelBee". From then on you can write in the
**Chat** panel of the UI, and the agent answers there. It stops after 30 minutes without a message, because
waiting uses a little of your AI plan too.

You can also **speak** instead of typing, and let the browser **read the answers aloud**. See
[Voice](docs/camelbee_userguide.md#voice) in the user guide, also for where your voice goes.

| What the agent can do | Tools |
|---|---|
| Learn about the application | `get_overview`, `get_routes`, `get_route_code` |
| Find and read messages | `find_flows`, `get_flow`, `get_message`, `get_statistics` |
| Control tracing | `set_tracing`, `clear_messages` |
| Check the application | `get_metrics`, `get_health` |
| Explain the service | `start_tutorial` |
| Guide your review | `start_review`, `get_review` |
| Send a test message, when you allow it | `send_to_route` |
| Work with you in the UI | `show_in_ui`, `get_ui_selection`, `get_ui_questions`, `wait_for_ui_questions`, `answer_ui_question` |

The agent cannot change anything in the application, except turning tracing on or off and clearing the
recorded messages. It cannot send messages to your routes either, unless you allow that.

**To let the agent send test messages,** for example to make an error happen again and show you where it
comes from, set `camelbee.mcp.trigger-enabled = true`. It can then use the tool `send_to_route`:

- Only for development and test. The route really runs: it stores data and calls other systems. It also skips
  the login and the checks of the interface in front of it.
- Only routes that start with `direct:` or `seda:`, and that accept text such as JSON. For a route that needs a
  Java object, let the agent call your REST or other interface.
- Headers that can change where a message goes are refused: those of Camel itself (`Camel...`, and `kafka....` of older versions) mail recipients (`To`, `Cc`, `Bcc`) and
  `JMSReplyTo`. Other components can have such headers too, so allow this only for routes you trust it with.
- CamelBee tells the agent to ask you first, and Claude Code asks you before it uses a tool. Don't choose
  "always allow" for this one. CamelBee itself cannot check that you agreed, and an agent that may run commands
  such as `curl` without asking can get past the question.

**In the UI** you see whether an agent is active and what it wants to tell you. Clear **Let the agent
move my screen** if it should not open things for you. This part needs the login
(`camelbee.auth-enabled = true`); without it the agent can still read, but not use your screen.

**The code button** (`</>`) on a box opens the route as Camel loaded it and the settings it uses. On a
backend it opens the routes that call it. While an agent is active you can also ask it for the Java
class, or ask a question about the route. When something fails, it can mark the failing lines in the source
and [suggest a change](docs/camelbee_userguide.md#the-code-button). Add `camel-yaml-io` (on Quarkus:
`camel-quarkus-yaml-io`) to your application to see the complete route; otherwise CamelBee shows a short version of it.

**What to know before you turn it on:**

- What the agent reads goes to the company behind its AI model. Masking is applied first, but like any
  masking it cannot recognise everything. Use test data, or set `camelbee.tracer-body-enabled = false`.
- Traced messages can contain text from outside, such as a name a customer typed. An agent could take
  it for an instruction. CamelBee tells the agent that it is data, but let your agent ask before it
  changes files or runs commands.
- Everybody with the login of the UI can write to an agent that is listening. The agent is told to ask you in
  its own window before it changes files or runs commands. Let it listen only where you trust the users of the UI.
- Keep `/camelbee` inside your network and use TLS, as for the UI. Five wrong tokens from one address
  block it for a minute.

While `camelbee.mcp.enabled` is `false`, the address answers 404 and costs nothing.

### Detailed Documentation

- **How it works:** [How CamelBee works](https://github.com/camelbee/camelbee/blob/main/docs/how-it-works.md) — the event notifier, the intercept strategies, what is stored and what never is, and how the UI reads it
- **User Guide:** [CamelBee User Guide](https://github.com/camelbee/camelbee/blob/main/docs/camelbee_userguide.md)
- **Quarkus:** [CamelBee Quarkus Core README](https://github.com/camelbee/camelbee/blob/main/core/quarkus-core/README.md)
- **Spring Boot:** [CamelBee SpringBoot Core README](https://github.com/camelbee/camelbee/blob/main/core/springboot-core/README.md)
- **Standalone:** [CamelBee Standalone Core README](https://github.com/camelbee/camelbee/blob/main/core/standalone-core/README.md)
- **Camel K:** [CamelBee Camel K Sample README](https://github.com/camelbee/camelbee/blob/main/examples/allcomponent-camelk-sample/README.md) · [CamelBee Quarkus Core (Camel K runtime) README](https://github.com/camelbee/camelbee/blob/main/core/quarkus-core-camelk/README.md)
- **Security (JWT validation routes):** [CamelBee Security README](https://github.com/camelbee/camelbee/blob/main/security/README.md)
- **Embedded UI development:** [CamelBee UI README](https://github.com/camelbee/camelbee/blob/main/ui/README.md)

## License

This project is licensed under the the Apache License, Version 2.0. Feel free to use, modify, and distribute it as per the license terms.

For specific license information for individual subprojects, refer to their respective README files.