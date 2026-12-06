import { HttpErrorResponse } from '@angular/common/http';
import { expect } from 'vitest';

import en from '../../../../../../assets/i18n/en.json';
import es from '../../../../../../assets/i18n/es.json';
import pt from '../../../../../../assets/i18n/pt.json';
import { ApiError, ProblemDetails } from '../../../../../core/models/problem-details.model';
import {
  BASE_GUIDE_FLOOR_CONFIRMATION_REQUIRED,
  BASE_GUIDE_VERSION_CONFLICT,
} from './evaluator-base-guide.models';
import {
  BASE_GUIDE_DIFF_STYLES,
  BASE_GUIDE_FAILURE_KEYS,
  BASE_GUIDE_SOURCE_KEYS,
  classifyBaseGuideFailure,
} from './evaluator-base-guide.view';

function problem(status: number, extra: Partial<ProblemDetails> = {}): ApiError {
  return new ApiError(
    {
      type: 'about:blank',
      title: 't',
      status,
      detail: 'campo text mal',
      ...extra,
    } as ProblemDetails,
    null,
  );
}

describe('classifyBaseGuideFailure', () => {
  it('tellsAVersionConflictByItsCode', () => {
    expect(classifyBaseGuideFailure(problem(409, { code: BASE_GUIDE_VERSION_CONFLICT }))).toBe(
      'versionConflict',
    );
  });

  it('tellsTheFloorConfirmationByItsCode', () => {
    expect(
      classifyBaseGuideFailure(problem(409, { code: BASE_GUIDE_FLOOR_CONFIRMATION_REQUIRED })),
    ).toBe('floorConfirmation');
  });

  it('doesNotTreatAnotherConflictAsTheVersionOne', () => {
    expect(classifyBaseGuideFailure(problem(409, { code: 'OTHER' }))).toBe('invalid');
  });

  it('pointsAValidationFailureAtTheFieldThatFailed', () => {
    const field = (name: string): Partial<ProblemDetails> => ({
      errors: [{ field: name, code: 'VALIDATION_REQUIRED', params: {} }],
    });
    expect(classifyBaseGuideFailure(problem(400, field('text')))).toBe('invalidText');
    expect(classifyBaseGuideFailure(problem(422, field('reason')))).toBe('invalidReason');
    expect(classifyBaseGuideFailure(problem(400))).toBe('invalid');
  });

  it('sortsThePermissionNetworkAndServerFailures', () => {
    expect(classifyBaseGuideFailure(problem(403))).toBe('forbidden');
    expect(classifyBaseGuideFailure(problem(500))).toBe('server');
    expect(classifyBaseGuideFailure(problem(503))).toBe('server');
    expect(classifyBaseGuideFailure(new HttpErrorResponse({ status: 0 }))).toBe('network');
    expect(classifyBaseGuideFailure(new Error('boom'))).toBe('network');
  });
});

describe('base guide dictionary keys', () => {
  const dictionaries = { es, en, pt } as unknown as Record<
    string,
    { admin: { llm: { baseGuide: unknown } } }
  >;

  function has(tree: unknown, path: string): boolean {
    let node = tree as Record<string, unknown> | string | undefined;
    for (const part of path.split('.')) {
      if (typeof node !== 'object' || node === null || !(part in node)) return false;
      node = node[part] as Record<string, unknown> | string;
    }
    return typeof node === 'string' && node.length > 0;
  }

  const dynamicKeys = [
    ...Object.values(BASE_GUIDE_FAILURE_KEYS),
    ...Object.values(BASE_GUIDE_SOURCE_KEYS),
    ...Object.values(BASE_GUIDE_DIFF_STYLES).map(style => style.labelKey),
  ];

  for (const lang of ['es', 'en', 'pt']) {
    it(`${lang}_hasEveryKeyTheScreenBuildsAtRuntime`, () => {
      for (const key of dynamicKeys) {
        expect(has(dictionaries[lang].admin.llm.baseGuide, key), `${lang}: ${key}`).toBe(true);
      }
    });
  }
});
