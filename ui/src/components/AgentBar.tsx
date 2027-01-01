import { useLocation, useNavigate } from 'react-router-dom';
import { useAgentLink } from '@/hooks/useAgentLink';
import { chatAnswers, useAgentStore } from '@/store/agentStore';
import { useSettingsStore } from '@/store/settingsStore';

/**
 * Shows whether an AI agent is at work, and its note. Draws nothing when agents are switched off in
 * the application.
 */
export function AgentBar() {
  useAgentLink();
  const enabled = useAgentStore((s) => s.enabled);
  const agentActive = useAgentStore((s) => s.agentActive);
  const note = useAgentStore((s) => s.note);
  const chatOpen = useAgentStore((s) => s.chatOpen);
  const setChatOpen = useAgentStore((s) => s.setChatOpen);
  const unread = useAgentStore((s) => chatAnswers(s) - s.chatSeen);
  const closeNote = useAgentStore((s) => s.closeNote);
  const follow = useSettingsStore((s) => s.followAgent);
  const setFollow = useSettingsStore((s) => s.setFollowAgent);

  const review = useAgentStore((s) => s.review);
  const reviewed = useAgentStore((s) => s.reviewSteps.filter((step) => step.status).length);
  const reviewOpen = useAgentStore((s) => s.reviewOpen);
  const setReviewOpen = useAgentStore((s) => s.setReviewOpen);
  const navigate = useNavigate();
  const isDebugger = useLocation().pathname === '/debugger';
  const reviewShown = reviewOpen && isDebugger;
  const tutorialOpen = useAgentStore((s) => s.tutorialOpen);
  const setTutorialOpen = useAgentStore((s) => s.setTutorialOpen);
  const tutorialShown = tutorialOpen && isDebugger;

  if (!enabled) return null;

  return (
    <div className="border-b border-gray-300 bg-violet-50 px-4 py-1 text-xs text-gray-700 dark:border-gray-700 dark:bg-violet-950/30 dark:text-gray-200">
      <div className="flex items-center gap-3">
        <span
          data-testid="agent-status"
          title={
            agentActive
              ? 'An AI agent used the debugger in the last few minutes.'
              : 'Connect an AI agent to /camelbee/mcp with the token of this application.'
          }
          className="flex items-center gap-1.5"
        >
          <span
            className={`h-2 w-2 rounded-full ${agentActive ? 'bg-violet-500' : 'bg-gray-400 dark:bg-gray-600'}`}
          />
          {agentActive ? 'AI agent active' : 'No AI agent seen recently'}
        </span>
        <label className="ml-auto flex cursor-pointer items-center gap-1.5">
          <input type="checkbox" checked={follow} onChange={(e) => setFollow(e.target.checked)} />
          Let the agent move my screen
        </label>
        <button
          onClick={() => {
            setTutorialOpen(!tutorialShown);
            if (!isDebugger) navigate('/debugger');
          }}
          aria-pressed={tutorialShown}
          className="rounded bg-violet-600 px-2.5 py-0.5 font-medium text-white hover:bg-violet-700"
        >
          Tutorial
        </button>
        <button
          onClick={() => {
            setReviewOpen(!reviewShown);
            // it is next to the diagram
            if (!isDebugger) navigate('/debugger');
          }}
          aria-pressed={reviewShown}
          className="rounded bg-violet-600 px-2.5 py-0.5 font-medium text-white hover:bg-violet-700"
        >
          Review{review ? ` (${reviewed}/${review.steps.length})` : ''}
        </button>
        <button
          onClick={() => setChatOpen(!chatOpen)}
          aria-pressed={chatOpen}
          className="rounded bg-violet-600 px-2.5 py-0.5 font-medium text-white hover:bg-violet-700"
        >
          Chat{!chatOpen && unread > 0 ? ` (${unread} new)` : ''}
        </button>
      </div>
      {note && (
        <div role="status" data-testid="agent-note" className="mt-1 flex items-start gap-2 rounded bg-violet-100 p-2 dark:bg-violet-900/40">
          <span className="shrink-0 font-semibold text-violet-700 dark:text-violet-300">From the AI agent</span>
          {/* always plain text: React escapes it, and nothing here turns it into HTML or links */}
          <p className="max-h-40 flex-1 overflow-y-auto whitespace-pre-wrap break-words">{note}</p>
          <button
            onClick={closeNote}
            aria-label="Close note"
            className="text-gray-500 hover:text-gray-800 dark:text-gray-400 dark:hover:text-gray-200"
          >
            ✕
          </button>
        </div>
      )}
    </div>
  );
}
