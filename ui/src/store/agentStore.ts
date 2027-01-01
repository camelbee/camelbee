import { create } from 'zustand';
import { createJSONStorage, persist } from 'zustand/middleware';
import { noteActivity } from '@/utils/activity';
import type {
  AgentCommand, Answer, LinkAnswer, Question, Review, ReviewMark, ReviewStep, ReviewStepState, Screen, SourceMarks, Tutorial,
} from '@/api/agent';

/** The box whose code is open. */
export interface CodeTarget {
  title: string;
  /** The routes to show: one, or for a backend every route that calls it. */
  routeIds: string[];
  /** What to open first; the route when left out. */
  tab?: 'route' | 'settings' | 'java';
}

/** A source file of the project, which the agent sent. */
export interface Source extends SourceMarks {
  title?: string | null;
  code: string;
}

interface AgentState {
  /** Identifies this browser tab for as long as the page is open. */
  tab: string;
  /** Null until the server was asked. When false, it is not asked again. */
  enabled: boolean | null;
  codeEnabled: boolean;
  voiceEnabled: boolean;
  agentActive: boolean;
  /** Whether an agent waits for the user to write, so that it answers by itself. */
  agentListening: boolean;

  /** The number of the last command this tab has seen, so that each one is shown once. */
  lastCommand: number;
  /** What the agent wants to show and the page has not opened yet. */
  pending: AgentCommand | null;
  note: string | null;

  codeTarget: CodeTarget | null;
  /** Which of its routes is open. */
  codeRouteId: string | null;
  /** The sources the agent showed, by route id. */
  sources: Record<string, Source>;
  /** Questions that still have to be sent, and all that were asked. */
  outbox: Question[];
  questions: Question[];
  answers: Record<string, Answer>;
  /** The open questions the agent has seen. */
  read: string[];

  chatOpen: boolean;
  /** How many answers the user has seen in the chat, to count the new ones. */
  chatSeen: number;

  review: Review | null;
  /** In the order of the steps. */
  reviewSteps: ReviewStepState[];
  reviewOpen: boolean;
  /** The step on the screen, counted from 0. */
  reviewStep: number;
  /** Marks that still have to be sent. */
  marks: ReviewMark[];
  /** What the user said in a review that is gone, by {@link stepKey}. */
  earlierMarks: Record<string, ReviewStepState>;

  /** Kept when the application restarts: unlike a review, nothing depends on it. */
  tutorial: Tutorial | null;
  tutorialOpen: boolean;
  /** The step on the screen, counted from 0. */
  tutorialStep: number;

  receive: (answer: LinkAnswer, follow: boolean) => void;
  done: (problem?: string) => void;
  closeNote: () => void;
  openCode: (target: CodeTarget | null) => void;
  addSource: (routeId: string, source: Source) => void;
  ask: (question: Omit<Question, 'id'>) => void;
  sent: (id: string) => void;
  setReviewOpen: (open: boolean) => void;
  setTutorialOpen: (open: boolean) => void;
  openTutorialStep: (step: number) => void;
  openCodeRoute: (routeId: string) => void;
  /** Opens a recorded message, the same way as when the agent points at it. */
  showMessage: (messageId: number) => void;
  openReviewStep: (step: number) => void;
  mark: (step: number, status: ReviewMark['status'], comment?: string) => void;
  markSent: (mark: ReviewMark) => void;
  setChatOpen: (open: boolean) => void;
  chatWasSeen: () => void;
  /** Forgets everything, for the next user of this browser tab. */
  forget: () => void;
}

/**
 * Not crypto.randomUUID(): browsers only have that on https and localhost, and CamelBee often runs
 * on a plain http address inside a company network. The id is no secret.
 */
function newTabId(): string {
  return Math.random().toString(36).slice(2) + Date.now().toString(36);
}

export const initialAgentState = {
  enabled: null,
  codeEnabled: false,
  voiceEnabled: false,
  agentActive: false,
  agentListening: false,
  lastCommand: 0,
  pending: null,
  note: null,
  codeTarget: null,
  codeRouteId: null,
  sources: {},
  outbox: [],
  questions: [],
  answers: {},
  read: [],
  chatOpen: false,
  chatSeen: 0,
  review: null,
  reviewSteps: [],
  reviewOpen: false,
  reviewStep: 0,
  marks: [],
  earlierMarks: {},
  tutorial: null,
  tutorialOpen: false,
  tutorialStep: 0,
};

/** Recognises a step in the next review, after the application was restarted. */
export function stepKey(step: ReviewStep): string {
  return `${step.routeId ?? ''}\n${step.title}`;
}

type ReviewPart = Pick<AgentState, 'review' | 'reviewSteps' | 'reviewStep' | 'marks' | 'earlierMarks'>;

/** The marks that are on their way are newer than what the server says. */
function withMarks(steps: ReviewStepState[], marks: ReviewMark[]): ReviewStepState[] {
  if (marks.length === 0) return steps;
  const result = [...steps];
  for (const { step, status, comment } of marks) {
    if (result[step]) result[step] = { ...result[step], status: status ?? undefined, comment };
  }
  return result;
}

function receiveReview(s: ReviewPart, answer: LinkAnswer): Partial<ReviewPart> {
  const state = answer.reviewState;
  if (state && state.id === s.review?.id) return { reviewSteps: withMarks(state.steps, s.marks) };
  if (state && !answer.review) return {};
  if (!s.review && !answer.review) return {};

  // another review, or none because the application was restarted
  const earlierMarks = { ...s.earlierMarks };
  s.review?.steps.forEach((step, i) => {
    const said = s.reviewSteps[i];
    if (said?.status) earlierMarks[stepKey(step)] = { status: said.status, comment: said.comment };
  });
  // the page was loaded again before these were sent
  const marks = s.marks.filter((mark) => mark.review === state?.id);
  return {
    review: answer.review ?? null, reviewSteps: withMarks(state?.steps ?? [], marks), reviewStep: 0, marks, earlierMarks,
  };
}

/** The questions without an answer. */
export function openQuestions(s: Pick<AgentState, 'questions' | 'answers'>): Question[] {
  return s.questions.filter((q) => !s.answers[q.id]);
}

/** Whether no answer came for so long that nobody should wait for it any more. */
export function isOverdue(q: Question): boolean {
  return q.at !== undefined && Date.now() - q.at > ANSWER_MS;
}

/** The number of answers in the chat. */
export function chatAnswers(s: Pick<AgentState, 'questions' | 'answers'>): number {
  return s.questions.filter((q) => q.kind === 'chat' && s.answers[q.id]).length;
}

let describeScreen: (() => Screen) | undefined;

/** Tells how to find out what is on the screen when the user asks something. */
export function setScreenSource(source: () => Screen): void {
  describeScreen = source;
}

/** Older ones go, or the storage of the browser would fill up. */
export const MAX_KEPT_QUESTIONS = 50;

/** How long the user may wait for an answer without being signed out. */
const ANSWER_MS = 10 * 60 * 1000;

/** As the login: it survives a reload, and ends with the browser tab. */
const storage: Pick<Storage, 'getItem' | 'setItem' | 'removeItem'> = {
  getItem: (key) => sessionStorage.getItem(key),
  setItem: (key, value) => {
    try {
      sessionStorage.setItem(key, value);
    } catch {
      // full: then a reload loses what came last, but the page goes on
    }
  },
  removeItem: (key) => sessionStorage.removeItem(key),
};

export const useAgentStore = create<AgentState>()(persist((set) => ({
  tab: newTabId(),
  ...initialAgentState,

  receive: (answer, follow) =>
    set((s) => {
      const next: Partial<AgentState> = {
        enabled: answer.enabled,
        codeEnabled: answer.codeEnabled,
        voiceEnabled: !!answer.voiceEnabled,
        agentActive: !!answer.agentActive,
        agentListening: !!answer.agentListening,
        read: answer.read ?? [],
      };
      if (answer.enabled) Object.assign(next, receiveReview(s, answer));
      if (answer.tutorial) {
        next.tutorial = answer.tutorial;
        next.tutorialStep = 0;
      }
      const { command } = answer;
      // the user follows what the agent shows, without touching anything
      if (command && follow) noteActivity();
      // while the page still opens one, the server keeps the next
      if (command && command.number > s.lastCommand && !s.pending) {
        next.lastCommand = command.number;
        // counted as seen when the user does not want it, so it does not open later either
        // a step of an earlier guide would only move the page
        const guide = command.what === 'tutorial' ? (next.tutorial ?? s.tutorial) : (next.review ?? s.review);
        if (follow && !(command.guide && guide && command.guide < guide.id)) {
          next.pending = command;
          next.note = command.note ?? null;
        }
      }
      if (answer.answers) {
        next.answers = { ...s.answers, ...Object.fromEntries(answer.answers.map((a) => [a.id, a])) };
      }
      return next;
    }),

  done: (problem) =>
    set((s) => ({ pending: null, note: problem ? [s.note, problem].filter(Boolean).join('\n\n') : s.note })),
  closeNote: () => set({ note: null }),
  openCode: (codeTarget) => set({ codeTarget, codeRouteId: codeTarget?.routeIds[0] ?? null }),
  openCodeRoute: (codeRouteId) => set({ codeRouteId }),
  addSource: (routeId, source) => set((s) => ({ sources: { ...s.sources, [routeId]: source } })),
  ask: (question) => {
    noteActivity(ANSWER_MS);
    // now, because the user may go on before the question is sent
    const screen = describeScreen?.();
    set((s) => {
      // not a number: a duplicated browser tab has the same tab id and would use the same ones
      const asked = { ...question, id: `${s.tab}-${newTabId()}`, at: Date.now(), screen };
      const questions = [...s.questions, asked].slice(-MAX_KEPT_QUESTIONS);
      const answers = Object.fromEntries(questions.flatMap((q) => (s.answers[q.id] ? [[q.id, s.answers[q.id]!]] : [])));
      const gone = chatAnswers(s) - chatAnswers({ questions, answers });
      return { questions, answers, chatSeen: Math.max(0, s.chatSeen - gone), outbox: [...s.outbox, asked] };
    });
  },
  sent: (id) => set((s) => ({ outbox: s.outbox.filter((q) => q.id !== id) })),
  // they share the place next to the diagram
  setReviewOpen: (reviewOpen) => set(reviewOpen ? { reviewOpen, tutorialOpen: false } : { reviewOpen }),
  setTutorialOpen: (tutorialOpen) => set(tutorialOpen ? { tutorialOpen, reviewOpen: false } : { tutorialOpen }),
  openTutorialStep: (step) =>
    set((s) => ({
      tutorialOpen: true, reviewOpen: false,
      tutorialStep: Math.max(0, Math.min(step, (s.tutorial?.steps.length ?? 1) - 1)),
    })),
  showMessage: (messageId) => set((s) => ({ pending: { number: s.lastCommand, what: 'message', messageId } })),
  openReviewStep: (step) =>
    set((s) => ({ reviewOpen: true, tutorialOpen: false, reviewStep: Math.max(0, Math.min(step, (s.review?.steps.length ?? 1) - 1)) })),
  mark: (step, status, comment) =>
    set((s) => {
      if (!s.review) return s;
      const marks = [...s.marks, { review: s.review.id, step, status, comment }];
      return { marks, reviewSteps: withMarks(s.reviewSteps, marks) };
    }),
  markSent: (mark) => set((s) => ({ marks: s.marks.filter((m) => m !== mark) })),
  setChatOpen: (chatOpen) => set({ chatOpen }),
  chatWasSeen: () => set((s) => (s.chatSeen === chatAnswers(s) ? s : { chatSeen: chatAnswers(s) })),
  forget: () => set({ tab: newTabId(), ...initialAgentState }),
}), {
  name: 'camelbee.agent',
  storage: createJSONStorage(() => storage),
  partialize: ({ tab, lastCommand, questions, answers, outbox, marks, chatOpen, chatSeen, reviewOpen, earlierMarks, tutorialOpen }) => ({
    tab, lastCommand, questions, answers, outbox, marks, chatOpen, chatSeen, reviewOpen, earlierMarks, tutorialOpen,
  }),
}));
