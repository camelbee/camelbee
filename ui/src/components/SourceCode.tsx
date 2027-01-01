import { useEffect, useMemo, useRef, useState } from 'react';
import type { Source } from '@/store/agentStore';
import { lineDiff, type DiffLine } from '@/utils/lineDiff';

export const CODE_CLASS =
  'overflow-auto whitespace-pre rounded bg-gray-200 p-2 font-mono text-[11px] text-gray-800 dark:bg-gray-800 dark:text-gray-200';

const COLORS: Record<DiffLine['type'], string> = {
  same: '',
  removed: 'bg-red-200 dark:bg-red-950',
  added: 'bg-green-200 dark:bg-green-950',
};
const SIGNS: Record<DiffLine['type'], string> = { same: ' ', removed: '-', added: '+' };

/** The number is drawn by CSS, so that copying the code does not copy it. */
const NUMBER = 'before:mr-2 before:inline-block before:w-8 before:select-none before:text-right '
  + 'before:text-gray-500 before:content-[attr(data-line)]';

/** A source of the project from the agent, with the lines that fail and what it would change. Always plain text. */
export function SourceCode({ source, onApply }: { source: Source; onApply?: () => void }) {
  const { code, firstLine = 1, failingFrom, failingTo = failingFrom, suggestion } = source;
  const [showChange, setShowChange] = useState(false);
  const [asked, setAsked] = useState(false);
  const failing = useRef<HTMLSpanElement>(null);

  useEffect(() => {
    setShowChange(false);
    setAsked(false);
  }, [code, suggestion]);

  useEffect(() => {
    if (!showChange) failing.current?.scrollIntoView?.({ block: 'center' });
  }, [code, failingFrom, showChange]);

  const diff = useMemo(() => (suggestion ? lineDiff(code, suggestion) : []), [code, suggestion]);
  const count = (type: DiffLine['type']) => diff.filter((line) => line.type === type).length;

  // a number only says something when the agent told where the code comes from
  if (failingFrom === undefined && !suggestion && firstLine === 1) return <pre className={CODE_CLASS}>{code}</pre>;

  const tab = (change: boolean, label: string) => (
    <button
      type="button"
      aria-pressed={showChange === change}
      onClick={() => setShowChange(change)}
      className={`rounded px-2 py-0.5 text-[11px] font-medium ${
        showChange === change
          ? 'bg-gray-300 text-gray-900 dark:bg-gray-700 dark:text-white'
          : 'text-gray-500 hover:text-gray-800 dark:text-gray-400 dark:hover:text-gray-200'
      }`}
    >
      {label}
    </button>
  );

  return (
    <div className="space-y-1">
      {suggestion && (
        <div className="flex gap-1">
          {tab(false, 'Code now')}
          {tab(true, `Suggested change (−${count('removed')} +${count('added')})`)}
        </div>
      )}
      <pre className={CODE_CLASS}>
        {/* as wide as the longest line, so that the colour does not stop halfway */}
        <code className="block w-max min-w-full">
          {showChange
            ? diff.map((line, i) => (
                <span
                  key={i}
                  data-line={firstLine + line.index}
                  data-change={line.type}
                  className={`block ${NUMBER} ${COLORS[line.type]}`}
                >
                  {`${SIGNS[line.type]} ${line.text}\n`}
                </span>
              ))
            : code.split(/\r?\n/).map((text, i) => {
                const number = firstLine + i;
                const fails = failingFrom !== undefined && number >= failingFrom && number <= failingTo!;
                return (
                  <span
                    key={i}
                    ref={number === failingFrom ? failing : undefined}
                    data-line={number}
                    data-fails={fails || undefined}
                    className={`block ${NUMBER} ${fails ? COLORS.removed : ''}`}
                  >
                    {`${text}\n`}
                  </span>
                );
              })}
        </code>
      </pre>
      {failingFrom !== undefined && !showChange && (
        <p className="text-[10px] text-red-700 dark:text-red-400">
          {failingTo === failingFrom ? `Line ${failingFrom} fails` : `Lines ${failingFrom} to ${failingTo} fail`}, says the agent.
        </p>
      )}
      {showChange && onApply && (
        <div className="space-y-1">
          <button
            type="button"
            disabled={asked}
            onClick={() => {
              setAsked(true);
              onApply();
            }}
            className="rounded bg-violet-600 px-3 py-1 text-xs font-medium text-white hover:bg-violet-700 disabled:opacity-40"
          >
            {asked ? 'Asked' : 'Ask to make this change'}
          </button>
          <p className="text-[10px] text-gray-500 dark:text-gray-400">
            CamelBee does not change files. The agent does, after you agree in its own window.
          </p>
        </div>
      )}
    </div>
  );
}
