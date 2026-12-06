import type { EvidenceGap, TimelineItem } from '../evidence-panel.models';

/** The lanes and filter chips of the process explorer: what a moment is about. */
export const EVIDENCE_MOMENT_CATEGORIES = ['ai', 'files', 'terminal', 'focus', 'session'] as const;
export type EvidenceMomentCategory = (typeof EVIDENCE_MOMENT_CATEGORIES)[number];

/** A category filter value: one category, or every moment. */
export type EvidenceMomentCategoryFilter = EvidenceMomentCategory | 'all';

/**
 * What one moment stands for. A moment is one thing that happened, as a teacher would tell it, built
 * from one or more recorded events; nothing is removed from the evidence.
 */
export type EvidenceMomentKind =
  /** A request to the agent or the tutor, with what the turn did. Category `ai`. */
  | 'turn'
  /** Any other AI event that belongs to no turn (a rejection, a policy denial, a setting). Category `ai`. */
  | 'aiEvent'
  /** The reads one after the other of one agent turn. Category `ai`. Technical. */
  | 'agentReads'
  /** One edit the agent proposed, with its resolution, application and file change. Category `files`. */
  | 'agentEdit'
  /** A file change that no agent edit explains. Category `files`. */
  | 'fileChange'
  /** A paste, a copy or an insertion in the editor. Category `files`. */
  | 'editorInput'
  /** The starter files loaded when the session opened, as one moment. Category `files`. Technical. */
  | 'starterLoad'
  /** A stored copy of a file. Category `files`. Technical. */
  | 'fileSnapshot'
  /** A terminal command with its run and its output, whoever launched it. Category `terminal`. */
  | 'command'
  /** A preview, DevTools or console event. Category `terminal`. */
  | 'preview'
  /** The app lost the focus and got it back: one moment with its duration. Category `focus`. */
  | 'focusAway'
  /** A focus event that pairs with no other. Category `focus`. Technical. */
  | 'focusEvent'
  /** A push of code; the delivery when it is the submitted one. Category `session`. */
  | 'push'
  /** A stretch without signals from the device, from the summary gaps. Category `session`. */
  | 'gap'
  /** The heartbeats of one session, as one moment. Category `session`. Technical. */
  | 'heartbeats'
  /** Session, consent, environment, connection, capture and any other event. Category `session`. */
  | 'session';

/** Who did what the moment tells. */
export type EvidenceMomentActor = 'student' | 'agent' | 'server' | 'system';

/** Facts of a moment read from the timeline previews only: no payload is needed to fill them. */
export interface EvidenceMomentFacts {
  readonly addedLines: number | null;
  readonly removedLines: number | null;
  /** How long it lasted, when two recorded instants bound it. */
  readonly durationMs: number | null;
  /** `CREATE`, `MODIFY`, `DELETE`, `RENAME` of a file change, as recorded. */
  readonly operation: string | null;
  /** `ACCEPTED`, `REJECTED`, `MODIFIED` of an agent edit, as recorded. */
  readonly resolution: string | null;
  /** `STUDENT` or `AGENT` for a command or a run, as recorded. */
  readonly launchedBy: string | null;
  /** `BUILD`, `TEST`, `RUN` of a run, as recorded. */
  readonly runKind: string | null;
  /** Whether a run that started also reported its end. */
  readonly finished: boolean | null;
  /** How many events of the same kind the moment gathers (starter files, reads, heartbeats). */
  readonly count: number | null;
  /** Turn only: answers of the model, tool calls, edits and commands counted over its events. */
  readonly steps: number | null;
  readonly toolCalls: number | null;
  readonly edits: number | null;
  readonly commands: number | null;
  readonly reads: number | null;
  /** Turn only: how it ended (`end`, `error`, `cap`, `cancelled`), from the AI usage read. */
  readonly turnReason: string | null;
}

/** One row of the explorer and one mark of its lanes. */
export interface EvidenceMoment {
  /** Stable across rebuilds: the primary event id, or `gap:<index>` / `heartbeats:<sessionId>`. */
  readonly id: string;
  readonly kind: EvidenceMomentKind;
  readonly category: EvidenceMomentCategory;
  readonly actor: EvidenceMomentActor;
  readonly startMs: number;
  /** Equal to `startMs` for an instant. */
  readonly endMs: number;
  /** The event whose detail opens for the moment; null only for a gap. */
  readonly primary: TimelineItem | null;
  /** Every event the moment stands for, in time order, the primary included. */
  readonly events: readonly TimelineItem[];
  readonly gap: EvidenceGap | null;
  /** Capture bookkeeping the list hides until "technical events" is on. */
  readonly technical: boolean;
  /** The file path, the command, or the question of the turn, exactly as recorded; null without one. */
  readonly subject: string | null;
  /** Codes of every flag that cites one of its events. */
  readonly flagCodes: readonly string[];
  /** Only the codes whose category sets review priority (review signals and integrity). */
  readonly reviewFlagCodes: readonly string[];
  readonly turnId: string | null;
  /** 1 for the first turn of the attempt, in time order; null outside a turn. */
  readonly turnNumber: number | null;
  /** Whether the list shows it under the row of its turn. */
  readonly child: boolean;
  readonly facts: EvidenceMomentFacts;
  /** The phase the moment is listed in. */
  readonly phaseId: string;
}

/** How a stretch of the attempt is named. */
export type EvidencePhaseKind = 'start' | 'beforeAi' | 'turn' | 'afterAi' | 'work' | 'delivery';

/** A stretch of the attempt the list groups its moments by. */
export interface EvidencePhase {
  readonly id: string;
  readonly kind: EvidencePhaseKind;
  /** Set for a `turn` phase. */
  readonly turnNumber: number | null;
  readonly startMs: number;
  readonly endMs: number;
}

/** The figures of the reading strip; a null figure is not shown. */
export interface EvidenceProcessStats {
  /** Time inside the sessions, summed; an open session counts until `nowMs`. */
  readonly sessionMs: number;
  readonly sessionCount: number;
  readonly sessionOngoing: boolean;
  readonly firstStartMs: number | null;
  readonly lastEndMs: number | null;
  /** Time the app was not in the foreground, and how many times it left. */
  readonly awayMs: number;
  readonly awayCount: number;
  /** Requests to the AI (turns, or requests without a turn). */
  readonly aiRequests: number;
  readonly aiSteps: number | null;
  /** Turns that ended with `error`. */
  readonly aiFailedTurns: number;
  /** Lines of the submitted push; null when the attempt has no submitted push. */
  readonly submittedAddedLines: number | null;
  readonly submittedRemovedLines: number | null;
  /** Agent edits the student accepted. */
  readonly acceptedAgentEdits: number;
  /** Lines of the final code written by the student, from the AI usage read; null without it. */
  readonly humanLines: number | null;
  readonly runs: number;
  readonly runsByAgent: number;
  readonly buildRuns: number;
  readonly testRuns: number;
  readonly serverRuns: number;
}

/** The filters of the explorer; they only choose what the list and the lanes show. */
export interface EvidenceMomentFilters {
  readonly category: EvidenceMomentCategoryFilter;
  /** Lower-cased search text; empty for none. */
  readonly query: string;
  readonly showTechnical: boolean;
  readonly signalsOnly: boolean;
}

/** How many moments each chip would show with the other filters applied. */
export type EvidenceMomentCounts = Readonly<Record<EvidenceMomentCategoryFilter, number>>;

/** Everything the explorer derives from the evidence, in one read. */
export interface EvidenceProcessModel {
  readonly moments: readonly EvidenceMoment[];
  readonly phases: readonly EvidencePhase[];
  readonly stats: EvidenceProcessStats;
}
