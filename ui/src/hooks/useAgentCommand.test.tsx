import { act, renderHook } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { COMMAND_WAIT_MS, useAgentCommand } from './useAgentCommand';
import { initialAgentState, useAgentStore } from '@/store/agentStore';
import { useDebuggerStore } from '@/store/debuggerStore';
import { usePanelStore } from '@/store/panelStore';
import { makeMessage } from '@/test/factories';
import type { AgentCommand } from '@/api/agent';
import type { MessageEdge } from '@/utils/routeGraph';

const edges = [
  {
    id: 'edge-1', source: 'a', target: 'b', type: 'messageEdge',
    data: {
      outputId: 'to1', sourceRouteId: 'orderRoute', sourceInputUri: 'direct:order', targetUri: 'mock:db',
      messageCount: 0, hasError: false, animated: false, isErrorHandler: false, activeFlows: [],
    },
  },
] as MessageEdge[];

const command = (c: Partial<AgentCommand>) =>
  act(() => useAgentStore.setState({ pending: { number: 1, what: 'route', ...c }, note: null }));
const load = (...messages: ReturnType<typeof makeMessage>[]) =>
  act(() => useDebuggerStore.getState().appendMessages(messages, 1, 1));
const debug = () => useDebuggerStore.getState();

describe('useAgentCommand', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    useAgentStore.setState(initialAgentState);
    debug().clearMessages();
    debug().setWaterfallOpen(false);
    debug().setFilterText('');
  });
  afterEach(() => vi.useRealTimers());

  it('points at a route', () => {
    renderHook(() => useAgentCommand(edges, true));
    command({ what: 'route', routeId: 'orderRoute' });
    expect(debug().highlightedRouteId).toBe('orderRoute');
    expect(useAgentStore.getState().pending).toBeNull();
    // choosing something else takes the mark away
    act(() => debug().selectEdge('edge-1'));
    expect(debug().highlightedRouteId).toBeNull();
  });

  it('skips a step of an earlier guide, and waits for one that is not here yet', () => {
    renderHook(() => useAgentCommand(edges, true));
    const step = (title: string) => ({ title });
    act(() => useAgentStore.setState({ tutorial: { id: 5, title: 'x', steps: [step('a'), step('b')], notExplained: [] } }));
    command({ what: 'tutorial', step: 2, guide: 4 });
    expect(useAgentStore.getState().pending).toBeNull();
    expect(useAgentStore.getState().tutorialOpen).toBe(false);

    command({ what: 'tutorial', step: 2, guide: 6 });
    expect(useAgentStore.getState().pending).not.toBeNull();
    act(() => useAgentStore.setState({ tutorial: { id: 6, title: 'y', steps: [step('c'), step('d')], notExplained: [] } }));
    expect(useAgentStore.getState().pending).toBeNull();
    expect(useAgentStore.getState().tutorialStep).toBe(1);
  });

  it('gives up when the diagram does not load, so that the next command gets its turn', () => {
    renderHook(() => useAgentCommand([], false));
    command({ what: 'route', routeId: 'orderRoute' });
    act(() => void vi.advanceTimersByTime(COMMAND_WAIT_MS));
    expect(useAgentStore.getState().pending).not.toBeNull();
    act(() => void vi.advanceTimersByTime(3 * COMMAND_WAIT_MS));
    expect(useAgentStore.getState().pending).toBeNull();
    expect(useAgentStore.getState().note).toContain('could not open');
  });

  it('opens a connection by route id, with the address as the tracer writes it', () => {
    renderHook(() => useAgentCommand(edges, true));
    command({ what: 'connection', routeId: 'orderRoute', endpoint: 'mock://db' });
    expect(debug().selectedEdgeId).toBe('edge-1');
  });

  it('opens the code panel with the route, its settings, or a source of the project', () => {
    renderHook(() => useAgentCommand(edges, true));
    act(() => debug().selectEdge('edge-1'));
    const target = () => useAgentStore.getState().codeTarget;
    command({ what: 'code', routeId: 'orderRoute' });
    expect(target()).toEqual({ title: 'orderRoute', routeIds: ['orderRoute'], tab: 'route' });
    // or the messages of the line would close the code
    expect(debug().selectedEdgeId).toBeNull();
    expect(debug().highlightedRouteId).toBe('orderRoute');
    expect(useAgentStore.getState().pending).toBeNull();
    command({ what: 'settings', routeId: 'orderRoute' });
    expect(target()!.tab).toBe('settings');
    command({ what: 'code', routeId: 'orderRoute', title: 'OrderRoute.java', code: 'class OrderRoute' });
    expect(target()!.tab).toBe('java');
    expect(useAgentStore.getState().sources.orderRoute).toEqual({ title: 'OrderRoute.java', code: 'class OrderRoute' });
  });

  it('waits for a message that is not loaded yet, and shows it although a filter hides it', () => {
    renderHook(() => useAgentCommand(edges, true));
    act(() => debug().setFilterText('something else'));
    command({ what: 'message', messageId: 42 });
    expect(debug().selectedEdgeId).toBeNull();

    load(makeMessage({ id: 42, routeId: 'direct://order', endpoint: 'mock://db', endpointId: 'to1' }));
    expect(debug().selectedEdgeId).toBe('edge-1');
    expect(debug().focusMessageId).toBe(42);
    expect(debug().filterText).toBe('');
    expect(debug().timelineIndex).toBe(1);
  });

  it('opens the flow for a message that has no line in the diagram', () => {
    renderHook(() => useAgentCommand(edges, true));
    load(makeMessage({ id: 3, exchangeId: 'ex-3', exchangeEventType: 'COMPLETED', routeId: null, endpoint: null }));
    command({ what: 'message', messageId: 3 });
    expect(debug().focusExchangeId).toBe('ex-3');
    expect(debug().waterfallOpen).toBe(true);
  });

  it('opens a flow in the waterfall', () => {
    renderHook(() => useAgentCommand(edges, true));
    load(makeMessage({ exchangeId: 'ex-9' }));
    command({ what: 'flow', exchangeId: 'ex-9' });
    expect(debug().focusExchangeId).toBe('ex-9');
    act(() => debug().setWaterfallOpen(false));
    expect(debug().focusExchangeId).toBeNull();
  });

  it('opens the waterfall and filters once all messages are loaded', () => {
    renderHook(() => useAgentCommand(edges, true));
    command({ what: 'waterfall', messageId: 2, maximize: true });
    expect(debug().waterfallOpen).toBe(false);
    load(makeMessage({ id: 1, messageBody: 'jazz' }), makeMessage({ id: 2, messageBody: 'rock' }));
    expect(debug().waterfallOpen).toBe(true);
    expect(usePanelStore.getState().maximized).toBe('waterfall');
    command({ what: 'filter', text: 'jazz', messageId: 2 });
    expect(debug().filteredMessages.map((m) => m.id)).toEqual([1]);
    expect(usePanelStore.getState().maximized).toBeNull();
    command({ what: 'filter', text: '' });
    expect(debug().filteredMessages).toHaveLength(2);
  });

  it('moves the timeline to the moment of a message', () => {
    renderHook(() => useAgentCommand(edges, true));
    load(
      makeMessage({ id: 1, exchangeEventType: 'CREATED' }), makeMessage({ id: 2, exchangeEventType: 'SENDING' }),
      makeMessage({ id: 3, exchangeEventType: 'SENT' }), makeMessage({ id: 4, exchangeEventType: 'COMPLETED' }),
    );
    for (const [messageId, index] of [[2, 1], [3, 2], [1, 0], [4, 2]]) {
      command({ what: 'timeline', messageId });
      expect(debug().timelineIndex).toBe(index);
    }
  });

  it('closes the panels, but not the chat', () => {
    renderHook(() => useAgentCommand(edges, true));
    useAgentStore.setState({ chatOpen: true });
    command({ what: 'code', routeId: 'orderRoute', maximize: true });
    expect(usePanelStore.getState().maximized).toBe('code');
    act(() => debug().setWaterfallOpen(true));
    command({ what: 'close' });
    expect([useAgentStore.getState().codeTarget, debug().waterfallOpen, usePanelStore.getState().maximized]).toEqual([null, false, null]);
    expect(useAgentStore.getState().chatOpen).toBe(true);
  });

  it('opens a step of the review, once the review is there', () => {
    const review = { id: 7, title: 'x', steps: [{ title: 'a' }, { title: 'b' }] };
    useAgentStore.setState({ review: null, reviewOpen: false, pending: { number: 1, what: 'review', step: 2 } });
    renderHook(() => useAgentCommand([], true));
    expect(useAgentStore.getState().pending).not.toBeNull();
    act(() => useAgentStore.setState({ review }));
    expect(useAgentStore.getState()).toMatchObject({ pending: null, reviewOpen: true, reviewStep: 1 });
  });

  it('gives up after a while and says so', () => {
    renderHook(() => useAgentCommand(edges, true));
    command({ what: 'message', messageId: 99 });
    act(() => vi.advanceTimersByTime(COMMAND_WAIT_MS - 1));
    expect(useAgentStore.getState().pending).not.toBeNull();
    act(() => vi.advanceTimersByTime(1));
    expect(useAgentStore.getState().pending).toBeNull();
    expect(useAgentStore.getState().note).toContain('could not open this');
  });

  it('waits until the diagram is there', () => {
    const { rerender } = renderHook(({ ready }) => useAgentCommand(edges, ready), { initialProps: { ready: false } });
    command({ what: 'route', routeId: 'orderRoute' });
    expect(debug().highlightedRouteId).toBeNull();
    rerender({ ready: true });
    expect(debug().highlightedRouteId).toBe('orderRoute');
  });
});
