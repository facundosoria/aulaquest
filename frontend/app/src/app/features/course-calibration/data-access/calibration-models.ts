import { inject, Injectable, Signal } from '@angular/core';

import { HttpGenericService, SafeResource, safeResource } from '../../../core/http';
import { failureAnswer } from './calibration.models';
import { coursePath, QUIET_WIRE } from './course-calibration-api';

/**
 * Why a model is in the list of a course: assigned to it, in use on the platform, a candidate, or
 * a model of one of the teacher's own keys (the one that pays "Calibrar con mi key").
 */
export type CalibrationModelSource =
  'COURSE_ASSIGNED' | 'PLATFORM_ACTIVE' | 'CANDIDATE' | 'PERSONAL_KEY';

/** The models of the platform picker: everything but the teacher's own keys. */
export function isPlatformModel(item: { source?: CalibrationModelSource | null }): boolean {
  return item.source !== 'PERSONAL_KEY';
}

/** One model the calibration can be launched with, as the picker shows it. */
export interface CalibrationModelOption {
  id: string;
  /** "provider · model", with a suffix that says its source when the server sends it. */
  label: string;
}

/** `GET /courses/{courseId}/calibration-models`: the candidates and the one used by default. */
export interface CourseCalibrationModels {
  default_deployment_id: string | null;
  items: {
    id: string;
    provider_key?: string | null;
    credential_name?: string | null;
    model_id?: string | null;
    candidate_slot?: number | null;
    /** Absent in the answer of an older back. */
    source?: CalibrationModelSource | null;
  }[];
}

/**
 * Which model launches the calibration of a scope, and how the choice reaches the server: the
 * course and the platform send it as `deployment_id` in the confirmation.
 */
export interface CalibrationModelChoice {
  readonly options: Signal<readonly CalibrationModelOption[]>;
  /** The model used when the choice is not changed; '' when there is none to assume. */
  readonly defaultId: Signal<string>;
  /**
   * Models of the teacher's own keys, which can pay the run ("Calibrar con mi key"). Only the
   * course has them; absent or empty hides that option.
   */
  readonly personalOptions?: Signal<readonly CalibrationModelOption[]>;
  readonly loading: Signal<boolean>;
  readonly failed: Signal<boolean>;
  /**
   * The server names a default model that is not in the list (an older back lists only the
   * candidates): nothing is preselected and the picker says why.
   */
  readonly defaultMissing: Signal<boolean>;
  /** Where the models of the scope are assigned ("Funciones"); null when there is no such screen. */
  readonly manageLink: Signal<string[] | null>;
  reload(): void;
}

/**
 * @param candidate a model of the picker
 * @param sourceLabels the words that say where each source comes from, already translated
 * @returns "Anthropic · claude-sonnet-5-5", or the id when it has neither; followed by
 *   " — asignado al curso" (or the label of its source) when the server says which it is
 */
export function modelOptionLabel(
  candidate: {
    id: string;
    provider_key?: string | null;
    credential_name?: string | null;
    model_id?: string | null;
    source?: CalibrationModelSource | null;
  },
  sourceLabels?: Readonly<Partial<Record<CalibrationModelSource, string>>>,
): string {
  const name = [candidate.provider_key, candidate.credential_name].find(value => !!value);
  const base = [name, candidate.model_id].filter(part => !!part).join(' · ') || candidate.id;
  const suffix = candidate.source ? sourceLabels?.[candidate.source] : '';
  return suffix ? `${base} — ${suffix}` : base;
}

/**
 * The picker offers only the evaluator candidates (the three places): not the model assigned to
 * the course or the one in use unless they hold a place. An older back that sends no
 * `candidate_slot` at all keeps every model, so the picker never empties by accident.
 *
 * @param items the models the server lists
 * @returns the ones that hold a candidate place
 */
export function onlyCandidates<T extends { candidate_slot?: number | null }>(
  items: readonly T[],
): T[] {
  return items.filter(item => item.candidate_slot !== null);
}

/**
 * @param defaultId the default model the server names for the scope, if any
 * @param options the models of the picker
 * @returns whether the default is named but not listed, so it cannot be preselected
 */
export function isDefaultMissing(
  defaultId: string | null | undefined,
  options: readonly { id: string }[],
): boolean {
  return !!defaultId && !options.some(item => item.id === defaultId);
}

/**
 * @param labelled models with their label
 * @returns the options; two models that read the same get their credential to tell them apart
 */
export function modelOptionsOf(
  labelled: readonly { id: string; label: string; credential?: string | null }[],
): CalibrationModelOption[] {
  return labelled.map(item => {
    const repeated = labelled.filter(other => other.label === item.label).length > 1;
    return {
      id: item.id,
      label: repeated && item.credential ? `${item.label} (${item.credential})` : item.label,
    };
  });
}

/** Read of the models a course can calibrate with (`/llm/courses/{courseId}/calibration-models`). */
@Injectable({ providedIn: 'root' })
export class CalibrationModelsService {
  private readonly http = inject(HttpGenericService);

  /** Quiet: the picker says a failed read itself. */
  modelsResource(courseId: () => string | undefined): SafeResource<CourseCalibrationModels> {
    return safeResource(
      this.http.resource<CourseCalibrationModels>(() => {
        const id = courseId();
        return id
          ? { url: `${coursePath(id)}/calibration-models`, context: QUIET_WIRE.context }
          : undefined;
      }),
    );
  }
}

/** Codes of a confirmation refused because there is no model, or the one chosen cannot run. */
const MODEL_UNAVAILABLE_CODES = [
  'CALIBRATION_MODEL_NOT_SELECTED',
  'CALIBRATED_PROVIDER_UNAVAILABLE',
];

/**
 * @param failure a failed confirmation
 * @returns the i18n key that explains a model problem, or null when the failure is not about it
 */
export function modelFailureKey(failure: unknown): string | null {
  const answer = failureAnswer(failure);
  if (!answer) return null;
  const code = answer.body?.['code'];
  if (typeof code === 'string' && MODEL_UNAVAILABLE_CODES.includes(code)) {
    return 'calibrationFlow.model.errors.unavailable';
  }
  // llm-service names the field in `field` (VALIDATION_ERROR); older answers used `path`.
  const errors = answer.body?.['errors'];
  const onModel =
    answer.status === 422 &&
    Array.isArray(errors) &&
    errors.some(error => {
      const item = error as { field?: unknown; path?: unknown } | null;
      return item?.field === 'deployment_id' || item?.path === 'deployment_id';
    });
  return onModel ? 'calibrationFlow.model.errors.invalid' : null;
}

/**
 * The model a picker starts on: there is never an empty choice while there are models.
 *
 * @param options the models of the picker
 * @param preferred the ids to start on, in order (e.g. the course default, the target)
 * @returns the first preferred id that is listed, else the first model, else ''
 */
export function startingModelId(
  options: readonly { id: string }[],
  ...preferred: (string | null | undefined)[]
): string {
  const listed = preferred.find(id => !!id && options.some(item => item.id === id));
  return listed ?? options[0]?.id ?? '';
}

/** Why a relaunch cannot reuse the model of a run. */
export type RelaunchRefusal = 'ModelsPending' | 'ModelUnknown' | 'ModelGone';

/**
 * The model a relaunch uses: the one of the run, while it is still offered. Never another one in
 * its place.
 *
 * @param model the model the run used, when known
 * @param options the models offered now
 * @param failed the list of models could not be read
 * @returns the model to relaunch with, or the reason there is none
 */
export function relaunchModelOf(
  model: string | undefined | null,
  options: readonly { id: string }[],
  failed: boolean,
): { id: string } | { refusal: RelaunchRefusal } {
  if (failed || options.length === 0) return { refusal: 'ModelsPending' };
  if (!model) return { refusal: 'ModelUnknown' };
  if (!options.some(item => item.id === model)) return { refusal: 'ModelGone' };
  return { id: model };
}

/**
 * @param options the models of the picker
 * @param modelId the model chosen
 * @param failed the list of models could not be read
 * @returns whether a model of the list is chosen; never when the list could not be read
 */
export function isModelChosen(
  options: readonly { id: string }[],
  modelId: string,
  failed: boolean,
): boolean {
  return !failed && options.some(item => item.id === modelId);
}
