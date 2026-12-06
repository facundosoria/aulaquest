import { failureAnswer } from './calibration.models';

/**
 * Wire types of the calibration bundle that the teacher's agent builds (`CourseCalibrationBundleController`
 * of llm-service). Fields are snake_case, as the backend sends them.
 */

/** An error or a warning of the bundle, with the JSON pointer of the field that causes it. */
export interface BundleIssue {
  /** For example `/dimensions/0/weight`: paste it to the agent to fix the file. */
  path: string;
  message: string;
  /** Coverage issues carry their code and the gap per criterion, to say it in words. */
  code?: string;
  params?: {
    criterion?: string;
    missing?: Partial<Record<'LOW' | 'MEDIUM' | 'HIGH', number>>;
    /** `BUNDLE_TARGET_MISMATCH`: what the file is for and what the teacher chose, by id. */
    file_kind?: 'COURSE' | 'CHALLENGE';
    file_challenge_id?: string | null;
    target_kind?: 'COURSE' | 'CHALLENGE';
    target_challenge_id?: string | null;
  };
}

/** `POST /calibration-bundles:validate`: 200 also when the bundle is invalid. */
export interface BundleValidation {
  valid: boolean;
  errors: BundleIssue[];
  warnings: BundleIssue[];
}

/** `POST /calibration-bundles`: 201 with what was created as a draft. */
export interface BundleCreated {
  draft_id: string;
  rubric_version_id: string;
  golden_set_version_id: string;
  skill_version_ids: string[];
  warnings: BundleIssue[];
}

/** The `errors` of a 422 of the create endpoint, read from the ProblemDetail. */
export function bundleIssuesOf(failure: unknown): BundleIssue[] {
  const raw = (failure as { error?: { errors?: unknown } } | null)?.error?.errors;
  const errors = Array.isArray(raw) ? raw : failureAnswer(failure)?.body?.['errors'];
  if (!Array.isArray(errors)) return [];
  return errors.flatMap((item: unknown): BundleIssue[] => {
    if (typeof item !== 'object' || item === null) return [];
    const issue = item as Record<string, unknown>;
    if (typeof issue['path'] === 'string' && typeof issue['message'] === 'string') {
      return [item as BundleIssue];
    }
    // The ProblemDetail of the create endpoint: `field`, `code` and the message inside `params`.
    const { message, ...params } = (issue['params'] ?? {}) as Record<string, unknown>;
    if (typeof issue['field'] !== 'string' || typeof message !== 'string') return [];
    return [
      {
        path: issue['field'],
        message,
        ...(typeof issue['code'] === 'string' ? { code: issue['code'] } : {}),
        ...(Object.keys(params).length > 0 ? { params } : {}),
      },
    ];
  });
}

/** What a draft of calibration selected (`GET /calibration-drafts/{id}/resources`). */
export interface DraftResources {
  rubric_version_id?: string;
  golden_set_version_id?: string;
  challenge_id?: string;
  skill_version_ids?: string[];
}

/** `PUT /calibration-drafts/{id}/review/...`: the new revision of the draft after a save. */
export interface ReviewSaved {
  revision: number;
  warnings: { path: string; code: string; message: string }[];
}

/** `POST /calibration-drafts/{id}/skills`: the skill that was attached to the draft. */
export interface DraftSkillAttached {
  skill_version_id: string;
  revision: number;
}

/** One skill of the draft's selection: a catalog key (its latest version) or an exact version. */
export type SkillSelectionItem = { skill_key: string } | { skill_version_id: string };

/** Where a reference score of a case comes from (`score_sources` of the golden set case). */
export type ScoreSource = 'TEACHER' | 'TARGET' | 'MODEL_ACCEPTED';
