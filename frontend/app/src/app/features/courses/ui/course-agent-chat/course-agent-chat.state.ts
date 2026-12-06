import { computed, signal } from '@angular/core';

import { errorBody, errorCode, errorStatus } from '../../../../core/http/user-error-message';
import {
  AGENT_CHAT_MAX_SOURCES,
  AgentChat,
  AgentChatMessage,
  AgentChatSource,
  AgentChatTurn,
} from '../../data-access/agent-chat.models';
import { STUDENT_POLICY_MESSAGE_KEYS } from '../../data-access/ai-policy-student-messages';

/** Why a question got no answer, as the widget tells it. */
export type AgentChatFailure =
  | 'quotaExceeded'
  | 'balanceExhausted'
  | 'unavailable'
  | 'policy'
  | 'blocked'
  | 'forbidden'
  | 'noSources'
  | 'tooManySources'
  | 'failed';

/**
 * Where the list of sources stands: `loading` holds the questions back, so a remembered choice is
 * never skipped; `unavailable` (it failed, other than "not there yet") asks with all the material
 * and says so.
 */
export type AgentChatSourcesStatus = 'loading' | 'ready' | 'unavailable';

/**
 * @param error a failed request to llm-service
 * @returns the neutral student message of a policy code, or null when the error is not one
 */
export function policyMessageKey(error: unknown): string | null {
  const code = errorCode(error);
  return code ? (STUDENT_POLICY_MESSAGE_KEYS[code] ?? null) : null;
}

/** A question on its way, with the key that makes its retry idempotent. */
export interface AgentChatPending {
  readonly text: string;
  readonly key: string;
  /** The sources it is asked from; `undefined` = all the material available. */
  readonly documentIds: readonly string[] | undefined;
}

/** Maps a failed `POST .../agent/chat/messages` to what the widget tells. */
export function agentChatFailure(error: unknown): AgentChatFailure {
  const code = errorCode(error);
  const status = errorStatus(error);
  // The policy codes go before the status rules: a 409 retries with the same key and a 429 is a
  // spent quota, and neither is true here.
  if (policyMessageKey(error)) return 'policy';
  if (code === 'LLM_QUOTA_EXCEEDED') return 'quotaExceeded';
  if (code === 'LLM_AI_BALANCE_EXHAUSTED') return 'balanceExhausted';
  if (code === 'LLM_AGENT_CHAT_UNAVAILABLE') return 'unavailable';
  if (code === 'LLM_AGENT_CHAT_NO_SOURCES') return 'noSources';
  if (status === 403) return 'forbidden';
  if (status === 400 && rejectsDocumentIds(error)) return 'tooManySources';
  if (status === 400) return 'blocked';
  if (status === 429) return 'quotaExceeded';
  // Any other 409 (the same key still being answered, for one) can be retried with that key.
  return 'failed';
}

/**
 * Whether a 400 is the validation of `document_ids` (more sources than a question takes), not a
 * question the agent refuses: the student fixes it by narrowing the sources, not the text.
 */
function rejectsDocumentIds(error: unknown): boolean {
  const errors = errorBody(error)?.['errors'];
  return (
    Array.isArray(errors) &&
    errors.some(
      entry =>
        typeof entry === 'object' &&
        entry !== null &&
        /^document_?ids$/i.test(String((entry as Record<string, unknown>)['field'])),
    )
  );
}

/**
 * State of the agent chat of one student in one course. Signals only, no HTTP, so the rules
 * (questions left, idempotent retry, reset per course) are tested on their own.
 */
export class AgentChatState {
  readonly messages = signal<readonly AgentChatMessage[]>([]);
  readonly remaining = signal(0);
  readonly draft = signal('');
  readonly sending = signal(false);
  readonly failure = signal<AgentChatFailure | null>(null);
  /** The backend's own explanation of a `blocked` failure (e.g. the question was too long). */
  readonly failureDetail = signal<string | null>(null);
  /** Translation key of the neutral message of a `policy` failure. */
  readonly policyMessageKey = signal<string | null>(null);
  readonly pending = signal<AgentChatPending | null>(null);
  readonly open = signal(false);
  /** The sources the student can pick; empty when the course has none or they could not be read. */
  readonly sources = signal<readonly AgentChatSource[]>([]);
  /** The sources the student unticked: kept that way round, so a new source comes in ticked. */
  readonly unselected = signal<ReadonlySet<string>>(new Set());
  /**
   * Set by the component from the resource of the sources. `reset()` leaves it alone: the next
   * course's resource sets it as it loads, and a reset to 'ready' could let a question through.
   */
  readonly sourcesStatus = signal<AgentChatSourcesStatus>('ready');

  readonly selectedCount = computed(
    () => this.sources().filter(source => !this.unselected().has(source.id)).length,
  );
  /** There are sources and none is ticked: the agent does not start until one is. */
  readonly noSourceSelected = computed(
    () => this.sources().length > 0 && this.selectedCount() === 0,
  );
  /**
   * The sources a question is asked from. `undefined` while all of them are ticked (or there are
   * none to pick), so the agent answers with all the material, as it did before sources.
   */
  readonly documentIds = computed<readonly string[] | undefined>(() => {
    const unselected = this.unselected();
    const sources = this.sources();
    if (!sources.some(source => unselected.has(source.id))) return undefined;
    return sources.filter(source => !unselected.has(source.id)).map(source => source.id);
  });

  /** More sources ticked than a question takes: the student narrows them before asking. */
  readonly tooManySources = computed(
    () => (this.documentIds()?.length ?? 0) > AGENT_CHAT_MAX_SOURCES,
  );

  /** Whether the composer takes a new question. */
  readonly outOfQuestions = computed(() => this.remaining() <= 0);
  readonly canSend = computed(
    () =>
      !this.sending() &&
      !this.outOfQuestions() &&
      !this.noSourceSelected() &&
      !this.tooManySources() &&
      this.sourcesStatus() !== 'loading' &&
      this.draft().trim().length > 0,
  );
  /** Whether the last failure offers "Reintentar" with the same key. */
  readonly canRetry = computed(
    () =>
      this.failure() === 'failed' &&
      this.pending() !== null &&
      !this.sending() &&
      this.sourcesStatus() !== 'loading',
  );

  constructor(private readonly newKey: () => string = () => crypto.randomUUID()) {}

  /** Back to zero, for another course. */
  reset(): void {
    this.messages.set([]);
    this.remaining.set(0);
    this.draft.set('');
    this.sending.set(false);
    this.failure.set(null);
    this.failureDetail.set(null);
    this.policyMessageKey.set(null);
    this.pending.set(null);
    this.open.set(false);
    this.sources.set([]);
    this.unselected.set(new Set());
  }

  /** Takes the history and the questions left from the server. */
  load(chat: AgentChat): void {
    this.messages.set(chat.messages);
    this.remaining.set(chat.remainingQuestions);
  }

  /**
   * Takes the sources from the server, with the ones the student had unticked. A source that is
   * no longer there is forgotten; a new one comes in ticked. An empty list forgets nothing: it can
   * be a passing answer, and the remembered choice must outlive it.
   */
  loadSources(
    items: readonly AgentChatSource[],
    unselected: Iterable<string> = this.unselected(),
  ): void {
    const known = new Set(items.map(source => source.id));
    this.sources.set(items);
    const kept = [...unselected];
    this.unselected.set(new Set(items.length > 0 ? kept.filter(id => known.has(id)) : kept));
    // After a 422 the list comes again: once a source is ticked (or none is left to pick), the
    // "pick at least one" notice has nothing to ask for.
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

  /** Picking sources is the answer to "pick at least one" and to "too many": that notice goes. */
  private choose(unselected: ReadonlySet<string>): void {
    this.unselected.set(unselected);
    const failure = this.failure();
    if (failure === 'noSources' || failure === 'tooManySources') this.failure.set(null);
  }

  /**
   * Editing the text of a pending question makes it a new question, with a new key. It also
   * dismisses a failure about that text (blocked, failed): editing is the answer to it. Quota,
   * credits and availability failures do not depend on the text, so they stay.
   */
  setDraft(text: string): void {
    const changed = text !== this.draft();
    this.draft.set(text);
    const failure = this.failure();
    if (changed && (failure === 'blocked' || failure === 'failed')) {
      this.failure.set(null);
      this.failureDetail.set(null);
    }
    const pending = this.pending();
    if (pending && pending.text !== text.trim()) this.pending.set(null);
  }

  /**
   * Starts sending the draft: reuses the pending key for the same text and sources, or makes a new
   * one. Other sources make it another question: the server would replay the stored turn.
   */
  begin(): AgentChatPending | null {
    const text = this.draft().trim();
    if (this.sending() || this.outOfQuestions() || this.noSourceSelected() || !text) return null;
    if (this.sourcesStatus() === 'loading' || this.tooManySources()) return null;
    const documentIds = this.documentIds();
    const previous = this.pending();
    const pending =
      previous?.text === text && sameSources(previous.documentIds, documentIds)
        ? previous
        : { text, key: this.newKey(), documentIds };
    this.pending.set(pending);
    this.failure.set(null);
    this.failureDetail.set(null);
    this.policyMessageKey.set(null);
    this.sending.set(true);
    return pending;
  }

  succeed(turn: AgentChatTurn): void {
    // A retry can return a turn the reloaded history already shows (and already counted): never
    // show it twice nor take its question off again.
    const known = new Set(this.messages().map(message => message.id));
    if (!known.has(turn.question.id)) {
      this.messages.update(messages => [
        ...messages,
        ...[turn.question, turn.reply].filter(message => !known.has(message.id)),
      ]);
      this.remaining.update(count => Math.max(0, count - 1));
    }
    this.draft.set('');
    this.pending.set(null);
    this.sending.set(false);
  }

  /**
   * Only a server or network failure (`failed`) keeps the key to retry; any other drops it. The
   * draft stays to edit it.
   */
  fail(
    failure: AgentChatFailure,
    detail: string | null = null,
    policyKey: string | null = null,
  ): void {
    this.sending.set(false);
    this.failure.set(failure);
    this.failureDetail.set(failure === 'blocked' ? detail : null);
    this.policyMessageKey.set(failure === 'policy' ? policyKey : null);
    if (failure !== 'failed') this.pending.set(null);
    if (failure === 'quotaExceeded') this.remaining.set(0);
  }
}

function sameSources(a: readonly string[] | undefined, b: readonly string[] | undefined): boolean {
  if (a === undefined || b === undefined) return a === b;
  return a.length === b.length && a.every((id, index) => id === b[index]);
}
