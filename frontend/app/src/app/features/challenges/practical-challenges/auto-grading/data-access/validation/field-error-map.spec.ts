import { describe, expect, it } from 'vitest';

import { errorsForTarget, mapServerErrors, targetKey } from './field-error-map';
import { SandboxFieldErrorWire, ValidationTarget } from './grading-validation.models';

const CARD_UIDS = ['uid-a', 'uid-b'];

/** Builds a wire error with the rule in `params`, like the Sandbox 422 body. */
function wire(
  field: string,
  rule = 'INVALID_FORMAT',
  extra: Record<string, unknown> = {},
): SandboxFieldErrorWire {
  return { field, code: 'VALIDATION_INVALID_VALUE', params: { rule, ...extra } };
}

const CASES: readonly (readonly [string, ValidationTarget])[] = [
  ['suites[0].id', { kind: 'card', cardUid: 'uid-a', field: 'id' }],
  ['suites[1].id', { kind: 'card', cardUid: 'uid-b', field: 'id' }],
  ['suites[0].name', { kind: 'card', cardUid: 'uid-a', field: 'name' }],
  ['suites[0].points', { kind: 'card', cardUid: 'uid-a', field: 'points' }],
  ['suites[1].scoring', { kind: 'card', cardUid: 'uid-b', field: 'scoring' }],
  ['suites[1].select.classes', { kind: 'card', cardUid: 'uid-b', field: 'classes' }],
  ['suites[0].select.methods', { kind: 'card', cardUid: 'uid-a', field: 'methods' }],
  ['suites[0].select', { kind: 'card', cardUid: 'uid-a', field: 'select' }],
  ['suites[0]', { kind: 'card', cardUid: 'uid-a', field: 'card' }],
  ['suites[1].visibility', { kind: 'card', cardUid: 'uid-b', field: 'visibility' }],
  ['suites[0].weight', { kind: 'card', cardUid: 'uid-a', field: 'card' }],
  ['suites[0].select.packages', { kind: 'card', cardUid: 'uid-a', field: 'card' }],
  ['suites[2].id', { kind: 'general' }],
  ['suites', { kind: 'totals' }],
  ['profile', { kind: 'execution', field: 'profile' }],
  ['limits.timeoutSec', { kind: 'execution', field: 'timeoutSec' }],
  ['limits.memoryMb', { kind: 'execution', field: 'memoryMb' }],
  ['schemaVersion', { kind: 'general' }],
  ['grading_config', { kind: 'general' }],
  ['image', { kind: 'general' }],
  ['limits', { kind: 'general' }],
  ['limits.cpus', { kind: 'general' }],
  ['extra', { kind: 'general' }],
  ['retiredIds', { kind: 'general' }],
  ['retiredIds[0]', { kind: 'general' }],
  ['UNSPECIFIED', { kind: 'general' }],
  ['totally[weird].path', { kind: 'general' }],
];

describe('mapServerErrors', () => {
  for (const [field, target] of CASES) {
    it(`maps ${field} to ${targetKey(target)}`, () => {
      const [mapped] = mapServerErrors([wire(field)], CARD_UIDS);

      expect(mapped.field).toBe(field);
      expect(mapped.target).toEqual(target);
      expect(mapped.rule).toBe('INVALID_FORMAT');
    });
  }

  it('separates suites[0].id and suites[1].id into different cards', () => {
    const mapped = mapServerErrors(
      [wire('suites[0].id', 'DUPLICATE_ID', { otherSuiteIndex: 1 }), wire('suites[1].id')],
      CARD_UIDS,
    );

    expect(targetKey(mapped[0].target)).not.toBe(targetKey(mapped[1].target));
    expect(errorsForTarget(mapped, { kind: 'card', cardUid: 'uid-a', field: 'id' }).length).toBe(1);
    expect(errorsForTarget(mapped, { kind: 'card', cardUid: 'uid-b', field: 'id' }).length).toBe(1);
  });

  it('drops no error: as many come out as go in, in the same order', () => {
    const input = CASES.map(([field]) => wire(field));

    const mapped = mapServerErrors(input, CARD_UIDS);

    expect(mapped.length).toBe(input.length);
    expect(mapped.map(error => error.field)).toEqual(input.map(error => error.field));
  });

  it('keeps the rule params the UI translates and never the server detail', () => {
    const [mapped] = mapServerErrors(
      [
        {
          field: 'suites',
          code: 'VALIDATION_INVALID_VALUE',
          detail: 'server text',
          params: {
            rule: 'POINTS_SUM',
            expected: 100,
            actual: 90,
            max: 5,
            min: 1,
            allowed: ['tests', 'status'],
            otherSuiteIndex: 0,
            supported: [1],
            line: 3,
            column: 7,
            scope: 'total_classes',
            detail: 'nested server text',
            unknownParam: 'x',
          },
        },
      ],
      CARD_UIDS,
    );

    expect(mapped.rule).toBe('POINTS_SUM');
    expect(mapped.params).toEqual({
      expected: 100,
      actual: 90,
      max: 5,
      min: 1,
      allowed: ['tests', 'status'],
      otherSuiteIndex: 0,
      supported: [1],
      line: 3,
      column: 7,
      scope: 'total_classes',
    });
    expect(JSON.stringify(mapped)).not.toContain('server text');
  });

  it('reads the rule from params, not code, and falls back to UNSPECIFIED', () => {
    const mapped = mapServerErrors(
      [
        {
          field: 'profile',
          code: 'VALIDATION_INVALID_VALUE',
          params: { rule: 'UNSUPPORTED_PROFILE' },
        },
        { field: 'profile', code: 'VALIDATION_INVALID_VALUE' },
        { code: 'VALIDATION_INVALID_VALUE', params: { rule: 'REQUIRED' } },
      ],
      CARD_UIDS,
    );

    expect(mapped.map(error => error.rule)).toEqual([
      'UNSUPPORTED_PROFILE',
      'UNSPECIFIED',
      'REQUIRED',
    ]);
    expect(mapped[2].target).toEqual({ kind: 'general' });
    expect(mapped[2].field).toBe('');
  });

  it('maps ID_RETIRED rule on suites[i].id to the card id control', () => {
    const [mapped] = mapServerErrors([wire('suites[0].id', 'ID_RETIRED')], CARD_UIDS);

    expect(mapped.field).toBe('suites[0].id');
    expect(mapped.rule).toBe('ID_RETIRED');
    expect(mapped.target).toEqual({ kind: 'card', cardUid: 'uid-a', field: 'id' });
  });
});
