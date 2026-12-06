import { describe, expect, it } from 'vitest';

import { PendingCorrection, SuggestionStatus } from './manual-correction.models';
import { correctionProgress, waitingAnswersByStudent } from './correction-progress.rules';

const answer = (
  overrides: Partial<PendingCorrection> & { status?: SuggestionStatus | null } = {},
): PendingCorrection => {
  const { status = 'SUGGESTED', ...rest } = overrides;
  return {
    correctionId: 'c1',
    contentId: 'content-1',
    challengeId: 'challenge-1',
    statement: 'Definí observabilidad',
    instructions: null,
    rubric: null,
    points: 100,
    answer: 'Es entender el sistema',
    gradeScale: 100,
    dueSoon: false,
    studentId: 's1',
    suggestion:
      status === null
        ? null
        : {
            status,
            correct: null,
            suggestedPoints: null,
            reviewReason: null,
            source: null,
            suspectAnswer: null,
            coverage: null,
            matchedTerms: null,
            missingTerms: null,
            needsReview: null,
            correctionPath: null,
            aiOutcome: null,
            score: null,
            justification: null,
          },
    ...rest,
  };
};

describe('waitingAnswersByStudent', () => {
  it('groups the waiting answers of the challenge by student', () => {
    const byStudent = waitingAnswersByStudent(
      [
        answer({ correctionId: 'a', studentId: 's1' }),
        answer({ correctionId: 'b', studentId: 's2' }),
        answer({ correctionId: 'c', studentId: 's1' }),
      ],
      'challenge-1',
    );

    expect(byStudent.get('s1')?.map(item => item.correctionId)).toEqual(['a', 'c']);
    expect(byStudent.get('s2')?.map(item => item.correctionId)).toEqual(['b']);
  });

  it('leaves out graded answers, other challenges and answers without a student', () => {
    const byStudent = waitingAnswersByStudent(
      [
        answer({ correctionId: 'graded', currentScore: 80 }),
        answer({ correctionId: 'other', challengeId: 'challenge-2' }),
        answer({ correctionId: 'anonymous', studentId: null }),
      ],
      'challenge-1',
    );

    expect(byStudent.size).toBe(0);
  });
});

describe('correctionProgress', () => {
  it('is in progress while some answer still waits for its suggestion', () => {
    expect(
      correctionProgress({ status: 'PENDING_MANUAL' }, [
        answer({ status: 'SUGGESTED' }),
        answer({ status: 'REQUESTED' }),
      ]),
    ).toBe('inProgress');
  });

  it('is ready once every answer has a suggestion or goes to the professor without one', () => {
    for (const status of ['SUGGESTED', 'UNAVAILABLE', 'NO_ORIGIN', null] as const) {
      expect(correctionProgress({ status: 'PENDING_MANUAL' }, [answer({ status })])).toBe('ready');
    }
  });

  it('stays ready while a new AI analysis runs: the answer already has its suggestion', () => {
    const reanalyzing = answer({
      status: 'SUGGESTED',
      reanalysis: {
        status: 'REQUESTED',
        count: 1,
        max: 3,
        available: false,
        unavailableReason: 'IN_PROGRESS',
      },
    });

    expect(correctionProgress({ status: 'PENDING_MANUAL' }, [reanalyzing])).toBe('ready');
  });

  it('is in progress while a delivered attempt has no answers in the queue yet', () => {
    expect(correctionProgress({ status: 'SUBMITTED' }, [])).toBe('inProgress');
    expect(correctionProgress({ status: 'EVALUATING' }, [])).toBe('inProgress');
  });

  it('keeps the engine state when a manual attempt has nothing waiting in the queue', () => {
    expect(correctionProgress({ status: 'PENDING_MANUAL' }, [])).toBeNull();
  });

  it('says nothing of attempts that do not wait for a grade', () => {
    expect(correctionProgress(null, [answer()])).toBeNull();
    expect(correctionProgress({ status: 'STARTED' }, [answer()])).toBeNull();
    expect(
      correctionProgress({ status: 'COMPLETED' }, [answer({ status: 'REQUESTED' })]),
    ).toBeNull();
  });
});
