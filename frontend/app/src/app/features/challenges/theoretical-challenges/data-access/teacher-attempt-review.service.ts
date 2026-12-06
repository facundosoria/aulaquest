import type { HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService, withSkipErrorToast, skipErrorToast } from '../../../../core/http';
import {
  CourseAttemptItem,
  courseAttemptsEndpoint,
} from '../../data-access/submission-tracking.models';

import {
  TeacherAttemptReviewWire,
  TotalGradeRequest,
  TotalGradeResponse,
  teacherReviewEndpoint,
  teacherTotalGradeEndpoint,
} from './teacher-attempt-review';

/**
 * The professor's read and rectify calls for one delivered attempt. The review carries the history
 * of grade changes and the integrity alerts; the per-question change goes through
 * `ManualCorrectionService.settle` (`POST /corrections/{id}`), which already sends the optional
 * reason. Every error is left to the page, which shows it next to its field.
 */
@Injectable({ providedIn: 'root' })
export class TeacherAttemptReviewService {
  private readonly http = inject(HttpGenericService);

  /**
   * The professor's view of an attempt, as the back sends it; the page builds what it shows from it
   * (`buildTeacherReview`). It reloads when the attempt changes.
   * @param attemptId the attempt of the route; the request waits while it is empty
   * @returns the resource with the review
   */
  review(attemptId: () => string): HttpResourceRef<TeacherAttemptReviewWire | undefined> {
    return this.http.resource<TeacherAttemptReviewWire>(() => {
      const id = attemptId();
      // The attempt detail shows a failed read in its own error state.
      return id ? withSkipErrorToast(teacherReviewEndpoint(id)) : undefined;
    });
  }

  /**
   * Every attempt of the challenge in the course, to offer the other attempts of the same student.
   * The page filters it by student; a failure only hides the switcher, so no toast.
   * @param scope the course and the challenge; the request waits until both are there
   * @returns the resource with the attempts of the whole course
   */
  courseAttempts(
    scope: () => { cohortId?: string; challengeId?: string },
  ): HttpResourceRef<CourseAttemptItem[] | undefined> {
    return this.http.resource<CourseAttemptItem[]>(() => {
      const { cohortId, challengeId } = scope();
      return cohortId && challengeId
        ? { url: courseAttemptsEndpoint(cohortId, challengeId), context: skipErrorToast() }
        : undefined;
    });
  }

  /**
   * Sets the total grade of an attempt by hand (`POST /attempts/{id}/teacher-total-grade`). The grade
   * goes in the scale of the questionnaire, not on 100. A blank reason is left out: it is optional.
   * The page shows the error next to the field it names.
   * @param attemptId the delivered attempt
   * @param grade the total in the scale of the questionnaire (10 or 100), up to 2 decimals
   * @param reason what the change is about, optional, at most 2000 characters
   * @returns the grade in force, its revision, the audit row and whether it changed
   */
  setTotalGrade(
    attemptId: string,
    grade: number,
    reason?: string | null,
  ): Observable<TotalGradeResponse> {
    const trimmed = reason?.trim() ?? '';
    const body: TotalGradeRequest = trimmed ? { grade, reason: trimmed } : { grade };
    return this.http.post<TotalGradeResponse, TotalGradeRequest>(
      teacherTotalGradeEndpoint(attemptId),
      body,
      { context: skipErrorToast() },
    );
  }
}
