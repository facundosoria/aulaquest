import { Observable } from 'rxjs';

/** Where the course gets the value of a parameter: the system default or its own override. */
export type CourseParameterMode = 'DEFAULT' | 'OVERRIDDEN';

/**
 * A course parameter as the editor shows it: the global default Backoffice owns, and the
 * effective value of one course (its override, or the default when it has none).
 */
export interface CourseParameterView {
  /** Parameter identifier in the registry, e.g. "PAR-12". */
  readonly key: string;
  readonly name: string;
  readonly description: string;
  /** `INTEGER`, `DECIMAL`, `BOOLEAN`, `STRING` or `OBJECT`; empty when the source did not say. */
  readonly valueType: string;
  /** Services that apply the rule (informative). */
  readonly consumers: readonly string[];
  /** Constraints of the definition (`min`, `max`, JSON schema). Informative: `validate` decides. */
  readonly constraints: Readonly<Record<string, unknown>>;
  /** Default value in force in Backoffice. */
  readonly globalValue: unknown;
  /** Version of the global value. */
  readonly globalVersion: number;
  readonly mode: CourseParameterMode;
  /** Lifecycle of the parameter (`ACTIVE`, `DEPRECATED`); `ACTIVE` when the source did not say. */
  readonly lifecycleStatus?: string;
  /** Value the course applies: the override when `mode` is `OVERRIDDEN`, else the default. */
  readonly value: unknown;
  /** Global version the override was based on; only for an override. */
  readonly basedOnGlobalVersion?: number;
}

/**
 * One problem a value has, as `POST /parameters/{key}/validate` reports it. `code` and `params`
 * say what is wrong; the screen words it from them, since the server `message` is English.
 */
export interface ParameterValidationError {
  readonly field: string;
  readonly message: string;
  readonly code?: string;
  readonly params?: Readonly<Record<string, unknown>>;
}

/** Answer of `POST /parameters/{key}/validate`. An invalid value is a valid answer. */
export interface ParameterValidation {
  readonly valid: boolean;
  readonly errors: readonly ParameterValidationError[];
  readonly globalVersion: number;
}

/**
 * Port of the course parameters editor (token `COURSE_PARAMETERS_API`). The editor is not tied to
 * a backend URL: the module that embeds it provides the implementation, which owns the data of
 * each course (Cursos / Tema 02 keeps the overrides of its cohorts). Backoffice only owns the
 * defaults and the validation of a value.
 */
export interface CourseParametersApi {
  /**
   * False when the implementation cannot save overrides, so the editor shows the values read-only.
   * Leave it out (or `true`) when `updateCourseParameter` and `restoreDefault` work.
   */
  readonly writable?: boolean;
  /** Every course parameter, each with the value the course applies. */
  getCourseParameters(courseId: string): Observable<CourseParameterView[]>;
  /** Saves an override for the course. The value has already been validated by Backoffice. */
  updateCourseParameter(
    courseId: string,
    key: string,
    value: unknown,
  ): Observable<CourseParameterView>;
  /** Drops the override of the course: it goes back to the default of the system. */
  restoreDefault(courseId: string, key: string): Observable<CourseParameterView>;
}
