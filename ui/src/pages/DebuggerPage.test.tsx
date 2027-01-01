import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { screen, waitFor } from '@testing-library/react';
import { DebuggerPage } from './DebuggerPage';
import { renderWithProviders } from '@/test/renderWithProviders';
import { installApiMock } from '@/test/mockApi';
import { useDebuggerStore } from '@/store/debuggerStore';

describe('DebuggerPage', () => {
  beforeEach(() => {
    useDebuggerStore.getState().clearMessages();
    useDebuggerStore.getState().setTracing(false);
    installApiMock();
  });
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('shows a loading state then the debugger toolbar and timeline', async () => {
    renderWithProviders(<DebuggerPage />);
    expect(screen.getByText('Loading routes…')).toBeInTheDocument();
    await waitFor(() => expect(screen.getByText('Start Tracing')).toBeInTheDocument());
    expect(screen.getByText('Clear')).toBeInTheDocument();
    expect(screen.getByLabelText('Timeline position')).toBeInTheDocument();
  });

  it('hears that recording stopped, also when nothing else changed', async () => {
    const answer = { messages: [], info: { size: 0, addVersion: 3, resetVersion: 4, capReached: true } };
    const other = globalThis.fetch;
    vi.stubGlobal('fetch', vi.fn((url: string, init?: RequestInit) => (url.startsWith('/camelbee/messages')
      ? Promise.resolve({ ok: true, status: 200, headers: new Headers(), text: async () => JSON.stringify(answer) })
      : other(url, init))));
    useDebuggerStore.setState({ addVersion: 3, resetVersion: 4, isTracing: true });
    renderWithProviders(<DebuggerPage />);
    await waitFor(() => expect(useDebuggerStore.getState().capReached).toBe(true));
  });
});
