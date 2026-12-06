import { describe, expect, it } from 'vitest';
import { resolveStudentNodeStatus } from './node-student-status';

describe('resolveStudentNodeStatus', () => {
  it('returns null for locked nodes', () => {
    expect(
      resolveStudentNodeStatus({
        nodeType: 'practical-challenge',
        isLocked: true,
      }),
    ).toBeNull();
    expect(
      resolveStudentNodeStatus({
        nodeType: 'theory',
        isLocked: true,
      }),
    ).toBeNull();
  });

  describe('theory nodes', () => {
    it('returns read badge when isRead is true', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'theory',
          isRead: true,
        }),
      ).toEqual({
        kind: 'read',
        labelKey: 'studentNodeStatus.read',
        tone: 'success',
        icon: 'check',
      });
    });

    it('returns pendingReading badge when isRead is false', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'theory',
          isRead: false,
        }),
      ).toEqual({
        kind: 'pendingReading',
        labelKey: 'studentNodeStatus.pendingReading',
        tone: 'neutral',
        icon: 'clock',
      });
    });
  });

  describe('challenge nodes', () => {
    it('returns passed badge with grade when countedScore is present', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          countedAttempt: {
            verdict: 'PASSED',
            countedScore: 8,
          },
        }),
      ).toEqual({
        kind: 'passed',
        labelKey: 'studentNodeStatus.passedWithGrade',
        labelParams: { score: 8, max: 100 },
        tone: 'success',
        icon: 'check',
      });
    });

    it('returns passed badge without grade when countedScore is null', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'theoretical-challenge',
          countedAttempt: {
            state: 'COUNTED',
            verdict: 'PASSED',
            countedScore: null,
          },
        }),
      ).toEqual({
        kind: 'passed',
        labelKey: 'studentNodeStatus.passed',
        tone: 'success',
        icon: 'check',
      });
    });

    it('warns that the next attempt risks a life when one attempt is left', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          countedAttempt: { verdict: 'FAILED', countedScore: null, attemptsLeft: 1 },
        }),
      ).toMatchObject({ kind: 'redo', labelKey: 'studentNodeStatus.redoRiskLife' });
    });

    it('never warns about a life on a recovery node with no retries left', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          livesPolicy: 'RECOVERY',
          countedAttempt: { verdict: 'FAILED', countedScore: null, attemptsLeft: 0 },
        }),
      ).toMatchObject({ labelKey: 'studentNodeStatus.redoWithRetries' });
    });

    it('returns the life-risk redo badge when no retries are left', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          countedAttempt: { verdict: 'FAILED', countedScore: 4, attemptsLeft: 0 },
        }),
      ).toEqual({
        kind: 'redo',
        labelKey: 'studentNodeStatus.redoRiskLifeWithGrade',
        labelParams: { score: 4, max: 100 },
        tone: 'danger',
        icon: 'alert',
      });
    });

    it('returns redo badge with grade and plural retries', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          countedAttempt: {
            verdict: 'FAILED',
            countedScore: 4,
            attemptsLeft: 2,
          },
        }),
      ).toEqual({
        kind: 'redo',
        labelKey: 'studentNodeStatus.redoWithGradeAndRetries',
        labelParams: { score: 4, max: 100, count: 2 },
        tone: 'danger',
        icon: 'alert',
      });
    });

    it('returns redo badge with grade and 1 retry on a recovery node', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          countedAttempt: {
            verdict: 'FAILED',
            countedScore: 5,
            attemptsLeft: 1,
          },
          livesPolicy: 'RECOVERY',
        }),
      ).toEqual({
        kind: 'redo',
        labelKey: 'studentNodeStatus.redoWithGradeAndOneRetry',
        labelParams: { score: 5, max: 100, count: 1 },
        tone: 'danger',
        icon: 'alert',
      });
    });

    it('returns redo badge with grade only when retries is missing', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          countedAttempt: {
            verdict: 'FAILED',
            countedScore: 4,
            attemptsLeft: null,
          },
        }),
      ).toEqual({
        kind: 'redo',
        labelKey: 'studentNodeStatus.redoWithGrade',
        labelParams: { score: 4, max: 100 },
        tone: 'danger',
        icon: 'alert',
      });
    });

    it('returns redo badge with retries only when score is missing', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          countedAttempt: {
            verdict: 'FAILED',
            countedScore: null,
            attemptsLeft: 3,
          },
        }),
      ).toEqual({
        kind: 'redo',
        labelKey: 'studentNodeStatus.redoWithRetries',
        labelParams: { count: 3 },
        tone: 'danger',
        icon: 'alert',
      });
    });

    it('returns redo badge with 1 retry only on a recovery node', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          countedAttempt: {
            verdict: 'FAILED',
            countedScore: null,
            attemptsLeft: 1,
          },
          livesPolicy: 'RECOVERY',
        }),
      ).toEqual({
        kind: 'redo',
        labelKey: 'studentNodeStatus.redoWithOneRetry',
        labelParams: { count: 1 },
        tone: 'danger',
        icon: 'alert',
      });
    });

    it('returns redo badge without details when both score and retries are missing', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          countedAttempt: {
            verdict: 'FAILED',
          },
        }),
      ).toEqual({
        kind: 'redo',
        labelKey: 'studentNodeStatus.redo',
        tone: 'danger',
        icon: 'alert',
      });
    });

    it('returns toGrade badge when verdict is PENDING', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          countedAttempt: {
            verdict: 'PENDING',
          },
        }),
      ).toEqual({
        kind: 'toGrade',
        labelKey: 'studentNodeStatus.toGrade',
        tone: 'gold',
        icon: 'clock',
      });
    });

    it('returns toGrade badge for boss nodes when correction is pending', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'boss',
          countedAttempt: {
            state: 'PENDING_CORRECTION',
            verdict: null,
          },
        }),
      ).toEqual({
        kind: 'toGrade',
        labelKey: 'studentNodeStatus.toGrade',
        tone: 'gold',
        icon: 'clock',
      });
    });

    it('returns resultPending badge when state is RESULTS_HIDDEN (boss or regular challenge)', () => {
      for (const nodeType of ['boss', 'theoretical-challenge', 'practical-challenge']) {
        expect(
          resolveStudentNodeStatus({
            nodeType,
            countedAttempt: {
              state: 'RESULTS_HIDDEN',
              verdict: null,
              countedScore: null,
            },
          }),
        ).toEqual({
          kind: 'toGrade',
          labelKey: 'studentNodeStatus.resultPending',
          tone: 'gold',
          icon: 'clock',
        });
      }
    });

    it('returns toGrade badge when state is PENDING_CORRECTION', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          countedAttempt: {
            state: 'PENDING_CORRECTION',
            verdict: null,
          },
        }),
      ).toEqual({
        kind: 'toGrade',
        labelKey: 'studentNodeStatus.toGrade',
        tone: 'gold',
        icon: 'clock',
      });
    });

    it('falls back to progressStatus completed when countedAttempt is not present', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          progressStatus: 'completed',
        }),
      ).toEqual({
        kind: 'passed',
        labelKey: 'studentNodeStatus.passed',
        tone: 'success',
        icon: 'check',
      });
    });

    it('falls back to progressStatus failed when countedAttempt is not present', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          progressStatus: 'failed',
        }),
      ).toEqual({
        kind: 'redo',
        labelKey: 'studentNodeStatus.redo',
        tone: 'danger',
        icon: 'alert',
      });
    });

    it('returns viewed badge when isVisited is true and there is no attempt', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          isVisited: true,
        }),
      ).toEqual({
        kind: 'viewed',
        labelKey: 'studentNodeStatus.viewed',
        tone: 'neutral',
        icon: 'arrow-right',
      });
    });

    it('returns null when node has no attempts and is not visited', () => {
      expect(
        resolveStudentNodeStatus({
          nodeType: 'practical-challenge',
          progressStatus: 'enabled',
          isVisited: false,
        }),
      ).toBeNull();
    });
  });
});
