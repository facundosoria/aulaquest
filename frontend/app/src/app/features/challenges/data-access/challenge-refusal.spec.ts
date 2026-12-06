import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { ApiError } from '../../../core/models/problem-details.model';
import {
  ChallengeFormField,
  challengeRefusal,
  refusalMessageKeys,
  refusedValues,
} from './challenge-refusal';

/** A `validation-failed` problem carrying these violations, as the interceptor hands it over. */
function validationFailed(violations: unknown): ApiError {
  const problem = {
    type: 'https://tpi.utn.frc/errors/validation-failed',
    title: 'Validation failed',
    status: 400,
    detail: 'The request is invalid.',
    instance: '/api/engine-challenge/challenges',
    requestId: 'request-1',
    violations,
  };
  return new ApiError(problem, 'validation-failed');
}

const SENT: Record<ChallengeFormField, string> = {
  title: 'Algoritmos',
  description: '',
  type: 'PRACTICAL',
  difficulty: 'MEDIUM',
  retries: '2',
  approvalThreshold: '70',
  dueDate: '2099-12-31T23:59',
};

describe('challengeRefusal', () => {
  it('maps the wire names of the basic fields to the form fields, once each', () => {
    const refusal = challengeRefusal(
      validationFailed([
        { field: 'due_date', message: 'due_date must be in the future' },
        { field: 'approval_threshold', message: 'must be at most 100' },
        { field: 'due_date', message: 'repeated' },
      ]),
    );

    expect(refusal).toEqual({
      fields: ['dueDate', 'approvalThreshold'],
      settings: false,
      settingsFields: [],
      other: false,
    });
  });

  it('tells a refused setting apart from a rule the form cannot point at', () => {
    expect(
      challengeRefusal(
        validationFailed([{ field: 'settings.max_score' }, { field: 'challengeCreateRequest' }]),
      ),
    ).toEqual({ fields: [], settings: true, settingsFields: ['maxScore'], other: true });
  });

  it('names the refused settings fields whatever case the engine writes them in', () => {
    expect(
      challengeRefusal(
        validationFailed([
          { field: 'settings.items_allowed', message: 'requires settings.allowed_item_effects' },
          { field: 'settings.itemsAllowed' },
          { field: 'settings.allowedItemEffects' },
          { field: 'settings' },
        ]),
      ),
    ).toEqual({
      fields: [],
      settings: true,
      settingsFields: ['itemsAllowed', 'allowedItemEffects'],
      other: false,
    });
  });

  it('treats a refusal without usable violations as one the form cannot point at', () => {
    for (const violations of [undefined, 'due_date', [null, { field: 7 }, { message: 'x' }]]) {
      expect(challengeRefusal(validationFailed(violations))).toEqual({
        fields: [],
        settings: false,
        settingsFields: [],
        other: true,
      });
    }
  });

  it('ignores names that only look like settings or object members', () => {
    expect(
      challengeRefusal(validationFailed([{ field: 'settings_extra' }, { field: 'toString' }])),
    ).toEqual({ fields: [], settings: false, settingsFields: [], other: true });
  });

  it('answers null for any other failure', () => {
    const conflict = new ApiError(
      {
        type: 'https://tpi.utn.frc/errors/edit-conflict',
        title: 'Edit conflict',
        status: 409,
        detail: 'The request conflicts with the current resource state.',
        instance: '/api/engine-challenge/challenges/c1',
        requestId: 'request-2',
      },
      'edit-conflict',
    );

    expect(challengeRefusal(conflict)).toBeNull();
    expect(challengeRefusal(new HttpErrorResponse({ status: 400 }))).toBeNull();
    expect(challengeRefusal(undefined)).toBeNull();
  });
});

describe('refusalMessageKeys', () => {
  it('explains marked fields and refused settings, and leaves the rest to the caller', () => {
    expect(
      refusalMessageKeys({ fields: ['title'], settings: true, settingsFields: [], other: false }),
    ).toEqual(['challengeForm.refused.fields', 'challengeForm.refused.settings']);
    expect(
      refusalMessageKeys({ fields: [], settings: false, settingsFields: [], other: true }),
    ).toEqual([]);
    expect(refusalMessageKeys(null)).toEqual([]);
  });
});

describe('refusedValues', () => {
  it('keeps the value each refused field had when it was sent', () => {
    expect(
      refusedValues(
        { fields: ['title', 'dueDate'], settings: false, settingsFields: [], other: false },
        SENT,
      ),
    ).toEqual({ title: 'Algoritmos', dueDate: '2099-12-31T23:59' });
    expect(refusedValues(null, SENT)).toEqual({});
  });
});
