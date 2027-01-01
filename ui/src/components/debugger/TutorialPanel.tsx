import { useCallback, useEffect, useRef, useState } from 'react';
import type { TutorialStep } from '@/api/agent';
import { CODE_CLASS } from '@/components/SourceCode';
import { isOverdue, openQuestions, useAgentStore } from '@/store/agentStore';
import { useSettingsStore } from '@/store/settingsStore';
import { useSpeechStore } from '@/store/speechStore';
import { canReadAloud, readAloud, stopReading, voiceLanguage } from '@/utils/speech';
import { Design, MAIN, OTHER, useShowStep } from './guideParts';

/** Between two steps that follow each other by themselves: time to look, or to say something. */
export const PAUSE_MS = 3000;

const START = 'Please explain this service to me step by step with start_tutorial, and then how it is tested.';

/** Explains the service step by step, as an agent prepared it. */
export function TutorialPanel() {
  const enabled = useAgentStore((s) => s.enabled);
  const open = useAgentStore((s) => s.tutorialOpen);
  const setOpen = useAgentStore((s) => s.setTutorialOpen);
  const tutorial = useAgentStore((s) => s.tutorial);
  const index = useAgentStore((s) => s.tutorialStep);
  // not remembered: it must not start to move by itself after a reload
  const [goOn, setGoOn] = useState(false);

  if (!enabled || !open) return null;
  const step = tutorial?.steps[index];

  return (
    <aside
      data-testid="tutorial-panel"
      aria-label="Tutorial"
      className="flex w-[360px] shrink-0 flex-col border-r border-gray-300 bg-gray-50 text-xs text-gray-700 dark:border-gray-700 dark:bg-gray-900 dark:text-gray-200"
    >
      <div className="flex items-center justify-between gap-2 border-b border-gray-300 px-3 py-2 dark:border-gray-700">
        <span className="truncate font-semibold" title={tutorial?.title}>Tutorial{tutorial ? `: ${tutorial.title}` : ''}</span>
        <button
          onClick={() => setOpen(false)}
          aria-label="Close tutorial"
          className="text-gray-500 hover:text-gray-800 dark:text-gray-400 dark:hover:text-gray-200"
        >
          ✕
        </button>
      </div>
      {tutorial && step ? (
        <Step
          key={`${tutorial.id}-${index}`}
          step={step}
          index={index}
          count={tutorial.steps.length}
          notExplained={tutorial.notExplained}
          goOn={goOn}
          setGoOn={setGoOn}
        />
      ) : (
        <Begin />
      )}
    </aside>
  );
}

function Begin() {
  const active = useAgentStore((s) => s.agentActive);
  const ask = useAgentStore((s) => s.ask);
  const setChatOpen = useAgentStore((s) => s.setChatOpen);
  return (
    <div className="space-y-3 p-3">
      <p>
        Your AI agent can explain what this service does, step by step: from the request that comes in to the systems it
        calls, with the code and real messages next to it. Then it explains how the service is tested.
      </p>
      <button
        disabled={!active}
        className={MAIN}
        onClick={() => {
          ask({ kind: 'chat', text: START });
          setChatOpen(true);
        }}
      >
        Ask for a tutorial
      </button>
      {!active && <p>No AI agent seen recently. Connect one to /camelbee/mcp to use this.</p>}
    </div>
  );
}

function Step({ step, index, count, notExplained, goOn, setGoOn }: {
  step: TutorialStep;
  index: number;
  count: number;
  notExplained: string[];
  goOn: boolean;
  setGoOn: (on: boolean) => void;
}) {
  const goTo = useAgentStore((s) => s.openTutorialStep);
  const showMessage = useAgentStore((s) => s.showMessage);
  const setReviewOpen = useAgentStore((s) => s.setReviewOpen);
  const voice = useAgentStore((s) => s.voiceEnabled) && canReadAloud();
  const aloud = useSettingsStore((s) => s.readAloud) && voice;
  const setAloud = useSettingsStore((s) => s.setReadAloud);
  const isLast = index === count - 1;
  const top = useShowStep(step);
  const { reading, finished, read, stop } = useReadStep(step, aloud);

  // on to the next step, but never over the head of a user who is asking something
  const isAsking = useAgentStore((s) => openQuestions(s).some((q) => q.kind === 'chat' && !isOverdue(q)));
  const isTalking = useSpeechStore((s) => s.writing || s.readingAnswer);
  useEffect(() => {
    if (!goOn || !aloud || !finished || isLast || isAsking || isTalking) return;
    const timer = setTimeout(() => goTo(index + 1), PAUSE_MS);
    return () => clearTimeout(timer);
  }, [goOn, aloud, finished, isLast, isAsking, isTalking, goTo, index]);

  return (
    <>
      {voice && (
        <div className="flex h-8 items-center gap-3 border-b border-gray-300 px-3 dark:border-gray-700">
          <label className="flex cursor-pointer items-center gap-1.5">
            <input type="checkbox" checked={aloud} onChange={(e) => setAloud(e.target.checked)} />
            Read aloud
          </label>
          {aloud && (
            <>
              <label className="flex cursor-pointer items-center gap-1.5" title="Goes to the next step when this one is read">
                <input type="checkbox" checked={goOn} onChange={(e) => setGoOn(e.target.checked)} />
                Go on by itself
              </label>
              <button
                onClick={reading ? stop : read}
                className="ml-auto rounded bg-gray-200 px-2 py-0.5 hover:bg-gray-300 dark:bg-gray-700 dark:hover:bg-gray-600"
              >
                {reading ? 'Stop reading' : 'Read again'}
              </button>
            </>
          )}
        </div>
      )}

      <div className="min-h-0 flex-1 space-y-3 overflow-y-auto p-3">
        <div ref={top} className="space-y-1">
          <h3 className="break-words text-sm font-semibold">{step.title}</h3>
          {step.routeId && step.routeId !== step.title && (
            <p className="break-all font-mono text-[11px] text-gray-500 dark:text-gray-400">{step.routeId}</p>
          )}
        </div>

        <div className="space-y-1">
          <p className="text-[10px] font-semibold text-violet-700 dark:text-violet-300">From the AI agent</p>
          <p className="whitespace-pre-wrap break-words text-[13px] leading-relaxed">{step.text}</p>
        </div>

        <Design step={step} />

        {step.code && (
          <figure data-testid="tutorial-code" className="space-y-1">
            <figcaption className="break-all text-[10px] font-semibold text-gray-500 dark:text-gray-400">
              {step.codeTitle ?? 'Source'} (as sent by the agent)
            </figcaption>
            <pre className={`${CODE_CLASS} max-h-72`}>{step.code}</pre>
          </figure>
        )}

        {step.message && (
          <div data-testid="tutorial-message" className="space-y-1">
            <p className="break-all text-[10px] font-semibold text-gray-500 dark:text-gray-400">
              Recorded message{step.message.endpoint ? `: ${step.message.endpoint}` : ''}
            </p>
            {(step.message.exception ?? step.message.body) && (
              <pre className={`${CODE_CLASS} max-h-48`}>{step.message.exception ?? step.message.body}</pre>
            )}
            <button
              onClick={() => showMessage(step.message!.id)}
              className="text-violet-700 underline hover:no-underline dark:text-violet-300"
            >
              Show it in the diagram
            </button>
          </div>
        )}

        {isLast && (
          <div data-testid="tutorial-end" className="space-y-2 rounded bg-violet-100 p-2 dark:bg-violet-900/40">
            <p>
              This was the last step.{' '}
              {notExplained.length === 0
                ? 'Every route was part of it.'
                : `CamelBee found routes that were not explained: ${notExplained.join(', ')}.`}
            </p>
            <p>The explanation comes from an AI and can be wrong. It does not replace a review.</p>
            <button onClick={() => setReviewOpen(true)} className={MAIN}>Go to the review</button>
          </div>
        )}
      </div>

      <div className="flex justify-between border-t border-gray-300 p-3 dark:border-gray-700">
        <button disabled={index === 0} onClick={() => goTo(index - 1)} className={OTHER}>Previous</button>
        <span data-testid="tutorial-progress" className="self-center text-gray-500 dark:text-gray-400">{index + 1} / {count}</span>
        <button disabled={isLast} onClick={() => goTo(index + 1)} className={MAIN}>Next</button>
      </div>
    </>
  );
}

/** Reads the step when it opens, as long as {@code on}. {@code finished} only when it was read to the end. */
function useReadStep(step: TutorialStep, on: boolean) {
  const language = useSettingsStore((s) => s.voiceLanguage);
  const voice = useSettingsStore((s) => s.voice);
  const reading = useSpeechStore((s) => s.readingTutorial);
  const [finished, setFinished] = useState(false);
  /** Changes with every reading, so that the end of an old one is ignored. */
  const turn = useRef(0);

  const stop = useCallback(() => {
    turn.current++;
    stopReading('tutorial');
    useSpeechStore.setState({ readingTutorial: false });
  }, []);

  const read = useCallback(() => {
    stop();
    setFinished(false);
    const mine = ++turn.current;
    const started = readAloud(`${step.title}.\n${step.text ?? ''}`, voiceLanguage(language), voice, 'tutorial', (done) => {
      if (turn.current !== mine) return;
      useSpeechStore.setState({ readingTutorial: false });
      setFinished(done);
    });
    if (started) useSpeechStore.setState({ readingTutorial: true });
    else setFinished(true);
  }, [step, language, voice, stop]);

  useEffect(() => {
    if (on) read();
    return stop;
  }, [on, read, stop]);

  useEffect(() => {
    // some browsers go on reading after the page is gone
    window.addEventListener('pagehide', stop);
    return () => window.removeEventListener('pagehide', stop);
  }, [stop]);

  return { reading, finished, read, stop };
}
