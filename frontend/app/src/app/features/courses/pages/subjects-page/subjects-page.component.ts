import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { catchError, finalize, forkJoin, Observable, of, switchMap, tap } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericContentCard,
  GenericDisclosure,
  GenericDropdown,
  GenericEmptyState,
  GenericMenuItem,
  GenericPagination,
  GenericSearchField,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { formatIsoDay } from '../../../../core/format';
import { errorCodeMessage, userErrorMessage } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { errorCodeMessageKey } from '../../../../core/models/problem-details.model';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { pollEvery } from '../../../../core/utils/poll-every';
import { cohortDisplayName } from '../../data-access/cohort-settings.models';
import {
  CourseBaseCourse,
  CourseBaseResponse,
  CourseBaseSortOrder,
  CourseBaseStatusFilter,
  CreateCourseBaseRequest,
  filterCourseBases,
  isCourseBaseActive,
  sortCourseBases,
  UpdateCourseBaseRequest,
} from '../../data-access/course-base.models';
import { CourseBasesService } from '../../data-access/course-bases.service';
import { COURSES_POLL_SLOW_MS } from '../../data-access/courses-poll';
import { CoursesService } from '../../data-access/courses.service';
import { nameConflictOf } from '../../data-access/http-error.utils';
import { CourseBaseFormModalComponent } from '../../ui/course-base-form-modal/course-base-form-modal.component';

/** Institution whose subjects are managed, the same one the course list uses. */
// i18n-exempt: a proper noun used to look the institution up, never shown on screen.
const DEFAULT_INSTITUTION_NAME = 'Universidad Tecnológica Nacional';

/** Badge tone and label of each course status inside a subject. */
const COURSE_STATUS_TONES: Readonly<Record<string, 'success' | 'gold' | 'neutral'>> = {
  ACTIVE: 'success',
  DRAFT: 'gold',
  ARCHIVED: 'neutral',
};

const EDIT = 'edit';
const DEACTIVATE = 'deactivate';
const ACTIVATE = 'activate';

/** What the last action did, told in the live feedback above the list. */
interface Feedback {
  tone: 'success' | 'danger';
  title: string;
  message: string;
}

/**
 * Subjects (Course Bases) of the institution for a platform GESTOR (`/courses/subjects`): create,
 * edit, deactivate and reactivate them. Each subject is a container that lists its courses, and
 * each course opens from there. A subject is never deleted: deactivating hides it from the course
 * creation form, and the backend refuses it while it has any course, archived ones included.
 *
 * Each subject is a collapsed row with its status and how many courses it has; opening it lists
 * those courses as rows.
 */
@Component({
  selector: 'app-subjects-page',
  imports: [
    AnnouncePaginationDirective,
    CourseBaseFormModalComponent,
    ErrorStateComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericContentCard,
    GenericDisclosure,
    GenericDropdown,
    GenericEmptyState,
    GenericPagination,
    GenericSearchField,
    GenericSegmented,
    GenericSelect,
    GenericSkeleton,
    PageComponent,
    TPipe,
  ],
  templateUrl: './subjects-page.component.html',
  styleUrl: './subjects-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SubjectsPageComponent {
  private readonly courses = inject(CoursesService);
  private readonly courseBases = inject(CourseBasesService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly router = inject(Router);

  /** Institution of the subjects, known once the first read answers. */
  readonly institutionId = signal<string | null>(null);

  /** The institution first, then every subject of it, inactive ones included. */
  readonly subjectsResource = rxResource({
    stream: () =>
      this.courses.getInstitutionByName(DEFAULT_INSTITUTION_NAME, { quiet: true }).pipe(
        tap(institution => this.institutionId.set(institution.id)),
        switchMap(institution => this.courseBases.listAll(institution.id)),
      ),
  });

  /** The subjects on screen: the last read, kept up to date by every action. */
  readonly subjects = linkedSignal<CourseBaseResponse[]>(() =>
    sortCourseBases(this.subjectsResource.hasValue() ? this.subjectsResource.value() : []),
  );
  readonly loading = computed(
    () => this.subjectsResource.isLoading() && !this.subjectsResource.hasValue(),
  );
  readonly loadFailed = computed(() => !!this.subjectsResource.error());

  /**
   * Subjects created or edited by other people show up without F5: they are read again in the
   * background, keeping the list on screen, except while a form, a confirmation or a change is open.
   */
  private readonly keepFresh = pollEvery(() => this.subjectsResource.reload(), {
    intervalMs: COURSES_POLL_SLOW_MS,
    isBusy: () =>
      this.subjectsResource.isLoading() ||
      this.form() !== null ||
      this.saving() ||
      this.confirmOpen() ||
      this.busyId() !== null,
  });

  readonly query = signal('');
  readonly status = signal<CourseBaseStatusFilter>('ACTIVE');
  readonly sort = signal<CourseBaseSortOrder>('NAME');

  readonly sortOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'NAME', label: this.i18n.t('courses.subjects.sort.name') },
      { value: 'NEWEST', label: this.i18n.t('courses.subjects.sort.newest') },
      { value: 'OLDEST', label: this.i18n.t('courses.subjects.sort.oldest') },
    ];
  });
  readonly statusOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return (['ACTIVE', 'INACTIVE', 'ALL'] as const).map(value => ({
      value,
      label: this.i18n.t(`courses.subjects.filters.${value}`),
    }));
  });

  readonly filtered = computed(() => {
    const list = filterCourseBases(this.subjects(), this.status(), this.query());
    return sortCourseBases(list, this.sort());
  });
  readonly total = computed(() => this.filtered().length);
  readonly activeCount = computed(() => this.subjects().filter(isCourseBaseActive).length);
  /** Filters or search hide every subject, although the institution has some. */
  readonly filteredOut = computed(() => this.subjects().length > 0 && this.total() === 0);
  readonly hasFilters = computed(() => this.query().trim() !== '' || this.status() !== 'ACTIVE');

  readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  /**
   * Back to the first page when the search or the filter changes; otherwise the page is kept,
   * clamped to the last one when subjects leave the list.
   */
  readonly page = linkedSignal<
    {
      query: string;
      status: CourseBaseStatusFilter;
      sort: CourseBaseSortOrder;
      total: number;
      size: number;
    },
    number
  >({
    source: () => ({
      query: this.query(),
      status: this.status(),
      sort: this.sort(),
      total: this.total(),
      size: this.pageSize(),
    }),
    computation: (current, previous) => {
      if (!previous) return 0;
      const { query, status, sort, size } = previous.source;
      if (
        query !== current.query ||
        status !== current.status ||
        sort !== current.sort ||
        size !== current.size
      ) {
        return 0;
      }
      const lastPage = Math.max(0, Math.ceil(current.total / current.size) - 1);
      return Math.min(previous.value, lastPage);
    },
  });
  readonly visible = computed(() =>
    this.filtered().slice(this.page() * this.pageSize(), (this.page() + 1) * this.pageSize()),
  );

  /** Ids of the subjects on screen; the same ids keep the courses already read. */
  private readonly visibleIds = computed(() => this.visible().map(subject => subject.id), {
    equal: (a, b) => a.length === b.length && a.every((id, index) => id === b[index]),
  });

  /**
   * Courses of the subjects on screen, keyed by subject, read in parallel. A subject whose courses
   * failed keeps `null`, so one failure does not hide the courses of the others.
   */
  readonly coursesResource = rxResource({
    params: () => this.visibleIds(),
    stream: ({ params: ids }) =>
      ids.length === 0
        ? of<Record<string, CourseBaseCourse[] | null>>({})
        : forkJoin(
            Object.fromEntries(
              ids.map(id => [
                id,
                this.courseBases
                  .listCourses(id)
                  .pipe(catchError(() => of<CourseBaseCourse[] | null>(null))),
              ]),
            ),
          ),
  });
  readonly coursesFailed = computed(
    () =>
      this.coursesResource.hasValue() &&
      Object.values(this.coursesResource.value()).some(courses => courses === null),
  );

  /** Form drawer: `null` closed, `'new'` creating, a subject while editing it. */
  readonly form = signal<CourseBaseResponse | 'new' | null>(null);
  readonly editing = computed(() => {
    const form = this.form();
    return form === 'new' ? null : form;
  });
  readonly saving = signal(false);
  readonly formError = signal('');
  /** A taken name or short name, shown under its field of the form. */
  readonly nameTakenError = signal('');
  readonly shortNameTakenError = signal('');

  /** Subject waiting for the deactivation to be confirmed. */
  readonly toDeactivate = signal<CourseBaseResponse | null>(null);
  readonly confirmOpen = signal(false);
  /** Subject with an action in flight, so its menu cannot fire it twice. */
  readonly busyId = signal<string | null>(null);
  readonly feedback = signal<Feedback | null>(null);

  /** @param value the picked status filter */
  setStatus(value: string): void {
    if (value === 'ACTIVE' || value === 'INACTIVE' || value === 'ALL') this.status.set(value);
  }

  onSortChange(value: string): void {
    this.sort.set(value as CourseBaseSortOrder);
  }

  clearFilters(): void {
    this.query.set('');
    this.status.set('ACTIVE');
    this.sort.set('NAME');
  }

  /** @param subject a subject @returns its name with its short name beside it, if it has one */
  titleOf(subject: CourseBaseResponse): string {
    const shortName = subject.shortName?.trim();
    return shortName ? `${subject.name} (${shortName})` : subject.name;
  }

  /** @param subject a subject @returns the line under its name */
  subtitleOf(subject: CourseBaseResponse): string {
    const description = subject.shortDescription?.trim();
    if (description) return description;
    return this.i18n.t('courses.subjects.noDescription');
  }

  /** @param subject a subject @returns its courses, or `undefined` while they are read or failed */
  coursesOf(subject: CourseBaseResponse): CourseBaseCourse[] | undefined {
    return this.coursesResource.hasValue()
      ? (this.coursesResource.value()[subject.id] ?? undefined)
      : undefined;
  }

  /** @param subject a subject @returns whether its courses could not be read */
  coursesFailedOf(subject: CourseBaseResponse): boolean {
    return this.coursesResource.hasValue() && this.coursesResource.value()[subject.id] === null;
  }

  /** @param subject a subject @returns how many courses it has, for its badge */
  courseCountLabel(subject: CourseBaseResponse): string {
    const count = this.coursesOf(subject)?.length ?? 0;
    return count === 1
      ? this.i18n.t('courses.subjects.courses.countOne')
      : this.i18n.t('courses.subjects.courses.countMany', { count });
  }

  /** @param course a course of a subject @returns its display name, or the subject name */
  courseName(course: CourseBaseCourse): string {
    return cohortDisplayName(course);
  }

  /** @param course a course of a subject @returns its start and end dates, or '' without them */
  courseDates(course: CourseBaseCourse): string {
    const locale = this.i18n.locale();
    const start = formatIsoDay(course.startDate, locale);
    const end = formatIsoDay(course.endDate, locale);
    if (!start || !end) return '';
    return this.i18n.t('courses.subjects.courses.dates', { start, end });
  }

  /** @param course a course of a subject @returns the badge tone of its status */
  courseTone(course: CourseBaseCourse): 'success' | 'gold' | 'neutral' {
    return COURSE_STATUS_TONES[course.status] ?? 'neutral';
  }

  /** @param course a course of a subject @returns the address of its general tab */
  courseUrl(course: CourseBaseCourse): string {
    return `/courses/${encodeURIComponent(course.id)}/general`;
  }

  /**
   * Opens a course inside the app. A click with a modifier key keeps the browser behaviour, so the
   * course can still open in a new tab.
   */
  openCourse(event: MouseEvent, course: CourseBaseCourse): void {
    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
      return;
    }
    event.preventDefault();
    void this.router.navigate(['/courses', course.id, 'general']);
  }

  /** @param subject a subject @returns the ⋮ entries it allows */
  actionsOf(subject: CourseBaseResponse): GenericMenuItem[] {
    const disabled = this.busyId() === subject.id;
    if (!isCourseBaseActive(subject)) {
      return [{ id: ACTIVATE, label: this.i18n.t('courses.subjects.actions.activate'), disabled }];
    }
    const edit = { id: EDIT, label: this.i18n.t('courses.subjects.actions.edit'), disabled };
    // The backend refuses it while the subject has a course: offer it only when it is free of them.
    if (!this.canDeactivate(subject)) return [edit];
    return [
      edit,
      {
        id: DEACTIVATE,
        label: this.i18n.t('courses.subjects.actions.deactivate'),
        danger: true,
        disabled,
      },
    ];
  }

  /**
   * @param subject a subject
   * @returns whether it can be deactivated: its courses were read and there are none. The list
   *   holds the active courses, the same ones the backend counts to refuse the deactivation.
   */
  private canDeactivate(subject: CourseBaseResponse): boolean {
    return this.coursesOf(subject)?.length === 0;
  }

  onAction(subject: CourseBaseResponse, item: GenericMenuItem): void {
    switch (item.id) {
      case EDIT:
        this.openForm(subject);
        break;
      case DEACTIVATE:
        this.feedback.set(null);
        this.toDeactivate.set(subject);
        this.confirmOpen.set(true);
        break;
      case ACTIVATE:
        this.activate(subject);
        break;
    }
  }

  /** @param subject the subject to edit, or nothing to create one */
  openForm(subject?: CourseBaseResponse): void {
    this.feedback.set(null);
    this.clearFormErrors();
    this.form.set(subject ?? 'new');
  }

  closeForm(): void {
    if (!this.saving()) this.form.set(null);
  }

  create(payload: CreateCourseBaseRequest): void {
    this.save(this.courses.createCourseBase(payload), 'courses.subjects.errors.create', created => {
      this.subjects.update(list => sortCourseBases([...list, { ...created, active: true }]));
      this.succeed('courses.subjects.feedback.created', created.name);
    });
  }

  update(payload: UpdateCourseBaseRequest): void {
    const subject = this.editing();
    if (!subject) return;
    this.save(
      this.courseBases.update(subject.id, payload),
      'courses.subjects.errors.update',
      updated => {
        this.replace({ ...updated, active: true });
        this.succeed('courses.subjects.feedback.updated', updated.name);
      },
    );
  }

  confirmDeactivate(): void {
    const subject = this.toDeactivate();
    if (!subject) return;
    this.run(subject, this.courseBases.deactivate(subject.id), {
      done: () => {
        this.confirmOpen.set(false);
        this.toDeactivate.set(null);
        this.replace({ ...subject, active: false });
        this.succeed('courses.subjects.feedback.deactivated', subject.name);
      },
      failed: error => {
        this.confirmOpen.set(false);
        this.toDeactivate.set(null);
        this.fail(
          'courses.subjects.errors.deactivateTitle',
          error,
          'courses.subjects.errors.deactivate',
        );
      },
    });
  }

  cancelDeactivate(): void {
    if (this.busyId()) return;
    this.confirmOpen.set(false);
    this.toDeactivate.set(null);
  }

  private activate(subject: CourseBaseResponse): void {
    this.feedback.set(null);
    this.run(subject, this.courseBases.activate(subject.id), {
      done: () => {
        this.replace({ ...subject, active: true });
        this.succeed('courses.subjects.feedback.activated', subject.name);
      },
      failed: error =>
        this.fail(
          'courses.subjects.errors.activateTitle',
          error,
          'courses.subjects.errors.activate',
        ),
    });
  }

  /** Sends a form request; the drawer stays open with the reason when it fails. */
  private save<T>(request: Observable<T>, fallbackKey: string, done: (value: T) => void): void {
    this.saving.set(true);
    this.clearFormErrors();
    request
      .pipe(
        finalize(() => this.saving.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: value => {
          this.form.set(null);
          done(value);
        },
        error: (error: unknown) => {
          // A taken name belongs to its field, like in the course list; the rest above the form.
          const conflict = nameConflictOf(error);
          if (conflict === 'COURSE_BASE_NAME_TAKEN') {
            this.nameTakenError.set(this.i18n.t(errorCodeMessageKey(conflict)));
          } else if (conflict === 'COURSE_BASE_SHORT_NAME_TAKEN') {
            this.shortNameTakenError.set(this.i18n.t(errorCodeMessageKey(conflict)));
          } else {
            this.formError.set(this.messageOf(error, fallbackKey));
          }
        },
      });
  }

  private clearFormErrors(): void {
    this.formError.set('');
    this.nameTakenError.set('');
    this.shortNameTakenError.set('');
  }

  /** Runs a menu action on one subject, blocking that subject until it answers. */
  private run(
    subject: CourseBaseResponse,
    request: Observable<void>,
    handlers: { done: () => void; failed: (error: unknown) => void },
  ): void {
    this.busyId.set(subject.id);
    request
      .pipe(
        finalize(() => this.busyId.set(null)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({ next: () => handlers.done(), error: handlers.failed });
  }

  private replace(subject: CourseBaseResponse): void {
    this.subjects.update(list =>
      sortCourseBases(list.map(current => (current.id === subject.id ? subject : current))),
    );
  }

  private succeed(key: string, name: string): void {
    this.feedback.set({
      tone: 'success',
      title: this.i18n.t(`${key}Title`),
      message: this.i18n.t(key, { name }),
    });
  }

  private fail(titleKey: string, error: unknown, fallbackKey: string): void {
    this.feedback.set({
      tone: 'danger',
      title: this.i18n.t(titleKey),
      message: this.messageOf(error, fallbackKey),
    });
  }

  /**
   * The reason of a refusal in the user's words: the text of the backend `code` (taken name, open
   * courses), the taken name told only by the problem `type` of older answers, or the agreed text of
   * the error with the screen's fallback. Never the backend `detail`.
   */
  private messageOf(error: unknown, fallbackKey: string): string {
    const byCode = errorCodeMessage(error, this.i18n);
    if (byCode) return byCode;
    const conflict = nameConflictOf(error);
    if (conflict) return this.i18n.t(errorCodeMessageKey(conflict));
    return userErrorMessage(error, this.i18n, this.i18n.t(fallbackKey));
  }
}
