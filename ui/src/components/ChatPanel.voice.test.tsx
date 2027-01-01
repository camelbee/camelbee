import { act, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ChatPanel } from './ChatPanel';
import { initialAgentState, useAgentStore } from '@/store/agentStore';
import { useSettingsStore } from '@/store/settingsStore';
import { NOBODY_MS, SILENCE_MS } from '@/hooks/useKeepListening';
import { installFakeVoice } from '@/test/fakeVoice';

const input = () => screen.getByLabelText('Message to the agent');
const microphone = () => screen.getByRole('button', { name: 'Speak' });
let fake: ReturnType<typeof installFakeVoice>;

function answer(text: string | null, code?: string) {
  act(() => useAgentStore.getState().ask({ kind: 'chat', text: 'why?' }));
  const { id } = useAgentStore.getState().questions.slice(-1)[0]!;
  act(() => useAgentStore.setState((s) => ({ answers: { ...s.answers, [id]: { id, text, code } } })));
}

describe('voice in the chat', () => {
  beforeEach(() => {
    fake = installFakeVoice();
    useAgentStore.setState({ ...initialAgentState, enabled: true, chatOpen: true, voiceEnabled: true });
    useSettingsStore.setState({ microphoneAccepted: true, readAloud: false, voiceLanguage: '' });
  });
  afterEach(() => vi.unstubAllGlobals());

  it('is not offered when the administrator or the browser does not allow it', () => {
    useAgentStore.setState({ voiceEnabled: false });
    const { unmount } = render(<ChatPanel />);
    expect(screen.queryByRole('button', { name: 'Speak' })).toBeNull();
    expect(screen.queryByLabelText('Read answers aloud')).toBeNull();
    unmount();
    vi.unstubAllGlobals();
    useAgentStore.setState({ voiceEnabled: true });
    render(<ChatPanel />);
    expect(screen.queryByRole('button', { name: 'Speak' })).toBeNull();
    expect(screen.queryByLabelText('Read answers aloud')).toBeNull();
  });

  it('explains first where the voice goes, and does not listen before the user agrees', () => {
    useSettingsStore.setState({ microphoneAccepted: false });
    render(<ChatPanel />);
    fireEvent.click(microphone());
    expect(screen.getByTestId('microphone-notice')).toHaveTextContent('send the sound to their maker');
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(fake.microphones).toHaveLength(0);
    expect(useSettingsStore.getState().microphoneAccepted).toBe(false);

    fireEvent.click(microphone());
    fireEvent.click(screen.getByRole('button', { name: 'Use the microphone' }));
    expect(fake.microphones).toHaveLength(1);
    expect(screen.queryByTestId('microphone-notice')).toBeNull();
    expect(useSettingsStore.getState().microphoneAccepted).toBe(true);
  });

  it('adds the words to the text, and sends only when the user says so', () => {
    useSettingsStore.setState({ voiceLanguage: 'nl-NL' });
    render(<ChatPanel />);
    fireEvent.change(input(), { target: { value: 'Hello,' } });
    fireEvent.click(microphone());
    expect(fake.microphones[0]!.lang).toBe('nl-NL');
    act(() => fake.microphones[0]!.say('why is', ' this one slow'));
    expect(input()).toHaveValue('Hello, why is this one slow');
    fireEvent.click(microphone());
    expect(microphone()).toHaveAttribute('aria-pressed', 'false');
    expect(useAgentStore.getState().outbox).toHaveLength(0);
    fireEvent.click(screen.getByRole('button', { name: 'Send' }));
    expect(useAgentStore.getState().outbox[0]!.text).toBe('Hello, why is this one slow');
  });

  it('switches the microphone off when the user sends, types, closes the chat or leaves the page', () => {
    render(<ChatPanel />);
    const listen = () => {
      fireEvent.click(microphone());
      expect(microphone()).toHaveAttribute('aria-pressed', 'true');
      return fake.microphones.slice(-1)[0]!;
    };
    let used = listen();
    act(() => used.say('why'));
    fireEvent.keyDown(input(), { key: 'Enter' });
    expect(used.abort).toHaveBeenCalled();
    // a late word must not come back into the empty box
    act(() => used.say('why again'));
    expect(input()).toHaveValue('');

    used = listen();
    fireEvent.change(input(), { target: { value: 'typed' } });
    expect(used.abort).toHaveBeenCalled();

    used = listen();
    vi.spyOn(document, 'hidden', 'get').mockReturnValueOnce(true);
    act(() => void document.dispatchEvent(new Event('visibilitychange')));
    expect(used.stop).toHaveBeenCalled();

    used = listen();
    act(() => useAgentStore.getState().setChatOpen(false));
    expect(used.abort).toHaveBeenCalled();
  });

  it('tells why the microphone does not work', () => {
    render(<ChatPanel />);
    fireEvent.click(microphone());
    act(() => {
      fake.microphones[0]!.onerror!({ error: 'not-allowed' });
      fake.microphones[0]!.onend!();
    });
    expect(screen.getByRole('status')).toHaveTextContent('does not allow the microphone');
  });

  it('reads only new answers, without the code, and only when switched on', () => {
    render(<ChatPanel />);
    answer('Old answer.');
    expect(fake.spoken).toHaveLength(0);
    fireEvent.click(screen.getByLabelText('Read answers aloud'));
    expect(fake.spoken).toHaveLength(0);
    answer('There is no stock.', 'throw new OutOfStock()');
    answer(null, 'class A {}');
    expect(fake.texts()).toEqual(['There is no stock.']);
  });

  it('switches the microphone off when an answer is read, or it would hear that', () => {
    useSettingsStore.setState({ readAloud: true });
    render(<ChatPanel />);
    fireEvent.click(microphone());
    act(() => fake.microphones[0]!.say('my words'));
    answer('Because of that.');
    expect(fake.microphones[0]!.abort).toHaveBeenCalled();
    expect(input()).toHaveValue('my words');
  });

  it('ends the reading also when an answer without words came in between', () => {
    useSettingsStore.setState({ readAloud: true });
    render(<ChatPanel />);
    answer('Because of that.');
    answer('```\ncode\n```');
    act(() => fake.spoken[0]!.onend?.({} as SpeechSynthesisEvent));
    expect(screen.queryByText('Stop reading')).toBeNull();
  });

  it('does not read old answers after a reload', () => {
    useSettingsStore.setState({ readAloud: true });
    useAgentStore.setState({ questions: [{ id: 'a-1', kind: 'chat', text: 'q' }], answers: { 'a-1': { id: 'a-1', text: 'Old.' } } });
    render(<ChatPanel />);
    expect(fake.spoken).toHaveLength(0);
  });

  it('stops reading with the button, by itself at the end, and when the user speaks or closes the chat', () => {
    useSettingsStore.setState({ readAloud: true });
    render(<ChatPanel />);
    const stopButton = () => screen.queryByRole('button', { name: 'Stop reading' });
    answer('One.');
    fireEvent.click(stopButton()!);
    expect(stopButton()).toBeNull();

    answer('Two.');
    const old = fake.spoken.slice(-1)[0]!;
    answer('Three.');
    act(() => old.onend!({} as SpeechSynthesisEvent));
    expect(stopButton()).not.toBeNull();
    act(() => fake.spoken.slice(-1)[0]!.onend!({} as SpeechSynthesisEvent));
    expect(stopButton()).toBeNull();

    answer('Four.');
    fake.cancel.mockClear();
    fireEvent.click(microphone());
    expect(fake.cancel).toHaveBeenCalled();
    answer('Five.');
    fake.cancel.mockClear();
    act(() => useAgentStore.getState().setChatOpen(false));
    expect(fake.cancel).toHaveBeenCalled();
    answer('Six.');
    expect(fake.texts()).not.toContain('Six.');
  });
});

describe('keep listening', () => {
  const box = () => screen.getByLabelText('Keep listening');
  const last = () => fake.microphones.slice(-1)[0]!;
  const wait = (ms: number) => act(() => void vi.advanceTimersByTime(ms));
  const sent = () => useAgentStore.getState().outbox.map((q) => q.text);

  beforeEach(() => {
    vi.useFakeTimers();
    fake = installFakeVoice();
    useAgentStore.setState({ ...initialAgentState, enabled: true, chatOpen: true, voiceEnabled: true });
    useSettingsStore.setState({ microphoneAccepted: true, keepListeningAccepted: true, readAloud: true, voiceLanguage: '' });
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('explains first that everybody nearby is heard, also to who used the microphone before', () => {
    useSettingsStore.setState({ keepListeningAccepted: false });
    render(<ChatPanel />);
    fireEvent.click(box());
    expect(screen.getByTestId('microphone-notice')).toHaveTextContent('everybody who talks near you');
    expect(fake.microphones).toHaveLength(0);
    expect(box()).not.toBeChecked();
    fireEvent.click(screen.getByRole('button', { name: 'Use the microphone' }));
    expect(box()).toBeChecked();
    expect(fake.microphones).toHaveLength(1);
  });

  it('sends after a silence, and listens again without the old words', () => {
    render(<ChatPanel />);
    fireEvent.click(box());
    act(() => last().say('why is'));
    wait(SILENCE_MS - 100);
    act(() => last().say('why is', ' this slow'));
    wait(SILENCE_MS - 100);
    expect(sent()).toEqual([]);
    wait(100);
    expect(sent()).toEqual(['why is this slow']);
    expect(input()).toHaveValue('');
    wait(1000);
    expect(fake.microphones).toHaveLength(2);
    act(() => last().say('and now'));
    wait(SILENCE_MS);
    expect(sent()).toEqual(['why is this slow', 'and now']);
  });

  it('goes on when the browser ends the recognition, and keeps the words', () => {
    render(<ChatPanel />);
    fireEvent.click(box());
    act(() => {
      last().onerror!({ error: 'no-speech' });
      last().onend!();
    });
    wait(1000);
    expect(fake.microphones).toHaveLength(2);
    act(() => last().say('one'));
    act(() => last().onend!());
    wait(1000);
    act(() => last().say('two'));
    expect(input()).toHaveValue('one two');
  });

  it('does not hear the answer that is read', () => {
    render(<ChatPanel />);
    fireEvent.click(box());
    const before = last();
    answer('There is no stock.');
    expect(before.abort).toHaveBeenCalled();
    wait(5000);
    expect(last()).toBe(before);
    expect(screen.getByRole('status')).toHaveTextContent('until the reading is done');
    act(() => fake.spoken[0]!.onend!({} as SpeechSynthesisEvent));
    wait(1000);
    expect(last()).not.toBe(before);
  });

  it('never sends typed text by itself', () => {
    render(<ChatPanel />);
    fireEvent.click(box());
    fireEvent.change(input(), { target: { value: 'half a sen' } });
    wait(SILENCE_MS * 3);
    expect(sent()).toEqual([]);
    expect(fake.microphones).toHaveLength(1);
    fireEvent.keyDown(input(), { key: 'Enter' });
    wait(1000);
    expect(fake.microphones).toHaveLength(2);
  });

  it('forgets the words with "Don’t send"', () => {
    render(<ChatPanel />);
    fireEvent.click(box());
    act(() => last().say('private'));
    fireEvent.click(screen.getByRole('button', { name: 'Don’t send' }));
    wait(SILENCE_MS * 2);
    expect(sent()).toEqual([]);
    expect(input()).toHaveValue('');
    expect(fake.microphones).toHaveLength(2);
  });

  it('is silent while the browser tab is hidden', () => {
    render(<ChatPanel />);
    fireEvent.click(box());
    const hidden = vi.spyOn(document, 'hidden', 'get').mockReturnValue(true);
    act(() => void document.dispatchEvent(new Event('visibilitychange')));
    wait(5000);
    expect(fake.microphones).toHaveLength(1);
    hidden.mockReturnValue(false);
    act(() => void document.dispatchEvent(new Event('visibilitychange')));
    wait(1000);
    expect(fake.microphones).toHaveLength(2);
    hidden.mockRestore();
  });

  it('switches off with the box, the microphone, a problem, a closed chat, and when nobody is there', () => {
    render(<ChatPanel />);
    const on = () => {
      fireEvent.click(box());
      expect(box()).toBeChecked();
    };
    const expectOff = () => {
      const count = fake.microphones.length;
      wait(5000);
      expect(box()).not.toBeChecked();
      expect(fake.microphones).toHaveLength(count);
    };
    on();
    fireEvent.click(box());
    expectOff();
    on();
    fireEvent.click(microphone());
    expectOff();
    on();
    act(() => {
      last().onerror!({ error: 'not-allowed' });
      last().onend!();
    });
    expectOff();
    expect(screen.getByRole('status')).toHaveTextContent('does not allow the microphone');
    on();
    wait(NOBODY_MS);
    expectOff();
    on();
    act(() => useAgentStore.getState().setChatOpen(false));
    act(() => useAgentStore.getState().setChatOpen(true));
    expectOff();
  });
});
