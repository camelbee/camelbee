import { test, expect, type APIRequestContext, type Page } from '@playwright/test';
import { AUTH_APP_URL, AUTH_PASSWORD, AUTH_UI_URL, AUTH_USERNAME, MCP_TOKEN } from '../playwright.config';
import { node } from '../fixtures';

/**
 * An AI agent and a user at the same screen, against a real application.
 *
 * The agent is played by plain calls to the MCP endpoint, which is what an agent makes. Runs on the
 * instance with a login, because the UI only works together with an agent when there is one.
 */

type Json = Record<string, unknown>;

/** Calls a tool as an agent does, and returns its answer. */
async function agent(request: APIRequestContext, name: string, args: Json = {}): Promise<Json> {
  const response = await request.post(`${AUTH_UI_URL}/camelbee/mcp`, {
    headers: { Authorization: `Bearer ${MCP_TOKEN}` },
    data: { jsonrpc: '2.0', id: 1, method: 'tools/call', params: { name, arguments: args } },
  });
  expect(response.status()).toBe(200);
  const { result } = (await response.json()) as { result: { isError: boolean; content: { text: string }[] } };
  expect(result.isError, result.content[0]!.text).toBe(false);
  return JSON.parse(result.content[0]!.text) as Json;
}

async function signIn(page: Page) {
  await page.goto('/camelbee/');
  await page.getByLabel('Username').fill(AUTH_USERNAME);
  await page.getByLabel('Password').fill(AUTH_PASSWORD);
  await page.getByRole('button', { name: /sign in/i }).click();
  await expect(page.locator('.react-flow__node').first()).toBeVisible({ timeout: 30_000 });
  await expect(page.getByTestId('agent-status')).toBeVisible();
}

/** Records one musician going through all routes, started by the agent and not by the user. */
async function recordAFlow(request: APIRequestContext): Promise<Json> {
  await agent(request, 'clear_messages');
  await agent(request, 'set_tracing', { on: true });
  const response = await request.post(`${AUTH_APP_URL}/api/musicians`, { data: { name: 'Coltrane', instrument: 'Sax' } });
  expect(response.status()).toBe(200);
  const { flows } = (await agent(request, 'find_flows', { text: 'Coltrane' })) as { flows: Json[] };
  return agent(request, 'get_flow', { exchangeId: flows[flows.length - 1]!.exchangeId });
}

test.describe('working together with an AI agent', () => {
  test.afterEach(async ({ request }) => {
    await agent(request, 'set_tracing', { on: false });
    await agent(request, 'clear_messages');
    // a question that is left open would go to the agent of the next test
    const { questions } = (await agent(request, 'get_ui_questions')) as { questions: { id: string }[] };
    for (const { id } of questions) await agent(request, 'answer_ui_question', { questionId: id, text: 'test is over' });
  });

  test('shows that the agent is active, and that it turned tracing on', async ({ page, request }) => {
    await signIn(page);
    await expect(page.getByRole('button', { name: 'Start Tracing' })).toBeVisible();
    await agent(request, 'set_tracing', { on: true });
    await expect(page.getByText('AI agent active')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Stop Tracing' })).toBeVisible();
  });

  test('opens the exact message the agent points at, with its note as plain text', async ({ page, request }) => {
    const flow = await recordAFlow(request);
    const steps = flow.steps as Json[];
    const step = steps.find((s) => s.requestMessageId && String(s.endpoint).startsWith('direct:'))!;

    await signIn(page);
    await agent(request, 'show_in_ui', {
      what: 'message', messageId: step.requestMessageId, note: 'Look at <b>this</b> one',
    });

    await expect(page.getByTestId('message-panel')).toBeVisible();
    await expect(page.getByTestId('message-panel')).toContainText(String(step.exchangeId));
    await expect(page.getByTestId('agent-note')).toContainText('Look at <b>this</b> one');
    await page.getByLabel('Close note').click();
    await expect(page.getByTestId('agent-note')).toBeHidden();
  });

  test('tells the agent what is on the screen, with the numbers the user sees', async ({ page, request }) => {
    const flow = await recordAFlow(request);
    const step = (flow.steps as Json[]).find((s) => s.routeId === 'musicianProcessorRoute')!;
    await signIn(page);
    await agent(request, 'show_in_ui', { what: 'connection', routeId: step.routeId, endpoint: step.endpoint });
    await expect(page.getByTestId('message-panel')).toBeVisible();

    await expect
      .poll(async () => ((await agent(request, 'get_ui_selection')).screen as Json).selected, { timeout: 10_000 })
      .toMatchObject({ type: 'connection', routeId: 'musicianProcessorRoute' });
    const { selected } = (await agent(request, 'get_ui_selection')).screen as { selected: Json };
    expect(JSON.stringify(selected)).not.toContain('Coltrane');

    // both sides calculate this on their own
    const { connections } = (await agent(request, 'get_statistics', { limit: 200 })) as { connections: Json[] };
    const same = connections.find((c) => c.routeId === step.routeId && c.endpoint === step.endpoint)!;
    expect(selected.exchanges).toBe(same.exchanges);
  });

  test('opens a flow in the waterfall, a route in the diagram, and the charts', async ({ page, request }) => {
    const flow = await recordAFlow(request);
    await signIn(page);

    await agent(request, 'show_in_ui', { what: 'flow', exchangeId: flow.exchangeId });
    await expect(page.locator('[data-testid="waterfall-flow"][data-focused="true"]')).toBeVisible();

    await agent(request, 'show_in_ui', { what: 'route', routeId: 'flakyTargetRoute' });
    await expect(page.getByTestId(node('route-flakyTargetRoute')).locator('.ring-violet-500')).toBeVisible();

    await agent(request, 'show_in_ui', { what: 'metrics', note: 'memory is fine' });
    await expect(page).toHaveURL(/\/camelbee\/metrics$/);
    await expect(page.getByTestId('agent-note')).toContainText('memory is fine');

    // the user has seen it, so a reload does not jump there again
    await page.goto('/camelbee/debugger');
    await expect(page.getByTestId('agent-status')).toBeVisible();
    await page.waitForResponse((r) => r.url().endsWith('/ui/link'));
    await expect(page).toHaveURL(/\/debugger$/);
    await expect(page.getByTestId('agent-note')).toBeHidden();
  });

  test('stays where it is when the user switched that off', async ({ page, request }) => {
    await signIn(page);
    await page.getByLabel('Let the agent move my screen').uncheck();
    await agent(request, 'show_in_ui', { what: 'metrics', note: 'look here' });

    // the screen reports itself every few seconds, so this shows that a call came and went
    const seen = page.waitForResponse((r) => r.url().endsWith('/ui/link') && r.request().postDataJSON().lastCommand > 0);
    await seen;
    await expect(page).toHaveURL(/\/debugger$/);
    await expect(page.getByTestId('agent-note')).toBeHidden();
  });

  test('shows the code and settings of a route, and of the routes that call a backend', async ({ page }) => {
    await signIn(page);
    // dispatchEvent: the diagram is zoomed out to fit, so a box can be under the controls or the map
    await page.getByRole('button', { name: 'Show code of timerRoute' }).dispatchEvent('click');
    const panel = page.getByTestId('code-panel');
    await expect(panel).toContainText('timerRoute');
    await expect(panel).toContainText('{{camelbee.sample.timer-period}}');

    await panel.getByRole('tab', { name: 'Settings' }).click();
    await expect(panel).toContainText('camelbee.sample.timer-period');
    await expect(panel).toContainText('86400000');

    await page.getByRole('button', { name: /^Show code of mock:/ }).first().dispatchEvent('click');
    await expect(panel).toContainText('mock:');
    await expect(panel.locator('pre')).toContainText('route');
    await panel.getByLabel('Close code panel').click();
    await expect(panel).toBeHidden();
  });

  test('the agent opens the code panel, with the route, its settings and the Java class', async ({ page, request }) => {
    await signIn(page);
    await page.getByRole('button', { name: 'Chat', exact: true }).click();
    await agent(request, 'show_in_ui', { what: 'code', routeId: 'timerRoute', note: 'This one starts it all' });
    const panel = page.getByTestId('code-panel');
    await expect(panel.locator('pre')).toContainText('{{camelbee.sample.timer-period}}');
    await expect(page.getByTestId('agent-note')).toContainText('This one starts it all');
    await expect(page.getByTestId('chat-panel')).toBeVisible();

    await agent(request, 'show_in_ui', { what: 'settings', routeId: 'timerRoute' });
    await expect(panel).toContainText('86400000');

    await agent(request, 'show_in_ui', {
      what: 'code', routeId: 'timerRoute', title: 'TimerRoute.java', code: 'class TimerRoute { <b>1</b> }',
    });
    await expect(panel.getByRole('tab', { name: 'Java class' })).toHaveAttribute('aria-selected', 'true');
    await expect(panel).toContainText('TimerRoute.java');
    await expect(panel.locator('pre')).toHaveText('class TimerRoute { <b>1</b> }');
    await panel.getByRole('tab', { name: 'Route', exact: true }).click();
    await expect(panel.locator('pre')).toContainText('{{camelbee.sample.timer-period}}');
  });

  test('the agent marks the failing lines and suggests a change', async ({ page, request }) => {
    await signIn(page);
    await agent(request, 'show_in_ui', {
      what: 'code', routeId: 'timerRoute', title: 'TimerRoute.java', firstLine: 20, failingFrom: 21,
      code: 'from(x)\n  .to(wrong)\n  .end();', suggestion: 'from(x)\n  .to(right)\n  .end();',
    });
    const panel = page.getByTestId('code-panel');
    await expect(panel.locator('[data-fails]')).toHaveText('  .to(wrong)');
    await expect(panel.locator('[data-fails]')).toHaveAttribute('data-line', '21');
    await panel.getByRole('button', { name: /Suggested change/ }).click();
    await expect(panel.locator('[data-change="added"]')).toHaveText('+   .to(right)');
    await panel.getByRole('button', { name: 'Ask to make this change' }).click();
    await expect(panel).toContainText('Please make the change you suggested in TimerRoute.java.');
    let questionId: string | undefined;
    await expect.poll(async () => {
      const { questions } = (await agent(request, 'get_ui_questions')) as { questions: { id: string; text?: string }[] };
      questionId = questions.find((q) => q.text?.startsWith('Please make the change'))?.id;
      return questionId;
    }).toBeTruthy();
    await agent(request, 'answer_ui_question', { questionId, text: 'Done.' });
    await expect(panel).toContainText('Done.');
  });

  test('explains the service step by step', async ({ page, request }) => {
    const { steps } = (await recordAFlow(request)) as { steps: { requestMessageId: number }[] };
    await signIn(page);
    await agent(request, 'start_tutorial', {
      title: 'Sample',
      steps: [
        { title: 'What it is for', text: 'It shows musicians.' },
        { title: 'It starts here', text: 'The timer begins.', routeId: 'timerRoute', messageId: steps[1]!.requestMessageId,
          code: 'a.weaveAddLast().to("mock:capture")', codeTitle: 'TimerRouteTest.java' },
      ],
    });
    const panel = page.getByTestId('tutorial-panel');
    await expect(panel.getByRole('heading')).toHaveText('What it is for');
    await panel.getByRole('button', { name: 'Next' }).click();
    await expect(page.getByTestId('code-panel')).toContainText('{{camelbee.sample.timer-period}}');
    await expect(panel.getByTestId('tutorial-code')).toContainText('weaveAddLast');
    await expect(panel.getByTestId('tutorial-end')).toContainText('not explained');
    await expect.poll(async () => {
      const { screen } = (await agent(request, 'get_ui_selection')) as { screen: { tutorialStep?: number } };
      return screen.tutorialStep;
    }).toBe(2);
    await panel.getByRole('button', { name: 'Show it in the diagram' }).click();
    await expect(page.getByTestId('code-panel')).toBeHidden();

    await panel.getByRole('button', { name: 'Go to the review' }).click();
    await expect(panel).toBeHidden();
    await page.getByTestId('review-panel').getByLabel('Close review').click();
  });

  test('leads the user through a review, and only the user decides', async ({ page, request }) => {
    await signIn(page);
    await agent(request, 'start_review', {
      title: 'Sample', replace: true,
      steps: [
        { title: 'Starts it all', text: 'Is the period right?', routeId: 'timerRoute', designDocument: 'HLD 2', designText: 'Runs once a day.' },
        { title: 'Refund', text: 'The design asks for a refund.' },
      ],
    });
    const panel = page.getByTestId('review-panel');
    await expect(panel.getByRole('heading')).toHaveText('Starts it all');
    await expect(panel.getByTestId('step-design')).toContainText('Runs once a day.');
    await expect(page.getByTestId('code-panel')).toContainText('{{camelbee.sample.timer-period}}');
    await panel.getByRole('button', { name: 'Looks good', exact: true }).click();

    await expect(panel.getByTestId('review-facts')).toContainText('named no route');
    await panel.getByRole('button', { name: 'Not OK' }).click();
    await panel.getByLabel('What is not OK').fill('Not built');
    await panel.getByRole('button', { name: 'Save', exact: true }).click();
    await expect(panel.getByTestId('review-facts')).toContainText('left this route out');

    await expect.poll(async () => {
      const { good, problems } = (await agent(request, 'get_review')) as { good: number; problems: number };
      return [good, problems];
    }).toEqual([1, 1]);
    await page.reload();
    await expect(panel.getByTestId('review-progress')).toContainText('2 of');
    await expect(panel.getByTestId('review-progress')).toContainText('1 not OK');
    await panel.getByLabel('Close review').click();
  });

  test('the agent uses the filter, the timeline, the waterfall and the metrics diagram, step by step', async ({ page, request }) => {
    const { steps } = (await recordAFlow(request)) as { steps: { requestMessageId: number }[] };
    expect(steps.length).toBeGreaterThan(2);
    await signIn(page);
    const position = page.getByLabel('Timeline position');
    // all at once, and still each one is shown
    await agent(request, 'show_in_ui', { what: 'waterfall', maximize: true });
    await agent(request, 'show_in_ui', { what: 'filter', text: 'Coltrane' });
    await agent(request, 'show_in_ui', { what: 'timeline', messageId: steps[1]!.requestMessageId });
    await agent(request, 'show_in_ui', { what: 'close' });
    await agent(request, 'show_in_ui', { what: 'metrics_diagram' });

    await expect(page.getByLabel('Restore waterfall')).toBeVisible();
    await expect(page.getByLabel('Filter messages')).toHaveValue('Coltrane', { timeout: 10_000 });
    await expect(page.getByLabel('Filter messages')).toHaveValue('', { timeout: 10_000 });
    expect(Number(await position.inputValue())).toBeLessThan(Number(await position.getAttribute('max')));
    await expect(page.getByTestId('waterfall-flow').first()).toBeHidden({ timeout: 10_000 });
    await expect(page).toHaveURL(/\/camelbee\/metrics$/, { timeout: 10_000 });
  });

  test('a click on a box opens its code, also in a large diagram that is zoomed out', async ({ page }) => {
    await signIn(page);
    // a real click in the middle of the box, as a user does; the </> button is too small to hit here
    await page.getByTestId(node('route-invokeSedaRoute')).click();
    await expect(page.getByTestId('code-panel')).toContainText('invokeSedaRoute');
    await expect(page.getByTestId('code-panel').locator('pre')).toContainText('seda:southbound');
  });

  test('a maximized chat makes room when the agent shows something', async ({ page, request }) => {
    await signIn(page);
    await page.getByRole('button', { name: 'Chat', exact: true }).click();
    const chat = page.getByTestId('chat-panel');
    const before = (await chat.boundingBox())!;
    await chat.getByLabel('Maximize chat').click();
    expect((await chat.boundingBox())!.width).toBeCloseTo(page.viewportSize()!.width, 0);

    await agent(request, 'show_in_ui', { what: 'route', routeId: 'invokeSedaRoute', note: 'Look here' });
    await expect(chat.getByLabel('Maximize chat')).toBeVisible();
    expect((await chat.boundingBox())!.width).toBeCloseTo(before.width, 0);
    await chat.getByLabel('Close chat').click();
  });

  test('the user chats with an agent that is listening', async ({ page, request }) => {
    await signIn(page);
    await page.getByRole('button', { name: 'Chat', exact: true }).click();
    const chat = page.getByTestId('chat-panel');
    await expect(chat.getByTestId('chat-status')).toHaveText('No agent is listening');

    // the agent starts to listen, and gets the question without being told to look
    const waiting = agent(request, 'wait_for_ui_questions', { seconds: 20 });
    await expect(chat.getByTestId('chat-status')).toHaveText('The agent is listening');
    await chat.getByLabel('Message to the agent').fill('Why did the last request fail?');
    await chat.getByLabel('Message to the agent').press('Enter');

    const { questions } = (await waiting) as { questions: { id: string; text: string; screen: Json }[] };
    expect(questions).toHaveLength(1);
    expect(questions[0]).toMatchObject({ text: 'Why did the last request fail?', screen: { page: 'debugger' } });
    await expect(chat).toContainText('The agent is working on it');
    await agent(request, 'answer_ui_question', { questionId: questions[0]!.id, text: 'There is no stock.' });
    await expect(chat).toContainText('There is no stock.');

    // it stays on every page, and after a reload
    await page.getByRole('link', { name: 'METRICS' }).click();
    await expect(chat).toContainText('There is no stock.');
    await page.reload();
    await expect(chat).toContainText('There is no stock.');
    await chat.getByLabel('Close chat').click();
    await expect(chat).toBeHidden();
  });

  test('the user speaks a question and hears the answer', async ({ page, request }) => {
    // a test has no microphone and no ears, so the browser gets a pretended voice
    await page.addInitScript(() => {
      const w = window as unknown as Record<string, unknown>;
      const spoken: string[] = [];
      w.spoken = spoken;
      class Recognition {
        onresult?: (e: unknown) => void;
        onend?: () => void;
        start() {
          setTimeout(() => this.onresult?.({ results: [[{ transcript: 'why is this one slow' }]] }), 50);
        }
        stop() { this.onend?.(); }
        abort() {}
      }
      w.SpeechRecognition = w.webkitSpeechRecognition = Recognition;
      window.speechSynthesis.speak = (u) => {
        spoken.push(u.text);
        u.onstart?.({} as SpeechSynthesisEvent);
      };
    });
    await signIn(page);
    await page.getByRole('button', { name: 'Chat', exact: true }).click();
    const chat = page.getByTestId('chat-panel');
    await chat.getByLabel('Read answers aloud').check();
    await chat.getByRole('button', { name: 'Speak' }).click();
    await expect(chat.getByTestId('microphone-notice')).toContainText('send the sound to their maker');
    await chat.getByRole('button', { name: 'Use the microphone' }).click();
    await expect(chat.getByLabel('Message to the agent')).toHaveValue('why is this one slow');

    const waiting = agent(request, 'wait_for_ui_questions', { seconds: 20 });
    await chat.getByRole('button', { name: 'Send' }).click();
    await expect(chat.getByRole('button', { name: 'Speak' })).toHaveAttribute('aria-pressed', 'false');
    const { questions } = (await waiting) as { questions: { id: string; text: string }[] };
    expect(questions[0]!.text).toBe('why is this one slow');
    await agent(request, 'answer_ui_question', {
      questionId: questions[0]!.id, text: 'The database is slow.', code: 'select 1',
    });
    await expect(chat).toContainText('The database is slow.');
    await expect.poll(() => page.evaluate(() => (window as unknown as { spoken: string[] }).spoken))
      .toEqual(['The database is slow.']);
  });

  test('a conversation without hands: silence sends, and the chosen voice answers', async ({ page, request }) => {
    await page.addInitScript(() => {
      const w = window as unknown as Record<string, unknown>;
      const heard = ['why is this one slow'];
      const microphones = (w.microphones = { started: 0, on: 0 });
      class Recognition {
        onresult?: (e: unknown) => void;
        onend?: () => void;
        start() {
          microphones.started++;
          microphones.on++;
          const transcript = heard.shift();
          if (transcript) setTimeout(() => this.onresult?.({ results: [[{ transcript }]] }), 50);
        }
        stop() { microphones.on--; this.onend?.(); }
        abort() { microphones.on--; }
      }
      w.SpeechRecognition = w.webkitSpeechRecognition = Recognition;
      const spoken = (w.spoken = [] as SpeechSynthesisUtterance[]);
      window.speechSynthesis.getVoices = () => ['Anna', 'Bob'].map((name) => (
        { name, voiceURI: name, lang: 'en-US', localService: true, default: name === 'Anna' }));
      // a real utterance only takes a real voice
      w.SpeechSynthesisUtterance = class { voice = null; onstart = null; constructor(public text: string) {} };
      window.speechSynthesis.speak = (u) => {
        spoken.push(u);
        u.onstart?.({} as SpeechSynthesisEvent);
      };
    });
    const microphonesOn = () => page.evaluate(() => (window as unknown as { microphones: { on: number } }).microphones.on);
    await signIn(page);
    await page.getByRole('link', { name: 'SETTINGS' }).click();
    await page.getByLabel('voice language').selectOption('en-US');
    await page.getByLabel('voice that reads answers').selectOption('Bob');
    await page.getByRole('button', { name: 'Chat', exact: true }).click();
    const chat = page.getByTestId('chat-panel');
    await chat.getByLabel('Read answers aloud').check();
    await chat.getByLabel('Keep listening').click();
    await expect(chat.getByTestId('microphone-notice')).toContainText('everybody who talks near you');
    const waiting = agent(request, 'wait_for_ui_questions', { seconds: 20 });
    await chat.getByRole('button', { name: 'Use the microphone' }).click();
    const { questions } = (await waiting) as { questions: { id: string; text: string }[] };
    expect(questions.map((q) => q.text)).toEqual(['why is this one slow']);
    await expect.poll(microphonesOn).toBe(1);

    await agent(request, 'answer_ui_question', { questionId: questions[0]!.id, text: 'The database is slow.' });
    await expect(chat.getByRole('status')).toHaveText('The microphone waits until the reading is done.');
    expect(await microphonesOn()).toBe(0);
    expect(await page.evaluate(() => {
      const [first] = (window as unknown as { spoken: SpeechSynthesisUtterance[] }).spoken;
      first!.onend!({} as SpeechSynthesisEvent);
      return [first!.text, first!.voice!.name];
    })).toEqual(['The database is slow.', 'Bob']);
    await expect(chat.getByRole('status')).toHaveText('Listening. Just speak.');
    await expect.poll(microphonesOn).toBe(1);

    // it never goes on by itself after a reload
    await page.reload();
    await expect(chat.getByLabel('Keep listening')).not.toBeChecked();
    expect(await microphonesOn()).toBe(0);
  });

  test('asks the agent for the Java class and shows the answer', async ({ page, request }) => {
    await signIn(page);
    await agent(request, 'get_overview');
    await expect(page.getByText('AI agent active')).toBeVisible();
    await page.getByRole('button', { name: 'Show code of timerRoute' }).dispatchEvent('click');
    const panel = page.getByTestId('code-panel');
    await panel.getByRole('tab', { name: 'Java class' }).click();
    await panel.getByRole('button', { name: 'Ask for the Java class' }).click();
    await expect(panel).toContainText(/Waiting for the agent|Sending…/);

    type Question = { id: string; kind: string; routeId: string };
    let question: Question | undefined;
    await expect
      .poll(async () => {
        const { questions } = (await agent(request, 'get_ui_questions')) as { questions: Question[] };
        question = questions.find((q) => q.routeId === 'timerRoute');
        return question?.kind;
      }, { timeout: 10_000 })
      .toBe('java');
    await agent(request, 'answer_ui_question', {
      questionId: question!.id, title: 'MusicianRoute.java', code: 'public class MusicianRoute {}',
    });
    await expect(panel).toContainText('From the AI agent: MusicianRoute.java');
    await expect(panel).toContainText('public class MusicianRoute {}');
  });

  test('nobody gets in without the right token or login', async ({ request }) => {
    const call = { data: { jsonrpc: '2.0', id: 1, method: 'tools/list' } };
    expect((await request.post(`${AUTH_UI_URL}/camelbee/mcp`, call)).status()).toBe(401);
    expect((await request.post(`${AUTH_UI_URL}/camelbee/ui/link`, { data: { tab: 'x' } })).status()).toBe(401);
    expect((await request.post(`${AUTH_UI_URL}/camelbee/ui/code`, { data: { routeId: 'timerRoute' } })).status()).toBe(401);
  });
});
