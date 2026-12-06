import type { GenericIconName } from '@2026-p4-fe/ui';

import { nextAttemptRisksLife } from '../data-access/challenge-attempt/challenge-attempt.models';
import type { LivesPolicy } from '../data-access/roadmap/roadmap.models';

export type StudentNodeStateKind =
  'viewed' | 'redo' | 'passed' | 'toGrade' | 'pendingReading' | 'read';

export type StudentBadgeTone = 'success' | 'danger' | 'gold' | 'neutral';

export interface StudentNodeBadge {
  readonly kind: StudentNodeStateKind;
  readonly labelKey: string;
  readonly labelParams?: Record<string, string | number>;
  readonly tone: StudentBadgeTone;
  readonly icon: GenericIconName;
}

/** Top of the score scale when the Motor does not say it: the default max score of a challenge. */
export const DEFAULT_MAX_SCORE = 100;

/**
 * Top of the scale a counted score is shown on («80/100», «45/50»), so the card never shows a
 * fixed denominator that does not match the score (front issue #2374: «80/10»).
 */
function maxScoreOf(maxScore: number | null | undefined): number {
  return typeof maxScore === 'number' && maxScore > 0 ? maxScore : DEFAULT_MAX_SCORE;
}

export interface StudentNodeStatusInput {
  /** Node type: 'theory' | 'practical-challenge' | 'theoretical-challenge' | string */
  readonly nodeType: string;
  /** Whether the node is locked/blocked */
  readonly isLocked?: boolean;
  /** For theory: whether read by student */
  readonly isRead?: boolean;
  /** Progress status: 'completed' | 'failed' | 'enabled' | 'locked' */
  readonly progressStatus?: string;
  /** Latest counted attempt returned by challenge engine */
  readonly countedAttempt?: {
    readonly state?: string | null;
    readonly countedScore?: number | null;
    /** Top of the scale the counted score is on (the challenge max score); 100 when absent. */
    readonly maxScore?: number | null;
    readonly verdict?: string | null;
    readonly attemptsLeft?: number | null;
  } | null;
  /** Node lives policy; absent reads as STANDARD. */
  readonly livesPolicy?: LivesPolicy;
  /** Whether student opened/entered the node */
  readonly isVisited?: boolean;
}

/**
 * Resolves the unified student status badge for a roadmap node, used in both
 * the simple web view (Courses) and the 3D world (Roadmap).
 */
export function resolveStudentNodeStatus(input: StudentNodeStatusInput): StudentNodeBadge | null {
  if (input.isLocked) {
    return null;
  }

  if (input.nodeType === 'theory') {
    return input.isRead
      ? {
          kind: 'read',
          labelKey: 'studentNodeStatus.read',
          tone: 'success',
          icon: 'check',
        }
      : {
          kind: 'pendingReading',
          labelKey: 'studentNodeStatus.pendingReading',
          tone: 'neutral',
          icon: 'clock',
        };
  }

  // Challenge nodes (practical, theoretical, boss, milestone)
  const attempt = input.countedAttempt;
  if (attempt) {
    const max = maxScoreOf(attempt.maxScore);
    const isPassed =
      attempt.verdict === 'PASSED' || (attempt.state === 'COUNTED' && attempt.verdict === 'PASSED');
    if (isPassed) {
      return attempt.countedScore != null
        ? {
            kind: 'passed',
            labelKey: 'studentNodeStatus.passedWithGrade',
            labelParams: { score: attempt.countedScore, max },
            tone: 'success',
            icon: 'check',
          }
        : {
            kind: 'passed',
            labelKey: 'studentNodeStatus.passed',
            tone: 'success',
            icon: 'check',
          };
    }

    if (attempt.state === 'RESULTS_HIDDEN') {
      return {
        kind: 'toGrade',
        labelKey: 'studentNodeStatus.resultPending',
        tone: 'gold',
        icon: 'clock',
      };
    }

    const isPending =
      attempt.verdict === 'PENDING' ||
      attempt.state === 'PENDING_CORRECTION' ||
      (attempt.state === 'COUNTED' && attempt.verdict === 'PENDING');
    if (isPending) {
      return {
        kind: 'toGrade',
        labelKey: 'studentNodeStatus.toGrade',
        tone: 'gold',
        icon: 'clock',
      };
    }

    const isFailed =
      attempt.verdict === 'FAILED' || (attempt.state === 'COUNTED' && attempt.verdict === 'FAILED');
    if (isFailed) {
      const score = attempt.countedScore;
      const retries = attempt.attemptsLeft;

      // Last attempt allowed: the next one is still allowed but risks a life.
      if (nextAttemptRisksLife(retries, input.livesPolicy)) {
        return {
          kind: 'redo',
          labelKey:
            score != null
              ? 'studentNodeStatus.redoRiskLifeWithGrade'
              : 'studentNodeStatus.redoRiskLife',
          ...(score != null ? { labelParams: { score, max } } : {}),
          tone: 'danger',
          icon: 'alert',
        };
      }

      if (score != null && retries != null) {
        return {
          kind: 'redo',
          labelKey:
            retries === 1
              ? 'studentNodeStatus.redoWithGradeAndOneRetry'
              : 'studentNodeStatus.redoWithGradeAndRetries',
          labelParams: { score, max, count: retries },
          tone: 'danger',
          icon: 'alert',
        };
      }
      if (score != null) {
        return {
          kind: 'redo',
          labelKey: 'studentNodeStatus.redoWithGrade',
          labelParams: { score, max },
          tone: 'danger',
          icon: 'alert',
        };
      }
      if (retries != null) {
        return {
          kind: 'redo',
          labelKey:
            retries === 1
              ? 'studentNodeStatus.redoWithOneRetry'
              : 'studentNodeStatus.redoWithRetries',
          labelParams: { count: retries },
          tone: 'danger',
          icon: 'alert',
        };
      }
      return {
        kind: 'redo',
        labelKey: 'studentNodeStatus.redo',
        tone: 'danger',
        icon: 'alert',
      };
    }
  }

  // Fallback from Progress (e.g. while attempt is in flight or fails to load)
  if (input.progressStatus === 'completed') {
    return {
      kind: 'passed',
      labelKey: 'studentNodeStatus.passed',
      tone: 'success',
      icon: 'check',
    };
  }

  if (input.progressStatus === 'failed') {
    return {
      kind: 'redo',
      labelKey: 'studentNodeStatus.redo',
      tone: 'danger',
      icon: 'alert',
    };
  }

  // Visited/opened by student but no attempts yet
  if (input.isVisited) {
    return {
      kind: 'viewed',
      labelKey: 'studentNodeStatus.viewed',
      tone: 'neutral',
      icon: 'arrow-right',
    };
  }

  // Available with nothing yet
  return null;
}
