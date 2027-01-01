import { useEffect, useMemo, useRef, useState } from 'react';
import { AgentAnswer, LISTEN } from '@/components/AgentAnswer';
import { useAgentStore } from '@/store/agentStore';
import { useDebuggerStore } from '@/store/debuggerStore';
import { useSpeechStore } from '@/store/speechStore';
import { useSettingsStore } from '@/store/settingsStore';
import { MaximizeButton } from '@/components/MaximizeButton';
import { useDictation } from '@/hooks/useDictation';
import { useKeepListening } from '@/hooks/useKeepListening';
import { useMaximize } from '@/hooks/useMaximize';
import { useReadAloud } from '@/hooks/useReadAloud';
import { canListen, canReadAloud, stopReading } from '@/utils/speech';

const MAX_TEXT = 2000;

/** A conversation with the AI agent of the user, next to every page. */
export function ChatPanel() {
  const enabled = useAgentStore((s) => s.enabled);
  const open = useAgentStore((s) => s.chatOpen);
  const setOpen = useAgentStore((s) => s.setChatOpen);
  const listening = useAgentStore((s) => s.agentListening);
  const all = useAgentStore((s) => s.questions);
  const answers = useAgentStore((s) => s.answers);
  const ask = useAgentStore((s) => s.ask);
  const chatWasSeen = useAgentStore((s) => s.chatWasSeen);
  const selection = useDebuggerStore((s) => s.selection);
  const [text, setText] = useState('');
  const endRef = useRef<HTMLDivElement>(null);
  const voice = useAgentStore((s) => s.voiceEnabled);
  const {
    microphoneAccepted, acceptMicrophone, keepListeningAccepted, acceptKeepListening,
    readAloud, setReadAloud, voiceLanguage, voice: chosenVoice,
  } = useSettingsStore();
  const [explain, setExplain] = useState<'once' | 'always' | null>(null);
  // not remembered: after a reload the microphone must not go on by itself
  const [keep, setKeep] = useState(false);
  const [typed, setTyped] = useState(false);

  const questions = useMemo(() => all.filter((q) => q.kind === 'chat'), [all]);

  useEffect(() => {
    if (!open) return;
    chatWasSeen();
    endRef.current?.scrollIntoView?.({ block: 'nearest' });
  }, [open, questions, answers, chatWasSeen]);

  const shown = !!enabled && open;
  const dictation = useDictation(voiceLanguage, (heard) => setText(heard.slice(0, MAX_TEXT)));
  const reader = useReadAloud(shown && voice && readAloud, voiceLanguage, chosenVoice, questions, answers);
  const { cancel } = dictation;
  const readingTutorial = useSpeechStore((s) => s.readingTutorial);

  // the tutorial does not go on while the user has something to say
  const writing = shown && !!text.trim();
  useEffect(() => {
    useSpeechStore.setState({ writing });
    return () => useSpeechStore.setState({ writing: false });
  }, [writing]);

  const { maximized, toggle: toggleMaximized } = useMaximize('chat', shown);

  useEffect(() => {
    if (shown && voice) return;
    cancel();
    setExplain(null);
    setKeep(false);
  }, [shown, voice, cancel]);

  const send = () => {
    if (!text.trim()) return;
    dictation.cancel();
    ask({ kind: 'chat', text: text.trim() });
    setText('');
    setTyped(false);
  };

  // or the microphone would hear the voice; "Keep listening" goes on afterwards by itself
  const isReading = reader.reading || readingTutorial;
  useEffect(() => {
    if (isReading) cancel();
  }, [isReading, cancel]);

  const stopKeeping = () => {
    setKeep(false);
    dictation.cancel();
  };

  useKeepListening({
    on: keep, paused: isReading || typed, text, dictation, onSend: send, onOff: stopKeeping,
  });

  if (!shown) return null;

  const listen = () => {
    setExplain(null);
    // or the microphone would hear the answer or the tutorial
    reader.stop();
    stopReading();
    dictation.start(text);
  };

  const onMicrophone = () => {
    if (keep) stopKeeping();
    else if (dictation.listening) dictation.stop();
    else if (microphoneAccepted) listen();
    else setExplain('once');
  };

  const keepListening = () => {
    setExplain(null);
    // tries again after a problem
    dictation.start(text);
    setKeep(true);
  };

  const status = keep
    ? isReading
      ? 'The microphone waits until the reading is done.'
      : typed
        ? 'The microphone waits until you send what you typed.'
        : text.trim()
          ? 'Sent when you are silent for 3 seconds.'
          : 'Listening. Just speak.'
    : dictation.listening
      ? 'Speak now. Click the microphone again to stop.'
      : dictation.problem;

  return (
    <aside
      data-testid="chat-panel"
      aria-label="Chat with the AI agent"
      className={`flex flex-col border-l border-gray-300 bg-gray-50 text-xs text-gray-700 dark:border-gray-700 dark:bg-gray-900 dark:text-gray-200 ${
        maximized ? 'absolute inset-0 z-30' : 'w-[360px] shrink-0'
      }`}
    >
      <div className="flex items-center gap-2 border-b border-gray-300 px-3 py-2 dark:border-gray-700">
        <span className="font-semibold">Chat</span>
        <span data-testid="chat-status" className="flex items-center gap-1.5 text-gray-500 dark:text-gray-400">
          <span className={`h-2 w-2 rounded-full ${listening ? 'bg-green-500' : 'bg-gray-400 dark:bg-gray-600'}`} />
          {listening ? 'The agent is listening' : 'No agent is listening'}
        </span>
        <div className="ml-auto flex shrink-0 items-center gap-3">
          <MaximizeButton name="chat" maximized={maximized} onToggle={toggleMaximized} />
          <button
            onClick={() => setOpen(false)}
            aria-label="Close chat"
            className="text-gray-500 hover:text-gray-800 dark:text-gray-400 dark:hover:text-gray-200"
          >
            ✕
          </button>
        </div>
      </div>

      {voice && (canReadAloud() || canListen()) && (
        <div className="flex h-8 items-center gap-3 border-b border-gray-300 px-3 dark:border-gray-700">
          {canReadAloud() && (
            <label className="flex cursor-pointer items-center gap-1.5">
              <input type="checkbox" checked={readAloud} onChange={(e) => setReadAloud(e.target.checked)} />
              Read answers aloud
            </label>
          )}
          {canListen() && (
            <label className="flex cursor-pointer items-center gap-1.5" title="Speak without clicking: a message is sent after 3 seconds of silence">
              <input
                type="checkbox"
                checked={keep}
                onChange={() => {
                  if (keep) stopKeeping();
                  else if (keepListeningAccepted) keepListening();
                  else setExplain('always');
                }}
              />
              Keep listening
            </label>
          )}
          {reader.reading && (
            <button
              onClick={reader.stop}
              className="ml-auto rounded bg-gray-200 px-2 py-0.5 hover:bg-gray-300 dark:bg-gray-700 dark:hover:bg-gray-600"
            >
              Stop reading
            </button>
          )}
        </div>
      )}

      <div className="flex min-h-0 flex-1 flex-col gap-3 overflow-y-auto p-3">
        {questions.length === 0 && (
          <p className="text-gray-500 dark:text-gray-400">
            Ask about this application, such as “why did the last request fail?”. The agent knows what you
            have open here.
          </p>
        )}
        {!listening && (
          <p className="rounded bg-amber-100 p-2 text-amber-900 dark:bg-amber-900/30 dark:text-amber-200">
            Your AI agent answers here while it is listening. Tell it in its own window: “{LISTEN}”.
          </p>
        )}
        {questions.map((q) => (
          <div key={q.id} data-testid="chat-item" className="space-y-1.5">
            <p className="ml-8 whitespace-pre-wrap break-words rounded bg-violet-100 p-2 dark:bg-violet-900/40">{q.text}</p>
            <AgentAnswer id={q.id} answer={answers[q.id]} onAsk={(text) => ask({ kind: 'chat', text })} />
          </div>
        ))}
        <div ref={endRef} />
      </div>

      <form
        className="space-y-1.5 border-t border-gray-300 p-3 dark:border-gray-700"
        onSubmit={(e) => {
          e.preventDefault();
          send();
        }}
      >
        {selection?.endpoint && (
          <p className="truncate text-[10px] text-gray-500 dark:text-gray-400" title={selection.endpoint}>
            “This one” is: {selection.endpoint}
          </p>
        )}
        {explain && (
          <div data-testid="microphone-notice" className="space-y-2 rounded bg-amber-100 p-2 text-amber-900 dark:bg-amber-900/30 dark:text-amber-200">
            <p>
              Your browser turns your voice into text. Most browsers send the sound to their maker for that,
              such as Google, Microsoft or Apple. Do not say anything they may not hear, such as names of customers.
            </p>
            {explain === 'always' && (
              <p>
                The microphone stays on, so this is also true for <b>everybody who talks near you</b>, and what is
                heard is sent to your agent after 3 seconds of silence. It goes off when you untick this, close the
                chat or reload the page, and after 10 minutes without a word.
              </p>
            )}
            <div className="flex gap-2">
              <button
                type="button"
                onClick={() => {
                  if (explain === 'always') {
                    acceptKeepListening();
                    keepListening();
                  } else {
                    acceptMicrophone();
                    listen();
                  }
                }}
                className="rounded bg-violet-600 px-2 py-1 font-medium text-white hover:bg-violet-700"
              >
                Use the microphone
              </button>
              <button type="button" onClick={() => setExplain(null)} className="px-2 py-1 hover:underline">
                Cancel
              </button>
            </div>
          </div>
        )}
        {status && (
          <div className="flex items-center gap-2 text-gray-500 dark:text-gray-400">
            <p role="status">{status}</p>
            {keep && !typed && text.trim() && (
              <button
                type="button"
                onClick={() => {
                  // the microphone starts again, or it would bring the same words back
                  dictation.cancel();
                  setText('');
                }}
                className="ml-auto rounded bg-gray-200 px-2 py-0.5 text-gray-700 hover:bg-gray-300 dark:bg-gray-700 dark:text-gray-200 dark:hover:bg-gray-600"
              >
                Don’t send
              </button>
            )}
          </div>
        )}
        <div className="flex items-end gap-2">
          <textarea
            aria-label="Message to the agent"
            placeholder="Write to the agent…"
            value={text}
            maxLength={MAX_TEXT}
            rows={2}
            onChange={(e) => {
              // or the next word that is heard would undo what is typed
              dictation.cancel();
              setText(e.target.value);
              setTyped(!!e.target.value.trim());
            }}
            onKeyDown={(e) => {
              // isComposing: Enter also confirms a word in Japanese and other input methods
              if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
                e.preventDefault();
                send();
              }
            }}
            className="min-w-0 flex-1 resize-none rounded border border-gray-300 bg-white p-2 text-xs text-gray-800 dark:border-gray-600 dark:bg-gray-800 dark:text-gray-200"
          />
          {voice && canListen() && (
            <button
              type="button"
              onClick={onMicrophone}
              aria-label="Speak"
              aria-pressed={keep || dictation.listening}
              title={keep || dictation.listening ? 'Stop the microphone' : 'Speak instead of typing'}
              className={`rounded p-1.5 ${keep || dictation.listening
                ? 'animate-pulse bg-red-600 text-white'
                : 'bg-gray-200 text-gray-700 hover:bg-gray-300 dark:bg-gray-700 dark:text-gray-200 dark:hover:bg-gray-600'}`}
            >
              <svg viewBox="0 0 24 24" className="h-4 w-4" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden="true">
                <rect x="9" y="3" width="6" height="11" rx="3" />
                <path d="M5 11a7 7 0 0 0 14 0M12 18v3" />
              </svg>
            </button>
          )}
          <button
            type="submit"
            disabled={!text.trim()}
            className="rounded bg-violet-600 px-3 py-1.5 font-medium text-white hover:bg-violet-700 disabled:opacity-40"
          >
            Send
          </button>
        </div>
      </form>
    </aside>
  );
}
