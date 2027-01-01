import { useCallback, useEffect, useRef, useState } from 'react';
import { noteActivity } from '@/utils/activity';
import { describeProblem, newRecognition, voiceLanguage, type Recognition } from '@/utils/speech';

/**
 * Turns speech into text. {@code onText} gets the text so far, starting with what was there before.
 *
 * The microphone goes off when the user stops it, sends, types, closes the panel or leaves the browser
 * tab: it must never stay on unnoticed.
 */
export function useDictation(language: string, onText: (text: string) => void) {
  const [listening, setListening] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const current = useRef<Recognition | null>(null);
  const onTextRef = useRef(onText);
  onTextRef.current = onText;

  /** Stops at once; what was heard last is not added any more. */
  const cancel = useCallback(() => {
    const recognition = current.current;
    if (!recognition) return;
    current.current = null;
    recognition.onresult = recognition.onerror = recognition.onend = null;
    recognition.abort();
    setListening(false);
  }, []);

  /** Stops, and still adds the last words. */
  const stop = useCallback(() => current.current?.stop(), []);

  const start = useCallback((before: string) => {
    cancel();
    setError(null);
    const recognition = newRecognition();
    if (!recognition) return;
    const base = before && !/\s$/.test(before) ? `${before} ` : before;
    recognition.lang = voiceLanguage(language);
    // the user pauses to think, which is not the end
    recognition.continuous = true;
    recognition.interimResults = true;
    recognition.onresult = ({ results }) => {
      noteActivity();
      onTextRef.current(base + Array.from(results, (r) => r[0]!.transcript).join('').trimStart());
    };
    recognition.onerror = ({ error }) => setError(error);
    recognition.onend = () => {
      current.current = null;
      setListening(false);
    };
    try {
      recognition.start();
    } catch {
      setError('unknown');
      return;
    }
    current.current = recognition;
    setListening(true);
  }, [cancel, language]);

  useEffect(() => {
    const onHidden = () => {
      if (document.hidden) stop();
    };
    document.addEventListener('visibilitychange', onHidden);
    return () => {
      document.removeEventListener('visibilitychange', onHidden);
      cancel();
    };
  }, [cancel, stop]);

  return {
    listening,
    problem: error && describeProblem(error),
    /** Whether trying again does not help; silence is no failure. */
    failed: !!error && error !== 'no-speech' && error !== 'aborted',
    start,
    stop,
    cancel,
  };
}
