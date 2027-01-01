import { vi } from 'vitest';
import { stopReading, type Recognition } from '@/utils/speech';

/** A microphone and a voice, which jsdom does not have. */
export function installFakeVoice(voices: Partial<SpeechSynthesisVoice>[] = []) {
  // what an earlier test left behind
  stopReading();
  const microphones: (Recognition & { say: (...words: string[]) => void })[] = [];
  const spoken: SpeechSynthesisUtterance[] = [];
  const cancel = vi.fn();
  const speak = vi.fn((u: SpeechSynthesisUtterance) => {
    spoken.push(u);
    u.onstart?.({} as SpeechSynthesisEvent);
  });

  class FakeRecognition implements Recognition {
    lang = '';
    continuous = false;
    interimResults = false;
    onresult: Recognition['onresult'] = null;
    onerror: Recognition['onerror'] = null;
    onend: Recognition['onend'] = null;
    start = vi.fn(() => void microphones.push(this));
    stop = vi.fn(() => this.onend?.());
    abort = vi.fn();
    say = (...words: string[]) => this.onresult?.({ results: words.map((transcript) => [{ transcript }]) });
  }
  class FakeUtterance {
    lang = '';
    voice = null;
    onstart: (() => void) | null = null;
    onend = null;
    onerror = null;
    constructor(public text: string) {}
  }
  vi.stubGlobal('isSecureContext', true);
  vi.stubGlobal('webkitSpeechRecognition', FakeRecognition);
  vi.stubGlobal('SpeechSynthesisUtterance', FakeUtterance);
  vi.stubGlobal('speechSynthesis', {
    getVoices: () => voices, speak, cancel,
  });
  return { microphones, spoken, speak, cancel, texts: () => spoken.map((u) => u.text) };
}
