import { computed, signal } from '@angular/core';

import { HttpErrorResponse } from '@angular/common/http';

import { errorBody, errorCode, errorStatus } from '../../../../core/http/user-error-message';
import { AgentChat, AgentChatMessage, AgentChatTurn } from '../../data-access/agent-chat.models';
import {
  DEFAULT_NOTEBOOK_LIMITS,
  NOTEBOOK_MAX_QUESTION_OWN_SOURCES,
  NotebookInfo,
  NotebookLabel,
  NotebookLane,
  NotebookLimits,
  NotebookPdfInfo,
  NotebookSource,
  SummaryPlan,
  isAskable,
  isProcessing,
} from '../../data-access/notebook.models';
import { NotebookOwnCounts, notebookSourceCounters } from '../../data-access/notebook-upload';
import { AgentChatFailure, agentChatFailure } from '../course-agent-chat/course-agent-chat.state';

/** Why a question of the notebook got no answer, as the page tells it. */
export type NotebookFailure =
  AgentChatFailure | 'sourcesNotReady' | 'cancelled' | 'interactionLimit' | 'studentKeyFailed';

/** Why adding a source failed once the backend answered. */
export type NotebookAddFailure =
  | 'limitReached'
  | 'fileLimitReached'
  | 'linksAndNotesLimitReached'
  | 'tooLarge'
  | 'notAccepted'
  | 'unavailable'
  | 'failed';

/** What a failed question carries besides its code, for the page to tell it. */
export interface NotebookFailureDetail {
  /** When the interactions start over (ISO-8601). */
  readonly resetsAt: string | null;
  /** Provider of the student's key that failed. */
  readonly provider: string | null;
  /** Why it failed: `invalid_key`, `rate_limited`, `timeout` or `quota_exhausted`. */
  readonly reason: string | null;
  /** Whose limit ran out on a 429: the course interactions or the daily cap of the own key. */
  readonly lane?: NotebookLane | null;
  /** Seconds to wait before asking again (`Retry-After`), when the backend says it. */
  readonly retryAfterSeconds?: number | null;
}

/**
 * A value of a problem, from its `params` or its body, written either way (the case converter may
 * have turned it into camelCase).
 */
function problemValue(error: unknown, snake: string, camel: string): unknown {
  const body = errorBody(error);
  const params = body?.['params'];
  const sources = [typeof params === 'object' && params !== null ? params : {}, body ?? {}];
  for (const source of sources as Record<string, unknown>[]) {
    if (source[snake] !== undefined) return source[snake];
    if (source[camel] !== undefined) return source[camel];
  }
  return undefined;
}

function problemText(error: unknown, snake: string, camel: string): string | null {
  const value = problemValue(error, snake, camel);
  return typeof value === 'string' && value.trim() ? value.trim() : null;
}

/** Maps a failed question to what the page tells. */
export function notebookFailure(error: unknown): NotebookFailure {
  const code = errorCode(error);
  if (code === 'LLM_NOTEBOOK_SOURCE_NOT_FOUND') return 'sourcesNotReady';
  if (code === 'LLM_NOTEBOOK_TURN_CANCELLED') return 'cancelled';
  if (code === 'LLM_NOTEBOOK_INTERACTION_LIMIT_REACHED') return 'interactionLimit';
  // With their own key the backend never falls back to another one: nothing to retry on its own.
  if (code === 'LLM_STUDENT_KEY_FAILED' || errorStatus(error) === 424) return 'studentKeyFailed';
  // A 429 that says what is left is the credits, not the interactions.
  if (
    errorStatus(error) === 429 &&
    problemValue(error, 'available_credits', 'availableCredits') !== undefined
  ) {
    return 'balanceExhausted';
  }
  return agentChatFailure(error);
}

/**
 * The same question is still being answered (the first send, or a retry with its key): no error
 * to tell, the answer of the first one is awaited.
 */
export function isTurnInProgress(error: unknown): boolean {
  return errorCode(error) === 'LLM_NOTEBOOK_TURN_IN_PROGRESS';
}

/** A positive number, from a number or a numeric text. */
function positiveNumber(value: unknown): number | null {
  const parsed = typeof value === 'string' && value.trim() !== '' ? Number(value) : value;
  return typeof parsed === 'number' && Number.isFinite(parsed) && parsed > 0 ? parsed : null;
}

/**
 * The wait of a 429: the interceptor keeps `Retry-After` in the problem (`retryAfterSeconds`); a
 * raw response still has the header.
 */
function retryAfter(error: unknown): number | null {
  const fromBody = positiveNumber(problemValue(error, 'retry_after_seconds', 'retryAfterSeconds'));
  if (fromBody !== null) return fromBody;
  return error instanceof HttpErrorResponse
    ? positiveNumber(error.headers.get('Retry-After'))
    : null;
}

function problemLane(error: unknown): NotebookLane | null {
  const lane = problemText(error, 'lane', 'lane');
  return lane === 'COURSE' || lane === 'STUDENT_KEY' ? lane : null;
}

/** What a failed question carries for the page: when it starts over, which key failed and why. */
export function notebookFailureDetail(error: unknown): NotebookFailureDetail {
  return {
    resetsAt: problemText(error, 'resets_at', 'resetsAt'),
    provider: problemText(error, 'provider', 'provider'),
    reason: problemText(error, 'reason', 'reason'),
    lane: problemLane(error),
    retryAfterSeconds: retryAfter(error),
  };
}

/**
 * Biggest file the backend takes, in MB, as a 413 says it (`maxFileMb`); `null` when it does not.
 */
export function notebookAddFailureMb(error: unknown): number | null {
  return positiveNumber(problemValue(error, 'max_file_mb', 'maxFileMb'));
}

/**
 * Maps a failed upload to what the page tells. With its own limit for links and notes (4.107.0),
 * the source limit is that one; before it, it is the total of own sources.
 */
export function notebookAddFailure(error: unknown, linksAndNotesLimit = false): NotebookAddFailure {
  const code = errorCode(error);
  const status = errorStatus(error);
  if (code === 'LLM_NOTEBOOK_FILE_LIMIT_REACHED') return 'fileLimitReached';
  if (code === 'LLM_NOTEBOOK_SOURCE_LIMIT_REACHED') {
    return linksAndNotesLimit ? 'linksAndNotesLimitReached' : 'limitReached';
  }
  if (code === 'LLM_NOTEBOOK_FILE_TOO_LARGE' || status === 413) return 'tooLarge';
  if (code === 'LLM_NOTEBOOK_UNSUPPORTED_SOURCE') return 'notAccepted';
  if (code === 'LLM_AGENT_CHAT_UNAVAILABLE') return 'unavailable';
  return 'failed';
}

/** A question on its way, with the key that makes its retry idempotent. */
export interface NotebookPending {
  readonly text: string;
  readonly key: string;
  readonly documentIds: readonly string[] | undefined;
  readonly ownSourceIds: readonly string[];
}

/** A plan retouched by hand, and the summary message it belongs to (SDD 22, D3). */
export interface SummaryPlanOverride {
  readonly messageId: string;
  readonly plan: SummaryPlan;
}

/**
 * State of the notebook of one student in one course. Signals only, no HTTP: the rules (what can
 * be asked from, polling, idempotent retry) are tested on their own.
 */
export class NotebookState {
  readonly messages = signal<readonly AgentChatMessage[]>([]);
  /** Questions left today; `null` until the server tells, so nothing claims they ran out. */
  readonly remaining = signal<number | null>(null);
  readonly limits = signal<NotebookLimits>(DEFAULT_NOTEBOOK_LIMITS);
  readonly sources = signal<readonly NotebookSource[]>([]);
  readonly labels = signal<readonly NotebookLabel[]>([]);
  /** The sources the student unticked: a new source comes in ticked once it is ready. */
  readonly unselected = signal<ReadonlySet<string>>(new Set());
  /** Name of the label the list is filtered by; `null` shows every own source. */
  readonly labelFilter = signal<string | null>(null);
  readonly draft = signal('');
  readonly sending = signal(false);
  /**
   * The question is waiting the few seconds the student has to undo it: nothing was sent yet, so
   * undoing costs no question. `sending` is true meanwhile, so nothing else can be sent.
   */
  readonly queued = signal(false);
  readonly failure = signal<NotebookFailure | null>(null);
  /** The backend's own explanation of a `blocked` failure (e.g. sending too fast). */
  readonly failureDetail = signal<string | null>(null);
  /**
   * The plan of the latest summary as the student retouched it (SDD 22, D3), tied to its message:
   * a newer summary brings its own plan and leaves this one behind.
   */
  readonly activePlanOverride = signal<SummaryPlanOverride | null>(null);
  /** What `GET /` says about PDFs (SDD 22); `null` while unknown or with a backend before it. */
  readonly pdf = signal<NotebookPdfInfo | null>(null);
  /** The course lets the student turn a summary into a PDF. */
  readonly pdfEnabled = computed(() => this.pdf()?.enabled ?? false);
  /** Translation key of the neutral message of a `policy` failure (the function is off, etc.). */
  readonly policyMessageKey = signal<string | null>(null);
  readonly pending = signal<NotebookPending | null>(null);
  /**
   * The interactions ran out until this instant (ISO-8601): nothing can be sent before it. The
   * page clears it when the time comes and reads the counter again.
   */
  readonly blockedUntil = signal<string | null>(null);
  /**
   * The question was already being answered (409 `TURN_IN_PROGRESS`): nothing is sent again, the
   * chat keeps "Pensando…" and the page reads the history until the answer shows up there.
   */
  readonly awaitingTurn = signal(false);
  /**
   * The answers already in the history at the 409: only a newer answer ends the wait. The question
   * itself may already be stored (a retry after a failed send), so it is not left out.
   */
  private seenAtTurn: ReadonlySet<string> = new Set();
  /**
   * The counter comes from `GET /` (`usage`, or an own key): a history, which still sends the
   * daily questions, does not overwrite it.
   */
  private remainingFromInfo = false;

  readonly courseSources = computed(() => this.sources().filter(s => s.origin === 'course'));
  readonly ownSources = computed(() => this.sources().filter(s => s.origin === 'own'));
  /** Own sources the label filter lets through. */
  readonly visibleOwnSources = computed(() => {
    const label = this.labelFilter();
    return label === null
      ? this.ownSources()
      : this.ownSources().filter(source => source.labels.includes(label));
  });
  /** Own files and generated PDFs: the course limits them together (`maxFiles`, SDD 22 D10). */
  readonly ownFileCount = computed(
    () => this.ownSources().filter(s => s.kind === 'file' || s.kind === 'pdf').length,
  );
  /** Own links, videos and notes: the course limits them together (`maxLinksAndNotes`). */
  readonly ownLinkAndNoteCount = computed(
    () =>
      this.ownSources().filter(s => s.kind === 'link' || s.kind === 'video' || s.kind === 'note')
        .length,
  );
  /** How many own sources of each kind the student keeps. */
  readonly ownCounts = computed<NotebookOwnCounts>(() => ({
    total: this.ownSources().length,
    files: this.ownFileCount(),
    linksAndNotes: this.ownLinkAndNoteCount(),
  }));
  /** The counters of own sources and what each one leaves room for. */
  readonly sourceCounters = computed(() => notebookSourceCounters(this.limits(), this.ownCounts()));

  /** The list is still changing: the page asks for it again until nothing is being read. */
  readonly polling = computed(() => this.ownSources().some(isProcessing));

  /** The ticked sources that can be asked from. */
  readonly selectedCourse = computed(() =>
    this.courseSources().filter(source => !this.unselected().has(source.id)),
  );
  readonly selectedOwn = computed(() =>
    this.ownSources().filter(source => isAskable(source) && !this.unselected().has(source.id)),
  );
  readonly selectedCount = computed(() => this.selectedCourse().length + this.selectedOwn().length);
  /**
   * Chosen sources the platform wrote (PDFs made from summaries): a new summary of them repeats
   * what was already summed up, so the panel warns about it (SDD 22, §11).
   */
  readonly generatedSelected = computed(() => this.selectedOwn().filter(s => s.generated).length);
  readonly totalCount = computed(
    () => this.courseSources().length + this.ownSources().filter(isAskable).length,
  );
  readonly noSourceSelected = computed(() => this.selectedCount() === 0);
  /** `undefined` while every course source is ticked: the agent then uses all of the course. */
  readonly documentIds = computed<readonly string[] | undefined>(() => {
    const all = this.courseSources();
    const chosen = this.selectedCourse();
    return chosen.length === all.length ? undefined : chosen.map(source => source.id);
  });
  readonly ownSourceIds = computed(() => this.selectedOwn().map(source => source.id));
  readonly tooManySources = computed(
    () => this.ownSourceIds().length > NOTEBOOK_MAX_QUESTION_OWN_SOURCES,
  );
  readonly outOfQuestions = computed(() => {
    const remaining = this.remaining();
    return remaining !== null && remaining <= 0;
  });
  readonly canSend = computed(
    () =>
      !this.sending() &&
      !this.outOfQuestions() &&
      this.blockedUntil() === null &&
      !this.noSourceSelected() &&
      !this.tooManySources() &&
      this.draft().trim().length > 0,
  );
  readonly canRetry = computed(
    () => this.failure() === 'failed' && this.pending() !== null && !this.sending(),
  );

  /** Most recent summary message answered by the agent (SDD 22). */
  readonly latestSummaryMessage = computed<AgentChatMessage | null>(() => {
    const msgs = this.messages();
    for (let i = msgs.length - 1; i >= 0; i--) {
      const m = msgs[i];
      if (m.role === 'agent' && m.kind === 'summary') {
        return m;
      }
    }
    return null;
  });

  /** How many summary versions have been negotiated so far in the active chat (SDD 22). */
  readonly summaryVersion = computed<number>(() => {
    return this.messages().filter(m => m.role === 'agent' && m.kind === 'summary').length;
  });

  /** Active summary plan: local retouched override or the plan sent in the latest summary message. */
  readonly summaryPlan = computed<SummaryPlan | null>(() => {
    const latest = this.latestSummaryMessage();
    if (latest === null) return null;
    const override = this.activePlanOverride();
    if (override !== null && override.messageId === latest.id) return override.plan;
    return latest.plan ?? null;
  });

  constructor(private readonly newKey: () => string = () => crypto.randomUUID()) {}

  /** Back to zero, for another course. */
  reset(): void {
    this.messages.set([]);
    this.remaining.set(null);
    this.limits.set(DEFAULT_NOTEBOOK_LIMITS);
    this.sources.set([]);
    this.labels.set([]);
    this.unselected.set(new Set());
    this.labelFilter.set(null);
    this.draft.set('');
    this.sending.set(false);
    this.queued.set(false);
    this.clearFailure();
    this.pending.set(null);
    this.blockedUntil.set(null);
    this.awaitingTurn.set(false);
    this.remainingFromInfo = false;
    this.activePlanOverride.set(null);
    this.pdf.set(null);
  }

  /**
   * Takes the history and, unless `GET /` already counts them, the questions left. While a turn
   * in progress is awaited, a history that already has its answer ends the wait.
   */
  load(chat: AgentChat): void {
    this.messages.set(chat.messages);
    if (!this.remainingFromInfo) this.remaining.set(chat.remainingQuestions);
    const pending = this.pending();
    if (this.awaitingTurn() && pending && answered(chat.messages, pending.text, this.seenAtTurn)) {
      this.awaitingTurn.set(false);
      this.draft.set('');
      this.pending.set(null);
      this.sending.set(false);
    }
  }

  /**
   * Takes the limits and the interactions left. With `usage` (also the daily cap of an own key)
   * `GET /` is the one that counts, read again after every question; an own key or a usage without
   * a limit counts nothing (`remaining_questions` comes `null`, which never blocks sending);
   * without `usage`, the daily questions count until a history says otherwise.
   */
  loadInfo(info: NotebookInfo): void {
    // A backend before 4.87.0 does not send every limit: the missing ones keep their default.
    this.limits.set({ ...DEFAULT_NOTEBOOK_LIMITS, ...info.limits });
    this.pdf.set(info.pdf ?? null);
    const usage = info.usage;
    if (usage && !usage.unlimited && usage.limit !== null) {
      this.remainingFromInfo = true;
      this.remaining.set(usage.remaining);
    } else if (usage || info.key?.source === 'student') {
      this.remainingFromInfo = true;
      this.remaining.set(null);
    } else if (this.remaining() === null) {
      this.remaining.set(info.remainingQuestions);
    }
  }

  /**
   * Leaves the conversation on screen: its log, its failure and its pending question go, so a
   * retry in the next one never reuses a key whose turn the server stored in this one.
   */
  leaveConversation(): void {
    this.messages.set([]);
    this.clearFailure();
    this.sending.set(false);
    this.queued.set(false);
    this.pending.set(null);
    this.awaitingTurn.set(false);
    this.activePlanOverride.set(null);
  }

  /**
   * The question sent is already being answered (409 `TURN_IN_PROGRESS`): it stays "Pensando…"
   * with its key, with no failure to tell and nothing sent again.
   */
  awaitTurn(): void {
    if (!this.pending()) return;
    this.failure.set(null);
    this.sending.set(true);
    this.awaitingTurn.set(true);
    this.seenAtTurn = new Set(
      this.messages()
        .filter(message => message.role === 'agent')
        .map(message => message.id),
    );
  }

  /** The checklist of the conversation now on screen, kept apart from the other ones. */
  restoreSelection(unselected: Iterable<string>): void {
    this.choose(new Set(unselected));
  }

  /**
   * Takes back a question still waiting to be sent: it never reached the server, and its text
   * stays in the box to fix it.
   */
  undo(): boolean {
    if (!this.queued()) return false;
    this.queued.set(false);
    this.sending.set(false);
    this.pending.set(null);
    return true;
  }

  /**
   * Takes the sources from the server, with the ones the student had unticked. A source that is
   * gone is forgotten. An empty list forgets nothing: it can be a passing answer.
   */
  loadSources(
    items: readonly NotebookSource[],
    labels: readonly NotebookLabel[],
    unselected: Iterable<string> = this.unselected(),
  ): void {
    const known = new Set(items.map(source => source.id));
    const kept = [...unselected];
    this.sources.set(items);
    this.labels.set(labels);
    this.unselected.set(new Set(items.length > 0 ? kept.filter(id => known.has(id)) : kept));
    const filter = this.labelFilter();
    if (filter !== null && !labels.some(label => label.name === filter)) this.labelFilter.set(null);
    if (this.failure() === 'noSources' && !this.noSourceSelected()) this.failure.set(null);
  }

  /** Ticks or unticks one source. */
  setSource(id: string, selected: boolean): void {
    const unselected = new Set(this.unselected());
    if (selected) unselected.delete(id);
    else unselected.add(id);
    this.choose(unselected);
  }

  /** Ticks every source, or none. */
  setAllSources(selected: boolean): void {
    this.choose(new Set(selected ? [] : this.sources().map(source => source.id)));
  }

  /** Ticks or unticks every source of one unit of the course. */
  setUnit(unit: string | null, selected: boolean): void {
    const unselected = new Set(this.unselected());
    for (const source of this.courseSources().filter(s => (s.unit ?? null) === unit)) {
      if (selected) unselected.delete(source.id);
      else unselected.add(source.id);
    }
    this.choose(unselected);
  }

  private choose(unselected: ReadonlySet<string>): void {
    this.unselected.set(unselected);
    const failure = this.failure();
    if (failure === 'noSources' || failure === 'tooManySources' || failure === 'sourcesNotReady') {
      this.failure.set(null);
    }
  }

  /** Editing the text of a pending question makes it a new one, with a new key. */
  setDraft(text: string): void {
    const changed = text !== this.draft();
    this.draft.set(text);
    const failure = this.failure();
    if (changed && (failure === 'blocked' || failure === 'failed')) this.clearFailure();
    const pending = this.pending();
    if (pending && pending.text !== text.trim()) this.pending.set(null);
  }

  /**
   * Starts sending the draft: reuses the pending key for the same text and sources, or makes a new
   * one. Other sources make it another question: the server would replay the stored turn.
   */
  begin(): NotebookPending | null {
    const text = this.draft().trim();
    if (!this.canSend() || !text) return null;
    const documentIds = this.documentIds();
    const ownSourceIds = this.ownSourceIds();
    const previous = this.pending();
    const pending =
      previous?.text === text &&
      sameIds(previous.documentIds, documentIds) &&
      sameIds(previous.ownSourceIds, ownSourceIds)
        ? previous
        : { text, key: this.newKey(), documentIds, ownSourceIds };
    this.pending.set(pending);
    this.clearFailure();
    this.sending.set(true);
    return pending;
  }

  succeed(turn: AgentChatTurn): void {
    const known = new Set(this.messages().map(message => message.id));
    if (!known.has(turn.question.id)) {
      this.messages.update(messages => [
        ...messages,
        ...[turn.question, turn.reply].filter(message => !known.has(message.id)),
      ]);
      this.remaining.update(count => (count === null ? null : Math.max(0, count - 1)));
    }
    this.draft.set('');
    this.pending.set(null);
    this.sending.set(false);
    this.awaitingTurn.set(false);
  }

  /**
   * The student cancelled the question already sent: its key is dropped (the backend refuses to
   * reuse it) and its text stays in the box. The backend gives the question back to the quota.
   */
  cancel(): NotebookPending | null {
    const pending = this.pending();
    if (!this.sending() || this.queued() || !pending) return null;
    this.sending.set(false);
    this.awaitingTurn.set(false);
    this.pending.set(null);
    this.failure.set('cancelled');
    return pending;
  }

  private clearFailure(): void {
    this.failure.set(null);
    this.failureDetail.set(null);
    this.policyMessageKey.set(null);
  }

  /**
   * Only a server or network failure (`failed`) keeps the key to retry; any other drops it.
   *
   * @param failure what the page tells
   * @param detail the backend's explanation, kept only for a `blocked` failure
   * @param policyKey the neutral message of a `policy` failure, kept only for that failure
   */
  fail(
    failure: NotebookFailure,
    detail: string | null = null,
    policyKey: string | null = null,
  ): void {
    this.sending.set(false);
    this.awaitingTurn.set(false);
    this.failure.set(failure);
    this.failureDetail.set(failure === 'blocked' ? detail : null);
    this.policyMessageKey.set(failure === 'policy' ? policyKey : null);
    if (failure !== 'failed') this.pending.set(null);
    if (failure === 'quotaExceeded' || failure === 'interactionLimit') this.remaining.set(0);
  }
}

/**
 * Whether the history has the question with an answer after it: the awaited turn is done. Only an
 * answer that was not there at the 409 counts, so an older identical pair is not it.
 */
function answered(
  messages: readonly AgentChatMessage[],
  text: string,
  seen: ReadonlySet<string>,
): boolean {
  let asked = -1;
  messages.forEach((message, index) => {
    if (message.role === 'student' && message.text.trim() === text) asked = index;
  });
  return (
    asked >= 0 &&
    messages.slice(asked + 1).some(message => message.role === 'agent' && !seen.has(message.id))
  );
}

function sameIds(a: readonly string[] | undefined, b: readonly string[] | undefined): boolean {
  if (a === undefined || b === undefined) return a === b;
  return a.length === b.length && a.every((id, index) => id === b[index]);
}

/** Why a PDF was not created (SDD 22, §7); each one has its sentence in the modal. */
export type NotebookPdfFailure =
  | 'disabled'
  | 'inProgress'
  | 'fileLimit'
  | 'planEmpty'
  | 'pages'
  | 'interactions'
  | 'unavailable'
  | 'failed';

/** Maps a failed `POST .../summary-pdf` to what the modal tells. */
export function notebookPdfFailure(error: unknown): NotebookPdfFailure {
  const code = errorCode(error);
  const status = errorStatus(error);
  if (code === 'LLM_NOTEBOOK_PDF_DISABLED') return 'disabled';
  if (code === 'LLM_NOTEBOOK_PDF_IN_PROGRESS') return 'inProgress';
  if (code === 'LLM_NOTEBOOK_FILE_LIMIT_REACHED') return 'fileLimit';
  if (code === 'LLM_NOTEBOOK_PLAN_EMPTY') return 'planEmpty';
  if (code === 'LLM_AGENT_CHAT_UNAVAILABLE') return 'unavailable';
  if (status === 429) return 'interactions';
  if (status === 422 && notebookPdfFailureMax(error) !== null) return 'pages';
  return 'failed';
}

/** The most pages the backend takes, on a 422 of `pages` (`params.max`). */
export function notebookPdfFailureMax(error: unknown): number | null {
  return positiveNumber(problemValue(error, 'max', 'max'));
}

/** Why a retouch of the plan did not go through (SDD 22, D3). */
export type NotebookPlanFailure = 'conflict' | 'notLatest' | 'blocked' | 'failed';

/** Maps a failed `PUT .../summary-plan` to what the panel tells. */
export function notebookPlanFailure(error: unknown): NotebookPlanFailure {
  const code = errorCode(error);
  if (code === 'LLM_NOTEBOOK_PLAN_VERSION_CONFLICT') return 'conflict';
  if (code === 'LLM_NOTEBOOK_PLAN_NOT_LATEST') return 'notLatest';
  if (code === 'LLM_AGENT_GUARDRAIL_BLOCKED') return 'blocked';
  return 'failed';
}
