import { act, fireEvent, screen } from '@testing-library/react';
import { beforeEach, describe, expect, it } from 'vitest';
import { ChatPanel } from './ChatPanel';
import { CodePanel } from './debugger/CodePanel';
import { WaterfallPanel } from './debugger/WaterfallPanel';
import { initialAgentState, useAgentStore } from '@/store/agentStore';
import { usePanelStore } from '@/store/panelStore';
import { useSettingsStore } from '@/store/settingsStore';
import { renderWithProviders } from '@/test/renderWithProviders';

const button = (name: string) => screen.getByRole('button', { name });

describe('maximizing a panel', () => {
  beforeEach(() => {
    useAgentStore.setState({ ...initialAgentState, enabled: true, codeEnabled: true });
    usePanelStore.setState({ maximized: null });
  });

  it('fills the page and comes back to the size the user had chosen', () => {
    useSettingsStore.getState().setWaterfallHeight(333);
    renderWithProviders(<WaterfallPanel onClose={() => {}} />);
    const panel = screen.getByTestId('waterfall-panel');
    expect(panel).toHaveStyle({ height: '333px' });

    fireEvent.click(button('Maximize waterfall'));
    expect(panel).toHaveClass('absolute', 'inset-0');
    expect(panel.style.height).toBe('');
    expect(screen.queryByTestId('waterfall-resize-handle')).toBeNull();

    fireEvent.click(button('Restore waterfall'));
    expect(panel).not.toHaveClass('absolute');
    expect(panel).toHaveStyle({ height: '333px' });
    expect(screen.getByTestId('waterfall-resize-handle')).toBeInTheDocument();
  });

  it('opens in its normal size again after it was closed', () => {
    useAgentStore.getState().openCode({ title: 'orders', routeIds: [] });
    renderWithProviders(<CodePanel />);
    fireEvent.click(button('Maximize code'));
    fireEvent.click(button('Close code panel'));
    expect(usePanelStore.getState().maximized).toBeNull();

    act(() => useAgentStore.getState().openCode({ title: 'orders', routeIds: [] }));
    expect(button('Maximize code')).toBeInTheDocument();
  });

  it('keeps what the user was typing in the chat', () => {
    useAgentStore.setState({ chatOpen: true });
    renderWithProviders(<ChatPanel />);
    fireEvent.change(screen.getByRole('textbox'), { target: { value: 'why is' } });
    fireEvent.click(button('Maximize chat'));
    expect(screen.getByTestId('chat-panel')).toHaveClass('absolute');
    expect(screen.getByRole('textbox')).toHaveValue('why is');
  });

  it('allows only one maximized panel', () => {
    useAgentStore.setState({ chatOpen: true });
    renderWithProviders(<><WaterfallPanel onClose={() => {}} /><ChatPanel /></>);
    fireEvent.click(button('Maximize waterfall'));
    fireEvent.click(button('Maximize chat'));
    expect(button('Maximize waterfall')).toBeInTheDocument();
    expect(button('Restore chat')).toBeInTheDocument();
  });
});
