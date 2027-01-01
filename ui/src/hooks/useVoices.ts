import { useEffect, useState } from 'react';
import { canReadAloud, voicesFor } from '@/utils/speech';

/** The voices for the language. Browsers fill their list a moment after the page asks for it. */
export function useVoices(lang: string): SpeechSynthesisVoice[] {
  const [, setChanged] = useState(0);
  useEffect(() => {
    if (!canReadAloud()) return;
    const speech = window.speechSynthesis;
    const onChange = () => setChanged((n) => n + 1);
    speech.addEventListener?.('voiceschanged', onChange);
    return () => speech.removeEventListener?.('voiceschanged', onChange);
  }, []);
  return canReadAloud() ? voicesFor(lang) : [];
}
