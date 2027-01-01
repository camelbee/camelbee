import { useCallback, useEffect, useRef, useState } from 'react';
import type { Answer, Question } from '@/api/agent';
import { useSpeechStore } from '@/store/speechStore';
import { canReadAloud, readAloud, stopReading, voiceLanguage } from '@/utils/speech';

/** Reads new answers aloud while {@code on}. Older answers, and code, are never read. */
export function useReadAloud(
  on: boolean, language: string, voice: string, questions: Question[], answers: Record<string, Answer>,
) {
  const [reading, setReading] = useState(false);
  const known = useRef<Set<string> | null>(null);
  /** Changes when the reading is stopped, so that the end of an old text is ignored. */
  const turn = useRef(0);

  const stop = useCallback(() => {
    turn.current++;
    stopReading('answer');
    setReading(false);
    useSpeechStore.setState({ readingAnswer: false });
  }, []);

  useEffect(() => {
    const answered = questions.filter((q) => answers[q.id]);
    const before = known.current;
    known.current = new Set(answered.map((q) => q.id));
    if (!before || !on || !canReadAloud()) return;
    for (const { id } of answered) {
      const text = answers[id]!.text;
      if (before.has(id) || !text) continue;
      const mine = turn.current + 1;
      const started = readAloud(text, voiceLanguage(language), voice, 'answer', () => {
        if (turn.current !== mine) return;
        setReading(false);
        useSpeechStore.setState({ readingAnswer: false });
      });
      // a text without words does not take the turn of one that is being read
      if (started) {
        turn.current = mine;
        setReading(true);
        useSpeechStore.setState({ readingAnswer: true });
      }
    }
  }, [on, language, voice, questions, answers]);

  useEffect(() => {
    if (!on) stop();
  }, [on, stop]);

  useEffect(() => {
    // the browser fills its list of voices only after somebody asked for it
    if (canReadAloud()) window.speechSynthesis.getVoices();
    // some browsers go on reading after the page is gone
    window.addEventListener('pagehide', stop);
    return () => {
      window.removeEventListener('pagehide', stop);
      stop();
    };
  }, [stop]);

  return { reading, stop };
}
