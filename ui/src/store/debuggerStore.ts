import { create } from 'zustand';
import type { Message } from '@/types';
import type { Screen } from '@/api/agent';

interface DebuggerState {
  /* Message accumulation */
  messages: Message[];
  addVersion: number;
  resetVersion: number;
  lastIndex: number;

  /* Timeline */
  timelineIndex: number;
  prevTimelineIndex: number;

  /* Filtering */
  filterText: string;
  filteredMessages: Message[];

  /* Controls */
  isTracing: boolean;
  /** Counts the changes of `isTracing`, to notice that an answer of the server is outdated. */
  tracingChanges: number;
  /** The user switched tracing on in this tab, rather than an agent or another tab. */
  tracingByUser: boolean;
  selectedEdgeId: string | null;
  /** The message to open within the selected edge; the last one when null. */
  focusMessageId: number | null;
  /** The flow to open in the waterfall. */
  focusExchangeId: string | null;
  /** The route that an AI agent points at. */
  highlightedRouteId: string | null;
  waterfallOpen: boolean;
  metricsView: 'topology' | 'charts';
  /** What the message panel shows, with the numbers as the user sees them. */
  selection: Screen['selected'] | null;

  /** True once the server-side tracer-max-messages-count cap has been hit (roadmap #12). */
  capReached: boolean;

  /**
   * Bumped by {@link clearMessages}. Dynamic graph state (the edges and nodes RouteGraph
   * synthesizes for hops the static topology did not predict) is derived from the messages, but
   * lives in component state rather than here - it is React Flow state that the graph mutates.
   * Watching this lets those components drop it when the messages it came from are gone.
   */
  clearGeneration: number;

  /* Actions */
  appendMessages: (
    newMessages: Message[],
    newAddVersion: number,
    newResetVersion: number,
    newCapReached?: boolean,
  ) => void;
  setTimelineIndex: (index: number) => void;
  stepForward: () => void;
  stepBack: () => void;
  setFilterText: (text: string) => void;
  setTracing: (active: boolean, byUser?: boolean) => void;
  setCapReached: (capReached: boolean) => void;
  selectEdge: (edgeId: string | null, messageId?: number) => void;
  focusFlow: (exchangeId: string) => void;
  highlightRoute: (routeId: string | null) => void;
  setWaterfallOpen: (open: boolean) => void;
  setMetricsView: (view: 'topology' | 'charts') => void;
  setSelection: (selection: Screen['selected'] | null) => void;
  /** Drops the filter and goes to the end of the timeline, so that every message can be shown. */
  showAll: () => void;
  clearMessages: () => void;
}

/**
 * Filter messages for the timeline. Only SENDING and SENT events are included
 * because CREATED and COMPLETED events have no endpoint information and cannot
 * be matched to edges in the topology graph.
 */
function applyFilter(messages: Message[], text: string): Message[] {
  const edgeMessages = messages.filter(
    (m) => m.exchangeEventType === 'SENDING' || m.exchangeEventType === 'SENT',
  );
  if (!text) return edgeMessages;
  const lower = text.toLowerCase();
  return edgeMessages.filter(
    (m) =>
      m.messageBody?.toLowerCase().includes(lower) ||
      m.headers?.toLowerCase().includes(lower),
  );
}

export const useDebuggerStore = create<DebuggerState>((set, get) => ({
  messages: [],
  addVersion: -1,
  resetVersion: -1,
  lastIndex: 0,
  timelineIndex: 0,
  prevTimelineIndex: 0,
  filterText: '',
  filteredMessages: [],
  isTracing: false,
  tracingChanges: 0,
  tracingByUser: false,
  selectedEdgeId: null,
  focusMessageId: null,
  focusExchangeId: null,
  highlightedRouteId: null,
  waterfallOpen: false,
  metricsView: 'topology',
  selection: null,
  capReached: false,
  clearGeneration: 0,

  appendMessages: (newMessages, newAddVersion, newResetVersion, newCapReached = false) => {
    const state = get();

    // If reset version changed, server cleared messages
    if (newResetVersion !== state.resetVersion && state.resetVersion !== -1) {
      const filtered = applyFilter(newMessages, state.filterText);
      set({
        messages: newMessages,
        addVersion: newAddVersion,
        resetVersion: newResetVersion,
        lastIndex: newMessages.length,
        filteredMessages: filtered,
        timelineIndex: filtered.length,
        prevTimelineIndex: 0,
        capReached: newCapReached,
        // what the diagram learned from the old messages goes too
        clearGeneration: state.clearGeneration + 1,
      });
      return;
    }

    const merged = [...state.messages, ...newMessages];
    const filtered = applyFilter(merged, state.filterText);
    set({
      messages: merged,
      addVersion: newAddVersion,
      resetVersion: newResetVersion,
      lastIndex: merged.length,
      filteredMessages: filtered,
      timelineIndex: filtered.length,
      prevTimelineIndex: state.timelineIndex,
      capReached: newCapReached,
    });
  },

  setTimelineIndex: (index) => {
    set((s) => ({
      prevTimelineIndex: s.timelineIndex,
      timelineIndex: index,
    }));
  },

  stepForward: () => {
    set((s) => {
      const next = Math.min(s.timelineIndex + 1, s.filteredMessages.length);
      return { prevTimelineIndex: s.timelineIndex, timelineIndex: next };
    });
  },

  stepBack: () => {
    set((s) => {
      const prev = Math.max(s.timelineIndex - 1, 0);
      return { prevTimelineIndex: s.timelineIndex, timelineIndex: prev };
    });
  },

  setFilterText: (text) => {
    const state = get();
    const filtered = applyFilter(state.messages, text);
    set({
      filterText: text,
      filteredMessages: filtered,
      timelineIndex: filtered.length,
      prevTimelineIndex: 0,
    });
  },

  setCapReached: (capReached) => set({ capReached }),
  setTracing: (active, byUser = true) =>
    set((s) => ({ isTracing: active, tracingByUser: active && byUser, tracingChanges: s.tracingChanges + 1 })),

  selectEdge: (edgeId, messageId) =>
    set({ selectedEdgeId: edgeId, focusMessageId: messageId ?? null, highlightedRouteId: null }),
  focusFlow: (exchangeId) => set({ focusExchangeId: exchangeId, waterfallOpen: true }),
  highlightRoute: (highlightedRouteId) => set({ highlightedRouteId }),
  setWaterfallOpen: (open) => set((s) => ({ waterfallOpen: open, focusExchangeId: open ? s.focusExchangeId : null })),
  setMetricsView: (metricsView) => set({ metricsView }),
  setSelection: (selection) => set({ selection }),
  showAll: () => {
    const state = get();
    if (state.filterText) state.setFilterText('');
    state.setTimelineIndex(get().filteredMessages.length);
  },

  clearMessages: () =>
    set((state) => ({
      clearGeneration: state.clearGeneration + 1,
      messages: [],
      filteredMessages: [],
      lastIndex: 0,
      timelineIndex: 0,
      prevTimelineIndex: 0,
      addVersion: -1,
      resetVersion: -1,
      selectedEdgeId: null,
      focusMessageId: null,
      focusExchangeId: null,
      capReached: false,
    })),
}));
