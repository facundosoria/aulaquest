import { HttpHeaders } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { ActiveCalibration, CalibrationRun, failureAnswer } from './calibration.models';
import {
  CalibrationDraft,
  CalibrationLimits,
  CalibrationVerification,
  DRAFT_BASELINE,
  DraftSelection,
  VERIFICATION_ERROR_CODES,
  VerificationErrorCode,
} from './calibration-verification.models';
import { CalibrationResource, coursePath, QUIET_WIRE, safe } from './course-calibration-api';

/**
 * @param idempotencyKey the key of the write's intent
 * @returns the wire options of a write that llm-service correlates and replays: Idempotency-Key
 *   plus an X-Request-Id (the Gateway keeps its own when it already set one)
 */
function correlated(idempotencyKey: string): typeof QUIET_WIRE & { headers: HttpHeaders } {
  return {
    ...QUIET_WIRE,
    headers: new HttpHeaders({
      'Idempotency-Key': idempotencyKey,
      'X-Request-Id': crypto.randomUUID(),
    }),
  };
}

/**
 * @param failure an HTTP failure of the verification or reactivation endpoints
 * @returns its stable code when the screens explain it, or null
 */
export function verificationErrorCode(failure: unknown): VerificationErrorCode | null {
  const code = failureAnswer(failure)?.body?.['code'];
  return typeof code === 'string' && (VERIFICATION_ERROR_CODES as readonly string[]).includes(code)
    ? (code as VerificationErrorCode)
    : null;
}

/**
 * Checks the active calibration again (manual verification), follows that check, and brings back
 * an earlier approved calibration of the course (reactivation). Every write carries a reason.
 */
@Injectable({ providedIn: 'root' })
export class CourseCalibrationVerificationService {
  private readonly http = inject(HttpGenericService);

  /** Asks llm-service to verify the active calibration of the course now. */
  trigger(
    courseId: string,
    reason: string,
    idempotencyKey: string,
  ): Observable<CalibrationVerification> {
    return this.http.post<CalibrationVerification>(
      `${coursePath(courseId)}/calibration-verifications`,
      { reason },
      correlated(idempotencyKey),
    );
  }

  /** @param ids course cohort and verification, or undefined to stay idle */
  verificationResource(
    ids: () => { courseId: string; verificationId: string } | undefined,
  ): CalibrationResource<CalibrationVerification> {
    return safe(
      this.http.resource<CalibrationVerification>(() => {
        const value = ids();
        return value
          ? {
              url: `${coursePath(value.courseId)}/calibration-verifications/${encodeURIComponent(value.verificationId)}`,
              context: QUIET_WIRE.context,
            }
          : undefined;
      }),
    );
  }

  /** Makes an earlier PASSED run of the course its active calibration again. */
  reactivate(
    courseId: string,
    runId: string,
    reason: string,
    idempotencyKey: string,
  ): Observable<ActiveCalibration> {
    return this.http.post<ActiveCalibration>(
      `${coursePath(courseId)}/calibrations/${encodeURIComponent(runId)}/reactivate`,
      { reason },
      correlated(idempotencyKey),
    );
  }

  /** @param courseId course cohort, or undefined to stay idle */
  limitsResource(courseId: () => string | undefined): CalibrationResource<CalibrationLimits> {
    return safe(
      this.http.resource<CalibrationLimits>(() => {
        const id = courseId();
        return id
          ? { url: `${coursePath(id)}/calibration-limits`, context: QUIET_WIRE.context }
          : undefined;
      }),
    );
  }
}

/**
 * Draft-backed calibration of a course: the teacher picks the resources over several steps, the
 * draft keeps them on the server (with its revision as the optimistic lock) and a run starts from
 * it once. Skills are attached as Markdown files.
 */
@Injectable({ providedIn: 'root' })
export class CourseCalibrationDraftsService {
  private readonly http = inject(HttpGenericService);

  private path(courseId: string, draftId?: string): string {
    const base = `${coursePath(courseId)}/calibration-drafts`;
    return draftId ? `${base}/${encodeURIComponent(draftId)}` : base;
  }

  create(
    courseId: string,
    selection: DraftSelection,
    idempotencyKey: string,
  ): Observable<CalibrationDraft> {
    return this.http.post<CalibrationDraft>(
      this.path(courseId),
      { baseline: DRAFT_BASELINE, selection },
      correlated(idempotencyKey),
    );
  }

  /** @param ids course cohort and draft, or undefined to stay idle */
  draftResource(
    ids: () => { courseId: string; draftId: string } | undefined,
  ): CalibrationResource<CalibrationDraft> {
    return safe(
      this.http.resource<CalibrationDraft>(() => {
        const value = ids();
        return value
          ? { url: this.path(value.courseId, value.draftId), context: QUIET_WIRE.context }
          : undefined;
      }),
    );
  }

  /** @param ids course cohort and draft, or undefined to stay idle */
  resourcesResource(
    ids: () => { courseId: string; draftId: string } | undefined,
  ): CalibrationResource<DraftSelection> {
    return safe(
      this.http.resource<DraftSelection>(() => {
        const value = ids();
        return value
          ? {
              url: `${this.path(value.courseId, value.draftId)}/resources`,
              context: QUIET_WIRE.context,
            }
          : undefined;
      }),
    );
  }

  /** Replaces the selected resources; `revision` is the optimistic lock (409 when stale). */
  updateResources(
    courseId: string,
    draftId: string,
    revision: number,
    selection: DraftSelection,
    idempotencyKey: string,
  ): Observable<CalibrationDraft> {
    return this.http.patch<CalibrationDraft>(
      `${this.path(courseId, draftId)}/resources`,
      { revision, baseline: DRAFT_BASELINE, selection },
      correlated(idempotencyKey),
    );
  }

  /** Attaches a Markdown skill to the draft (413 when it exceeds the calibration limits). */
  attachSkill(
    courseId: string,
    draftId: string,
    revision: number,
    file: File,
    idempotencyKey: string,
  ): Observable<{ skill_version_id: string; revision: number }> {
    const body = new FormData();
    body.append('file', file, file.name);
    body.append('revision', String(revision));
    return this.http.post<{ skill_version_id: string; revision: number }>(
      `${this.path(courseId, draftId)}/skills`,
      body,
      correlated(idempotencyKey),
    );
  }

  /** Starts the run of the draft; the draft is consumed and cannot start another one. */
  startRun(courseId: string, draftId: string, idempotencyKey: string): Observable<CalibrationRun> {
    return this.http.post<CalibrationRun>(
      `${this.path(courseId, draftId)}/runs`,
      null,
      correlated(idempotencyKey),
    );
  }
}
