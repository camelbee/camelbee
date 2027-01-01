import type { Answer } from '@/api/agent';
import { isOverdue, useAgentStore } from '@/store/agentStore';
import { SourceCode } from './SourceCode';

/** What the user can tell an agent once, so that it answers by itself. */
export const LISTEN = 'listen to CamelBee';

/** An answer of the AI agent, or how far it is. Always plain text: nothing is turned into HTML. */
export function AgentAnswer({ id, answer, onAsk }: {
  id: string;
  answer?: Answer;
  /** Sends a question to the agent, from the place where this answer is shown. */
  onAsk: (text: string) => void;
}) {
  const read = useAgentStore((s) => s.read.includes(id));
  const listening = useAgentStore((s) => s.agentListening);
  const active = useAgentStore((s) => s.agentActive);

  const overdue = useAgentStore((s) => s.questions.some((q) => q.id === id && isOverdue(q)));

  if (!answer) {
    return (
      <p className="italic text-gray-500 dark:text-gray-400">
        {overdue
          ? 'No answer came for a while. Ask again if you still need it.'
          : read
          ? 'The agent is working on it…'
          : listening
            ? 'Sending…'
            : `Waiting for the agent. Tell it in its own window: “${LISTEN}”.`}
      </p>
    );
  }
  if (answer.lost) {
    return (
      <p className="italic text-gray-500 dark:text-gray-400">
        This question is gone, for example because the application was restarted. Ask it again.
      </p>
    );
  }
  return (
    <div className="space-y-1">
      <p className="text-[10px] font-semibold text-violet-700 dark:text-violet-300">
        From the AI agent{answer.title ? `: ${answer.title}` : ''}
      </p>
      {answer.text && <p className="whitespace-pre-wrap break-words">{answer.text}</p>}
      {answer.code && (
        <SourceCode
          source={{ ...answer, code: answer.code }}
          onApply={active
            ? () => onAsk(`Please make the change you suggested${answer.title ? ` in ${answer.title}` : ''}.`)
            : undefined}
        />
      )}
    </div>
  );
}
