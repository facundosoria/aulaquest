import { describe, expect, it } from 'vitest';

import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { RecalculationOutcome } from './grading-recalculation.models';
import {
  affectedKey,
  classifyRecalculationError,
  outcomeCounts,
  problemKey,
  recalculationProblems,
  skipReasonKey,
  submitBlock,
} from './grading-recalculation.rules';

const apiError = (status: number, code: string, params: Record<string, unknown> = {}): ApiError => {
  const problem: ProblemDetails = {
    type: 'about:blank',
    title: 'title',
    status,
    detail: 'detail',
    instance: '',
    requestId: 'request',
    code,
    params,
  };
  return new ApiError(problem, null);
};

const outcome = (
  attemptId: string,
  status: RecalculationOutcome['status'],
): RecalculationOutcome => ({
  attemptId,
  status,
  skipReason: null,
  baseRevision: 1,
  previousQuality: 60,
  newQuality: 60,
  resolution: null,
  resolvedBy: null,
  resolvedAt: null,
});

describe('grading recalculation rules', () => {
  it('gives every known problem code its own sentence and any other code the generic one', () => {
    expect(problemKey('NEW_ITEM')).toBe('challengeVariants.recalculation.problems.NEW_ITEM');
    expect(problemKey('MINIMUM_OR_THRESHOLD_CHANGED')).toBe(
      'challengeVariants.recalculation.problems.MINIMUM_OR_THRESHOLD_CHANGED',
    );
    expect(problemKey('SOMETHING_NEW')).toBe('challengeVariants.recalculation.problems.unknown');
  });

  it('gives each skip reason its sentence, and a null or unknown one the generic sentence', () => {
    expect(skipReasonKey('NO_ORIGINAL_RUN')).toBe(
      'challengeVariants.recalculation.skip.NO_ORIGINAL_RUN',
    );
    expect(skipReasonKey('BASE_NOT_ANNOUNCED')).toBe(
      'challengeVariants.recalculation.skip.BASE_NOT_ANNOUNCED',
    );
    expect(skipReasonKey(null)).toBe('challengeVariants.recalculation.skip.unknown');
    expect(skipReasonKey('LATER')).toBe('challengeVariants.recalculation.skip.unknown');
  });

  it('reads the refusal problems and treats an empty item id as the whole plan', () => {
    const problems = recalculationProblems(
      apiError(422, 'PRACTICAL_GRADING_RECALCULATION_REJECTED', {
        problems: [
          { itemId: 'item-2', code: 'NEW_ITEM', message: 'requires re-evaluation' },
          { itemId: '', code: 'LLM_VERSION_CHANGED', message: 'llm' },
          'not an object',
        ],
      }),
    );

    expect(problems).toEqual([
      { itemId: 'item-2', code: 'NEW_ITEM', message: 'requires re-evaluation' },
      { itemId: null, code: 'LLM_VERSION_CHANGED', message: 'llm' },
    ]);
  });

  it('returns no problems for an error without a problems list or a non-ApiError', () => {
    expect(
      recalculationProblems(apiError(422, 'PRACTICAL_GRADING_RECALCULATION_REJECTED')),
    ).toEqual([]);
    expect(recalculationProblems(new Error('network'))).toEqual([]);
  });

  it('classifies the refusal, the stale decision, the access and the missing row', () => {
    expect(
      classifyRecalculationError(
        apiError(422, 'PRACTICAL_GRADING_RECALCULATION_REJECTED', { problems: [] }),
      ),
    ).toBe('rejected');
    expect(
      classifyRecalculationError(apiError(409, 'PRACTICAL_GRADING_RECALCULATION_CONFLICT')),
    ).toBe('stale');
    expect(
      classifyRecalculationError(apiError(409, 'PRACTICAL_GRADING_RECALCULATION_ITEM_STALE')),
    ).toBe('stale');
    expect(classifyRecalculationError(apiError(403, 'PRACTICAL_CHALLENGE_EDIT_FORBIDDEN'))).toBe(
      'forbidden',
    );
    expect(classifyRecalculationError(apiError(404, 'PRACTICAL_CHALLENGE_NOT_FOUND'))).toBe(
      'not-found',
    );
    expect(classifyRecalculationError(apiError(503, 'SERVICE_UNAVAILABLE'))).toBe('server');
  });

  it('does not call a 409 without the recalculation conflict code stale', () => {
    expect(classifyRecalculationError(apiError(409, 'OTHER'))).toBe('unknown');
    expect(classifyRecalculationError(new Error('x'))).toBe('unknown');
  });

  it('blocks the confirmation in the order the teacher reads the page', () => {
    const ready = { compatible: true, affectedCount: 5 };
    expect(submitBlock({ hasActivePlan: true, preview: ready, reason: 'x', busy: true })).toBe(
      'busy',
    );
    expect(submitBlock({ hasActivePlan: false, preview: ready, reason: 'x', busy: false })).toBe(
      'no-active-plan',
    );
    expect(
      submitBlock({
        hasActivePlan: true,
        preview: { compatible: false, affectedCount: 2 },
        reason: 'x',
        busy: false,
      }),
    ).toBe('incompatible');
    expect(
      submitBlock({
        hasActivePlan: true,
        preview: { compatible: true, affectedCount: 0 },
        reason: 'x',
        busy: false,
      }),
    ).toBe('nothing-affected');
    expect(submitBlock({ hasActivePlan: true, preview: ready, reason: '   ', busy: false })).toBe(
      'empty-reason',
    );
    expect(submitBlock({ hasActivePlan: true, preview: ready, reason: 'Style', busy: false })).toBe(
      null,
    );
  });

  it('counts the outcomes by status, with a resolved conflict counted as resolved', () => {
    const counts = outcomeCounts([
      outcome('a', 'APPLIED'),
      outcome('b', 'UNCHANGED'),
      outcome('c', 'CONFLICT'),
      outcome('d', 'RESOLVED'),
      outcome('e', 'SKIPPED'),
    ]);

    expect(counts).toEqual({ APPLIED: 1, UNCHANGED: 1, CONFLICT: 1, SKIPPED: 1, RESOLVED: 1 });
  });

  it('chooses the affected-count sentence for zero, one and many attempts', () => {
    expect(affectedKey(0)).toBe('none');
    expect(affectedKey(1)).toBe('one');
    expect(affectedKey(5)).toBe('many');
  });
});
