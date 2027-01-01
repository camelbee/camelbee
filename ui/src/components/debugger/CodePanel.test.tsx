import { act, fireEvent, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { CodePanel } from './CodePanel';
import { describeScreen } from '@/hooks/useAgentLink';
import { initialAgentState, useAgentStore } from '@/store/agentStore';
import { renderWithProviders } from '@/test/renderWithProviders';

const open = (routeIds = ['orderRoute']) => {
  useAgentStore.getState().openCode({ title: 'orders', routeIds });
  return renderWithProviders(<CodePanel />);
};

describe('CodePanel', () => {
  beforeEach(() => {
    useAgentStore.setState({ ...initialAgentState, enabled: true, codeEnabled: true });
    vi.stubGlobal('fetch', vi.fn(async (_url: string, init: RequestInit) => {
      const { routeId } = JSON.parse(init.body as string) as { routeId: string };
      return {
        ok: true,
        status: 200,
        text: async () => JSON.stringify({
          routeId,
          format: 'yaml',
          code: `id: ${routeId}`,
          settings: [{ key: 'shop.queue', value: 'orders' }, { key: 'shop.password', value: '***' }, { key: 'shop.x', value: null }],
        }),
      };
    }));
  });
  afterEach(() => vi.unstubAllGlobals());

  it('shows nothing until a box is chosen', () => {
    renderWithProviders(<CodePanel />);
    expect(screen.queryByTestId('code-panel')).toBeNull();
  });

  it('shows the route first, then its settings', async () => {
    open();
    expect(await screen.findByText('id: orderRoute')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('tab', { name: 'Settings' }));
    expect(screen.getByText('shop.queue')).toBeInTheDocument();
    expect(screen.getByText('***')).toBeInTheDocument();
    expect(screen.getByText('not set')).toBeInTheDocument();
    fireEvent.click(screen.getByLabelText('Close code panel'));
    expect(useAgentStore.getState().codeTarget).toBeNull();
  });

  it('lets the user choose between the routes that call a backend', async () => {
    open(['first', 'second']);
    expect(await screen.findByText('id: first')).toBeInTheDocument();
    fireEvent.change(screen.getByLabelText('Called by'), { target: { value: 'second' } });
    expect(await screen.findByText('id: second')).toBeInTheDocument();
    // the agent hears about the one on the screen
    expect(describeScreen('/debugger').selected).toEqual({ type: 'route', routeId: 'second' });
  });

  it('says so when the code cannot be loaded', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => ({ ok: false, status: 404, statusText: 'Not Found', text: async () => '' })));
    open();
    expect(await screen.findByText(/Could not load the code: 404/)).toBeInTheDocument();
  });

  it('keeps the parts that need an agent grey until one is active', () => {
    open();
    expect(screen.getByRole('tab', { name: 'Java class' })).toBeDisabled();
    expect(screen.getByRole('tab', { name: 'Ask the agent' })).toBeDisabled();
    act(() => useAgentStore.setState({ agentActive: true }));
    expect(screen.getByRole('tab', { name: 'Java class' })).toBeEnabled();
  });

  it('leaves these parts out when agents are switched off', () => {
    useAgentStore.setState({ enabled: false });
    open();
    expect(screen.queryByRole('tab', { name: 'Java class' })).toBeNull();
    expect(screen.getByRole('tab', { name: 'Route' })).toBeInTheDocument();
  });

  it('asks for the Java class once and shows the answer', () => {
    useAgentStore.setState({ agentActive: true });
    open();
    fireEvent.click(screen.getByRole('tab', { name: 'Java class' }));
    fireEvent.click(screen.getByRole('button', { name: 'Ask for the Java class' }));
    expect(screen.getByText(/Waiting for the agent/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Ask for the Java class' })).toBeNull();

    const { id } = useAgentStore.getState().questions[0]!;
    act(() => useAgentStore.setState({ answers: { [id]: { id, title: 'OrderRoute.java', code: '<script>class A</script>' } } }));
    expect(screen.getByText('From the AI agent: OrderRoute.java')).toBeInTheDocument();
    expect(screen.getByText('<script>class A</script>')).toBeInTheDocument();
  });

  it('does not wait for an answer for ever', () => {
    act(() => useAgentStore.setState({ agentActive: true }));
    open();
    fireEvent.click(screen.getByRole('tab', { name: 'Java class' }));
    fireEvent.click(screen.getByRole('button', { name: 'Ask for the Java class' }));
    expect(screen.queryByRole('button', { name: 'Ask for the Java class' })).toBeNull();
    act(() => useAgentStore.setState((s) => ({ questions: s.questions.map((q) => ({ ...q, at: Date.now() - 11 * 60 * 1000 })) })));
    expect(screen.getByText(/No answer came for a while/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Ask for the Java class' })).toBeInTheDocument();
  });

  it('tells how far the agent is', () => {
    useAgentStore.setState({ agentActive: true });
    open();
    fireEvent.click(screen.getByRole('tab', { name: 'Java class' }));
    fireEvent.click(screen.getByRole('button', { name: 'Ask for the Java class' }));
    const { id } = useAgentStore.getState().questions[0]!;
    act(() => useAgentStore.setState({ agentListening: true }));
    expect(screen.getByText('Sending…')).toBeInTheDocument();
    act(() => useAgentStore.setState({ read: [id] }));
    expect(screen.getByText('The agent is working on it…')).toBeInTheDocument();
  });

  it('asks the agent to make the change it suggested', () => {
    useAgentStore.setState({ agentActive: true });
    useAgentStore.getState().addSource('orderRoute', { title: 'OrderRoute.java', code: 'a\nb', failingFrom: 2, suggestion: 'a\nc' });
    open();
    fireEvent.click(screen.getByRole('tab', { name: 'Java class' }));
    fireEvent.click(screen.getByText(/Suggested change/));
    fireEvent.click(screen.getByText('Ask to make this change'));
    expect(useAgentStore.getState().outbox).toEqual([
      expect.objectContaining({ kind: 'ask', routeId: 'orderRoute', text: 'Please make the change you suggested in OrderRoute.java.' }),
    ]);
    expect(screen.getByRole('tab', { name: 'Ask the agent' })).toHaveAttribute('aria-selected', 'true');
  });

  it('sends a question about the route', () => {
    useAgentStore.setState({ agentActive: true });
    open();
    fireEvent.click(screen.getByRole('tab', { name: 'Ask the agent' }));
    expect(screen.getByRole('button', { name: 'Ask' })).toBeDisabled();
    fireEvent.change(screen.getByLabelText('Question about this route'), { target: { value: ' why? ' } });
    fireEvent.click(screen.getByRole('button', { name: 'Ask' }));
    expect(useAgentStore.getState().outbox[0]).toMatchObject({ kind: 'ask', routeId: 'orderRoute', text: 'why?' });
    expect(screen.getByLabelText('Question about this route')).toHaveValue('');
  });
});
