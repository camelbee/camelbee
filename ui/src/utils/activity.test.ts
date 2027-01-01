import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { linkWithAgent } from '@/api/agent';
import { apiFetch } from '@/api/client';
import { fetchMessages } from '@/api/messages';
import { useAgentStore } from '@/store/agentStore';
import { useAuthStore } from '@/store/authStore';
import { mayExtendSession } from './activity';

const link = () =>
  linkWithAgent({ tab: 'a', screen: { page: 'debugger' }, lastCommand: 0, review: 0, tutorial: 0, waitingFor: [] });
const token = () => useAuthStore.getState().token;

describe('extending the login', () => {
  let count = 0;
  beforeEach(() => {
    vi.useFakeTimers();
    vi.advanceTimersByTime(60 * 60 * 1000);
    count = 0;
    vi.stubGlobal('fetch', vi.fn(async () => ({
      ok: true, status: 200, headers: new Headers({ 'X-CamelBee-Token': `t${++count}` }), text: async () => '{}',
    })));
    mayExtendSession();
    vi.advanceTimersByTime(1000);
    useAuthStore.getState().setToken('first');
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
    useAuthStore.getState().logout();
  });

  it('does not happen by the contact with the agent in a tab nobody uses', async () => {
    await link();
    expect(token()).toBe('first');
    // what the user does, does extend it
    await apiFetch('/camelbee/routes');
    expect(token()).toBe('t2');
  });

  it('happens by reading messages only when the user started the tracing', async () => {
    await fetchMessages(0, 0, 0, false);
    expect(token()).toBe('first');
    await fetchMessages(0, 0, 0, true);
    expect(token()).toBe('t2');
  });

  it('happens once after the user did something', async () => {
    window.dispatchEvent(new Event('pointermove'));
    await link();
    expect(token()).toBe('t1');
    vi.advanceTimersByTime(3000);
    await link();
    expect(token()).toBe('t1');
  });

  it('goes on while the user waits for an answer, but not for ever', async () => {
    useAgentStore.getState().ask({ kind: 'chat', text: 'why?' });
    vi.advanceTimersByTime(9 * 60 * 1000);
    await link();
    expect(token()).toBe('t1');
    vi.advanceTimersByTime(2 * 60 * 1000);
    // the last time for what happened before
    await link();
    vi.advanceTimersByTime(3000);
    await link();
    expect(token()).toBe('t2');
  });
});
