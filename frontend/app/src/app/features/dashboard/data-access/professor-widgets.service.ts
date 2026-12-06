import { Injectable, ResourceRef, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { Observable, catchError, from, map, mergeMap, of, timeout, toArray } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { HttpGenericService, skipErrorToast } from '../../../core/http';
import type { PublicProfile } from '../../../core/models/auth.model';
import type { TeacherPanelResponse } from '../../admin/data-access/reports.models';
import { teacherPanelEndpoint } from '../../admin/slices/16-teacher-panel/data-access/teacher-panel.models';
import type { EnrollmentPageResponse } from '../../courses/data-access/enrollment.models';
import { RoadmapDataPort } from '../../roadmap/data-access/roadmap/roadmap-data.port';
import type { Roadmap } from '../../roadmap/data-access/roadmap/roadmap.models';
import { AtRiskEntry, mostAtRisk } from './professor-widgets';

/** A read slower than this leaves its course out: it cannot hold the board back. */
const READ_TIMEOUT_MS = 10000;
/** Courses read at the same time, as in the overview: more queued past the timeout. */
const COURSES_AT_ONCE = 2;

/** One course the widgets read, by id and display name. */
export interface WidgetCourse {
  readonly id: string;
  readonly name: string;
}

/**
 * Reads of the professor widgets that the course overview does not make. Each one runs only while
 * its widget is on the board (`undefined` courses means "not now"), two courses at a time, and a
 * course whose read fails or answers 403 is left out without breaking the rest.
 *
 * Provided by the professor home: the roadmap port comes from the dashboard route.
 */
@Injectable()
export class ProfessorWidgetsService {
  private readonly http = inject(HttpGenericService);
  private readonly roadmapData = inject(RoadmapDataPort);

  /** Roadmap of each course: challenge names, closing dates. `null` for a course not read. */
  roadmaps(
    courses: () => readonly WidgetCourse[] | undefined,
  ): ResourceRef<ReadonlyMap<string, Roadmap | null> | undefined> {
    return rxResource({
      params: () => courses(),
      stream: ({ params }) =>
        this.perCourse(params, course =>
          this.roadmapData.getRoadmap(course.id, undefined, { quiet: true }),
        ),
    });
  }

  /**
   * Students at risk (RED or YELLOW) of every course, from each course's teacher report; `null`
   * when no course could be read, so the widget says so instead of showing nobody at risk.
   */
  atRisk(
    courses: () => readonly WidgetCourse[] | undefined,
  ): ResourceRef<readonly AtRiskEntry[] | null | undefined> {
    return rxResource({
      params: () => courses(),
      stream: ({ params }) =>
        this.perCourse(params, course =>
          this.http.get<TeacherPanelResponse>(teacherPanelEndpoint(course.id), {
            context: skipErrorToast(),
          }),
        ).pipe(
          map(panels =>
            [...panels.values()].every(panel => panel === null)
              ? null
              : mostAtRisk(
                  params.flatMap(course => {
                    const panel = panels.get(course.id);
                    return (panel?.students ?? []).map(student => ({
                      courseId: course.id,
                      course: course.name,
                      student,
                      maxLives: panel?.livesConfig?.maxLives ?? null,
                    }));
                  }),
                  Infinity,
                ),
          ),
        ),
    });
  }

  /** Names of the students the widget shows (only those), by student id. */
  names(
    entries: () => readonly AtRiskEntry[] | undefined,
  ): ResourceRef<ReadonlyMap<string, string> | undefined> {
    return rxResource({
      params: () => entries(),
      stream: ({ params }) =>
        from(params).pipe(
          mergeMap(
            entry =>
              this.quiet(
                this.http.get<PublicProfile>(
                  API.profileInCohort(entry.student.studentId, entry.courseId),
                  { context: skipErrorToast() },
                ),
              ).pipe(
                map(profile => [
                  entry.student.studentId,
                  profile ? `${profile.firstNames} ${profile.lastNames}`.trim() : null,
                ]),
              ),
            COURSES_AT_ONCE,
          ),
          toArray(),
          map(pairs => new Map(pairs.filter((pair): pair is [string, string] => !!pair[1]))),
        ),
    });
  }

  /** When the oldest pending enrollment request of each course arrived. */
  oldestRequests(
    courses: () => readonly WidgetCourse[] | undefined,
  ): ResourceRef<ReadonlyMap<string, Date | null> | undefined> {
    return rxResource({
      params: () => courses(),
      stream: ({ params }) =>
        this.perCourse(params, course =>
          this.http
            .get<EnrollmentPageResponse>(
              `/course/course-cohorts/${encodeURIComponent(course.id)}/enrollments`,
              { params: { status: 'PENDING', page: '0', size: '50' }, context: skipErrorToast() },
            )
            .pipe(
              map(page => {
                const times = page.content
                  .map(enrollment => Date.parse(enrollment.createdAt))
                  .filter(time => !Number.isNaN(time));
                return times.length ? new Date(Math.min(...times)) : null;
              }),
            ),
        ),
    });
  }

  /** Reads every course, two at a time; a failed or slow course is `null`. */
  private perCourse<T>(
    courses: readonly WidgetCourse[],
    read: (course: WidgetCourse) => Observable<T>,
  ): Observable<Map<string, T | null>> {
    return from(courses).pipe(
      mergeMap(
        course => this.quiet(read(course)).pipe(map(value => [course.id, value] as const)),
        COURSES_AT_ONCE,
      ),
      toArray(),
      map(entries => new Map(entries)),
    );
  }

  private quiet<T>(read: Observable<T>): Observable<T | null> {
    return read.pipe(
      timeout(READ_TIMEOUT_MS),
      catchError(() => of(null)),
    );
  }
}
