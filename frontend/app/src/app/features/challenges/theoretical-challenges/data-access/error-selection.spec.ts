import { HttpErrorResponse } from '@angular/common/http';

import { describe, expect, it } from 'vitest';

import { FakeI18nPort, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../core/models/problem-details.model';

import { correctionFailure } from './correction-grading';
import { importFailureOf } from './question-file-import.models';
import { importFailureReason } from './question-import';
import { describeGeneratorError } from './question-generator.rules';
import { isCorrectionExpired } from './correction-deadline';
import { bulkBatchError, summarizeBulkErrors } from './settled-corrections-bulk';
import { BulkRectifyItemResult } from './settled-corrections.models';
import { backendProblemValue, hasBackendProblem, parseBackendError } from './theory-bank.models';

const i18n = spanishI18n();
const raw = (status: number, body: Record<string, unknown>): HttpErrorResponse =>
  new HttpErrorResponse({ status, error: { status, ...body } });
const wrapped = (status: number, body: Record<string, unknown>): ApiError =>
  new ApiError(
    {
      type: 'about:blank',
      title: '',
      status,
      detail: typeof body['message'] === 'string' ? body['message'] : 'diagnostic text',
      instance: '',
      requestId: '',
      params: {},
      ...body,
    },
    null,
  );

describe.each([
  ['raw HTTP', raw],
  ['interceptor problem', wrapped],
] as const)('theoretical errors: %s', (_name, make) => {
  it('detects navigation and point rules by stable code without legacy wording', () => {
    expect(
      hasBackendProblem(
        make(409, { code: 'THEORY_ATTEMPT_FORWARD_ONLY' }),
        'answers',
        'attempt.navigation.forward_only',
      ),
    ).toBe(true);
    expect(
      hasBackendProblem(
        make(422, { code: 'THEORY_CONTENT_WIZARD_ARCADE_NOT_ALLOWED' }),
        'presentation_mode',
        'content.wizard.arcade_not_allowed',
      ),
    ).toBe(true);
    const mismatch = make(422, {
      code: 'THEORY_CONTENT_POINTS_TOTAL_MISMATCH',
      params: { total: '90.25' },
    });
    expect(hasBackendProblem(mismatch, 'points', 'content.points.total_mismatch')).toBe(true);
    expect(backendProblemValue(mismatch, 'sum')).toBe('90.25');
    expect(hasBackendProblem(mismatch, 'answers', 'content.points.total_mismatch')).toBe(false);
  });

  it('reserves grade uncertainty for a transport failure, keeping known refusals first', () => {
    expect(correctionFailure(i18n, make(0, {})).message).toBe(
      i18n.t('manualCorrection.settleFailed'),
    );
    expect(correctionFailure(i18n, make(500, {})).message).toBe(
      i18n.t('manualCorrection.errors.operationFailed'),
    );
    expect(correctionFailure(i18n, new Error('local failure')).message).toBe(
      i18n.t('manualCorrection.errors.operationFailed'),
    );
    expect(
      correctionFailure(i18n, make(409, { code: 'THEORY_CORRECTION_DEADLINE_PASSED' })).message,
    ).toBe(i18n.t('errors.byCode.THEORY_CORRECTION_DEADLINE_PASSED'));
  });
  it('prefers a known rule to a generic field code and keeps interpolation bounds', () => {
    const port = new FakeI18nPort({
      'theoryBank.errors.item.reason.too_long': 'At most {{ max }} characters',
      'errors.validation.byCode.VALIDATION_TOO_LONG': 'Generic limit {{ max }}',
    });
    const response = make(400, {
      errors: [
        {
          field: 'reason',
          code: 'VALIDATION_TOO_LONG',
          params: { rule: 'item.reason.too_long', max: 37 },
        },
      ],
    });
    expect(parseBackendError(port, response).fieldErrors['reason']).toBe('At most 37 characters');
    const unknownRule = make(400, {
      errors: [
        {
          field: 'reason',
          code: 'VALIDATION_TOO_LONG',
          params: { rule: 'unknown.future_rule', max: 41 },
        },
      ],
    });
    expect(parseBackendError(port, unknownRule).fieldErrors['reason']).toBe('Generic limit 41');
  });

  it('keeps all distinct problems of one field and the known top-level code with its parameters', () => {
    const port = new FakeI18nPort({
      'theoryBank.errors.item.criterion.numeric.expected_value_required': 'Expected value required',
      'theoryBank.errors.item.criterion.numeric.tolerance_required': 'Tolerance required',
      'errors.byCode.THEORY_EXAMPLE': 'Limit {{ max }}',
    });
    const first = {
      field: 'criterion',
      code: 'VALIDATION_REQUIRED',
      params: { rule: 'item.criterion.numeric.expected_value_required' },
    };
    const second = {
      field: 'criterion',
      code: 'VALIDATION_REQUIRED',
      params: { rule: 'item.criterion.numeric.tolerance_required' },
    };
    const response = make(400, {
      code: 'THEORY_EXAMPLE',
      params: { max: 29 },
      errors: [first, second, first],
    });
    expect(parseBackendError(port, response)).toEqual({
      fieldErrors: { criterion: 'Expected value required; Tolerance required' },
      generalError: 'Limit 29',
    });
  });

  it('does not expose an unknown field code or rule', () => {
    const result = parseBackendError(
      i18n,
      make(400, {
        errors: [
          {
            field: 'hidden.input',
            code: 'JAVA_INTERNAL_FAILURE',
            params: { rule: 'unknown.rule' },
          },
        ],
      }),
    );
    expect(result.fieldErrors['hidden.input']).toBe(i18n.t('theoryBank.invalidField'));
  });

  it('uses file rules and their parameters even when legacy text changes or suggests another cause', () => {
    const response = make(400, {
      message: 'file: item_import.file.empty',
      detail: 'Different wording',
      errors: [
        {
          field: 'file',
          code: 'VALIDATION_INVALID_VALUE',
          params: { rule: 'item_import.file.too_large', maxBytes: 4096 },
        },
      ],
    });
    expect(importFailureOf(response)).toMatchObject({
      key: 'theoryBankUi.import.failure.tooLarge',
      params: { max: '4096 B' },
    });
    const unknownLimit = make(400, {
      errors: [
        {
          field: 'file',
          code: 'VALIDATION_INVALID_VALUE',
          params: { rule: 'item_import.file.too_large' },
        },
      ],
    });
    expect(importFailureOf(unknownLimit).key).toBe('theoryBankUi.import.failure.tooLargeUnknown');
    const header = make(400, {
      errors: [
        {
          field: 'file',
          code: 'VALIDATION_INVALID_VALUE',
          params: { rule: 'item_import.header.missing', columns: ['statement', 'type'] },
        },
      ],
    });
    expect(importFailureOf(header).params['columns']).toBe('statement, type');
    expect(
      importFailureOf(
        make(400, {
          detail: 'file: item_import.file.empty',
          errors: [{ field: 'file', params: { rule: 'future.rule' } }],
        }),
      ).key,
    ).toBe('theoryBankUi.import.failure.unexpected');
  });

  it('identifies an imported question course mismatch from field data rather than a sentence', () => {
    const response = make(400, {
      errors: [
        {
          field: 'origin.course_cohort_id',
          code: 'VALIDATION_INVALID_VALUE',
          params: { rule: 'item.origin.course_mismatch' },
        },
      ],
    });
    expect(importFailureReason(response, (key, params) => i18n.t(key, params))).toContain(
      'se generó para otro curso',
    );
  });

  it('shows a wait only when the service supplies a valid positive duration', () => {
    for (const retryAfter of [-1, 0, Number.NaN, Number.POSITIVE_INFINITY]) {
      const response = make(429, { error: 'quota_exceeded', retryAfter });
      const view = describeGeneratorError(response, (key, params) => i18n.t(key, params));
      expect(view.message).toBe(i18n.t('theoretical.generator.errors.limit'));
      expect(view.message).not.toContain('hoy');
    }
    expect(
      describeGeneratorError(
        make(429, { error: 'budget_exceeded', retryAfter: 30 }),
        (key, params) => i18n.t(key, params),
      ).message,
    ).toBe(i18n.t('theoretical.generator.errors.budget'));
  });

  it('identifies expiry by code despite changed wording, and does not guess it from a phrase', () => {
    expect(
      isCorrectionExpired(
        make(409, {
          code: 'THEORY_CORRECTION_DEADLINE_PASSED',
          message: 'Changed wording',
          detail: 'Changed wording',
        }),
      ),
    ).toBe(true);
    expect(
      isCorrectionExpired(
        make(409, {
          code: 'CONFLICT',
          message: 'vencio el plazo de correccion',
          detail: 'vencio el plazo de correccion',
        }),
      ),
    ).toBe(false);
  });

  it('distinguishes permission, availability, conflict and field validation without clearing typed input', () => {
    expect(correctionFailure(i18n, make(403, {})).message).toBe(
      i18n.t('manualCorrection.errors.forbidden'),
    );
    expect(correctionFailure(i18n, make(404, {})).message).toBe(
      i18n.t('manualCorrection.errors.notAvailable'),
    );
    expect(correctionFailure(i18n, make(409, {})).message).toBe(
      i18n.t('manualCorrection.errors.conflict'),
    );
    const failure = correctionFailure(
      i18n,
      make(400, {
        errors: [
          {
            field: 'reason',
            code: 'VALIDATION_REQUIRED',
            params: { rule: 'correction.reason.required', min: 5 },
          },
          { field: 'points', code: 'VALIDATION_OUT_OF_RANGE', params: { min: 0, max: 37 } },
        ],
      }),
    );
    expect(failure.reason).toBeTruthy();
    expect(failure.points).toBeTruthy();
  });

  it('uses the configured bulk limit and never invents 100 or extracts it from detail', () => {
    expect(
      bulkBatchError(
        make(400, { code: 'THEORY_CORRECTION_BULK_TOO_LARGE', params: { max: 37 } }),
        i18n,
      ),
    ).toContain('37');
    for (const max of [undefined, -1, 0, '37', Number.NaN, Number.POSITIVE_INFINITY]) {
      expect(
        bulkBatchError(
          make(400, { code: 'THEORY_CORRECTION_BULK_TOO_LARGE', params: { max } }),
          i18n,
        ),
      ).toBe(i18n.t('rectifyAnswers.bulk.batchLimitUnknown'));
    }
    expect(
      bulkBatchError(
        make(400, { code: 'BAD_REQUEST', message: 'too_large max 99', detail: 'too_large max 99' }),
        i18n,
      ),
    ).toBe(i18n.t('rectifyAnswers.bulk.batchErrorRejected'));
    expect(bulkBatchError(make(403, {}), i18n)).toBe(i18n.t('rectifyAnswers.bulk.forbidden'));
    expect(bulkBatchError(make(409, {}), i18n)).toBe(i18n.t('rectifyAnswers.bulk.conflict'));
  });

  it('keeps rule detection separate from combined presentation and preserves the legacy numeric sum', () => {
    const failure = make(409, {
      errors: [
        { field: 'answers', code: 'VALIDATION_INVALID_VALUE', params: { rule: 'another.rule' } },
        {
          field: 'answers',
          code: 'VALIDATION_INVALID_VALUE',
          params: { rule: 'attempt.navigation.forward_only' },
        },
      ],
    });
    expect(hasBackendProblem(failure, 'answers', 'attempt.navigation.forward_only')).toBe(true);
    expect(backendProblemValue(make(422, { message: 'sum: 90.00' }), 'sum')).toBe('90.00');
  });
});

it('groups known bulk causes and uses a safe fallback for an unknown future code', () => {
  const failed = (error: string): BulkRectifyItemResult =>
    ({
      correctionId: 'hidden-id',
      status: 'FAILED',
      pointsObtained: null,
      error,
    }) as BulkRectifyItemResult;
  const summary = summarizeBulkErrors(
    [
      failed('THEORY_CORRECTION_STATE_CONFLICT'),
      failed('THEORY_CORRECTION_INVALID_REQUEST'),
      failed('FUTURE_BACKEND_CODE'),
    ],
    i18n,
  );
  expect(summary.map(item => item.code)).toEqual([
    'THEORY_CORRECTION_STATE_CONFLICT',
    'THEORY_CORRECTION_INVALID_REQUEST',
    'unknown',
  ]);
  expect(summary.map(item => item.message).join(' ')).not.toContain('FUTURE_BACKEND_CODE');
  expect(summary.every(item => item.count === 1)).toBe(true);
});
