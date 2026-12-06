import {
  CardServerErrorField,
  SERVER_ERROR_PARAM_NAMES,
  SandboxFieldErrorWire,
  ServerErrorParamValue,
  ServerErrorParams,
  ServerFieldError,
  ValidationTarget,
} from './grading-validation.models';

/** Rule used when the Sandbox sends an error without `params.rule`. */
export const UNSPECIFIED_RULE = 'UNSPECIFIED';

/** `suites[i]` optionally followed by `.rest`. */
const SUITE_PATH = /^suites\[(\d+)\](?:\.(.+))?$/;

/** `retiredIds` optionally followed by `[i]`. */
const RETIRED_IDS_PATH = /^retiredIds(?:\[\d+\])?$/;

/** Suite keys with their own control on the card. */
const CARD_FIELDS: Readonly<Record<string, CardServerErrorField>> = {
  id: 'id',
  name: 'name',
  points: 'points',
  scoring: 'scoring',
  visibility: 'visibility',
  select: 'select',
  'select.classes': 'classes',
  'select.methods': 'methods',
};

const GENERAL: ValidationTarget = { kind: 'general' };

/**
 * Maps the Sandbox validation errors to the control each one is shown under. Every input error
 * yields exactly one output error, in the same order: a path that is not recognized, or a suite
 * index without a card, lands in the general list, so no error is dropped.
 * @param errors `errors[]` of the Sandbox 422 body
 * @param cardUids uids of the cards in suite order (`suites[i]` is the i-th card)
 * @returns the errors with their rule, the params the UI translates, and their target
 */
export function mapServerErrors(
  errors: readonly SandboxFieldErrorWire[],
  cardUids: readonly string[],
): ServerFieldError[] {
  return errors.map(error => {
    const field = typeof error.field === 'string' ? error.field : '';
    const rule = error.params?.['rule'];
    return {
      field,
      rule: typeof rule === 'string' && rule !== '' ? rule : UNSPECIFIED_RULE,
      params: keptParams(error.params),
      target: targetOf(field, cardUids),
    };
  });
}

/**
 * Stable text identity of a target, to compare or group errors.
 * @param target target of an error
 * @returns e.g. `card:uid-a:id`, `totals`, `execution:profile`, `general`
 */
export function targetKey(target: ValidationTarget): string {
  switch (target.kind) {
    case 'card':
      return `card:${target.cardUid}:${target.field}`;
    case 'execution':
      return `execution:${target.field}`;
    default:
      return target.kind;
  }
}

/**
 * Errors shown under one target.
 * @param errors mapped errors
 * @param target control to read
 * @returns the errors of that target, in order
 */
export function errorsForTarget(
  errors: readonly ServerFieldError[],
  target: ValidationTarget,
): ServerFieldError[] {
  const key = targetKey(target);
  return errors.filter(error => targetKey(error.target) === key);
}

/**
 * Resolves the control of a Sandbox path.
 * @param field path reported by the Sandbox
 * @param cardUids uids of the cards in suite order
 * @returns the target of the path
 */
function targetOf(field: string, cardUids: readonly string[]): ValidationTarget {
  switch (field) {
    case 'suites':
      return { kind: 'totals' };
    case 'profile':
      return { kind: 'execution', field: 'profile' };
    case 'limits.timeoutSec':
      return { kind: 'execution', field: 'timeoutSec' };
    case 'limits.memoryMb':
      return { kind: 'execution', field: 'memoryMb' };
  }

  if (RETIRED_IDS_PATH.test(field)) {
    return GENERAL;
  }

  const match = SUITE_PATH.exec(field);
  if (!match) {
    return GENERAL;
  }
  const cardUid = cardUids[Number(match[1])];
  if (cardUid === undefined) {
    return GENERAL;
  }
  const rest = match[2];
  const cardField = rest !== undefined ? CARD_FIELDS[rest] : undefined;
  return { kind: 'card', cardUid, field: cardField ?? 'card' };
}

/**
 * Keeps only the params the UI interpolates, with a number, text or list value.
 * @param params `params` of a Sandbox error
 * @returns the kept params
 */
function keptParams(params: Readonly<Record<string, unknown>> | undefined): ServerErrorParams {
  const kept: Partial<Record<string, ServerErrorParamValue>> = {};
  if (!params) {
    return kept;
  }
  for (const name of SERVER_ERROR_PARAM_NAMES) {
    const value = params[name];
    if (isParamValue(value)) {
      kept[name] = value;
    }
  }
  return kept;
}

function isScalar(value: unknown): value is number | string {
  return typeof value === 'number' || typeof value === 'string';
}

function isParamValue(value: unknown): value is ServerErrorParamValue {
  return isScalar(value) || (Array.isArray(value) && value.every(isScalar));
}
