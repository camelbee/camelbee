import { act, fireEvent, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PAUSE_MS, TutorialPanel } from './TutorialPanel';
import { ChatPanel } from '@/components/ChatPanel';
import type { LinkAnswer, Tutorial } from '@/api/agent';
import { initialAgentState, useAgentStore } from '@/store/agentStore';
import { useDebuggerStore } from '@/store/debuggerStore';
import { useSettingsStore } from '@/store/settingsStore';
import { useSpeechStore } from '@/store/speechStore';
import { installFakeVoice } from '@/test/fakeVoice';
import { renderWithProviders } from '@/test/renderWithProviders';

const tutorial: Tutorial = {
  id: 5,
  title: 'Orders',
  steps: [
    { title: 'What it is for', text: 'It stores <b>orders</b>.' },
    {
      title: 'An order comes in', text: 'It checks the order.', routeId: 'orderRoute', designDocument: 'HLD 2', designText: 'Check first.',
      message: { id: 12, type: 'REQUEST', endpoint: 'direct:store', body: '{"id":4711}' },
    },
    { title: 'The end', text: 'It answers.', routeId: 'storeRoute', code: 'weaveById("store")', codeTitle: 'OrderTest.java' },
  ],
  notExplained: ['retryRoute'],
};
const on: LinkAnswer = { enabled: true, codeEnabled: true, voiceEnabled: true, agentActive: true };
const store = () => useAgentStore.getState();
const heading = () => screen.getByRole('heading').textContent;
const wait = (ms: number) => act(() => vi.advanceTimersByTime(ms));

describe('TutorialPanel', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    useAgentStore.setState({ ...initialAgentState, tutorialOpen: true });
    useSettingsStore.setState({ readAloud: false });
    useSpeechStore.setState({ readingAnswer: false, readingTutorial: false, writing: false });
    store().receive({ ...on, tutorial }, true);
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('explains step by step, with the route, the design and a real message', () => {
    renderWithProviders(<TutorialPanel />);
    expect(screen.getByText('It stores <b>orders</b>.')).toBeInTheDocument();
    expect(screen.queryByTestId('tutorial-code')).toBeNull();
    expect(store().codeTarget).toBeNull();
    expect(screen.getByText('Previous')).toBeDisabled();
    // there is no voice in this browser
    expect(screen.queryByLabelText('Read aloud')).toBeNull();

    fireEvent.click(screen.getByText('Next'));
    expect(store().codeTarget?.routeIds).toEqual(['orderRoute']);
    expect(useDebuggerStore.getState().highlightedRouteId).toBe('orderRoute');
    expect(screen.getByTestId('step-design')).toHaveTextContent('Check first.');
    expect(screen.getByTestId('tutorial-message')).toHaveTextContent('{"id":4711}');
    fireEvent.click(screen.getByText('Show it in the diagram'));
    expect(store().pending).toMatchObject({ what: 'message', messageId: 12 });
  });

  it('ends with the routes nobody explained, and leads to the review', () => {
    renderWithProviders(<TutorialPanel />);
    act(() => store().openTutorialStep(2));
    expect(screen.getByTestId('tutorial-end')).toHaveTextContent('not explained: retryRoute');
    expect(screen.getByTestId('tutorial-code')).toHaveTextContent('OrderTest.java (as sent by the agent)weaveById("store")');
    expect(screen.queryByText('Looks good')).toBeNull();
    fireEvent.click(screen.getByText('Go to the review'));
    expect(store()).toMatchObject({ reviewOpen: true, tutorialOpen: false });
  });

  it('stays when the application restarts, and gives way to a new one', () => {
    act(() => store().openTutorialStep(1));
    store().receive(on, true);
    expect(store()).toMatchObject({ tutorial, tutorialStep: 1 });
    store().receive({ ...on, tutorial: { ...tutorial, id: 6 } }, true);
    expect(store().tutorialStep).toBe(0);
  });

  it('asks for a tutorial when there is none', () => {
    useAgentStore.setState({ tutorial: null });
    renderWithProviders(<TutorialPanel />);
    fireEvent.click(screen.getByText('Ask for a tutorial'));
    expect(store().outbox[0]!.text).toContain('start_tutorial');
  });

  describe('with a voice', () => {
    let voice: ReturnType<typeof installFakeVoice>;
    const readToTheEnd = () => {
      for (let u = voice.spoken[voice.spoken.length - 1]!, last; u !== last; last = u, u = voice.spoken[voice.spoken.length - 1]!) {
        act(() => u.onend?.({} as SpeechSynthesisEvent));
      }
    };
    beforeEach(() => {
      voice = installFakeVoice();
    });

    it('reads a step only when the user wants that, and stops when it is closed', () => {
      renderWithProviders(<TutorialPanel />);
      expect(voice.speak).not.toHaveBeenCalled();
      fireEvent.click(screen.getByLabelText('Read aloud'));
      expect(voice.texts()).toEqual(['What it is for.']);
      expect(useSpeechStore.getState().readingTutorial).toBe(true);
      fireEvent.click(screen.getByLabelText('Close tutorial'));
      expect(voice.cancel).toHaveBeenCalled();
      expect(useSpeechStore.getState().readingTutorial).toBe(false);
    });

    it('goes on by itself after reading, but not after it was stopped', () => {
      renderWithProviders(<TutorialPanel />);
      fireEvent.click(screen.getByLabelText('Read aloud'));
      readToTheEnd();
      wait(PAUSE_MS * 2);
      expect(heading()).toBe('What it is for');

      fireEvent.click(screen.getByLabelText('Go on by itself'));
      wait(PAUSE_MS);
      expect(heading()).toBe('An order comes in');
      fireEvent.click(screen.getByText('Stop reading'));
      wait(PAUSE_MS * 2);
      expect(heading()).toBe('An order comes in');
      fireEvent.click(screen.getByText('Read again'));
      readToTheEnd();
      wait(PAUSE_MS);
      expect(heading()).toBe('The end');
      readToTheEnd();
      wait(PAUSE_MS * 2);
      expect(heading()).toBe('The end');
    });

    it('waits while the user writes and until the question is answered', () => {
      useAgentStore.setState({ chatOpen: true });
      renderWithProviders(<><TutorialPanel /><ChatPanel /></>);
      fireEvent.click(screen.getByLabelText('Read aloud'));
      fireEvent.click(screen.getByLabelText('Go on by itself'));
      readToTheEnd();
      fireEvent.change(screen.getByRole('textbox'), { target: { value: 'Why?' } });
      wait(PAUSE_MS * 2);
      fireEvent.submit(screen.getByRole('textbox').closest('form')!);
      wait(PAUSE_MS * 2);
      expect(heading()).toBe('What it is for');

      act(() => store().receive({ ...on, answers: [{ id: store().questions[0]!.id, text: 'Because.' }] }, true));
      expect(useSpeechStore.getState().readingAnswer).toBe(true);
      wait(PAUSE_MS * 2);
      expect(heading()).toBe('What it is for');
      readToTheEnd();
      wait(PAUSE_MS);
      expect(heading()).toBe('An order comes in');
    });

    it('goes on reading when the chat is closed', () => {
      useAgentStore.setState({ chatOpen: true });
      renderWithProviders(<><TutorialPanel /><ChatPanel /></>);
      fireEvent.click(screen.getByLabelText('Read aloud'));
      voice.cancel.mockClear();
      fireEvent.click(screen.getByLabelText('Close chat'));
      expect(voice.cancel).not.toHaveBeenCalled();
      expect(useSpeechStore.getState().readingTutorial).toBe(true);
    });
  });
});
