import { HttpContext } from '@angular/common/http';
import {
  DestroyRef,
  Injectable,
  LOCALE_ID,
  Signal,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import {
  Observable,
  catchError,
  forkJoin,
  from,
  map,
  mergeMap,
  of,
  switchMap,
  toArray,
} from 'rxjs';

import { I18nPort } from '../../../core/i18n';
import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { PermissionsService } from '../../../core/services/permissions.service';
import { ToastService } from '../../../core/services/toast.service';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { cohortDisplayName } from '../../courses/data-access/cohort-settings.models';
import type {
  CohortStatus,
  CourseCohortItem,
  CourseCohortPageResponse,
  MyCohortSummary,
} from '../../courses/data-access/course-cohort.models';

/** Told once when the catalog cannot be read (its requests skip the global toast). */
const LOAD_ERROR_KEY = 'admin.courseCatalog.loadError';
const LOAD_ERROR_MESSAGE =
  // i18n-exempt: fallback while the dictionary loads (admin.courseCatalog.loadError)
  'No se pudieron cargar los cursos. Revisá tu conexión y recargá la página.';

/** Cohorts asked per page: more than anyone runs at once, so most catalogs fit in one request. */
export const COURSE_CATALOG_PAGE_SIZE = 100;

/** One page of `GET /course/course-cohorts/me`, which lists every non-deleted cohort to an ADMIN. */
export const courseCatalogPageEndpoint = (page: number): string =>
  `/course/course-cohorts/me?page=${page}&size=${COURSE_CATALOG_PAGE_SIZE}`;

/** One cohort of T02 by id: unlike the ADMIN list, it carries the `settings` with the cohort name. */
export const courseCatalogCohortEndpoint = (id: string): string =>
  `/course/course-cohorts/${encodeURIComponent(id)}`;

/** Cohorts read by id at once, so a large catalog does not flood T02. */
export const COURSE_CATALOG_DETAIL_CONCURRENCY = 6;

/** Where the catalog is: nothing asked yet, on its way, answered, or the answer failed. */
export type CourseCatalogState = 'idle' | 'loading' | 'ready' | 'error';

/** One course of the catalog, as the screens list and name it. */
export interface CourseCatalogEntry {
  id: string;
  /** Display name of the cohort; empty when T02 has none to give. */
  name: string;
  /** Course base name (subject); empty when T02 sends none. */
  subject?: string;
  status: CohortStatus;
  startDate: string;
  endDate: string;
}

/**
 * The courses the Backoffice can pick from, with their names. It reads the cohorts T02 lists for
 * the signed-in user (every non-deleted cohort for an ADMIN), page by page, and keeps them for the
 * whole session so every screen names and offers the same courses without asking again.
 *
 * It answers the list of courses to choose from and the name of each one. T02 lists the cohorts to an
 * ADMIN without their `settings`, where each cohort keeps its own name ("Bases de Datos VI - Cohorte
 * 2027"), so those cohorts are read one by one to name them as the teacher sees them; one that
 * cannot be read keeps the name of its course.
 *
 * The read is optional: it carries `SKIP_ERROR_TOAST`, and a failure leaves the catalog empty, so a
 * screen falls back to the courses it already knows instead of breaking. Nothing is asked until a
 * screen calls `ensureLoaded`, and it starts over when another user signs in.
 */
@Injectable({ providedIn: 'root' })
export class AdminCourseCatalogService {
  private readonly httpService = inject(HttpGenericService);
  private readonly permissions = inject(PermissionsService);
  private readonly session = inject(TokenStoreService);
  private readonly locale = inject(LOCALE_ID);
  private readonly toast = inject(ToastService);
  // Optional, as in the auth interceptor: without the i18n layer the notice stays in Spanish.
  private readonly i18n = inject(I18nPort, { optional: true });

  private readonly requested = signal(false);
  /** Bumped by `reload`, so the read runs again after a failure. */
  private readonly attempt = signal(0);
  /** Screens on display that explain a failed read themselves; while any is, no toast repeats it. */
  private readonly explainers = signal(0);
  private readonly loadState = signal<CourseCatalogState>('idle');
  private readonly loaded = signal<readonly MyCohortSummary[]>([]);
  /** The scope the courses on hand were read for; null while there are none. */
  private loadedScope: string | null = null;

  /** Whoever the catalog belongs to; null for a role T02 does not list cohorts to, and signed out. */
  private readonly owner = computed(() =>
    this.permissions.can('pickTeacherPanelCourse') ? this.session.userId() : null,
  );
  private readonly scopeKey = computed(() => {
    const owner = this.owner();
    return owner === null ? null : `${owner}|${this.session.scopeRevision()}`;
  });

  readonly state: Signal<CourseCatalogState> = this.loadState.asReadonly();

  /** Every course, alphabetical by name (the most recent start first among equal names). */
  readonly entries: Signal<readonly CourseCatalogEntry[]> = computed(() =>
    this.loaded()
      .map(cohort => ({
        id: cohort.id,
        name: cohortDisplayName({
          courseBaseName: cohort.courseBaseName ?? '',
          settings: cohort.settings,
        }).trim(),
        subject: (cohort.courseBaseName ?? '').trim(),
        status: cohort.status,
        startDate: cohort.startDate,
        endDate: cohort.endDate,
      }))
      .sort((a, b) => this.compare(a, b)),
  );

  /** Name of each course that has one, by id. */
  readonly names: Signal<ReadonlyMap<string, string>> = computed(
    () =>
      new Map(
        this.entries()
          .filter(entry => entry.name !== '')
          .map(entry => [entry.id, entry.name]),
      ),
  );

  constructor() {
    effect(onCleanup => {
      const scope = this.scopeKey();
      this.attempt();
      if (!this.requested() || scope === null) {
        untracked(() => this.reset());
        return;
      }
      // A read again of the same scope keeps the courses on screen until the new list arrives.
      const refreshing = scope === this.loadedScope && untracked(this.loadState) === 'ready';
      if (!refreshing) {
        untracked(() => {
          this.loaded.set([]);
          this.loadState.set('loading');
        });
      }
      const subscription = this.fetchAll().subscribe({
        next: cohorts => {
          this.loaded.set(cohorts);
          this.loadState.set('ready');
          this.loadedScope = scope;
        },
        error: () => {
          // The courses already read are still good: a failed read again leaves them, quietly.
          if (refreshing) return;
          this.loadedScope = null;
          this.loaded.set([]);
          this.loadState.set('error');
          // Every course picker would read as 'no courses yet': say it failed, and what to do.
          // A screen that explains it itself is on display: the toast would only repeat it.
          if (untracked(this.explainers) === 0) {
            this.toast.error(this.i18n?.t(LOAD_ERROR_KEY) ?? LOAD_ERROR_MESSAGE);
          }
        },
      });
      onCleanup(() => subscription.unsubscribe());
    });
  }

  /** Asks for the courses the first time a screen needs them; later calls change nothing. */
  ensureLoaded(): void {
    this.requested.set(true);
  }

  /**
   * Reads the courses again, e.g. from the retry of a screen whose read failed. With the courses
   * already read, they stay on screen while the new list comes, and a failure leaves them.
   */
  reload(): void {
    if (this.requested()) {
      this.attempt.update(attempt => attempt + 1);
    }
  }

  /**
   * For a screen that shows a failed read itself (its own error state with a retry): while it is
   * on display, the failure raises no toast on top of it.
   *
   * @param destroyRef the screen's, which ends it
   */
  explainFailuresWhileOnDisplay(destroyRef: DestroyRef): void {
    this.explainers.update(count => count + 1);
    destroyRef.onDestroy(() => this.explainers.update(count => count - 1));
  }

  private reset(): void {
    this.loaded.set([]);
    this.loadState.set('idle');
    this.loadedScope = null;
  }

  /** Every course of the list, each with the settings that name it. */
  private fetchAll(): Observable<MyCohortSummary[]> {
    return this.fetchPages().pipe(switchMap(cohorts => this.withOwnNames(cohorts)));
  }

  /** Every page of the list: the first tells how many more there are. */
  private fetchPages(): Observable<MyCohortSummary[]> {
    return this.fetchPage(0).pipe(
      switchMap(first => {
        const rest = Array.from({ length: Math.max(0, first.totalPages - 1) }, (_, index) =>
          this.fetchPage(index + 1),
        );
        return rest.length > 0 ? forkJoin(rest).pipe(map(pages => [first, ...pages])) : of([first]);
      }),
      map(pages => pages.flatMap(page => page.content ?? [])),
    );
  }

  /** Fills the settings the list left out, from each cohort read by id. */
  private withOwnNames(cohorts: MyCohortSummary[]): Observable<MyCohortSummary[]> {
    const unnamed = cohorts.filter(cohort => !cohort.settings);
    if (unnamed.length === 0) {
      return of(cohorts);
    }
    return from(unnamed).pipe(
      mergeMap(
        cohort =>
          this.fetchSettings(cohort.id).pipe(map(settings => [cohort.id, settings] as const)),
        COURSE_CATALOG_DETAIL_CONCURRENCY,
      ),
      toArray(),
      map(found => {
        const settingsById = new Map(found);
        return cohorts.map(cohort => {
          const settings = settingsById.get(cohort.id);
          return settings ? { ...cohort, settings } : cohort;
        });
      }),
    );
  }

  /** Settings of one cohort, or null when T02 does not give them: the course name stays. */
  private fetchSettings(id: string): Observable<Record<string, unknown> | null> {
    return this.httpService
      .get<CourseCohortItem>(courseCatalogCohortEndpoint(id), {
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        map(cohort => cohort?.settings ?? null),
        catchError(() => of(null)),
      );
  }

  private fetchPage(page: number): Observable<CourseCohortPageResponse> {
    return this.httpService.get<CourseCohortPageResponse>(courseCatalogPageEndpoint(page), {
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    });
  }

  private compare(a: CourseCatalogEntry, b: CourseCatalogEntry): number {
    // A course with no name goes last instead of first, where the empty text would sort it.
    if ((a.name === '') !== (b.name === '')) {
      return a.name === '' ? 1 : -1;
    }
    return (
      a.name.localeCompare(b.name, this.locale, { sensitivity: 'base' }) ||
      (b.startDate ?? '').localeCompare(a.startDate ?? '')
    );
  }
}
