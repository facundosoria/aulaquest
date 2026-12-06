/**
 * Pure presentation state of the evidence event detail (#6579).
 *
 * Framework-free, like `evidence-panel.state.ts`: the state resolution and the
 * per-type view model are unit tested without rendering the component and
 * without the UI kit.
 */

import {
  ErasedPayloadMarker,
  EvidenceSkippedKey,
  EvidenceTokenCap,
  TimelineItem,
} from './evidence-panel.models';
import { ACCESS_DENIED, ASSESSMENT_DISABLED, ATTEMPT_NOT_FOUND } from './evidence-panel.state';

/** CON-600 slug of an event that does not exist, or is outside the attempt. */
export const EVENT_NOT_FOUND = 'event-not-found';

/**
 * Every state the detail of one fact can present (see the frozen contract in
 * `docs/assessment-evidence-detail.md`).
 */
export type EvidenceDetailState =
  'loading' | 'ready' | 'erased' | 'denied' | 'notFound' | 'disabled' | 'error';

/**
 * Inputs required to resolve the detail state. The container reads them from
 * the lazy payload resource with the shared slug/status helpers
 * (`evidenceErrorSlug`, `evidenceErrorStatus`).
 */
export interface EvidenceDetailStateInput {
  /** Whether the payload read produced a value. */
  readonly hasValue: boolean;
  /** Whether that value is the CON-008 erasure marker. */
  readonly isErasedMarker: boolean;
  /** CON-600 slug of the failure, when there is one. */
  readonly errorSlug: string | undefined;
  /** HTTP status of the failure, when it can be read. */
  readonly errorStatus: number | undefined;
}

/**
 * Reads a value as a plain record, or undefined when it is not an object.
 * @param value the value to inspect
 * @returns the record, or undefined
 */
const asRecord = (value: unknown): Record<string, unknown> | undefined =>
  typeof value === 'object' && value !== null && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : undefined;

/**
 * Whether a payload is the CON-008 erasure marker. Only `erased === true`
 * proves it: anything else (including a malformed marker) stays an ordinary
 * payload, so the guard never hides readable content.
 * @param value the payload read
 * @returns true when the value is the erasure marker
 */
export const isErasedPayloadMarker = (value: unknown): value is ErasedPayloadMarker =>
  asRecord(value)?.['erased'] === true;

/**
 * Resolves the detail state from the current inputs, in priority order.
 *
 * Priority: marker → erased; value → ready; no value and no readable error →
 * loading; 403/`access-denied` → denied; 404/`event-not-found`/
 * `attempt-not-found` → notFound; 503/`assessment-disabled` → disabled; else →
 * error. The state branches on the CON-600 slug first and on the HTTP status as
 * a secondary signal; the error text is never read.
 * @param input current detail inputs
 * @returns the state the detail view must present
 */
export const resolveEvidenceDetailState = (
  input: EvidenceDetailStateInput,
): EvidenceDetailState => {
  if (input.isErasedMarker) {
    return 'erased';
  }
  if (input.hasValue) {
    return 'ready';
  }
  if (input.errorSlug === undefined && input.errorStatus === undefined) {
    return 'loading';
  }
  if (input.errorStatus === 403 || input.errorSlug === ACCESS_DENIED) {
    return 'denied';
  }
  if (
    input.errorStatus === 404 ||
    input.errorSlug === EVENT_NOT_FOUND ||
    input.errorSlug === ATTEMPT_NOT_FOUND
  ) {
    return 'notFound';
  }
  if (input.errorStatus === 503 || input.errorSlug === ASSESSMENT_DISABLED) {
    return 'disabled';
  }
  return 'error';
};

/** One field of the generic field list: a raw key and its rendered value. */
export interface EventDetailField {
  /** Top-level payload key, rendered verbatim when it has no known label. */
  readonly key: string;
  /** The compact value: the primitive as text, or compact JSON for objects and arrays. */
  readonly value: string;
  /** Whether the value is compact JSON and must be shown in a code block. */
  readonly json: boolean;
}

/** `FILE_CHANGED` — one file changed by the student. */
export interface FileChangeEventDetail {
  readonly kind: 'file-change';
  readonly path?: string;
  readonly op?: string;
  readonly linesAdded?: number;
  readonly linesRemoved?: number;
  readonly diff?: string;
}

/** `FILE_SNAPSHOT` — a bounded snapshot of one file. */
export interface FileSnapshotEventDetail {
  readonly kind: 'file-snapshot';
  readonly path?: string;
  readonly contentHash?: string;
  readonly content?: string;
}

/** `PTY_COMMAND` — a command run in the attempt terminal. */
export interface TerminalCommandEventDetail {
  readonly kind: 'terminal-command';
  readonly command?: string;
  readonly cwd?: string;
  readonly startedAt?: string;
  /** STUDENT or AGENT; absent on the commands recorded before the agent had a terminal. */
  readonly launchedBy?: string;
  /** The agent turn and tool call that ran the command, when the agent did. */
  readonly turnId?: string;
  readonly toolCallId?: string;
}

/** `PTY_OUTPUT` — a bounded chunk of terminal output. */
export interface TerminalOutputEventDetail {
  readonly kind: 'terminal-output';
  /** The `eventId` of the `PTY_COMMAND` this chunk belongs to (signed in the payload). */
  readonly commandEventId?: string;
  readonly chunk?: string;
  readonly truncated?: boolean;
}

/** `RUN_STARTED` — the start of a build, run or test execution. */
export interface RunStartedEventDetail {
  readonly kind: 'run-started';
  readonly runId?: string;
  readonly runKind?: string;
  readonly toolchainAlias?: string;
  readonly imageDigest?: string;
  readonly command?: string;
  /** Who started the run: the student or the agent (contract 08, consent v5). */
  readonly launchedBy?: string;
}

/** Counts of one execution's test summary. */
export interface RunTestSummary {
  readonly passed?: number;
  readonly failed?: number;
  readonly skipped?: number;
}

/** `RUN_FINISHED` — the end of an execution, with its outcome. */
export interface RunFinishedEventDetail {
  readonly kind: 'run-finished';
  readonly runId?: string;
  readonly runKind?: string;
  readonly toolchainAlias?: string;
  readonly imageDigest?: string;
  readonly command?: string;
  readonly exitCode?: number;
  readonly durationMs?: number;
  readonly terminatedBy?: string;
  readonly testSummary?: RunTestSummary;
}

/** `AI_REQUEST` — a message the student sent to the AI tutor. */
export interface AiRequestEventDetail {
  readonly kind: 'ai-request';
  readonly clientRequestId?: string;
  readonly interactionKey?: string;
  readonly aiPolicy?: string;
  readonly attemptMode?: string;
  readonly hintStep?: number;
  readonly intentLabel?: string;
  readonly client?: string;
  readonly initiator?: string;
  /** Paths of the files attached as context; the hashes stay in the payload. */
  readonly contextFiles?: readonly string[];
  readonly message?: string;
  readonly contextDigest?: string;
  /** The agent turn this request belongs to. */
  readonly turnId?: string;
  /**
   * A later step of an agent turn: it carries no text of the student, who asked in the first request of the
   * turn. Absent (false) for the question itself and for every request recorded before this field existed.
   */
  readonly continuation?: boolean;
}

/** `AI_RESPONSE` — the tutor's answer, with its state and model metadata. */
export interface AiResponseEventDetail {
  readonly kind: 'ai-response';
  readonly interactionKey?: string;
  readonly aiState?: string;
  readonly message?: string;
  readonly conversationId?: string;
  readonly latencyMs?: number;
  readonly llmInteractionId?: string;
  readonly provider?: string;
  readonly model?: string;
  /** Whose key answered: STUDENT, COURSE or SYSTEM. Read from `credential_scope`, else from the historical `credentialScope`. */
  readonly credentialScope?: string;
  readonly tokens?: number;
  readonly guardAction?: string;
  /** Student keys skipped to decide the turn: provider and reason only, never the key nor its mask. */
  readonly skippedKeys?: readonly EvidenceSkippedKey[];
  /** How the intent classifier went: OK, UNAVAILABLE or UNREADABLE. */
  readonly classifierStatus?: string;
  /** The agent turn this answer belongs to. */
  readonly turnId?: string;
}

/**
 * `AI_POLICY_DENIED` — a step the policy or the llm service cut: a policy rule, the turn cap,
 * the assistant token cap or an unavailable intent classifier.
 */
export interface AiPolicyDeniedEventDetail {
  readonly kind: 'ai-policy-denied';
  readonly aiPolicy?: string;
  /** POLICY_NONE, POLICY_SOCRATIC, TOOL_NOT_ALLOWED, ARGUMENT_REJECTED, TURN_CAP, TOKEN_CAP or ASSISTANT_CLASSIFIER_UNAVAILABLE. */
  readonly reason?: string;
  readonly client?: string;
  readonly toolName?: string;
  /** Assistance level of the cut step, when the block records it. */
  readonly assistance?: string;
  /** Only on a token cap block: tokens used, the cap and the level. */
  readonly tokenCap?: EvidenceTokenCap;
  readonly classifierStatus?: string;
}

/** `GIT_PUSH_ACCEPTED` — a push the git proxy accepted. */
export interface PushAcceptedEventDetail {
  readonly kind: 'push-accepted';
  readonly ref?: string;
  readonly oldSha?: string;
  readonly newSha?: string;
  readonly commitCount?: number;
  readonly packBytes?: number;
  readonly changedFiles?: readonly string[];
  readonly addedLines?: number;
  readonly removedLines?: number;
  readonly clientTrigger?: string;
}

/** `GIT_PUSH_REJECTED` — a push the git proxy rejected. */
export interface PushRejectedEventDetail {
  readonly kind: 'push-rejected';
  readonly ref?: string;
  readonly pushReason?: string;
  readonly claimedOldSha?: string;
  readonly claimedNewSha?: string;
}

/**
 * `EDITOR_COPY` — text copied inside the attempt editor. The agent records the
 * counts and the hash, never the copied text, so no excerpt exists to show.
 */
export interface ClipboardCopyEventDetail {
  readonly kind: 'editor-copy';
  readonly file?: string;
  readonly range?: string;
  readonly lines?: number;
  readonly characters?: number;
  readonly textHash?: string;
}

/**
 * `EDITOR_PASTE` — text pasted inside the attempt editor. The stored `content`
 * is the pasted text itself, which is what the professor needs to read.
 */
export interface ClipboardPasteEventDetail {
  readonly kind: 'editor-paste';
  readonly file?: string;
  readonly range?: string;
  readonly content?: string;
  readonly applied?: boolean;
  readonly originalBytes?: number;
  readonly recordedBytes?: number;
  readonly truncated?: boolean;
  readonly textHash?: string;
}

/** `EGRESS_BLOCKED` — a destination the preview refused to reach, aggregated per destination. */
export interface EgressBlockedEventDetail {
  readonly kind: 'egress-blocked';
  readonly origin?: string;
  readonly destinationHost?: string;
  readonly destinationPort?: number;
  readonly protocol?: string;
  readonly count?: number;
}

/** `PREVIEW_WINDOW_OPENED` / `PREVIEW_WINDOW_CLOSED` — the preview of the student's web application. */
export interface PreviewWindowEventDetail {
  readonly kind: 'preview-window';
  readonly opened: boolean;
  readonly port?: number;
  readonly openedAt?: string;
  readonly durationMs?: number;
}

/** `DEVTOOLS_OPENED` / `DEVTOOLS_CLOSED` — the browser developer tools of the preview. */
export interface DevtoolsEventDetail {
  readonly kind: 'devtools';
  readonly opened: boolean;
  readonly openedAt?: string;
  readonly durationMs?: number;
}

/** One console error of the preview, as the agent shortened it. */
export interface ConsoleErrorEntry {
  readonly message?: string;
  readonly sourcePath?: string;
  readonly count?: number;
}

/** `BROWSER_CONSOLE_SUMMARY` — how many errors and warnings the preview console logged. */
export interface ConsoleSummaryEventDetail {
  readonly kind: 'console-summary';
  readonly errorCount?: number;
  readonly warningCount?: number;
  readonly errors: readonly ConsoleErrorEntry[];
}

/** One distinct message of the console of the preview, as the agent shortened it. */
export interface ConsoleLogEntryDetail {
  readonly level?: string;
  readonly message?: string;
  readonly count?: number;
  readonly sourcePath?: string;
  readonly line?: number;
}

/** `BROWSER_CONSOLE_LOG` — the messages the page of the preview wrote to its console (consent version 5). */
export interface ConsoleLogEventDetail {
  readonly kind: 'console-log';
  readonly entries: readonly ConsoleLogEntryDetail[];
  /** Messages that did not fit the batch; 0 when none. */
  readonly dropped: number;
}

/** `DEVTOOLS_CONSOLE_COMMAND` — an expression the student ran in the DevTools console of the preview (consent version 7). */
export interface DevtoolsCommandEventDetail {
  readonly kind: 'devtools-command';
  readonly expression?: string;
  /** The expression was cut to the limit. */
  readonly truncated: boolean;
  readonly resultType?: string;
  readonly resultPreview?: string;
  readonly exception: boolean;
  /** Expressions skipped before this one by the per-minute limit; 0 when none. */
  readonly droppedBefore: number;
}

/** A hash, digest or identifier the professor rarely needs: it goes to the collapsed technical detail. */
export interface EventDetailTechnical {
  readonly key: string;
  readonly value: string;
}

/** `AI_TOOL_CALL` — one tool the agent called inside a turn. */
export interface AiToolCallEventDetail {
  readonly kind: 'ai-tool-call';
  readonly toolName?: string;
  /** READ, LIST, EDIT, COMMAND or OTHER; absent on the events recorded before the typed tools. */
  readonly toolKind?: string;
  readonly path?: string;
  readonly command?: string;
  readonly linesAdded?: number;
  readonly linesRemoved?: number;
  /** Unified diff of an edit, or the content of a created file (secrets redacted). */
  readonly patch?: string;
  /** The stored diff was cut at the limit, so it is not the whole edit. */
  readonly patchTruncated?: boolean;
  readonly allowed?: boolean;
  readonly turnId?: string;
  readonly toolCallId?: string;
  readonly technical: readonly EventDetailTechnical[];
}

/** `AI_TURN_FINISHED` — the closing summary of one agent turn. */
export interface AiTurnFinishedEventDetail {
  readonly kind: 'ai-turn-finished';
  readonly steps?: number;
  readonly toolCalls?: number;
  readonly durationMs?: number;
  readonly promptTokens?: number;
  readonly completionTokens?: number;
  readonly reason?: string;
  readonly turnId?: string;
}

/** `AGENT_EDIT_PROPOSED` / `RESOLVED` / `APPLIED` / `REVERTED` — the life of one edit the agent proposed. */
export interface AgentEditEventDetail {
  readonly kind: 'agent-edit';
  readonly stage: 'proposed' | 'resolved' | 'applied' | 'reverted';
  readonly path?: string;
  readonly linesAdded?: number;
  readonly linesRemoved?: number;
  readonly linesKept?: number;
  /** ACCEPTED, REJECTED or MODIFIED. */
  readonly resolution?: string;
  readonly hunksAccepted?: number;
  readonly hunksRejected?: number;
  /** How the edit was reverted: `undo` or `manual` (the `via` of `AGENT_EDIT_REVERTED`). */
  readonly revertedVia?: string;
  /** Lines the student removed again (`AGENT_EDIT_REVERTED`). */
  readonly linesRemovedAgain?: number;
  readonly turnId?: string;
  readonly technical: readonly EventDetailTechnical[];
}

/** `IDE_AI_SETTINGS_CHANGED` — an AI setting of the IDE changed; the values are never recorded. */
export interface AiSettingsEventDetail {
  readonly kind: 'ai-settings';
  readonly settingKey?: string;
  readonly scope?: string;
  readonly changed: boolean;
  readonly technical: readonly EventDetailTechnical[];
}

/** `AI_REJECTED` — a request the AI proxy refused. */
export interface AiRejectedEventDetail {
  readonly kind: 'ai-rejected';
  readonly reasonCode?: string;
}

/** `TUTOR_INTERACTION` — one exchange with the Socratic tutor. */
export interface TutorInteractionEventDetail {
  readonly kind: 'tutor-interaction';
  readonly modality?: string;
  readonly outcome?: string;
  readonly risk?: string;
}

/** The session events: start, end, revoke, supersede, state change, logout and quit. */
export interface SessionEventDetail {
  readonly kind: 'session';
  readonly event:
    'started' | 'ended' | 'revoked' | 'superseded' | 'stateChanged' | 'logout' | 'quit';
  readonly os?: string;
  readonly appVersion?: string;
  readonly deviceKeyId?: string;
  readonly reason?: string;
  readonly actor?: string;
  readonly previousState?: string;
  readonly newState?: string;
  readonly deviceChanged?: boolean;
  /** `APP_QUIT`: whether the student quit during the attempt or the setup. */
  readonly during?: string;
  /** `APP_QUIT`: when the student quit. */
  readonly quitAt?: string;
}

/** `HEARTBEAT` — the client's sign of life, not student activity. */
export interface HeartbeatEventDetail {
  readonly kind: 'heartbeat';
  readonly intervalSec?: number;
  readonly bufferedEvents?: number;
}

/** `ATTEMPT_FROZEN` — the attempt was closed to changes. */
export interface AttemptFrozenEventDetail {
  readonly kind: 'attempt-frozen';
  /** MANUAL or AUTO_DEADLINE. */
  readonly mode?: string;
  /** The commit that was frozen (`submittedSha`); absent when the attempt closed without a delivery. */
  readonly submittedSha?: string;
  /** When it was frozen; only a manual submit carries it. */
  readonly frozenAt?: string;
}

/** `GIT_FETCH` — a fetch observed by the git proxy; its payload is empty, only the fact is recorded. */
export interface GitFetchEventDetail {
  readonly kind: 'git-fetch';
}

/** `SESSION_CONSENT_RECORDED` — the student accepted a consent text. */
export interface ConsentEventDetail {
  readonly kind: 'consent';
  readonly consentVersion?: string;
  readonly acceptedAt?: string;
  readonly technical: readonly EventDetailTechnical[];
}

/** `CAPTURE_INTERRUPTED` / `CAPTURE_RESUMED` / `BUFFER_RESUMED` / `REDACTION_APPLIED` — how well the capture went. */
export interface CaptureHealthEventDetail {
  readonly kind: 'capture-health';
  readonly event: 'interrupted' | 'resumed' | 'bufferResumed' | 'redaction';
  readonly component?: string;
  readonly reason?: string;
  /** Events held back (`BUFFER_RESUMED.bufferedCount`) or redactions made (`REDACTION_APPLIED.count`). */
  readonly count?: number;
  /** `BUFFER_RESUMED`: when the outage started and ended. */
  readonly outageStart?: string;
  readonly outageEnd?: string;
  /** `BUFFER_RESUMED`: NETWORK, BUFFER_FULL or DISK_FULL. */
  readonly cause?: string;
  /** `REDACTION_APPLIED`: the redaction patterns that matched. */
  readonly patternIds?: readonly string[];
}

/** A count the integrity events carry, shown under its raw payload key. */
export interface IntegrityCount {
  readonly key: string;
  readonly value: number;
}

/** The integrity and ingestion events: anchors, verdicts, rejections and erasures. */
export interface IntegrityVerdictEventDetail {
  readonly kind: 'integrity-verdict';
  readonly event:
    | 'anchorPublished'
    | 'chainVerdict'
    | 'gapVerdict'
    | 'batchRejected'
    | 'ingestionRejected'
    | 'payloadErased';
  readonly day?: string;
  readonly verdict?: string;
  readonly reason?: string;
  /** `GAP_VERDICT.kind`: SEQ_GAP or HEARTBEAT_GAP. */
  readonly gapKind?: string;
  /** The sequence range of a gap (`from`, `to`) or of a rejected batch (`firstSeq`, `lastSeq`). */
  readonly firstSeq?: number;
  readonly lastSeq?: number;
  /** `PAYLOAD_ERASED`: who erased and when, and how many events. */
  readonly actorId?: string;
  readonly erasedAt?: string;
  readonly erasedCount?: number;
  readonly counts: readonly IntegrityCount[];
  readonly technical: readonly EventDetailTechnical[];
}

/** `APP_FOCUS_LOST` / `APP_FOCUS_GAINED` — the app lost or regained the window focus. */
export interface FocusEventDetail {
  readonly kind: 'focus';
  readonly gained: boolean;
  readonly lostAt?: string;
  readonly observedAt?: string;
  readonly durationMs?: number;
}

/** `ENV_REPORTED` — the environment of the student's machine. */
export interface EnvironmentEventDetail {
  readonly kind: 'environment';
  readonly os?: string;
  readonly appVersion?: string;
  readonly dockerVersion?: string;
  readonly technical: readonly EventDetailTechnical[];
}

/** `EDITOR_INSERTION` — text inserted in the editor. */
export interface EditorInsertionEventDetail {
  readonly kind: 'editor-insertion';
  readonly file?: string;
  readonly lines?: number;
  readonly characters?: number;
}

/** A type the front does not know yet: the generic field list, so a new type never breaks the drawer. */
export interface FieldsEventDetail {
  readonly kind: 'fields';
  readonly fields: readonly EventDetailField[];
}

/**
 * The per-type view model of one fact. Enum codes stay raw: the component maps
 * them to i18n labels with a raw-code fallback (same rule as flag codes,
 * CON-501).
 */
export type EventDetail =
  | FileChangeEventDetail
  | FileSnapshotEventDetail
  | TerminalCommandEventDetail
  | TerminalOutputEventDetail
  | RunStartedEventDetail
  | RunFinishedEventDetail
  | AiRequestEventDetail
  | AiResponseEventDetail
  | AiPolicyDeniedEventDetail
  | PushAcceptedEventDetail
  | PushRejectedEventDetail
  | ClipboardCopyEventDetail
  | ClipboardPasteEventDetail
  | EgressBlockedEventDetail
  | PreviewWindowEventDetail
  | DevtoolsEventDetail
  | ConsoleSummaryEventDetail
  | ConsoleLogEventDetail
  | DevtoolsCommandEventDetail
  | AiToolCallEventDetail
  | AiTurnFinishedEventDetail
  | AgentEditEventDetail
  | AiSettingsEventDetail
  | AiRejectedEventDetail
  | TutorInteractionEventDetail
  | SessionEventDetail
  | HeartbeatEventDetail
  | AttemptFrozenEventDetail
  | GitFetchEventDetail
  | ConsentEventDetail
  | CaptureHealthEventDetail
  | IntegrityVerdictEventDetail
  | FocusEventDetail
  | EnvironmentEventDetail
  | EditorInsertionEventDetail
  | FieldsEventDetail;

/** The most `PTY_OUTPUT` payloads read to show the output of one command. */
export const COMMAND_OUTPUT_LIMIT = 20;

/**
 * The `PTY_OUTPUT` items of the loaded timeline that can belong to a command: the ones after it
 * and before the next `PTY_COMMAND`, oldest first, at most {@link COMMAND_OUTPUT_LIMIT}. They are
 * only candidates: the payload `commandEventId` decides which ones really are its output.
 * @param items the loaded timeline items, in any order
 * @param commandEventId the `eventId` of the `PTY_COMMAND`
 * @returns the event ids of the candidate chunks, in time order
 */
export const commandOutputCandidates = (
  items: readonly TimelineItem[],
  commandEventId: string,
): string[] => {
  const time = (item: TimelineItem): number => Date.parse(item.serverTs) || 0;
  const ordered = items
    .map((item, index) => ({ item, index }))
    .sort((a, b) => time(a.item) - time(b.item) || a.index - b.index)
    .map(entry => entry.item);
  const start = ordered.findIndex(item => item.eventId === commandEventId);
  if (start < 0) {
    return [];
  }
  const candidates: string[] = [];
  for (const item of ordered.slice(start + 1)) {
    if (item.type === 'PTY_COMMAND') {
      break;
    }
    if (item.type === 'PTY_OUTPUT' && candidates.length < COMMAND_OUTPUT_LIMIT) {
      candidates.push(item.eventId);
    }
  }
  return candidates;
};

/** The output of one command: its chunks in order, and whether any of them was cut. */
export interface CommandOutput {
  readonly chunks: readonly string[];
  readonly truncated: boolean;
}

/**
 * Keeps, among the payloads of the candidate chunks, only the ones that name this command:
 * `payload.commandEventId` is the exact link, not a guess. Order is the one of the candidates.
 * @param commandEventId the `eventId` of the `PTY_COMMAND`
 * @param payloads the payloads read, in candidate order; an unreadable one is `undefined`
 * @returns the chunks of the command, or none
 */
export const commandOutputOf = (
  commandEventId: string,
  payloads: readonly unknown[],
): CommandOutput => {
  const own = payloads.flatMap(payload => {
    const record = asRecord(payload);
    return record?.['commandEventId'] === commandEventId ? [record] : [];
  });
  return {
    chunks: own.flatMap(record => {
      const chunk = asString(record['chunk']);
      return chunk === undefined ? [] : [chunk];
    }),
    truncated: own.some(record => record['truncated'] === true),
  };
};

/** Reads a string field, or undefined when it is missing or wrongly typed. */
const asString = (value: unknown): string | undefined =>
  typeof value === 'string' ? value : undefined;

/** Reads a finite number field, or undefined when it is missing or wrongly typed. */
const asNumber = (value: unknown): number | undefined =>
  typeof value === 'number' && Number.isFinite(value) ? value : undefined;

/** Reads a boolean field, or undefined when it is missing or wrongly typed. */
const asBoolean = (value: unknown): boolean | undefined =>
  typeof value === 'boolean' ? value : undefined;

/** Reads a field that may travel snake_case (the read endpoint) or camelCase (the stored payload). */
const readEither = (record: Record<string, unknown>, snake: string, camel: string): unknown =>
  record[snake] ?? record[camel];

/**
 * Reads the skipped keys of an AI answer. Only `provider` and `reason` are copied, so
 * nothing else a payload might carry (a key, a mask) can reach the screen.
 */
const toSkippedKeys = (value: unknown): EvidenceSkippedKey[] | undefined => {
  if (!Array.isArray(value)) {
    return undefined;
  }
  const keys = value.flatMap((entry: unknown): EvidenceSkippedKey[] => {
    const item = asRecord(entry);
    const provider = asString(item?.['provider']);
    const reason = asString(item?.['reason']);
    return provider && reason ? [{ provider, reason }] : [];
  });
  return keys.length > 0 ? keys : undefined;
};

/** Reads the token cap members of a block; all three must be present to describe the cut. */
const toTokenCap = (record: Record<string, unknown>): EvidenceTokenCap | undefined => {
  const usedTokens = asNumber(readEither(record, 'used_tokens', 'usedTokens'));
  const capTokens = asNumber(readEither(record, 'cap_tokens', 'capTokens'));
  const assistance = asString(record['assistance']);
  return usedTokens !== undefined && capTokens !== undefined && assistance
    ? { usedTokens, capTokens, assistance }
    : undefined;
};

/** Reads a list of strings, dropping wrongly-typed members, or undefined when not an array. */
const asStringList = (value: unknown): string[] | undefined =>
  Array.isArray(value)
    ? value.filter((entry): entry is string => typeof entry === 'string')
    : undefined;

/** Paths of the context files of an AI request: `{ path, sha256 }` entries or plain paths. */
const contextFilePaths = (value: unknown): string[] | undefined =>
  Array.isArray(value)
    ? value.flatMap((entry: unknown) => {
        if (typeof entry === 'string') return [entry];
        const path = isRecordLike(entry) ? entry['path'] : undefined;
        return typeof path === 'string' ? [path] : [];
      })
    : undefined;

const isRecordLike = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null;

/** Compact, safe JSON for objects and arrays; never throws. */
const compactJson = (value: unknown): string => {
  try {
    return JSON.stringify(value) ?? String(value);
  } catch {
    return String(value);
  }
};

/** Builds one generic field entry: primitives as text, objects and arrays as compact JSON. */
const genericField = (key: string, value: unknown): EventDetailField => {
  if (typeof value === 'string') {
    return { key, value, json: false };
  }
  if (typeof value === 'number' || typeof value === 'boolean') {
    return { key, value: String(value), json: false };
  }
  return { key, value: compactJson(value), json: true };
};

/**
 * Builds the generic field list of any payload: every top-level primitive as a
 * `key: value` entry and every nested object or array as compact JSON. A
 * non-object payload gets a single `payload` entry, so nothing is silently
 * dropped.
 * @param payload the free-form payload
 * @returns the field list, in payload order
 */
const genericFields = (payload: unknown): EventDetailField[] => {
  const record = asRecord(payload);
  if (!record) {
    return payload === undefined || payload === null ? [] : [genericField('payload', payload)];
  }
  return Object.entries(record).map(([key, value]) => genericField(key, value));
};

/** Reads the optional test summary of a finished execution. */
const toTestSummary = (value: unknown): RunTestSummary | undefined => {
  const record = asRecord(value);
  if (!record) {
    return undefined;
  }
  const summary: RunTestSummary = {
    passed: asNumber(record['passed']),
    failed: asNumber(record['failed']),
    skipped: asNumber(record['skipped']),
  };
  const hasAny =
    summary.passed !== undefined || summary.failed !== undefined || summary.skipped !== undefined;
  return hasAny ? summary : undefined;
};

/** Keys whose value is a hash, a digest, a signature or a key id: only for the technical detail. */
const TECHNICAL_KEY = /(hash|digest|sha256?|signature|fingerprint|keyid)/i;

/** Builds the technical rows of the listed keys, keeping only the ones the payload carries. */
const technicalOf = (
  record: Record<string, unknown>,
  keys: readonly string[],
): EventDetailTechnical[] =>
  keys.flatMap((key): EventDetailTechnical[] => {
    const value = record[key];
    if (typeof value === 'string' && value !== '') return [{ key, value }];
    if (Array.isArray(value)) {
      const items = value.filter((item): item is string => typeof item === 'string');
      return items.length > 0 ? [{ key, value: items.join('\n') }] : [];
    }
    return [];
  });

/** First non-empty string among the candidate keys. */
const firstString = (record: Record<string, unknown>, ...keys: string[]): string | undefined =>
  keys.map(key => asString(record[key])).find(value => value !== undefined && value !== '');

/** First finite number among the candidate keys. */
const firstNumber = (record: Record<string, unknown>, ...keys: string[]): number | undefined =>
  keys.map(key => asNumber(record[key])).find(value => value !== undefined);

/** The detail of the four stages of an agent edit, one `kind` for all of them. */
const toAgentEdit = (
  stage: AgentEditEventDetail['stage'],
  record: Record<string, unknown>,
): AgentEditEventDetail => ({
  kind: 'agent-edit',
  stage,
  path: asString(record['path']),
  linesAdded: asNumber(record['linesAdded']),
  linesRemoved: stage === 'reverted' ? undefined : asNumber(record['linesRemoved']),
  linesKept: asNumber(record['linesKept']),
  resolution: asString(record['resolution']),
  hunksAccepted: asNumber(record['hunksAccepted']),
  hunksRejected: asNumber(record['hunksRejected']),
  revertedVia: asString(record['via']),
  linesRemovedAgain: stage === 'reverted' ? asNumber(record['linesRemoved']) : undefined,
  turnId: asString(record['turnId']),
  technical: technicalOf(record, ['patchSha256', 'finalSha256', 'fingerprint']),
});

/** The detail of the session events. */
const toSession = (
  event: SessionEventDetail['event'],
  record: Record<string, unknown>,
): SessionEventDetail => ({
  kind: 'session',
  event,
  os: asString(record['os']),
  appVersion: asString(record['appVersion']),
  deviceKeyId: asString(record['deviceKeyId']),
  reason: asString(record['reason']),
  actor: asString(record['actorId']),
  previousState: asString(record['from']),
  newState: asString(record['to']),
  deviceChanged: asBoolean(record['deviceChanged']),
  during: asString(record['during']),
  quitAt: asString(record['quitAt']),
});

/** The detail of the capture health events. */
const toCaptureHealth = (
  event: CaptureHealthEventDetail['event'],
  record: Record<string, unknown>,
): CaptureHealthEventDetail => ({
  kind: 'capture-health',
  event,
  component: asString(record['component']),
  reason: asString(record['reason']),
  count: asNumber(record[event === 'bufferResumed' ? 'bufferedCount' : 'count']),
  outageStart: asString(record['outageStart']),
  outageEnd: asString(record['outageEnd']),
  cause: asString(record['cause']),
  patternIds: asStringList(record['patternIds']),
});

/** Payload keys the integrity view reads by name; the other numbers show as counts. */
const INTEGRITY_NAMED_KEYS: ReadonlySet<string> = new Set([
  'day',
  'status',
  'verdict',
  'reason',
  'reasonCode',
  'from',
  'to',
  'firstSeq',
  'lastSeq',
]);

/** The detail of the integrity and ingestion events. */
const toIntegrity = (
  event: IntegrityVerdictEventDetail['event'],
  record: Record<string, unknown>,
): IntegrityVerdictEventDetail => ({
  kind: 'integrity-verdict',
  event,
  day: asString(record['day']),
  // GAP_VERDICT carries `status`; the other verdicts have no emitter yet, so both keys are read.
  verdict:
    event === 'gapVerdict' ? asString(record['status']) : firstString(record, 'verdict', 'status'),
  // BATCH_REJECTED carries `reasonCode`; PAYLOAD_ERASED carries `reason`.
  reason: event === 'payloadErased' ? asString(record['reason']) : asString(record['reasonCode']),
  gapKind: asString(record['kind']),
  firstSeq: asNumber(event === 'gapVerdict' ? record['from'] : record['firstSeq']),
  lastSeq: asNumber(event === 'gapVerdict' ? record['to'] : record['lastSeq']),
  actorId: asString(record['actorId']),
  erasedAt: asString(record['erasedAt']),
  erasedCount: Array.isArray(record['targetEventIds'])
    ? record['targetEventIds'].length
    : undefined,
  counts: Object.entries(record).flatMap(([key, value]): IntegrityCount[] =>
    !INTEGRITY_NAMED_KEYS.has(key) && !TECHNICAL_KEY.test(key) && typeof value === 'number'
      ? [{ key, value }]
      : [],
  ),
  technical: Object.entries(record).flatMap(([key, value]): EventDetailTechnical[] =>
    TECHNICAL_KEY.test(key) && typeof value === 'string' && value !== '' ? [{ key, value }] : [],
  ),
});

/**
 * Builds the per-type view model of one payload (#6579).
 *
 * It accepts `unknown` and reads every field defensively: a missing or
 * wrongly-typed field is simply absent, and no input (null, arrays, scalars or
 * an unknown type) makes it throw. The payload shape follows the frozen
 * presentation contract; an unknown type falls back to the generic field list.
 * @param type the event type of the timeline item
 * @param payload the stored payload, as read
 * @returns the view model of the fact
 */
export const toEventDetail = (type: string, payload: unknown): EventDetail => {
  const record = asRecord(payload) ?? {};
  switch (type) {
    case 'FILE_CHANGED':
      return {
        kind: 'file-change',
        path: asString(record['path']),
        op: asString(record['op']),
        linesAdded: asNumber(record['linesAdded']),
        linesRemoved: asNumber(record['linesRemoved']),
        diff: asString(record['diff']),
      };
    case 'FILE_SNAPSHOT':
      return {
        kind: 'file-snapshot',
        path: asString(record['path']),
        contentHash: asString(record['contentHash']),
        content: asString(record['content']),
      };
    case 'PTY_COMMAND':
      return {
        kind: 'terminal-command',
        command: asString(record['command']),
        cwd: asString(record['cwd']),
        startedAt: asString(record['startedAt']),
        launchedBy: asString(record['launchedBy']),
        turnId: asString(record['turnId']),
        toolCallId: asString(record['toolCallId']),
      };
    case 'PTY_OUTPUT':
      return {
        kind: 'terminal-output',
        commandEventId: asString(record['commandEventId']),
        chunk: asString(record['chunk']),
        truncated: asBoolean(record['truncated']),
      };
    case 'RUN_STARTED':
      return {
        kind: 'run-started',
        runId: asString(record['runId']),
        runKind: asString(record['kind']),
        toolchainAlias: asString(record['toolchainAlias']),
        imageDigest: asString(record['imageDigest']),
        command: asString(record['command']),
        launchedBy: asString(record['launchedBy']),
      };
    case 'RUN_FINISHED':
      return {
        kind: 'run-finished',
        runId: asString(record['runId']),
        runKind: asString(record['kind']),
        toolchainAlias: asString(record['toolchainAlias']),
        imageDigest: asString(record['imageDigest']),
        command: asString(record['command']),
        exitCode: asNumber(record['exitCode']),
        durationMs: asNumber(record['durationMs']),
        terminatedBy: asString(record['terminatedBy']),
        testSummary: toTestSummary(record['testSummary']),
      };
    case 'AI_REQUEST':
      return {
        kind: 'ai-request',
        clientRequestId: asString(record['clientRequestId']),
        interactionKey: asString(record['interactionKey']),
        aiPolicy: asString(record['aiPolicy']),
        attemptMode: asString(record['attemptMode']),
        hintStep: asNumber(record['hintStep']),
        intentLabel: asString(record['intentLabel']),
        client: asString(record['client']),
        initiator: asString(record['initiator']),
        contextFiles: contextFilePaths(record['contextFiles']),
        message: asString(record['message']),
        contextDigest: asString(record['contextDigest']),
        turnId: asString(record['turnId']),
        continuation: asBoolean(record['continuation']),
      };
    case 'AI_RESPONSE':
      return {
        kind: 'ai-response',
        interactionKey: asString(record['interactionKey']),
        aiState: asString(record['state']),
        message: asString(record['message']),
        conversationId: asString(record['conversationId']),
        latencyMs: asNumber(record['latencyMs']),
        llmInteractionId: asString(record['llmInteractionId']),
        provider: asString(record['provider']),
        model: asString(record['model']),
        credentialScope: asString(readEither(record, 'credential_scope', 'credentialScope')),
        tokens: asNumber(record['tokens']),
        guardAction: asString(record['guardAction']),
        skippedKeys: toSkippedKeys(readEither(record, 'skipped_keys', 'skippedKeys')),
        classifierStatus: asString(readEither(record, 'classifier_status', 'classifierStatus')),
        turnId: asString(record['turnId']),
      };
    case 'AI_POLICY_DENIED':
      return {
        kind: 'ai-policy-denied',
        aiPolicy: asString(record['aiPolicy']),
        reason: asString(record['reason']),
        client: asString(record['client']),
        toolName: asString(record['toolName']),
        assistance: asString(record['assistance']),
        tokenCap: toTokenCap(record),
        classifierStatus: asString(readEither(record, 'classifier_status', 'classifierStatus')),
      };
    case 'GIT_PUSH_ACCEPTED':
      return {
        kind: 'push-accepted',
        ref: asString(record['ref']),
        oldSha: asString(record['oldSha']),
        newSha: asString(record['newSha']),
        commitCount: asNumber(record['commitCount']),
        packBytes: asNumber(record['packBytes']),
        changedFiles: asStringList(record['changedFiles']),
        addedLines: asNumber(record['addedLines']),
        removedLines: asNumber(record['removedLines']),
        clientTrigger: asString(record['clientTrigger']),
      };
    case 'GIT_PUSH_REJECTED':
      return {
        kind: 'push-rejected',
        ref: asString(record['ref']),
        pushReason: asString(record['reasonCode']),
        claimedOldSha: asString(record['claimedOldSha']),
        claimedNewSha: asString(record['claimedNewSha']),
      };
    case 'EDITOR_COPY':
      return {
        kind: 'editor-copy',
        file: asString(record['file']),
        range: asString(record['range']),
        lines: asNumber(record['lines']),
        characters: asNumber(record['characters']),
        textHash: asString(record['textHash']),
      };
    case 'EDITOR_PASTE':
      return {
        kind: 'editor-paste',
        file: asString(record['file']),
        range: asString(record['range']),
        content: asString(record['content']),
        applied: asBoolean(record['applied']),
        originalBytes: asNumber(record['originalBytes']),
        recordedBytes: asNumber(record['recordedBytes']),
        truncated: asBoolean(record['truncated']),
        textHash: asString(record['textHash']),
      };
    case 'EGRESS_BLOCKED':
      return {
        kind: 'egress-blocked',
        origin: asString(record['origin']),
        destinationHost: asString(record['destinationHost']),
        destinationPort: asNumber(record['destinationPort']),
        protocol: asString(record['protocol']),
        count: asNumber(record['count']),
      };
    case 'PREVIEW_WINDOW_OPENED':
    case 'PREVIEW_WINDOW_CLOSED':
      return {
        kind: 'preview-window',
        opened: type === 'PREVIEW_WINDOW_OPENED',
        port: asNumber(record['port']),
        openedAt: asString(record['openedAt']),
        durationMs: asNumber(record['durationMs']),
      };
    case 'DEVTOOLS_OPENED':
    case 'DEVTOOLS_CLOSED':
      return {
        kind: 'devtools',
        opened: type === 'DEVTOOLS_OPENED',
        openedAt: asString(record['openedAt']),
        durationMs: asNumber(record['durationMs']),
      };
    case 'BROWSER_CONSOLE_SUMMARY':
      return {
        kind: 'console-summary',
        errorCount: asNumber(record['errorCount']),
        warningCount: asNumber(record['warningCount']),
        errors: (Array.isArray(record['errors']) ? record['errors'] : []).map(entry => {
          const error = asRecord(entry) ?? {};
          return {
            message: asString(error['message']),
            sourcePath: asString(error['sourcePath']),
            count: asNumber(error['count']),
          };
        }),
      };
    case 'BROWSER_CONSOLE_LOG':
      return {
        kind: 'console-log',
        entries: (Array.isArray(record['entries']) ? record['entries'] : []).map(entry => {
          const item = asRecord(entry) ?? {};
          return {
            level: asString(item['level']),
            message: asString(item['message']),
            count: asNumber(item['count']),
            sourcePath: asString(item['sourcePath']),
            line: asNumber(item['line']),
          };
        }),
        dropped: asNumber(record['dropped']) ?? 0,
      };
    case 'DEVTOOLS_CONSOLE_COMMAND':
      return {
        kind: 'devtools-command',
        expression: asString(record['expression']),
        truncated: record['truncated'] === true,
        resultType: asString(record['resultType']),
        resultPreview: asString(record['resultPreview']),
        exception: record['exception'] === true,
        droppedBefore: asNumber(record['droppedBefore']) ?? 0,
      };
    case 'AI_TOOL_CALL':
      return {
        kind: 'ai-tool-call',
        toolName: asString(record['toolName']),
        toolKind: asString(record['kind']),
        path: asString(record['path']),
        command: asString(record['command']),
        linesAdded: asNumber(record['linesAdded']),
        linesRemoved: asNumber(record['linesRemoved']),
        patch: asString(record['patch']),
        patchTruncated: asBoolean(record['patchTruncated']),
        allowed: asBoolean(record['allowed']),
        turnId: asString(record['turnId']),
        toolCallId: asString(record['toolCallId']),
        technical: technicalOf(record, ['patchSha256']),
      };
    case 'AI_TURN_FINISHED':
      return {
        kind: 'ai-turn-finished',
        steps: asNumber(record['steps']),
        toolCalls: asNumber(record['toolCalls']),
        durationMs: asNumber(record['durationMs']),
        promptTokens: asNumber(record['promptTokens']),
        completionTokens: asNumber(record['completionTokens']),
        reason: asString(record['reason']),
        turnId: asString(record['turnId']),
      };
    case 'AGENT_EDIT_PROPOSED':
      return toAgentEdit('proposed', record);
    case 'AGENT_EDIT_RESOLVED':
      return toAgentEdit('resolved', record);
    case 'AGENT_EDIT_APPLIED':
      return toAgentEdit('applied', record);
    case 'AGENT_EDIT_REVERTED':
      return toAgentEdit('reverted', record);
    case 'IDE_AI_SETTINGS_CHANGED':
      return {
        kind: 'ai-settings',
        settingKey: asString(record['settingKey']),
        scope: asString(record['scope']),
        changed:
          asString(record['newValueHash']) !== asString(record['oldValueHash']) ||
          record['changed'] === true,
        technical: technicalOf(record, ['oldValueHash', 'newValueHash']),
      };
    case 'AI_REJECTED':
      return { kind: 'ai-rejected', reasonCode: firstString(record, 'reasonCode', 'reason') };
    case 'TUTOR_INTERACTION':
      return {
        kind: 'tutor-interaction',
        modality: asString(record['modality']),
        outcome: asString(record['outcome']),
        risk: asString(readEither(record, 'risk_level', 'riskLevel')),
      };
    case 'SESSION_STARTED':
      return toSession('started', record);
    case 'SESSION_ENDED':
      return toSession('ended', record);
    case 'SESSION_REVOKED':
      return toSession('revoked', record);
    case 'SESSION_SUPERSEDED':
      return toSession('superseded', record);
    case 'SESSION_STATE_CHANGED':
      return toSession('stateChanged', record);
    case 'CLIENT_LOGOUT':
      return toSession('logout', record);
    case 'APP_QUIT':
      return toSession('quit', record);
    case 'HEARTBEAT':
      return {
        kind: 'heartbeat',
        intervalSec: asNumber(record['intervalSec']),
        bufferedEvents: firstNumber(record, 'bufferedEvents', 'bufferedCount'),
      };
    case 'ATTEMPT_FROZEN':
      return {
        kind: 'attempt-frozen',
        mode: asString(record['mode']),
        submittedSha: asString(record['submittedSha']),
        frozenAt: asString(record['frozenAt']),
      };
    case 'PUSH_ACCEPTED':
      return toEventDetail('GIT_PUSH_ACCEPTED', payload);
    case 'GIT_FETCH':
      return { kind: 'git-fetch' };
    case 'RUN_OBSERVED':
      return toEventDetail('RUN_STARTED', payload);
    case 'SESSION_CONSENT_RECORDED':
      return {
        kind: 'consent',
        consentVersion: asString(record['consentVersion']),
        acceptedAt: asString(record['acceptedAt']),
        technical: technicalOf(record, ['textHash']),
      };
    case 'CAPTURE_INTERRUPTED':
      return toCaptureHealth('interrupted', record);
    case 'CAPTURE_RESUMED':
      return toCaptureHealth('resumed', record);
    case 'BUFFER_RESUMED':
      return toCaptureHealth('bufferResumed', record);
    case 'REDACTION_APPLIED':
      return toCaptureHealth('redaction', record);
    case 'ANCHOR_PUBLISHED':
      return toIntegrity('anchorPublished', record);
    case 'CHAIN_VERDICT':
      return toIntegrity('chainVerdict', record);
    case 'GAP_VERDICT':
      return toIntegrity('gapVerdict', record);
    case 'BATCH_REJECTED':
      return toIntegrity('batchRejected', record);
    case 'INGESTION_REJECTED':
      return toIntegrity('ingestionRejected', record);
    case 'PAYLOAD_ERASED':
      return toIntegrity('payloadErased', record);
    case 'APP_FOCUS_LOST':
    case 'APP_FOCUS_GAINED':
      return {
        kind: 'focus',
        gained: type === 'APP_FOCUS_GAINED',
        lostAt: asString(record['lostAt']),
        observedAt: asString(record['observedAt']),
        durationMs: asNumber(record['durationMs']),
      };
    case 'ENV_REPORTED':
      return {
        kind: 'environment',
        os: asString(record['os']),
        appVersion: asString(record['appVersion']),
        dockerVersion: asString(record['dockerVersion']),
        technical: technicalOf(record, ['stackHash', 'ideImageDigest', 'toolchainImageDigests']),
      };
    case 'EDITOR_INSERTION':
      return {
        kind: 'editor-insertion',
        file: firstString(record, 'file', 'path'),
        lines: asNumber(record['lines']),
        characters: firstNumber(record, 'characters', 'chars'),
      };
    default:
      return { kind: 'fields', fields: genericFields(payload) };
  }
};
