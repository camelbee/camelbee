import { act, fireEvent, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Link, useLocation } from 'react-router-dom';
import { AgentBar } from './AgentBar';
import { LINK_DELAY_MS, LINK_INTERVAL_MS } from '@/hooks/useAgentLink';
import { initialAgentState, useAgentStore } from '@/store/agentStore';
import { useDebuggerStore } from '@/store/debuggerStore';
import { useSettingsStore } from '@/store/settingsStore';
import { renderWithProviders } from '@/test/renderWithProviders';
import type { LinkAnswer } from '@/api/agent';

const on: LinkAnswer = { enabled: true, codeEnabled: false, agentActive: false, tracingOn: false };

/** A server whose answer the test can change, and that remembers what it was told. */
function server(first: LinkAnswer | number) {
  const state = { answer: first, bodies: [] as Record<string, unknown>[] };
  vi.stubGlobal(
    'fetch',
    vi.fn(async (_url: string, init: RequestInit) => {
      state.bodies.push(JSON.parse(init.body as string));
      const { answer } = state;
      return typeof answer === 'number'
        ? { ok: false, status: answer, statusText: 'no', text: async () => '' }
        : { ok: true, status: 200, text: async () => JSON.stringify(answer) };
    }),
  );
  return state;
}

function Path() {
  return <span data-testid="path">{useLocation().pathname}</span>;
}

const show = (route = '/debugger') =>
  renderWithProviders(
    <>
      <AgentBar />
      <Path />
    </>,
    { route },
  );

const wait = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms));

describe('AgentBar', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    useAgentStore.setState(initialAgentState);
    useSettingsStore.getState().setFollowAgent(true);
    useDebuggerStore.getState().clearMessages();
    useDebuggerStore.setState({ isTracing: false, filterText: '', metricsView: 'topology', selection: null });
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('asks once and shows nothing when agents are switched off', async () => {
    const calls = server({ enabled: false, codeEnabled: false });
    show();
    await wait(LINK_INTERVAL_MS * 10);
    act(() => useDebuggerStore.getState().setFilterText('x'));
    await wait(LINK_INTERVAL_MS * 10);
    expect(calls.bodies).toHaveLength(1);
    expect(screen.queryByTestId('agent-status')).toBeNull();
  });

  it('asks once when the server does not know the endpoint', async () => {
    const calls = server(404);
    show();
    await wait(LINK_INTERVAL_MS * 10);
    expect(calls.bodies).toHaveLength(1);
  });

  it('tries again when the server was only away for a moment', async () => {
    const calls = server(502);
    show();
    await wait(0);
    calls.answer = on;
    await wait(LINK_INTERVAL_MS);
    expect(screen.getByTestId('agent-status')).toBeInTheDocument();
  });

  it('does not pull the user back who goes to another page', async () => {
    server({ ...on, command: { number: 5, what: 'message', messageId: 99 } });
    renderWithProviders(<><AgentBar /><Path /><Link to="/settings">Settings</Link></>, { route: '/metrics' });
    await wait(0);
    expect(screen.getByTestId('path')).toHaveTextContent('/debugger');
    fireEvent.click(screen.getByText('Settings'));
    await wait(LINK_INTERVAL_MS);
    expect(screen.getByTestId('path')).toHaveTextContent('/settings');
    expect(useAgentStore.getState().pending).toBeNull();
  });

  it('does not wait for a question that is not sent yet', async () => {
    const calls = server(on);
    show();
    await wait(0);
    act(() => {
      useAgentStore.getState().ask({ kind: 'chat', text: 'one' });
      useAgentStore.getState().ask({ kind: 'chat', text: 'two' });
    });
    await wait(LINK_DELAY_MS);
    await wait(1);
    const [one, two] = useAgentStore.getState().questions.map((q) => q.id);
    expect(calls.bodies[1]!.waitingFor).toEqual([one]);
    expect(calls.bodies[2]!.waitingFor).toEqual([one, two]);
  });

  it('goes on after an error of a server that worked before', async () => {
    const calls = server(on);
    show();
    await wait(0);
    calls.answer = 503;
    await wait(LINK_INTERVAL_MS);
    calls.answer = { ...on, agentActive: true };
    await wait(LINK_INTERVAL_MS);
    expect(screen.getByText('AI agent active')).toBeInTheDocument();
  });

  it('tells the server about a change once, shortly after the last one', async () => {
    const calls = server(on);
    show();
    await wait(0);
    expect(calls.bodies).toHaveLength(1);

    act(() => useDebuggerStore.getState().setFilterText('4'));
    await wait(LINK_DELAY_MS - 100);
    act(() => useDebuggerStore.getState().setFilterText('4711'));
    await wait(LINK_DELAY_MS - 100);
    expect(calls.bodies).toHaveLength(1);
    await wait(100);
    expect(calls.bodies).toHaveLength(2);
    expect(calls.bodies[1]!.screen).toEqual({
      page: 'debugger', filter: '4711', timelinePosition: 0, timelineTotal: 0,
    });
  });

  it('sends the numbers of the selected connection', async () => {
    const calls = server(on);
    show();
    await wait(0);
    act(() => useDebuggerStore.getState().setSelection({ type: 'connection', routeId: 'r', averageMs: 12 }));
    await wait(LINK_DELAY_MS);
    expect(calls.bodies[1]!.screen).toMatchObject({ selected: { type: 'connection', averageMs: 12 } });
  });

  it('cuts long texts, because the server refuses a large request', async () => {
    const calls = server(on);
    show();
    await wait(0);
    act(() => useDebuggerStore.setState({
      filterText: 'f'.repeat(20_000), selection: { type: 'connection', endpoint: 'e'.repeat(20_000) },
    }));
    await wait(LINK_DELAY_MS);
    expect(calls.bodies).toHaveLength(2);
    expect(JSON.stringify(calls.bodies[1]).length).toBeLessThan(2000);
  });

  it('follows the server when an agent turns tracing on or off', async () => {
    const calls = server({ ...on, tracingOn: true });
    show();
    await wait(0);
    expect(useDebuggerStore.getState().isTracing).toBe(true);
    expect(useDebuggerStore.getState().tracingByUser).toBe(false);
    calls.answer = on;
    await wait(LINK_INTERVAL_MS);
    expect(useDebuggerStore.getState().isTracing).toBe(false);
  });

  it('ignores an outdated answer about tracing', async () => {
    let answer: (value: unknown) => void = () => {};
    vi.stubGlobal('fetch', vi.fn(() => new Promise((resolve) => { answer = resolve; })));
    show();
    await wait(0);
    // the user presses the button while the first call is on its way
    act(() => useDebuggerStore.getState().setTracing(true));
    await act(async () => answer({ ok: true, status: 200, text: async () => JSON.stringify(on) }));
    expect(useDebuggerStore.getState().isTracing).toBe(true);
  });

  it('opens the charts with the note as plain text', async () => {
    const calls = server({ ...on, command: { number: 5, what: 'metrics', note: '<b>memory</b>' } });
    show();
    await wait(0);
    expect(screen.getByTestId('path')).toHaveTextContent('/metrics');
    expect(useDebuggerStore.getState().metricsView).toBe('charts');
    expect(screen.getByTestId('agent-note')).toHaveTextContent('<b>memory</b>');
    expect(screen.getByTestId('agent-note').querySelector('b')).toBeNull();

    fireEvent.click(screen.getByLabelText('Close note'));
    expect(screen.queryByTestId('agent-note')).toBeNull();
    await wait(LINK_INTERVAL_MS);
    expect(calls.bodies[calls.bodies.length - 1]!.lastCommand).toBe(5);
  });

  it('stays where it is when the user switched that off', async () => {
    useSettingsStore.getState().setFollowAgent(false);
    server({ ...on, command: { number: 5, what: 'metrics', note: 'look' } });
    show();
    await wait(0);
    expect(screen.getByLabelText('Let the agent move my screen')).not.toBeChecked();
    expect(screen.getByTestId('path')).toHaveTextContent('/debugger');
    expect(screen.queryByTestId('agent-note')).toBeNull();
  });

  it('goes back to the debugger for something in the diagram', async () => {
    server({ ...on, command: { number: 5, what: 'route', routeId: 'r' } });
    show('/metrics');
    await wait(0);
    expect(screen.getByTestId('path')).toHaveTextContent('/debugger');
    // the debugger page opens it
    expect(useAgentStore.getState().pending?.routeId).toBe('r');
  });

  it('opens the chat and counts new answers while it is closed', async () => {
    server(on);
    show();
    await wait(0);
    act(() => useAgentStore.getState().ask({ kind: 'chat', text: 'why?' }));
    const { id } = useAgentStore.getState().questions[0]!;
    act(() => useAgentStore.setState({ answers: { [id]: { id, text: 'because' } } }));
    fireEvent.click(screen.getByRole('button', { name: 'Chat (1 new)' }));
    expect(useAgentStore.getState().chatOpen).toBe(true);
    expect(screen.getByRole('button', { name: 'Chat' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('asks for the answers it does not have yet', async () => {
    const calls = server(on);
    show();
    await wait(0);
    act(() => useAgentStore.getState().ask({ kind: 'chat', text: 'why?' }));
    const { id } = useAgentStore.getState().questions[0]!;
    await wait(LINK_DELAY_MS);
    expect(calls.bodies[1]!.waitingFor).toEqual([id]);
    calls.answer = { ...on, answers: [{ id, text: 'because' }] };
    await wait(LINK_INTERVAL_MS * 2);
    expect(calls.bodies[calls.bodies.length - 1]!.waitingFor).toEqual([]);
  });

  it('sends every question once', async () => {
    const calls = server({ ...on, agentActive: true });
    show();
    await wait(0);
    act(() => {
      useAgentStore.getState().ask({ kind: 'ask', routeId: 'r', text: 'one' });
      useAgentStore.getState().ask({ kind: 'ask', routeId: 'r', text: 'two' });
    });
    await wait(LINK_INTERVAL_MS * 3);
    expect(calls.bodies.map((b) => (b.question as { text: string } | undefined)?.text).filter(Boolean)).toEqual(['one', 'two']);
  });
});
