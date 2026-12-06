import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, UrlTree } from '@angular/router';
import { EMPTY, expand, reduce } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericDrawer,
  GenericEmptyState,
  GenericIcon,
  GenericPagination,
  GenericSelectOption,
  GenericSkeleton,
  GenericStatusIcon,
  GenericTooltip,
  ViewMode,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { injectCurrentUrl } from '../../../../core/layout/navigation/navigation';
import { AuthService } from '../../../../core/auth/auth.service';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { userErrorMessage } from '../../../../core/http';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { ResourceInvalidationService } from '../../../../core/realtime/resource-invalidation.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { Capability, PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { ExportService } from '../../../../core/services/export.service';
import { SubmissionTrackingService } from '../../../challenges/data-access/submission-tracking.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortGroupsService } from '../../data-access/cohort-groups.service';
import {
  CourseGradeBreakdown,
  CourseGradeStatus,
  GRADEBOOK_CSV_BATCH_SIZE,
  GradeBreakdownContext,
  GradeCellState,
  GradebookPage,
  GradebookPageQuery,
  GradebookRow,
  NO_GRADEBOOK_FILTERS,
} from '../../data-access/cohort-grades.models';
import { CohortGradesService } from '../../data-access/cohort-grades.service';
import {
  gradebookCsv,
  gradebookRows,
  sameGradebookScope,
} from '../../data-access/cohort-grades.view';
import { readGradesView, storeGradesView } from '../../data-access/grades-view-preference';
import {
  AttemptAnnulmentModalComponent,
  type AttemptAnnulmentTarget,
} from '../../ui/attempt-annulment-modal/attempt-annulment-modal.component';
import {
  BreakdownLoadState,
  CohortGradeBreakdownComponent,
} from '../../ui/cohort-grade-breakdown/cohort-grade-breakdown.component';
import { CohortGradesCardsComponent } from '../../ui/cohort-grades-cards/cohort-grades-cards.component';
import { CohortGradesTableComponent } from '../../ui/cohort-grades-table/cohort-grades-table.component';
import { CohortGradesToolbarComponent } from '../../ui/cohort-grades-toolbar/cohort-grades-toolbar.component';
import { FinalStatusSectionComponent } from '../final-status-section/final-status-section.component';

const SEARCH_DEBOUNCE_MS = 300;

const COURSE_STATUSES: CourseGradeStatus[] = ['APPROVED', 'FAILED', 'IN_PROGRESS', 'NOT_STARTED'];
const CELL_STATES: GradeCellState[] = [
  'notStarted',
  'inProgress',
  'pendingCorrection',
  'passed',
  'failed',
];

/** What the page shows instead of (or as) the gradebook. */
type GradebookView = 'loading' | 'error' | 'noChallenges' | 'noStudents' | 'filtered' | 'ready';

/** Whether two breakdown reads ask for the same student with the same scope. */
function sameBreakdownContext(
  a: GradeBreakdownContext | undefined,
  b: GradeBreakdownContext | undefined,
): boolean {
  if (!a || !b) {
    return a === b;
  }
  return (
    a.cohortId === b.cohortId &&
    a.studentId === b.studentId &&
    sameGradebookScope(a.columns, b.columns)
  );
}

/** Fields and pickers own the arrow keys, so the drawer shortcut never steals them mid-edit. */
function isArrowKeyField(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) {
    return false;
  }
  const tag = target.tagName;
  return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || target.isContentEditable;
}

/**
 * "Calificaciones" tab of a cohort: the paged gradebook Motor computes for each student.
 * Defaults to the list view, since it is dense tabular data; the layout choice is remembered.
 * Courses pages the roster, and Motor grades only the students on the active page.
 * A student's breakdown opens in a drawer, so the grid, its scroll position and the pager stay put;
 * the footer of that drawer walks the filtered roster across pages with two buttons and the arrow keys.
 */
@Component({
  selector: 'app-cohort-grades-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    ErrorStateComponent,
    AttemptAnnulmentModalComponent,
    CohortGradeBreakdownComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericDrawer,
    GenericEmptyState,
    GenericIcon,
    GenericPagination,
    GenericSkeleton,
    GenericStatusIcon,
    GenericTooltip,
    OverlayFocusDirective,
    CohortGradesCardsComponent,
    CohortGradesTableComponent,
    CohortGradesToolbarComponent,
    FinalStatusSectionComponent,
    TPipe,
  ],
  templateUrl: './cohort-grades-page.component.html',
  styleUrl: './cohort-grades-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    // The drawer owns the arrow keys only while it is open; `onDrawerKeydown` decides.
    '(document:keydown)': 'onDrawerKeydown($event)',
  },
})
export class CohortGradesPageComponent implements LeaveConfirmable {
  private readonly facade = inject(CohortContextFacade);
  private readonly gradesService = inject(CohortGradesService);
  private readonly attempts = inject(SubmissionTrackingService);
  private readonly groupsService = inject(CohortGroupsService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  /** Saves the generated files: the shared download of core (audit #1314, B-02). */
  private readonly exportService = inject(ExportService);
  private readonly permissions = inject(PermissionsService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);

  private readonly results = viewChild<ElementRef<HTMLElement>>('results');
  private readonly finalStatusSection = viewChild(FinalStatusSectionComponent);

  /** Asks before leaving with final statuses picked and not saved (the route holds the navigation). */
  canLeave(): boolean | Promise<boolean> {
    return this.finalStatusSection()?.confirmLeave() ?? true;
  }

  readonly cohortId = computed<string | undefined>(() => {
    const id = this.facade.cohort()?.id?.trim();
    return id?.length ? id : undefined;
  });

  readonly studentId = input<string>();
  readonly challengeId = input<string>();
  /** `?finalStatus=open` opens the final academic status panel (link from the archive). */
  readonly finalStatus = input<string>();

  /**
   * Challenge filter of the toolbar and of the student drawer, which expands that challenge. It
   * follows the query param, and `setChallengeFilter` writes it back so both stay in step.
   */
  readonly challengeFilter = linkedSignal(() => this.challengeId() ?? '');

  /** Deep link student from route; resolved once the response returns focus. */
  readonly deepLinkTarget = linkedSignal<string | undefined, string | undefined>({
    source: () => this.studentId(),
    computation: source => source,
  });

  readonly viewMode = signal<ViewMode>(readGradesView());
  readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  readonly search = signal('');
  readonly debouncedSearch = signal('');
  readonly groupId = signal('');
  readonly page = signal(0);

  /** Stepping across page boundaries in drawer sets 'first' or 'last' to pick once page loads. */
  readonly pendingDrawerSelection = signal<'first' | 'last' | null>(null);

  /** Student whose breakdown is open in the drawer, or null. */
  readonly selectedStudentId = signal<string | null>(null);
  readonly lastSelectedStudent = signal<GradebookRow | null>(null);

  readonly exporting = signal(false);
  private readonly shouldFocusResultsAfterLoad = signal(false);

  /** Remembers the layout as a UI preference (never a token, so storage is allowed). */
  private readonly rememberView = effect(() => storeGradesView(this.viewMode()));

  /** Only feeds the group filter, which stays empty when the load fails: no global toast. */
  private readonly groups = this.groupsService.listGroups(() => this.cohortId(), { quiet: true });

  readonly query = computed<GradebookPageQuery | undefined>(() => {
    const cohortId = this.cohortId();
    if (!cohortId) return undefined;
    const search = this.debouncedSearch().trim();
    const groupId = this.groupId().trim();
    const focusUserId = this.deepLinkTarget();

    return {
      cohortId,
      page: this.page(),
      size: this.pageSize(),
      search: search || undefined,
      groupId: groupId || undefined,
      focusUserId: focusUserId ?? undefined,
    };
  });

  readonly gradebookPage = this.gradesService.gradebookPage(this.query);

  /** Retain previous successful response during background refetch or subsequent page error. */
  readonly lastResponse = linkedSignal<GradebookPage | undefined, GradebookPage | undefined>({
    source: () => (this.gradebookPage.hasValue() ? this.gradebookPage.value() : undefined),
    computation: (next, previous) => {
      if (this.gradebookPage.status() === 'error') return previous?.value;
      return next ?? previous?.value;
    },
  });

  readonly response = computed(() =>
    this.gradebookPage.hasValue() ? this.gradebookPage.value() : this.lastResponse(),
  );

  /** Retain the last successful graded response so empty search/filter keeps graded columns and policy. */
  private readonly lastGradedResponse = linkedSignal<GradebookPage | null, GradebookPage | null>({
    source: () => (this.response()?.matrix ? (this.response() ?? null) : null),
    computation: (next, previous) => next ?? previous?.value ?? null,
  });

  readonly columns = computed(() => {
    const lastGraded = this.lastGradedResponse();
    const current = this.response();
    if (current?.matrix) return current.columns;
    return lastGraded?.columns ?? current?.columns ?? [];
  });
  readonly totalElements = computed(() => this.response()?.pagination.totalElements ?? 0);
  readonly totalPages = computed(() => this.response()?.pagination.totalPages ?? 0);
  readonly canExport = computed(() => this.totalElements() > 0);

  readonly rows = computed<GradebookRow[]>(() => {
    const res = this.response();
    if (!res) return [];
    return gradebookRows(res.students, res.columns, res.matrix);
  });

  /** A chosen challenge narrows the grade detail while student/group filters narrow the roster. */
  readonly isChallengeFiltered = computed(() => Boolean(this.challengeFilter()));

  readonly shownColumns = computed(() => {
    const challengeId = this.challengeFilter();
    return challengeId
      ? this.columns().filter(column => column.challengeId === challengeId)
      : this.columns();
  });

  readonly shownRows = computed<GradebookRow[]>(() => {
    const challengeId = this.challengeFilter();
    if (!challengeId) return this.rows();
    return this.rows().map(row => {
      const cells = row.cells.filter(cell => cell.challengeId === challengeId);
      return {
        ...row,
        cells,
        passedChallenges: cells.filter(cell => cell.state === 'passed').length,
        pendingCorrections: cells.filter(cell => cell.state === 'pendingCorrection').length,
      };
    });
  });

  /**
   * A read the page makes by itself when the engine reports a change (see `watchChanges`). It must not mark the results
   * busy: a screen reader would announce it each time, and nobody asked for it.
   */
  private readonly backgroundRead = signal(false);

  /** The last read failed and nobody asked for it: the table stays as it was, no error callout. */
  private readonly silentFailure = signal(false);

  /**
   * Follows each read: a read the teacher asks for clears a previous silent failure, and once a
   * background read ends the mark is cleared, remembering whether it failed.
   */
  private readonly endBackgroundRead = effect(() => {
    const loading = this.gradebookPage.isLoading();
    const failed = this.gradebookPage.status() === 'error';
    untracked(() => {
      if (loading) {
        if (!this.backgroundRead()) this.silentFailure.set(false);
        return;
      }
      this.silentFailure.set(failed && this.backgroundRead());
      this.backgroundRead.set(false);
    });
  });

  readonly isRefreshing = computed(
    () => this.gradebookPage.isLoading() && Boolean(this.lastResponse()) && !this.backgroundRead(),
  );
  readonly isPageError = computed(
    () =>
      this.gradebookPage.status() === 'error' &&
      Boolean(this.lastResponse()) &&
      !this.silentFailure(),
  );

  readonly view = computed<GradebookView>(() => {
    if (!this.lastResponse() && this.gradebookPage.isLoading()) {
      return 'loading';
    }
    if (!this.lastResponse() && this.gradebookPage.status() === 'error') {
      return 'error';
    }
    const res = this.response();
    if (!res || !this.columns().length) {
      return 'noChallenges';
    }
    if (this.totalElements() === 0) {
      const hasFilters = Boolean(this.debouncedSearch().trim() || this.groupId());
      return hasFilters ? 'filtered' : 'noStudents';
    }
    return 'ready';
  });

  readonly groupOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const groups = this.groups.hasValue() ? (this.groups.value() ?? []) : [];
    return [
      { value: '', label: this.i18n.t('courses.grades.toolbar.allGroups') },
      ...groups.map(group => ({ value: group.id, label: group.name })),
    ];
  });

  readonly challengeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const cols = this.columns();
    if (!cols.length) return [];
    return [
      { value: '', label: this.i18n.t('courses.grades.toolbar.allChallenges') },
      ...cols.map(column => ({ value: column.challengeId, label: column.title })),
    ];
  });

  readonly canCorrectTheory = computed(() => this.cohortAllowsEdits('correctTheoreticalAnswers'));

  /**
   * Whether this account may change attempts of this cohort: the capability, and then the assignment
   * the engine will check. A read-only assignment or an archived cohort hides the action; an
   * unanswered or failed membership read keeps it, so a slow or failing Courses never removes a
   * button from someone who may use it.
   *
   * @param capability the global capability the endpoint also requires
   * @returns whether the action is offered
   */
  private cohortAllowsEdits(capability: Capability): boolean {
    if (!this.permissions.can(capability)) return false;
    if (this.auth.currentUser()?.role?.toUpperCase() === 'ADMIN') return true;
    if (this.facade.isArchived()) return false;
    return (
      this.facade.isLoading() ||
      this.facade.membershipError() !== null ||
      this.facade.hasWriteRole()
    );
  }
  /**
   * The engine resolves these per cohort: a read-only assignment cannot annul or correct, and the
   * capability only says the account is a professor. Offering the action to a `PROFESSOR_READ_ONLY`
   * meant a 403 after the click. An admin is exempt from the assignment, so it only needs the
   * capability, and while Courses has not answered the action stays offered: the engine decides.
   */
  readonly canAnnulAttempts = computed(() => this.cohortAllowsEdits('annulAttempts'));

  /** The page as the professor sees it (filters included): the recalculation goes straight back to it. */
  private readonly currentUrl = injectCurrentUrl();

  readonly recalculationLink = computed<UrlTree | null>(() => {
    const challengeId = this.challengeFilter();
    const column = this.columns().find(candidate => candidate.challengeId === challengeId);
    return challengeId &&
      column &&
      column.contentType !== 'THEORETICAL' &&
      this.permissions.can('recalculateGrades')
      ? this.router.createUrlTree(['/challenges', 'practical', 'recalculation', challengeId], {
          queryParams: { returnUrl: this.currentUrl(), returnTo: 'grades' },
        })
      : null;
  });

  readonly policy = computed<string | null>(() => {
    this.i18n.lang();
    const matrix = this.response()?.matrix ?? this.lastGradedResponse()?.matrix;
    if (!matrix) {
      return null;
    }
    return this.i18n.t('courses.grades.policy', {
      rule: this.i18n.t('courses.grades.rule.' + matrix.rule),
      threshold: matrix.approvalThreshold,
    });
  });

  readonly approvalThreshold = computed<number>(
    () =>
      this.response()?.matrix?.approvalThreshold ??
      this.lastGradedResponse()?.matrix?.approvalThreshold ??
      60,
  );

  readonly helpText = computed<string>(() => {
    this.i18n.lang();
    const intro = this.i18n.t('courses.grades.intro');
    const policy = this.policy();
    return policy ? `${intro} ${policy}` : intro;
  });

  readonly liveStatus = computed<string>(() => {
    this.i18n.lang();
    switch (this.view()) {
      case 'loading':
        return this.i18n.t('courses.grades.states.loading');
      case 'ready':
      case 'filtered':
        return this.i18n.t('courses.grades.states.loaded', { count: this.totalElements() });
      default:
        return '';
    }
  });

  readonly selectedStudent = computed<GradebookRow | null>(() => {
    const id = this.selectedStudentId();
    if (!id) return null;
    const found = this.rows().find(row => row.student.userId === id);
    return found ?? this.lastSelectedStudent();
  });

  readonly selectedStudentIndex = computed<number>(() => {
    const id = this.selectedStudentId();
    if (!id) return -1;
    return this.rows().findIndex(row => row.student.userId === id);
  });

  readonly globalIndex = computed<number>(() => {
    const index = this.selectedStudentIndex();
    if (index < 0) return -1;
    // Use the size of the response being shown: right after a size change it can still be the old one.
    const pagination = this.response()?.pagination;
    return (pagination?.page ?? this.page()) * (pagination?.size ?? this.pageSize()) + index;
  });

  readonly hasPreviousStudent = computed(
    () => this.globalIndex() > 0 && !this.pendingDrawerSelection(),
  );

  readonly hasNextStudent = computed(() => {
    const index = this.globalIndex();
    return index >= 0 && index < this.totalElements() - 1 && !this.pendingDrawerSelection();
  });

  readonly selectedStudentPosition = computed<string>(() => {
    this.i18n.lang();
    const index = this.globalIndex();
    return index < 0
      ? ''
      : this.i18n.t('courses.grades.drawer.counter', {
          index: index + 1,
          total: this.totalElements(),
        });
  });

  readonly selectedStudentSubtitle = computed<string>(() => {
    this.i18n.lang();
    const number = this.selectedStudent()?.student.studentNumber;
    return number ? this.i18n.t('courses.grades.table.studentNumber', { number }) : '';
  });

  /**
   * What the breakdown request depends on. The same student and the same scope are the same read:
   * reloading the page (after annulling an attempt, for instance) brings new column objects, and
   * without this comparison that would read the open student's breakdown a second time.
   */
  private readonly breakdownContext = computed<GradeBreakdownContext | undefined>(
    () => {
      const cohortId = this.cohortId();
      const studentId = this.selectedStudentId();
      return cohortId && studentId ? { cohortId, studentId, columns: this.columns() } : undefined;
    },
    { equal: sameBreakdownContext },
  );

  readonly breakdown = this.gradesService.breakdown(this.breakdownContext);

  /**
   * A correction is made on another screen (or another tab), so the grades read when this page
   * opened go stale. When the engine says the attempts of the course changed the page reads them
   * again in the background, keeping what is on screen, its page, search and group.
   */
  private readonly watchChanges = inject(ResourceInvalidationService).watch(
    'course-attempts',
    () => {
      const courseId = this.cohortId();
      return courseId ? { courseId } : null;
    },
    () => {
      this.backgroundRead.set(true);
      // The service keeps the pages it read: without dropping them the reload would return the old one.
      this.gradesService.clearGradebookCache();
      this.gradebookPage.reload();
      if (this.selectedStudentId()) this.breakdown.reload();
    },
  );

  readonly breakdownState = computed<BreakdownLoadState>(() => {
    if (this.breakdown.hasValue()) {
      return 'ready';
    }
    return this.breakdown.status() === 'error' ? 'error' : 'loading';
  });

  readonly breakdownData = computed<CourseGradeBreakdown | null>(() =>
    this.breakdown.hasValue() ? (this.breakdown.value() ?? null) : null,
  );

  /** Attempt the professor chose to cancel; the modal owns the reason until it confirms. */
  readonly annulTarget = signal<AttemptAnnulmentTarget | null>(null);
  readonly annulSaving = signal(false);
  readonly annulError = signal('');

  private prevGroupId = '';

  constructor() {
    this.gradesService.resetGradebookCaches();
    this.destroyRef.onDestroy(() => {
      this.gradesService.resetGradebookCaches();
    });

    // Reset page, close drawer and clear cache when groupId changes
    effect(() => {
      const current = this.groupId();
      if (this.prevGroupId !== current) {
        this.prevGroupId = current;
        untracked(() => {
          this.page.set(0);
          this.selectedStudentId.set(null);
          this.lastSelectedStudent.set(null);
          this.gradesService.clearGradebookCache();
        });
      }
    });

    // Handle page errors when drawer navigation was pending
    effect(() => {
      if (this.gradebookPage.status() === 'error') {
        const pending = untracked(() => this.pendingDrawerSelection());
        if (pending) {
          this.pendingDrawerSelection.set(null);
          const lastPage = untracked(() => this.lastResponse()?.pagination.page);
          if (lastPage !== undefined && lastPage !== untracked(() => this.page())) {
            this.page.set(lastPage);
          }
        }
      }
    });

    // Debounce search typing ~300ms before it updates debouncedSearch; reset page synchronously
    effect(onCleanup => {
      const next = this.search().trim();
      if (next === untracked(this.debouncedSearch)) return;
      this.gradesService.clearGradebookCache();
      if (next === '') {
        this.page.set(0);
        this.debouncedSearch.set('');
        return;
      }
      const timer = setTimeout(() => {
        this.page.set(0);
        this.debouncedSearch.set(next);
      }, SEARCH_DEBOUNCE_MS);
      onCleanup(() => clearTimeout(timer));
    });

    // Handle responses: drawer pending step, deep link focus, vanished page, prefetch
    effect(() => {
      const res = this.gradebookPage.hasValue() ? this.gradebookPage.value() : undefined;
      if (!res) return;

      // 1. Resolve pending drawer navigation across page boundary
      const pending = untracked(this.pendingDrawerSelection);
      if (pending) {
        this.pendingDrawerSelection.set(null);
        if (untracked(this.selectedStudentId)) {
          const currentRows = this.rows();
          if (currentRows.length > 0) {
            const target =
              pending === 'first' ? currentRows[0] : currentRows[currentRows.length - 1];
            this.selectedStudentId.set(target.student.userId);
            this.lastSelectedStudent.set(target);
          }
        }
      }

      // 2. Resolve deep link focus
      const deepId = untracked(this.deepLinkTarget);
      if (res.focus) {
        if (res.focus.found) {
          this.deepLinkTarget.set(undefined);
          if (res.focus.page !== null && res.focus.page !== untracked(this.page)) {
            this.page.set(res.focus.page);
          }
          if (deepId) {
            this.selectedStudentId.set(deepId);
            const foundRow = this.rows().find(r => r.student.userId === deepId) ?? null;
            if (foundRow) {
              this.lastSelectedStudent.set(foundRow);
            }
          }
        } else {
          this.deepLinkTarget.set(undefined);
          this.selectedStudentId.set(null);
          this.lastSelectedStudent.set(null);
        }
      } else if (deepId) {
        this.deepLinkTarget.set(undefined);
        const match = this.rows().find(r => r.student.userId === deepId);
        if (match) {
          this.selectedStudentId.set(deepId);
          this.lastSelectedStudent.set(match);
        }
      }

      // 3. Vanished page: totalElements > 0 and page >= totalPages and students is empty
      const currentPage = untracked(this.page);
      if (
        res.students.length === 0 &&
        res.pagination.totalElements > 0 &&
        currentPage >= res.pagination.totalPages
      ) {
        this.page.set(Math.max(0, res.pagination.totalPages - 1));
      }

      // 4. Focus results after page load (not when page was requested)
      if (untracked(this.shouldFocusResultsAfterLoad)) {
        this.shouldFocusResultsAfterLoad.set(false);
        this.focusResults();
      }

      // 5. Prefetch next page if available
      const p = untracked(this.page);
      const totalP = res.pagination.totalPages;
      const cId = untracked(this.cohortId);
      if (cId && p + 1 < totalP) {
        this.gradesService
          .prefetchGradebookPage({
            cohortId: cId,
            page: p + 1,
            size: this.pageSize(),
            search: untracked(this.debouncedSearch).trim() || undefined,
            groupId: untracked(this.groupId).trim() || undefined,
          })
          .pipe(takeUntilDestroyed(this.destroyRef))
          .subscribe(); // error-toast-exempt: prefetch failures are silent and non-blocking
      }
    });
  }

  selectStudent(studentId: string | null): void {
    this.selectedStudentId.set(studentId);
    if (studentId) {
      const match = this.rows().find(row => row.student.userId === studentId) ?? null;
      if (match) {
        this.lastSelectedStudent.set(match);
      }
    } else {
      this.lastSelectedStudent.set(null);
    }
  }

  selectPreviousStudent(): void {
    if (!this.hasPreviousStudent()) return;
    const index = this.selectedStudentIndex();
    if (index > 0) {
      const prev = this.rows()[index - 1];
      if (prev) {
        this.selectedStudentId.set(prev.student.userId);
        this.lastSelectedStudent.set(prev);
      }
    } else if (this.page() > 0) {
      this.pendingDrawerSelection.set('last');
      this.page.set(this.page() - 1);
    }
  }

  selectNextStudent(): void {
    if (!this.hasNextStudent()) return;
    const index = this.selectedStudentIndex();
    const currentRows = this.rows();
    if (index >= 0 && index < currentRows.length - 1) {
      const next = currentRows[index + 1];
      if (next) {
        this.selectedStudentId.set(next.student.userId);
        this.lastSelectedStudent.set(next);
      }
    } else if (this.page() < this.totalPages() - 1) {
      this.pendingDrawerSelection.set('first');
      this.page.set(this.page() + 1);
    }
  }

  onDrawerKeydown(event: KeyboardEvent): void {
    if (
      this.annulTarget() !== null ||
      this.selectedStudentId() === null ||
      event.altKey ||
      event.ctrlKey ||
      event.metaKey
    ) {
      return;
    }
    if (isArrowKeyField(event.target)) {
      return;
    }
    if (event.key === 'ArrowRight' && this.hasNextStudent()) {
      event.preventDefault();
      this.selectNextStudent();
    } else if (event.key === 'ArrowLeft' && this.hasPreviousStudent()) {
      event.preventDefault();
      this.selectPreviousStudent();
    }
  }

  retryBreakdown(): void {
    this.breakdown.reload();
  }

  openAnnulAttempt(target: AttemptAnnulmentTarget): void {
    this.annulError.set('');
    this.annulTarget.set(target);
  }

  closeAnnulAttempt(): void {
    if (this.annulSaving()) return;
    this.annulTarget.set(null);
    this.annulError.set('');
  }

  confirmAnnulAttempt(reason: string): void {
    const target = this.annulTarget();
    const cohortId = this.cohortId();
    if (!target || !cohortId || this.annulSaving()) return;
    this.annulSaving.set(true);
    this.annulError.set('');
    this.attempts
      .annul({ challengeId: target.challengeId, cohortId }, target.attemptId, reason)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.annulSaving.set(false);
          this.annulTarget.set(null);
          this.toast.success(this.i18n.t('courses.grades.annul.done'));
          this.gradesService.clearGradebookCache();
          this.breakdown.reload();
          this.gradebookPage.reload();
        },
        error: (err: unknown) => {
          this.annulSaving.set(false);
          this.annulError.set(
            userErrorMessage(err, this.i18n, this.i18n.t('courses.grades.annul.failed')),
          );
          if (httpStatusOf(err) === 409) this.breakdown.reload();
        },
      });
  }

  /** Downloads what the professor is looking at: every page of the current filters. */
  exportCsv(): void {
    const id = this.cohortId();
    if (!id || this.totalElements() === 0 || this.exporting()) {
      return;
    }
    this.exporting.set(true);
    const columns = this.columns();
    const queryBase: GradebookPageQuery = {
      cohortId: id,
      page: 0,
      size: GRADEBOOK_CSV_BATCH_SIZE,
      search: this.debouncedSearch().trim() || undefined,
      groupId: this.groupId().trim() || undefined,
    };

    this.gradesService
      .loadGradebookBatch(queryBase, columns)
      .pipe(
        expand(
          batch =>
            batch.page + 1 < batch.totalPages
              ? this.gradesService.loadGradebookBatch(
                  { ...queryBase, page: batch.page + 1 },
                  columns,
                )
              : EMPTY,
          1,
        ),
        reduce((all: GradebookRow[], batch) => all.concat(batch.rows), []),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: rows => {
          this.exporting.set(false);
          const challengeId = this.challengeFilter();
          const rowsToExport = challengeId
            ? rows.map(row => {
                const cells = row.cells.filter(cell => cell.challengeId === challengeId);
                return {
                  ...row,
                  cells,
                  passedChallenges: cells.filter(cell => cell.state === 'passed').length,
                  pendingCorrections: cells.filter(cell => cell.state === 'pendingCorrection')
                    .length,
                };
              })
            : rows;

          const t = (key: string): string => this.i18n.t('courses.grades.' + key);
          const csv = gradebookCsv(
            this.shownColumns(),
            rowsToExport,
            {
              student: t('table.student'),
              studentNumber: t('csv.studentNumber'),
              final: t('table.final'),
              status: t('table.status'),
              cellState: Object.fromEntries(
                CELL_STATES.map(state => [state, t('cell.' + state)]),
              ) as Record<GradeCellState, string>,
              courseStatus: Object.fromEntries(
                COURSE_STATUSES.map(status => [status, t('status.' + status)]),
              ) as Record<CourseGradeStatus, string>,
            },
            this.i18n.locale(),
          );
          this.exportService.saveBlob(
            new Blob([csv], { type: 'text/csv;charset=utf-8' }),
            this.i18n.t('courses.grades.export.fileName', { id }),
          );
          this.toast.success(
            this.i18n.t('courses.grades.export.done', { count: rowsToExport.length }),
          );
        },
        error: (err: unknown) => {
          this.exporting.set(false);
          this.toast.error(
            userErrorMessage(err, this.i18n, this.i18n.t('courses.grades.export.failed')),
          );
        },
      });
  }

  retry(): void {
    this.gradesService.clearGradebookCache();
    this.gradebookPage.reload();
  }

  setGroupId(groupId: string): void {
    if (this.groupId() === groupId) return;
    this.groupId.set(groupId);
  }

  clearFilters(): void {
    this.gradesService.clearGradebookCache();
    this.search.set(NO_GRADEBOOK_FILTERS.search);
    this.debouncedSearch.set('');
    this.groupId.set('');
    this.page.set(0);
    this.setChallengeFilter('');
  }

  setChallengeFilter(challengeId: string): void {
    if (challengeId === this.challengeFilter()) return;
    this.challengeFilter.set(challengeId);
    this.page.set(0);
    this.selectedStudentId.set(null);
    this.lastSelectedStudent.set(null);
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { challengeId: challengeId || null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  onPageChange(newPage: number): void {
    this.pendingDrawerSelection.set(null);
    this.selectedStudentId.set(null);
    this.lastSelectedStudent.set(null);
    this.page.set(newPage);
    this.shouldFocusResultsAfterLoad.set(true);
  }

  onPageSizeChange(newSize: number): void {
    this.pendingDrawerSelection.set(null);
    this.selectedStudentId.set(null);
    this.lastSelectedStudent.set(null);
    this.pageSize.set(newSize);
    this.page.set(0);
    this.shouldFocusResultsAfterLoad.set(true);
  }

  focusResults(): void {
    this.results()?.nativeElement.focus();
  }
}
