import { useCallback, useEffect, useRef, useMemo, useState } from 'react';
import { useRoutes, useMessages, useHealth } from '@/api';
import { useDebuggerStore } from '@/store/debuggerStore';
import { useSettingsStore } from '@/store/settingsStore';
import { Toolbar } from '@/components/debugger/Toolbar';
import { RouteGraph } from '@/components/debugger/RouteGraph';
import { TimelineBar } from '@/components/debugger/TimelineBar';
import { MessagePanel } from '@/components/debugger/MessagePanel';
import { CodePanel } from '@/components/debugger/CodePanel';
import { ReviewPanel } from '@/components/debugger/ReviewPanel';
import { TutorialPanel } from '@/components/debugger/TutorialPanel';
import { WaterfallPanel } from '@/components/debugger/WaterfallPanel';
import { useAgentStore } from '@/store/agentStore';
import { usePanelStore } from '@/store/panelStore';
import { useAgentCommand } from '@/hooks/useAgentCommand';
import { buildRouteGraph, buildRouteTypeIndex, type MessageEdge } from '@/utils/routeGraph';

const NO_EDGES: MessageEdge[] = [];

export function DebuggerPage() {
  const { data: context, isLoading, error } = useRoutes();
  const healthRefreshRate = useSettingsStore((s) => s.healthRefreshRate);
  const healthUrl = useSettingsStore((s) => s.healthUrl);
  const { data: health } = useHealth(true, healthRefreshRate, healthUrl);

  const isTracing = useDebuggerStore((s) => s.isTracing);
  const tracingByUser = useDebuggerStore((s) => s.tracingByUser);
  const lastIndex = useDebuggerStore((s) => s.lastIndex);
  const addVersion = useDebuggerStore((s) => s.addVersion);
  const resetVersion = useDebuggerStore((s) => s.resetVersion);
  const appendMessages = useDebuggerStore((s) => s.appendMessages);
  const setCapReached = useDebuggerStore((s) => s.setCapReached);
  const clearGeneration = useDebuggerStore((s) => s.clearGeneration);

  // An AI agent can point at a message that was recorded while this tab was not tracing
  const pending = useAgentStore((s) => s.pending);
  const needsMessages = pending?.messageId !== undefined || pending?.what === 'flow';
  const messagesQuery = useMessages(lastIndex, addVersion, resetVersion, isTracing || needsMessages, tracingByUser);

  // Track the previous data reference so we only process new data once
  const prevDataRef = useRef<unknown>(null);

  useEffect(() => {
    const data = messagesQuery.data;
    if (!data || data === prevDataRef.current) return;
    prevDataRef.current = data;

    if (data.messages.length > 0 || data.info.addVersion !== addVersion || data.info.resetVersion !== resetVersion) {
      appendMessages(data.messages, data.info.addVersion, data.info.resetVersion, data.info.capReached);
    } else if (!!data.info.capReached !== useDebuggerStore.getState().capReached) {
      // a message that did not fit changes nothing else
      setCapReached(!!data.info.capReached);
    }
  }, [messagesQuery.data, addVersion, resetVersion, appendMessages, setCapReached]);

  // Build static edges for the message panel
  const staticEdges = useMemo(() => {
    if (!context) return [];
    return buildRouteGraph(context).edges;
  }, [context]);

  // Track dynamic edges RouteGraph synthesizes at runtime for hops the static topology didn't
  // declare (e.g. a dynamicRouter's runtime-only targets) - not surfaced as a toolbar alert
  // (removed 2026-08-15: it treated "an EIP that's inherently impossible to know statically" the
  // same as "the tracer got something wrong", so it fired on every route using such an EIP and
  // taught users to ignore it). Still tracked here purely so MessagePanel can resolve one of
  // these edges by id when clicked directly on the canvas - the node/edge/message flow itself
  // renders and is fully inspectable regardless of this list.
  // They belong to one generation of messages: the diagram can already have added those of the new
  // messages by the time this page hears that the old ones were cleared.
  const [learned, setLearned] = useState<{ generation: number; edges: MessageEdge[] }>({ generation: 0, edges: NO_EDGES });
  const dynamicEdges = learned.generation === clearGeneration ? learned.edges : NO_EDGES;

  // Closed by default: it costs vertical space the graph would otherwise use, and is a
  // "why was this slow" tool rather than something needed on every visit.
  const waterfallOpen = useDebuggerStore((s) => s.waterfallOpen);
  const setWaterfallOpen = useDebuggerStore((s) => s.setWaterfallOpen);

  // The code and the messages share one place, so opening messages closes the code
  const codeTarget = useAgentStore((s) => s.codeTarget);
  const openCode = useAgentStore((s) => s.openCode);
  const selectedEdgeId = useDebuggerStore((s) => s.selectedEdgeId);
  const setMaximized = usePanelStore((s) => s.setMaximized);
  useEffect(() => {
    if (!selectedEdgeId) return;
    openCode(null);
    // or its messages would open behind the waterfall
    if (usePanelStore.getState().maximized === 'waterfall') setMaximized(null);
  }, [selectedEdgeId, openCode, setMaximized]);

  const onDynamicEdgeAdded = useCallback((edge: MessageEdge) => {
    const generation = useDebuggerStore.getState().clearGeneration;
    setLearned((prev) => {
      const edges = prev.generation === generation ? prev.edges : NO_EDGES;
      if (edges.some((e) => e.id === edge.id)) return prev;
      return { generation, edges: [...edges, edge] };
    });
  }, []);

  // Reset dynamic edges when the topology changes. RouteGraph drops the matching edges/nodes too.
  useEffect(() => {
    setLearned({ generation: 0, edges: NO_EDGES });
  }, [context]);

  // Merge static + dynamic edges for MessagePanel
  /** Route id to component type, so the waterfall can badge a flow the way the graph badges a node. */
  const routeTypes = useMemo(
    () => (context ? buildRouteTypeIndex(buildRouteGraph(context).nodes) : new Map<string, string>()),
    [context],
  );

  const allEdges = useMemo(
    () => [...staticEdges, ...dynamicEdges],
    [staticEdges, dynamicEdges],
  );

  useAgentCommand(allEdges, !!context);

  if (isLoading) {
    return (
      <div className="flex flex-1 items-center justify-center">
        <span className="text-sm text-gray-500 dark:text-gray-400">Loading routes…</span>
      </div>
    );
  }

  if (error) {
    return (
      <div className="flex flex-1 items-center justify-center">
        <span className="text-sm text-red-600 dark:text-red-400">
          Failed to load routes: {(error as Error).message}
        </span>
      </div>
    );
  }

  return (
    <div className="relative flex flex-1 flex-col overflow-hidden">
      <Toolbar
        context={context}
        health={health ?? undefined}
        waterfallOpen={waterfallOpen}
        onToggleWaterfall={() => setWaterfallOpen(!waterfallOpen)}
      />

      {/* A maximized panel fills this part: the toolbar and the timeline stay usable */}
      <div className="relative flex min-h-0 flex-1 flex-col">
        <div className="flex flex-1 overflow-hidden">
          <ReviewPanel />
          <TutorialPanel />
          <div className="flex-1">
            {context && (
              <RouteGraph context={context} onDynamicEdgeAdded={onDynamicEdgeAdded} />
            )}
          </div>
          {codeTarget ? <CodePanel /> : <MessagePanel edges={allEdges} />}
        </div>

        {waterfallOpen && (
          <WaterfallPanel edges={allEdges} routeTypes={routeTypes} onClose={() => setWaterfallOpen(false)} />
        )}
      </div>

      <TimelineBar />
    </div>
  );
}