import { mayExtendSession } from '@/utils/activity';
import { apiFetch } from './client';

/** What the user has on the screen. The server keeps these fields only, and shortens long texts. */
export interface Screen {
  page: string;
  filter?: string;
  timelinePosition?: number;
  timelineTotal?: number;
  /** The step on the screen, counted from 1. */
  reviewStep?: number;
  tutorialStep?: number;
  selected?: {
    type: 'connection' | 'route' | 'flow';
    routeId?: string;
    endpoint?: string;
    exchangeId?: string;
    messageId?: number;
    exchanges?: number;
    errors?: number;
    attemptsWithRetries?: number;
    averageMs?: number;
    longestMs?: number;
  };
}

/** What an agent can say about a source of the project. The numbers are those of the lines in the file. */
export interface SourceMarks {
  firstLine?: number;
  failingFrom?: number;
  failingTo?: number;
  /** The same part of the file, as the agent would change it. */
  suggestion?: string;
}

/** Something an AI agent wants to show. */
export interface AgentCommand extends SourceMarks {
  number: number;
  what: 'message' | 'flow' | 'connection' | 'route' | 'code' | 'settings'
    | 'waterfall' | 'timeline' | 'filter' | 'metrics' | 'metrics_diagram' | 'review' | 'tutorial' | 'close';
  note?: string | null;
  /** Whether the opened panel fills the page. */
  maximize?: boolean;
  /** The message to show; for the waterfall and the filter, the last one that must be loaded first. */
  messageId?: number;
  exchangeId?: string;
  routeId?: string;
  endpoint?: string;
  /** The name and text of a source file of the project, to show with the code of the route. */
  title?: string | null;
  code?: string;
  /** The step of the review or the tutorial, counted from 1. */
  step?: number;
  /** The id of the review or tutorial the step belongs to. */
  guide?: number;
  /** What a message must contain, for the filter. */
  text?: string;
}

/** A question to the agent. The id starts with the id of the tab, which gets the answer. */
export interface Question {
  id: string;
  /** About a route, or anything in the chat. */
  kind: 'java' | 'ask' | 'chat';
  routeId?: string;
  text?: string;
  /** When it was asked; the server does not need it. */
  at?: number;
  /** What was on the screen then. */
  screen?: Screen;
}

export interface Answer extends SourceMarks {
  id: string;
  title?: string | null;
  text?: string | null;
  code?: string | null;
  /** The server does not have the question any more, so nobody will answer it. */
  lost?: boolean;
}

/** What the steps of a review and a tutorial have in common. */
export interface GuideStep {
  title: string;
  /** Missing for a route the agent left out of its review. */
  text?: string;
  routeId?: string;
  designDocument?: string;
  designText?: string;
}

/** A step of the tutorial, with a copy of a recorded message. */
export interface TutorialStep extends GuideStep {
  /** A piece of source that is not a route, such as a test. */
  code?: string;
  codeTitle?: string;
  message?: { id: number; type: string; endpoint?: string | null; body?: string | null; exception?: string | null };
}

export interface Tutorial {
  id: number;
  title: string;
  steps: TutorialStep[];
  /** The routes no step is about; CamelBee finds these. */
  notExplained: string[];
}

/** One thing to look at in a guided review. */
export interface ReviewStep extends GuideStep {
  /** Added by CamelBee, because the agent did not mention this route. */
  leftOut?: boolean;
}

export interface Review {
  id: number;
  title: string;
  steps: ReviewStep[];
}

/** What the user thinks of a step, and what CamelBee has seen of its route. */
export interface ReviewStepState {
  status?: 'good' | 'problem';
  comment?: string;
  hasRun?: boolean;
  hasFailed?: boolean;
}

export interface ReviewMark {
  review: number;
  /** Counted from 0. */
  step: number;
  /** Null takes the mark away. */
  status: 'good' | 'problem' | null;
  comment?: string;
}

export interface LinkAnswer {
  /** Whether the UI and an agent can work together; when false the server says nothing else. */
  enabled: boolean;
  codeEnabled: boolean;
  /** Whether the chat may offer the microphone and reading aloud. */
  voiceEnabled?: boolean;
  tracingOn?: boolean;
  agentActive?: boolean;
  /** Whether an agent waits for the user to write. */
  agentListening?: boolean;
  command?: AgentCommand;
  answers?: Answer[];
  /** The questions the agent has seen and not answered yet. */
  read?: string[];
  /** The tutorial, when this tab does not have it yet. */
  tutorial?: Tutorial;
  /** The guided review, when this tab does not have it yet. */
  review?: Review;
  /** Missing when there is no review. */
  reviewState?: { id: number; steps: ReviewStepState[] };
}

export interface RouteCode {
  routeId: string;
  format: 'yaml' | 'xml' | 'text';
  code: string;
  note?: string;
  settings: { key: string; value: string | null }[];
}

/** POST /camelbee/ui/link — tells what this tab shows, and gets what an agent wants to show. */
export function linkWithAgent(body: {
  tab: string;
  screen: Screen;
  lastCommand: number;
  question?: Question;
  /** The id of the review this tab has, or 0. */
  review: number;
  mark?: ReviewMark;
  /** The id of the tutorial this tab has, or 0. */
  tutorial: number;
  waitingFor: string[];
}): Promise<LinkAnswer> {
  return apiFetch<LinkAnswer>('/camelbee/ui/link', { method: 'POST', body: JSON.stringify(body) }, mayExtendSession);
}

/** POST /camelbee/ui/code — the code and settings of a route. */
export function fetchRouteCode(routeId: string): Promise<RouteCode> {
  return apiFetch<RouteCode>('/camelbee/ui/code', { method: 'POST', body: JSON.stringify({ routeId }) });
}
