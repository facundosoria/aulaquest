import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, UrlTree } from '@angular/router';
import { catchError, of } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericDisclosure,
  GenericPageLoading,
  GenericSpinner,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericTextarea,
  Tone,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../core/pagination';
import {
  BreadcrumbService,
  PageCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../../core/layout/page/page.component';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { ErrorStateComponent } from '../../../../../core/ui/error-state/error-state.component';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import {
  authoringReturnQueryParams,
  readChallengeAuthoringContext,
} from '../../../utils/challenge-authoring-context.util';
import { GradingPlanService } from '../../data-access/grading-plan.service';
import { GradingPlanVersion } from '../../data-access/grading-plan.models';
import {
  GradingRecalculation,
  OutcomeStatus,
  PinnedVersion,
  RecalculationOutcome,
  RecalculationPreview,
  RecalculationProblem,
  ResolutionKind,
} from '../../data-access/grading-recalculation.models';
import { GradingRecalculationService } from '../../data-access/grading-recalculation.service';
import {
  RecalculationErrorKind,
  affectedKey,
  classifyRecalculationError,
  outcomeCounts,
  outcomeStatusKey,
  problemKey,
  recalculationProblems,
  resolutionKey,
  skipReasonKey,
  submitBlock,
} from '../../data-access/grading-recalculation.rules';

/** Longest reason the page sends; the backend keeps 1000 characters. */
const MAX_REASON_LENGTH = 1000;

/** Page state of the challenge and its active plan, as the teacher sees it. */
type LoadState = 'loading' | 'ready' | 'not-available' | 'error';

/** Page state of the active plan: none is active, or it could not be read. */
type PlanState = 'loading' | 'active' | 'none' | 'error';

/** Page state of the preview. */
type PreviewState = 'idle' | 'loading' | 'ready' | 'error';

/** A conflict decision that failed: which attempt, and whether the outcome changed under the teacher. */
interface ResolveFailure {
  readonly attemptId: string;
  readonly stale: boolean;
}

/**
 * One result row, flattened to the primitive values the kit table accepts. Every text is already translated, so
 * the cell templates only interpolate them.
 */
interface OutcomeTableRow extends GenericTableRow {
  id: string;
  attemptId: string;
  status: OutcomeStatus;
  statusLabel: string;
  detail: string;
  conflict: boolean;
  keepLabel: string;
  takeLabel: string;
}

/**
 * Recalculates the grades of one challenge row (the base or a variant) after its grading plan changed, in the
 * order the teacher decides: see the active plan version, see what would change, say why, confirm once, read the
 * result, and decide each conflict. Nothing changes a grade until the confirmation, and the page says so.
 *
 * The backend refuses a whole recalculation when one original version cannot be recalculated; the page shows each
 * reason in words and does not offer the confirmation for it. A conflict is a grade the teacher set by hand after
 * the automatic one: the page never overwrites it, only offers the two decisions.
 */
@Component({
  selector: 'tpi-grading-recalculation-page',
  imports: [
    ErrorStateComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericDisclosure,
    GenericPageLoading,
    GenericSpinner,
    GenericTable,
    GenericTableCell,
    GenericTextarea,
    PageComponent,
    TPipe,
  ],
  templateUrl: './grading-recalculation-page.component.html',
  styleUrl: './grading-recalculation-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingRecalculationPageComponent {
  private readonly service = inject(GradingRecalculationService);
  private readonly plans = inject(GradingPlanService);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);

  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly courses = inject(CoursesService);

  /** The row to recalculate, from the route. */
  readonly challengeId = input.required<string>();

  private readonly queryParams = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  private readonly authoringContext = computed(() =>
    readChallengeAuthoringContext(this.queryParams()),
  );

  private readonly crumbCourse = rxResource({
    params: () => this.authoringContext().courseCohortId ?? undefined,
    stream: ({ params }) =>
      this.courses.getCohortById(params).pipe(catchError(() => of(undefined))),
  });

  /** Opened from the course grades page, which keeps its way back: it goes straight there. */
  private readonly gradesUrl = computed(() => {
    const context = this.authoringContext();
    return context.returnTo === 'grades' ? (context.returnUrl ?? null) : null;
  });

  /**
   * The grades page it was opened from, or else the editor of the row, with the way back it was
   * opened with so leaving it still reaches the course.
   */
  protected readonly backLink = computed<UrlTree>(() => {
    const gradesUrl = this.gradesUrl();
    if (gradesUrl) return this.router.parseUrl(gradesUrl);
    return this.router.createUrlTree(['/challenges', 'practical', 'edit', this.challengeId()], {
      queryParams: authoringReturnQueryParams(this.queryParams()),
    });
  });

  protected readonly backLabelKey = computed(() =>
    this.gradesUrl()
      ? 'challengeVariants.recalculation.backToGrades'
      : 'challengeVariants.recalculation.back',
  );

  private readonly resultHeading = viewChild<ElementRef<HTMLElement>>('resultHeading');

  protected readonly maxReasonLength = MAX_REASON_LENGTH;
  protected readonly title = signal('');
  protected readonly loadState = signal<LoadState>('loading');
  protected readonly planState = signal<PlanState>('loading');
  protected readonly activePlan = signal<GradingPlanVersion | null>(null);
  protected readonly preview = signal<RecalculationPreview | null>(null);
  protected readonly previewState = signal<PreviewState>('idle');
  protected readonly reason = signal('');
  protected readonly reasonError = signal('');
  protected readonly confirmOpen = signal(false);
  /** What happens once the teacher recalculates: closed until the teacher asks to read it. */
  protected readonly outcomesOpen = signal(false);
  /** The outcomes an attempt can end in, in the order the result lists them. */
  protected readonly outcomeKinds = ['APPLIED', 'UNCHANGED', 'CONFLICT', 'SKIPPED'] as const;
  protected readonly submitting = signal(false);
  /** Why the last recalculation request was refused, shown above the preview. */
  protected readonly refusal = signal<RecalculationErrorKind | null>(null);
  protected readonly refusedProblems = signal<readonly RecalculationProblem[]>([]);
  protected readonly recalculation = signal<GradingRecalculation | null>(null);
  protected readonly reloading = signal(false);
  protected readonly resolving = signal<string | null>(null);
  protected readonly resolveFailure = signal<ResolveFailure | null>(null);

  protected readonly hasActivePlan = computed(() => this.activePlan() !== null);

  /** Blocks the confirmation, or null when it can be sent. Empty reason is not a block: it is shown on the field. */
  protected readonly blocked = computed(() =>
    submitBlock({
      hasActivePlan: this.hasActivePlan(),
      preview: this.preview(),
      reason: this.reason(),
      busy: this.submitting(),
    }),
  );

  /** Attempts the recalculation would change. */
  protected readonly affectedCount = computed(() => this.preview()?.affectedCount ?? 0);
  /** Key of the sentence that states the count, one of none, one or many. */
  protected readonly affectedSentence = computed(
    () => `challengeVariants.recalculation.preview.affected.${affectedKey(this.affectedCount())}`,
  );
  /** Key of the confirmation button label for the count. */
  protected readonly actionSentence = computed(
    () => `challengeVariants.recalculation.confirm.action.${affectedKey(this.affectedCount())}`,
  );

  /** Why the confirmation is off, in words, or null when there is nothing to say. */
  protected readonly blockedSentence = computed<string | null>(() => {
    switch (this.blocked()) {
      case 'nothing-affected':
        return 'challengeVariants.recalculation.confirm.nothingToDo';
      case 'incompatible':
        return 'challengeVariants.recalculation.confirm.blockedByPlan';
      default:
        return null;
    }
  });

  /** Original versions that cannot be recalculated, each with the reasons in words. */
  protected readonly blockingVersions = computed<readonly PinnedVersion[]>(
    () => this.preview()?.pinnedVersions.filter(version => version.problems.length > 0) ?? [],
  );

  protected readonly outcomes = computed<readonly RecalculationOutcome[]>(
    () => this.recalculation()?.items ?? [],
  );
  protected readonly counts = computed(() => outcomeCounts(this.outcomes()));

  /** Conflicts still waiting for the teacher's decision. */
  protected readonly openConflicts = computed(() => this.counts().CONFLICT);

  /** Rows the result table shows per page. */
  /** Rows per page of the result table; the pager changes it. */
  protected readonly tablePageSize = persistedPageSize(PAGE_SIZE.list);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;

  /** Columns of the result table. */
  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      {
        key: 'attemptId',
        header: this.i18n.t('challengeVariants.recalculation.result.columns.attempt'),
      },
      {
        key: 'status',
        header: this.i18n.t('challengeVariants.recalculation.result.columns.status'),
      },
      {
        key: 'detail',
        header: this.i18n.t('challengeVariants.recalculation.result.columns.details'),
      },
      {
        key: 'decision',
        header: this.i18n.t('challengeVariants.recalculation.result.columns.decision'),
      },
    ];
  });

  /** One table row per attempt of the recalculation, with its texts and its decision labels. */
  protected readonly tableRows = computed<OutcomeTableRow[]>(() => {
    this.i18n.lang();
    return this.outcomes().map(item => ({
      id: item.attemptId,
      attemptId: item.attemptId,
      status: item.status,
      statusLabel: this.i18n.t(this.statusKey(item)),
      detail: this.detailText(item),
      conflict: item.status === 'CONFLICT',
      keepLabel: this.keepLabel(item.attemptId),
      takeLabel: this.takeLabel(item.attemptId),
    }));
  });

  protected readonly subtitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t('challengeVariants.recalculation.subtitle', { title: this.title() });
  });

  constructor() {
    inject(BreadcrumbService).bindParentCrumb(() => {
      this.i18n.lang();
      const courseId = this.authoringContext().courseCohortId;
      const course = this.crumbCourse.hasValue() ? this.crumbCourse.value() : undefined;
      const crumbs: PageCrumb[] = [];
      if (courseId) {
        crumbs.push({ label: this.i18n.t('navbar.items.courses'), path: '/courses' });
        if (course?.id === courseId) {
          crumbs.push({
            label: cohortDisplayName(course),
            path: `/courses/${encodeURIComponent(courseId)}/general`,
          });
        }
      }
      const gradesUrl = this.gradesUrl();
      if (gradesUrl) {
        crumbs.push({
          label: this.i18n.t('courses.routes.grades.title'),
          path: gradesUrl,
        });
      } else {
        crumbs.push({
          label: this.i18n.t('challengeForm.practical.editorTitle'),
          path: this.router.serializeUrl(this.backLink()),
        });
      }
      return crumbs;
    });
    effect(() => {
      const id = this.challengeId();
      untracked(() => this.load(id));
    });
  }

  /** Reads the row, its active plan and the preview. Used on entry and by every "again" action. */
  protected load(id: string): void {
    this.loadState.set('loading');
    this.planState.set('loading');
    this.activePlan.set(null);
    this.preview.set(null);
    this.previewState.set('idle');
    this.recalculation.set(null);
    this.refusal.set(null);
    this.refusedProblems.set([]);
    this.resolveFailure.set(null);
    this.reasonError.set('');

    this.service
      .challenge(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: challenge => {
          this.title.set(challenge.title);
          this.loadState.set('ready');
        },
        error: (error: unknown) => {
          // A row the teacher cannot see answers 404, which is the same as an unknown one: no detail is shown.
          this.loadState.set(httpStatusOf(error) === 404 ? 'not-available' : 'error');
        },
      });

    this.plans
      .read(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: state => {
          const active = state.active;
          this.activePlan.set(active);
          this.planState.set(active ? 'active' : 'none');
          if (active) this.loadPreview(id, active.planVersionId);
        },
        error: () => this.planState.set('error'),
      });
  }

  /** Shows what a recalculation with the active version would change. Changes nothing. */
  protected loadPreview(id: string, planVersionId: string): void {
    this.previewState.set('loading');
    this.service
      .preview(id, planVersionId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: preview => {
          this.preview.set(preview);
          this.previewState.set('ready');
        },
        error: (error: unknown) => {
          if (httpStatusOf(error) === 404) {
            this.loadState.set('not-available');
            return;
          }
          this.previewState.set('error');
        },
      });
  }

  /** Reads the plan and the preview again, for when the teacher publishes a new version meanwhile. */
  protected reload(): void {
    this.load(this.challengeId());
  }

  /** Asks for the confirmation, or puts the cursor on the reason when it is missing. */
  protected askConfirmation(): void {
    if (this.reason().trim().length === 0) {
      this.reasonError.set(this.i18n.t('challengeVariants.recalculation.confirm.reasonRequired'));
      return;
    }
    if (this.blocked() === null) this.confirmOpen.set(true);
  }

  /** Sends the recalculation once the teacher confirmed it. */
  protected submit(): void {
    const plan = this.activePlan();
    const text = this.reason().trim();
    if (!plan || this.submitting()) return;
    if (text.length === 0) {
      this.reasonError.set(this.i18n.t('challengeVariants.recalculation.confirm.reasonRequired'));
      this.confirmOpen.set(false);
      return;
    }
    const id = this.challengeId();
    this.submitting.set(true);
    this.refusal.set(null);
    this.refusedProblems.set([]);
    this.service
      .recalculate(id, { planVersionId: plan.planVersionId, reason: text })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: recalculation => {
          this.submitting.set(false);
          this.confirmOpen.set(false);
          this.recalculation.set(recalculation);
          this.focusResult();
        },
        error: (error: unknown) => {
          this.submitting.set(false);
          this.confirmOpen.set(false);
          const kind = classifyRecalculationError(error);
          this.refusal.set(kind);
          this.refusedProblems.set(recalculationProblems(error));
          if (kind === 'not-found') {
            this.loadState.set('not-available');
            return;
          }
          // A refusal means the plan or the preview is stale: read both again so the teacher sees the current state.
          if (kind === 'rejected') this.loadPreview(id, plan.planVersionId);
        },
      });
  }

  /** Reads the recalculation again, for a result that was still running. */
  protected reloadResult(): void {
    const current = this.recalculation();
    if (!current) return;
    this.reloading.set(true);
    this.service
      .read(current.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: recalculation => {
          this.reloading.set(false);
          this.recalculation.set(recalculation);
        },
        error: () => this.reloading.set(false),
      });
  }

  /** Records the teacher's decision on one conflict and shows the outcome it returns. */
  protected resolve(attemptId: string, resolution: ResolutionKind): void {
    const current = this.recalculation();
    if (!current || this.resolving() !== null) return;
    this.resolving.set(attemptId);
    this.resolveFailure.set(null);
    this.service
      .resolve(current.id, attemptId, resolution)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: outcome => {
          this.resolving.set(null);
          this.recalculation.update(value =>
            value
              ? {
                  ...value,
                  items: value.items.map(item =>
                    item.attemptId === outcome.attemptId ? outcome : item,
                  ),
                }
              : value,
          );
        },
        error: (error: unknown) => {
          this.resolving.set(null);
          this.resolveFailure.set({
            attemptId,
            stale: classifyRecalculationError(error) === 'stale',
          });
        },
      });
  }

  /** Starts over: the outcome of an earlier recalculation no longer matches the plan, so the page reads it again. */
  protected recalculateAgain(): void {
    this.reload();
  }

  /** Translation key of the sentence for an outcome, by its status. */
  protected detailKey(item: RecalculationOutcome): string {
    switch (item.status) {
      case 'APPLIED':
        return 'challengeVariants.recalculation.detail.applied';
      case 'UNCHANGED':
        return 'challengeVariants.recalculation.detail.unchanged';
      case 'CONFLICT':
        return 'challengeVariants.recalculation.detail.conflict';
      case 'RESOLVED':
        return 'challengeVariants.recalculation.detail.resolved';
      case 'SKIPPED':
        return skipReasonKey(item.skipReason);
    }
  }

  /** Translation key of the status label. */
  protected statusKey(item: RecalculationOutcome): string {
    return outcomeStatusKey(item.status);
  }

  /** Tone of the status badge. The status is also in the text, so colour only reinforces it. */
  protected toneOfStatus(status: unknown): Tone {
    switch (status) {
      case 'APPLIED':
        return 'success';
      case 'UNCHANGED':
        return 'neutral';
      case 'CONFLICT':
        return 'gold';
      case 'SKIPPED':
        return 'secondary';
      default:
        return 'primary';
    }
  }

  /** A grade for display, or a dash when the outcome has none. */
  protected grade(value: number | null): string {
    return value === null ? '—' : this.format.number(value);
  }

  /** Translation key of a problem code's sentence. */
  protected problemText(problem: RecalculationProblem): string {
    return this.i18n.t(problemKey(problem.code));
  }

  /** Narrows a table cell value to text, for inputs that take a string only. */
  protected textOf(value: unknown): string | undefined {
    return typeof value === 'string' ? value : undefined;
  }

  /** Records a decision for the attempt id the table template holds as an untyped value. */
  protected resolveRow(attemptId: unknown, resolution: ResolutionKind): void {
    if (typeof attemptId === 'string') this.resolve(attemptId, resolution);
  }

  /** The original version, as a short label the teacher can match against the preview. */
  protected pinnedLabel(version: PinnedVersion): string {
    return this.i18n.t('challengeVariants.recalculation.preview.pinnedCount', {
      count: version.attemptCount,
    });
  }

  /** Translation key of the refusal sentence, which depends on whether the backend listed reasons. */
  protected refusalKey(): string {
    if (this.refusal() === 'rejected' && this.refusedProblems().length > 0) {
      return 'challengeVariants.recalculation.reject.problems';
    }
    if (this.refusal() === 'rejected') return 'challengeVariants.recalculation.reject.notActive';
    if (this.refusal() === 'forbidden') return 'challengeVariants.recalculation.confirm.forbidden';
    if (this.refusal() === 'not-found')
      return 'challengeVariants.recalculation.notAvailable.description';
    return 'challengeVariants.recalculation.reject.unknown';
  }

  /** Accessible name of the "keep manual" button for one attempt. */
  protected keepLabel(attemptId: string): string {
    return this.i18n.t('challengeVariants.recalculation.resolve.keepManualAria', {
      attempt: attemptId,
    });
  }

  /** Accessible name of the "take recalculated" button for one attempt. */
  protected takeLabel(attemptId: string): string {
    return this.i18n.t('challengeVariants.recalculation.resolve.takeRecalculatedAria', {
      attempt: attemptId,
    });
  }

  /** A date for display, in the regional format. */
  protected dateOf(value: string): string {
    return this.format.dateTime(value);
  }

  /** The sentence of an outcome's detail cell: the resolution once decided, otherwise the grades. */
  private detailText(item: RecalculationOutcome): string {
    if (item.status === 'RESOLVED' && item.resolution) {
      return this.i18n.t(resolutionKey(item.resolution));
    }
    return this.i18n.t(this.detailKey(item), {
      previous: this.grade(item.previousQuality),
      next: this.grade(item.newQuality),
    });
  }

  private focusResult(): void {
    afterNextRender(() => this.resultHeading()?.nativeElement.focus(), { injector: this.injector });
  }
}
