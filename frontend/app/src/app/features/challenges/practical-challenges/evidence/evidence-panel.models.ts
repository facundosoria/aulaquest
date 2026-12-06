/**
 * Wire models of the teacher evidence panel, mirroring the CON-502 read model.
 * The per-session `chainVerdict` follows CON open point 13.
 *
 * The practical-challenge backend travels snake_case on the wire, so these
 * camelCase interfaces are converted by the shared case-converter interceptor
 * (see `practical-challenges.wire.spec.ts`). Dates stay strings: they arrive as
 * JSON and `Intl` formats them.
 */

/** CON-500. CORROBORATED only ever exists at read time; it is never stored. */
export type ConfidenceLabel = 'ATTESTED' | 'CORROBORATED' | 'CLIENT_REPORTED';

/** CON-109. Computed at read time per day. */
export type AnchorStatus = 'VERIFIED' | 'MISMATCH' | 'UNANCHORED';

/** CON-108. A missing range is never a break. */
export type GapKind = 'SEQ_GAP' | 'HEARTBEAT_GAP';

/** CON-108. Reconciled is information, not a flag. */
export type GapStatus = 'RECONCILED' | 'UNEXPLAINED';

/** Known flag codes; presentation uses a human fallback for future codes. */
export type KnownFlagCode =
  | 'CHAIN_BREAK'
  | 'UNEXPLAINED_GAP'
  | 'PUSH_WITHOUT_TELEMETRY'
  | 'PASTE_BURST_VS_AI'
  | 'CLOCK_SKEW'
  | 'UNEXPLAINED_DIFF_LINES'
  | 'IMAGE_DIGEST_MISMATCH'
  | 'CAPTURE_DISABLED'
  | 'CAPTURE_LOST_WHILE_FILES_CHANGED'
  | 'DEVICE_CHANGED'
  | 'EGRESS_BLOCKED'
  | 'EXTERNAL_PASTE'
  | 'PASTE_AFTER_FOCUS_LOSS'
  | 'SUDDEN_COMPLETION'
  | 'TYPING_PACE_EXCEEDED'
  | 'EGRESS_TO_WATCHED_HOST'
  | 'LARGE_INSERTION'
  | 'CUMULATIVE_EXTERNAL_PASTE'
  | 'SHARED_EXTERNAL_PASTE'
  | 'SHARED_DEVICE'
  | 'LINEAR_AUTHORSHIP'
  | 'FIRST_RUN_SUCCESS'
  | 'RETURN_THEN_BURST'
  | 'COPILOT_CUSTOMIZATION_IN_WORKSPACE'
  | 'ASSISTANT_CUSTOMIZATION_IN_WORKSPACE'
  | 'DELEGATED_STATEMENT'
  | 'AI_REQUEST_UNRECOGNIZED_CLIENT'
  | 'AGENT_REVERT_THEN_PASTE'
  | 'LATE_AGENT_COMPLETION'
  | 'AGENT_TEST_LOOP'
  | 'SHARED_PROMPT';

/**
 * The known codes plus any future string. The `(string & {})` member keeps
 * autocompletion of the nine while accepting an unknown code (same pattern as
 * `AccountStatus` in `auth.model.ts`).
 */
export type FlagCode = KnownFlagCode | (string & {});

/** The summary of an attempt (CON-502). */
export interface EvidenceSummary {
  readonly attemptId: string;
  /** Authorized attempt identity; never substitute navigation query parameters. */
  readonly studentId?: string | null;
  readonly courseCohortId?: string | null;
  readonly sessions: readonly EvidenceSession[];
  readonly chainVerdict: string;
  readonly gaps: readonly EvidenceGap[];
  readonly flags: readonly EvidenceFlag[];
  readonly capturers: readonly EvidenceCapturerHealth[];
  readonly confidenceCounts: Readonly<Record<ConfidenceLabel, number>>;
  readonly anchors: readonly EvidenceAnchor[];
}

/** One session of the summary. */
export interface EvidenceSession {
  readonly sessionId: string;
  readonly state: string;
  readonly startedAt: string;
  readonly endedAt: string | null;
  readonly chainVerdict: string;
}

/** A gap of the timeline (CON-108). */
export interface EvidenceGap {
  readonly kind: GapKind;
  readonly from: number;
  readonly to: number;
  readonly fromAt: string | null;
  readonly toAt: string | null;
  readonly status: GapStatus;
}

/** A flag (CON-501). */
export interface EvidenceFlag {
  readonly code: FlagCode;
  readonly severity: string;
  /** REVIEW_SIGNAL, EVIDENCE_INTEGRITY or TECHNICAL_NOTE; absent on an older backend. */
  readonly category?: string;
  readonly evidenceEventIds: readonly string[];
  readonly detail: unknown;
}

/** A per-day anchor status. */
export interface EvidenceAnchor {
  readonly day: string;
  readonly status: AnchorStatus;
}

/** Health of a capture component (CON-502). */
export interface EvidenceCapturerHealth {
  readonly component: string;
  readonly state: string;
  readonly reason: string | null;
  readonly observedAt: string;
}

/** One timeline item (CON-502). */
export interface TimelineItem {
  /** A tutor-store row is not a signed event; its content uses the separate authorized reader. */
  readonly recordKind?: 'TUTOR_INTERACTION';
  readonly outcome?: string;
  readonly eventId: string;
  readonly sessionId: string;
  readonly type: string;
  readonly serverTs: string;
  readonly clientTs: string | null;
  readonly confidence: ConfidenceLabel | null;
  readonly confidenceExplanation: string;
  readonly confidenceReferences: readonly string[];
  readonly source: string;
  readonly summary: string;
  readonly payloadAvailable: boolean;
  readonly payloadErased: boolean;
  readonly flagCodes: readonly FlagCode[];
  /** The bounded identity of the fact, when the type has one worth showing. */
  readonly preview?: TimelinePreview | null;
}

/**
 * The bounded identity of one fact: the subject it refers to and the few counts that
 * tell two facts of the same type apart. It never carries the stored content, which
 * stays in the authorized, lazy payload read.
 */
export interface TimelinePreview {
  /** The file path, command, ref or platform the fact refers to. */
  readonly subject: string | null;
  /** A catalog code that qualifies the subject: a file op, a run kind, a version. */
  readonly detail: string | null;
  readonly addedLines: number | null;
  readonly removedLines: number | null;
  readonly lines: number | null;
  readonly characters: number | null;
  readonly bytes: number | null;
  readonly applied: boolean | null;
  /** AI answers only: the provider, the model and whose key (STUDENT, COURSE or SYSTEM) answered. */
  readonly provider?: string | null;
  readonly model?: string | null;
  readonly credentialScope?: string | null;
  /** AI answers: the student keys the llm service skipped to decide the turn (provider and reason only). */
  readonly skippedKeys?: readonly EvidenceSkippedKey[] | null;
  /** AI steps: how the intent classifier went (OK, UNAVAILABLE or UNREADABLE). */
  readonly classifierStatus?: string | null;
  /** A step cut by the assistant token cap. */
  readonly tokenCap?: EvidenceTokenCap | null;
  /** Terminal commands and runs: who launched it, STUDENT or AGENT, when the read says it. */
  readonly launchedBy?: string | null;
  /** AI events, agent edits and agent commands: the agent turn they belong to. */
  readonly turnId?: string | null;
  /** AI events: a further step of an already open agent turn. */
  readonly continuation?: boolean | null;
  /** Tool calls, agent edits and agent commands: the tool call they belong to. */
  readonly toolCallId?: string | null;
  /** Tool calls: READ, LIST, SEARCH, EDIT or COMMAND. */
  readonly toolKind?: string | null;
}

/**
 * A student key the llm service skipped to decide a turn. It carries the provider and
 * the reason only: never the key and never its mask.
 */
export interface EvidenceSkippedKey {
  readonly provider: string;
  readonly reason: string;
}

/** The token cap block of an assistant step: what was used, the cap and the assistance level. */
export interface EvidenceTokenCap {
  readonly usedTokens: number;
  readonly capTokens: number;
  readonly assistance: string;
}

/** A page of the timeline. */
export interface TimelinePage {
  readonly items: readonly TimelineItem[];
  readonly nextCursor: string | null;
}

/**
 * CON-008: the stored payload of an erased event. The removed content is never
 * returned again; this marker points to the audit event that records who erased
 * what and why.
 */
export interface ErasedPayloadMarker {
  readonly erased: true;
  readonly erasureEventId: string;
}

/** One target of an erasure audit event: the event and the hash of its removed payload. */
export interface ErasureAuditTarget {
  readonly eventId: string;
  readonly payloadHash: string;
}

/**
 * The payload of the audit event an {@link ErasedPayloadMarker} points to. It
 * lists what was erased and who did it; it never carries the removed content.
 */
export interface ErasureAuditPayload {
  readonly targetEventIds: readonly string[];
  readonly targets: readonly ErasureAuditTarget[];
  readonly actorId: string;
  readonly reason: string;
  readonly erasedAt: string;
}
