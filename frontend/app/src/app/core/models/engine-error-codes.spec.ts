import { describe, expect, it } from 'vitest';

import en from '../../../assets/i18n/en.json';
import es from '../../../assets/i18n/es.json';
import pt from '../../../assets/i18n/pt.json';

import { englishI18n, portugueseI18n, spanishI18n } from '../i18n/i18n-testing';

import { resolveErrorMessage, toProblemDetails } from './problem-details.model';

/**
 * The business `code`s of the challenge engine (`EngineErrorCode`) that carry their own text in
 * `errors.byCode`.
 *
 * Left out on purpose: the generic codes (`FORBIDDEN`, `CONFLICT`, ...) and `VALIDATION_*`, which
 * the status and field texts cover; the `PRACTICAL_*` provider codes, worded by Prácticos; the
 * engine codes whose legacy `type` already has an agreed text in `errors.byType`
 * (`ENGINE_ATTEMPTS_EXHAUSTED` → `attempts-exhausted`, ...); and `ENGINE_CALLBACK_SIGNATURE_INVALID`,
 * which only the grading callback between services can receive.
 */
const ENGINE_CODES_WITH_TEXT = [
  'CHALLENGE_NOT_AVAILABLE_FOR_STUDENT',
  'ENGINE_ATTEMPT_ALREADY_REVERSED',
  'ENGINE_ATTEMPT_NOT_SETTLED',
  'ENGINE_REVERSAL_NOT_FOUND',
  'ENGINE_ARCHIVE_READINESS_UNAVAILABLE',
  'ENGINE_CHALLENGE_ARCHIVED',
  'ENGINE_THEORETICAL_ARCHIVE_NOT_ALLOWED',
  'ENGINE_CHALLENGE_INCOMPLETE',
  'ENGINE_GRADING_PLAN_MODE_CONFLICT',
  'ENGINE_CHALLENGE_NOT_OWNER',
  'ENGINE_CHALLENGE_NOT_OPEN_YET',
  'ENGINE_CHALLENGE_STALE_VERSION',
  'ENGINE_CHALLENGE_UNAVAILABLE',
  'ENGINE_CHALLENGE_VERSION_NOT_FOUND',
  'ENGINE_CHALLENGE_WRITE_CONTENTION',
  'ENGINE_IDEMPOTENCY_KEY_REUSED',
  'ENGINE_COURSE_ACCESS_DENIED',
  'ENGINE_INVALID_ATTEMPT_TIMING',
  'ENGINE_LATE_DELIVERY_REJECTED',
  'ENGINE_PRACTICAL_ATTEMPT_CONFLICT',
  'ENGINE_PRACTICAL_ATTEMPT_REJECTED',
  'ENGINE_PRACTICAL_ATTEMPT_STATE_CONFLICT',
  'ENGINE_PRACTICAL_WORKSPACE_FAILED',
  'ENGINE_PUBLICATION_FREEZE_DISABLED',
  'ENGINE_PUBLICATION_FREEZE_NOT_PRACTICAL',
  'ENGINE_PUBLICATION_FREEZE_NOT_DRAFT',
  'ENGINE_PUBLICATION_FREEZE_OPERATION_REUSED',
  'ENGINE_PUBLICATION_FREEZE_IDENTITY_CONFLICT',
  'ENGINE_PRACTICAL_DELIVERY_NOT_SUPPORTED',
  'ENGINE_PRACTICAL_CONTENT_UNCONFIRMED',
  'ENGINE_ROADMAP_RESOURCE_NOT_FOUND',
  'ENGINE_SCORE_ABOVE_MAXIMUM',
  'ENGINE_THEORETICAL_ATTEMPT_CONFLICT',
  'ENGINE_THEORETICAL_ATTEMPT_REJECTED',
  'ENGINE_THEORETICAL_ATTEMPT_STATE_CONFLICT',
  'ENGINE_THEORETICAL_COPY_CONFLICT',
  'ENGINE_THEORETICAL_COPY_ORIGIN_INVALID',
  'ENGINE_THEORETICAL_COPY_REJECTED',
  'ENGINE_THEORETICAL_DELIVERY_NOT_SUPPORTED',
] as const;

interface Dictionary {
  errors: { byCode: Record<string, string> };
}

const DICTIONARIES = { es, en, pt } as const;

function byCode(dictionary: unknown): Record<string, string> {
  return (dictionary as Dictionary).errors.byCode;
}

function engineEntries(dictionary: unknown): string[] {
  return Object.keys(byCode(dictionary))
    .filter(code => code.startsWith('ENGINE_'))
    .sort();
}

describe('engine error codes in the dictionaries', () => {
  it.each(ENGINE_CODES_WITH_TEXT)('%s has a text in every language', code => {
    for (const dictionary of Object.values(DICTIONARIES)) {
      expect(byCode(dictionary)[code]?.trim(), code).toBeTruthy();
    }
  });

  it('has the same ENGINE_ codes in every language and no code outside the list', () => {
    const expected = ENGINE_CODES_WITH_TEXT.filter(code => code.startsWith('ENGINE_')).sort();
    for (const dictionary of Object.values(DICTIONARIES)) {
      expect(engineEntries(dictionary)).toEqual(expected);
    }
  });

  it.each([
    ['es', spanishI18n],
    ['en', englishI18n],
    ['pt', portugueseI18n],
  ])('words a manual grade above the maximum with the maximum the engine sends (%s)', (_, i18n) => {
    const problem = toProblemDetails({
      status: 400,
      code: 'ENGINE_SCORE_ABOVE_MAXIMUM',
      params: { max: 100 },
      detail: 'Score exceeds the challenge maximum of 100',
    });
    if (!problem) throw new Error('not a problem body');
    const text = resolveErrorMessage(i18n(), problem, null);
    expect(text).toContain('100');
    expect(text).not.toContain('{{');
    expect(text).not.toContain('Score exceeds');
  });
});
