export type SessionLanguage = 'en' | 'es' | 'fr';
/**
 * A skill's key (ADR-036): a core skill (explain, summary, mnemonic, quiz,
 * discussion…) or one of the user's own — skills are data, not a fixed list.
 * Also what a quick action / slash command asks for.
 */
export type SkillKey = string;
export type AiProvider = 'claude' | 'openai' | 'kimi' | 'ollama';

/** Whether a page number is the raw physical PDF index or the book's own printed/editorial numbering. */
export type PageMode = 'physical' | 'editorial';

export interface User {
  id: number;
  email: string;
  name: string;
  createdAt: string;
  /** What this user explicitly set, if anything — null means "using the app's global default". */
  defaultReportEmail: string | null;
  /** defaultReportEmail if set, else the app's global default, else null — what to prefill a report's recipient with. */
  effectiveReportEmail: string | null;
}

/** Text keyed by session language (en, es, fr); empty when there is none. */
export type LocalizedText = Partial<Record<SessionLanguage, string>>;

/**
 * A skill: `text` skills are instructions the agent reads; `tool` skills are
 * secure backend code (quiz generation, grading) the agent calls. Core skills
 * ship with BooKI and are read-only; the user's own (`core: false`, `id` set)
 * are always `text`.
 */
export interface Skill {
  key: SkillKey;
  name: string;
  /** Slash command that triggers it in the chat, e.g. `/resumen`. */
  command: string;
  kind: 'text' | 'tool';
  description: string;
  core: boolean;
  id: number | null;
  /** Quick-action button label; no entry = no button. */
  quickActionLabel: LocalizedText;
  /** The message the quick-action button sends. */
  quickActionText: LocalizedText;
}

/** One of the user's own skills, with its Markdown. */
export interface UserSkill {
  id: number;
  key: SkillKey;
  name: string;
  command: string;
  description: string;
  updatedAt: string;
  content: string;
}

export interface SkillTemplate {
  content: string;
  maxChars: number;
}

export interface AgentSummary {
  id: number;
  name: string;
  /** The built-in BooKI agent: no content, no edit, no duplicate, no delete. */
  system: boolean;
  /** The agent new sessions start with. */
  isDefault: boolean;
  /** Skills that always ride in the agent's prompt (from the .md frontmatter). */
  fixedSkills: SkillKey[];
  updatedAt: string;
}

/** An agent: one Markdown file (persona, who reads, difficulty…). `content` is null for the system agent. */
export interface Agent extends AgentSummary {
  content: string | null;
}

export interface AgentTemplate {
  content: string;
  maxChars: number;
}

/** What the agent works with in a session — a snapshot frozen when the session was created. */
export interface SessionContext {
  agentId: number;
  agentName: string;
  agentSystem: boolean;
  agentSnapshotAt: string;
  language: SessionLanguage;
  documentTitle: string | null;
  fixedSkills: Skill[];
  onDemandSkills: Skill[];
}

/** How a Document's pagination offset was established — MANUAL always wins over auto-detection. */
export type PaginationStatus = 'unknown' | 'manual' | 'auto_detected' | 'detection_failed';

export interface Document {
  id: number;
  title: string;
  pageCount: number;
  createdAt: string;
  /** Physical PDF page on which printed/editorial page "1" appears; null if unknown. */
  paginationOffset: number | null;
  paginationStatus: PaginationStatus;
}

export interface Session {
  id: number;
  documentId: number;
  title: string;
  startPage: number;
  /** How far the reader has actually got — informational. */
  endPage: number;
  currentPage: number;
  /** The agent this session runs (snapshot taken at creation). */
  agentId: number;
  agentName: string;
  /** Skills available in this session (quick actions + slash commands). */
  skills: SkillKey[];
  language: SessionLanguage;
  aiProvider: AiProvider;
  createdAt: string;
}

export interface Message {
  id: number;
  /** Present on message payloads; optional to match the OpenAPI `Message` schema. */
  sessionId?: number;
  speaker: 'USER' | 'BOOKI';
  inputType: 'TEXT' | 'VOICE';
  message: string;
  createdAt: string;
  /** The skill this turn ran; a `summary` can be saved as a PDF. */
  skill?: SkillKey | null;
}

export interface Tag {
  id: number;
  name: string;
  documentIds: number[];
  /** Optional to match the OpenAPI `Tag` schema (not in its `required` list). */
  createdAt?: string;
}

export interface QuizQuestion {
  id: number;
  pageNumber: number;
  question: string;
}

export interface QuizConfig {
  agentName: string | null;
  questionCount: number;
  startPage: number;
  endPage: number;
  /** Links this quiz round's answers and report to what was actually requested. */
  quizRequestId: number;
}

export interface QuizGenerateResult {
  questions: QuizQuestion[];
  config: QuizConfig;
}

export interface QuizAnswerResult {
  correct: boolean;
  score: number;
  feedback: string;
}

export interface QuizAttempt {
  id: number;
  pageNumber: number;
  question: string;
  answer: string;
  correct: boolean;
  score: number;
  feedback: string;
  agentName: string | null;
  createdAt: string;
}

export interface QuizReport {
  attempts: QuizAttempt[];
  summary: {
    total: number;
    correct: number;
    incorrect: number;
    averageScore: number;
  };
}

export interface SessionProgress {
  pagesRead: number;
  totalPages: number;
  pctRead: number;
  messageCount: number;
  questionsAnswered: number;
  quizAverageScore: number;
}

export interface SessionNotification {
  id: number;
  type: 'progress' | 'chat' | 'quiz';
  message: string;
  createdAt: string;
}

export interface SentReport {
  id: number;
  sessionId: number;
  type: 'progress' | 'quiz' | 'summary';
  email: string | null;
  downloadUrl: string;
  simulated: boolean;
  startPage: number | null;
  endPage: number | null;
  createdAt: string;
  /** Why the email failed, when simulated is true because a send was attempted and failed. */
  emailError: string | null;
}

export type SummaryDeliverAs = 'chat' | 'pdf';

export interface GenerateSummaryRequest {
  startPage: number;
  endPage: number;
  pageMode?: PageMode;
  prompt?: string;
  includeCover: boolean;
  deliverAs: SummaryDeliverAs;
  email?: string;
}
