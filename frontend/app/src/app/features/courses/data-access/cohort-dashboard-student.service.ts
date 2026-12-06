import { HttpContext, HttpResourceRef, HttpResourceRequest } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ApiResponse } from '../../../core/models/api-response.model';
import { AttendanceHistory, AttendanceSettings } from './attendance/attendance.models';
import { StudentXpTimeline } from './cohort-student-period';
import { XpWeekRange } from './cohort-xp-weeks';

/** The student whose numbers the summary tab shows, in the cohort of the tab. */
export interface StudentTarget {
  cohortId: string;
  /** User id of the student: the id Roadmap and Courses call `studentId`. */
  studentId: string;
}

/**
 * Path of the weekly XP of one student in Roadmap, relative to `environment.apiUrl`. Roadmap calls
 * the cohort `courseId`, so the id sent is the one of the cohort.
 *
 * @param cohortId cohort of the student
 * @param studentId user id of the student
 */
export const studentXpTimelineEndpoint = (cohortId: string, studentId: string): string =>
  `/roadmap/courses/${encodeURIComponent(cohortId)}/students/${encodeURIComponent(studentId)}/xp-timeline`;

/** Path of the attendance of one cohort in Courses. */
const attendanceEndpoint = (cohortId: string): string =>
  `/course/course-cohorts/${encodeURIComponent(cohortId)}/attendance`;

/** A read whose failure the block of the tab explains by itself, so the global toast stays quiet. */
function quietRead(url: string, params?: Record<string, string>): HttpResourceRequest {
  return {
    url,
    ...(params ? { params } : {}),
    context: new HttpContext().set(SKIP_ERROR_TOAST, true),
  };
}

/**
 * Reads what the summary tab shows of one student once it is filtered by them. Queries are
 * `httpResource`s that send nothing while their target is `undefined`; they must be created in an
 * injection context.
 */
@Injectable({ providedIn: 'root' })
export class CohortDashboardStudentService {
  private readonly http = inject(HttpGenericService);

  /**
   * Weekly XP of one student (Roadmap): the student, ADMIN, GESTOR or the professor who owns the
   * cohort; anyone else gets a 403, and a student not enrolled a 404. At most 53 weeks.
   *
   * @param target the student, or `undefined` while none is chosen
   * @param range first and last day to ask, both inclusive
   */
  xpTimelineResource(
    target: () => StudentTarget | undefined,
    range: () => XpWeekRange,
  ): HttpResourceRef<StudentXpTimeline | undefined> {
    return this.http.resource<StudentXpTimeline>(
      () => {
        const ref = target();
        if (!ref) {
          return undefined;
        }
        const { from, to } = range();
        return quietRead(studentXpTimelineEndpoint(ref.cohortId, ref.studentId), {
          granularity: 'week',
          from,
          to,
        });
      },
      { parse: raw => (raw as ApiResponse<StudentXpTimeline>).data },
    );
  }

  /**
   * Attendance history of the cohort (Courses), the same read the progress screen of a student
   * makes for the staff; the attendance of the chosen student is worked out from it.
   *
   * @param cohortId id of the cohort, or `undefined` while it is not needed
   */
  attendanceHistoryResource(
    cohortId: () => string | undefined,
  ): HttpResourceRef<AttendanceHistory | undefined> {
    return this.http.resource<AttendanceHistory>(() => {
      const id = cohortId();
      return id ? quietRead(`${attendanceEndpoint(id)}/history`) : undefined;
    });
  }

  /**
   * Attendance settings of the cohort (Courses), read for the value of each status. Courses
   * creates the default settings of a cohort on this read, so callers only ask for it when the
   * statuses are needed (the student has classes that count in the period).
   *
   * @param cohortId id of the cohort, or `undefined` while it is not needed
   */
  attendanceSettingsResource(
    cohortId: () => string | undefined,
  ): HttpResourceRef<AttendanceSettings | undefined> {
    return this.http.resource<AttendanceSettings>(() => {
      const id = cohortId();
      return id ? quietRead(`${attendanceEndpoint(id)}/settings`) : undefined;
    });
  }
}
