import {
  Injectable,
  Injector,
  ResourceRef,
  Signal,
  computed,
  inject,
  runInInjectionContext,
  untracked,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { PermissionsService } from '../../../core/services/permissions.service';

import { CourseCohortDetail } from '../../courses/data-access/cohort-detail.models';
import { CohortRole } from '../../courses/data-access/course-cohort.models';
import { cohortDisplayName } from '../../courses/data-access/cohort-settings.models';
import { CoursesService } from '../../courses/data-access/courses.service';

import { isCohortClosed } from './catalog-manage-eligibility';

/** What the market hub knows about a course, from its cohort. */
interface CourseContext {
  readonly name: string;
  readonly endDate: string;
  readonly closed: boolean;
  readonly readOnlyProfessor: boolean;
}

type CohortResource = ResourceRef<CourseCohortDetail | undefined>;

/**
 * Course-cohort the user is browsing in the course market (vitrina, auctions,
 * collaborative goals), to show its name in the hub header.
 *
 * Every hub section is its own route, so the header is created again on each
 * tab change. Each course gets one cohort resource for the whole session: it is
 * fetched once, so switching tabs neither repeats the request nor makes the name
 * flicker back to the "Curso" placeholder. The resource owns loading, error and
 * reload, so a failed lookup is retried with `reload()` instead of by hand.
 */
@Injectable({ providedIn: 'root' })
export class CourseMarketContextService {
  private readonly courses = inject(CoursesService);
  private readonly permissions = inject(PermissionsService);
  private readonly injector = inject(Injector);

  /** Whether the hub offers the own-inventory section (students only). */
  readonly canSeeOwnInventory = computed(() => this.permissions.can('viewOwnInventory'));

  /** Whether the hub offers the catalog management screens (professors). */
  readonly canManageCatalog = computed(() => this.permissions.can('manageCourseCatalog'));

  private readonly cohorts = new Map<string, CohortResource>();

  /** Calendar end date from the same cached cohort lookup. */
  courseEndDate(courseId: () => string | undefined): Signal<string | null> {
    return this.fromContext(courseId, context => context?.endDate ?? null);
  }

  /**
   * Display name of the course of `courseId()` (its configured name, or the
   * course base name), or `null` while unknown: loading, failed, or no id.
   * `getCohortById` already falls back to `course-cohorts/me`, which answers
   * every role. A failed lookup is retried the next time the course is shown.
   */
  courseName(courseId: () => string | undefined): Signal<string | null> {
    return this.fromContext(courseId, context => context?.name ?? null);
  }

  /**
   * Whether Courses archived the course of `courseId()`, so its market is read-only.
   * `false` while unknown (loading, failed, or no id): the backend still rejects
   * any purchase, publication or edition in a closed course with a 403, so a
   * stale or missing answer never lets a change through. It comes from the same
   * cached lookup as `courseName`, so a closure after the first visit shows up
   * on the next session.
   */
  courseClosed(courseId: () => string | undefined): Signal<boolean> {
    return this.fromContext(courseId, context => context?.closed ?? false);
  }

  /**
   * Whether the signed-in professor holds read-only access to the cohort of
   * `courseId()`: they see its vitrina but cannot publish or edit. `false` while
   * unknown, like `courseClosed`; the backend still rejects their writes.
   */
  professorReadOnly(courseId: () => string | undefined): Signal<boolean> {
    return this.fromContext(courseId, context => context?.readOnlyProfessor ?? false);
  }

  /**
   * Whether the market UI may offer changes (publish, edit, pause) in the course
   * of `courseId()`. Unlike `courseClosed` and `professorReadOnly` it fails
   * closed: `false` until the cohort lookup answers and for good if it fails,
   * so a read-only professor never sees actions flash while the role loads.
   */
  canMutate(courseId: () => string | undefined): Signal<boolean> {
    return this.fromContext(
      courseId,
      context => context !== null && !context.closed && !context.readOnlyProfessor,
    );
  }

  /**
   * Whether the lookup of the course of `courseId()` failed, so the market cannot tell
   * what the user may do there. `canMutate` stays false meanwhile: show the failure and
   * offer `retryCourse` instead of waiting for an answer that is not coming.
   */
  courseFailed(courseId: () => string | undefined): Signal<boolean> {
    return this.fromCohort(courseId, cohort => cohort?.status() === 'error');
  }

  /** Asks for the course's cohort again after a failed lookup. */
  retryCourse(courseId: string): void {
    this.cohorts.get(courseId)?.reload();
  }

  private fromContext<T>(
    courseId: () => string | undefined,
    pick: (context: CourseContext | null) => T,
  ): Signal<T> {
    return this.fromCohort(courseId, cohort =>
      pick(cohort?.hasValue() ? toContext(cohort.value()) : null),
    );
  }

  /**
   * Derives a signal from the cohort resource of `courseId()`. The first time a
   * signal sees a course whose lookup failed, it reloads it: a header shown again
   * retries the course, but a failing reload is not retried in a loop.
   */
  private fromCohort<T>(
    courseId: () => string | undefined,
    pick: (cohort: CohortResource | null) => T,
  ): Signal<T> {
    let shown: string | undefined;
    return computed(() => {
      const id = courseId();
      if (id === undefined || id === '') {
        return pick(null);
      }
      const cohort = this.cohortOf(id, id !== shown);
      shown = id;
      return pick(cohort);
    });
  }

  private cohortOf(courseId: string, retryFailed: boolean): CohortResource {
    return untracked(() => {
      const cached = this.cohorts.get(courseId);
      if (cached) {
        if (retryFailed && cached.status() === 'error') {
          cached.reload();
        }
        return cached;
      }
      const cohort = runInInjectionContext(this.injector, () =>
        // Quiet: a context lookup nobody asked for; the forms show their own "course failed"
        // callout with a retry, and the header simply leaves the name out.
        rxResource({ stream: () => this.courses.getCohortById(courseId, { quiet: true }) }),
      );
      this.cohorts.set(courseId, cohort);
      return cohort;
    });
  }
}

function toContext(cohort: CourseCohortDetail): CourseContext {
  return {
    name: cohortDisplayName(cohort),
    endDate: cohort.endDate,
    closed: isCohortClosed(cohort),
    readOnlyProfessor: cohort.professorRole === CohortRole.ReadOnlyProfessor,
  };
}
