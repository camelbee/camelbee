import { useState } from 'react';
import type { ReviewStep, ReviewStepState } from '@/api/agent';
import { stepKey, useAgentStore } from '@/store/agentStore';
import { Design, MAIN, OTHER, useShowStep } from './guideParts';

const MAX_COMMENT = 1500;

const START = 'Please prepare a guided review of this service for me with start_review.';
const AGAIN = 'The application was restarted. Please start the review again with start_review.';

const said = (state?: ReviewStepState) => (state?.status === 'good' ? 'looks good' : `not OK${state?.comment ? `: ${state.comment}` : ''}`);

/** Things CamelBee knows itself, also when the agent does not mention them. */
function facts(step: ReviewStep, state?: ReviewStepState): string[] {
  if (!step.routeId) return ['The agent named no route for this. Check that it was built.'];
  return [
    ...(step.leftOut ? ['The agent left this route out of its guide.'] : []),
    ...(state && !state.hasRun ? ['No recorded message has used this route yet. Turn tracing on and send one.'] : []),
    ...(state?.hasRun && !state.hasFailed ? ['No error was recorded here yet, so nobody has seen what happens then.'] : []),
  ];
}

/** Leads the user step by step through a review that an agent prepared. */
export function ReviewPanel() {
  const enabled = useAgentStore((s) => s.enabled);
  const open = useAgentStore((s) => s.reviewOpen);
  const setOpen = useAgentStore((s) => s.setReviewOpen);
  const review = useAgentStore((s) => s.review);
  const states = useAgentStore((s) => s.reviewSteps);
  const index = useAgentStore((s) => s.reviewStep);
  const goTo = useAgentStore((s) => s.openReviewStep);
  const hasEarlier = useAgentStore((s) => Object.keys(s.earlierMarks).length > 0);

  if (!enabled || !open) return null;

  const good = states.filter((s) => s.status === 'good').length;
  const problems = states.filter((s) => s.status === 'problem').length;
  const step = review?.steps[index];

  return (
    <aside
      data-testid="review-panel"
      aria-label="Guided review"
      className="flex w-[360px] shrink-0 flex-col border-r border-gray-300 bg-gray-50 text-xs text-gray-700 dark:border-gray-700 dark:bg-gray-900 dark:text-gray-200"
    >
      <div className="flex items-center justify-between gap-2 border-b border-gray-300 px-3 py-2 dark:border-gray-700">
        <span className="truncate font-semibold" title={review?.title}>Review{review ? `: ${review.title}` : ''}</span>
        <button
          onClick={() => setOpen(false)}
          aria-label="Close review"
          className="text-gray-500 hover:text-gray-800 dark:text-gray-400 dark:hover:text-gray-200"
        >
          ✕
        </button>
      </div>

      {!review || !step ? (
        <Begin again={hasEarlier} />
      ) : (
        <>
          <p data-testid="review-progress" className="border-b border-gray-300 px-3 py-1.5 text-gray-500 dark:border-gray-700 dark:text-gray-400">
            {good + problems === review.steps.length ? 'You looked at everything' : `${good + problems} of ${review.steps.length} looked at`}
            {problems > 0 && `, ${problems} not OK`}
          </p>
          <ol className="max-h-[35%] shrink-0 overflow-y-auto border-b border-gray-300 py-1 dark:border-gray-700">
            {review.steps.map((item, i) => (
              <li key={i}>
                <button
                  onClick={() => goTo(i)}
                  aria-current={i === index ? 'step' : undefined}
                  className={`flex w-full items-baseline gap-2 px-3 py-1 text-left ${
                    i === index ? 'bg-violet-100 dark:bg-violet-900/40' : 'hover:bg-gray-200 dark:hover:bg-gray-800'
                  }`}
                >
                  <Status state={states[i]} />
                  <span className="min-w-0 flex-1 break-words">{item.title}</span>
                  {item.leftOut && <span className="shrink-0 text-[10px] text-amber-700 dark:text-amber-400">left out</span>}
                </button>
              </li>
            ))}
          </ol>
          <Step key={`${review.id}-${index}`} index={index} step={step} state={states[index]} count={review.steps.length} />
        </>
      )}
    </aside>
  );
}

function Status({ state }: { state?: ReviewStepState }) {
  if (state?.status === 'good') return <span aria-label="Looks good" className="w-3 text-green-600 dark:text-green-400">✓</span>;
  if (state?.status === 'problem') return <span aria-label="Not OK" className="w-3 text-red-600 dark:text-red-400">✗</span>;
  return <span aria-label="Not looked at" className="w-3 text-gray-400">○</span>;
}

function Begin({ again }: { again: boolean }) {
  const active = useAgentStore((s) => s.agentActive);
  const ask = useAgentStore((s) => s.ask);
  const setChatOpen = useAgentStore((s) => s.setChatOpen);
  return (
    <div className="space-y-3 p-3">
      <p>
        {again
          ? 'This review is gone, because the application was restarted. When the agent starts it again, you see what you said before.'
          : 'Your AI agent can prepare a review: what to look at in this service and why, with the matching part of your design documents. You decide what is good.'}
      </p>
      <button
        disabled={!active}
        className={MAIN}
        onClick={() => {
          ask({ kind: 'chat', text: again ? AGAIN : START });
          setChatOpen(true);
        }}
      >
        {again ? 'Ask to start it again' : 'Ask for a review'}
      </button>
      {!active && <p>No AI agent seen recently. Connect one to /camelbee/mcp to use this.</p>}
    </div>
  );
}

function Step({ index, step, state, count }: { index: number; step: ReviewStep; state?: ReviewStepState; count: number }) {
  const active = useAgentStore((s) => s.agentActive);
  const mark = useAgentStore((s) => s.mark);
  const goTo = useAgentStore((s) => s.openReviewStep);
  const ask = useAgentStore((s) => s.ask);
  const setChatOpen = useAgentStore((s) => s.setChatOpen);
  const earlier = useAgentStore((s) => s.earlierMarks[stepKey(step)]);
  const [comment, setComment] = useState<string | null>(null);
  const top = useShowStep(step);

  const next = () => {
    const { reviewSteps } = useAgentStore.getState();
    const open = [...Array(count).keys()].map((i) => (index + 1 + i) % count).find((i) => !reviewSteps[i]?.status);
    if (open !== undefined) goTo(open);
  };

  const save = (tellAgent: boolean) => {
    const text = comment!.trim();
    mark(index, 'problem', text);
    setComment(null);
    if (tellAgent) {
      ask({
        kind: 'chat',
        routeId: step.routeId,
        text: `In the review I found a problem in step ${index + 1}, “${step.title}”: ${text}`,
      });
      setChatOpen(true);
    }
    next();
  };

  return (
    <>
      <div className="min-h-0 flex-1 space-y-3 overflow-y-auto p-3">
        <div ref={top} className="space-y-1">
          <h3 className="break-words text-sm font-semibold">{step.title}</h3>
          {step.routeId && step.routeId !== step.title && (
            <p className="break-all font-mono text-[11px] text-gray-500 dark:text-gray-400">{step.routeId}</p>
          )}
        </div>

        {step.text && (
          <div className="space-y-1">
            <p className="text-[10px] font-semibold text-violet-700 dark:text-violet-300">From the AI agent</p>
            <p className="whitespace-pre-wrap break-words">{step.text}</p>
          </div>
        )}

        <Design step={step} />

        <ul data-testid="review-facts" className="space-y-1">
          {facts(step, state).map((fact) => (
            <li key={fact} className="rounded bg-amber-100 p-2 text-amber-900 dark:bg-amber-900/30 dark:text-amber-200">{fact}</li>
          ))}
        </ul>

        {!state?.status && earlier && (
          <p className="text-gray-500 dark:text-gray-400">In an earlier review you said: {said(earlier)}. The code can be different now.</p>
        )}
      </div>

      <div className="space-y-2 border-t border-gray-300 p-3 dark:border-gray-700">
        {comment !== null ? (
          <form
            className="space-y-2"
            onSubmit={(e) => {
              e.preventDefault();
              save(false);
            }}
          >
            <textarea
              autoFocus
              aria-label="What is not OK"
              value={comment}
              maxLength={MAX_COMMENT}
              rows={3}
              onChange={(e) => setComment(e.target.value)}
              className="w-full rounded border border-gray-300 bg-white p-2 text-xs text-gray-800 dark:border-gray-600 dark:bg-gray-800 dark:text-gray-200"
            />
            <div className="flex flex-wrap gap-2">
              <button type="submit" disabled={!comment.trim()} className={MAIN}>Save</button>
              {active && (
                <button type="button" disabled={!comment.trim()} onClick={() => save(true)} className={MAIN}>
                  Save and tell the agent
                </button>
              )}
              <button type="button" onClick={() => setComment(null)} className={OTHER}>Cancel</button>
            </div>
          </form>
        ) : state?.status ? (
          <div className="flex items-start justify-between gap-2">
            <p data-testid="review-said" className="min-w-0 break-words">You said: {said(state)}</p>
            <button onClick={() => mark(index, null)} className={OTHER}>Undo</button>
          </div>
        ) : (
          <div className="flex gap-2">
            <button
              onClick={() => {
                mark(index, 'good');
                next();
              }}
              className={MAIN}
            >
              Looks good
            </button>
            <button onClick={() => setComment('')} className={OTHER}>Not OK…</button>
          </div>
        )}
        <div className="flex justify-between">
          <button disabled={index === 0} onClick={() => goTo(index - 1)} className={OTHER}>Previous</button>
          <span className="self-center text-gray-500 dark:text-gray-400">{index + 1} / {count}</span>
          <button disabled={index === count - 1} onClick={() => goTo(index + 1)} className={OTHER}>Next</button>
        </div>
      </div>
    </>
  );
}
