import { useEffect, useRef } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { linkWithAgent, type AgentCommand, type Screen } from '@/api/agent';
import { MAX_KEPT_QUESTIONS, openQuestions, setScreenSource, useAgentStore } from '@/store/agentStore';
import { useDebuggerStore } from '@/store/debuggerStore';
import { usePanelStore } from '@/store/panelStore';
import { useSettingsStore } from '@/store/settingsStore';

/** How often the server is asked when nothing changes. */
export const LINK_INTERVAL_MS = 3000;
/** How long after the last change the server is told about it. */
export const LINK_DELAY_MS = 500;

/** Longer texts would make the request larger than the server accepts. */
const MAX_FILTER = 200;
const MAX_ENDPOINT = 1000;

/** What the server gets to know about this tab: no message texts, only what is selected. */
export function describeScreen(pathname: string): Screen {
  const s = useDebuggerStore.getState();
  const page = pathname.replace(/^\/+/, '') || 'debugger';
  if (page !== 'debugger') return { page };
  const agent = useAgentStore.getState();
  const codeOf = agent.codeRouteId ?? s.highlightedRouteId;
  const selection = s.selection?.endpoint
    ? { ...s.selection, endpoint: s.selection.endpoint.slice(0, MAX_ENDPOINT) }
    : s.selection;
  return {
    page,
    filter: s.filterText.slice(0, MAX_FILTER) || undefined,
    timelinePosition: s.timelineIndex,
    timelineTotal: s.filteredMessages.length,
    reviewStep: agent.reviewOpen && agent.review ? agent.reviewStep + 1 : undefined,
    tutorialStep: agent.tutorialOpen && agent.tutorial ? agent.tutorialStep + 1 : undefined,
    selected: selection ?? (codeOf ? { type: 'route', routeId: codeOf } : undefined),
  };
}

/**
 * Keeps the server informed about the screen, and picks up what an AI agent wants to show.
 *
 * When the server says that this is switched off, it was asked once and is never asked again.
 */
export function useAgentLink(): void {
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const pathRef = useRef(pathname);
  pathRef.current = pathname;

  const enabled = useAgentStore((s) => s.enabled);
  const pending = useAgentStore((s) => s.pending);
  const syncRef = useRef<() => void>(() => {});

  useEffect(() => setScreenSource(() => describeScreen(pathRef.current)), []);

  useEffect(() => {
    let stopped = false;
    let busy = false;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let lastSent = '';

    const isChanged = () => JSON.stringify(describeScreen(pathRef.current)) !== lastSent;

    const hasToSend = () => {
      const { outbox, marks } = useAgentStore.getState();
      return outbox.length > 0 || marks.length > 0;
    };

    const plan = (delay: number) => {
      clearTimeout(timer);
      if (!stopped) timer = setTimeout(() => void sync(), delay);
    };

    const sync = async () => {
      if (busy || stopped) return;
      busy = true;
      const agent = useAgentStore.getState();
      const question = agent.outbox[0];
      const mark = agent.marks[0];
      const screen = describeScreen(pathRef.current);
      lastSent = JSON.stringify(screen);
      const { tracingChanges } = useDebuggerStore.getState();
      let next = LINK_INTERVAL_MS;
      try {
        const unsent = agent.outbox.filter((q) => q !== question).map((q) => q.id);
        const answer = await linkWithAgent({ tab: agent.tab, screen, lastCommand: agent.lastCommand, question,
          review: agent.review?.id ?? 0, mark, tutorial: agent.tutorial?.id ?? 0,
          waitingFor: openQuestions(agent).map((q) => q.id).filter((id) => !unsent.includes(id)).slice(-MAX_KEPT_QUESTIONS) });
        if (stopped) return;
        if (question) useAgentStore.getState().sent(question.id);
        if (mark) useAgentStore.getState().markSent(mark);
        useAgentStore.getState().receive(answer, useSettingsStore.getState().followAgent);
        if (!answer.enabled) {
          stopped = true;
          return;
        }
        const state = useDebuggerStore.getState();
        // the user may have pressed the button while this answer was on its way; then it is outdated
        if (answer.tracingOn !== undefined && answer.tracingOn !== state.isTracing
          && state.tracingChanges === tracingChanges) {
          state.setTracing(answer.tracingOn, false);
        }
        if (hasToSend()) next = 0;
      } catch (e) {
        // an older server without this endpoint; any other problem can be over the next time
        if (useAgentStore.getState().enabled === null && /^4\d\d /.test((e as Error).message)) {
          stopped = true;
          return;
        }
      } finally {
        busy = false;
        // a change during the call was not part of it
        plan(next > 0 && isChanged() ? LINK_DELAY_MS : next);
      }
    };

    /** Something may have changed: soon when it did, otherwise at the next regular time. */
    syncRef.current = () => {
      if (stopped || busy) return;
      if (isChanged() || hasToSend()) {
        plan(LINK_DELAY_MS);
      }
    };

    void sync();
    const unsubscribe = [
      useDebuggerStore.subscribe(() => syncRef.current()),
      useAgentStore.subscribe((s, before) => {
        if (s.outbox !== before.outbox || s.marks.length > before.marks.length || s.codeRouteId !== before.codeRouteId
          || s.tutorialStep !== before.tutorialStep || s.reviewStep !== before.reviewStep) syncRef.current();
      }),
    ];
    return () => {
      stopped = true;
      clearTimeout(timer);
      unsubscribe.forEach((stop) => stop());
    };
  }, []);

  useEffect(() => {
    if (enabled) syncRef.current();
  }, [pathname, enabled]);

  // The metrics page is complete once it is open; the debugger page opens the others itself, because
  // it knows the diagram and the messages.
  const openedFor = useRef<{ command: AgentCommand | null; arrived: boolean }>({ command: null, arrived: false });
  useEffect(() => {
    if (!pending) return;
    if (openedFor.current.command === pending) {
      // the user went to another page, and must not be pulled back
      if (pathname === '/debugger') openedFor.current.arrived = true;
      else if (openedFor.current.arrived) useAgentStore.getState().done();
      return;
    }
    openedFor.current = { command: pending, arrived: pathname === '/debugger' };
    const isMetrics = pending.what === 'metrics' || pending.what === 'metrics_diagram';
    navigate(isMetrics ? '/metrics' : '/debugger');
    if (isMetrics) {
      // or a maximized panel would hide it
      usePanelStore.getState().setMaximized(null);
      useDebuggerStore.getState().setMetricsView(pending.what === 'metrics' ? 'charts' : 'topology');
      useAgentStore.getState().done();
    }
  }, [pending, navigate, pathname]);
}
