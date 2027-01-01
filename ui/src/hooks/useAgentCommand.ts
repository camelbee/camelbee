import { useEffect } from 'react';
import { useAgentStore } from '@/store/agentStore';
import { useDebuggerStore } from '@/store/debuggerStore';
import { usePanelStore, type Panel } from '@/store/panelStore';
import { matchMessageToEdge } from '@/utils/messageMatching';
import type { MessageEdge } from '@/utils/routeGraph';
import type { Message } from '@/types';

/** How long to wait for messages that are still being loaded. */
export const COMMAND_WAIT_MS = 10_000;

/** A message from one route to one endpoint, just complete enough to find its line in the diagram. */
function between(routeId: string, endpoint: string): Message {
  return {
    id: 0,
    exchangeId: '',
    exchangeEventType: 'SENDING',
    messageBody: null,
    headers: null,
    routeId,
    endpoint,
    endpointId: null,
    messageType: 'REQUEST',
    exception: null,
    timeStamp: '0',
    timeTaken: 0,
    parentExchangeId: null,
  };
}

/** A step of an earlier review or tutorial; the ids only go up. */
function isOld(guide: number | undefined, current: number | undefined): boolean {
  return guide !== undefined && current !== undefined && guide < current;
}

/**
 * Opens what an AI agent wants to show in the diagram, the message panel, the code panel or the waterfall.
 *
 * It runs again whenever messages or lines arrive, because the agent often points at something this
 * tab has not loaded yet. After a while it gives up and says so.
 *
 * @param edges the lines of the diagram, including the ones found in the messages.
 * @param ready whether the diagram is there.
 */
export function useAgentCommand(edges: MessageEdge[], ready: boolean): void {
  const pending = useAgentStore((s) => s.pending);
  const done = useAgentStore((s) => s.done);
  const messages = useDebuggerStore((s) => s.messages);
  const review = useAgentStore((s) => s.review);
  const tutorial = useAgentStore((s) => s.tutorial);

  useEffect(() => {
    if (!pending || !ready) return;
    const store = useDebuggerStore.getState();
    const isLoaded = pending.messageId === undefined || messages.some((m) => m.id === pending.messageId);
    /** Another maximized panel would hide what the agent shows. */
    const opened = (panel?: Panel) => {
      usePanelStore.getState().setMaximized((pending.maximize && panel) || null);
      done();
    };

    switch (pending.what) {
      case 'route':
        store.selectEdge(null);
        store.highlightRoute(pending.routeId ?? null);
        opened();
        break;
      case 'code':
      case 'settings': {
        const routeId = pending.routeId ?? '';
        const agent = useAgentStore.getState();
        store.selectEdge(null);
        store.highlightRoute(routeId);
        if (pending.code) {
          const { title, code, firstLine, failingFrom, failingTo, suggestion } = pending;
          agent.addSource(routeId, { title, code, firstLine, failingFrom, failingTo, suggestion });
        }
        agent.openCode({
          title: routeId,
          routeIds: [routeId],
          tab: pending.what === 'settings' ? 'settings' : pending.code ? 'java' : 'route',
        });
        opened('code');
        break;
      }
      case 'connection': {
        const edge = matchMessageToEdge(between(pending.routeId ?? '', pending.endpoint ?? ''), edges);
        if (edge) {
          // it takes the place of the messages, also when this line was selected already
          useAgentStore.getState().openCode(null);
          store.selectEdge(edge.id);
          opened('messages');
        }
        break;
      }
      case 'message': {
        const message = messages.find((m) => m.id === pending.messageId);
        if (!message) break;
        store.showAll();
        const edge = matchMessageToEdge(message, edges);
        if (edge) {
          useAgentStore.getState().openCode(null);
          store.selectEdge(edge.id, message.id);
          opened('messages');
        } else if (message.exchangeEventType === 'CREATED' || message.exchangeEventType === 'COMPLETED') {
          // these have no line in the diagram
          store.focusFlow(message.exchangeId);
          opened('waterfall');
        }
        break;
      }
      case 'flow':
        if (messages.some((m) => m.exchangeId === pending.exchangeId)) {
          store.showAll();
          store.focusFlow(pending.exchangeId!);
          opened('waterfall');
        }
        break;
      case 'waterfall':
        if (!isLoaded) break;
        store.setWaterfallOpen(true);
        opened('waterfall');
        break;
      case 'filter':
        if (!isLoaded) break;
        store.setFilterText(pending.text ?? '');
        opened();
        break;
      case 'timeline': {
        const position = messages.findIndex((m) => m.id === pending.messageId);
        if (position < 0) break;
        store.showAll();
        // the timeline only counts messages that have a line in the diagram
        store.setTimelineIndex(messages.slice(0, position + 1)
          .filter((m) => m.exchangeEventType === 'SENDING' || m.exchangeEventType === 'SENT').length);
        opened();
        break;
      }
      case 'review':
        if (isOld(pending.guide, review?.id)) return done();
        if (!review || (pending.guide ?? 0) > review.id) break;
        useAgentStore.getState().openReviewStep((pending.step ?? 1) - 1);
        opened();
        break;
      case 'tutorial':
        if (isOld(pending.guide, tutorial?.id)) return done();
        if (!tutorial || (pending.guide ?? 0) > tutorial.id) break;
        useAgentStore.getState().openTutorialStep((pending.step ?? 1) - 1);
        opened();
        break;
      case 'close':
        useAgentStore.getState().setTutorialOpen(false);
        useAgentStore.getState().setReviewOpen(false);
        store.selectEdge(null);
        store.setWaterfallOpen(false);
        useAgentStore.getState().openCode(null);
        opened();
        break;
      default:
        // metrics is another page, see useAgentLink
        break;
    }
  }, [pending, ready, edges, messages, review, tutorial, done]);

  // also when the diagram does not load, or the agent could not even open another page
  useEffect(() => {
    if (!pending) return undefined;
    const timer = setTimeout(
      () => done('CamelBee could not open this: it is not in the messages or the diagram of this page.'),
      ready ? COMMAND_WAIT_MS : 3 * COMMAND_WAIT_MS,
    );
    return () => clearTimeout(timer);
  }, [pending, ready, done]);
}
