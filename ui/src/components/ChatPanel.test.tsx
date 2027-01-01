import { act, fireEvent, render, screen } from '@testing-library/react';
import { beforeEach, describe, expect, it } from 'vitest';
import { ChatPanel } from './ChatPanel';
import { initialAgentState, useAgentStore } from '@/store/agentStore';
import { useDebuggerStore } from '@/store/debuggerStore';

const input = () => screen.getByLabelText('Message to the agent');

describe('ChatPanel', () => {
  beforeEach(() => {
    useAgentStore.setState({ ...initialAgentState, enabled: true, chatOpen: true });
    useDebuggerStore.setState({ selection: null });
  });

  it('is not there when agents are switched off', () => {
    useAgentStore.setState({ enabled: false });
    render(<ChatPanel />);
    expect(screen.queryByTestId('chat-panel')).toBeNull();
  });

  it('tells how to start when no agent is listening', () => {
    render(<ChatPanel />);
    expect(screen.getByText('No agent is listening')).toBeInTheDocument();
    expect(screen.getByText(/listen to CamelBee/)).toBeInTheDocument();
    act(() => useAgentStore.setState({ agentListening: true }));
    expect(screen.getByText('The agent is listening')).toBeInTheDocument();
    expect(screen.queryByText(/listen to CamelBee/)).toBeNull();
  });

  it('sends with Enter, but not with Shift+Enter or while a word is composed', () => {
    render(<ChatPanel />);
    fireEvent.change(input(), { target: { value: ' why did it fail? ' } });
    fireEvent.keyDown(input(), { key: 'Enter', shiftKey: true });
    fireEvent.keyDown(input(), { key: 'Enter', isComposing: true });
    expect(useAgentStore.getState().outbox).toHaveLength(0);
    fireEvent.keyDown(input(), { key: 'Enter' });
    expect(useAgentStore.getState().outbox[0]).toMatchObject({ kind: 'chat', text: 'why did it fail?' });
    expect(input()).toHaveValue('');
    fireEvent.keyDown(input(), { key: 'Enter' });
    expect(useAgentStore.getState().outbox).toHaveLength(1);
  });

  it('shows the answer as plain text and counts it as seen', () => {
    render(<ChatPanel />);
    act(() => useAgentStore.getState().ask({ kind: 'chat', text: 'why?' }));
    const { id } = useAgentStore.getState().questions[0]!;
    act(() => useAgentStore.setState({ answers: { [id]: { id, text: '<b>no stock</b>', code: 'throw' } } }));
    expect(screen.getByText('<b>no stock</b>')).toBeInTheDocument();
    expect(screen.getByText('throw')).toBeInTheDocument();
    expect(useAgentStore.getState().chatSeen).toBe(1);
  });

  it('leaves questions about a route to the code panel, and shows what "this one" is', () => {
    act(() => useAgentStore.getState().ask({ kind: 'ask', routeId: 'r', text: 'about the route' }));
    useDebuggerStore.setState({ selection: { type: 'connection', endpoint: 'mock://db' } });
    render(<ChatPanel />);
    expect(screen.queryByText('about the route')).toBeNull();
    expect(screen.getByText(/mock:\/\/db/)).toBeInTheDocument();
  });
});
