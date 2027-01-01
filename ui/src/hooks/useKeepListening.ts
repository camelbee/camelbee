import { useEffect, useRef, useState } from 'react';
import type { useDictation } from '@/hooks/useDictation';

/** The user has finished after this much silence. */
export const SILENCE_MS = 3000;
/** Nobody seems to be there any more after this long without a word. */
export const NOBODY_MS = 10 * 60 * 1000;
/** Browsers end a recognition by themselves every now and then; a short wait avoids a busy loop. */
const RESTART_MS = 300;

/**
 * A conversation without hands: while {@code on}, the microphone goes on again whenever it stopped, and
 * the text is sent after a silence. {@code paused} is for when the microphone would hear the answer
 * itself, or when the user types.
 */
export function useKeepListening({ on, paused, text, dictation, onSend, onOff }: {
  on: boolean;
  paused: boolean;
  text: string;
  dictation: ReturnType<typeof useDictation>;
  onSend: () => void;
  onOff: () => void;
}) {
  const { listening, failed, start, cancel } = dictation;
  const [hidden, setHidden] = useState(document.hidden);
  const latest = useRef({ text, onSend, onOff });
  latest.current = { text, onSend, onOff };

  useEffect(() => {
    const onChange = () => setHidden(document.hidden);
    document.addEventListener('visibilitychange', onChange);
    return () => document.removeEventListener('visibilitychange', onChange);
  }, []);

  useEffect(() => {
    if (on && paused) cancel();
  }, [on, paused, cancel]);

  useEffect(() => {
    if (!on || paused || hidden || listening || failed) return;
    const timer = setTimeout(() => start(latest.current.text), RESTART_MS);
    return () => clearTimeout(timer);
  }, [on, paused, hidden, listening, failed, start]);

  useEffect(() => {
    if (on && failed) latest.current.onOff();
  }, [on, failed]);

  // every new word changes the text, and starts the wait again
  useEffect(() => {
    if (!on || paused || !text.trim()) return;
    const timer = setTimeout(() => latest.current.onSend(), SILENCE_MS);
    return () => clearTimeout(timer);
  }, [on, paused, text]);

  useEffect(() => {
    if (!on || paused) return;
    const timer = setTimeout(() => latest.current.onOff(), NOBODY_MS);
    return () => clearTimeout(timer);
  }, [on, paused, text]);
}
