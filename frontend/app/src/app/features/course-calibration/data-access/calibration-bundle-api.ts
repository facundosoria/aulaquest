import { HttpHeaders } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, switchMap } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { CalibrationRun } from './calibration.models';
import {
  BundleCreated,
  BundleValidation,
  DraftResources,
  DraftSkillAttached,
  ReviewSaved,
  SkillSelectionItem,
} from './calibration-bundle.models';
import { CalibrationResource, coursePath, QUIET_WIRE, safe } from './course-calibration-api';

/**
 * What the teacher chose to calibrate: the whole course or one challenge of it. The choice rules
 * over what the file says about itself, and a file for another target is answered with 422.
 */
export type BundleTarget = { challengeId: string } | 'COURSE';

/** @returns the query the server reads the chosen target from (nothing when none was chosen) */
function targetParams(target: BundleTarget | undefined): Record<string, string> | undefined {
  if (!target) return undefined;
  return target === 'COURSE' ? { kind: 'COURSE' } : { challenge_id: target.challengeId };
}

/**
 * The bundle the teacher's agent builds: download the package that explains it, check the file
 * (nothing is saved) and load it as a draft. The JSON goes out with the casing the agent wrote, so
 * the wire options skip the case converter.
 */
@Injectable({ providedIn: 'root' })
export class CourseCalibrationBundleService {
  private readonly http = inject(HttpGenericService);

  /**
   * The zip the agent reads to build a bundle (`GET /calibration-package`). The names go along so
   * the package already says which course and challenge it is for.
   */
  downloadPackage(
    courseId: string,
    challengeId?: string,
    names?: { courseName?: string; challengeTitle?: string },
  ): Observable<Blob> {
    const params: Record<string, string> = {};
    if (challengeId) params['challenge_id'] = challengeId;
    if (names?.courseName) params['course_name'] = names.courseName;
    if (challengeId && names?.challengeTitle) params['challenge_title'] = names.challengeTitle;
    return this.http.getBlob(`${coursePath(courseId)}/calibration-package`, {
      ...QUIET_WIRE,
      params: Object.keys(params).length > 0 ? params : undefined,
    });
  }

  /**
   * Checks the bundle against what the teacher chose to calibrate and returns its errors and
   * warnings with their paths. Saves nothing.
   */
  validate(courseId: string, bundle: unknown, target?: BundleTarget): Observable<BundleValidation> {
    return this.http.post<BundleValidation>(
      `${coursePath(courseId)}/calibration-bundles:validate`,
      bundle,
      { ...QUIET_WIRE, params: targetParams(target) },
    );
  }

  /** Loads the bundle as a draft; the key makes a retry replay the same draft. */
  create(
    courseId: string,
    bundle: unknown,
    idempotencyKey: string,
    target?: BundleTarget,
  ): Observable<BundleCreated> {
    return this.http.post<BundleCreated>(`${coursePath(courseId)}/calibration-bundles`, bundle, {
      ...QUIET_WIRE,
      params: targetParams(target),
      headers: new HttpHeaders({
        'Idempotency-Key': idempotencyKey,
        'X-Request-Id': crypto.randomUUID(),
      }),
    });
  }

  /** What the draft selected: its rubric, its test cases and its skills. */
  resourcesResource(
    ids: () => { courseId: string; draftId: string } | undefined,
  ): CalibrationResource<DraftResources> {
    return safe(
      this.http.resource<DraftResources>(() => {
        const value = ids();
        return value
          ? {
              url: `${draftPath(value.courseId, value.draftId)}/resources`,
              context: QUIET_WIRE.context,
            }
          : undefined;
      }),
    );
  }

  /** Attaches a Markdown skill file to the draft; the key makes a retry replay the same skill. */
  attachSkill(
    courseId: string,
    draftId: string,
    file: File,
    idempotencyKey: string,
  ): Observable<DraftSkillAttached> {
    const body = new FormData();
    body.append('file', file, file.name);
    return this.http.post<DraftSkillAttached, FormData>(
      `${draftPath(courseId, draftId)}/skills`,
      body,
      { ...QUIET_WIRE, headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }) },
    );
  }

  /**
   * Replaces the skills of the draft with the ones given (an empty list clears them). The revision
   * is read right before, so the write never fights a draft the teacher just changed here; a
   * selection past the size limits answers 422 `LLM_SKILL_CONTEXT_LIMIT`.
   */
  replaceSkills(
    courseId: string,
    draftId: string,
    skills: readonly SkillSelectionItem[],
    idempotencyKey: string,
  ): Observable<{ revision: number }> {
    return this.http
      .get<{ revision: number }>(draftPath(courseId, draftId), QUIET_WIRE)
      .pipe(
        switchMap(draft =>
          this.http.put<{ revision: number }>(
            `${draftPath(courseId, draftId)}/skills`,
            { revision: draft.revision, skills },
            { ...QUIET_WIRE, headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }) },
          ),
        ),
      );
  }

  /** The revision of the draft, which every save of the review sends back to the server. */
  readDraft(courseId: string, draftId: string): Observable<{ revision: number }> {
    return this.http.get<{ revision: number }>(draftPath(courseId, draftId), QUIET_WIRE);
  }

  /**
   * Saves the criteria of the draft (`PUT .../review/rubric`): name, description, weight and levels
   * of each one. A save with an old revision answers 409; a field out of bounds, 422 with one
   * error per field. The answer carries the new revision of the draft.
   */
  saveRubric(
    courseId: string,
    draftId: string,
    revision: number,
    dimensions: readonly unknown[],
  ): Observable<ReviewSaved> {
    return this.http.put<ReviewSaved>(
      `${draftPath(courseId, draftId)}/review/rubric`,
      { revision, dimensions },
      { ...QUIET_WIRE, headers: new HttpHeaders({ 'X-Request-Id': crypto.randomUUID() }) },
    );
  }

  /**
   * Saves a test case of the draft (`PUT .../review/cases/{id}`): the conversation, the scores
   * and their justifications. Same answers as {@link saveRubric}.
   */
  saveCase(
    courseId: string,
    draftId: string,
    caseId: string,
    revision: number,
    content: unknown,
  ): Observable<ReviewSaved> {
    return this.http.put<ReviewSaved>(
      `${draftPath(courseId, draftId)}/review/cases/${encodeURIComponent(caseId)}`,
      { revision, ...(content as Record<string, unknown>) },
      { ...QUIET_WIRE, headers: new HttpHeaders({ 'X-Request-Id': crypto.randomUUID() }) },
    );
  }

  /**
   * Calibrates from the draft (202: the run is queued). The key belongs to one press of the
   * button, so a retry after a lost answer replays the same run instead of starting another.
   */
  startRun(
    courseId: string,
    draftId: string,
    idempotencyKey: string,
    deploymentId: string,
  ): Observable<CalibrationRun> {
    return this.http.post<CalibrationRun>(
      `${draftPath(courseId, draftId)}/runs`,
      { deployment_id: deploymentId },
      {
        ...QUIET_WIRE,
        headers: new HttpHeaders({
          'Idempotency-Key': idempotencyKey,
          'X-Request-Id': crypto.randomUUID(),
        }),
      },
    );
  }
}

const draftPath = (courseId: string, draftId: string): string =>
  `${coursePath(courseId)}/calibration-drafts/${encodeURIComponent(draftId)}`;
