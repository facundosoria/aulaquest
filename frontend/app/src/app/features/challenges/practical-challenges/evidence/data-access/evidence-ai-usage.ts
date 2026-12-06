import { PRACTICAL_CHALLENGE_API_PATH } from '../../data-access/practical-challenges.service';

/**
 * The teacher reads of the AI activity of an attempt (contract 09). The wire is snake_case; the
 * shared case converter makes it camelCase here. Every field may be null or empty when the attempt
 * has no AI activity, and a value this client does not know is shown verbatim, never dropped.
 */

/** Phase 2: the AI usage of one attempt. */
export const evidenceAiUsageEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${attemptId}/evidence/ai-usage`;

/** Phase 3: the reconstruction of one agent turn. */
export const evidenceAiTurnEndpoint = (attemptId: string, turnId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${attemptId}/evidence/ai-turns/${turnId}`;

/** The usage profile of one attempt: patterns, feedback and grouped indicators (`aiu-v1`). */
export const evidenceAiUsageProfileEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${attemptId}/evidence/ai-usage/profile`;

/** The four AI policies, lowest first; the attempt freezes one of them. */
export const AI_POLICIES = ['NONE', 'SOCRATIC_TUTOR', 'ASSISTED', 'AGENT'] as const;
export type KnownAiPolicy = (typeof AI_POLICIES)[number];

/** The policy of an attempt: one of the four, or a future value that is shown verbatim. */
export type AiPolicy = KnownAiPolicy | (string & {});

/** Whether the attempt is practice or an assessment (contract 05); anything else reads verbatim. */
export type AttemptMode = 'PRACTICE' | 'ASSESSMENT' | (string & {});

/** Messages the student sent, by assistant profile. */
export interface AiMessagesByProfile {
  readonly tutor?: number | null;
  readonly ask?: number | null;
  readonly agent?: number | null;
}

/** What followed the requests to the AI: an edit, a run, or nothing. */
export interface AiInterleaving {
  readonly requestsFollowedByEdit?: number | null;
  readonly requestsFollowedByRun?: number | null;
  readonly requestsWithoutActivity?: number | null;
}

/** Lines of the final code by how they appeared. */
export interface CodeOriginBreakdown {
  readonly humanLines?: number | null;
  readonly agentAppliedLines?: number | null;
  readonly agentAppliedThenEditedLines?: number | null;
  readonly aiPastedLines?: number | null;
  readonly unknownLines?: number | null;
}

/** Who started a turn; a value this client does not know is shown verbatim. */
export type AiTurnInitiator = 'STUDENT' | 'AGENT' | (string & {});

/** A turn of the agent, as the usage read lists it. */
export interface AiTurnSummary {
  readonly turnId: string;
  readonly startedAt?: string | null;
  readonly steps?: number | null;
  readonly reason?: string | null;
  /** The first 120 characters of the student's question, to tell the turns apart. */
  readonly questionPreview?: string | null;
  /** Who started the turn: the student, or the agent continuing on its own. */
  readonly initiator?: AiTurnInitiator | null;
}

/**
 * What the attempt used of the turn budget the teacher set. A `turnsMax` of `null` means unlimited
 * turns; steps are only a metric and have no maximum. The whole object is absent when the attempt
 * has no budget.
 */
export interface AiBudget {
  readonly turnsUsed: number;
  readonly turnsMax: number | null;
  readonly stepsUsed: number;
}

/** `GET .../evidence/ai-usage` (contract 09). */
export interface AiUsage {
  readonly attemptId?: string;
  readonly aiPolicy?: AiPolicy | null;
  readonly attemptMode?: AttemptMode | null;
  readonly messagesByProfile?: AiMessagesByProfile | null;
  readonly steps?: number | null;
  readonly promptTokens?: number | null;
  readonly completionTokens?: number | null;
  readonly asksSolutionRatio?: number | null;
  readonly interleaving?: AiInterleaving | null;
  readonly reAsks?: number | null;
  readonly policyDenials?: number | null;
  readonly codeOriginBreakdown?: CodeOriginBreakdown | null;
  readonly finalCodeAiSimilarity?: number | null;
  readonly turns?: readonly AiTurnSummary[] | null;
  /** Turns used against the budget, and steps as a metric of the challenge; absent without a budget. */
  readonly aiBudget?: AiBudget | null;
}

/** Classification of the lines an agent edit left in the code (contract 09). */
export const AI_EDIT_CLASSIFICATIONS = [
  'AGENT_APPLIED',
  'AGENT_APPLIED_THEN_EDITED',
  'DISCARDED',
  'HUMAN',
  'UNKNOWN',
] as const;
export type KnownAiEditClassification = (typeof AI_EDIT_CLASSIFICATIONS)[number];
export type AiEditClassification = KnownAiEditClassification | (string & {});

/** One tool call of an agent step. */
export interface AiToolCall {
  readonly toolCallId?: string;
  readonly toolName?: string | null;
  readonly path?: string | null;
  readonly allowed?: boolean | null;
  readonly linesAdded?: number | null;
  readonly linesRemoved?: number | null;
  readonly classification?: AiEditClassification | null;
  /**
   * What the student did with the proposed edit, when the client reports it:
   * `ACCEPTED`, `REJECTED` or `MODIFIED`. Shown only when the read carries it.
   */
  readonly studentDecision?: string | null;
  /** READ, LIST, EDIT, COMMAND or OTHER; absent on the turns recorded before the typed tools. */
  readonly kind?: string | null;
  /** The command a COMMAND tool ran. */
  readonly command?: string | null;
  /** What became of the edit: ACCEPTED, REJECTED or MODIFIED. Wins over `studentDecision`. */
  readonly resolution?: string | null;
  /** The `PTY_COMMAND` event that carries the command and its output. */
  readonly outputEventId?: string | null;
}

/** One step of an agent turn. */
export interface AiTurnStep {
  readonly stepId: string;
  readonly at?: string | null;
  readonly intentLabel?: string | null;
  readonly toolCalls?: readonly AiToolCall[] | null;
  /** What the agent said in this step, when it said something. */
  readonly text?: string | null;
  readonly guardAction?: string | null;
  readonly latencyMs?: number | null;
}

/** The file the student had open when asking, and how many neighbours went with it. */
export interface AiTurnEditorContext {
  readonly activePath?: string | null;
  readonly line?: number | null;
  readonly neighbourFiles?: readonly string[] | null;
}

/** `GET .../evidence/ai-turns/{turnId}` (contract 09). */
export interface AiTurn {
  readonly turnId: string;
  readonly startedAt?: string | null;
  readonly finishedAt?: string | null;
  readonly reason?: string | null;
  readonly promptTokens?: number | null;
  readonly completionTokens?: number | null;
  readonly steps?: readonly AiTurnStep[] | null;
  /** The student's question, without the editor block. */
  readonly question?: string | null;
  readonly initiator?: AiTurnInitiator | null;
  /** One intent: the LLM's label wins over the local classifier's. */
  readonly intent?: string | null;
  readonly editorContext?: AiTurnEditorContext | null;
  /** The final text the student saw. */
  readonly answer?: string | null;
  readonly guardAction?: string | null;
  readonly model?: string | null;
  readonly durationMs?: number | null;
}

/** The five ways a line of the final code appeared, in display order. */
export const CODE_ORIGIN_KEYS = [
  'human',
  'agentApplied',
  'agentAppliedThenEdited',
  'aiPasted',
  'unknown',
] as const;
export type CodeOriginKey = (typeof CODE_ORIGIN_KEYS)[number];

/** Share of the final code that one origin holds. */
export interface CodeOriginShare {
  readonly key: CodeOriginKey;
  readonly lines: number;
  readonly percent: number;
}

const PERCENT = 100;

const count = (value: number | null | undefined): number =>
  typeof value === 'number' && Number.isFinite(value) ? Math.max(0, value) : 0;

/**
 * The five origins with their lines and share of the total. Every share is 0 when there are no
 * lines, so an attempt without code never divides by zero.
 */
export function codeOriginShares(
  breakdown: CodeOriginBreakdown | null | undefined,
): readonly CodeOriginShare[] {
  const lines: Readonly<Record<CodeOriginKey, number>> = {
    human: count(breakdown?.humanLines),
    agentApplied: count(breakdown?.agentAppliedLines),
    agentAppliedThenEdited: count(breakdown?.agentAppliedThenEditedLines),
    aiPasted: count(breakdown?.aiPastedLines),
    unknown: count(breakdown?.unknownLines),
  };
  const total = CODE_ORIGIN_KEYS.reduce((sum, key) => sum + lines[key], 0);
  return CODE_ORIGIN_KEYS.map(key => ({
    key,
    lines: lines[key],
    percent: total === 0 ? 0 : Math.round((lines[key] * PERCENT) / total),
  }));
}

/** Whether the attempt has any AI activity worth listing. */
export function hasAiActivity(usage: AiUsage | null | undefined): boolean {
  if (!usage) return false;
  const profiles = usage.messagesByProfile;
  return (
    count(profiles?.tutor) + count(profiles?.ask) + count(profiles?.agent) > 0 ||
    count(usage.steps) > 0 ||
    (usage.turns?.length ?? 0) > 0 ||
    codeOriginShares(usage.codeOriginBreakdown).some(share => share.lines > 0)
  );
}

/** A ratio from 0 to 1 as a whole percent, clamped; `null` when the backend sent none. */
export function ratioPercent(ratio: number | null | undefined): number | null {
  if (typeof ratio !== 'number' || !Number.isFinite(ratio)) return null;
  return Math.min(PERCENT, Math.max(0, Math.round(ratio * PERCENT)));
}
