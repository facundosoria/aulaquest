import { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { skipErrorToast } from '../../../../core/interceptors/auth.interceptor';

import {
  AdjustedTotalGrade,
  RecalculationConflict,
  ResolveTotalGradeConflictRequest,
  TotalGradeChoice,
  TotalGradeConflict,
} from './recalculation-conflicts.models';
import { CORRECTIONS_PATH } from './manual-correction.service';

/** The manual total grades a recalculation contradicts, one row per attempt (O-6). */
export const TOTAL_GRADE_CONFLICTS_PATH = `${CORRECTIONS_PATH}/total-grade-conflicts`;

/** The manual scores above the maximum a recalculation gives them (HU53, INCOMPATIBLE). */
export const RECALCULATION_CONFLICTS_PATH = `${CORRECTIONS_PATH}/recalculation-conflicts`;

/**
 * Builds the endpoint that resolves the total-grade conflict of one attempt (O-6).
 * @param attemptId the attempt, as the conflict list returned it (`attempt_id`)
 * @returns the `POST /attempts/{attemptId}/total-grade-conflict` endpoint
 */
export const totalGradeConflictEndpoint = (attemptId: string): string =>
  `/theoretical-challenge/attempts/${encodeURIComponent(attemptId)}/total-grade-conflict`;

/**
 * A conflicts endpoint for one course, or for no course when none is given.
 * @param path the endpoint
 * @param cohortId the course, or empty
 * @returns the endpoint with its `cohortId` query
 */
const inCourse = (path: string, cohortId: string): string =>
  cohortId ? `${path}?cohortId=${encodeURIComponent(cohortId)}` : path;

/**
 * The professor's recalculation conflicts (O-6 and HU53). Both lists are anonymous: they carry no
 * student and no attempt beyond the id that resolves each row.
 */
@Injectable({ providedIn: 'root' })
export class RecalculationConflictsService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * The manual total grades in conflict with a recalculation, for the professor's contents. The
   * course is a parameter of the caller, not state of this root service (QA H-02): without one the
   * backend only answers the quizzes outside any course.
   * @param cohortId the course to read, or empty for none; read again when it changes
   * @returns the resource with the conflicts
   */
  totalGradesFor(cohortId: () => string): HttpResourceRef<TotalGradeConflict[] | undefined> {
    return this.httpService.resource<TotalGradeConflict[]>(() => ({
      url: inCourse(TOTAL_GRADE_CONFLICTS_PATH, cohortId()),
      context: skipErrorToast(),
    }));
  }

  /**
   * The manual scores above the maximum a recalculation gives them.
   * @param cohortId the course to read, or empty for none; read again when it changes
   * @returns the resource with the conflicts
   */
  pointsConflictsFor(cohortId: () => string): HttpResourceRef<RecalculationConflict[] | undefined> {
    return this.httpService.resource<RecalculationConflict[]>(() => ({
      url: inCourse(RECALCULATION_CONFLICTS_PATH, cohortId()),
      context: skipErrorToast(),
    }));
  }

  /**
   * Keeps the manual grade or moves it to the calculated one. The page shows the failure itself,
   * so the global toast stays quiet.
   * @param attemptId the attempt in conflict
   * @param choice `KEEP_MANUAL` to keep the grade typed by hand, `USE_CALCULATED` to move it
   * @returns the grade in force after the decision
   */
  resolveTotalGrade(attemptId: string, choice: TotalGradeChoice): Observable<AdjustedTotalGrade> {
    const body: ResolveTotalGradeConflictRequest = { choice };
    return this.httpService.post<AdjustedTotalGrade, ResolveTotalGradeConflictRequest>(
      totalGradeConflictEndpoint(attemptId),
      body,
      { context: skipErrorToast() },
    );
  }
}
