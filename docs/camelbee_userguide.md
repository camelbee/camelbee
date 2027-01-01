# CamelBee User Guide

## Contents

- [Introduction](#introduction)
- [Debugger Page](#debugger-page)
  - [Route Visualization](#route-visualization)
  - [Message Tracing](#message-tracing)
  - [Message Panel](#message-panel)
  - [Waterfall Panel](#waterfall-panel)
  - [Linking the Waterfall and the Graph](#linking-the-waterfall-and-the-graph)
  - [Health Panel](#health-panel)
  - [Filtering Messages](#filtering-messages)
  - [Resizing the Panels](#resizing-the-panels)
- [Using CamelBee in Production](#using-camelbee-in-production)
  - [Redacting Sensitive Data](#redacting-sensitive-data)
  - [Tracing a Single Transaction](#tracing-a-single-transaction)
  - [Signing In](#signing-in)
  - [Restricting Who Can Reach CamelBee](#restricting-who-can-reach-camelbee)
  - [One More Way Traced Data Leaves the Application](#one-more-way-traced-data-leaves-the-application)
- [Working with an AI Agent](#working-with-an-ai-agent)
  - [What You See](#what-you-see)
  - [Chat](#chat)
  - [Listening All the Time](#listening-all-the-time)
  - [Voice](#voice)
  - [The Code Button](#the-code-button)
- [Metrics Page](#metrics-page)
  - [Metrics Topology](#metrics-topology)
  - [Metrics Detail Modal](#metrics-detail-modal)
  - [Metrics Charts](#metrics-charts)
- [Settings Page](#settings-page)

---

## Introduction

CamelBee is an Apache Camel library for microservices monitoring and debugging. It provides an **embedded React UI** served directly from your application, offering route visualization, message tracing, debugging, and real-time metrics.

**Two ways to add it.** Use a **starter as your parent POM** for a new project (CamelBee then decides
your Camel/Spring Boot/Quarkus versions), or add the **core as a plain dependency** to a service you
already have (your BOM decides — the core declares its framework dependencies as `provided`).

The core path works on **Camel 4.8+ / Quarkus 3.15 LTS+ / JDK 17+**, so an existing service does not
need to upgrade its stack to run the current CamelBee. Each core README states the exact floor.

To enable your Camel microservices to work with CamelBee, follow the setup instructions in the core library READMEs:

- **Spring Boot:** [CamelBee SpringBoot Core README](https://github.com/camelbee/camelbee/tree/main/core/springboot-core)
- **Quarkus:** [CamelBee Quarkus Core README](https://github.com/camelbee/camelbee/tree/main/core/quarkus-core)
- **Standalone (plain Camel / `camel-main`):** [CamelBee Standalone Core README](https://github.com/camelbee/camelbee/tree/main/core/standalone-core)
- **Camel K:** runs on the Camel Quarkus runtime, but pins an older Camel — use `camelbee-quarkus-core-camelk` and see the [Camel K Sample README](https://github.com/camelbee/camelbee/tree/main/examples/allcomponent-camelk-sample)

Every `RouteBuilder` must also call `camelBeeRouteConfigurer.configureRoute(this)` as its first statement (on Quarkus and Spring Boot) - it installs the intercept strategies behind per-node tracing and `poll()` hops. On standalone, `CamelBee.register(main)` does the same. See the core READMEs.

For how the tracing actually works inside your application - the event notifier, the intercept strategies, and how the UI reads them - see [How CamelBee works](how-it-works.md).

For working examples, see the [camelbee-examples](https://github.com/camelbee/camelbee-examples) repository.

Once your application is running, the CamelBee UI is available at:

`http://localhost:8080/camelbee/`

> For the Standalone core, the UI is served on the separate camel-main management server instead, at `http://localhost:8081/camelbee` by default.

> On Camel K, expose the integration's HTTP port (e.g. `kubectl port-forward svc/your-route 8080:80`) and open `http://localhost:8080/camelbee`.

The UI has three main sections accessible from the top navigation bar: **Debugger**, **Metrics**, and **Settings**.

---

## Debugger Page

The Debugger page is the main workspace of CamelBee. It visualizes the topology of your Camel routes as an interactive graph, showing routes, endpoints, and their interconnections.

![Debugger Page](../images/debugger_page.png)

### Route Visualization

- Routes are displayed as nodes in the graph, color-coded by type (REST, DIRECT, KAFKA, HTTP, CXF, etc.).
- Connections between routes are shown as dashed lines, with colors indicating successful (green) or failed (red) message flow.
- The graph is interactive — you can zoom in/out and pan to explore complex route topologies.
- The health panel on the left displays the application status, context name, framework version, Camel version, JVM, and garbage collector information. Click **View Health Details** to see the full health check JSON response.

### Message Tracing

- Click **Start Tracing** in the toolbar to begin capturing messages exchanged between routes.
- Click **Stop Tracing** to stop capturing.
- Use the **timeline bar** at the bottom of the page to navigate through the captured messages. Move the slider or use the prev/next buttons to step through the message flow.
- The topology graph animates to show which routes and connections were involved at each point in time, with color-coded edges (green for success, red for failure).
- The **Clear** button resets all collected messages for a fresh start.

- Exchanges that end in an **unhandled exception** are traced too, and their closing marker is typed
  as an error. This matters most on routes started by a consumer (timer, file, JMS), where there is
  no caller to report the failure to.

> **Note:** When tracing is enabled, messages exchanged between routes are collected. Before using
> this in production, read [Using CamelBee in Production](#using-camelbee-in-production) — sensitive
> values are redacted by default, and you can restrict tracing to a single transaction.

### Message Panel

Click on any connection badge (the numbered circles on the edges between routes) to open the Message Panel on the right side.

![Message Panel](../images/debugger_messages.png)

The Message Panel displays the details of each message exchanged within that connection:

- **Request headers and body** sent for the interaction.
- **Response headers and body** received for the interaction.
- If an exception occurred, the error message is displayed and the status shows **FAILURE** instead of **SUCCESS**.
- Navigate through messages using the **Prev** and **Next** buttons.
- Click **Go to timeline position** to jump to the exact point in time when this interaction occurred on the global timeline.

### Waterfall Panel

Click **Waterfall** in the toolbar to open a timing view along the bottom of the page. It answers the
question the graph cannot: *where did the time actually go?*

![Waterfall Panel](../images/debugger_waterfall.png)

- Each row is one **hop**, drawn as a bar positioned by when it started and sized by how long it took.
- Rows are grouped into **flows**. A flow is one request together with everything it spawned, so the
  branches created by `wireTap`, `multicast`, `split`, `recipientList` and `seda` handoffs appear
  **indented underneath the exchange that started them** rather than as unrelated entries.
- The flow header shows the total hop count and duration, and is marked **OK** or **Error**.
- Failed hops are drawn in red; a hop still in flight shows a dash instead of a duration.
- A wide parent bar over near-instant children usually means waiting rather than working — retry
  delays and poll timeouts show up exactly this way.
- Click a flow header to collapse or expand it. With more than three flows, only the newest is
  expanded by default.
- The panel follows the **timeline bar**, so it always shows the same slice as the graph.

> Very large flows (for example a `split()` over thousands of items) are capped for rendering, with a
> note saying how many hops are hidden. The slowest hops are always shown, wherever they occur, and
> the flow header always counts and times **all** of them.

### Linking the Waterfall and the Graph

The waterfall and the topology graph are two views of the same data, and selecting in one highlights
the other:

![Waterfall linked to the graph](../images/debugger_waterfall_linked.png)

- **Click a connection badge on the graph** → its hops are highlighted in the waterfall, the flow
  containing them is expanded, and the panel scrolls to them if they are below the fold.
- **Click a bar in the waterfall** → the matching connection is selected on the graph and its Message
  Panel opens. Clicking the same bar again clears the selection.

Bars with no matching connection on the graph are not clickable.

### Health Panel

The Health Panel provides a quick overview of your microservice's health status.

![Health Panel](../images/debugger_health.png)

- The panel on the left shows the application status (UP/DOWN), context name, framework version, Camel version, JVM, and garbage collector information.
- Click **View Health Details** to open a modal displaying the full health check JSON response, including `camel-context`, `camel-routes`, and `camel-consumers` status.

### Filtering Messages

There are **two** filter boxes in the toolbar, and they do different things:

![Toolbar filters](../images/debugger_toolbar_filters.png)

| Box | Colour | What it does |
|-----|--------|--------------|
| **Only trace containing…** | amber | Decides what the server **records at all**. Applied when tracing starts, or on Enter. |
| **Filter messages…** | grey | Hides rows that were **already recorded**, in your browser only. |

For everyday debugging the grey box is enough. For a busy or production application, use the amber
one — see [Tracing a Single Transaction](#tracing-a-single-transaction).

### Resizing the Panels

Both side panels can be resized by dragging the grip on their inner edge:

- The **Waterfall** panel: drag its top edge up or down.
- The **Message** panel: drag its left edge sideways.

The grips also respond to the arrow keys once focused. Sizes are remembered across page reloads.

---

To see more of a panel, click the square next to its ✕. The message, code, chat and waterfall panels can all fill the
page this way. Click it again to get the old size back. A panel also makes room by itself when an AI agent shows you
something, or when you click a bar in a maximized waterfall.

## Using CamelBee in Production

CamelBee's tracer is designed to be safe to switch on outside development: it starts **off**, and it
**switches itself off** after a period of inactivity (`camelbee.tracer-max-idle-time`). Three further
features exist specifically for production use, and the sections after them cover who is allowed to
reach it in the first place.

### Redacting Sensitive Data

Traced headers and bodies are shown in the UI and written to the application log, so anything
captured is disclosed. CamelBee therefore **redacts sensitive values by default** — you do not have
to switch this on.

- Nineteen keys are replaced with `***` by default: `password`, `passwd`, `secret`, `token`,
  `authorization`, `auth`, `apikey`, `accesskey`, `privatekey`, `credential`, `creditcard`,
  `cardnumber`, `cardno`, `cvv`, `cvc`, `iban`, `ssn`, `pin` and `otp`.
- Matching ignores case and separators, so one `apikey` entry also catches `X-Api-Key`, `api_key`
  and `apiKey`.
- An entry matches a whole word of a key. `password` covers `userPassword`; `auth` does not redact
  `author`, and `pin` does not redact `shippingAddress`.
- Set `camelbee.masked-keys` to your own comma-separated list. It **replaces** the defaults rather
  than adding to them, so include the built-in keys you still want.

**Know the limits.** Header redaction is exact, because the key name is known. Body redaction is
best-effort pattern matching over JSON (also when carried as text inside a JSON string, as in an
SNS message read from SQS), XML, form-encoded and line-oriented `key: value` payloads: it cannot
redact a field you did not configure, a nested object under a sensitive key is not descended into,
encoded text such as Base64 is not decoded and searched, and a body in some other format is left
untouched. If a body must never be captured under any circumstances, set
`camelbee.tracer-body-enabled = false`, which reads no body text at all. Note that this setting does
**not** affect headers — redaction is what protects those.

The text of an exception is redacted and cut like a body, because it often quotes a URL or a piece of
the payload. It is also recorded when bodies are switched off, and a value in a plain sentence, without
a key in front of it, is not recognised.

### Limiting the Size of Traced Bodies

Every traced message is held in memory and sent to the UI, so CamelBee keeps the first 100000
characters of each body. A longer body is redacted first, then cut, and ends in
`... [truncated, N chars total]`. Set `camelbee.tracer-max-body-length` to change that; `0` keeps
bodies whole. The capture filter and the UI search see only the part that was kept. Headers are not
cut.

All messages together are limited as well: to `camelbee.tracer-max-messages-count` (at most 10000) and
to `camelbee.tracer-max-total-size` (default `50MB`, `0` for no limit). When one of them is reached,
recording stops and the UI shows a warning. Clear the messages to record again.

### Tracing a Single Transaction

In an application handling hundreds of exchanges a second, capturing everything is neither readable
nor safe. Type a value into the amber **Only trace containing…** box before starting tracing, and
CamelBee records **only the flow that contains it**:

- Type an order id, a customer reference, a correlation id — anything that appears in the body or the
  headers of the request you are chasing.
- Once any message of an exchange matches, the **whole** exchange is kept, and so are the branches it
  spawns. You get the complete flow, not fragments of it.
- Everything else is never recorded at all — not merely hidden from view.
- Matching is case-insensitive, and runs against the text **after** redaction, so a value that
  masking removes cannot be searched for.

Press **Enter** to apply the filter while tracing is already running; it is also applied
automatically when you press **Start Tracing**. Changing it starts a fresh investigation.

### Signing In

From 4.0, CamelBee asks for a username and password before showing you anything. Authentication is
**on by default** (`camelbee.auth-enabled`), so opening the UI on a protected application presents a
login form rather than the debugger.

- The default user name is **`camelbee`**.
- If the application has no password configured, **one is generated when it starts and written to the
  application log**, next to a line telling you to set your own. On your own machine that is where to
  look for it.
- Your session lasts as long as you are using it. Each request extends it, and it ends after two
  minutes of inactivity (`camelbee.session-timeout`) — so a tab left open on a shared screen stops
  being a way in. While tracing runs that you started in this tab, the UI keeps asking for
  messages, which extends it too. Its contact with an AI agent does not, nor does tracing that an agent started.
- The session belongs to the browser tab. Closing the tab signs you out.

If an application runs with `camelbee.auth-enabled: false` — as the CamelBee samples do — no login
form appears and the debugger opens directly.

**Why the login exists even though CamelBee is a debugging tool.** The API is not read-only: anyone
who can reach it can *switch tracing on* and then read the traffic that flows through the
application. Redaction decides what is recorded; the login decides who can read it.

### Restricting Who Can Reach CamelBee

Signing in is one layer, and it is not a reason to publish a debugging interface to the internet.
Two things remain worth knowing:

- The **topology** is available to anyone who signs in, even when tracing has never been switched on.
  It lists every route and endpoint URI, which typically includes internal hostnames and queue names.
  Credentials inside a URI are redacted.
- **One shared credential is a gate, not an identity.** There is no per-user audit, and no way to
  revoke a session before it expires. That is the right weight for a debugging tool, not for a system
  of record.

> **Keep CamelBee inside your network perimeter.** Reach it over an internal address, a VPN or a
> port-forward, with the login as the second line of defence rather than the only one. And serve it
> over HTTPS — the password and the session token are readable in transit otherwise.

If your organisation needs single sign-on or an audit trail, turn CamelBee's own login off
(`camelbee.auth-enabled: false`) and put your framework's security in front of `/camelbee` instead.
The configuration for each runtime is in the **Securing the CamelBee endpoints** section of the core
README for [Quarkus](../core/quarkus-core/README.md#securing-the-camelbee-endpoints),
[Spring Boot](../core/springboot-core/README.md#securing-the-camelbee-endpoints) and
[Standalone](../core/standalone-core/README.md#securing-the-camelbee-endpoints).

### One More Way Traced Data Leaves the Application

Everything above is about the HTTP endpoints. There is a second path, and it is easy to overlook:

`camelbee.logging-enabled` writes every traced message — body and headers — into the **application
log**. Redaction is applied first, so the same masking protects it. But none of the tracer's other
safety mechanisms do:

- it is **not** affected by the **Start Tracing** / **Stop Tracing** toggle in the UI;
- it is **not** affected by `camelbee.tracer-max-idle-time`, so it never switches itself off;
- it is **not** affected by the **Only trace containing…** capture filter, so narrowing an
  investigation in the UI does not narrow what is logged.

If it is switched on, every message is written for as long as the application runs — and in most
production setups logs are shipped to a central platform with a broader audience and a much longer
retention than a debugging session. Leave `camelbee.logging-enabled` off in production unless you
deliberately want traced payloads in your log pipeline.

---

## Working with an AI Agent

An AI agent such as Claude Code can use CamelBee together with you. How to turn it on and connect one is
in the [README](../README.md#debugging-with-an-ai-agent). It is off by default, and needs the login.

### What You See

A bar under the menu shows whether an agent used the debugger in the last five minutes.

- When the agent wants to show something, CamelBee opens it: a message, a complete flow in the
  waterfall, a connection, a route, its code or settings, or the metrics charts. Ask "show me the code of this route"
  and the [code panel](#the-code-button) opens; the agent can also put the Java class of your project there.
  A flow or route it points at gets a purple border.
- It can also use the message filter, the timeline, the waterfall and the metrics diagram, make a panel fill the page
  and close panels. So you can ask "go through this request step by step". Steps follow each other every three seconds.
- Its note appears under the bar, marked **From the AI agent**. Close it with the cross.
- Clear **Let the agent move my screen** to keep your screen as it is. Your browser remembers this.
- You can ask the agent about what you are looking at: "why is this one slow?" It knows the page, the
  filter, the timeline position and what is selected, with its numbers.
- When the agent turns tracing on or off, your button changes with it.

To show a message, CamelBee clears your filter and moves the timeline to the end.

### Tutorial

New to this service? Click **Tutorial** in the bar and **Ask for a tutorial**, or tell your agent: "explain this service to me
step by step". It starts with what the service is for, and then follows one request through it.

- The diagram and the code panel follow each step. You also see the matching part of your design document and a recorded
  message, when the agent has them. Turn tracing on and send a request first to get real messages.
- **Read aloud** reads each step to you. With **Go on by itself** the next step opens three seconds after the reading.
  It waits while you write or say something in the chat, and until the answer is there.
- **The tests** come last, when your project has them: what each kind of test really runs, what it replaces by a mock, with
  a piece of a real test next to it, and what no test checks.
- Ask in the chat about the step you are on, also for more details: the agent knows which one it is.
- The last step names the routes that were not explained. CamelBee finds these itself.

The explanation comes from an AI and can be wrong. A tutorial is not a review.

### Guided Review

When AI wrote a service, a person still has to do the last review. Click **Review** in the bar and **Ask for a review**, or
tell your agent: "prepare a review of this service for me, the design is in `docs/hld.md`". The agent makes a list of
things to look at. For each one you see:

- **The route** in the diagram and its code, opened for you.
- **What to check and why,** from the agent, and the matching part of your design document.
- **What CamelBee knows itself,** in yellow: the agent left this route out, no route was named for this part of the
  design, the route has not run yet, or no error was recorded in it yet. Turn tracing on and use the application, and
  these change while you look.

Click **Looks good** or **Not OK…** and say what is wrong. With **Save and tell the agent** it can start on it right away.
The agent can read what you decided, but it cannot mark anything itself.

- The agent quotes the design. Look in the document itself when it matters: a quote can be wrong or incomplete.
- "Has run" and "error" come from the recorded messages. They tell what happened, not that it was right.
- The review is gone when the application restarts, because the code may be different then. Ask the agent to start it
  again: each step shows what you said before, as long as you were not signed out in the meantime.
- Everybody with the login of the UI sees the same review and can change its marks.

### Chat

Click **Chat** in the bar to talk with your agent next to any page. Tell the agent once in its own window:
"listen to CamelBee". While it listens, the dot in the panel is green, and it answers by itself.

- It knows what you have open, so you can ask "why is this one slow?". The panel shows what "this one" is.
- The conversation stays when you reload the page. It is gone when you close the browser tab or your login ends.

### Listening All the Time

With Claude Code you do not have to say "listen to CamelBee". Two hooks start a small script that waits in the
background and wakes Claude Code when somebody writes in the chat. Waiting uses no tokens, and it goes on until you
close Claude Code.

A project from the CamelBee generator or archetype has the script and the hooks; type `/cb-connect` in Claude Code there. For
any other project, copy the files as described in
[Debugging with an AI Agent](../README.md#debugging-with-an-ai-agent). The script needs `sh` and `curl`.

Without a token the script does nothing, so the files can be in a project that is shared. The application does not have to
run yet: the script keeps trying.

Everybody with the login of the UI can start your agent this way. Use it only where you trust them all.

### Voice

- **Speak:** click the microphone in the chat and talk. Your words appear in the text box, where you can correct
  them before you send. The microphone goes off when you click it again, type, send, close the chat or go to another
  browser tab.
- **Read answers aloud:** tick this in the chat. New answers are read, without the code. **Stop reading** ends it.
- **Keep listening:** tick this in the chat for a conversation without clicking. What you say is sent after 3 seconds
  of silence; **Don't send** stops it. The microphone waits while an answer is read and while you type. It goes off
  when you untick it, close the chat or reload the page, and after 10 minutes without a word. In another browser tab
  it is silent. Everything that is heard goes to your agent, so also what others near you say.
- **Language:** it is the one of your browser. Choose another under **Settings**, "voice language".
- **Voice:** choose under **Settings**, "voice that reads answers", and click **Try it**. The list has the voices of your
  computer and of your browser, so it differs per computer and browser. Online voices send the answer to their maker.

Both are part of the browser, so CamelBee never gets the sound. **Most browsers send your voice to their maker**, such as
Google, Microsoft or Apple, to turn it into text. Do not say anything they may not hear. For reading aloud, CamelBee
uses a voice of your own computer when it has one for your language, unless you choose another; otherwise the browser
chooses, and may send the text to its maker too.

The microphone works on `https` and on `localhost`, in Chrome, Edge and Safari. It is not shown elsewhere. To remove
both for everybody, set `camelbee.voice-enabled = false`.

### The Code Button

With `camelbee.code-enabled = true` every box of the diagram has a `</>` button. Click it, or anywhere on the box, to open a panel with:

- **Route:** the route as Camel loaded it. For a backend, choose which of the routes that call it.
- **Settings:** the settings the route uses, with their values. Sensitive values are masked.
- **Java class** and **Ask the agent:** these send a question to the agent, and the answer appears in
  the panel. They are grey until an agent has been active. It answers by itself while it is listening.

**When something fails,** ask the agent "show me the code that fails and how to fix it". It opens the source with the
failing lines in red. When it has a suggestion, **Suggested change** shows what goes and what comes. CamelBee works
out that difference from both versions, so you see every line that changes, also one the agent did not mention.

**Ask to make this change** sends that request to your agent. CamelBee itself never changes a file: the agent does
that in your project, after you agreed in its own window. Run your tests afterwards.

---

## Metrics Page

The Metrics page allows you to monitor your Camel microservice's performance and health in real time. It has two views: **Topology** and **Charts**, which you can toggle using the buttons in the top-right corner.

### Metrics Topology

The topology view shows the same route graph as the Debugger page, but overlaid with exchange count metrics. This lets you visualize traffic flow across your routes.

### Metrics Detail Modal

Click **show all metrics** to open a modal displaying all available metrics from your application's metrics endpoint.

![All Metrics](../images/metrics_all_metrics.png)

- Use the **filter text field** at the top of the modal to search metrics by keyword and quickly find the data you need.

![Filtered Metrics](../images/metrics_filtered_metrics.png)

### Metrics Charts

Switch to the **Charts** view to see real-time charts tracking key performance indicators:

![Metrics Charts](../images/metrics_charts.png)

- **CPU Usage** — System CPU and process CPU usage over time.
- **GC Average Pauses** — Garbage collection pause total over time.
- **JVM Memory Usage** — Heap used vs heap max over time.
- **Threads** — Live, daemon, and peak thread counts over time.

Charts auto-refresh based on the metrics refresh rate configured in Settings.

---

## Settings Page

The Settings page allows you to configure the CamelBee UI to match your application's setup.

![Settings](../images/settings_page.png)

Available settings:

| Setting | Description | Default |
|---------|-------------|---------|
| **Theme** | Switch between Light and Dark mode | Light |
| **Health URL** | Path to the health endpoint | `/health` |
| **Health Refresh Rate** | How often to poll the health endpoint (2–10 seconds) | 5 secs |
| **Metrics URL** | Path to the metrics endpoint | `/metrics` |
| **Metrics History** | Duration of metrics history to retain (300–600 seconds) | 300 secs |
| **Metrics Refresh Rate** | How often to poll the metrics endpoint (2–10 seconds) | 5 secs |
| **Max Characters in a Text Field** | Characters of a body, header block or exception shown in the message panel before it is cut (1000–30000); **Show all** reveals the rest | 10000 |

Settings are persisted in the browser's local storage and applied immediately.

### Health and Metrics URLs per runtime

The defaults match the Spring Boot sample, which maps the endpoints to the server root. **On any
other runtime you have to change them**, or the Health panel and Metrics page stay empty with 404s
in the browser console:

| Runtime | Health URL | Metrics URL |
|---------|------------|-------------|
| Spring Boot | `/health` | `/metrics` |
| Quarkus (incl. Camel K) | `/q/health` | `/q/metrics` |
| Standalone | `/observe/health` | `/observe/metrics` |

The Metrics page reads the **Prometheus exposition format**, so on Spring Boot point it at the
`prometheus` endpoint (the sample maps it to `/metrics`), not `/actuator/metrics`, which returns
JSON. The endpoint also has to exist: Quarkus needs the
`quarkus-micrometer-registry-prometheus` extension, and standalone needs micrometer on the
classpath.
