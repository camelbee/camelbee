import { afterEach, describe, expect, it, vi } from 'vitest';
import { canListen, canReadAloud, describeProblem, newRecognition, partsToRead, pickVoice, readAloud, stopReading, voiceLanguage, voicesFor } from './speech';
import { installFakeVoice } from '@/test/fakeVoice';

afterEach(() => vi.unstubAllGlobals());

describe('speech', () => {
  it('is not offered where the browser cannot do it', () => {
    expect([canListen(), canReadAloud(), newRecognition()]).toEqual([false, false, null]);
    installFakeVoice();
    expect([canListen(), canReadAloud()]).toEqual([true, true]);
    // plain http on another computer
    vi.stubGlobal('isSecureContext', false);
    expect([canListen(), canReadAloud(), newRecognition()]).toEqual([false, true, null]);
  });

  it('reads the explanation without code, addresses and signs', () => {
    expect(partsToRead('## Why\n**No stock** in `db`. See [the docs](http://x/y) or https://a.b/c now.\n```java\nthrow e;\n```\n---\nDone!'))
      .toEqual(['Why', 'No stock in db.', 'See the docs or now.', 'Done!']);
    expect(partsToRead('```\nonly code')).toEqual([]);
  });

  it('cuts a long sentence between words, and one long word anywhere', () => {
    const text = 'word '.repeat(100).trim();
    const parts = partsToRead(text);
    expect(parts.every((p) => p.length <= 180)).toBe(true);
    expect(parts.join(' ')).toBe(text);
    expect(partsToRead('x'.repeat(400)).join('')).toBe('x'.repeat(400));
  });

  it('prefers a voice of this computer in the right language', () => {
    const voices = [
      { name: 'online', lang: 'en-US', localService: false, default: true },
      { name: 'british', lang: 'en_GB', localService: true, default: false },
      { name: 'dutch', lang: 'nl-NL', localService: true, default: false },
    ];
    const fake = installFakeVoice(voices);
    readAloud('a', 'en-US', '', 'answer', () => {});
    readAloud('b', 'nl-NL', '', 'answer', () => {});
    readAloud('c', 'fr-FR', '', 'answer', () => {});
    fake.spoken[0]!.onend!({} as SpeechSynthesisEvent);
    fake.spoken[1]!.onend!({} as SpeechSynthesisEvent);
    expect(fake.spoken.map((u) => u.voice?.name)).toEqual(['british', 'dutch', undefined]);
    expect(fake.spoken[2]!.lang).toBe('fr-FR');
  });

  it('uses the chosen voice, unless it speaks another language', () => {
    installFakeVoice([
      { voiceURI: 'online', lang: 'en-US', localService: false },
      { voiceURI: 'british', lang: 'en_GB', localService: true },
      { voiceURI: 'american', lang: 'en-US', localService: true },
      { voiceURI: 'dutch', lang: 'nl-NL', localService: true },
    ]);
    expect(voicesFor('en-US').map((v) => v.voiceURI)).toEqual(['american', 'british', 'online']);
    expect(pickVoice('en-US', 'online')?.voiceURI).toBe('online');
    expect(pickVoice('en-US', 'dutch')?.voiceURI).toBe('american');
    expect(pickVoice('en-US')?.voiceURI).toBe('american');
  });

  it('tells once that it is ready, also when nothing can be read', () => {
    const fake = installFakeVoice();
    const end = vi.fn();
    expect(readAloud('One. Two.', 'en-US', '', 'answer', end)).toBe(true);
    expect(fake.texts()).toEqual(['One.']);
    fake.spoken[0]!.onend!({} as SpeechSynthesisEvent);
    expect(end).not.toHaveBeenCalled();
    fake.spoken[1]!.onend!({} as SpeechSynthesisEvent);
    expect(end).toHaveBeenCalledOnce();
    expect(readAloud('---', 'en-US', '', 'answer', end)).toBe(false);
  });

  it('says a part again when the browser does not start it, and goes on after three times', () => {
    vi.useFakeTimers();
    const fake = installFakeVoice([{ voiceURI: 'a', lang: 'en-US', localService: true }]);
    const end = vi.fn();
    const silent = (u: SpeechSynthesisUtterance) => void fake.spoken.push(u);
    readAloud('One. Two. Three.', 'en-US', '', 'answer', end);
    fake.speak.mockImplementationOnce(silent);
    fake.spoken[0]!.onend!({} as SpeechSynthesisEvent);
    fake.cancel.mockClear();
    vi.advanceTimersByTime(2000);
    expect(fake.cancel).toHaveBeenCalledOnce();
    expect(fake.texts()).toEqual(['One.', 'Two.', 'Two.']);
    // the cancelled one tells late that it ended
    fake.spoken[1]!.onerror!({} as SpeechSynthesisErrorEvent);
    expect(fake.spoken).toHaveLength(3);

    fake.speak.mockImplementation(silent);
    fake.spoken[2]!.onend!({} as SpeechSynthesisEvent);
    vi.advanceTimersByTime(10_000);
    expect(fake.texts().slice(3)).toEqual(['Three.', 'Three.', 'Three.']);
    expect(end).toHaveBeenCalledOnce();
    vi.useRealTimers();
  });

  it('goes on when a part never ends, and tells everybody who waits when it is stopped', () => {
    vi.useFakeTimers();
    const fake = installFakeVoice();
    const ends = [vi.fn(), vi.fn()];
    readAloud('One. Two.', 'en-US', '', 'answer', ends[0]!);
    readAloud('Three.', 'en-US', '', 'answer', ends[1]!);
    vi.advanceTimersByTime(12_000);
    expect(fake.texts()).toEqual(['One.', 'Two.']);
    stopReading();
    ends.forEach((end) => expect(end).toHaveBeenCalledOnce());
    vi.advanceTimersByTime(60_000);
    expect(fake.spoken).toHaveLength(2);
    vi.useRealTimers();
  });

  it('tells when a part could not be heard', () => {
    const fake = installFakeVoice();
    const end = vi.fn();
    readAloud('One. Two.', 'en-US', '', 'tutorial', end);
    fake.spoken[0]!.onerror!({} as SpeechSynthesisErrorEvent);
    fake.spoken[1]!.onend!({} as SpeechSynthesisEvent);
    expect(end).toHaveBeenCalledWith(false);
  });

  it('tells when a part started and then stopped halfway', () => {
    vi.useFakeTimers();
    const fake = installFakeVoice();
    const end = vi.fn();
    readAloud('One. Two.', 'en-US', '', 'tutorial', end);
    fake.spoken[0]!.onstart!({} as SpeechSynthesisEvent);
    vi.advanceTimersByTime(12_000);
    fake.spoken[1]!.onend!({} as SpeechSynthesisEvent);
    expect(end).toHaveBeenCalledWith(false);
    vi.useRealTimers();
  });

  it('stops only what one reader wanted', () => {
    vi.useFakeTimers();
    const fake = installFakeVoice();
    const ends = [vi.fn(), vi.fn()];
    readAloud('Step.', 'en-US', '', 'tutorial', ends[0]!);
    readAloud('Answer.', 'en-US', '', 'answer', ends[1]!);
    stopReading('answer');
    expect(ends[1]).toHaveBeenCalledWith(false);
    expect(ends[0]).not.toHaveBeenCalled();

    readAloud('Again.', 'en-US', '', 'answer', ends[1]!);
    stopReading('tutorial');
    expect(ends[0]).toHaveBeenCalledWith(false);
    vi.advanceTimersByTime(200);
    expect(fake.texts()).toEqual(['Step.', 'Again.']);
    stopReading();
    vi.useRealTimers();
  });

  it('uses the language of the browser unless another one is chosen', () => {
    expect(voiceLanguage('')).toBe(navigator.language);
    expect(voiceLanguage('nl-NL')).toBe('nl-NL');
  });

  it('explains each problem', () => {
    expect(describeProblem('aborted')).toBeNull();
    const errors = ['no-speech', 'audio-capture', 'not-allowed', 'network', 'language-not-supported', 'other'];
    expect(new Set(errors.map(describeProblem)).size).toBe(errors.length);
    expect(describeProblem('service-not-allowed')).toBe(describeProblem('not-allowed'));
  });
});
