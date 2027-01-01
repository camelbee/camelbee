import { noteActivity } from './activity';

/** The parts of the browser's speech recognition that CamelBee uses; TypeScript does not know them all. */
export interface Recognition {
  lang: string;
  continuous: boolean;
  interimResults: boolean;
  onresult: ((event: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void) | null;
  onerror: ((event: { error: string }) => void) | null;
  onend: (() => void) | null;
  start(): void;
  stop(): void;
  abort(): void;
}

/** Longer texts are cut off by some browsers, so they are read in parts. */
const MAX_PART = 180;

/** Creates a speech recognition, or null where the browser has none or does not allow it. */
export function newRecognition(): Recognition | null {
  // browsers give the microphone only to https and localhost
  if (!window.isSecureContext) return null;
  const w = window as unknown as Record<string, (new () => Recognition) | undefined>;
  const Type = w.SpeechRecognition ?? w.webkitSpeechRecognition;
  return Type ? new Type() : null;
}

export function canListen(): boolean {
  return !!window.isSecureContext && ('SpeechRecognition' in window || 'webkitSpeechRecognition' in window);
}

export function canReadAloud(): boolean {
  return 'speechSynthesis' in window && 'SpeechSynthesisUtterance' in window;
}

/** The chosen language, or that of the browser. */
export function voiceLanguage(setting: string): string {
  return setting || navigator.language || 'en-US';
}

/** What the user reads when the microphone does not work. Null when there is nothing to tell. */
export function describeProblem(error: string): string | null {
  switch (error) {
    case 'aborted':
      return null;
    case 'no-speech':
      return 'Nothing was heard. Click the microphone to try again.';
    case 'audio-capture':
      return 'No microphone was found.';
    case 'not-allowed':
    case 'service-not-allowed':
      return 'The browser does not allow the microphone for this page. You can change that next to the address.';
    case 'network':
      return 'The speech service of the browser could not be reached.';
    case 'language-not-supported':
      return 'The browser does not understand this language. Choose another one in the settings.';
    default:
      return 'The microphone stopped working.';
  }
}

/** The explanation in parts of a sentence or so: without code blocks, addresses and markdown signs. */
export function partsToRead(text: string): string[] {
  const plain = text
    .replace(/```[\s\S]*?(```|$)/g, '\n')
    .replace(/\[([^\]]*)\]\([^)]*\)/g, '$1')
    .replace(/https?:\/\/\S+/g, '')
    .replace(/[`*#>|]/g, '');
  const parts: string[] = [];
  for (const sentence of plain.split(/(?<=[.!?:;。！？])\s+|\n+/)) {
    let rest = sentence.replace(/\s+/g, ' ').trim();
    while (rest.length > MAX_PART) {
      const space = rest.lastIndexOf(' ', MAX_PART);
      const end = space > 0 ? space : MAX_PART;
      parts.push(rest.slice(0, end));
      rest = rest.slice(end).trim();
    }
    // a part without a letter or number, such as "---", has no sound
    if (/[\p{L}\p{N}]/u.test(rest)) parts.push(rest);
  }
  return parts;
}

const sameLanguage = (a: string, b: string) => a.replace('_', '-').toLowerCase() === b.replace('_', '-').toLowerCase();

/** The voices that speak the language, also with the accent of another country; those of this computer first. */
export function voicesFor(lang: string): SpeechSynthesisVoice[] {
  const base = (l: string) => l.split(/[-_]/)[0]!;
  const rank = (v: SpeechSynthesisVoice) => (v.localService ? 0 : 2) + (sameLanguage(v.lang, lang) ? 0 : 1);
  return window.speechSynthesis.getVoices()
    .filter((v) => sameLanguage(base(v.lang), base(lang)))
    .sort((a, b) => rank(a) - rank(b));
}

/**
 * The chosen voice when it speaks the language. Otherwise one that runs on this computer, because other
 * voices send the text to the maker of the browser. Null when there is none; then the browser chooses.
 */
export function pickVoice(lang: string, chosen = ''): SpeechSynthesisVoice | null {
  const voices = voicesFor(lang);
  const local = voices.filter((v) => v.localService);
  return voices.find((v) => v.voiceURI === chosen && chosen)
    ?? local.find((v) => v.default && sameLanguage(v.lang, lang))
    ?? local[0]
    ?? null;
}

/** {@code finished} is false when the reading was stopped, or when a part of it could not be heard. */
type OnEnd = (finished: boolean) => void;

/** Who wants something read, so that one does not stop the other. */
type Reader = 'answer' | 'tutorial' | 'test';

interface Part {
  reader: Reader;
  text: string;
  lang: string;
  voice: SpeechSynthesisVoice | null;
  /** Shared by the parts of a text. */
  result: { failed: boolean };
  /** Only the last part of a text has it. */
  onEnd?: OnEnd;
}

const MAX_TRIES = 3;
let waiting: Part[] = [];
/** Also keeps hold of the utterance: Chrome forgets one that nobody holds, and never tells that it ended. */
let current: { part: Part; utterance?: SpeechSynthesisUtterance; timer?: ReturnType<typeof setTimeout> } | null = null;

/**
 * Says the parts one by one. Chrome sometimes does not start the next part, and still tells that it is
 * speaking; then nothing is heard any more until the speech is cancelled. So a part that does not start
 * in time is said again.
 */
function sayNext(tries = 0) {
  if (tries === 0) {
    const part = waiting.shift();
    current = part ? { part } : null;
  }
  const mine = current;
  if (!mine) return;
  // somebody listens
  noteActivity();
  const { text, lang, voice, result, onEnd } = mine.part;
  const utterance = new SpeechSynthesisUtterance(text);
  mine.utterance = utterance;
  utterance.lang = voice?.lang ?? lang;
  if (voice) utterance.voice = voice;

  const isOld = () => current !== mine || mine.utterance !== utterance;
  const next = () => {
    if (isOld()) return;
    clearTimeout(mine.timer);
    onEnd?.(!result.failed);
    // onEnd may have stopped the reading
    if (!isOld()) sayNext();
  };
  const onStall = () => {
    mine.utterance = undefined;
    window.speechSynthesis.cancel();
    // Chrome ignores what is said right after a cancel
    mine.timer = setTimeout(() => {
      if (tries + 1 < MAX_TRIES) sayNext(tries + 1);
      else {
        result.failed = true;
        mine.utterance = utterance;
        next();
      }
    }, 100);
  };
  utterance.onstart = () => {
    if (isOld()) return;
    clearTimeout(mine.timer);
    // far longer than a slow voice needs
    mine.timer = setTimeout(() => {
      // before cancel, which can already end it
      result.failed = true;
      window.speechSynthesis.cancel();
      next();
    }, 10_000 + text.length * 250);
  };
  utterance.onend = next;
  utterance.onerror = () => {
    if (!isOld()) result.failed = true;
    next();
  };
  // an online voice has to be fetched first
  mine.timer = setTimeout(onStall, voice?.localService ? 1500 : 5000);
  window.speechSynthesis.speak(utterance);
}

/** Reads the text aloud after what is being read already. Calls {@code onEnd} when its last part ends. */
export function readAloud(text: string, lang: string, chosenVoice: string, reader: Reader, onEnd: OnEnd): boolean {
  const parts = partsToRead(text);
  const voice = pickVoice(lang, chosenVoice);
  const result = { failed: false };
  waiting.push(...parts.map((part, i) => ({
    reader, text: part, lang, voice, result, onEnd: i === parts.length - 1 ? onEnd : undefined,
  })));
  if (!current) sayNext();
  return parts.length > 0;
}

/** Stops at once: everything, or only what {@code reader} wanted. Everybody who waits for the end is told. */
export function stopReading(reader?: Reader) {
  const isMine = (part: Part) => !reader || part.reader === reader;
  const stopped = [...(current ? [current.part] : []), ...waiting].filter(isMine);
  waiting = waiting.filter((part) => !isMine(part));
  if (current ? isMine(current.part) : !reader) {
    clearTimeout(current?.timer);
    current = null;
    if (canReadAloud()) window.speechSynthesis.cancel();
    // on with the other reader; Chrome ignores what is said right after a cancel
    if (waiting.length > 0) setTimeout(() => { if (!current) sayNext(); }, 100);
  }
  stopped.forEach((part) => part.onEnd?.(false));
}
