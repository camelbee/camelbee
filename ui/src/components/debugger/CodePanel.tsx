import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { fetchRouteCode } from '@/api/agent';
import { isOverdue, useAgentStore } from '@/store/agentStore';
import { AgentAnswer } from '@/components/AgentAnswer';
import { CODE_CLASS } from '@/components/SourceCode';
import { MaximizeButton } from '@/components/MaximizeButton';
import { useMaximize } from '@/hooks/useMaximize';

type Tab = 'route' | 'settings' | 'java' | 'ask';

const NO_AGENT = 'No AI agent seen recently. Connect one to /camelbee/mcp to use this.';

/** The code and settings behind a box of the diagram, and questions about it to an AI agent. */
export function CodePanel() {
  const target = useAgentStore((s) => s.codeTarget);
  const openCode = useAgentStore((s) => s.openCode);
  const enabled = useAgentStore((s) => s.enabled);
  const agentActive = useAgentStore((s) => s.agentActive);

  const [tab, setTab] = useState<Tab>('route');
  const routeId = useAgentStore((s) => s.codeRouteId);
  const setRouteId = useAgentStore((s) => s.openCodeRoute);
  const { maximized, toggle: toggleMaximized } = useMaximize('code', !!target);

  useEffect(() => {
    setTab(target?.tab ?? 'route');
  }, [target]);

  const { data, error, isLoading } = useQuery({
    queryKey: ['route-code', routeId],
    queryFn: () => fetchRouteCode(routeId!),
    enabled: !!routeId,
    retry: false,
  });

  if (!target) return null;

  const tabs: { id: Tab; label: string; off?: boolean }[] = [
    { id: 'route', label: 'Route' },
    { id: 'settings', label: 'Settings' },
    ...(enabled
      ? [
          { id: 'java' as const, label: 'Java class', off: !agentActive },
          { id: 'ask' as const, label: 'Ask the agent', off: !agentActive },
        ]
      : []),
  ];

  return (
    <aside
      data-testid="code-panel"
      aria-label={`Code of ${target.title}`}
      className={`flex flex-col border-l border-gray-300 bg-gray-50 dark:border-gray-700 dark:bg-gray-900 ${
        maximized ? 'absolute inset-0 z-20' : 'h-full w-[460px] shrink-0'
      }`}
    >
      <div className="flex items-center justify-between gap-2 border-b border-gray-300 px-3 py-2 dark:border-gray-700">
        <span className="truncate text-xs font-semibold text-gray-800 dark:text-gray-200" title={target.title}>
          {target.title}
        </span>
        <div className="flex shrink-0 items-center gap-3">
          <MaximizeButton name="code" maximized={maximized} onToggle={toggleMaximized} />
          <button
            onClick={() => openCode(null)}
            aria-label="Close code panel"
            className="text-gray-500 hover:text-gray-800 dark:text-gray-400 dark:hover:text-gray-200"
          >
            ✕
          </button>
        </div>
      </div>

      {target.routeIds.length > 1 && (
        <label className="flex items-center gap-2 border-b border-gray-300 px-3 py-1.5 text-xs text-gray-500 dark:border-gray-700 dark:text-gray-400">
          Called by
          <select
            value={routeId ?? ''}
            onChange={(e) => setRouteId(e.target.value)}
            className="min-w-0 flex-1 rounded border border-gray-300 bg-white px-1 py-0.5 text-gray-800 dark:border-gray-600 dark:bg-gray-800 dark:text-gray-200"
          >
            {target.routeIds.map((id) => (
              <option key={id}>{id}</option>
            ))}
          </select>
        </label>
      )}

      <div role="tablist" className="flex gap-1 border-b border-gray-300 px-2 py-1 dark:border-gray-700">
        {tabs.map((t) => (
          <button
            key={t.id}
            role="tab"
            aria-selected={tab === t.id}
            disabled={t.off}
            title={t.off ? NO_AGENT : undefined}
            onClick={() => setTab(t.id)}
            className={`rounded px-2 py-1 text-xs font-medium disabled:cursor-not-allowed disabled:opacity-40 ${
              tab === t.id
                ? 'bg-gray-200 text-gray-900 dark:bg-gray-700 dark:text-white'
                : 'text-gray-500 hover:text-gray-800 dark:text-gray-400 dark:hover:text-gray-200'
            }`}
          >
            {t.label}
          </button>
        ))}
      </div>

      <div role="tabpanel" className="flex min-h-0 flex-1 flex-col gap-2 overflow-y-auto p-3 text-xs text-gray-600 dark:text-gray-300">
        {(tab === 'route' || tab === 'settings') && isLoading && <p>Loading…</p>}
        {(tab === 'route' || tab === 'settings') && error && (
          <p className="text-red-600 dark:text-red-400">Could not load the code: {error.message}</p>
        )}
        {tab === 'route' && data && (
          <>
            <pre className={CODE_CLASS}>{data.code}</pre>
            <p className="text-[10px] text-gray-400 dark:text-gray-500">
              {data.note ?? 'As Camel loaded it. The source in the project can look different.'}
            </p>
          </>
        )}
        {tab === 'settings' && data && <Settings settings={data.settings} />}
        {routeId && tab === 'java' && <AgentAnswers routeId={routeId} kind="java" onAsked={() => setTab('ask')} />}
        {routeId && tab === 'ask' && <AgentAnswers routeId={routeId} kind="ask" onAsked={() => setTab('ask')} />}
      </div>
    </aside>
  );
}

function Settings({ settings }: { settings: { key: string; value: string | null }[] }) {
  if (settings.length === 0) return <p>This route uses no settings.</p>;
  return (
    <dl className="space-y-2">
      {settings.map(({ key, value }) => (
        <div key={key}>
          <dt className="break-all font-mono text-[11px] text-gray-500 dark:text-gray-400">{key}</dt>
          <dd className="break-all font-mono text-[11px] text-gray-800 dark:text-gray-200">
            {value ?? <em className="text-gray-400 dark:text-gray-500">not set</em>}
          </dd>
        </div>
      ))}
    </dl>
  );
}

/** The questions about this route with their answers, and a way to ask one. */
function AgentAnswers({ routeId, kind, onAsked }: { routeId: string; kind: 'java' | 'ask'; onAsked: () => void }) {
  const all = useAgentStore((s) => s.questions);
  const answers = useAgentStore((s) => s.answers);
  const ask = useAgentStore((s) => s.ask);
  const source = useAgentStore((s) => (kind === 'java' ? s.sources[routeId] : undefined));
  const [text, setText] = useState('');
  const onAsk = (request: string) => {
    ask({ kind: 'ask', routeId, text: request });
    onAsked();
  };

  const questions = useMemo(
    () => all.filter((q) => q.kind === kind && q.routeId === routeId),
    [all, kind, routeId],
  );

  const button = (label: string, disabled = false): ReactNode => (
    <button
      type="submit"
      disabled={disabled}
      className="rounded bg-violet-600 px-3 py-1 text-xs font-medium text-white hover:bg-violet-700 disabled:opacity-40"
    >
      {label}
    </button>
  );

  return (
    <>
      {source && <AgentAnswer id="" answer={{ id: '', ...source }} onAsk={onAsk} />}
      {questions.map((q) => {
        return (
          <div key={q.id} className="space-y-1">
            {q.text && <p className="font-medium text-gray-800 dark:text-gray-200">{q.text}</p>}
            <AgentAnswer id={q.id} answer={answers[q.id]} onAsk={onAsk} />
          </div>
        );
      })}
      {kind === 'java' ? (
        // again when the earlier question is gone
        !source && questions.every((q) => answers[q.id]?.lost || (!answers[q.id] && isOverdue(q))) && (
          <form
            onSubmit={(e) => {
              e.preventDefault();
              ask({ kind, routeId });
            }}
          >
            <p className="mb-2">The application only has compiled classes. The agent can send the source from the project.</p>
            {button('Ask for the Java class')}
          </form>
        )
      ) : (
        <form
          className="space-y-2"
          onSubmit={(e) => {
            e.preventDefault();
            if (!text.trim()) return;
            ask({ kind, routeId, text: text.trim() });
            setText('');
          }}
        >
          <textarea
            aria-label="Question about this route"
            value={text}
            maxLength={2000}
            rows={3}
            onChange={(e) => setText(e.target.value)}
            className="w-full rounded border border-gray-300 bg-white p-2 text-xs text-gray-800 dark:border-gray-600 dark:bg-gray-800 dark:text-gray-200"
          />
          {button('Ask', !text.trim())}
        </form>
      )}
    </>
  );
}
