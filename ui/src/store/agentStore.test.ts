import { beforeEach, describe, expect, it, vi } from 'vitest';
import { chatAnswers, initialAgentState, openQuestions, setScreenSource, useAgentStore } from './agentStore';
import { useAuthStore } from './authStore';
import type { LinkAnswer } from '@/api/agent';

const on: LinkAnswer = { enabled: true, codeEnabled: true, agentActive: true, tracingOn: false };
const store = () => useAgentStore.getState();

describe('agentStore', () => {
  beforeEach(() => useAgentStore.setState(initialAgentState));

  it('opens each command once', () => {
    store().receive({ ...on, command: { number: 7, what: 'metrics', note: 'look' } }, true);
    expect(store().pending?.number).toBe(7);
    expect(store().note).toBe('look');

    store().done();
    store().closeNote();
    store().receive({ ...on, command: { number: 7, what: 'metrics', note: 'look' } }, true);
    expect(store().pending).toBeNull();
    expect(store().note).toBeNull();
  });

  it('keeps a mark that is on its way, although the server does not have it yet', () => {
    const review = { id: 7, title: 'x', steps: [{ title: 'a' }, { title: 'b' }] };
    const answer = { ...on, reviewState: { id: 7, steps: [{}, {}] } };
    store().receive({ ...answer, review }, true);
    store().mark(1, 'good');
    store().receive(answer, true);
    expect(store().reviewSteps[1]!.status).toBe('good');

    store().markSent(store().marks[0]!);
    store().receive({ ...answer, reviewState: { id: 7, steps: [{}, { status: 'good' }] } }, true);
    expect(store().reviewSteps).toEqual([{}, { status: 'good' }]);
    // somebody else took it away
    store().receive(answer, true);
    expect(store().reviewSteps[1]!.status).toBeUndefined();
  });

  it('sends a mark after a reload, and only for the review it belongs to', () => {
    const answer = { ...on, reviewState: { id: 7, steps: [{}, {}] }, review: { id: 7, title: 'x', steps: [{ title: 'a' }, { title: 'b' }] } };
    store().receive(answer, true);
    store().mark(1, 'problem', 'too slow');
    const saved = JSON.parse(sessionStorage.getItem('camelbee.agent')!).state;
    useAgentStore.setState({ ...initialAgentState, ...saved });
    expect(store().review).toBeNull();

    store().receive(answer, true);
    expect(store().marks).toHaveLength(1);
    expect(store().reviewSteps[1]).toMatchObject({ status: 'problem', comment: 'too slow' });

    store().receive({ ...answer, reviewState: { id: 8, steps: [{}, {}] }, review: { ...answer.review, id: 8 } }, true);
    expect(store().marks).toHaveLength(0);
    expect(store().reviewSteps[1]!.status).toBeUndefined();
  });

  it('sends a question with the screen it was asked on', () => {
    let filter = 'then';
    setScreenSource(() => ({ page: 'debugger', filter }));
    store().ask({ kind: 'chat', text: 'why?' });
    filter = 'later';
    expect(store().outbox[0]!.screen).toEqual({ page: 'debugger', filter: 'then' });
    setScreenSource(() => ({ page: 'debugger' }));
  });

  it('does not go to the page of a step of an earlier guide', () => {
    const tutorial = { id: 6, title: 'x', steps: [{ title: 'a' }], notExplained: [] };
    store().receive({ ...on, tutorial, command: { number: 9, what: 'tutorial', guide: 5, note: 'old' } }, true);
    expect(store()).toMatchObject({ pending: null, note: null, lastCommand: 9 });
    store().receive({ ...on, command: { number: 10, what: 'tutorial', guide: 6 } }, true);
    expect(store().pending).toMatchObject({ number: 10 });
  });

  it('skips a command for good when the user does not want the screen to move', () => {
    const command = { number: 8, what: 'metrics' as const, note: 'look' };
    store().receive({ ...on, command }, false);
    store().receive({ ...on, command }, true);
    expect(store().pending).toBeNull();
    expect(store().note).toBeNull();
  });

  it('adds a problem to the note of the agent', () => {
    store().receive({ ...on, command: { number: 1, what: 'flow', note: 'see this' } }, true);
    store().done('not found');
    expect(store().note).toBe('see this\n\nnot found');
  });

  it('gives questions an id of this tab and keeps the answers', () => {
    store().ask({ kind: 'ask', routeId: 'r', text: 'why?' });
    store().ask({ kind: 'java', routeId: 'r' });
    const [first, second] = store().questions;
    expect(first!.id.startsWith(`${store().tab}-`)).toBe(true);
    expect(second!.id.startsWith(`${store().tab}-`)).toBe(true);
    expect(first!.id).not.toBe(second!.id);

    store().sent(first!.id);
    expect(store().outbox).toEqual([second]);

    store().receive({ ...on, answers: [{ id: first!.id, text: 'because' }] }, true);
    store().receive(on, true);
    expect(store().answers[first!.id]?.text).toBe('because');
  });

  it('keeps the conversation over a reload, and forgets it with the login', () => {
    store().ask({ kind: 'chat', text: 'why?' });
    const { id } = store().questions[0]!;
    expect(openQuestions(store())).toHaveLength(1);
    store().receive({ ...on, answers: [{ id, text: 'because' }] }, true);
    expect(openQuestions(store())).toHaveLength(0);
    expect(chatAnswers(store())).toBe(1);
    expect(sessionStorage.getItem('camelbee.agent')).toContain('because');

    const { tab } = store();
    useAuthStore.getState().logout();
    expect(store().questions).toEqual([]);
    expect(store().tab).not.toBe(tab);
    expect(sessionStorage.getItem('camelbee.agent')).not.toContain('because');
  });

  it('forgets answers together with their questions, and still counts the new ones', () => {
    for (let i = 0; i < 50; i++) store().ask({ kind: 'chat', text: `${i}` });
    const answer = (n: number) => {
      const { id } = store().questions[n]!;
      store().receive({ ...on, answers: [{ id, text: 'x' }] }, true);
    };
    answer(0);
    answer(1);
    store().chatWasSeen();
    store().ask({ kind: 'chat', text: 'one more' });
    expect(Object.keys(store().answers)).toHaveLength(1);
    answer(49);
    expect(chatAnswers(store()) - store().chatSeen).toBe(1);
  });

  it('goes on when the browser has no room to remember more', () => {
    const full = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('full', 'QuotaExceededError');
    });
    store().ask({ kind: 'chat', text: 'why?' });
    expect(store().questions).toHaveLength(1);
    full.mockRestore();
  });
});
