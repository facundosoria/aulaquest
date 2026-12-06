import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';

import { catchError, forkJoin, map, of, switchMap, type Observable } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericIcon,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { StatusView, statusView } from '../../../../core/ui/status/status-tone';
import { CohortStatus, MyCohortSummary } from '../../../courses/data-access/course-cohort.models';
import { cohortDisplayName } from '../../../courses/data-access/cohort-settings.models';
import { CoursesService } from '../../../courses/data-access/courses.service';
import { isSessionFailure } from '../../data-access/load-failure';
import {
  countableActivityCountOf,
  type CourseOverview,
} from '../../data-access/roadmap/roadmap.models';
import { RoadmapDataPort } from '../../data-access/roadmap/roadmap-data.port';

/** Statuses the teacher list reads, in the order they are shown. */
const COHORT_STATUS_ORDER: readonly CohortStatus[] = ['ACTIVE', 'DRAFT', 'ARCHIVED'];

/** A course of the teacher with the size of its roadmap and its Courses lifecycle status. */
interface TeacherCourse extends CourseOverview {
  status: CohortStatus;
}

/** Whether a roadmap read failed because the course has no roadmap yet (the only "really 0"). */
function isMissingRoadmap(err: unknown): boolean {
  return typeof err === 'object' && err !== null && 'status' in err && err.status === 404;
}

/**
 * Teacher home: the teacher's courses with the size of their roadmap, taken from Courses
 * (Topic 02) — active, draft and archived. An active or draft course links to its roadmap map
 * (`/roadmap/teacher/course/:id`); an archived one is listed read-only. Courses are created in
 * Courses, so this screen never creates nor removes them.
 */
@Component({
  selector: 'app-teacher-home-page',
  standalone: true,
  imports: [
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericIcon,
    GenericSpinner,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './teacher-home-page.component.html',
  styleUrl: './teacher-home-page.component.css',
})
export class TeacherHomePageComponent {
  private readonly coursesService = inject(CoursesService);
  private readonly port = inject(RoadmapDataPort);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  /** The badge catalogue asks `roadmap.badges.read`, which the GESTOR pack does not hold. */
  protected readonly permissions = inject(PermissionsService);

  /** Teacher's courses with the real size of their roadmap. */
  readonly courses = signal<TeacherCourse[]>([]);

  /** Whether the course list is loading, loaded, or failed to load. */
  readonly loadState = signal<'loading' | 'ready' | 'error'>('loading');

  /** Whether the list failed because the session is gone, so the message says to sign in again. */
  readonly sessionFailed = signal(false);

  constructor() {
    this.load();
  }

  /**
   * (Re)loads the teacher's courses. The courses come from Courses (Topic 02): the roadmap
   * port's `listCourses()` answers 501 on purpose, so the list is read from `/course` instead.
   * Active, draft and archived cohorts are merged and each one is completed with the real size
   * of its roadmap (one `getRoadmap` call per course — a course without roadmap shows 0).
   */
  load(): void {
    this.loadState.set('loading');
    forkJoin(
      COHORT_STATUS_ORDER.map(status =>
        this.coursesService.getMyCohorts(status, undefined, { quiet: true }),
      ),
    )
      .pipe(
        map(groups => dedupeById(groups.flat())),
        switchMap(cohorts =>
          cohorts.length === 0 ? of([]) : forkJoin(cohorts.map(cohort => this.overviewOf(cohort))),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: courses => {
          this.courses.set(courses);
          this.loadState.set('ready');
        },
        error: (error: unknown) => {
          this.courses.set([]);
          this.sessionFailed.set(isSessionFailure(error));
          this.loadState.set('error');
        },
      });
  }

  private overviewOf(cohort: MyCohortSummary): Observable<TeacherCourse> {
    const base = {
      courseCohortId: cohort.id,
      name: cohortDisplayName(cohort),
      status: cohort.status,
    };
    // Quiet: a course without roadmap (404) is "0 units", and any other failure is the row's own
    // alert with a retry, so the global toast would only repeat it or contradict it.
    return this.port.getRoadmap(cohort.id, undefined, { quiet: true }).pipe(
      map(roadmap => ({
        ...base,
        sections: roadmap.sections.length,
        nodes: countableActivityCountOf(roadmap.sections),
        firstBiome: roadmap.sections[0]?.biome,
      })),
      // A course without a roadmap yet is really empty; any other failure must not read as "0".
      catchError((err: unknown) =>
        of(
          isMissingRoadmap(err)
            ? { ...base, sections: 0, nodes: 0 }
            : { ...base, sections: 0, nodes: 0, loadFailed: true },
        ),
      ),
    );
  }

  protected isArchived(course: TeacherCourse): boolean {
    return course.status === 'ARCHIVED';
  }

  protected statusLabel(status: CohortStatus): string {
    const key = `courses.status.${status}`;
    return this.i18n.has(key) ? key : status;
  }

  /** Tone, appearance and icon of the course badge: a current course is done, the rest idle (§12). */
  protected statusBadge(status: CohortStatus): StatusView {
    return statusView(status === 'ACTIVE' ? 'done' : 'idle');
  }
}

/** Keeps the first occurrence of every cohort, preserving the status order. */
function dedupeById(cohorts: MyCohortSummary[]): MyCohortSummary[] {
  const seen = new Map<string, MyCohortSummary>();
  for (const cohort of cohorts) {
    if (!seen.has(cohort.id)) {
      seen.set(cohort.id, cohort);
    }
  }
  return [...seen.values()];
}
