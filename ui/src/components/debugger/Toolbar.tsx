import { useState, useEffect, useRef } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import type { CamelBeeContext } from '@/types';
import type { HealthResponse } from '@/api';
import { useTraceStatus, useDeleteMessages, useCaptureFilter } from '@/api';
import { useDebuggerStore } from '@/store/debuggerStore';
import { HealthPanel } from '@/components/HealthPanel';

interface ToolbarProps {
  context: CamelBeeContext | undefined;
  health?: HealthResponse;
  waterfallOpen?: boolean;
  onToggleWaterfall?: () => void;
}

export function Toolbar({ context, health, waterfallOpen, onToggleWaterfall }: ToolbarProps) {
  const isTracing = useDebuggerStore((s) => s.isTracing);
  const setTracing = useDebuggerStore((s) => s.setTracing);
  const setFilterText = useDebuggerStore((s) => s.setFilterText);
  const filterText = useDebuggerStore((s) => s.filterText);
  const clearMessages = useDebuggerStore((s) => s.clearMessages);
  const capReached = useDebuggerStore((s) => s.capReached);

  const [localFilter, setLocalFilter] = useState(filterText);
  const debounceRef = useRef<ReturnType<typeof setTimeout>>(undefined);

  useEffect(() => {
    debounceRef.current = setTimeout(() => setFilterText(localFilter), 250);
    return () => clearTimeout(debounceRef.current);
  }, [localFilter, setFilterText]);

  // the filter can also be cleared from outside, to show a message that it hides
  useEffect(() => setLocalFilter(filterText), [filterText]);

  const queryClient = useQueryClient();
  const traceStatus = useTraceStatus();
  const deleteMessages = useDeleteMessages();
  const captureFilter = useCaptureFilter();

  /*
   Deliberately NOT debounced into the server the way localFilter is. This decides what the server
   records, so changing it mid-session throws away what matched the previous value - it is applied
   when tracing starts, or explicitly with Enter, never on every keystroke.
  */
  const [localCaptureFilter, setLocalCaptureFilter] = useState('');

  const applyCaptureFilter = () => captureFilter.mutate(localCaptureFilter);

  const handleToggleTrace = () => {
    const next = !isTracing;
    if (next) {
      // applied before tracing starts, so nothing outside the investigation is ever recorded
      captureFilter.mutate(localCaptureFilter);
    }
    if (next) {
      // Clear old messages before starting a new tracing session
      deleteMessages.mutate(undefined, {
        onSuccess: () => {
          clearMessages();
          queryClient.removeQueries({ queryKey: ['messages'] });
          traceStatus.mutate('ACTIVE', {
            onSuccess: () => setTracing(true),
          });
        },
      });
    } else {
      traceStatus.mutate('INACTIVE', {
        onSuccess: () => setTracing(false),
      });
    }
  };

  const handleDelete = () => {
    deleteMessages.mutate(undefined, {
      onSuccess: () => {
        clearMessages();
        queryClient.removeQueries({ queryKey: ['messages'] });
      },
    });
  };

  return (
    <div className="flex items-center gap-4 border-b border-gray-300 bg-white px-4 py-2 dark:border-gray-700 dark:bg-gray-900">
      {/* Health + Context info */}
      <HealthPanel context={context} health={health} />
      <div className="flex items-center gap-3 text-xs text-gray-500 dark:text-gray-400">
        {context && (
          <>
            <span className="font-semibold text-gray-800 dark:text-gray-200">{context.name}</span>
            <span>{context.framework}</span>
            <span>Camel {context.camelVersion}</span>
          </>
        )}
      </div>

      <div className="flex-1" />

      {/* Cap-reached warning (roadmap #12) */}
      {capReached && (
        <span
          role="status"
          title="Recording has stopped: camelbee.tracer-max-messages-count or camelbee.tracer-max-total-size has been reached. Clear the messages to record again."
          className="rounded bg-amber-500/20 px-2 py-1 text-[11px] font-medium text-amber-700 dark:text-amber-400"
        >
          ⚠ Message cap reached
        </span>
      )}

      {/* Capture filter - what the SERVER records. Applied on Enter or when tracing starts. */}
      <input
        type="text"
        aria-label="Only trace messages containing"
        placeholder="Only trace containing…"
        title={
          'Recorded server-side: only exchanges whose body or headers contain this text are traced'
          + ', along with the branches they spawn. Empty records everything.'
          + '\nApplied when tracing starts, or press Enter.'
        }
        value={localCaptureFilter}
        onChange={(e) => setLocalCaptureFilter(e.target.value)}
        onKeyDown={(e) => {
          if (e.key === 'Enter') {
            applyCaptureFilter();
          }
        }}
        className="w-48 rounded border border-amber-400 bg-amber-50 px-2 py-1 text-xs text-gray-800 placeholder-amber-700/60 focus:border-amber-500 focus:outline-none dark:border-amber-600/60 dark:bg-amber-950/30 dark:text-gray-200 dark:placeholder-amber-500/60"
      />

      {/* Display filter - hides already-recorded messages, client side only */}
      <input
        type="text"
        aria-label="Filter messages"
        placeholder="Filter messages…"
        title="Hides messages already recorded. Does not change what is traced."
        value={localFilter}
        onChange={(e) => setLocalFilter(e.target.value)}
        className="w-48 rounded border border-gray-300 bg-gray-50 px-2 py-1 text-xs text-gray-800 placeholder-gray-400 focus:border-blue-500 focus:outline-none dark:border-gray-600 dark:bg-gray-800 dark:text-gray-200 dark:placeholder-gray-500"
      />

      {/* Trace toggle */}
      <button
        onClick={handleToggleTrace}
        disabled={traceStatus.isPending}
        className={`rounded px-3 py-1 text-xs font-medium transition ${
          isTracing
            ? 'bg-red-600 hover:bg-red-700 text-white'
            : 'bg-green-600 hover:bg-green-700 text-white'
        } disabled:opacity-50`}
      >
        {isTracing ? 'Stop Tracing' : 'Start Tracing'}
      </button>

      {/* Waterfall toggle */}
      {onToggleWaterfall && (
        <button
          onClick={onToggleWaterfall}
          aria-pressed={!!waterfallOpen}
          className={`rounded px-3 py-1 text-xs font-medium transition ${
            waterfallOpen
              ? 'bg-blue-600 text-white hover:bg-blue-700'
              : 'bg-gray-200 text-gray-800 hover:bg-gray-300 dark:bg-gray-700 dark:text-gray-200 dark:hover:bg-gray-600'
          }`}
        >
          Waterfall
        </button>
      )}

      {/* Delete messages */}
      <button
        onClick={handleDelete}
        disabled={deleteMessages.isPending}
        className="rounded bg-gray-200 px-3 py-1 text-xs font-medium text-gray-800 transition hover:bg-gray-300 disabled:opacity-50 dark:bg-gray-700 dark:text-gray-200 dark:hover:bg-gray-600"
      >
        Clear
      </button>
    </div>
  );
}