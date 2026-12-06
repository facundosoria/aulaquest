/** Most own sources a student can keep in one notebook (the default until `GET /` answers). */
export const NOTEBOOK_MAX_OWN_SOURCES = 10;

/** Biggest file a student can add as a source, in bytes (the default until `GET /` answers). */
export const NOTEBOOK_MAX_FILE_BYTES = 20 * 1024 * 1024;

/** Most own sources a single question can be asked from; the backend answers 400 over it. */
export const NOTEBOOK_MAX_QUESTION_OWN_SOURCES = 10;

/** Longest own note, in characters (the default until `GET /` answers). */
export const NOTEBOOK_MAX_NOTE_CHARS = 100_000;

/** Shortest own note, in characters; the backend answers 422 under it. */
export const NOTEBOOK_MIN_NOTE_CHARS = 100;

/** Where a source comes from: the course material, or something the student added. */
export type NotebookSourceOrigin = 'course' | 'own';

/**
 * What a source is. Course sources report `file`, `link` or `video` too; `note` is a text the
 * student wrote in the notebook; `pdf` is a summary document agreed with the tutor (SDD 22); `other` is the rest.
 */
export type NotebookSourceKind = 'file' | 'link' | 'video' | 'note' | 'pdf' | 'other';

/** Where an own source stands: only `ready` ones can be asked from. */
export type NotebookSourceState = 'queued' | 'running' | 'ready' | 'failed';

/** Why an own source failed, already in plain language, and whether trying again can help. */
export interface NotebookSourceFailure {
  readonly message: string;
  readonly retryable: boolean;
}

/** A label the student put on their own sources to organise them. */
export interface NotebookLabel {
  readonly id: string;
  readonly name: string;
  readonly color: string | null;
}

/** One source of the notebook, from the course or the student's own. */
export interface NotebookSource {
  readonly id: string;
  readonly name: string;
  readonly origin: NotebookSourceOrigin;
  readonly kind: NotebookSourceKind;
  /** Title of the unit of a course source; `null` for the ones without a unit and the own ones. */
  readonly unit: string | null;
  /** Always `ready` for course sources. */
  readonly state: NotebookSourceState;
  readonly labels: readonly string[];
  /** Only set when `state` is `failed`. */
  readonly failure: NotebookSourceFailure | null;
  /**
   * Id of a course source in Cursos, to open the real material in its viewer. Only course sources
   * carry it, and a backend that does not send it yet leaves it out: then there is no way to open it.
   */
  readonly contentId?: string | null;
  /**
   * Address of an own link or video, to open it in a new tab. Files, notes and course sources have
   * none, and a backend that does not send it yet leaves it out.
   */
  readonly url?: string | null;
  /**
   * An own file whose original the backend keeps (`GET .../sources/{id}/file`). A backend before it
   * leaves it out, and a file added before it has none: then only the text read from it is shown.
   */
  readonly hasOriginal?: boolean;
  /** Pages of a ready PDF (SDD 22, 4.127.0); `null` for anything else. */
  readonly pageCount?: number | null;
  /** Path of the file of a ready PDF, relative to the notebook of the course; `null` otherwise. */
  readonly downloadUrl?: string | null;
  /** The platform wrote it (a PDF made from a summary), not the student. */
  readonly generated?: boolean;
}

/**
 * The address of an own link or video, only when it is http or https: anything else (javascript:,
 * data:, a malformed address) is never opened.
 */
export function safeExternalUrl(url: string | null | undefined): string | null {
  if (!url) return null;
  try {
    const protocol = new URL(url).protocol;
    return protocol === 'http:' || protocol === 'https:' ? url : null;
  } catch {
    return null;
  }
}

/** One page of the text read from an own source. */
export interface NotebookSourcePage {
  readonly pageNumber: number;
  /** Shown as plain text, never as HTML. */
  readonly text: string;
}

/**
 * `GET .../sources/{id}/text`: the text read from an own source, page by page. It is not the
 * original file (the backend does not keep it): code blocks and very short fragments are left out.
 * `pages` is empty until the source is ready.
 */
export interface NotebookSourceText {
  readonly id: string;
  readonly name: string;
  readonly kind: NotebookSourceKind;
  readonly state: NotebookSourceState;
  readonly pages: readonly NotebookSourcePage[];
}

/** `GET /llm/courses/{cohortId}/agent/notebook/sources`. */
export interface NotebookSources {
  readonly items: readonly NotebookSource[];
  readonly labels: readonly NotebookLabel[];
}

/** The limits the backend applies to the notebook of a course. */
export interface NotebookLimits {
  readonly maxOwnSources: number;
  readonly maxFileBytes: number;
  readonly acceptedTypes: readonly string[];
  /** Longest own note, in characters. */
  readonly maxNoteChars: number;
  /**
   * Most own files (any accepted type) the course lets a student keep; notes and links do not
   * count. A backend before the course limits leaves it out: then only `maxOwnSources` applies.
   */
  readonly maxFiles?: number;
  /**
   * Most own links and notes together (4.107.0). A backend before it leaves it out: then links and
   * notes only count against `maxOwnSources`, the total of own sources.
   */
  readonly maxLinksAndNotes?: number;
}

/** Whose key answers and therefore whose limit counts: the course's, or the student's own. */
export type NotebookLane = 'COURSE' | 'STUDENT_KEY';

/** How often the interactions of the notebook start over. */
export type NotebookPeriod = 'DAILY' | 'WEEKLY' | 'MONTHLY';

/** The interactions a student has in the notebook, as the course limits them. */
export interface NotebookUsage {
  /** No limit at all (their own key, for one): nothing is counted on screen. */
  readonly unlimited: boolean;
  /**
   * Which limit this is: the course interactions, or the fixed daily cap of the platform with the
   * student's own key (4.107.0). A backend before it leaves it out.
   */
  readonly lane?: NotebookLane;
  readonly limit: number | null;
  readonly used: number;
  readonly remaining: number | null;
  readonly period: NotebookPeriod;
  /** When the interactions start over (ISO-8601); `null` when unknown. */
  readonly resetsAt: string | null;
}

/** Whether the course charges AI credits, and what the student has left. */
export interface NotebookCredits {
  readonly enforcement: 'ENFORCE' | 'OBSERVE' | 'OFF';
  /** A decimal as the backend writes it: shown as is, never parsed into a float. */
  readonly availableCredits: string | null;
  /** Credits never start over on their own: always `null`. */
  readonly resetsAt: null;
}

/**
 * Why the student's own key does not answer in this course. `CHOSEN_COURSE`: the student chose the
 * course key. `KEY_FAILING`: their key is chosen but the provider rejects it; the notebook never
 * falls back to the course key on its own.
 */
export type NotebookKeyReason =
  | 'SWITCH_OFF'
  | 'NO_KEY'
  | 'PROVIDER_MISMATCH'
  | 'NO_COURSE_MODEL'
  | 'CHOSEN_COURSE'
  | 'KEY_FAILING';

/** A key the notebook can answer with: the course's or the student's own. */
export type NotebookKeySource = 'course' | 'student';

/** Which key the notebook answers with: the student's own or the course's. */
export interface NotebookKey {
  readonly source: NotebookKeySource;
  /**
   * The key the student chose. A backend before the choice leaves it out: then the key that
   * answers stands for it.
   */
  readonly choice?: NotebookKeySource;
  readonly hasKey: boolean;
  readonly applicable: boolean;
  readonly reason: NotebookKeyReason | null;
  /**
   * Interactions a day with the own key in this course, whichever key is chosen. A backend without
   * it leaves it out: then only `usage.limit` tells it, and only while the own key answers.
   */
  readonly studentDailyLimit?: number | null;
  /** Providers the course models run on: a key of one of them is the one that works. */
  readonly courseProviders: readonly string[];
}

/** A model the student can pick to answer with their own key. */
export interface NotebookKeyModel {
  readonly deploymentId: string;
  readonly modelId: string;
  readonly displayName: string;
  readonly provider: string;
  readonly providerLabel: string;
}

/** `GET|PUT /llm/courses/{cohortId}/agent/notebook/key/model`. */
export interface NotebookKeyModels {
  /** Providers of the models the teacher pinned and the admin enabled, whatever keys the student has. */
  readonly pinnedProviders: readonly string[];
  /** Pinned models that run on a provider the student has an active key for. */
  readonly models: readonly NotebookKeyModel[];
  /**
   * The model the own key answers with now, chosen or default; `null` while the course key
   * answers. Not the student's choice: see `chosenDeploymentId`.
   */
  readonly selectedDeploymentId: string | null;
  /** The model the student chose with PUT, while it is still in models; null for the default one. */
  readonly chosenDeploymentId?: string | null;
}

/** `GET /llm/courses/{cohortId}/agent/notebook`. */
export interface NotebookInfo {
  /** `false` when the course has no AI or the notebook is off: the notebook is not offered. */
  readonly available: boolean;
  /** `null` with the student's own key, which has no limit. */
  readonly remainingQuestions: number | null;
  readonly dailyQuota: number | null;
  readonly limits: NotebookLimits;
  /** Interactions per period; a backend before it leaves it out (the daily questions count then). */
  readonly usage?: NotebookUsage;
  readonly credits?: NotebookCredits;
  readonly key?: NotebookKey;
  /** What the PDF modal needs (4.127.0); a backend before it leaves it out, and PDFs stay off. */
  readonly pdf?: NotebookPdfInfo | null;
}

/** `GET /` → `pdf` (SDD 22, 4.127.0): whether a summary can become a PDF and its limits. */
export interface NotebookPdfInfo {
  readonly enabled: boolean;
  /** Most pages when the course pays; `null` with the student's own key. */
  readonly maxPages: number | null;
  /** Technical guard of any PDF (100): only told when the student goes past it. */
  readonly technicalMaxPages: number;
  /** Pages that cost one interaction (2). */
  readonly pagesPerInteraction: number;
}

/** The limits to apply while `GET /` has not answered. */
export const DEFAULT_NOTEBOOK_LIMITS: NotebookLimits = {
  maxOwnSources: NOTEBOOK_MAX_OWN_SOURCES,
  maxFileBytes: NOTEBOOK_MAX_FILE_BYTES,
  acceptedTypes: [],
  maxNoteChars: NOTEBOOK_MAX_NOTE_CHARS,
};

/** Whether a source can be asked from now. */
export function isAskable(source: NotebookSource): boolean {
  return source.state === 'ready';
}

/** Whether a source is still being read, so the list is worth asking for again soon. */
export function isProcessing(source: NotebookSource): boolean {
  return source.state === 'queued' || source.state === 'running';
}

/** A conversation of the notebook besides the default one, which is implicit and not listed. */
export interface NotebookConversation {
  readonly id: string;
  readonly title: string;
  readonly createdAt: string;
  readonly updatedAt: string;
  /** When the student pinned it (4.109.0); `null` or missing when it is not pinned. */
  readonly pinnedAt?: string | null;
}

/** Longest title of a conversation, in characters. */
export const NOTEBOOK_CONVERSATION_TITLE_MAX = 120;

/** How the text of a note is written. `html` is only ever read as text, never rendered. */
export type NotebookNoteFormat = 'txt' | 'md' | 'html';

/** What a student writes to create or edit a note. */
export interface NotebookNoteRequest {
  readonly title: string;
  readonly content: string;
  readonly format: NotebookNoteFormat;
}

/** `GET .../sources/notes/{id}`: an own note with its text, exactly as written. */
export interface NotebookNote {
  readonly id: string;
  readonly title: string;
  /** Shown as plain text, never as HTML. */
  readonly content: string;
  readonly format: NotebookNoteFormat;
  readonly state: NotebookSourceState;
  readonly labels: readonly string[];
  readonly failure: NotebookSourceFailure | null;
}

export type NotebookTone = 'friendly' | 'formal' | 'encouraging' | 'direct';
export type NotebookTeachingStyle = 'step_by_step' | 'examples' | 'analogies' | 'socratic';
export type NotebookDepth = 'basic' | 'intermediate' | 'advanced';
export type NotebookAnswerLength = 'brief' | 'normal';

/** Body of `PUT .../profile`: how the student wants the agent to explain. A missing option takes its default. */
export interface NotebookProfileInput {
  readonly displayName?: string;
  readonly tone?: NotebookTone;
  readonly teachingStyle?: NotebookTeachingStyle;
  readonly depth?: NotebookDepth;
  readonly answerLength?: NotebookAnswerLength;
  readonly instructions?: string;
  /** Only for the profile of a conversation: also save it as the student's default. */
  readonly saveAsDefault?: boolean;
}

/** `GET .../profile`: the tutor profile in force, with the catalog to build its form (4.95.0). */
export interface NotebookProfile {
  readonly displayName?: string | null;
  readonly tone: NotebookTone;
  readonly teachingStyle: NotebookTeachingStyle;
  readonly depth: NotebookDepth;
  readonly answerLength: NotebookAnswerLength;
  readonly instructions?: string | null;
  /** Where the profile in force comes from. */
  readonly source: 'conversation' | 'default' | 'system';
  readonly options: {
    readonly tone: readonly NotebookTone[];
    readonly teachingStyle: readonly NotebookTeachingStyle[];
    readonly depth: readonly NotebookDepth[];
    readonly answerLength: readonly NotebookAnswerLength[];
  };
  readonly limits: { readonly maxNameChars: number; readonly maxInstructionsChars: number };
}

/** Depth of the whole summary plan (SDD 22). */
export type PlanLevel = 'basic' | 'intermediate' | 'advanced';

/** Depth of one section of the plan (SDD 22). */
export type SectionDepth = 'brief' | 'normal' | 'deep';

/** One section of the plan of a summary (SDD 22, §5.2). */
export interface PlanSection {
  /** Stable between versions; set by the server. */
  readonly id: string;
  readonly title: string;
  readonly focus?: string;
  readonly depth: SectionDepth;
  readonly examples: boolean;
  /** Set by the server: the chosen sources have nothing about it. */
  readonly uncovered: boolean;
}

/**
 * The plan of a summary message (SDD 22, D1): the sections in order and what to stress or leave
 * out. Its texts come from the model: they are shown as text, never as markup.
 */
export interface SummaryPlan {
  readonly messageId?: string;
  readonly title: string;
  readonly goal?: string;
  readonly level: PlanLevel;
  readonly sections: readonly PlanSection[];
  readonly emphasis: readonly string[];
  readonly exclude: readonly string[];
  /** Goes up with every retouch by hand: the `PUT` sends the one it read (409 if it changed). */
  readonly version: number;
  readonly updatedAt?: string;
}

/** A section as `PUT .../summary-plan` takes it: `uncovered` is the server's to set. */
export interface PlanSectionInput {
  readonly id?: string;
  readonly title: string;
  readonly focus?: string;
  readonly depth?: SectionDepth;
  readonly examples?: boolean;
}

/** `PUT .../messages/{messageId}/summary-plan`: the plan retouched by hand, at no cost (D3). */
export interface SummaryPlanInput {
  readonly title: string;
  readonly goal?: string;
  readonly level?: PlanLevel;
  readonly sections: readonly PlanSectionInput[];
  readonly emphasis?: readonly string[];
  readonly exclude?: readonly string[];
  readonly version: number;
}

/** `POST .../messages/{messageId}/summary-pdf`: how the document is laid out (SDD 22, §5.3). */
export interface NotebookPdfRequest {
  /** 3–120 characters: the name of the source and of the file. */
  readonly name: string;
  /** Approximate pages (±1). */
  readonly pages: number;
  readonly pageSize: 'a4' | 'letter';
  readonly fontSize: 'normal' | 'large';
  readonly cover: boolean;
  /** The index; only from three pages. */
  readonly toc: boolean;
  /** "Fuentes consultadas" at the end; the `[n]` citations always stay. */
  readonly sourcesList: boolean;
  readonly labelIds?: readonly string[];
}
