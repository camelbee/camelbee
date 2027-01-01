import { useEffect, useRef } from 'react';
import type { GuideStep } from '@/api/agent';
import { useAgentStore } from '@/store/agentStore';
import { useDebuggerStore } from '@/store/debuggerStore';

const BUTTON = 'rounded px-3 py-1 text-xs font-medium disabled:cursor-not-allowed disabled:opacity-40';
export const MAIN = `${BUTTON} bg-violet-600 text-white hover:bg-violet-700`;
export const OTHER = `${BUTTON} bg-gray-200 text-gray-800 hover:bg-gray-300 dark:bg-gray-700 dark:text-gray-200 dark:hover:bg-gray-600`;

/** Lets the diagram and the code panel follow the step. The result belongs at the top of the step. */
export function useShowStep(step: GuideStep) {
  const top = useRef<HTMLDivElement>(null);
  const codeEnabled = useAgentStore((s) => s.codeEnabled);
  const openCode = useAgentStore((s) => s.openCode);

  useEffect(() => {
    top.current?.scrollIntoView?.({ block: 'nearest' });
    const diagram = useDebuggerStore.getState();
    diagram.selectEdge(null);
    diagram.highlightRoute(step.routeId ?? null);
    if (!codeEnabled || !step.routeId) {
      openCode(null);
      return;
    }
    const hasSource = !!useAgentStore.getState().sources[step.routeId];
    openCode({ title: step.routeId, routeIds: [step.routeId], tab: hasSource ? 'java' : 'route' });
  }, [step, codeEnabled, openCode]);

  return top;
}

/** The part of the design document that belongs to the step. */
export function Design({ step }: { step: GuideStep }) {
  if (!step.designText && !step.designDocument) return null;
  return (
    <figure data-testid="step-design" className="space-y-1 border-l-2 border-violet-400 pl-2">
      <figcaption className="text-[10px] font-semibold text-gray-500 dark:text-gray-400">
        Design{step.designDocument ? `: ${step.designDocument}` : ''} (as quoted by the agent)
      </figcaption>
      {step.designText && <blockquote className="whitespace-pre-wrap break-words">{step.designText}</blockquote>}
    </figure>
  );
}
