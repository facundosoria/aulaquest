import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { ReviewCase } from './bundle-review';
import {
  addTurn,
  adjustWeights,
  CaseDraft,
  caseFromItem,
  casePayload,
  criteriaFromRubric,
  criteriaPayload,
  criteriaShares,
  criteriaTotal,
  CriterionDraft,
  levelOfScore,
  moveTurn,
  pointsAway,
  removeTurn,
  REVIEW_LIMITS,
  saveFailure,
  serverFieldErrors,
  validateCase,
  validateCriteria,
  weightsWereAdjusted,
} from './review-edit';

function criterion(overrides: Partial<CriterionDraft> = {}): CriterionDraft {
  return {
    key: 'autonomia',
    name: 'Autonomía',
    description: 'Resuelve solo',
    weight: 50,
    levels: {
      low: { behavior: 'Pide todo', example: 'Dame el código', score: 25 },
      medium: { behavior: 'Intenta', example: 'Probé esto', score: 60 },
      high: { behavior: 'Resuelve', example: 'Lo resolví', score: 90 },
    },
    ...overrides,
  };
}

const TWO: CriterionDraft[] = [criterion(), criterion({ key: 'claridad', name: 'Claridad' })];

describe('review criteria', () => {
  it('reads the rubric into drafts, with empty text for what it lacks', () => {
    const drafts = criteriaFromRubric([
      {
        key: 'a',
        label: 'A',
        criterion: null,
        weight: 100,
        anchors: { low: { behavior: 'x', example: null, reference_score: 10 } },
      },
    ]);
    expect(drafts[0].name).toBe('A');
    expect(drafts[0].description).toBe('');
    expect(drafts[0].levels.low).toEqual({ behavior: 'x', example: '', score: 10 });
    expect(drafts[0].levels.high).toEqual({ behavior: '', example: '', score: null });
  });

  it('accepts criteria that add up to 100', () => {
    expect(validateCriteria(TWO)).toEqual({});
    expect(criteriaTotal(TWO)).toEqual({ total: 100, missing: 0 });
  });

  it('does not ask for weights that add up to 100: the server adjusts them when saved', () => {
    const errors = validateCriteria([
      criterion({ weight: 50 }),
      criterion({ key: 'b', weight: 30 }),
    ]);
    expect(errors).toEqual({});
    expect(criteriaTotal([criterion({ weight: 50 }), criterion({ weight: 30 })]).missing).toBe(20);
  });

  it('shows how much each criterion counts in percent, as the copilot does', () => {
    expect(
      criteriaShares([criterion({ weight: 60 }), criterion({ key: 'b', weight: 40 })]),
    ).toEqual([60, 40]);
    expect(
      criteriaShares([
        criterion({ weight: 1 }),
        criterion({ key: 'b', weight: 1 }),
        criterion({ key: 'c', weight: 2 }),
      ]),
    ).toEqual([25, 25, 50]);
    expect(criteriaShares([criterion({ weight: null })])).toEqual([null]);
  });

  it('knows when the server adjusted the weights from the warnings of a save', () => {
    expect(weightsWereAdjusted([{ code: 'WEIGHTS_NORMALIZED' }])).toBe(true);
    expect(weightsWereAdjusted([{ code: 'OTHER' }])).toBe(false);
    expect(weightsWereAdjusted(undefined)).toBe(false);
  });

  it('adjusts the weights to whole numbers that add up to 100', () => {
    const adjusted = adjustWeights([
      criterion({ weight: 30 }),
      criterion({ key: 'b', weight: 30 }),
    ]);
    expect(adjusted.map(item => item.weight)).toEqual([50, 50]);
  });

  it('rejects empty and too long texts with the limits of the file', () => {
    const errors = validateCriteria([
      criterion({
        weight: 100,
        name: '  ',
        description: 'x'.repeat(REVIEW_LIMITS.description + 1),
        levels: {
          ...criterion().levels,
          low: { behavior: 'y'.repeat(REVIEW_LIMITS.levelText + 1), example: '', score: 25 },
        },
      }),
    ]);
    expect(errors['/dimensions/0/name']?.key).toContain('required');
    expect(errors['/dimensions/0/description']?.key).toContain('tooLong');
    expect(errors['/dimensions/0/description']?.params).toEqual({ max: 1000 });
    expect(errors['/dimensions/0/levels/low/behavior']?.key).toContain('tooLong');
    expect(errors['/dimensions/0/levels/low/example']?.key).toContain('required');
  });

  it('validates the weight of each criterion: above 0 and 2 decimals, with no cap at 100', () => {
    const at = (weight: number | null): string =>
      validateCriteria([criterion({ weight })])['/dimensions/0/weight']?.key ?? '';
    expect(at(null)).toContain('required');
    expect(at(0)).toContain('weightRange');
    expect(at(-5)).toContain('weightRange');
    expect(at(150)).toBe('');
    expect(at(33.333)).toContain('weightDecimals');
    expect(at(100)).toBe('');
  });

  it('asks for whole scores of 0 to 100 in the levels, ordered low < medium < high', () => {
    const levels = {
      low: { behavior: 'a', example: 'b', score: 70 },
      medium: { behavior: 'a', example: 'b', score: 60 },
      high: { behavior: 'a', example: 'b', score: 101 },
    };
    const errors = validateCriteria([criterion({ weight: 100, levels })]);
    expect(errors['/dimensions/0/levels/high/reference_score']?.key).toContain('score');
    const ordered = validateCriteria([
      criterion({ weight: 100, levels: { ...levels, high: { ...levels.high, score: 100 } } }),
    ]);
    expect(ordered['/dimensions/0/levels']?.key).toContain('levelsOrder');
  });

  it('builds the body of the save with trimmed texts', () => {
    const body = criteriaPayload([criterion({ name: ' Autonomía ' })]) as {
      key: string;
      name: string;
      levels: { low: { reference_score: number } };
    }[];
    expect(body[0].name).toBe('Autonomía');
    expect(body[0].levels.low.reference_score).toBe(25);
  });
});

const CASE = {
  id: 'c1',
  order: 0,
  transcript: [
    { role: 'TUTOR', content: 'Pensemos', position: 1 },
    { role: 'STUDENT', content: 'Hola', position: 0 },
  ],
  reference_scores: { autonomia: 20, claridad: 55 },
  score_justifications: { autonomia: 'No intentó' },
} as unknown as ReviewCase;
const KEYS = ['autonomia', 'claridad'];

describe('review case', () => {
  it('reads the case in the order of its turns, with a score and a reason per criterion', () => {
    const draft = caseFromItem(CASE, KEYS);
    expect(draft.turns.map(turn => turn.content)).toEqual(['Hola', 'Pensemos']);
    expect(draft.turns.map(turn => turn.role)).toEqual(['STUDENT', 'TUTOR']);
    expect(draft.scores).toEqual({ autonomia: 20, claridad: 55 });
    expect(draft.reasons).toEqual({ autonomia: 'No intentó', claridad: '' });
    expect(validateCase(draft, KEYS)).toEqual({});
  });

  it('adds a turn of the role that answers the last one, up to the maximum', () => {
    let draft = caseFromItem(CASE, KEYS);
    draft = addTurn(draft);
    expect(draft.turns.at(-1)).toMatchObject({ role: 'STUDENT', content: '' });
    while (draft.turns.length < REVIEW_LIMITS.maxTurns) draft = addTurn(draft);
    expect(addTurn(draft).turns).toHaveLength(REVIEW_LIMITS.maxTurns);
  });

  it('removes turns but never goes under the minimum', () => {
    let draft = addTurn(caseFromItem(CASE, KEYS));
    draft = removeTurn(draft, draft.turns[0].id);
    expect(draft.turns).toHaveLength(2);
    expect(removeTurn(draft, draft.turns[0].id).turns).toHaveLength(2);
  });

  it('moves a turn up or down, and not past the ends', () => {
    const draft = addTurn(caseFromItem(CASE, KEYS));
    const [a, b, c] = draft.turns.map(turn => turn.id);
    expect(moveTurn(draft, c, -1).turns.map(turn => turn.id)).toEqual([a, c, b]);
    expect(moveTurn(draft, a, 1).turns.map(turn => turn.id)).toEqual([b, a, c]);
    expect(moveTurn(draft, a, -1)).toBe(draft);
    expect(moveTurn(draft, c, 1)).toBe(draft);
  });

  it('marks an empty turn, a missing role, a bad score and a long justification at their field', () => {
    const draft: CaseDraft = {
      turns: [
        { id: 0, role: 'STUDENT', content: '' },
        { id: 1, role: 'STUDENT', content: 'x'.repeat(REVIEW_LIMITS.turnText + 1) },
      ],
      scores: { autonomia: 101, claridad: null },
      reasons: { autonomia: 'z'.repeat(REVIEW_LIMITS.justification + 1) },
    };
    const errors = validateCase(draft, KEYS);
    expect(errors['/transcript']?.key).toContain('roles');
    expect(errors['/transcript/0/content']?.key).toContain('required');
    expect(errors['/transcript/1/content']?.key).toContain('tooLong');
    expect(errors['/reference_scores/autonomia']?.key).toContain('score');
    expect(errors['/reference_scores/claridad']?.key).toContain('score');
    expect(errors['/score_justifications/autonomia']?.key).toContain('tooLong');
  });

  it('asks for 2 to 12 turns', () => {
    const base = caseFromItem(CASE, KEYS);
    const one = { ...base, turns: base.turns.slice(0, 1) };
    expect(validateCase(one, KEYS)['/transcript']?.key).toContain('turnCount');
  });

  it('builds the body of the save', () => {
    const body = casePayload(caseFromItem(CASE, KEYS), KEYS) as {
      transcript: { role: string; content: string }[];
      reference_scores: Record<string, number>;
      score_justifications: Record<string, string>;
    };
    expect(body.transcript[0]).toEqual({ role: 'STUDENT', content: 'Hola' });
    expect(body.reference_scores).toEqual({ autonomia: 20, claridad: 55 });
    expect(body.score_justifications['claridad']).toBe('');
  });
});

describe('score reading', () => {
  const anchors = { low: 25, medium: 60, high: 90 };

  it('names the level whose anchor is nearest, the lower one on a tie', () => {
    expect(levelOfScore(20, anchors)).toBe('low');
    expect(levelOfScore(70, anchors)).toBe('medium');
    expect(levelOfScore(80, anchors)).toBe('high');
    expect(levelOfScore(42.5, anchors)).toBeNull();
    expect(levelOfScore(75, anchors)).toBe('medium');
  });

  it('says nothing for an invalid score or a criterion without anchors', () => {
    expect(levelOfScore(null, anchors)).toBeNull();
    expect(levelOfScore(101, anchors)).toBeNull();
    expect(levelOfScore(50, {})).toBeNull();
  });

  it('measures the points away from another score only when both are valid', () => {
    expect(pointsAway(60, 45)).toBe(15);
    expect(pointsAway(40, 45)).toBe(-5);
    expect(pointsAway(null, 45)).toBeNull();
    expect(pointsAway(60, undefined)).toBeNull();
  });
});

describe('server answers', () => {
  const problem = (status: number, body: Record<string, unknown>) =>
    new HttpErrorResponse({ status, error: body });

  it('turns the errors by field of a 422 into messages of the form', () => {
    const errors = serverFieldErrors(
      problem(422, {
        errors: [
          { field: '/dimensions/1/description', code: 'TOO_LONG' },
          { field: '/dimensions', code: 'WEIGHTS_SUM_INVALID' },
          { field: '/transcript', code: 'SOMETHING_NEW' },
        ],
      }),
    );
    expect(errors['/dimensions/1/description']?.key).toContain('serverTooLong');
    expect(errors['/dimensions']?.key).toContain('weightTotalServer');
    expect(errors['/transcript']?.key).toContain('serverInvalid');
  });

  it('has no field errors for any other answer', () => {
    expect(serverFieldErrors(problem(500, {}))).toEqual({});
    expect(serverFieldErrors(new Error('x'))).toEqual({});
  });

  it('tells a stale revision from a calibrated draft, and the rest', () => {
    expect(saveFailure(problem(409, { code: 'CALIBRATION_DRAFT_REVISION_CONFLICT' }))).toBe(
      'stale',
    );
    expect(saveFailure(problem(409, { code: 'LLM_CALIBRATION_DRAFT_NOT_EDITABLE' }))).toBe(
      'calibrated',
    );
    expect(saveFailure(problem(409, { code: 'LLM_RESOURCE_NOT_DRAFT' }))).toBe('calibrated');
    expect(saveFailure(problem(422, {}))).toBe('invalid');
    expect(saveFailure(problem(403, {}))).toBe('forbidden');
    expect(saveFailure(problem(503, {}))).toBe('failed');
  });
});
