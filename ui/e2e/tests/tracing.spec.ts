import { test, expect, type Locator, type Page } from '@playwright/test';
import { openDebugger, startTracing, triggerPipeline, clickEdge, CAMELBEE_API } from '../fixtures';
import { APP_URL } from '../playwright.config';

const DLQ_EDGE = 'edge-route-deadLetterRoute-producer-mock_dlq-dlqEndpoint';
const FLAKY_EDGE = 'edge-route-invokeFlakyRoute-route-flakyTargetRoute-flakyEndpoint';
const ENRICH_EDGE = 'edge-route-invokeEnrichRoute-producer-mock_enrich-enrichEndpoint';

/**
 * Live message tracing, end to end: a real request goes through the running sample and the assertions
 * are made on what the shipped UI renders.
 *
 * Tracing is always started from the toolbar rather than over the API, because the UI only polls for
 * messages while its own toggle is on - flipping the server-side tracer alone leaves the graph empty.
 *
 * The sample's timer route is silenced for the whole run (see playwright.config.ts), so the only
 * traffic is what a test sends itself. Without that, background exchanges land mid-assertion and the
 * interaction counts below drift.
 */
test.describe('message tracing', () => {
  /** Generous: a trigger has to complete, then be picked up by the UI's 2s poll. */
  const ARRIVAL = { timeout: 20_000 };

  test.beforeEach(async ({ page, request }) => {
    await openDebugger(page);
    await startTracing(page);
    await triggerPipeline(request);
  });

  test('shows the request and response of a traced hop', async ({ page }) => {
    await clickEdge(page, ENRICH_EDGE);

    // the enrich route sets the body before sending, so it appears as both request and response
    await expect(page.getByText('enrichedData')).toHaveCount(2, ARRIVAL);
    await expect(page.getByRole('heading', { name: 'Request' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Response' })).toBeVisible();
  });

  /**
   * The single most valuable spec here. The dead-letter channel redelivers the failing send twice
   * before it succeeds, so this one edge carries three separate interactions for one exchange.
   * Anything that keys interactions by exchange id alone collapses them into one, and the retry
   * history - the reason someone opens this panel at all - is lost.
   */
  test('walks every attempt of a redelivered send', async ({ page }) => {
    await clickEdge(page, FLAKY_EDGE);

    await expect(page.getByText('Messages (3)')).toBeVisible(ARRIVAL);

    // the panel opens on the last interaction: the attempt that finally succeeded
    await expect(page.getByText('3 / 3')).toBeVisible();
    await expect(page.getByText('Success')).toBeVisible();

    // stepping back reaches the failed attempts, each carrying its exception
    await page.getByRole('button', { name: /Prev/ }).click();
    await expect(page.getByText('2 / 3')).toBeVisible();

    await page.getByRole('button', { name: /Prev/ }).click();
    await expect(page.getByText('1 / 3')).toBeVisible();
    await expect(page.getByText('Error')).toBeVisible();
    await expect(page.getByText(/simulated transient failure/)).toBeVisible();

    // and forward again
    await page.getByRole('button', { name: /Next/ }).click();
    await expect(page.getByText('2 / 3')).toBeVisible();
  });

  /**
   * The strongest end-to-end proof of node-id attribution. The pipeline sends to
   * {@code direct:invokeMockA} twice from the same route - once from the multicast, once from the
   * recipientList - so the graph holds two edges between the same pair of nodes. Nothing about the
   * two hops differs except the node that performed them; without a node id on the traced messages
   * the UI cannot tell them apart and both sets of messages pile onto whichever edge it scans first,
   * leaving the other looking as though it never ran.
   */
  test('gives the multicast and recipientList hops their own messages', async ({ page }) => {
    const bothEdges = page.locator(
      '[data-testid^="rf__edge-edge-route-musicianProcessorRoute-route-invokeMockARoute-"]',
    );
    await expect(bothEdges).toHaveCount(2);

    const edgeIds = await bothEdges.evaluateAll((els) =>
      els.map((el) => el.getAttribute('data-id')!),
    );

    for (const edgeId of edgeIds) {
      await clickEdge(page, edgeId);
      // one request produces exactly one hop down each of the two paths
      await expect(page.getByText('Messages (1)')).toBeVisible(ARRIVAL);
      await page.getByRole('button', { name: 'Close message panel' }).click();
    }
  });

  /**
   * A dynamicRouter picks its targets per exchange, so it contributes no static edge and its hops
   * can only be drawn from traced traffic. Two things have to be right for that to be useful.
   *
   * The arrow has to start at the route that owns the router. The tracer reports the caller of a
   * dynamicRouter continuation as the previously called route, so trusting it drew this hop from
   * invokeMockCRoute - making it look as though invokeMockCRoute calls mock:E, which it does not.
   *
   * And the edge still has to carry its messages. It is sourced around the tracer's routeId, so it
   * can no longer be matched by route; it is matched by the node id of the router instead.
   *
   * This is also the sole remaining coverage of "the static topology never predicted this edge, it
   * had to be synthesized from traffic" - a former separate spec asserted that via the toolbar's "N
   * dynamic hops" badge, which was removed as user-facing noise (it couldn't distinguish an EIP
   * that's inherently unpredictable, like this one, from an actual tracer bug); the dynamic edge
   * still gets synthesized and traced correctly, which is what this spec verifies directly.
   */
  test('draws a dynamicRouter hop from the route that owns it, with its messages', async ({ page }) => {
    const dynamicEdge = page.locator(
      '[data-testid^="rf__edge-edge-route-musicianProcessorRoute-producer-mock___E"]',
    );
    await expect(dynamicEdge).toHaveCount(1, ARRIVAL);

    // and nothing is drawn from the route that merely ran just before it
    await expect(
      page.locator('[data-testid^="rf__edge-edge-route-invokeMockCRoute-producer-mock___E"]'),
    ).toHaveCount(0);

    const edgeId = await dynamicEdge.getAttribute('data-id');
    await clickEdge(page, edgeId!);

    // one request produces exactly one hop to mock:E - not the router's other hops as well
    await expect(page.getByText('Messages (1)')).toBeVisible(ARRIVAL);
    await expect(page.getByText('invokedMockCBody').first()).toBeVisible();
  });

  /**
   * Camel emits no event for a poll, so these two edges could never carry a message: the graph drew
   * them and they stayed permanently blank, indistinguishable from a hop that was broken. They are
   * now reconstructed from the node itself.
   */
  test('shows messages on the poll and pollEnrich edges', async ({ page }) => {
    const pollEdges = page.locator(
      '[data-testid^="rf__edge-"][data-id*="producer-seda_southbound"][data-id*="poll"]',
    );
    await expect(pollEdges).toHaveCount(2, ARRIVAL);

    const edgeIds = await pollEdges.evaluateAll((els) => els.map((el) => el.getAttribute('data-id')!));

    for (const edgeId of edgeIds) {
      await clickEdge(page, edgeId);
      // one request produces exactly one poll down each path
      await expect(page.getByText('Messages (1)')).toBeVisible(ARRIVAL);
      await expect(page.getByRole('heading', { name: 'Request' })).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Response' })).toBeVisible();
      await page.getByRole('button', { name: 'Close message panel' }).click();
    }
  });

  test('the message panel can be dragged wider, and the size persists', async ({ page }) => {
    await clickEdge(page, ENRICH_EDGE);

    const panel = page.getByTestId('message-panel');
    await expect(panel).toBeVisible();
    const before = (await panel.boundingBox())!.width;

    const grip = (await page.getByTestId('message-panel-resize-handle').boundingBox())!;
    await page.mouse.move(grip.x + grip.width / 2, grip.y + grip.height / 2);
    await page.mouse.down();
    await page.mouse.move(grip.x - 160, grip.y + grip.height / 2, { steps: 10 });
    await page.mouse.up();

    const after = (await panel.boundingBox())!.width;
    expect(after).toBeGreaterThan(before + 80);

    // width is a stored setting, so reselecting the edge keeps it
    await page.getByLabel('Close message panel').click();
    await clickEdge(page, ENRICH_EDGE);
    expect((await panel.boundingBox())!.width).toBeCloseTo(after, 0);
  });

  test('a maximized panel covers the diagram, and gets its old size back', async ({ page }) => {
    await clickEdge(page, ENRICH_EDGE);
    const messages = page.getByTestId('message-panel');
    const before = (await messages.boundingBox())!;
    const window = page.viewportSize()!;

    await messages.getByLabel('Maximize messages').click();
    const large = (await messages.boundingBox())!;
    expect(large.x).toBeCloseTo(0, 0);
    expect(large.width).toBeCloseTo(window.width, 0);
    // the toolbar above it and the timeline below it stay in reach
    await page.getByRole('button', { name: 'Waterfall' }).click({ trial: true });
    expect(large.y + large.height).toBeLessThan(window.height - 10);

    await messages.getByLabel('Restore messages').click();
    expect(await messages.boundingBox()).toEqual(before);
  });

  test('a click in a maximized waterfall shows the messages next to it', async ({ page }) => {
    await page.getByRole('button', { name: 'Waterfall' }).click();
    const waterfall = page.getByTestId('waterfall-panel');
    const before = (await waterfall.boundingBox())!.height;
    await waterfall.getByLabel('Maximize waterfall').click();
    expect((await waterfall.boundingBox())!.height).toBeGreaterThan(before + 100);

    await waterfall.locator('[data-testid^="waterfall-row"]').nth(1).click();
    await expect(page.getByTestId('message-panel')).toBeVisible();
    expect((await waterfall.boundingBox())!.height).toBeCloseTo(before, 0);
  });

  test('the capture filter records only the matching flow, server side', async ({ page, request }) => {
    // restart tracing with a filter that only one of two requests can match
    await page.getByRole('button', { name: 'Stop Tracing' }).click();
    await page.getByLabel('Only trace messages containing').fill('Coltrane');
    // the helper waits for the button to flip, which only happens once the clear-then-activate
    // chain has completed - posting before that would race the DELETE and lose the traffic
    await startTracing(page);

    await request.post(`${APP_URL}/api/musicians`, {
      headers: { 'Content-Type': 'application/json' },
      data: { name: 'Coltrane', instrument: 'Sax' },
    });
    await request.post(`${APP_URL}/api/musicians`, {
      headers: { 'Content-Type': 'application/json' },
      data: { name: 'Monk', instrument: 'Piano' },
    });

    // asserted against the API, not the rendered rows - the point is what the SERVER kept
    await expect
      .poll(async () => {
        const res = await request.get(`${CAMELBEE_API}/messages?index=0&addVersion=-1&resetVersion=-1`);
        const body = await res.json();
        return body.messages.length;
      }, { timeout: 20_000 })
      .toBeGreaterThan(0);

    const res = await request.get(`${CAMELBEE_API}/messages?index=0&addVersion=-1&resetVersion=-1`);
    const all = JSON.stringify((await res.json()).messages);

    expect(all).toContain('Coltrane');
    // Monk's request was never recorded at all, not merely hidden
    expect(all).not.toContain('Monk');

    // The subtle half of the feature: matching is per FLOW, not per message. The branches this
    // request spawns get their own exchange ids and transformed bodies that never repeat 'Coltrane',
    // so a per-message filter would keep the entry point and silently drop everything it fanned out
    // to - half a flow, which is worse than none.
    const messages = (await (await request.get(
      `${CAMELBEE_API}/messages?index=0&addVersion=-1&resetVersion=-1`)).json()).messages;

    const exchangeIds = new Set(messages.map((m: { exchangeId: string }) => m.exchangeId));
    expect(exchangeIds.size).toBeGreaterThan(1);

    const endpoints = new Set(messages.map((m: { endpoint: string | null }) => m.endpoint));
    // wireTap and multicast branches, none of which carry the matched text
    expect(endpoints).toContain('direct://invokeWireTap');
    expect(endpoints).toContain('direct://invokeMockA');
  });

  test('never lets a masked header value reach the browser', async ({ page, request }) => {
    // Masking is unit tested per core, but this is the property that actually matters: a secret must
    // not survive route -> tracer -> REST API -> UI. Asserted end to end because every one of those
    // hops is a chance to leak it, and redaction that is merely usually applied invites trust.
    const HEADER_SECRET = 'super-secret-token-value';
    const BODY_SECRET = 'super-secret-body-value';

    await page.getByRole('button', { name: 'Stop Tracing' }).click();
    await page.getByLabel('Only trace messages containing').fill('');
    await startTracing(page);

    await request.post(`${APP_URL}/api/musicians`, {
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${HEADER_SECRET}` },
      // both halves in one request: header masking is exact because the key is known, body masking is
      // best-effort pattern matching and is the half more likely to regress
      data: { name: 'Coltrane', instrument: 'Sax', password: BODY_SECRET },
    });

    await expect
      .poll(async () => {
        const res = await request.get(`${CAMELBEE_API}/messages?index=0&addVersion=-1&resetVersion=-1`);
        return (await res.json()).messages.length;
      }, { timeout: 20_000 })
      .toBeGreaterThan(0);

    const payload = await (await request.get(
      `${CAMELBEE_API}/messages?index=0&addVersion=-1&resetVersion=-1`)).json();
    const messages: { messageBody: string | null; headers: string | null }[] = payload.messages;

    // Asserted on the parsed fields, not on JSON.stringify of the list - stringifying escapes the
    // quotes inside messageBody and the substring stops matching for the wrong reason.
    const bodies = messages.map((m) => m.messageBody ?? '').join('\n');
    const headers = messages.map((m) => m.headers ?? '').join('\n');

    // Positive assertions, not just absence: each is recorded with its value replaced. Checking only
    // that the secret is missing would also pass if it never reached the tracer at all, which would
    // prove nothing about masking.
    expect(headers).toContain('Authorization:***');
    expect(bodies).toContain('"password":"***"');

    const served = JSON.stringify(messages);
    expect(served).not.toContain(HEADER_SECRET);
    expect(served).not.toContain(BODY_SECRET);

    // and nothing in the rendered page carries either of them
    const rendered = await page.content();
    expect(rendered).not.toContain(HEADER_SECRET);
    expect(rendered).not.toContain(BODY_SECRET);
  });

  test('closes the message panel', async ({ page }) => {
    await clickEdge(page, ENRICH_EDGE);
    await expect(page.getByText(/^Messages \(/)).toBeVisible(ARRIVAL);

    await page.getByRole('button', { name: 'Close message panel' }).click();
    await expect(page.getByText(/^Messages \(/)).toHaveCount(0);
  });

  test('stops and restarts tracing from the toolbar', async ({ page, request }) => {
    await page.getByRole('button', { name: 'Stop Tracing' }).click();
    await expect(page.getByRole('button', { name: 'Start Tracing' })).toBeVisible();

    // restarting a session clears the previous one server-side
    await page.getByRole('button', { name: 'Start Tracing' }).click();
    await expect(page.getByRole('button', { name: 'Stop Tracing' })).toBeVisible();

    await expect(async () => {
      const payload = await (await request.get(`${CAMELBEE_API}/messages?index=0`)).json();
      expect(payload.info.count).toBe(0);
    }).toPass({ timeout: 10_000 });

    // and new traffic is picked up and rendered without a reload
    await triggerPipeline(request);
    await clickEdge(page, ENRICH_EDGE);
    await expect(page.getByText('enrichedData')).toHaveCount(2, ARRIVAL);
  });

  test('clears traced messages from the toolbar', async ({ page, request }) => {
    await page.getByRole('button', { name: 'Clear' }).click();

    await expect(async () => {
      const payload = await (await request.get(`${CAMELBEE_API}/messages?index=0`)).json();
      expect(payload.info.count).toBe(0);
    }).toPass({ timeout: 10_000 });
  });
});

/**
 * The waterfall renders bars from `timeTaken`, which only ExchangeSentEvent carries, and groups
 * exchanges into one flow using `parentExchangeId`. Both are produced by the running sample rather
 * than by a fixture, so this is the only place either is exercised against real traced data.
 */
test.describe('waterfall', () => {
  const ARRIVAL = { timeout: 20_000 };

  test.beforeEach(async ({ page, request }) => {
    await openDebugger(page);
    await startTracing(page);
    await triggerPipeline(request);
  });

  test('shows timed hops for real traffic', async ({ page }) => {
    await page.getByRole('button', { name: 'Waterfall', exact: true }).click();

    const panel = page.getByTestId('waterfall-panel');
    await expect(panel).toBeVisible();

    // at least one flow, with at least one measured bar
    await expect(panel.getByTestId('waterfall-bar').first()).toBeVisible(ARRIVAL);
    await expect(panel.getByText(/\d+ hops? · \d+ms/).first()).toBeVisible();
  });

  test('renders one request as ONE flow, with its branches nested underneath', async ({ page }) => {
    /*
     The regression guard for exchange parentage. Every branch of this pipeline - wireTap, multicast,
     enrich, recipientList - gets a fresh exchange id, and an earlier implementation chained them to
     each other instead of to the request, which produced a cycle and split one request into a dozen
     unrelated flows here. Nothing in the UI would have complained; it just looked wrong.
    */
    await page.getByRole('button', { name: 'Waterfall', exact: true }).click();

    const panel = page.getByTestId('waterfall-panel');
    await expect(panel.getByTestId('waterfall-bar').first()).toBeVisible(ARRIVAL);

    // the sample's http hop calls the application back, so /api/health is a genuinely separate
    // request and a second flow is expected - but not a dozen
    const flowHeaders = panel.getByRole('button', { expanded: true }).or(
      panel.getByRole('button', { expanded: false }));
    expect(await flowHeaders.count()).toBeLessThanOrEqual(2);

    // and the big flow really is the whole pipeline rather than a fragment of it
    await expect(panel.getByText(/\d\d+ hops · \d+ms/)).toBeVisible();

    // branch endpoints appear as rows inside it, which only happens when they were grouped in
    // exact: 'direct://invokeEnrich' is also a prefix of 'direct://invokeEnrichDynamic'
    await expect(panel.getByText('direct://invokeWireTap', { exact: true })).toBeVisible();
    await expect(panel.getByText('direct://invokeEnrich', { exact: true })).toBeVisible();
  });

  /**
   * Regression guard for two real ordering bugs, both in `waterfall.ts`'s buildSpansForExchange /
   * buildFlows, both only visible on real traced data because they need genuine same-millisecond
   * ties (or, for the first, a Windows-only clock jump) that fixture data has to engineer by hand:
   *
   * 1. direct:invokeMockC/mock:C is visited twice on the SAME exchange - once by the pipeline's
   *    routingSlip (immediately followed by its own direct:invokeMockD/mock:D stop), once later by
   *    the dynamicRouter. Pairs used to be grouped by endpoint URI before the final time sort, so a
   *    second visit to an endpoint landed adjacent to the first instead of at its true position.
   * 2. Every nested pair on one exchange (direct:invokeHttp wrapping the http health call,
   *    direct:invokeMockA/B/C/D each wrapping their own mock:), the child's SENT always arrives, and
   *    always closes, before the parent's own SENT - so a naive tiebreak (or a secondary sort key
   *    that compares `end`) resolves every start-tie in the child's favour, rendering it above its
   *    own parent.
   *
   * This drives the real sample end to end, so it exercises real server timestamps, not fixture
   * data engineered to tie - ties are exactly what these bugs need to surface, and running against
   * the real thing is the only way to know they still tie in practice.
   */
  test('keeps every hop in true causal order, including revisited and nested endpoints', async ({ page }) => {
    await page.getByRole('button', { name: 'Waterfall', exact: true }).click();

    const panel = page.getByTestId('waterfall-panel');
    await expect(panel.getByTestId('waterfall-bar').first()).toBeVisible(ARRIVAL);

    const rowTexts = await panel.locator('[data-testid^="waterfall-row"]').allTextContents();
    // Row text is the endpoint immediately followed by its duration ("0ms", "12ms", or "—" while
    // pending), with no separator - so a plain substring search would wrongly count
    // 'mock://enrich' rows as matches for 'mock://enrichDynamic' too, since one endpoint name is a
    // literal prefix of the other. Anchoring the match to the start of the row, and requiring what
    // follows it to be the start of a duration, rules that out.
    const indicesOf = (endpoint: string) =>
      rowTexts.reduce<number[]>((acc, text, i) => {
        if (!text.startsWith(endpoint)) return acc;
        return /^(\d|—)/.test(text.slice(endpoint.length)) ? [...acc, i] : acc;
      }, []);
    // The health hop's endpoint carries the sample's own (randomly assigned) port, so match it by
    // a unique, stable fragment instead of the full URL - no other row's endpoint contains this.
    const rowsContaining = (fragment: string) =>
      rowTexts.reduce<number[]>((acc, text, i) => (text.includes(fragment) ? [...acc, i] : acc), []);

    // Every direct:invokeX -> child pair in the pipeline that nests on one exchange (the wrapping
    // producer's own SENT cannot fire until its child's SENT already has). Each must render its
    // parent strictly before the matching child, occurrence for occurrence, in visit order.
    const nestedPairs: [string, string][] = [
      ['direct://invokeMockA', 'mock://A'],
      ['direct://invokeMockB', 'mock://B'],
      ['direct://invokeMockC', 'mock://C'],
      ['direct://invokeMockD', 'mock://D'],
      ['direct://invokeEnrich', 'mock://enrich'],
      ['direct://invokeEnrichDynamic', 'mock://enrichDynamic'],
      ['direct://invokeFile', 'file://outputdir'],
    ];

    const assertParentBeforeEachChild = (
      parent: string,
      parentRows: number[],
      childRows: number[],
    ) => {
      expect(parentRows.length, `no rows for ${parent}`).toBeGreaterThan(0);
      expect(childRows, `${parent} and its child should have the same visit count`).toHaveLength(
        parentRows.length,
      );

      // visits happen strictly in sequence (the pipeline never opens a second visit before the
      // first has fully closed), so pairing by position is exactly pairing by occurrence
      parentRows.forEach((parentRow, i) => {
        expect(parentRow, `${parent} #${i + 1} should render before its own child`).toBeLessThan(
          childRows[i]!,
        );
      });
    };

    for (const [parent, child] of nestedPairs) {
      assertParentBeforeEachChild(parent, indicesOf(parent), indicesOf(child));
    }

    // The health hop's own port varies per run, so it is matched by a stable URL fragment rather
    // than the anchored endpoint-name matcher above.
    assertParentBeforeEachChild(
      'direct://invokeHttp?block=true',
      indicesOf('direct://invokeHttp?block=true'),
      rowsContaining('/api/health'),
    );

    // The routingSlip visits direct:invokeMockC then direct:invokeMockD as its two stops, in that
    // order, before the dynamicRouter revisits direct:invokeMockC later - so invokeMockD's ONE
    // routingSlip visit must sit strictly between the two invokeMockC visits, not after both of
    // them (which is what endpoint-grouping used to produce).
    const invokeMockC = indicesOf('direct://invokeMockC');
    const invokeMockD = indicesOf('direct://invokeMockD');
    expect(invokeMockC).toHaveLength(2);
    expect(invokeMockD[0]).toBeGreaterThan(invokeMockC[0]);
    expect(invokeMockD[0]).toBeLessThan(invokeMockC[1]);
  });

  test('can be dragged taller, and the size survives closing and reopening', async ({ page }) => {
    const toggle = page.getByRole('button', { name: 'Waterfall', exact: true });
    await toggle.click();

    const panel = page.getByTestId('waterfall-panel');
    const before = (await panel.boundingBox())!.height;

    const handle = page.getByTestId('waterfall-resize-handle');
    const grip = (await handle.boundingBox())!;
    await page.mouse.move(grip.x + grip.width / 2, grip.y + grip.height / 2);
    await page.mouse.down();
    await page.mouse.move(grip.x + grip.width / 2, grip.y - 120, { steps: 10 });
    await page.mouse.up();

    const after = (await panel.boundingBox())!.height;
    expect(after).toBeGreaterThan(before + 50);

    // the height is a stored setting, not component state, so it comes back
    await page.getByLabel('Close waterfall').click();
    await toggle.click();
    expect((await panel.boundingBox())!.height).toBeCloseTo(after, 0);
  });

  test('links both ways with the topology graph', async ({ page }) => {
    // topology -> waterfall: selecting the edge on the graph highlights its bars
    await clickEdge(page, ENRICH_EDGE);
    await page.getByRole('button', { name: 'Waterfall', exact: true }).click();

    const highlighted = page.getByTestId('waterfall-row-selected');
    await expect(highlighted.first()).toBeVisible(ARRIVAL);

    // waterfall -> topology: clicking the highlighted bar again clears the selection everywhere,
    // which also closes the message panel the graph selection had opened
    await highlighted.first().click();
    await expect(page.getByTestId('message-panel')).toBeHidden();
    await expect(page.getByTestId('waterfall-row-selected')).toHaveCount(0);

    // and clicking a bar selects that edge, reopening the message panel for it
    await page.getByTestId('waterfall-row').first().click();
    await expect(page.getByTestId('message-panel')).toBeVisible();
  });

  test('scrolls a selected hop into view when it is below the fold', async ({ page }) => {
    await page.getByRole('button', { name: 'Waterfall', exact: true }).click();
    const scrollArea = page.getByTestId('waterfall-panel').locator('div.overflow-y-auto');
    await expect(page.getByTestId('waterfall-row').first()).toBeVisible(ARRIVAL);

    // the main flow has ~49 hops in a 256px panel, so a late hop is well below the fold
    expect(await scrollArea.evaluate((el) => el.scrollTop)).toBe(0);

    await clickEdge(page, DLQ_EDGE);

    const highlighted = page.getByTestId('waterfall-row-selected').first();
    await expect(highlighted).toBeVisible();
    expect(await scrollArea.evaluate((el) => el.scrollTop)).toBeGreaterThan(0);
  });

  /**
   * Bar GEOMETRY, as opposed to row order.
   *
   * `Span.start` is not measured, it is computed as `SENT.timeStamp - timeTaken`, and both of those
   * are already rounded to the millisecond from separate clock reads - so it carries up to 2ms of
   * error and can put a bar visibly to the left of the caller still waiting on it. `nestBars` and
   * the flow bounds in `waterfall.ts` correct that.
   *
   * Unit tests cover the arithmetic by engineering the tie by hand. This is here because the
   * condition itself - genuine same-millisecond rounding across nested sub-millisecond `direct:`
   * hops - is a property of a real running Camel context, not of a fixture. The sample's
   * `direct:invokeX` -> `mock:X` pairs are exactly that shape, and the http hop to /api/health gives
   * the flow enough real duration to have a scale to be wrong against.
   *
   * The assertions are invariants, so they hold whether or not any given run happens to produce an
   * inversion. That is the point: they cannot be satisfied by luck the way an equality could.
   */
  test.describe('bar geometry', () => {
    /**
     * Every direct:invokeX -> child pair in the pipeline that nests on ONE exchange, where the
     * wrapping producer's SENT cannot fire until its child's has. Across exchanges a branch
     * outliving its parent is real rather than rounding, so those are deliberately not here.
     */
    const NESTED_PAIRS: [string, string][] = [
      ['direct://invokeMockA', 'mock://A'],
      ['direct://invokeMockB', 'mock://B'],
      ['direct://invokeMockC', 'mock://C'],
      ['direct://invokeMockD', 'mock://D'],
      ['direct://invokeEnrich', 'mock://enrich'],
      ['direct://invokeEnrichDynamic', 'mock://enrichDynamic'],
      ['direct://invokeFile', 'file://outputdir'],
    ];

    /**
     * Endpoint, caller endpoint and rendered bar percentages for every row, in row order.
     *
     * Read off the row's `title`, which SpanRow builds as endpoint / 'route: X' / duration, one per
     * line - so the endpoint is exact rather than a prefix match against the visible text.
     */
    function readRows(scope: Locator) {
      return scope.locator('[data-testid^="waterfall-row"]').evaluateAll((els) =>
        els.map((el) => {
          const bar = el.querySelector('[data-testid="waterfall-bar"]') as HTMLElement | null;
          const style = bar?.getAttribute('style') ?? '';
          const pct = (prop: string) =>
            Number(new RegExp(`${prop}:\\s*([\\d.]+)%`).exec(style)?.[1] ?? NaN);
          const lines = (el.getAttribute('title') ?? '').split('\n');
          return {
            endpoint: lines[0] ?? '',
            // the caller the tracer recorded, which is what nestBars clamps against
            callerEndpoint: lines.find((l) => l.startsWith('route: '))?.slice(7) ?? null,
            left: pct('left'),
            width: pct('width'),
          };
        }),
      );
    }

    /** Every row in the panel, across all expanded flows. */
    const rows = (page: Page) => readRows(page.getByTestId('waterfall-panel'));

    test.beforeEach(async ({ page }) => {
      await page.getByRole('button', { name: 'Waterfall', exact: true }).click();
      await expect(
        page.getByTestId('waterfall-panel').getByTestId('waterfall-bar').first(),
      ).toBeVisible(ARRIVAL);
    });

    /**
     * The regression guard for the fix. A bar pulled forward to its caller reaches further right,
     * and if it was already the last thing to finish it ends past the flow's measured end; fitting
     * it back into the track moved it LEFT again, reinstating the inversion. Bounding the flow by
     * the drawn extent is what stops that, and this is the invariant it exists to protect.
     *
     * Only the pairs that nest on ONE exchange are checked - the same set the causal-order spec
     * uses. Across exchanges a branch outliving its parent is real, not rounding, and clamping
     * there would be wrong.
     */
    test('never draws a nested hop to the left of the hop that called it', async ({ page }) => {
      const all = await rows(page);

      // matched on the title's first line, which is the endpoint alone - so 'direct://invokeEnrich'
      // cannot also match 'direct://invokeEnrichDynamic', of which it is a literal prefix
      const barsOf = (endpoint: string) => all.filter((r) => r.endpoint === endpoint);

      let checked = 0;
      for (const [parent, child] of NESTED_PAIRS) {
        const parents = barsOf(parent);
        const children = barsOf(child);
        expect(parents.length, `no rows for ${parent}`).toBeGreaterThan(0);
        expect(children, `${parent} and its child should have the same visit count`).toHaveLength(
          parents.length,
        );

        parents.forEach((p, i) => {
          expect(
            children[i]!.left,
            `${child} #${i + 1} starts left of ${parent}, which was waiting on it`,
          ).toBeGreaterThanOrEqual(p.left);
          checked++;
        });
      }

      // the loop above is only meaningful if it actually ran
      expect(checked).toBeGreaterThan(6);
    });

    /**
     * A 0ms hop that is the last thing to happen used to render past the end of its own row - a dot
     * floating in the margin. Every bar has to fit the track it is drawn in.
     */
    test('keeps every bar inside its own track', async ({ page }) => {
      const all = await rows(page);
      expect(all.length).toBeGreaterThan(10);

      for (const row of all) {
        expect(Number.isFinite(row.left), `no left on ${row.endpoint}`).toBe(true);
        expect(row.left, row.endpoint).toBeGreaterThanOrEqual(0);
        // a hair over 100 to absorb float error on the percentage arithmetic, not real overflow
        expect(row.left + row.width, row.endpoint).toBeLessThanOrEqual(100.001);
      }
    });

    /**
     * A flow is laid out against its own span, so something in it must start at the left edge.
     * When the flow was bounded by the measured starts instead of the drawn ones, a single bar
     * rounding behind its caller stretched the flow past the earliest bar and inset every one of
     * them - a leading dead zone, with the header reporting a millisecond no hop accounted for.
     */
    /**
     * Asserted per flow, not over the panel. Each flow is laid out against its OWN span, so a dead
     * zone in one is invisible in a panel-wide minimum as soon as a second flow has a bar at 0 -
     * and this sample renders two.
     */
    test('starts each flow at its own left edge, with no dead zone', async ({ page }) => {
      const flows = page.getByTestId('waterfall-flow');
      const count = await flows.count();
      expect(count).toBeGreaterThan(0);

      let checkedFlows = 0;
      for (let i = 0; i < count; i++) {
        const flowRows = await readRows(flows.nth(i));
        // a collapsed flow draws no rows; nothing to assert about its layout
        if (flowRows.length === 0) continue;

        expect(
          Math.min(...flowRows.map((r) => r.left)),
          `flow ${i} has no bar at its own left edge`,
        ).toBe(0);
        checkedFlows++;
      }

      expect(checkedFlows).toBeGreaterThan(0);
    });

    /**
     * The relation the whole clamp rests on, checked against live data.
     *
     * nestBars resolves a span's caller by looking up its `routeId` among the endpoints of earlier
     * spans - which only works because the Java tracer stamps `routeId` with the CALLER'S ENDPOINT
     * URI (ExchangeSendingEventTracer sets CURRENT_ROUTE_NAME to the endpoint it is sending to, and
     * the next SENDING on that exchange reads it back). If that ever became a route id instead, the
     * lookup would silently find nothing, nestBars would degrade to a no-op, and every other test
     * here would still pass - the inversion only shows up when the rounding happens to go the wrong
     * way. So assert the relation itself resolves, on real traced traffic.
     */
    test('records each nested hop\'s caller as the endpoint that called it', async ({ page }) => {
      const all = await rows(page);
      const endpoints = new Set(all.map((r) => r.endpoint));

      for (const [parent, child] of NESTED_PAIRS) {
        for (const row of all.filter((r) => r.endpoint === child)) {
          expect(row.callerEndpoint, `${child} should record ${parent} as its caller`).toBe(parent);
        }
      }

      // and those callers are really present as spans, which is what makes the lookup resolve
      for (const [parent] of NESTED_PAIRS) {
        expect(endpoints, `${parent} is not among the traced spans`).toContain(parent);
      }
    });
  });

  test('closes from its own button and from the toolbar toggle', async ({ page }) => {
    // exact: the panel's own close button is labelled 'Close waterfall' and would also match
    const toggle = page.getByRole('button', { name: 'Waterfall', exact: true });

    await toggle.click();
    await expect(page.getByTestId('waterfall-panel')).toBeVisible();

    await page.getByLabel('Close waterfall').click();
    await expect(page.getByTestId('waterfall-panel')).toBeHidden();

    await toggle.click();
    await expect(page.getByTestId('waterfall-panel')).toBeVisible();
    await toggle.click();
    await expect(page.getByTestId('waterfall-panel')).toBeHidden();
  });
});
