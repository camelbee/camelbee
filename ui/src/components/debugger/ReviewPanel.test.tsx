import { fireEvent, screen } from '@testing-library/react';
import { beforeEach, describe, expect, it } from 'vitest';
import { ReviewPanel } from './ReviewPanel';
import type { LinkAnswer, Review } from '@/api/agent';
import { initialAgentState, useAgentStore } from '@/store/agentStore';
import { useDebuggerStore } from '@/store/debuggerStore';
import { renderWithProviders } from '@/test/renderWithProviders';

const review: Review = {
  id: 7,
  title: 'Orders',
  steps: [
    { title: 'Stores once', text: 'Can it be stored <b>twice</b>?', routeId: 'storeRoute', designDocument: 'HLD 3.2', designText: 'Exactly once.' },
    { title: 'Cancel', text: 'The design asks for this' },
    { title: 'timerRoute', routeId: 'timerRoute', leftOut: true },
  ],
};
const on: LinkAnswer = { enabled: true, codeEnabled: true, agentActive: true };
const store = () => useAgentStore.getState();
const states = [{ hasRun: true, hasFailed: false }, {}, { hasRun: false, hasFailed: false }];

describe('ReviewPanel', () => {
  beforeEach(() => {
    useAgentStore.setState({ ...initialAgentState, reviewOpen: true });
    store().receive({ ...on, review, reviewState: { id: 7, steps: states } }, true);
  });

  it('shows what to check, the design and what CamelBee knows, with the route next to it', () => {
    renderWithProviders(<ReviewPanel />);
    expect(screen.getByText('Can it be stored <b>twice</b>?')).toBeInTheDocument();
    expect(screen.getByTestId('step-design')).toHaveTextContent('HLD 3.2');
    expect(screen.getByTestId('step-design')).toHaveTextContent('Exactly once.');
    expect(screen.getByTestId('review-facts')).toHaveTextContent('No error was recorded here yet');
    expect(store().codeTarget).toEqual({ title: 'storeRoute', routeIds: ['storeRoute'], tab: 'route' });
    expect(useDebuggerStore.getState().highlightedRouteId).toBe('storeRoute');

    fireEvent.click(screen.getByText('Next'));
    expect(screen.getByTestId('review-facts')).toHaveTextContent('named no route');
    expect(store().codeTarget).toBeNull();

    fireEvent.click(screen.getByText('Next'));
    expect(screen.getByTestId('review-facts')).toHaveTextContent('left this route out');
    expect(screen.getByTestId('review-facts')).toHaveTextContent('No recorded message');
    expect(screen.getByText('Next')).toBeDisabled();
  });

  it('goes on to the next step that is still open, and says when all are done', () => {
    renderWithProviders(<ReviewPanel />);
    fireEvent.click(screen.getByText('Next'));
    fireEvent.click(screen.getByText('Looks good'));
    expect(screen.getByRole('heading')).toHaveTextContent('timerRoute');
    fireEvent.click(screen.getByText('Looks good'));
    expect(screen.getByRole('heading')).toHaveTextContent('Stores once');
    expect(screen.getByTestId('review-progress')).toHaveTextContent('2 of 3 looked at');
    fireEvent.click(screen.getByText('Looks good'));
    expect(screen.getByTestId('review-progress')).toHaveTextContent('You looked at everything');
    expect(store().marks).toEqual([1, 2, 0].map((step) => ({ review: 7, step, status: 'good', comment: undefined })));

    fireEvent.click(screen.getByText('Undo'));
    expect(store().marks[3]).toMatchObject({ step: 0, status: null });
    expect(screen.getByText('Looks good')).toBeInTheDocument();
  });

  it('asks what is wrong, and can tell the agent', () => {
    renderWithProviders(<ReviewPanel />);
    fireEvent.click(screen.getByText('Not OK…'));
    expect(screen.getByText('Save')).toBeDisabled();
    fireEvent.change(screen.getByLabelText('What is not OK'), { target: { value: ' No unique key ' } });
    fireEvent.click(screen.getByText('Save and tell the agent'));
    expect(store().marks).toEqual([{ review: 7, step: 0, status: 'problem', comment: 'No unique key' }]);
    expect(store().outbox).toEqual([expect.objectContaining({
      kind: 'chat', routeId: 'storeRoute', text: 'In the review I found a problem in step 1, “Stores once”: No unique key',
    })]);
    expect(store().chatOpen).toBe(true);
    expect(screen.getByTestId('review-progress')).toHaveTextContent('1 not OK');
  });

  it('remembers what was said when the application restarts', () => {
    store().mark(0, 'problem', 'No unique key');
    store().receive(on, true);
    renderWithProviders(<ReviewPanel />);
    expect(screen.getByText(/This review is gone/)).toBeInTheDocument();
    fireEvent.click(screen.getByText('Ask to start it again'));
    expect(store().outbox[0]!.text).toContain('start_review');
  });

  it('shows the earlier mark, but does not count it', () => {
    store().mark(0, 'good');
    store().receive({ ...on, review: { ...review, id: 8 }, reviewState: { id: 8, steps: states } }, true);
    renderWithProviders(<ReviewPanel />);
    expect(screen.getByText(/In an earlier review you said: looks good/)).toBeInTheDocument();
    expect(screen.getByTestId('review-progress')).toHaveTextContent('0 of 3 looked at');
    expect(store().marks).toEqual([]);
  });

  it('offers to ask for a review when there is none', () => {
    useAgentStore.setState({ ...initialAgentState, enabled: true, reviewOpen: true });
    renderWithProviders(<ReviewPanel />);
    expect(screen.getByText('Ask for a review')).toBeDisabled();
    expect(screen.getByText(/No AI agent seen recently/)).toBeInTheDocument();
  });
});
