import { HttpErrorResponse } from '@angular/common/http';

import { ApiError, httpStatusOf } from '../../../../../core/models/problem-details.model';
import {
  BASE_GUIDE_FLOOR_CONFIRMATION_REQUIRED,
  BASE_GUIDE_VERSION_CONFLICT,
  BaseGuideDiffLineType,
  BaseGuideSource,
} from './evaluator-base-guide.models';

/** What went wrong when saving or going back to a version, in the terms the screen acts on. */
export type BaseGuideFailureKind =
  | 'versionConflict'
  | 'floorConfirmation'
  | 'invalidText'
  | 'invalidReason'
  | 'invalid'
  | 'forbidden'
  | 'network'
  | 'server';

/** The `code` of the problem, whether the interceptor already wrapped the failure or not. */
function codeOf(error: unknown): string | null {
  if (error instanceof ApiError) return error.code;
  if (error instanceof HttpErrorResponse) {
    const code = (error.error as { code?: unknown } | null)?.code;
    return typeof code === 'string' ? code : null;
  }
  return null;
}

/** Fields of a validation problem that map to a field of the editor. */
function failedFields(error: unknown): { text: boolean; reason: boolean } {
  const fields =
    error instanceof ApiError ? error.errors.map(item => item.field.toLowerCase()) : [];
  return {
    text: fields.some(field => field.includes('text')),
    reason: fields.some(field => field.includes('reason')),
  };
}

/**
 * Sorts a failed request into what the screen has to do about it. The server's own text is never
 * read: every message the person sees comes from the dictionary.
 *
 * @param error what the request failed with
 * @returns the kind of failure
 */
export function classifyBaseGuideFailure(error: unknown): BaseGuideFailureKind {
  const status = httpStatusOf(error);
  const code = codeOf(error);
  if (status === 409 && code === BASE_GUIDE_VERSION_CONFLICT) return 'versionConflict';
  if (status === 409 && code === BASE_GUIDE_FLOOR_CONFIRMATION_REQUIRED) return 'floorConfirmation';
  if (status === 400 || status === 422 || status === 409) {
    const fields = failedFields(error);
    if (fields.text && !fields.reason) return 'invalidText';
    if (fields.reason && !fields.text) return 'invalidReason';
    return 'invalid';
  }
  if (status === 401 || status === 403) return 'forbidden';
  if (status === null || status === 0) return 'network';
  return 'server';
}

/** Dictionary key (under `admin.llm.baseGuide`) of the message for each failure. */
export const BASE_GUIDE_FAILURE_KEYS: Readonly<Record<BaseGuideFailureKind, string>> = {
  versionConflict: 'errors.versionConflict',
  floorConfirmation: 'errors.floorConfirmation',
  invalidText: 'errors.invalidText',
  invalidReason: 'errors.invalidReason',
  invalid: 'errors.invalid',
  forbidden: 'errors.forbidden',
  network: 'errors.network',
  server: 'errors.server',
};

/** Dictionary key (under `admin.llm.baseGuide`) of the label of each origin. */
export const BASE_GUIDE_SOURCE_KEYS: Readonly<Record<BaseGuideSource, string>> = {
  PLATFORM: 'history.source.platform',
  ORGANIZATION: 'history.source.organization',
  REVERT: 'history.source.revert',
};

/** What a line of the comparison looks like: mark, screen-reader text key and style. */
export interface BaseGuideDiffLineStyle {
  readonly mark: string;
  readonly labelKey: string;
  readonly cssClass: string;
}

export const BASE_GUIDE_DIFF_STYLES: Readonly<
  Record<BaseGuideDiffLineType, BaseGuideDiffLineStyle>
> = {
  SAME: { mark: ' ', labelKey: 'diff.same', cssClass: 'is-same' },
  ADDED: { mark: '+', labelKey: 'diff.added', cssClass: 'is-added' },
  REMOVED: { mark: '−', labelKey: 'diff.removed', cssClass: 'is-removed' },
};
