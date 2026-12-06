import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  effect,
  inject,
  Injector,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { rxResource } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { catchError, of } from 'rxjs';
import {
  BreadcrumbService,
  PageCrumb,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import { CohortGradesService } from '../../../../courses/data-access/cohort-grades.service';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';
import { finalize } from 'rxjs';
import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericDrawer,
  GenericEmptyState,
  GenericInput,
  GenericPagination,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericSpinner,
  GenericTextarea,
} from '@2026-p4-fe/ui';
import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { ErrorStateComponent } from '../../../../../core/ui/error-state/error-state.component';
import { PageComponent } from '../../../../../core/layout/page/page.component';
import { PAGE_SIZE_OPTIONS } from '../../../../../core/pagination';
import { correctionFailure, reasonError } from '../../data-access/correction-grading';
import { isCorrectionExpired } from '../../data-access/correction-deadline';
import { gradeError, typedCents } from '../../data-access/grade-input';
import { formatInScale, toStoredCents } from '../../data-access/grade-scale';
import {
  bulkGradeError,
  bulkBatchError,
  bulkReasonError,
  calculateBulkImpact,
  hasDivergentMaxPoints,
  summarizeBulkErrors,
} from '../../data-access/settled-corrections-bulk';
import {
  BulkImpactSummary,
  BulkRectifyMode,
  BulkRectifyResponse,
  SettledCorrectionAnswer,
} from '../../data-access/settled-corrections.models';
import {
  filterSettledCorrections,
  readSettledCorrectionFilters,
  settledQuestionChoices,
  SettledCorrectionFilters,
} from '../../data-access/settled-corrections-filters';
import {
  BulkRectifyPartialFailure,
  SettledCorrectionsService,
} from '../../data-access/settled-corrections.service';
import { FieldHelpComponent } from '../../../ui/field-help/field-help.component';
import { CorrectionCardComponent } from '../../ui/correction-card/correction-card.component';
import { AppealQueuePageComponent } from '../appeal-queue-page/appeal-queue-page.component';

/** How long the card of a settled answer stays lit. */
const SETTLED_FEEDBACK_MS = 6000;

@Component({
  selector: 'app-rectify-answers-page',
  imports: [
    AppealQueuePageComponent,
    PageComponent,
    CorrectionCardComponent,
    ErrorStateComponent,
    FieldHelpComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericDrawer,
    GenericEmptyState,
    GenericInput,
    GenericPagination,
    GenericRadioGroup,
    GenericSelect,
    GenericSkeleton,
    GenericSpinner,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './rectify-answers-page.component.html',
  styleUrl: './rectify-answers-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RectifyAnswersPageComponent {
  private readonly service = inject(SettledCorrectionsService);
  private readonly permissions = inject(PermissionsService);
  private readonly cohortContext = inject(CohortContextFacade);
  private readonly route = inject(ActivatedRoute);
  /** The course the answers are rectified in, from the link: the context singleton may hold another one. */
  private readonly cohortId = this.route.snapshot.queryParamMap.get('cohortId') ?? undefined;
  readonly canCorrect = computed(() => {
    if (!this.permissions.can('correctTheoreticalAnswers')) return false;
    if (!this.cohortId) return !this.cohortContext.cohort() || this.cohortContext.canWrite();
    return this.cohortContext.cohort()?.id === this.cohortId && this.cohortContext.canWrite();
  });
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly breadcrumbs = inject(BreadcrumbService);
  private readonly courses = inject(CoursesService);
  private readonly gradebook = inject(CohortGradesService);

  readonly courseCohortId = computed(() => this.query().get('cohortId'));

  private readonly crumbCourse = rxResource({
    params: () => this.courseCohortId() ?? undefined,
    stream: ({ params }) =>
      this.courses.getCohortById(params).pipe(catchError(() => of(undefined))),
  });

  readonly parentCrumb = computed<ParentCrumb>(() => {
    const cohortId = this.courseCohortId();
    const challengeId = this.challengeId();
    if (cohortId) {
      const course = this.crumbCourse.hasValue() ? this.crumbCourse.value() : undefined;
      const courseLabel = course ? cohortDisplayName(course) : null;
      const crumbs: PageCrumb[] = [
        { label: this.i18n.t('navbar.items.courses'), path: '/courses' },
      ];
      if (courseLabel) {
        crumbs.push({
          label: courseLabel,
          path: `/courses/${encodeURIComponent(cohortId)}/general`,
        });
      }
      if (challengeId) {
        crumbs.push({
          label: this.i18n.t('submissionTracking.title'),
          path: `/challenges/${encodeURIComponent(challengeId)}/tracking?cohortId=${encodeURIComponent(cohortId)}`,
        });
      }
      return crumbs;
    }
    return null;
  });
  private readonly params = toSignal(this.route.paramMap, {
    initialValue: this.route.snapshot.paramMap,
  });
  private readonly query = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });
  readonly challengeId = computed(() => this.params().get('challengeId')?.trim() ?? undefined);
  /** The theoretical challenges of the course: the options of the selector and the name of this one. */
  readonly courseChallenges = rxResource({
    params: () => this.courseCohortId() ?? undefined,
    stream: ({ params }) => this.gradebook.theoreticalChallenges(params),
  });
  readonly challengeList = computed(
    () => (this.courseChallenges.hasValue() ? this.courseChallenges.value() : undefined) ?? [],
  );
  readonly challengeName = computed(
    () => this.challengeList().find(item => item.challengeId === this.challengeId())?.title ?? '',
  );
  readonly challengeOptions = computed<GenericSelectOption[]>(() =>
    this.challengeList().map(item => ({ value: item.challengeId, label: item.title })),
  );
  /** The name of the challenge is the title; the rectification is its subtitle, once the name is known. */
  readonly pageTitle = computed(() => this.challengeName() || this.i18n.t('rectifyAnswers.title'));
  readonly pageSubtitle = computed(() =>
    this.challengeName() ? this.i18n.t('rectifyAnswers.title') : undefined,
  );
  /** Without the course in the link there is no list of challenges and nothing to rectify against it. */
  readonly missingCourse = computed(() => !this.courseCohortId());
  /** The versions of the quiz with attempts in this course, from the quiz service: the engine does not know them. */
  readonly versions = this.service.versions(this.challengeId, () => this.cohortId);
  /** The version in the link if it is one of them, else the newest. */
  readonly selectedVersion = computed(() => {
    const versions = this.versions.value() ?? [];
    const wanted = this.query().get('version');
    return versions.find(version => version.contentId === wanted) ?? versions[0];
  });
  readonly contentId = computed(() => this.selectedVersion()?.contentId);
  /** The number of the version being rectified, shown on each answer as context without any student identity. */
  readonly versionNumber = computed(() => this.selectedVersion()?.versionNumber);
  readonly versionOptions = computed<GenericSelectOption[]>(() =>
    (this.versions.value() ?? []).map(version => ({
      value: version.contentId,
      label: this.i18n.t(
        version.attempts === 1
          ? 'rectifyAnswers.filters.versionOptionOne'
          : 'rectifyAnswers.filters.versionOption',
        { number: version.versionNumber, attempts: version.attempts },
      ),
    })),
  );
  readonly backTree = computed(() =>
    this.router.createUrlTree(['/challenges', this.challengeId(), 'tracking'], {
      queryParams: { cohortId: this.query().get('cohortId') },
    }),
  );
  readonly resource = this.service.resource(this.contentId, () => this.cohortId);
  /** The server refused the read: a missing permission, not a failure to retry. */
  readonly forbidden = computed(
    () =>
      httpStatusOf(this.versions.error()) === 403 || httpStatusOf(this.resource.error()) === 403,
  );
  readonly items = computed(() => this.resource.value() ?? []);
  readonly filters = computed(() =>
    readSettledCorrectionFilters(
      {
        question: this.query().get('question'),
        result: this.query().get('result'),
        graded_by: this.query().get('graded_by'),
      },
      this.items(),
    ),
  );
  readonly filteredItems = computed(() => filterSettledCorrections(this.items(), this.filters()));
  /** The filters the professor can reach from the card: question is always on screen, so it is not counted. */
  readonly hasActiveFilters = computed(() => {
    const f = this.filters();
    return !!(f.question || f.result || f.gradedBy);
  });
  /** The active filters behind «More filters»: the result and who graded, shown as a count on the button. */
  readonly moreActiveCount = computed(
    () => (this.filters().result ? 1 : 0) + (this.filters().gradedBy ? 1 : 0),
  );
  /** Whether the less used filters are shown; they stay in the DOM either way. */
  readonly moreOpen = signal(false);
  /** The answers go by pages: a version with many attempts would otherwise be one endless column. */
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  protected readonly pageSize = signal(PAGE_SIZE_OPTIONS.list[0]);
  private readonly page = signal(0);
  /** The page shown, kept inside the list when a settle or a filter leaves it shorter. */
  protected readonly currentPage = computed(() =>
    Math.min(
      this.page(),
      Math.max(0, Math.ceil(this.filteredItems().length / this.pageSize()) - 1),
    ),
  );
  protected readonly pagedItems = computed(() => {
    const start = this.currentPage() * this.pageSize();
    return this.filteredItems().slice(start, start + this.pageSize());
  });
  /** What the professor filters by: a new version or filter starts again from the first page. */
  private readonly filterKey = computed(() =>
    ['version', 'question', 'result', 'graded_by'].map(key => this.query().get(key)).join('|'),
  );
  private readonly restartPage = effect(() => {
    this.filterKey();
    untracked(() => this.page.set(0));
  });

  protected setPage(page: number): void {
    this.page.set(page);
  }

  protected setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }
  /** `appealed` swaps the settled answers for the appeals still waiting in any version of this challenge (HU122). */
  readonly status = computed<'' | 'appealed'>(() =>
    this.query().get('status') === 'appealed' ? 'appealed' : '',
  );
  /** Something the answers depend on is still being read: the filters wait, but stay in place. */
  readonly answersLoading = computed(() => this.versions.isLoading() || this.resource.isLoading());
  /**
   * The answer filters belong to the settled answers of the current quiz. They stay on screen next to
   * the status one, so the row never changes shape, and are disabled while those answers load, when
   * the appeals are shown, when there is no quiz to filter or when the read failed.
   */
  readonly answerFiltersDisabled = computed(
    () =>
      this.answersLoading() ||
      this.status() === 'appealed' ||
      !!this.resource.error() ||
      !!this.versions.error() ||
      !this.contentId(),
  );
  readonly statusOptions = computed<GenericSelectOption[]>(() => [
    { value: '', label: this.i18n.t('rectifyAnswers.filters.statusOptions.none') },
    { value: 'appealed', label: this.i18n.t('rectifyAnswers.filters.statusOptions.appealed') },
  ]);
  readonly questionOptions = computed<GenericSelectOption[]>(() => [
    { value: '', label: this.i18n.t('rectifyAnswers.filters.allQuestions') },
    ...settledQuestionChoices(this.items()).map(question => ({
      value: String(question.id),
      label: this.i18n.t('rectifyAnswers.filters.questionOption', {
        number: question.number,
        statement:
          question.statement.length > 72
            ? question.statement.slice(0, 72) + '…'
            : question.statement,
        count: question.count,
      }),
    })),
  ]);
  readonly resultOptions = computed<GenericSelectOption[]>(() => [
    { value: '', label: this.i18n.t('rectifyAnswers.filters.all') },
    ...(['correct', 'partial', 'failed'] as const).map(result => ({
      value: result,
      label: this.i18n.t('rectifyAnswers.filters.results.' + result),
    })),
  ]);
  readonly sourceOptions = computed<GenericSelectOption[]>(() => [
    { value: '', label: this.i18n.t('rectifyAnswers.filters.all') },
    ...(['TEACHER', 'AI', 'AUTO'] as const).map(source => ({
      value: source,
      label: this.i18n.t('rectifyAnswers.sources.' + source),
    })),
  ]);
  readonly selected = signal<SettledCorrectionAnswer | null>(null);
  readonly history = this.service.history(() => this.selected()?.correctionId);
  readonly typed = signal<Record<string, string>>({});
  readonly reasons = signal<Record<string, string>>({});
  readonly errors = signal<Record<string, string>>({});
  readonly reasonErrors = signal<Record<string, string>>({});
  readonly submitting = signal<string | null>(null);
  /** The answer settled a moment ago: its card says so, because the list below stays where it is. */
  readonly justSettledId = signal<string | null>(null);
  private justSettledTimer?: ReturnType<typeof setTimeout>;
  private readonly _clearSettledTimer = this.destroyRef.onDestroy(() =>
    clearTimeout(this.justSettledTimer),
  );
  readonly expired = signal(false);
  /** Answers the service refused for a closed correction period: trying again would fail the same way. */
  readonly lockedIds = signal<ReadonlySet<string>>(new Set());
  readonly failed = signal(false);
  readonly failureMessage = signal('');
  private readonly expiredNotice = viewChild<ElementRef<HTMLElement>>('expiredNotice');

  // State of the bulk action
  readonly selectedQuestionId = computed<number | null>(() => {
    const q = this.filters().question;
    if (!q) return null;
    const num = Number(q);
    return Number.isSafeInteger(num) && num > 0 ? num : null;
  });
  readonly currentQuestionChoice = computed(() => {
    const qId = this.selectedQuestionId();
    if (qId === null) return null;
    return settledQuestionChoices(this.items()).find(q => q.id === qId) ?? null;
  });
  readonly hasDivergentMax = computed(() => hasDivergentMaxPoints(this.filteredItems()));
  readonly bulkDisabled = computed(
    () => !this.selectedQuestionId() || this.filteredItems().length === 0,
  );
  readonly truncatedQuestionStatement = computed(() => {
    const stmt = this.currentQuestionChoice()?.statement ?? '';
    return stmt.length > 72 ? stmt.slice(0, 72) + '…' : stmt;
  });

  readonly bulkDrawerOpen = signal(false);
  readonly bulkConfirmOpen = signal(false);
  /**
   * Once part of the answers changed, the criterion is fixed: the rest must go with the same one.
   * If the first batch failed nothing was applied, so the professor can still correct the form.
   */
  readonly bulkLocked = computed(
    () => this.bulkRemainingIds() !== null && (this.bulkResult()?.total ?? 0) > 0,
  );
  readonly bulkMode = signal<BulkRectifyMode>('FULL_SCORE');
  readonly bulkGrade = signal('');
  readonly bulkReason = signal('');
  readonly bulkSubmitting = signal(false);
  readonly bulkProgressCurrent = signal(0);
  readonly bulkProgressTotal = signal(0);
  readonly bulkDone = signal(false);
  readonly bulkResult = signal<BulkRectifyResponse | null>(null);
  readonly bulkBatchError = signal<string | null>(null);
  readonly bulkRemainingIds = signal<readonly string[] | null>(null);
  readonly bulkGradeErrorMsg = signal('');
  readonly bulkReasonErrorMsg = signal('');

  readonly bulkModeOptions = computed<GenericRadioOption[]>(() => [
    {
      value: 'FULL_SCORE',
      label: this.i18n.t('rectifyAnswers.bulk.modes.FULL_SCORE'),
      disabled: this.bulkLocked(),
    },
    {
      value: 'ZERO',
      label: this.i18n.t('rectifyAnswers.bulk.modes.ZERO'),
      disabled: this.bulkLocked(),
    },
    {
      value: 'POINTS',
      label: this.i18n.t('rectifyAnswers.bulk.modes.POINTS'),
      disabled: this.hasDivergentMax() || this.bulkLocked(),
    },
  ]);

  readonly maxPossibleGrade = computed(() => {
    const items = this.filteredItems();
    if (items.length === 0) return '0';
    const maxPoints = items[0]?.points ?? 0;
    const gradeScale = items[0]?.gradeScale ?? 100;
    return formatInScale(maxPoints, gradeScale, this.i18n.locale());
  });

  readonly bulkImpact = computed<BulkImpactSummary>(() => {
    return calculateBulkImpact(
      this.filteredItems(),
      this.bulkMode(),
      this.bulkGrade(),
      this.i18n.locale(),
    );
  });

  readonly filterSummaryText = computed(() => {
    // Only what the professor really filtered: the question is already in the heading of the panel.
    const f = this.filters();
    return {
      result: f.result ? this.i18n.t(`rectifyAnswers.filters.results.${f.result}`) : null,
      gradedBy: f.gradedBy ? this.i18n.t(`rectifyAnswers.sources.${f.gradedBy}`) : null,
    };
  });

  readonly bulkErrorsSummary = computed(() => {
    const res = this.bulkResult();
    if (!res || res.failed === 0) return [];
    return summarizeBulkErrors(res.results, this.i18n);
  });

  constructor() {
    if (this.cohortId) this.cohortContext.loadCohort(this.cohortId);
    this.breadcrumbs.bindParentCrumb(() => this.parentCrumb());
    effect(() => {
      this.challengeId();
      this.selected.set(null);
      this.typed.set({});
      this.reasons.set({});
      this.errors.set({});
      this.reasonErrors.set({});
      this.justSettledId.set(null);
      this.lockedIds.set(new Set());
      this.expired.set(false);
      this.failed.set(false);
      this.bulkDrawerOpen.set(false);
      this.bulkConfirmOpen.set(false);
      this.bulkDone.set(false);
      this.bulkResult.set(null);
      this.bulkBatchError.set(null);
      this.bulkRemainingIds.set(null);
    });
  }

  reloadContent(): void {
    this.versions.reload();
  }

  /** Moves to another theoretical challenge of the course: its versions and answer filters start again. */
  setChallenge(challengeId: string): void {
    if (!challengeId || challengeId === this.challengeId()) return;
    void this.router.navigate(['/challenges/theoretical', challengeId, 'rectify'], {
      queryParams: { version: null, question: null, result: null, graded_by: null },
      queryParamsHandling: 'merge',
    });
  }

  /** Each version has its own questions, so the answer filters go with the switch. */
  setVersion(contentId: string): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { version: contentId || null, question: null, result: null, graded_by: null },
      queryParamsHandling: 'merge',
    });
  }

  setFilter(key: keyof SettledCorrectionFilters, value: string): void {
    this.navigateFilters({ ...this.filters(), [key]: value });
  }

  setStatus(value: string): void {
    // The settled-answer filters mean nothing for appeals, so they go with the switch.
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: {
        status: value === 'appealed' ? value : null,
        question: null,
        result: null,
        graded_by: null,
      },
      queryParamsHandling: 'merge',
    });
  }

  toggleMore(): void {
    this.moreOpen.update(open => !open);
  }

  clearFilters(): void {
    this.navigateFilters({ question: '', result: '', gradedBy: '' });
  }

  private navigateFilters(filters: Readonly<Record<keyof SettledCorrectionFilters, string>>): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: {
        question: filters.question || null,
        result: filters.result || null,
        graded_by: filters.gradedBy || null,
      },
      queryParamsHandling: 'merge',
    });
  }

  score(score: number, item: SettledCorrectionAnswer): string {
    return formatInScale(score, item.gradeScale, this.i18n.locale());
  }

  suggestionOf(item: SettledCorrectionAnswer): string | null {
    const points = item.suggestion?.suggestedPoints;
    return points == null ? null : this.score(points, item);
  }

  /** A short reference to the answer, to tell cards apart: the answers are anonymous, so no student is named. */
  answerRef(item: SettledCorrectionAnswer): string {
    return item.correctionId.slice(0, 6);
  }

  /** Lights the card of the answer just settled for a few seconds, and says it in a toast too. */
  private markSettled(correctionId: string): void {
    clearTimeout(this.justSettledTimer);
    this.justSettledId.set(correctionId);
    this.toast.success(this.i18n.t('rectifyAnswers.saved'));
    this.justSettledTimer = setTimeout(() => this.justSettledId.set(null), SETTLED_FEEDBACK_MS);
  }

  type(id: string, value: string): void {
    if (this.justSettledId() === id) this.justSettledId.set(null);
    this.typed.update(all => ({ ...all, [id]: value }));
    this.errors.update(all => ({ ...all, [id]: '' }));
  }

  typeReason(id: string, value: string): void {
    this.reasons.update(all => ({ ...all, [id]: value }));
    this.reasonErrors.update(all => ({ ...all, [id]: '' }));
  }

  settle(item: SettledCorrectionAnswer): void {
    if (!this.canCorrect()) return;
    if (this.submitting() !== null) return;
    const challengeId = this.challengeId();
    const typed = this.typed()[item.correctionId] ?? this.score(item.currentScore, item);
    const reason = this.reasons()[item.correctionId] ?? '';
    const invalidGrade = gradeError(this.i18n, typed, item);
    const invalidReason = reasonError(this.i18n, reason, true);
    this.errors.update(all => ({ ...all, [item.correctionId]: invalidGrade ?? '' }));
    this.reasonErrors.update(all => ({ ...all, [item.correctionId]: invalidReason ?? '' }));
    if (invalidGrade || invalidReason) {
      afterNextRender(
        () =>
          [...this.host.nativeElement.querySelectorAll<HTMLElement>('[data-correction]')]
            .find(card => card.dataset['correction'] === item.correctionId)
            ?.querySelector<HTMLElement>('[aria-invalid="true"]')
            ?.focus(),
        { injector: this.injector },
      );
      return;
    }
    this.submitting.set(item.correctionId);
    this.justSettledId.set(null);
    this.expired.set(false);
    this.failed.set(false);
    this.service
      .settle(item.correctionId, toStoredCents(typedCents(typed), item.gradeScale) / 100, reason)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.submitting.set(null)),
      )
      .subscribe({
        next: () => {
          if (challengeId !== this.challengeId()) return;
          this.typed.update(({ [item.correctionId]: _sent, ...rest }) => rest);
          this.reasons.update(({ [item.correctionId]: _sent, ...rest }) => rest);
          this.markSettled(item.correctionId);
          this.resource.reload();
          if (this.selected()?.correctionId === item.correctionId) this.history.reload();
        },
        error: (error: unknown) => {
          if (challengeId !== this.challengeId()) return;
          if (isCorrectionExpired(error)) {
            this.expired.set(true);
            this.lockedIds.update(ids => new Set(ids).add(item.correctionId));
            afterNextRender(() => this.expiredNotice()?.nativeElement.focus(), {
              injector: this.injector,
            });
          } else {
            const failure = correctionFailure(this.i18n, error);
            const { reason, points } = failure;
            if (reason) this.reasonErrors.update(all => ({ ...all, [item.correctionId]: reason }));
            if (points) this.errors.update(all => ({ ...all, [item.correctionId]: points }));
            this.failureMessage.set(failure.message);
            this.failed.set(!failure.reason && !failure.points);
          }
        },
      });
  }

  openBulkDrawer(): void {
    if (!this.canCorrect()) return;
    if (this.bulkDisabled()) return;
    this.bulkDrawerOpen.set(true);
    this.bulkMode.set('FULL_SCORE');
    this.bulkGrade.set('');
    this.bulkReason.set('');
    this.bulkSubmitting.set(false);
    this.bulkProgressCurrent.set(0);
    this.bulkProgressTotal.set(this.filteredItems().length);
    this.bulkDone.set(false);
    this.bulkResult.set(null);
    this.bulkBatchError.set(null);
    this.bulkRemainingIds.set(null);
    this.bulkGradeErrorMsg.set('');
    this.bulkReasonErrorMsg.set('');
  }

  closeBulkDrawer(): void {
    if (this.bulkSubmitting()) return;
    this.bulkDrawerOpen.set(false);
  }

  setBulkMode(value: string | undefined): void {
    if (this.bulkLocked()) return;
    if (value === 'FULL_SCORE' || value === 'ZERO') {
      this.bulkMode.set(value);
      this.bulkGradeErrorMsg.set('');
    } else if (value === 'POINTS' && !this.hasDivergentMax()) {
      this.bulkMode.set(value);
      this.bulkGradeErrorMsg.set('');
    }
  }

  setBulkGrade(value: string): void {
    if (this.bulkLocked()) return;
    this.bulkGrade.set(value);
    this.bulkGradeErrorMsg.set('');
  }

  setBulkReason(value: string): void {
    if (this.bulkLocked()) return;
    this.bulkReason.set(value);
    this.bulkReasonErrorMsg.set('');
  }

  /** Validates the form and asks the professor to confirm: a bulk change of grades is hard to undo. */
  confirmBulk(): void {
    if (this.bulkSubmitting() || this.bulkDone() || this.bulkLocked()) return;
    const items = this.filteredItems();
    if (items.length === 0 || !this.contentId() || this.selectedQuestionId() === null) return;

    if (this.bulkMode() === 'POINTS') {
      if (this.hasDivergentMax()) {
        this.bulkGradeErrorMsg.set(this.i18n.t('rectifyAnswers.bulk.divergentMaxWarning'));
        return;
      }
      const gradeErr = bulkGradeError(this.i18n, this.bulkGrade(), items);
      this.bulkGradeErrorMsg.set(gradeErr ?? '');
      if (gradeErr) {
        this.focusFirstInvalidInDrawer();
        return;
      }
    } else {
      this.bulkGradeErrorMsg.set('');
    }

    const reasonErr = bulkReasonError(this.i18n, this.bulkReason());
    this.bulkReasonErrorMsg.set(reasonErr ?? '');
    if (reasonErr) {
      this.focusFirstInvalidInDrawer();
      return;
    }

    this.bulkConfirmOpen.set(true);
  }

  /** Sends the bulk rectification once the professor confirmed it. */
  submitBulk(): void {
    if (!this.canCorrect()) return;
    this.bulkConfirmOpen.set(false);
    const contentId = this.contentId();
    const questionId = this.selectedQuestionId();
    const ids = this.filteredItems().map(item => item.correctionId);
    if (this.bulkSubmitting() || this.bulkDone() || !contentId || questionId === null) return;
    if (ids.length === 0) return;
    this.executeBulk(
      contentId,
      questionId,
      ids,
      this.bulkMode(),
      this.bulkPoints(),
      this.bulkReason(),
    );
  }

  /** Sends what is left after a partial failure, with the same criterion as the rest. */
  retryBulkRemaining(): void {
    if (this.bulkSubmitting() || this.bulkDone()) return;
    const contentId = this.contentId();
    const questionId = this.selectedQuestionId();
    const remaining = this.bulkRemainingIds();
    if (!contentId || questionId === null || !remaining || remaining.length === 0) return;
    this.executeBulk(
      contentId,
      questionId,
      remaining,
      this.bulkMode(),
      this.bulkPoints(),
      this.bulkReason(),
    );
  }

  /** The grade of POINTS mode out of 100, as the service takes it; null in the other modes. */
  private bulkPoints(): number | null {
    if (this.bulkMode() !== 'POINTS') return null;
    const gradeScale = this.filteredItems()[0]?.gradeScale ?? 100;
    return toStoredCents(typedCents(this.bulkGrade()), gradeScale) / 100;
  }

  private focusFirstInvalidInDrawer(): void {
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLElement>('generic-drawer [aria-invalid="true"]')
          ?.focus(),
      { injector: this.injector },
    );
  }

  /**
   * Says why a batch failed. A 400 is not always "too large": the grade or the reason can be the problem.
   * @param cause what the failed request answered
   * @returns the text for the professor
   */
  private bulkErrorText(cause: unknown): string {
    return bulkBatchError(cause, this.i18n);
  }

  private executeBulk(
    contentId: string,
    questionId: number,
    correctionIds: readonly string[],
    mode: BulkRectifyMode,
    points: number | null,
    reason: string,
  ): void {
    this.bulkSubmitting.set(true);
    this.bulkBatchError.set(null);
    const total = this.filteredItems().length;
    this.bulkProgressTotal.set(total);

    const alreadyCompleted = total - correctionIds.length;
    this.bulkProgressCurrent.set(alreadyCompleted);

    this.service
      .bulkRectify(
        { contentId, questionId, correctionIds, mode, points, reason },
        (completed, _batchTotal) => {
          this.bulkProgressCurrent.set(alreadyCompleted + completed);
        },
      )
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.bulkSubmitting.set(false)),
      )
      .subscribe({
        next: res => {
          const previousRes = this.bulkResult();
          const combined = previousRes
            ? {
                total: previousRes.total + res.total,
                updated: previousRes.updated + res.updated,
                unchanged: previousRes.unchanged + res.unchanged,
                failed: previousRes.failed + res.failed,
                results: [...previousRes.results, ...res.results],
              }
            : res;
          this.bulkResult.set(combined);
          this.bulkDone.set(true);
          this.bulkRemainingIds.set(null);
          this.resource.reload();
        },
        error: (err: unknown) => {
          const partial = err as Partial<BulkRectifyPartialFailure>;
          if (partial?.partialResponse) {
            const previousRes = this.bulkResult();
            const combined = previousRes
              ? {
                  total: previousRes.total + partial.partialResponse.total,
                  updated: previousRes.updated + partial.partialResponse.updated,
                  unchanged: previousRes.unchanged + partial.partialResponse.unchanged,
                  failed: previousRes.failed + partial.partialResponse.failed,
                  results: [...previousRes.results, ...partial.partialResponse.results],
                }
              : partial.partialResponse;
            this.bulkResult.set(combined);
            this.bulkRemainingIds.set(partial.remainingIds ?? null);
          }

          this.bulkBatchError.set(this.bulkErrorText(partial?.cause ?? err));
        },
      });
  }
}
