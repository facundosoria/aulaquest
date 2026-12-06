import { PRACTICAL_CHALLENGE_API_PATH } from '../../data-access/practical-challenges.service';

/**
 * The teacher reads that help decide what to open and what to ask: the submissions that look like an
 * attempt, where its code came from, how it changed, and the board of a
 * challenge in a course. None of them is a verdict: the backend never sends a fraud score and these models
 * have no field for one. The wire is snake_case; the shared case converter makes it camelCase here.
 */

export const evidenceSimilarityEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${attemptId}/similarity`;

export const evidenceProvenanceEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${attemptId}/evidence/provenance`;

export const courseIntegrityEndpoint = (courseId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/courses/${courseId}/attempts/integrity`;

/** State of the comparison job, as the backend names it. */
export type SimilarityStatus =
  'NOT_REGISTERED' | 'PENDING' | 'CLAIMED' | 'DONE' | 'SKIPPED' | 'FAILED' | (string & {});

/** A stretch of code two submissions share, written so side A is the attempt being read. */
export interface MatchedFragment {
  readonly fileA: string;
  readonly startLineA: number;
  readonly endLineA: number;
  readonly fileB: string;
  readonly startLineB: number;
  readonly endLineB: number;
  /** Bounded text of each side; absent when it could not be read. */
  readonly snippetA?: string | null;
  readonly snippetB?: string | null;
}

/**
 * The attention a similarity asks for, decided by the backend with its calibrated thresholds: NONE when no
 * similar submission was stored, LOW when one was stored below them, MEDIUM worth a look, HIGH to open first.
 */
export type SimilarityLevel = 'NONE' | 'LOW' | 'MEDIUM' | 'HIGH';

export interface SimilarityPair {
  readonly otherAttemptId: string;
  readonly otherStudentId: string | null;
  /** From 0 to 1: the share of the smaller submission's own code found in the other. */
  readonly score: number;
  /** Absent from a backend older than the calibrated levels. */
  readonly level?: SimilarityLevel;
  readonly computedAt: string;
  /** Which attempt of its student the other one is; absent from a backend that does not send it yet. */
  readonly otherAttemptOrdinal?: number | null;
  /** When the other attempt was submitted; absent from a backend that does not send it yet. */
  readonly otherSubmittedAt?: string | null;
  readonly fragments: readonly MatchedFragment[];
}

export interface AttemptSimilarity {
  readonly attemptId: string;
  readonly status: SimilarityStatus;
  readonly algorithmVersion: string;
  readonly pairs: readonly SimilarityPair[];
}

/** Characters attributed by timing; always an estimate. */
export interface CodeProvenance {
  readonly attemptId: string;
  readonly estimated: boolean;
  readonly typedChars: number;
  readonly pastedChars: number;
  readonly aiSimilarChars: number;
  readonly unexplainedChars: number;
  /** Characters an agent edit added that nobody typed or pasted; absent in older responses. */
  readonly agentAppliedChars?: number;
  readonly totalChars: number;
}

export type ProvenanceKey = 'typed' | 'pasted' | 'aiSimilar' | 'unexplained' | 'agentApplied';

export interface ProvenanceShare {
  readonly key: ProvenanceKey;
  readonly chars: number;
  /** Whole percent of the total, 0 when there is nothing to share. */
  readonly percent: number;
}

const PERCENT = 100;

/** The five origins in display order, each with its share of the total. */
export function provenanceShares(provenance: CodeProvenance): readonly ProvenanceShare[] {
  const parts: readonly (readonly [ProvenanceKey, number])[] = [
    ['typed', provenance.typedChars],
    ['pasted', provenance.pastedChars],
    ['aiSimilar', provenance.aiSimilarChars],
    ['unexplained', provenance.unexplainedChars],
    ['agentApplied', provenance.agentAppliedChars ?? 0],
  ];
  const total = parts.reduce((sum, [, chars]) => sum + Math.max(0, chars), 0);
  return parts.map(([key, chars]) => ({
    key,
    chars: Math.max(0, chars),
    percent: total === 0 ? 0 : Math.round((Math.max(0, chars) * PERCENT) / total),
  }));
}

/** A similarity score from 0 to 1 as a whole percent, clamped. */
export function similarityPercent(score: number): number {
  return Math.min(PERCENT, Math.max(0, Math.round(score * PERCENT)));
}

export type IntegrityOrigin = 'ENVIRONMENT' | 'LEGACY' | 'UNKNOWN' | (string & {});

export interface CourseIntegrityRow {
  readonly attemptId: string;
  readonly studentId: string | null;
  readonly submitted: boolean;
  readonly reviewSignalCount: number;
  readonly integritySignalCount: number;
  /** Review signals plus a chain break: what sets the order to open the attempts. */
  readonly priorityCount: number;
  readonly maxSimilarity: number | null;
  /** Attention the highest similarity asks for; absent from a backend older than the calibrated levels. */
  readonly similarityLevel?: SimilarityLevel | null;
  readonly similarityStatus: SimilarityStatus;
  readonly origin: IntegrityOrigin | null;
  /** Which attempt of its student this is; absent from a backend that does not send it yet. */
  readonly attemptOrdinal?: number | null;
  /** When the attempt was submitted; absent from a backend that does not send it yet. */
  readonly submittedAt?: string | null;
  /** How the last correction ended (`COMPLETED`, `NO_COMPILE`, `ERROR`, ...); null without one. */
  readonly correctionStatus?: string | null;
  /** Technical quality 0-100 of the last correction; null without one. */
  readonly quality?: number | null;
  /** The attempt it looks most like; absent from a backend that does not send it yet. */
  readonly mostSimilarAttemptId?: string | null;
  /** The student of the attempt it looks most like. */
  readonly mostSimilarStudentId?: string | null;
}

export interface CourseIntegrity {
  readonly courseId: string;
  readonly challengeId: string;
  readonly generatedAt: string;
  readonly nextCursor: string | null;
  readonly attempts: readonly CourseIntegrityRow[];
}
