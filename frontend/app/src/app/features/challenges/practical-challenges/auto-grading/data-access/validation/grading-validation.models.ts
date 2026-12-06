/**
 * One entry of `errors[]` in the Sandbox 422 body of `POST /sandbox/grading/config/validate`.
 * The rule lives in `params.rule`; `code` is generic and never shown. Any server `detail` is ignored.
 */
export interface SandboxFieldErrorWire {
  readonly field?: string;
  readonly code?: string;
  readonly params?: Readonly<Record<string, unknown>>;
  readonly [key: string]: unknown;
}

/** Params of a rule that the UI may interpolate in its `grading.errors.<RULE>` text. */
export const SERVER_ERROR_PARAM_NAMES = [
  'max',
  'min',
  'expected',
  'actual',
  'allowed',
  'otherSuiteIndex',
  'supported',
  'line',
  'column',
  'scope',
] as const;

/** Name of a param kept from a Sandbox error. */
export type ServerErrorParamName = (typeof SERVER_ERROR_PARAM_NAMES)[number];

/** Value of a kept param: a number, a text, or a list of them (for example `allowed`). */
export type ServerErrorParamValue = number | string | readonly (number | string)[];

/** Params kept from a Sandbox error; the rest (including any `detail`) is dropped. */
export type ServerErrorParams = Readonly<
  Partial<Record<ServerErrorParamName, ServerErrorParamValue>>
>;

/** Field of a card that a Sandbox error points at; `card` is card-level text. */
export type CardServerErrorField =
  'id' | 'name' | 'points' | 'scoring' | 'visibility' | 'classes' | 'methods' | 'select' | 'card';

/** Control of section 1 ("Ejecución y límites") that a Sandbox error points at. */
export type ExecutionServerErrorField = 'profile' | 'timeoutSec' | 'memoryMb';

/**
 * Where a Sandbox error is shown: under a card field, under the totals counters, under a control of
 * section 1, or in the general list above the tests.
 */
export type ValidationTarget =
  | { readonly kind: 'card'; readonly cardUid: string; readonly field: CardServerErrorField }
  | { readonly kind: 'totals' }
  | { readonly kind: 'execution'; readonly field: ExecutionServerErrorField }
  | { readonly kind: 'general' };

/** A Sandbox validation error with its rule, its kept params and the control it belongs to. */
export interface ServerFieldError {
  /** Path reported by the Sandbox, e.g. `suites[1].select.classes` (empty when it sent none). */
  readonly field: string;
  /** Rule from `params.rule`, e.g. `OVERLAP`; `UNSPECIFIED` when the Sandbox sent none. */
  readonly rule: string;
  readonly params: ServerErrorParams;
  readonly target: ValidationTarget;
}

/** Why a validation could not run: 400, 401/403, or network/5xx/anything else. */
export type GradingValidationErrorKind = 'badRequest' | 'forbidden' | 'unavailable';

/** Outcome of one validation call. */
export type GradingValidationResult =
  | { readonly kind: 'valid' }
  | {
      readonly kind: 'invalid';
      readonly errors: readonly SandboxFieldErrorWire[];
      /** Total errors before the Sandbox cut (at most 50 are sent). */
      readonly errorCount: number;
    }
  | { readonly kind: 'error'; readonly error: GradingValidationErrorKind };
