import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  afterRenderEffect,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { HttpContext } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Observable, catchError, forkJoin, map, of, switchMap, tap } from 'rxjs';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericCard,
  GenericStat,
  GenericStatusIcon,
  GenericButtonStyle,
  GenericCallout,
  GenericCopyButton,
  GenericDisclosure,
  GenericItemIcon,
  GenericIcon,
  GenericCodeBlock,
  GenericEmptyState,
  GenericSkeleton,
  GenericTitle,
  GenericSubtitle,
  GenericTabs,
  type GenericTabItem,
} from '@2026-p4-fe/ui';

import { NavigationHistoryService } from '../../../../../core/layout/navigation/navigation-history.service';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../../core/organization/organization-route.util';
import { RegionalFormatService } from '../../../../../core/format';
import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import {
  BreadcrumbService,
  PageCrumb,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import {
  AiGradingStatusComponent,
  AiRetryState,
} from '../../ui/ai-grading-status/ai-grading-status.component';
import { PendingCorrectionBarComponent } from '../../../../courses/ui/pending-correction-bar/pending-correction-bar.component';
import { AttemptReviewPackageService } from '../../../practical-challenges/data-access/attempt-review-package.service';
import { AttemptReviewSessionStatus } from '../../../practical-challenges/data-access/attempt-review-package.models';
import { describeWriteHttpError } from '../../../practical-challenges/data-access/write-http-error';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { HelpHintBesideTitleDirective } from '../../../../../core/ui/help-hint/help-hint-beside-title.directive';
import { pollEvery } from '../../../../../core/utils/poll-every';
import { AiEvaluationComponent } from '../../ui/ai-evaluation/ai-evaluation.component';
import { AiGradeReviewActionComponent } from '../../ui/ai-grade-review-action/ai-grade-review-action.component';
import { aiUsageVerdictOf } from '../../data-access/ai-usage-feedback.rules';
import { AccountingApiService } from '../../../../accounting/data-access/accounting-http/accounting-api.service';
import { itemArt } from '../../../../accounting/data-access/item-art';
import { AttemptLifeComponent } from '../../../../accounting/pages/attempt-life/attempt-life.component';

import {
  AttemptEconomicBreakdown,
  AttemptEconomicBreakdownState,
  EconomicBlockStatus,
  lifeOutcomeStateFromBreakdown,
  spentBreakdownItems,
} from '../../../data-access/attempt-economic-breakdown.models';
import { AttemptEconomicBreakdownService } from '../../../data-access/attempt-economic-breakdown.service';
import {
  AttemptLifeOutcomeState,
  canRetryLifeOutcome,
  lifeOutcomePendingBodyKey,
  lifeOutcomePendingTitleKey,
} from '../../../data-access/attempt-life-outcome.models';
import { AttemptLifeOutcomeService } from '../../../data-access/attempt-life-outcome.service';
import { consumedItemsFromLedger } from '../../../data-access/consumed-item-ledger';
import {
  ITEM_RECAP_KINDS,
  ITEM_RECAP_SEEN_STATE,
  itemRecapItems,
  type AttemptItemRecapItem,
} from '../../../data-access/node-feedback.service';
import { AttemptItemRecapComponent } from '../../../ui/attempt-item-recap/attempt-item-recap.component';
import { OrganizationScopedStorageService } from '../../../../../core/organization/organization-scoped-storage.service';
import { durationParts } from '../../../theoretical-challenges/data-access/attempt-summary';
import { ChallengeVariant } from '../../../practical-challenges/data-access/challenge-variants.models';
import { variantLabel } from '../../../practical-challenges/data-access/challenge-variants.rules';
import { variantsEndpoint } from '../../../practical-challenges/data-access/challenge-variants.service';
import {
  InlineAnswerKind,
  InlineCounts,
  InlineResultComponent,
} from '../../../practical-challenges/ui/inline-result/inline-result.component';
import {
  isInlineType,
  toInlineResult,
  toInlineReview,
} from '../../../practical-challenges/data-access/inline-attempt.models';
import { InlineAttemptService } from '../../../practical-challenges/data-access/inline-attempt.service';
import {
  ChallengeType,
  ResolutionMode,
} from '../../../practical-challenges/data-access/practical-challenges.models';
import { PracticalChallengesService } from '../../../practical-challenges/data-access/practical-challenges.service';
import { VPCR_ENABLED } from '../../../practical-challenges/data-access/vpcr.flag';
import { trackingState } from '../../../data-access/submission-tracking.models';
import { EvidencePanelPageComponent } from '../../../practical-challenges/evidence/pages/evidence-panel-page/evidence-panel-page.component';
import { EvidencePanelService } from '../../../practical-challenges/evidence/evidence-panel.service';
import { EvidenceStudentService } from '../../../practical-challenges/evidence/data-access/evidence-student.service';
import { ReviewMarksService } from '../../../practical-challenges/evidence/data-access/review-marks.service';
import { MotorAttemptReview, SubmissionFile } from '../../data-access/attempt-feedback.models';
import {
  REVIEW_BACK_URL,
  correctionErrorOf,
  correctionOfReview,
  countedAttemptView,
  dimensionRows,
  feedbackKind,
  formatDuration,
  groupFindings,
  legacyFeedback,
  qualityOf,
  readFailure,
  refactoringEvidenceView,
  resultGate,
  resultBreakdown,
  technicalFailureOf,
  technicalState,
  telemetryOf,
  toNumber,
} from '../../data-access/attempt-feedback.rules';
import { AttemptFeedbackService } from '../../data-access/attempt-feedback.service';
import {
  CodeCommentDraft,
  CodeReviewView,
  PublishedCommentRetract,
  PublishedCommentSave,
  FeedbackAckSnapshot,
  GradeChange,
  GradeCorrection,
  GradeRectificationChange,
  PublishRequest,
  RectificationPublicationRequest,
  ReviewError,
  ScoreAckSnapshot,
} from '../../data-access/code-review.models';
import { integritySanction } from '../../data-access/grade-adjustment.rules';
import { CodeReviewService } from '../../data-access/code-review.service';
import { gradingFeedbackOf, isFixedPlanSummary } from '../../data-access/grading-feedback.rules';
import { LlmGradingRubricService } from '../../../practical-challenges/data-access/llm-grading-rubric.service';
import { PRACTICAL_REVIEW_HELP_TOPICS } from '../../help-topics';
import { AiUsageFeedbackComponent } from '../../ui/ai-usage-feedback/ai-usage-feedback.component';
import { FindingsListComponent } from '../../ui/findings-list/findings-list.component';
import { buildOutcomeXpBar } from '../../data-access/xp-bar.rules';
import { XpBarComponent, XpBarTarget } from '../../ui/xp-bar/xp-bar.component';
import { ReviewMarkWarningComponent } from '../../ui/review-mark-warning/review-mark-warning.component';
import { RefactoringEvidenceComponent } from '../../ui/refactoring-evidence/refactoring-evidence.component';
import { RunTelemetryComponent } from '../../ui/run-telemetry/run-telemetry.component';
import { ReviewBarComponent } from '../../ui/review-bar/review-bar.component';
import { InlineBugReviewComponent } from '../../ui/inline-bug-review/inline-bug-review.component';
import { InlineCompletionReviewComponent } from '../../ui/inline-completion-review/inline-completion-review.component';
import {
  CodeFailure,
  CodeState,
  CodeView,
  SubmissionCodeViewerComponent,
} from '../../ui/submission-code-viewer/submission-code-viewer.component';
import { ResultOutcomeComponent } from '../../ui/result-outcome/result-outcome.component';
import { VpcrTeacherSubmissionComponent } from '../../../practical-challenges/ui/vpcr-teacher-submission/vpcr-teacher-submission.component';
import { CodeCommentRef } from '../../ui/result-breakdown/result-breakdown.component';
import { AttemptReviewPackageComponent } from '../../ui/attempt-review-package/attempt-review-package.component';
import { MiniProfileService, sameIds } from '../../../../../core/services/mini-profile.service';
import { ReviewerProfile } from '../../ui/submission-code-viewer/submission-code-viewer.component';

/** Joins first and last names, dropping blanks and repeated spaces; empty when both are blank. */
export function authorFullName(
  firstNames: string | null | undefined,
  lastNames: string | null | undefined,
): string {
  return [firstNames, lastNames]
    .map(part => (part ?? '').trim().replace(/\s+/g, ' '))
    .filter(part => part !== '')
    .join(' ');
}

/** How often a result that is still pending is read again: a correction lands while the page is open. */
const RESULT_POLL_MS = 5000;

/** Where the attempts whose item recap was already played are kept (non-sensitive UI state). */
const ITEM_RECAP_STORAGE_FEATURE = 'practical-review';
const ITEM_RECAP_STORAGE_KEY = 'item-recap-seen';
/** How many attempts the list keeps: the oldest drop off. */
const ITEM_RECAP_SEEN_LIMIT = 50;

/** How often Motor is polled while a grade rectification is still pending. */
const RECTIFICATION_POLL_MS = 3000;

/** Maximum number of Motor reads for a pending rectification before offering a manual retry. */
const RECTIFICATION_POLL_MAX = 20;

/** What the screen shows as a whole, decided by Motor's answer before anything from Practical. */
export type ReviewView =
  | 'unavailable'
  | 'loading'
  | 'error'
  | 'notCorrected'
  | 'awaitingAi'
  | 'hidden'
  | 'lifePending'
  | 'lifeUnconfirmed'
  | 'ready';

/** Route ids are opaque tokens; anything else is treated as "not available". */
const SAFE_ID = /^[A-Za-z0-9_-]{1,64}$/;

const safeId = (value: string | null): string | null =>
  value !== null && SAFE_ID.test(value) ? value : null;

/** One tab of the review: its id, and the keys of its title and description. */
export interface ReviewPanel {
  readonly id: string;
  readonly titleKey: string;
  readonly descriptionKey: string;
}

/** The student's review: the grade, the feedback and the submission they delivered. */
const STUDENT_PANELS: readonly ReviewPanel[] = [
  {
    id: 'summary',
    titleKey: 'practicalReview.tabs.summary.title',
    descriptionKey: 'practicalReview.tabs.summary.description',
  },
  {
    id: 'review',
    titleKey: 'practicalReview.tabs.review.title',
    descriptionKey: 'practicalReview.tabs.review.description',
  },
  {
    id: 'technical',
    titleKey: 'practicalReview.tabs.technical.title',
    descriptionKey: 'practicalReview.tabs.technical.description',
  },
];

/** The teacher's review of the same attempt; the delivery tab keeps the id `technical`. */
const TEACHER_PANELS: readonly ReviewPanel[] = [
  {
    id: 'summary',
    titleKey: 'practicalReview.teacher.tabs.summary.title',
    descriptionKey: 'practicalReview.teacher.tabs.summary.description',
  },
  {
    id: 'review',
    titleKey: 'practicalReview.teacher.tabs.review.title',
    descriptionKey: 'practicalReview.teacher.tabs.review.description',
  },
  {
    id: 'technical',
    titleKey: 'practicalReview.teacher.tabs.delivery.title',
    descriptionKey: 'practicalReview.teacher.tabs.delivery.description',
  },
  {
    id: 'telemetry',
    titleKey: 'practicalReview.teacher.tabs.telemetry.title',
    descriptionKey: 'practicalReview.teacher.tabs.telemetry.description',
  },
];

/** The attempt being reviewed and the tab it opens on. */
interface ReviewOpening {
  readonly attemptId: string | null;
  readonly tab: string;
}

/** Without a delivery the teacher only has the grade and the telemetry of the attempt. */
const TEACHER_PANELS_WITHOUT_DELIVERY: readonly ReviewPanel[] = TEACHER_PANELS.filter(
  panel => panel.id === 'summary' || panel.id === 'telemetry',
);

/** Reasons of a failed correction that the dictionary says in words; any other is told without one. */
const CORRECTION_ERROR_REASONS: ReadonlySet<string> = new Set(['ENVIRONMENT_UNEXPECTED_EXIT']);

/** Maps a code read to the state the viewer shows. Failures that are not "missing" are `failed`. */
const stateOf = (failure: CodeFailure | null, loaded: boolean): CodeState => {
  if (failure === 'serviceDown' || failure === 'generic') return 'failed';
  if (failure) return 'unavailable';
  return loaded ? 'ready' : 'loading';
};

/** A failed SQL answer read: transient (retry), access (no retry) or an unexpected mode conflict. */
type SqlFailure = 'retry' | 'forbidden' | 'conflict';

/**
 * Review of a corrected practical attempt: the academic result and the technical feedback of the
 * correction that set it (both composed by Motor), the attempt that counts for its roadmap node,
 * the rubric it was graded with, the run telemetry and the frozen code (Practical). Each source
 * has its own loading and error state, so a failing code read or a missing rubric never hides
 * the grade or the feedback.
 *
 * The route is `/attempts/:attemptId/review`: Motor returns the challenge and the course with the
 * review. A `challengeId` query parameter from older links is ignored. This screen only reads; it
 * never opens, creates or resumes an attempt.
 */
/** One figure of the result card: a big value with its unit and a small line under it. */
interface SummaryKpi {
  readonly key: 'score' | 'time' | 'attempt' | 'delivered';
  readonly label: string;
  readonly value: string;
  /** Unit or total next to the value ("/ 100", "min", "de 3"); empty when it has none. */
  readonly of: string;
  /** Line under the value; a blank one keeps the height so the four columns stay level. */
  readonly hint: string;
  readonly tone: 'success' | 'danger' | 'neutral';
}

/** A grade the rectification channel sends and Motor then applies: by criterion or global. */
type GradeChannelChange = GradeRectificationChange | GradeChange;

function isGlobalGrade(change: GradeChannelChange): change is GradeChange {
  return typeof (change as GradeChange).quality === 'number';
}

@Component({
  selector: 'app-practical-review-page',
  providers: [AttemptFeedbackService],
  imports: [
    NgTemplateOutlet,
    AttemptItemRecapComponent,
    AttemptLifeComponent,
    PendingCorrectionBarComponent,
    AiGradingStatusComponent,
    GenericTabs,
    RouterLink,
    TPipe,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCopyButton,
    GenericCard,
    GenericDisclosure,
    GenericItemIcon,
    GenericIcon,
    GenericCodeBlock,
    GenericEmptyState,
    GenericSkeleton,
    GenericStat,
    GenericStatusIcon,
    GenericTitle,
    GenericSubtitle,
    HelpHintComponent,
    HelpHintBesideTitleDirective,
    AiEvaluationComponent,
    AiGradeReviewActionComponent,
    AiUsageFeedbackComponent,
    ResultOutcomeComponent,
    XpBarComponent,
    FindingsListComponent,
    ReviewMarkWarningComponent,
    RefactoringEvidenceComponent,
    RunTelemetryComponent,
    SubmissionCodeViewerComponent,
    EvidencePanelPageComponent,
    InlineResultComponent,
    InlineBugReviewComponent,
    InlineCompletionReviewComponent,
    ReviewBarComponent,
    AttemptReviewPackageComponent,
    VpcrTeacherSubmissionComponent,
  ],
  templateUrl: './practical-review-page.component.html',
  styleUrl: './practical-review-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PracticalReviewPageComponent {
  readonly navigationOrigin = inject(NavigationHistoryService).challengeOrigin;

  protected readonly help = PRACTICAL_REVIEW_HELP_TOPICS;
  protected readonly challengeType = ChallengeType;
  private readonly route = inject(ActivatedRoute);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly service = inject(AttemptFeedbackService);
  private readonly reviewPackages = inject(AttemptReviewPackageService);
  private readonly httpService = inject(HttpGenericService);
  private readonly reviews = inject(CodeReviewService);
  private readonly llmRubric = inject(LlmGradingRubricService);
  private readonly reviewMarks = inject(ReviewMarksService);
  private readonly evidence = inject(EvidencePanelService);
  private readonly students = inject(EvidenceStudentService);
  private readonly vpcrFlag = inject(VPCR_ENABLED);
  private readonly courses = inject(CoursesService);
  readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);
  protected readonly session = inject(TokenStoreService);
  private readonly toast = inject(ToastService);
  private readonly lifeOutcomeService = inject(AttemptLifeOutcomeService);

  private readonly params = toSignal(this.route.paramMap, {
    initialValue: this.route.snapshot.paramMap,
  });
  private readonly query = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });
  private readonly heading = viewChild.required<unknown, ElementRef<HTMLElement>>('heading', {
    read: ElementRef,
  });

  /**
   * The mode comes from the route that was opened, never from the roles of the user: a user with
   * both roles gets the review of the route. Only the teacher route sets `reviewMode: 'teacher'`.
   */
  readonly isTeacher = this.route.snapshot.data['reviewMode'] === 'teacher';

  readonly backUrl = computed(() => {
    const prefix = organizationPathPrefix(this.router.url);
    if (this.isTeacher) return scopeOrganizationPath(prefix, this.teacherBack().url);
    const courseId = this.current()?.courseId;
    const target =
      this.query().get('courseId') === courseId && courseId
        ? `/courses/${encodeURIComponent(courseId)}/progress/attempts`
        : REVIEW_BACK_URL;
    return scopeOrganizationPath(prefix, target);
  });
  readonly backQuery = computed(() => {
    if (this.isTeacher) return this.teacherBack().query;
    return this.backUrl() === REVIEW_BACK_URL ? null : { challengeId: this.challengeId() };
  });
  /**
   * Back to the student's grade breakdown when the review was opened from it (it sends the
   * student); else to the tracking of the challenge, which needs its cohort; the catalog otherwise.
   */
  private readonly teacherBack = computed(() => {
    const challengeId = this.challengeId();
    const cohortId = this.cohortId();
    const studentId = this.breakdownStudentId();
    if (challengeId && cohortId && studentId) {
      return {
        url: `/courses/${encodeURIComponent(cohortId)}/grades`,
        query: { studentId, challengeId },
        labelKey: 'courses.grades.breakdown.backToStudent',
      };
    }
    return challengeId && cohortId
      ? {
          url: `/challenges/${encodeURIComponent(challengeId)}/tracking`,
          query: { cohortId },
          labelKey: 'practicalReview.teacher.back',
        }
      : {
          url: cohortId ? `/courses/${encodeURIComponent(cohortId)}/grades` : '/courses',
          query: null,
          labelKey: 'practicalReview.teacher.back',
        };
  });
  /** The review queue of the course, opened on the challenge of this attempt; teachers only. */
  readonly queueLink = computed(() => {
    const challengeId = this.challengeId();
    const cohortId = this.cohortId();
    return challengeId && cohortId
      ? {
          url: `/courses/${encodeURIComponent(cohortId)}/review-queue`,
          query: { challenge: challengeId },
        }
      : null;
  });
  readonly attemptId = computed(() => safeId(this.params().get('attemptId')));

  /**
   * Live desktop review of this attempt. The read is quiet and only runs for the teacher: without
   * a live token the bar stays hidden, which is the normal state of the page.
   */
  private readonly reviewSessionResource = this.reviewPackages.getReviewSessionStatusResource(() =>
    this.isTeacher ? (this.attemptId() ?? undefined) : undefined,
  );
  /** Last valid status of the attempt, kept while a poll fails so the bar does not flicker. */
  private readonly lastReviewSession = signal<{
    readonly attemptId: string | null;
    readonly status: AttemptReviewSessionStatus;
  } | null>(null);
  /** Bar data: null while loading or without a live desktop review. */
  readonly reviewSessionStatus = computed<AttemptReviewSessionStatus | null>(() => {
    if (this.reviewSessionResource.status() === 'error') {
      const last = this.lastReviewSession();
      return last?.attemptId === this.attemptId() ? last.status : null;
    }
    return this.reviewSessionResource.value() ?? null;
  });
  /** One-second tick of the bar countdown, running only while a session is alive. */
  readonly reviewSessionNow = signal(Date.now());
  /** Timer of the countdown, started and stopped with the live session. */
  private sessionClock: ReturnType<typeof setInterval> | undefined;
  /** An extension is in flight: the bar keeps its button disabled. */
  readonly extendingReviewSession = signal(false);
  /** Expiry whose warning was already told, so the toast is not repeated every second. */
  private warnedSessionExpiry: string | null = null;
  /**
   * The tab a link asks for (`?tab=technical` opens the delivery), only when this viewer has it;
   * the summary otherwise. Each new attempt opens on it again.
   */
  private readonly opening = computed<ReviewOpening>(
    () => {
      const tab = this.query().get('tab');
      const panels = this.isTeacher ? TEACHER_PANELS : STUDENT_PANELS;
      return {
        attemptId: this.attemptId(),
        tab: tab && panels.some(panel => panel.id === tab) ? tab : 'summary',
      };
    },
    { equal: (a, b) => a.attemptId === b.attemptId && a.tab === b.tab },
  );
  readonly activeTab = linkedSignal({
    source: () => ({
      opening: this.opening(),
      panels: this.current() ? this.panels() : null,
    }),
    computation: ({ opening, panels }, previous): string => {
      const selected = previous?.source.opening === opening ? previous.value : opening.tab;
      return !panels || panels.some(panel => panel.id === selected) ? selected : 'summary';
    },
  });
  /**
   * Panels already opened for this attempt. A panel mounts on its first visit and stays mounted:
   * an unvisited tab pays for no request or heavy subtree, and switching never waits for data.
   */
  readonly visitedTabs = linkedSignal<ReviewOpening, ReadonlySet<string>>({
    source: this.opening,
    computation: opening => new Set([opening.tab, 'review']),
  });
  readonly selectedCriterionId = linkedSignal<string | null, string | null>({
    source: this.attemptId,
    computation: (attemptId, previous) => (previous?.source === attemptId ? previous.value : null),
  });
  readonly hoveredCriterionId = linkedSignal<string | null, string | null>({
    source: this.attemptId,
    computation: (attemptId, previous) => (previous?.source === attemptId ? previous.value : null),
  });
  readonly hoveredBarCriterionId = linkedSignal<string | null, string | null>({
    source: this.attemptId,
    computation: (attemptId, previous) => (previous?.source === attemptId ? previous.value : null),
  });
  readonly rubricEditable = linkedSignal<string | null, boolean>({
    source: this.attemptId,
    computation: (attemptId, previous) => (previous?.source === attemptId ? previous.value : false),
  });
  readonly activeCriterionId = computed(
    () => this.hoveredBarCriterionId() ?? this.hoveredCriterionId() ?? this.selectedCriterionId(),
  );

  /** Discards unpublished rubric edits (both open session and saved draft). */
  discardRectification(): void {
    this.rectificationReset.update(n => n + 1);
  }

  readonly backLabelKey = computed(() =>
    this.isTeacher ? this.teacherBack().labelKey : 'practicalReview.back',
  );
  /** The panels of this viewer. A teacher sees the delivery only when the attempt has one. */
  readonly panels = computed<readonly ReviewPanel[]>(() => {
    if (!this.isTeacher)
      return this.isSqlReview()
        ? STUDENT_PANELS.filter(panel => panel.id !== 'review')
        : STUDENT_PANELS;
    return this.current()?.submittedAt ? TEACHER_PANELS : TEACHER_PANELS_WITHOUT_DELIVERY;
  });
  readonly hasDelivery = computed(() => this.panels().some(panel => panel.id === 'technical'));
  readonly hasReview = computed(() => this.panels().some(panel => panel.id === 'review'));
  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return this.panels().map(panel => ({ id: panel.id, label: this.i18n.t(panel.titleKey) }));
  });
  /**
   * The embedded evidence panel (charts and timeline) mounts the first time its tab opens, then is
   * kept per attempt. The teacher route reads the evidence summary on opening anyway: the header
   * names the student from it.
   */
  readonly telemetryOpen = linkedSignal<ReviewOpening, boolean>({
    source: this.opening,
    computation: opening => opening.tab === 'telemetry',
  });

  private readonly recapStorage = inject(OrganizationScopedStorageService);
  /** The roadmap already played the item recap of this attempt before it opened the review. */
  private readonly recapPlayedBefore =
    inject(Router).currentNavigation()?.extras.state?.[ITEM_RECAP_SEEN_STATE] === true;
  /**
   * Whether this opening plays the item recap before the summary, as a theoretical attempt does
   * once it is handed in: decided once per attempt, when its review is ready, so the recap never
   * flashes in after the summary is already on screen.
   */
  private readonly recapStage = linkedSignal<string | null, 'undecided' | 'show' | 'done'>({
    source: this.attemptId,
    computation: () => 'undecided',
  });
  /**
   * The items the attempt entered with, for the recap: from the economic breakdown when Motor
   * serves it, else from the reserved and consumed items of the result.
   */
  readonly itemRecapItems = computed<AttemptItemRecapItem[]>(() => {
    const result = this.current();
    if (!result) return [];
    const modifiers = result.experienceBreakdown?.modifiers ?? [];
    const bonusXp = modifiers.find(modifier => modifier.type === 'ITEM_XP_BOOST')?.bonusXp ?? null;
    if (!this.isLegacyEconomicFallback()) {
      const items = this.activeBreakdown()?.items;
      if (!items || items.status === 'UNKNOWN') return [];
      return (items.summary ?? []).map(item => ({
        id: item.itemInstanceId,
        effect: item.itemEffect ?? '',
        kind: ITEM_RECAP_KINDS[item.itemEffect ?? ''] ?? 'chest',
        used: item.netChargesSpent > 0,
        pending: items.status === 'PENDING' && item.netChargesSpent <= 0,
        remainingUses: item.remainingUsesAfter,
        maxCharges: item.maxCharges,
        bonusXp: item.itemEffect === 'BOOST_XP' ? bonusXp : null,
        name: item.itemName,
      }));
    }
    const inventory = this.summaryInventory.hasValue()
      ? (this.summaryInventory.value()?.items ?? [])
      : null;
    return itemRecapItems(
      {
        feedbackState: '',
        summaryItems: [],
        result: {
          verdict: result.verdict,
          consumedItemIds: result.consumedItemIds,
          reservedItems: (result.reservedItems ?? []).map(item => ({
            itemInstanceId: item.itemInstanceId,
            itemEffect: item.itemEffect ?? '',
          })),
          experienceBreakdown: { modifiers },
        },
        itemsPending: result.consumedItemIds == null,
      },
      inventory,
    );
  });
  /** The recap of the items is on screen instead of the tabs; "Ver resumen" goes on from it. */
  readonly showItemRecap = computed(() => this.recapStage() === 'show');
  private readonly recapDecision = effect(() => {
    if (this.recapStage() !== 'undecided' || this.view() !== 'ready') return;
    const attemptId = this.attemptId();
    const show =
      !this.isTeacher &&
      !!attemptId &&
      !this.recapPlayedBefore &&
      this.opening().tab === 'summary' &&
      !this.recapSeenIds().includes(attemptId) &&
      this.itemRecapItems().length > 0;
    untracked(() => {
      if (show && attemptId) this.rememberRecapSeen(attemptId);
      this.recapStage.set(show ? 'show' : 'done');
    });
  });

  /** Leaves the item recap for the summary of the attempt. */
  openSummaryFromRecap(): void {
    this.recapStage.set('done');
    afterNextRender(
      () =>
        this.host.nativeElement.querySelector<HTMLElement>('#student-review-tab-summary')?.focus(),
      { injector: this.injector },
    );
  }

  /** Attempts whose item recap this account already saw in this browser, newest last. */
  private recapSeenIds(): string[] {
    try {
      const saved: unknown = JSON.parse(
        this.recapStorage.getItem(ITEM_RECAP_STORAGE_FEATURE, ITEM_RECAP_STORAGE_KEY) ?? '[]',
      );
      return Array.isArray(saved) ? saved.filter((id): id is string => typeof id === 'string') : [];
    } catch {
      return [];
    }
  }

  private rememberRecapSeen(attemptId: string): void {
    const seen = [...this.recapSeenIds().filter(id => id !== attemptId), attemptId];
    this.recapStorage.setItem(
      ITEM_RECAP_STORAGE_FEATURE,
      ITEM_RECAP_STORAGE_KEY,
      JSON.stringify(seen.slice(-ITEM_RECAP_SEEN_LIMIT)),
    );
  }

  selectTab(id: string): void {
    if (!this.panels().some(panel => panel.id === id)) return;
    this.visitedTabs.update(visited => {
      if (visited.has(id)) return visited;
      const next = new Set(visited);
      next.add(id);
      return next;
    });
    this.activeTab.set(id);
    if (id === 'review') this.detailsOpen.set(true);
    if (id === 'technical') this.codeOpen.set(true);
    if (id === 'telemetry') this.telemetryOpen.set(true);
    this.host.nativeElement.querySelector<HTMLElement>(`#student-review-tab-${id}`)?.focus();
  }

  selectCriterion(id: string): void {
    if (!this.panels().some(panel => panel.id === 'review')) return;
    this.selectedCriterionId.update(selected => (selected === id ? null : id));
    if (this.activeTab() !== 'review') this.selectTab('review');
  }

  /** Scrolls to the AI usage section and moves focus to its heading. */
  scrollToAiUsage(): void {
    const root = this.host.nativeElement;
    const section = root.querySelector<HTMLElement>('#ai-usage-feedback-section');
    if (!section) return;
    const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    section.scrollIntoView({ behavior: reduced ? 'auto' : 'smooth', block: 'start' });
    root.querySelector<HTMLElement>('#ai-usage-feedback-title')?.focus({ preventScroll: true });
  }

  readonly pendingOutcomeTarget = signal<(XpBarTarget & { readonly seq: number }) | null>(null);
  private outcomeTargetSeq = 0;

  readonly summaryXpBar = computed(() => {
    this.i18n.lang();
    return buildOutcomeXpBar({
      breakdown: this.breakdown(),
      verdict: this.current()?.verdict ?? null,
      experience: this.current()?.experience ?? null,
      experienceBreakdown: this.current()?.experienceBreakdown ?? null,
      maxExperience: this.current()?.maxExperience ?? null,
      i18n: this.i18n,
      regional: this.regional,
    });
  });

  navigateToReview(): void {
    if (this.panels().some(panel => panel.id === 'review') && this.activeTab() !== 'review') {
      this.selectTab('review');
    }
  }

  navigateToReviewTarget(target: XpBarTarget): void {
    this.pendingOutcomeTarget.set({ ...target, seq: ++this.outcomeTargetSeq });
    this.navigateToReview();
  }

  syncSelectedCriterion(id: string | null): void {
    this.selectedCriterionId.set(id);
  }

  hoverCriterion(id: string | null): void {
    if (typeof window !== 'undefined' && window.matchMedia('(hover: hover)').matches) {
      this.hoveredCriterionId.set(id);
    }
  }

  hoverBarCriterion(id: string | null): void {
    if (typeof window !== 'undefined' && window.matchMedia('(hover: hover)').matches) {
      this.hoveredBarCriterionId.set(id);
    }
  }
  // ---- Motor: composed review (result and technical detail), attempt list and progress ----
  readonly review = this.service.review(() => this.attemptId() ?? undefined);
  /**
   * The review of the attempt in the address bar. Preserves the last known value across transient
   * (non-403/404) reload errors only while a rectification poll or stale-revision reload is active.
   */
  private readonly reviewData = linkedSignal<
    {
      readonly attemptId: string | null;
      readonly value: MotorAttemptReview | undefined;
      readonly error: unknown;
      readonly loading: boolean;
    },
    MotorAttemptReview | undefined
  >({
    source: () => ({
      attemptId: this.attemptId(),
      value: this.review.hasValue() ? this.review.value() : undefined,
      error: this.review.error(),
      loading: this.review.isLoading(),
    }),
    computation: ({ attemptId, value, error, loading }, previous) => {
      if (value?.attemptId === attemptId) return value;
      if (previous?.source.attemptId !== attemptId || !previous.value) return undefined;
      if (loading && !error) return previous.value;
      if (error) {
        if (readFailure(error) === 'unavailable') return undefined;
        const canRetainTransient = untracked(
          () =>
            this.pendingRectificationRevision() !== null ||
            this.staleReloadInFlight ||
            previous.value?.result?.rectification?.status === 'PENDING',
        );
        return canRetainTransient ? previous.value : undefined;
      }
      return previous.value;
    },
  });
  /** The academic result of the attempt in the address bar. */
  readonly current = computed(() => this.reviewData()?.result);
  /** Motor returns the challenge with the review, so the route needs only the attempt id. */
  readonly challengeId = computed(() => this.current()?.challengeId ?? null);
  readonly feedbackState = computed(() => this.reviewData()?.feedbackState);
  readonly cohortId = computed(() => safeId(this.query().get('cohortId')));
  /** Sent only by the student's grade breakdown, so the teacher can go back to it. */
  private readonly breakdownStudentId = computed(() =>
    this.isTeacher ? safeId(this.query().get('studentId')) : null,
  );

  // ---- teacher only: the variant the student drew, numbered in the pool of its base ----
  /** The base and the variant of the attempt, only when the attempt ran on a variant. */
  private readonly variantRequest = computed(() => {
    const base = this.challengeId();
    const variantId = this.current()?.variantId;
    return this.isTeacher && base && variantId && variantId !== base
      ? { base, variantId }
      : undefined;
  });
  /** The pool of the base, read only for a variant attempt; a refused read names the variant by id. */
  private readonly variantPool = this.httpService.resource<ChallengeVariant[]>(() => {
    const request = this.variantRequest();
    return request
      ? {
          url: variantsEndpoint(request.base),
          context: new HttpContext().set(SKIP_ERROR_TOAST, true),
        }
      : undefined;
  });
  /** Header line of a variant attempt: the challenge and its variant, or undefined for other attempts. */
  readonly variantHeader = computed<string | undefined>(() => {
    this.i18n.lang();
    const request = this.variantRequest();
    if (!request) return undefined;
    const pool = this.variantPool.hasValue() ? (this.variantPool.value() ?? []) : [];
    const { base, variantId } = request;
    const label = pool.some(row => row.id === variantId)
      ? variantLabel({ id: variantId, challengeId: base }, pool)
      : undefined;
    const variant =
      label?.kind === 'variant'
        ? this.i18n.t('challengeVariants.variantNumber', { number: label.number })
        : this.i18n.t('challengeVariants.review.variantFallback', {
            id: variantId.slice(0, 8),
          });
    return this.i18n.t('challengeVariants.review.header', { challenge: this.title(), variant });
  });

  // ---- teacher only: the student's name, read from the evidence summary of the attempt ----
  private readonly evidenceSummary = computed(() => {
    const summary = this.evidence.summaryValue;
    return summary?.attemptId === this.attemptId() ? summary : undefined;
  });
  private readonly studentIdentity = computed(() => {
    const summary = this.evidenceSummary();
    return summary?.studentId && summary.courseCohortId
      ? {
          attemptId: summary.attemptId,
          studentId: summary.studentId,
          cohortId: summary.courseCohortId,
        }
      : undefined;
  });
  private readonly studentResource = this.students.nameResource(this.studentIdentity);
  /** The name of the student, or null while it is unknown or its lookup failed. */
  readonly studentName = computed(() =>
    this.studentIdentity() && this.studentResource.hasValue()
      ? (this.studentResource.value() ?? null)
      : null,
  );
  /**
   * True while the summary or the participant lookup that names the student is in flight, so the
   * header shows nothing instead of "not available" before the lookup ends.
   */
  readonly studentNameLoading = computed(() => {
    if (this.evidence.summaryError) return false;
    if (!this.evidenceSummary()) return true;
    return !!this.studentIdentity() && this.studentResource.isLoading();
  });

  /** The course or cohort this attempt belongs to, gathered from the URL, review or evidence. */
  readonly courseCohortId = computed(
    () =>
      this.cohortId() ??
      safeId(this.query().get('courseId')) ??
      this.current()?.courseId ??
      this.evidenceSummary()?.courseCohortId ??
      null,
  );

  /** The course the attempt belongs to, read for its display name in the breadcrumb trail. */
  private readonly crumbCourse = rxResource({
    params: () => this.courseCohortId() ?? undefined,
    stream: ({ params }) =>
      this.courses.getCohortById(params).pipe(catchError(() => of(undefined))),
  });

  /**
   * Breadcrumb parent trail for the review page.
   * Connects the review to the course hierarchy (grades breakdown, tracking, or student attempts)
   * instead of referencing the challenge catalog.
   */
  readonly parentCrumb = computed<ParentCrumb>(() => {
    if (this.isTeacher) {
      const cohortId = this.courseCohortId();
      const course = this.crumbCourse.hasValue() ? this.crumbCourse.value() : undefined;
      const courseLabel = (course ? cohortDisplayName(course) : '') || null;

      const crumbs: PageCrumb[] = [
        { label: this.i18n.t('navbar.items.courses'), path: '/courses' },
      ];

      if (cohortId) {
        if (courseLabel) {
          crumbs.push({
            label: courseLabel,
            path: `/courses/${encodeURIComponent(cohortId)}/general`,
          });
        }

        const studentId = this.breakdownStudentId();
        const challengeId = this.challengeId();
        if (studentId) {
          const name = this.studentName();
          const query = new URLSearchParams(
            Object.entries({ studentId, challengeId }).flatMap(([k, v]) => (v ? [[k, v]] : [])),
          ).toString();
          crumbs.push({
            label: name ?? this.i18n.t('courses.routes.grades.title'),
            path: query
              ? `/courses/${encodeURIComponent(cohortId)}/grades?${query}`
              : `/courses/${encodeURIComponent(cohortId)}/grades`,
          });
        } else if (challengeId) {
          crumbs.push({
            label: this.i18n.t('practicalReview.teacher.crumbTracking'),
            path: `/challenges/${encodeURIComponent(challengeId)}/tracking?cohortId=${encodeURIComponent(cohortId)}`,
          });
        }
      }

      return crumbs;
    }

    const courseId = this.courseCohortId();
    if (courseId) {
      const course = this.crumbCourse.hasValue() ? this.crumbCourse.value() : undefined;
      const courseLabel = (course ? cohortDisplayName(course) : '') || null;
      const crumbs: PageCrumb[] = [
        { label: this.i18n.t('navbar.items.courses'), path: '/courses' },
      ];
      if (courseLabel) {
        crumbs.push({
          label: courseLabel,
          path: `/courses/${encodeURIComponent(courseId)}/general`,
        });
      }
      crumbs.push({
        label: this.i18n.t('myAttempts.title'),
        path: `/courses/${encodeURIComponent(courseId)}/progress/attempts`,
      });
      return crumbs;
    }

    return null;
  });
  /** The teacher never reads the student's own review mark: the route is the student's. */
  readonly reviewMark = this.reviewMarks.myMark(
    computed(() =>
      !this.isTeacher && this.current() ? (this.attemptId() ?? undefined) : undefined,
    ),
  );
  readonly reviewMarkData = computed(() =>
    this.reviewMark.hasValue() ? (this.reviewMark.value() ?? null) : null,
  );
  readonly gate = computed(() => resultGate(this.current()));

  // The history and the progress are read for the course of the reviewed attempt, which Motor
  // returns in its result: the same challenge can be taken in several courses.
  private readonly scope = computed(() => {
    const courseId = this.current()?.courseId;
    const challengeId = this.challengeId();
    return courseId && challengeId ? { challengeId, courseId } : undefined;
  });
  // The teacher route reads the Motor paths authorized for the assigned professor, which take the
  // student explicitly. The student is the owner of the attempt, as Motor's result says.
  private readonly teacherScope = computed(() => {
    const scope = this.scope();
    const studentId = this.current()?.studentId;
    return scope && studentId ? { ...scope, studentId } : undefined;
  });
  readonly attempts = this.service.challengeAttempts(() =>
    this.isTeacher ? undefined : this.scope(),
  );
  readonly teacherAttempts = this.service.studentChallengeAttempts(() =>
    this.isTeacher ? this.teacherScope() : undefined,
  );
  readonly list = computed(() => {
    const source = this.isTeacher ? this.teacherAttempts : this.attempts;
    return source.hasValue() ? (source.value() ?? null) : null;
  });
  readonly progress = this.service.progress(() =>
    this.isTeacher ? this.teacherScope() : this.scope(),
  );
  private readonly router = inject(Router);
  readonly attemptNavigation = computed(() => {
    const attempts = this.list()?.attempts ?? [];
    const index = attempts.findIndex(item => item.attemptId === this.attemptId());
    const url = this.router.url.split('?')[0];
    const link = (id: string | undefined): string | null =>
      id && this.attemptId()
        ? url.replace(encodeURIComponent(this.attemptId()!), encodeURIComponent(id))
        : null;
    return {
      previous: index > 0 ? link(attempts[index - 1]?.attemptId) : null,
      next: index >= 0 ? link(attempts[index + 1]?.attemptId) : null,
      number: this.attemptNumber() ?? attempts[index]?.attemptNumber ?? '—',
    };
  });

  readonly entry = computed(
    () => this.list()?.attempts.find(item => item.attemptId === this.attemptId()) ?? null,
  );

  // ---- Motor: the attempt that counts for the roadmap node of this attempt ----
  // `students/me` is the signed-in student. Whoever reviews someone else's attempt must name the
  // owner from Motor's result: a teacher route always does, and the student route does too when a
  // dual-role account opens an attempt that is not its own instead of repeating a refused read.
  private readonly countedRef = computed(() => {
    const current = this.current();
    if (!current?.courseId || !current.nodeId) return undefined;
    const ref = {
      courseId: current.courseId,
      nodeId: current.nodeId,
      challengeId: current.challengeId,
    };
    const studentId = current.studentId;
    if (this.isTeacher) return studentId ? { ...ref, studentId } : undefined;
    const viewerId = this.session.userId();
    return viewerId && studentId && viewerId !== studentId ? { ...ref, studentId } : ref;
  });
  readonly countedAttempt = this.service.countedAttempt(this.countedRef);
  readonly counted = computed(() =>
    countedAttemptView(
      this.countedAttempt.hasValue() ? this.countedAttempt.value() : undefined,
      this.attemptId(),
    ),
  );

  private readonly economicBreakdownService = inject(AttemptEconomicBreakdownService);
  private readonly lifeOutcomeReloadNonce = signal(0);
  readonly expectedResultRevision = computed(
    () => this.current()?.rectification?.resultRevision ?? this.current()?.resultRevision ?? null,
  );
  readonly hasAppliedRectification = computed(() => {
    const rectification = this.current()?.rectification;
    return (
      !!rectification &&
      (rectification.rectifiedAt != null ||
        rectification.sourceQuality != null ||
        (rectification.resultRevision ?? 1) > 1 ||
        (rectification.sourceRevision ?? 1) > 1 ||
        (rectification.criteria?.length ?? 0) > 0)
    );
  });
  readonly effectiveRequiredMinimumsMet = computed(
    () =>
      this.current()?.rectification?.requiredMinimumsMet ??
      this.current()?.requiredMinimumsMet ??
      null,
  );
  private readonly economicBreakdownTarget = computed(() => {
    const attemptId = this.attemptId();
    if (this.isTeacher || !attemptId || this.gate() !== 'visible') {
      return undefined;
    }
    return {
      attemptId,
      expectedRevision: this.expectedResultRevision(),
      nonce: this.lifeOutcomeReloadNonce(),
    };
  });
  readonly economicBreakdownResource = rxResource<
    AttemptEconomicBreakdownState | null,
    | {
        readonly attemptId: string;
        readonly expectedRevision: number | null;
        readonly nonce: number;
      }
    | undefined
  >({
    params: () => this.economicBreakdownTarget(),
    stream: ({ params }) =>
      params
        ? this.economicBreakdownService.resolve(params.attemptId, {
            expectedRevision: params.expectedRevision,
          })
        : of(null),
  });
  readonly economicBreakdownState = computed<AttemptEconomicBreakdownState | null>(() => {
    const target = this.economicBreakdownTarget();
    if (!target) return null;
    if (this.economicBreakdownResource.error()) {
      return { kind: 'error', statusCode: null, retryable: true };
    }
    if (!this.economicBreakdownResource.hasValue()) return null;
    const value = this.economicBreakdownResource.value();
    if (!value) return null;
    if (value.kind === 'parsed' && value.breakdown.attemptId !== target.attemptId) {
      return null;
    }
    if (value.kind === 'stale-revision' && value.attemptId !== target.attemptId) {
      return null;
    }
    return value;
  });
  private readonly isLegacyEconomicFallback = computed(() => {
    const state = this.economicBreakdownState();
    if (!state) return false;
    return (
      (state.kind === 'parsed' && state.breakdown.source === 'DISABLED') ||
      (state.kind === 'unavailable' && state.reason === 'not-found')
    );
  });
  private readonly activeBreakdown = computed<AttemptEconomicBreakdown | null>(() => {
    const state = this.economicBreakdownState();
    if (state?.kind === 'parsed' && state.breakdown.source !== 'DISABLED') {
      return state.breakdown;
    }
    if (
      state?.kind === 'timeout' &&
      state.lastBreakdown &&
      state.lastBreakdown.source !== 'DISABLED'
    ) {
      return state.lastBreakdown;
    }
    return null;
  });
  private readonly lifeOutcomeTarget = computed(() => {
    const attemptId = this.attemptId();
    if (
      this.isTeacher ||
      !attemptId ||
      this.gate() !== 'visible' ||
      !this.isLegacyEconomicFallback()
    ) {
      return undefined;
    }
    return {
      attemptId,
      expectedRevision: this.expectedResultRevision(),
      nonce: this.lifeOutcomeReloadNonce(),
    };
  });
  readonly lifeOutcomeResource = rxResource<
    AttemptLifeOutcomeState | null,
    | {
        readonly attemptId: string;
        readonly expectedRevision: number | null;
        readonly nonce: number;
      }
    | undefined
  >({
    params: () => this.lifeOutcomeTarget(),
    stream: ({ params }) =>
      params
        ? this.lifeOutcomeService.resolve(params.attemptId, {
            expectedRevision: params.expectedRevision,
          })
        : of(null),
  });
  readonly lifeOutcomeState = computed<AttemptLifeOutcomeState | null>(() => {
    const breakdownTarget = this.economicBreakdownTarget();
    if (!breakdownTarget) return null;
    if (!this.isLegacyEconomicFallback()) {
      const state = this.economicBreakdownState();
      if (!state) return null;
      switch (state.kind) {
        case 'parsed':
          return lifeOutcomeStateFromBreakdown(state.breakdown);
        case 'timeout': {
          // The wait also ends on coins or items still pending: lives confirmed in the last answer
          // still open the review, and the pending blocks show as such in their own sections.
          const last = state.lastBreakdown
            ? lifeOutcomeStateFromBreakdown(state.lastBreakdown)
            : null;
          return last?.kind === 'confirmed'
            ? last
            : { kind: 'timeout', retryable: state.retryable };
        }
        case 'rejected':
          return { kind: 'rejected', reason: state.reason, retryable: state.retryable };
        case 'stale-revision':
          return {
            kind: 'stale-revision',
            attemptId: state.attemptId,
            expectedRevision: state.expectedRevision,
            actualRevision: state.actualRevision,
            retryable: state.retryable,
          };
        case 'unavailable':
          return { kind: 'unavailable', reason: state.reason, retryable: state.retryable };
        case 'error':
          return { kind: 'error', statusCode: state.statusCode, retryable: state.retryable };
      }
    }
    const target = this.lifeOutcomeTarget();
    if (!target) return null;
    if (this.lifeOutcomeResource.error()) {
      return { kind: 'error', statusCode: null, retryable: true };
    }
    if (!this.lifeOutcomeResource.hasValue()) return null;
    const value = this.lifeOutcomeResource.value();
    if (!value) return null;
    if ('attemptId' in value && value.attemptId && value.attemptId !== target.attemptId) {
      return null;
    }
    return value;
  });
  readonly canRetryLife = computed(() => canRetryLifeOutcome(this.lifeOutcomeState()));
  readonly lifePendingTitleKey = computed(() =>
    lifeOutcomePendingTitleKey(
      this.economicBreakdownResource.isLoading() ||
        (this.isLegacyEconomicFallback() && this.lifeOutcomeResource.isLoading())
        ? null
        : this.lifeOutcomeState(),
    ),
  );
  readonly lifePendingBodyKey = computed(() =>
    lifeOutcomePendingBodyKey(
      this.economicBreakdownResource.isLoading() ||
        (this.isLegacyEconomicFallback() && this.lifeOutcomeResource.isLoading())
        ? null
        : this.lifeOutcomeState(),
    ),
  );

  readonly view = computed<ReviewView>(() => {
    if (!this.attemptId()) return 'unavailable';
    if (this.review.error() && !this.current()) {
      return readFailure(this.review.error()) === 'unavailable' ? 'unavailable' : 'error';
    }
    if (!this.current()) return 'loading';
    switch (this.gate()) {
      case 'visible': {
        if (this.isTeacher) return 'ready';
        // Only the first read waits: a background re-read keeps the review on screen.
        if (
          this.economicBreakdownResource.isLoading() &&
          !this.economicBreakdownResource.hasValue()
        ) {
          return 'lifePending';
        }
        if (this.isLegacyEconomicFallback() && this.lifeOutcomeResource.isLoading()) {
          return 'lifePending';
        }
        const outcome = this.lifeOutcomeState();
        if (!outcome || outcome.kind === 'pending') return 'lifePending';
        if (outcome.kind === 'confirmed') return 'ready';
        return 'lifeUnconfirmed';
      }
      case 'hidden':
        return 'hidden';
      case 'awaitingAi':
        return 'awaitingAi';
      default:
        return 'notCorrected';
    }
  });

  /**
   * States that a correction or an Accounting settlement is about to change on its own. A result
   * hidden by the teacher or a life outcome that could not be confirmed can stay so indefinitely,
   * so they are not read again on a timer.
   */
  private readonly resultPending = computed(() => {
    const view = this.view();
    return view === 'notCorrected' || view === 'awaitingAi' || view === 'lifePending';
  });

  /**
   * Reads a pending result again while the page is open: the teacher grades, or Accounting settles,
   * on another screen. The poll runs only while the result is pending. The review cache only keeps
   * available reviews, so a pending one is really read again.
   */
  private readonly resultPoll = effect(onCleanup => {
    if (!this.resultPending()) return;
    const stop = untracked(() =>
      pollEvery(
        () => {
          this.review.reload();
          if (this.economicBreakdownTarget()) this.economicBreakdownResource.reload();
          if (this.lifeOutcomeTarget()) this.lifeOutcomeResource.reload();
        },
        {
          intervalMs: RESULT_POLL_MS,
          isBusy: () =>
            this.review.isLoading() ||
            this.economicBreakdownResource.isLoading() ||
            this.lifeOutcomeResource.isLoading(),
          injector: this.injector,
        },
      ),
    );
    onCleanup(stop);
  });

  /**
   * Coins or consumed items Accounting has not settled yet, on a review that is already open. They
   * do not hold the grade or the feedback; only the breakdown is read again until they settle.
   */
  private readonly economyPending = computed(
    () =>
      this.view() === 'ready' &&
      (this.coinsStatus() === 'PENDING' || this.itemsStatus() === 'PENDING'),
  );

  private readonly economyPoll = effect(onCleanup => {
    if (!this.economyPending()) return;
    const stop = untracked(() =>
      pollEvery(() => this.economicBreakdownResource.reload(), {
        intervalMs: RESULT_POLL_MS,
        isBusy: () => this.economicBreakdownResource.isLoading(),
        injector: this.injector,
      }),
    );
    onCleanup(stop);
  });

  /** Teachers can inspect a saved delivery before grading; students still need a visible grade. */
  readonly canInspectSubmission = computed(
    () => this.view() === 'ready' || (this.isTeacher && !!this.current()?.submittedAt),
  );
  /** Practical enforces access to the submission independently of Motor's grade visibility. */
  private readonly technicalId = computed(() =>
    this.canInspectSubmission() ? (this.attemptId() ?? undefined) : undefined,
  );
  /** Repository and project panels are not part of the student SQL review. */
  private readonly projectId = computed(() =>
    this.canInspectSubmission() && (this.isTeacher || this.workspaceReview())
      ? (this.attemptId() ?? undefined)
      : undefined,
  );

  // ---- Practical: submission and code (the correction now comes inside Motor's review) ----

  // ---- Inline attempts (bug hunting, completion, SQL) ----
  // They have no engine correction: the read above answers 404 and their result is inline/result.
  // The attempt is asked how it was solved when the correction is missing, and for the student SQL
  // review, which must know whether its answer lives in the row or in Git before reading either.
  private readonly challenges = inject(PracticalChallengesService);
  private readonly inlineApi = inject(InlineAttemptService);
  private readonly attemptContext = this.challenges.attemptContextResource(() =>
    !this.isTeacher &&
    (this.correctionFailure() === 'unavailable' ||
      (this.isSqlReview() && this.canInspectSubmission() && this.codeOpen()))
      ? (this.attemptId() ?? undefined)
      : undefined,
  );
  /**
   * Whether the reviewed attempt was solved in the browser. The attempt context is the student's
   * own read, so the teacher tells it by the type of the challenge instead.
   */
  readonly isInline = computed(() => {
    if (this.isTeacher) return this.teacherInline();
    const detail = this.attemptContext.hasValue() ? this.attemptContext.value() : undefined;
    return detail?.id === this.attemptId() && detail?.resolutionMode === ResolutionMode.Inline;
  });
  /** Teacher only: the challenge is bug hunting or code completion, solved without a repository. */
  private readonly teacherInline = computed(() => {
    const challenge = this.codeChallenge.hasValue() ? this.codeChallenge.value() : undefined;
    return challenge?.id === this.challengeId() && isInlineType(challenge.type);
  });

  // ---- teacher only: the inline answer next to the answer key, in place of the Git delivery ----
  private readonly inlineReviewResource = this.inlineApi.reviewResource(() =>
    this.isTeacher &&
    this.teacherInline() &&
    this.canInspectSubmission() &&
    (this.codeOpen() || this.activeTab() === 'review')
      ? (this.attemptId() ?? undefined)
      : undefined,
  );
  /** The answer of the student next to the key, for the attempt in the address bar. */
  readonly inlineReview = computed(() => {
    const wire = this.inlineReviewResource.hasValue()
      ? this.inlineReviewResource.value()
      : undefined;
    return wire?.attempt_id === this.attemptId() ? toInlineReview(wire) : undefined;
  });
  /**
   * Whether the teacher reads the delivery from the inline answer instead of Git. An attempt of an
   * inline challenge that still answered in Git says so with 409, and falls back to its repository.
   */
  readonly inlineDelivery = computed(
    () =>
      this.isTeacher &&
      this.teacherInline() &&
      httpStatusOf(this.inlineReviewResource.error()) !== 409,
  );
  /**
   * Whether the delivery is read from Git: the teacher waits for the challenge type, since an
   * inline challenge has no repository to read files, diffs, re-corrections or an AI evaluation of.
   */
  private readonly gitDelivery = computed(
    () => !this.isTeacher || (!this.codeChallenge.isLoading() && !this.inlineDelivery()),
  );
  /**
   * Whether the reviewed answer was solved in the browser and is shown as such: graded by rules,
   * never run. The teacher sees it only once it is read from inline/review.
   */
  readonly inlineAnswer = computed(() =>
    this.isTeacher ? this.inlineDelivery() : this.isInline(),
  );
  /**
   * Teacher only: how many marked ranges or blanks were right and wrong, how they add up to the
   * grade and, for code completion, whether the blanks were picked from the teacher's blocks or
   * written, for the review tab, which shows the count and leaves each item to the delivery tab.
   */
  readonly inlineCounts = computed<InlineCounts | null>(() => {
    const review = this.inlineReview();
    if (!review) return null;
    const bugHunting = review.challengeType !== ChallengeType.CodeCompletion;
    const verdicts = bugHunting
      ? review.markedRanges.map(range => range.correct)
      : review.blanks.map(blank => blank.correct);
    const right = verdicts.filter(Boolean).length;
    const kinds = new Set(review.blanks.map(blank => blank.kind));
    const answerKind: InlineAnswerKind | null =
      bugHunting || kinds.size === 0
        ? null
        : kinds.size > 1
          ? 'MIXED'
          : kinds.has('FREE_TEXT')
            ? 'FREE_TEXT'
            : 'OPTIONS';
    return {
      right,
      wrong: verdicts.length - right,
      scoringMode: review.scoringMode,
      bugHunting,
      answerKind,
    };
  });
  readonly inlineReviewFailed = computed(
    () => this.inlineDelivery() && !!this.inlineReviewResource.error(),
  );
  /** Asks the teacher review of the inline answer again after a failed read. */
  reloadInlineReview(): void {
    this.inlineReviewResource.reload();
  }
  /**
   * Whether the challenge is an SQL query, read by the teacher too. Its grade comes from the pinned
   * key, whether the answer lives in the row or in Git, so there is no Git correction to wait for.
   */
  readonly isSqlChallenge = computed(() => {
    const challenge = this.codeChallenge.hasValue() ? this.codeChallenge.value() : undefined;
    return (
      challenge?.id === this.challengeId() &&
      challenge?.language === 'SQL' &&
      challenge.type === ChallengeType.SqlQuery
    );
  });
  private readonly inlineResultId = computed(() =>
    this.canInspectSubmission() &&
    (this.isInline() || this.isSqlReview() || (this.isTeacher && this.isSqlChallenge()))
      ? (this.attemptId() ?? undefined)
      : undefined,
  );
  // Quiet for the teacher: a refused read leaves the "correction unavailable" notice, never a toast.
  private readonly inlineResultResource = this.inlineApi.resultResource(
    this.inlineResultId,
    this.isTeacher,
  );
  /** The grade of an inline attempt, with the verdict of each item. */
  readonly inlineResult = computed(() => {
    const wire = this.inlineResultResource.hasValue()
      ? this.inlineResultResource.value()
      : undefined;
    return wire?.attempt_id === this.attemptId() && wire?.status === 'GRADED'
      ? toInlineResult(wire)
      : undefined;
  });
  /** Whether it is still being found out if the missing correction is an inline attempt. */
  readonly inlinePending = computed(
    () =>
      this.correctionFailure() === 'unavailable' &&
      !this.inlineResult() &&
      (this.attemptContext.isLoading() ||
        (this.isTeacher && this.codeChallenge.isLoading()) ||
        (this.isInline() && this.inlineResultResource.isLoading())),
  );
  readonly submission = this.service.submission(this.projectId);
  readonly detailsOpen = linkedSignal<ReviewOpening, boolean>({
    source: this.opening,
    computation: opening => opening.tab === 'review',
  });
  /** Keep the read alive after the first expansion, without refetching on every toggle. */
  private readonly aiEvaluationRequested = linkedSignal({
    source: () => ({ attemptId: this.attemptId(), open: this.detailsOpen() }),
    computation: (source, previous): boolean =>
      source.open || (previous?.source.attemptId === source.attemptId && previous?.value === true),
  });
  // Practical serves the AI evaluation to the student who owns the attempt and to a teacher of its course.
  readonly aiEvaluation = this.service.aiEvaluation(() =>
    this.aiEvaluationRequested() && !this.isSqlReview() && this.gitDelivery()
      ? this.projectId()
      : undefined,
  );
  /**
   * Where the teacher answers a grade the AI doubted: the course and the attempt of an open review of
   * a git delivery, under the same conditions as the AI evaluation it sits next to. The card shows
   * nothing unless the grade is held.
   */
  readonly aiReviewTarget = computed(() => {
    const courseId = this.current()?.courseId;
    const attemptId = this.attemptId();
    return this.isTeacher &&
      this.aiEvaluationRequested() &&
      !this.isSqlReview() &&
      this.gitDelivery() &&
      courseId &&
      attemptId
      ? { courseId, attemptId }
      : null;
  });
  readonly aiEvaluationData = computed(() => {
    const value = this.aiEvaluation.hasValue() ? this.aiEvaluation.value() : undefined;
    return value?.attemptId === this.attemptId() &&
      value.courseCohortId === this.current()?.courseId
      ? value
      : null;
  });
  readonly aiEvaluationFailure = computed(() => {
    const error = this.aiEvaluation.error();
    return error ? readFailure(error) : null;
  });
  readonly aiEvaluationScoreText = computed(() => {
    const score = this.aiEvaluationData()?.score;
    // A pending or not evaluated attempt has no score yet: it shows no number, never a zero.
    return score === null || score === undefined ? null : this.regional.number(score, '1.0-0');
  });
  readonly aiEvaluationEvaluatedAt = computed(() => {
    const evaluatedAt = this.aiEvaluationData()?.evaluatedAt;
    if (!evaluatedAt) return null;
    const date = new Date(evaluatedAt);
    return Number.isNaN(date.getTime()) ? null : this.regional.dateTime(date);
  });
  /** Closed-disclosure line of the AI evaluation: the original score, when there is one. */
  readonly aiEvaluationSummary = computed(() => {
    this.i18n.lang();
    const score = this.aiEvaluationScoreText();
    return score === null
      ? ''
      : `${this.i18n.t('practicalReview.aiEvaluation.originalScore')}: ${score} / 100`;
  });
  // How the student used the AI: formative, never part of the grade. Practical answers 404 while the
  // attempt is open, so the section only appears once it can be read.
  readonly aiUsageFeedback = this.service.aiUsageFeedback(() =>
    this.aiEvaluationRequested() && !this.isTeacher ? (this.attemptId() ?? undefined) : undefined,
  );
  /** The feedback to show: none when the attempt has no readable one (404 or not available). */
  readonly aiUsageFeedbackData = computed(() => {
    if (this.aiUsageFeedback.error()) return null;
    const value = this.aiUsageFeedback.hasValue() ? this.aiUsageFeedback.value() : undefined;
    if (value?.attemptId !== this.attemptId()) return null;
    const noAiUsed = (value?.feedback ?? []).some(item => item.code === 'NO_AI_USED');
    return value?.available === false && !noAiUsed ? null : (value ?? null);
  });
  /** One-word verdict for the result summary; null while the feedback is missing or unavailable. */
  readonly aiUsageVerdict = computed(() => aiUsageVerdictOf(this.aiUsageFeedbackData()));

  readonly aiUsageFeedbackFailure = computed(() => {
    const error = this.aiUsageFeedback.error();
    return error ? readFailure(error) : null;
  });
  /** The student's feedback is on its way: the card holds its place with a skeleton meanwhile. */
  readonly aiUsageFeedbackPending = computed(
    () => !this.isTeacher && this.aiUsageFeedback.isLoading(),
  );
  /** Whether the section is shown: the feedback, or a failure worth a retry (not a 404). */
  readonly aiUsageFeedbackShown = computed(() => {
    if (this.isTeacher || this.aiUsageFeedback.isLoading()) return false;
    const failure = this.aiUsageFeedbackFailure();
    return !!this.aiUsageFeedbackData() || (!!failure && failure !== 'unavailable');
  });
  readonly codeOpen = linkedSignal<ReviewOpening, boolean>({
    source: this.opening,
    computation: opening => opening.tab === 'technical',
  });
  /** Changes first, as on GitHub; the whole file is read only once the reviewer asks for it. */
  readonly codeView = linkedSignal<string | null, CodeView>({
    source: this.attemptId,
    computation: () => 'changes',
  });
  /** Whether the submitted repository can be read at all, whatever tab is open. */
  private readonly submissionReadable = computed(() => {
    if (this.submission.isLoading()) return false;
    // An inline attempt has no repository: its delivery is the answer, read from inline/review.
    if (!this.gitDelivery()) return false;
    // An SQL attempt frozen without a commit has nothing to read from Git: it is shown as absent.
    if (this.sqlGitWithoutDelivery()) return false;
    return !(this.submission.hasValue() && !this.submission.value().filesAvailable);
  });
  private readonly codeReadable = computed(() => this.codeOpen() && this.submissionReadable());
  /** Set when a "show more lines" control of the changes needs the whole file. */
  readonly filesNeeded = linkedSignal<string | null, boolean>({
    source: this.attemptId,
    computation: () => false,
  });
  /** The teacher's observation composer picks a file and checks its line range against it. */
  private readonly feedbackNeedsFiles = computed(
    () => this.isTeacher && !!this.gradingFeedback().draft && this.submissionReadable(),
  );
  private readonly filesId = computed(() =>
    (this.codeReadable() && (this.codeView() === 'files' || this.filesNeeded())) ||
    this.feedbackNeedsFiles()
      ? this.projectId()
      : undefined,
  );
  private readonly diffId = computed(() =>
    this.codeReadable() && this.codeView() === 'changes' ? this.projectId() : undefined,
  );
  readonly files = this.service.files(this.filesId);
  readonly diff = this.service.diff(this.diffId);

  // ---- teacher only: the code review of the attempt (draft comments and published rounds) ----
  /**
   * Read when the delivery is open (line comments) and when the review tab is open: the automatic
   * feedback lives in the same answer and is shown without opening the code.
   */
  private readonly reviewReadId = computed(() =>
    !this.isSqlReview() &&
    this.canInspectSubmission() &&
    (this.codeOpen() || this.activeTab() === 'review')
      ? this.projectId()
      : undefined,
  );
  readonly codeReviews = this.reviews.review(() =>
    this.isTeacher ? this.reviewReadId() : undefined,
  );
  // ---- student only: the published rounds of the attempt, read only ----
  /** The student reads the published projection of the same answer. */
  readonly studentReviews = this.reviews.studentReview(() =>
    !this.isTeacher ? this.reviewReadId() : undefined,
  );
  /** `hasValue` first: reading the value of a resource in error state throws. */
  readonly reviewList = computed<CodeReviewView | null>(() => {
    if (this.isTeacher) return this.codeReviews.value() ?? null;
    return this.studentReviews.hasValue() ? this.studentReviews.value() : null;
  });

  /**
   * The teacher's list names who wrote each round; their profile cards give the name and photo.
   * The card is readable by any signed-in role, unlike the full profile.
   */
  private readonly miniProfiles = inject(MiniProfileService);
  private readonly reviewerIds = computed(
    () => {
      if (!this.isTeacher || !this.codeReviews.hasValue()) return [];
      const list = this.codeReviews.value();
      const ids = [...list.published, ...(list.draft ? [list.draft] : [])].map(
        review => review.reviewerId,
      );
      return [...new Set(ids)].sort();
    },
    { equal: sameIds },
  );
  private readonly reviewerCards = rxResource({
    params: () => (this.reviewerIds().length > 0 ? this.reviewerIds() : undefined),
    stream: ({ params }) =>
      forkJoin(
        params.map(id =>
          this.miniProfiles.get(id).pipe(
            map(card => [id, card] as const),
            catchError(() => of([id, null] as const)),
          ),
        ),
      ),
  });
  /** Name and photo of each reviewer that could be read; the others stay as "Teacher". */
  readonly reviewers = computed(() => {
    const profiles = new Map<string, ReviewerProfile>();
    for (const [id, card] of this.reviewerCards.hasValue() ? this.reviewerCards.value() : []) {
      const name = card ? authorFullName(card.firstNames, card.lastNames) : '';
      if (card && name) {
        profiles.set(id, { name, ...(card.avatarUrl ? { avatarUrl: card.avatarUrl } : {}) });
      }
    }
    return profiles;
  });

  // ---- automatic grading feedback (Desafíos prácticos): published guidance and the teacher's draft ----
  readonly gradingFeedback = computed(() => {
    const view = gradingFeedbackOf(
      this.isTeacher
        ? this.codeReviews.hasValue()
          ? this.codeReviews.value()
          : undefined
        : this.studentReviews.hasValue()
          ? this.studentReviews.value()
          : undefined,
    );
    return this.isTeacher ? view : { ...view, draft: null };
  });
  /**
   * Whether the table already carries the explanation of every criterion of the publication, word
   * for word. It does when the rows are the criteria of the grade; the rows of the engine
   * dimensions do not, and a row that kept another text (an explanation that was edited after
   * the grade) does not either.
   */
  readonly criteriaInTable = computed(() => {
    const explained = this.gradingFeedback().published?.content.criteria ?? [];
    const rows = this.breakdown()?.rows ?? [];
    return explained.every(item => {
      const text = item.feedback.trim();
      return (
        text === '' ||
        rows.some(row => row.id === item.criterionId && row.feedback?.trim() === text)
      );
    });
  });

  /**
   * The "Devolución automática" block. The table carries the grade and, when its rows are the
   * criteria of the grade, their explanations. The block stays for the student while the
   * publication has anything the table does not: a summary, observations on lines of their code,
   * or explanations of criteria that the table does not show. The teacher always has it, to edit
   * and publish.
   */
  readonly showGradingFeedback = computed(() => {
    const view = this.gradingFeedback();
    if (!view.published && !view.draft) return false;
    if (this.isTeacher) return true;
    const content = view.published?.content;
    return (
      !!content &&
      ((!isFixedPlanSummary(content.summary) && (content.summary ?? '').trim() !== '') ||
        content.comments.length > 0 ||
        (content.criteria.length > 0 && !this.criteriaInTable()))
    );
  });

  private readonly gradingFeedbackOpen = computed(() => {
    const view = this.gradingFeedback();
    return !!view.published || !!view.draft;
  });
  /** Public criteria pinned to the attempt, shared by the table and narrative. */
  private readonly criteriaId = computed(() =>
    (this.gradingFeedbackOpen() ||
      (this.activeTab() === 'review' && !!this.current()?.criteria?.length)) &&
    this.canInspectSubmission()
      ? this.projectId()
      : undefined,
  );
  readonly llmCriteria = this.llmRubric.attemptCriteria(this.criteriaId);
  readonly gradingCriteria = computed(() => {
    const criteria = this.llmCriteria.hasValue() ? this.llmCriteria.value()?.criteria : undefined;
    return (criteria ?? []).map(criterion => ({
      criterionId: criterion.criterionId,
      label: criterion.label,
      description: criterion.description,
    }));
  });
  /** A feedback write is in flight; the panel waits for it. */
  /** Whether the "retry the AI now" request is in flight. */
  readonly aiRetryBusy = signal(false);
  readonly aiRetryState = signal<AiRetryState>('idle');
  // ---- teacher only: the grade in force and the revisions the teacher confirmed (read with the code or the review tab) ----
  // ---- teacher only: the grade in force and the revisions the teacher confirmed ----
  /** Not toasted: a failed read just leaves the grade section without the grade in force. */
  readonly gradeAdjustments = this.reviews.gradeAdjustments(() =>
    this.isTeacher && (this.codeOpen() || this.activeTab() === 'review')
      ? this.projectId()
      : undefined,
  );
  readonly gradeInfo = computed(() =>
    this.gradeAdjustments.hasValue() ? (this.gradeAdjustments.value() ?? null) : null,
  );
  /**
   * The grade can be fixed from the result card and the bar: the round it is attached to exists,
   * or the answer is inline, or the rubric accepts edits.
   */
  readonly gradeAdjustable = computed(
    () =>
      this.lastPublished() !== null ||
      (this.inlineDelivery() && !!this.inlineReview()) ||
      this.rubricEditable(),
  );
  /**
   * The global grade the professor set over the automatic one, when it is the grade in force. The
   * teacher reads it from the confirmed revisions, with the original grade and the reason. The
   * student only gets the rectification of Motor: the grade in force and when it was applied.
   * A rectification by criterion is not a global grade and shows in the table only.
   */
  readonly gradeCorrection = computed<GradeCorrection | null>(() => {
    const info = this.isTeacher ? this.gradeInfo() : null;
    if (info) {
      const adjustments = info.adjustments ?? [];
      const latest = adjustments[0];
      const manual = latest?.origin == null || latest.origin === 'MANUAL';
      if (!latest || !manual || latest.criteriaRevision === true || latest.criteria?.length) {
        return null;
      }
      const final = toNumber(latest.quality);
      if (final === null) return null;
      const oldest = adjustments[adjustments.length - 1] ?? latest;
      return {
        original: toNumber(oldest.previousQuality ?? latest.previousQuality),
        final,
        reason: latest.reason?.trim() ? latest.reason.trim() : null,
        confirmedAt: latest.confirmedAt ?? null,
      };
    }
    const rectification = this.current()?.rectification;
    const score = this.attemptScore() ?? toNumber(this.current()?.score);
    if (
      !this.hasAppliedRectification() ||
      (rectification?.criteria?.length ?? 0) > 0 ||
      !rectification?.rectifiedAt ||
      score === null
    ) {
      return null;
    }
    return { original: null, final: score, reason: null, confirmedAt: rectification.rectifiedAt };
  });
  /** The grade in force is the automatic 0 of the integrity sanction (teacher only). */
  readonly integrityGrade = computed(() => {
    const info = this.gradeInfo();
    return this.isTeacher && info?.adjustments ? integritySanction(info) !== null : false;
  });
  /** The grade in force waived the required minimums, so a new one starts with the waiver checked. */
  readonly gradeWaivedBefore = computed(
    () => this.gradeInfo()?.adjustments?.[0]?.minimumsWaived ?? false,
  );

  /** The newest published round, the one a grade is attached to. */
  readonly lastPublished = computed(() =>
    this.codeReviews.hasValue() ? (this.codeReviews.value()?.published[0] ?? null) : null,
  );

  /** A save, publish or delete is in flight; the viewer waits for it. */
  readonly reviewBusy = signal(false);
  /**
   * The teacher's draft was read and no read is pending. Publishing waits for it: the server
   * publishes the stored draft, which may hold comments the screen has not shown yet.
   */
  readonly reviewReady = computed(
    () => this.codeReviews.hasValue() && !this.codeReviews.isLoading(),
  );
  readonly reviewError = signal<ReviewError | null>(null);

  /** Criterion/dimension rectification is in flight or waiting for Motor to apply it. */
  readonly rectificationBusy = linkedSignal<string | null, boolean>({
    source: this.attemptId,
    computation: () => false,
  });
  /** Criterion/dimension editing was disabled by the backend (503 criteriaDisabled). */
  readonly criteriaEditingDisabled = linkedSignal<string | null, boolean>({
    source: this.attemptId,
    computation: () => false,
  });
  /** Incremented once when the teacher's own rectification reaches APPLIED in Motor. */
  readonly rectificationReset = linkedSignal<string | null, number>({
    source: this.attemptId,
    computation: () => 0,
  });
  /** Selective snapshot ack for score edits & reason when grade reaches APPLIED. */
  readonly acknowledgedScores = linkedSignal<string | null, ScoreAckSnapshot | null>({
    source: this.attemptId,
    computation: () => null,
  });
  /** Selective snapshot ack for explanation edits when textual feedback publishes. */
  readonly acknowledgedFeedback = linkedSignal<string | null, FeedbackAckSnapshot | null>({
    source: this.attemptId,
    computation: () => null,
  });
  /** Attempt whose grading-feedback draft this page already opened, so a retry patches it instead of opening it again. */
  private readonly openedFeedbackDraftFor = linkedSignal<string | null, string | null>({
    source: this.attemptId,
    computation: () => null,
  });
  readonly rectificationFeedbackBusy = linkedSignal<string | null, boolean>({
    source: this.attemptId,
    computation: () => false,
  });
  readonly pendingAdjustmentRetry = linkedSignal<string | null, GradeChannelChange | null>({
    source: this.attemptId,
    computation: () => null,
  });
  readonly pendingTextFeedback = linkedSignal<
    string | null,
    Readonly<Record<string, string>> | null
  >({
    source: this.attemptId,
    computation: () => null,
  });
  readonly gradePublishOutcome = linkedSignal<
    string | null,
    'idle' | 'submitted' | 'applied' | 'conflict' | 'failed'
  >({
    source: this.attemptId,
    computation: () => 'idle',
  });
  readonly textPublishOutcome = linkedSignal<string | null, 'idle' | 'published' | 'failed'>({
    source: this.attemptId,
    computation: () => 'idle',
  });
  readonly textPublishError = linkedSignal<string | null, ReviewError | null>({
    source: this.attemptId,
    computation: () => null,
  });
  /** Criterion IDs whose explanation can be edited & published via `grading-feedback`. */
  readonly editableFeedbackIds = computed<readonly string[]>(() => {
    if (this.breakdown()?.kind !== 'criteria') return [];
    const published = this.gradingFeedback().published;
    if (!published) return [];
    return published.content.criteria.map(item => item.criterionId);
  });
  readonly rectificationError = linkedSignal<string | null, ReviewError | null>({
    source: this.attemptId,
    computation: () => null,
  });
  private readonly pendingRectificationRevision = linkedSignal<string | null, number | null>({
    source: this.attemptId,
    computation: () => null,
  });
  readonly rectificationPollTimedOut = linkedSignal<string | null, boolean>({
    source: this.attemptId,
    computation: () => false,
  });
  readonly rectificationPollFailed = linkedSignal<string | null, boolean>({
    source: this.attemptId,
    computation: () => false,
  });
  private rectificationPollCount = 0;
  private lastRectificationAttemptId: string | null = null;
  private previousObservedPending = false;
  private pendingNeedsFreshRead = false;
  private staleReloadInFlight = false;
  private rectificationAckSeq = 0;
  private pendingScoreAck: {
    readonly reason: string;
    readonly scores: Readonly<Record<string, number>>;
  } | null = null;

  readonly rectificationStatus = computed(() => this.current()?.rectification?.status ?? null);
  /** Keeps the child editor locked while a submitted revision is still pending in Motor. */
  readonly rectificationEditorBusy = computed(
    () => this.rectificationBusy() || this.pendingRectificationRevision() !== null,
  );
  readonly rectificationConflict = computed(
    () => this.pendingRectificationRevision() === null && this.rectificationStatus() === 'CONFLICT',
  );
  readonly rectificationPendingNotice = computed(() => {
    const target = this.pendingRectificationRevision();
    const status = this.rectificationStatus();
    if (target !== null) {
      const sourceRevision = this.current()?.rectification?.sourceRevision ?? 1;
      return status !== 'CONFLICT' && !(status === 'APPLIED' && sourceRevision >= target);
    }
    return status === 'PENDING';
  });
  readonly rectificationErrorMessage = computed(() => {
    this.i18n.lang();
    const error = this.rectificationError();
    if (!error) return null;
    const rawRevision = error.params?.['currentRevision'] ?? error.params?.['current_revision'];
    const params =
      typeof rawRevision === 'number' || typeof rawRevision === 'string'
        ? { revision: rawRevision }
        : undefined;
    return this.i18n.t(`practicalReview.rectification.errors.${error.kind}`, params);
  });

  private readonly rectificationPoll = effect(onCleanup => {
    const attemptId = this.attemptId();
    if (attemptId !== this.lastRectificationAttemptId) {
      this.lastRectificationAttemptId = attemptId;
      this.rectificationPollCount = 0;
      this.previousObservedPending = false;
      this.pendingNeedsFreshRead = false;
      this.staleReloadInFlight = false;
      this.pendingScoreAck = null;
    }

    const targetRevision = this.pendingRectificationRevision();
    const result = this.current();
    const rectification = result?.rectification;
    const status = rectification?.status ?? null;
    const sourceRevision = rectification?.sourceRevision ?? 1;
    const loading = this.review.isLoading();
    const hasError = !!this.review.error();

    if (!attemptId || !result) return;

    if (loading) {
      this.pendingNeedsFreshRead = false;
      return;
    }

    if (this.staleReloadInFlight) {
      this.staleReloadInFlight = false;
      if (hasError) {
        this.rectificationPollFailed.set(true);
      }
    }

    if (targetRevision !== null) {
      if (this.pendingNeedsFreshRead) return;

      if (hasError) {
        this.rectificationPollFailed.set(true);
        this.rectificationBusy.set(false);
        return;
      }

      if (status === 'APPLIED' && sourceRevision >= targetRevision) {
        this.pendingRectificationRevision.set(null);
        this.rectificationBusy.set(false);
        this.rectificationPollTimedOut.set(false);
        this.rectificationPollFailed.set(false);
        this.rectificationPollCount = 0;
        this.previousObservedPending = false;
        this.gradePublishOutcome.set('applied');
        const ack = this.pendingScoreAck;
        this.pendingScoreAck = null;
        if (ack) {
          this.acknowledgedScores.set({
            seq: ++this.rectificationAckSeq,
            reason: ack.reason,
            scores: ack.scores,
          });
        } else {
          this.rectificationReset.update(n => n + 1);
        }
        this.refreshAfterRectificationApplied();
        return;
      }

      if (status === 'CONFLICT') {
        this.pendingRectificationRevision.set(null);
        this.rectificationBusy.set(false);
        this.rectificationPollTimedOut.set(false);
        this.rectificationPollFailed.set(false);
        this.rectificationPollCount = 0;
        this.previousObservedPending = false;
        this.pendingScoreAck = null;
        this.gradePublishOutcome.set('conflict');
        return;
      }

      if (this.rectificationPollTimedOut()) return;

      if (this.rectificationPollCount >= RECTIFICATION_POLL_MAX) {
        this.rectificationPollTimedOut.set(true);
        this.rectificationBusy.set(false);
        return;
      }

      const timer = setTimeout(() => {
        this.rectificationPollCount += 1;
        this.service.clearCache();
        this.review.reload();
      }, RECTIFICATION_POLL_MS);
      onCleanup(() => clearTimeout(timer));
      return;
    }

    if (status === 'PENDING') {
      this.previousObservedPending = true;
      if (hasError) {
        this.rectificationPollFailed.set(true);
        return;
      }
      if (this.rectificationPollTimedOut()) return;

      if (this.rectificationPollCount >= RECTIFICATION_POLL_MAX) {
        this.rectificationPollTimedOut.set(true);
        return;
      }

      const timer = setTimeout(() => {
        this.rectificationPollCount += 1;
        this.service.clearCache();
        this.review.reload();
      }, RECTIFICATION_POLL_MS);
      onCleanup(() => clearTimeout(timer));
      return;
    }

    if (this.previousObservedPending && status === 'APPLIED') {
      this.previousObservedPending = false;
      this.rectificationPollTimedOut.set(false);
      this.rectificationPollFailed.set(false);
      this.rectificationPollCount = 0;
      this.refreshAfterRectificationApplied();
    } else {
      this.previousObservedPending = false;
    }
  });

  saveComment(draft: CodeCommentDraft): void {
    const attemptId = this.attemptId();
    if (!attemptId) return;
    const { commentId, path, ...fields } = draft;
    const request = commentId
      ? this.reviews.editComment(attemptId, commentId, fields)
      : this.reviews.addComment(attemptId, { path, ...fields });
    this.runReview(request);
  }

  deleteComment(commentId: string): void {
    const attemptId = this.attemptId();
    if (attemptId) this.runReview(this.reviews.deleteComment(attemptId, commentId));
  }

  /** Edits a published comment of the teacher; the list is read again afterwards. */
  savePublishedComment(request: PublishedCommentSave): void {
    const attemptId = this.attemptId();
    if (!attemptId) return;
    this.runReview(
      this.reviews.editPublishedComment(
        attemptId,
        request.commentId,
        request.values,
        request.expectedRevision,
      ),
    );
  }

  /** Retracts a published comment of the teacher: the student stops seeing it. */
  retractPublishedComment(request: PublishedCommentRetract): void {
    const attemptId = this.attemptId();
    if (!attemptId) return;
    this.runReview(
      this.reviews.retractPublishedComment(attemptId, request.commentId, request.expectedRevision),
    );
  }

  /** Publishes the comments of the draft with their optional summary. */
  publishReview(request: PublishRequest): void {
    const attemptId = this.attemptId();
    if (!attemptId || !this.reviewReady()) return;
    this.runReview(this.reviews.publish(attemptId, request.summary));
  }

  /** Publishes a criterion/dimension grade adjustment and/or textual criterion explanations. */
  publishRectification(
    request: RectificationPublicationRequest,
    codeReviewId?: string | null,
  ): void {
    const attemptId = this.attemptId();
    if (!this.isTeacher || !attemptId) return;

    const hasAdjustment = request.adjustment !== null;
    const hasFeedback = Object.keys(request.criterionFeedback).length > 0;
    const globalGrade = request.globalGrade ?? null;
    if (!hasAdjustment && !hasFeedback && globalGrade === null) return;
    if (hasAdjustment && globalGrade !== null) return;

    if (globalGrade !== null) {
      if (
        this.rectificationBusy() ||
        this.pendingRectificationRevision() !== null ||
        (hasFeedback && this.rectificationFeedbackBusy())
      ) {
        return;
      }
      this.gradePublishOutcome.set('idle');
      if (hasFeedback) {
        this.textPublishOutcome.set('idle');
        this.textPublishError.set(null);
      }
      this.submitGradeChannel(
        attemptId,
        globalGrade,
        hasFeedback
          ? (): void => this.submitTextChannel(attemptId, request.criterionFeedback)
          : undefined,
        codeReviewId,
      );
      return;
    }

    if (hasAdjustment && request.adjustment) {
      const expectedRevision = this.expectedResultRevision();
      if (
        expectedRevision === null ||
        !Number.isInteger(expectedRevision) ||
        expectedRevision < 1 ||
        !Number.isInteger(request.adjustment.expectedRevision) ||
        request.adjustment.expectedRevision < 1 ||
        this.rectificationBusy() ||
        this.pendingRectificationRevision() !== null ||
        this.criteriaEditingDisabled() ||
        (hasFeedback && this.rectificationFeedbackBusy())
      ) {
        return;
      }
      this.gradePublishOutcome.set('idle');
      if (hasFeedback) {
        this.textPublishOutcome.set('idle');
        this.textPublishError.set(null);
      }
      const adjustment = request.adjustment;
      this.submitGradeChannel(
        attemptId,
        adjustment,
        hasFeedback
          ? (): void => this.submitTextChannel(attemptId, request.criterionFeedback)
          : undefined,
        codeReviewId,
      );
      return;
    }

    if (hasFeedback) {
      this.gradePublishOutcome.set('idle');
      this.submitTextChannel(attemptId, request.criterionFeedback);
    }
  }

  /** Publishes a criterion or dimension rectification and polls Motor until the revision applies. */
  rectifyGrade(change: GradeRectificationChange): void {
    const attemptId = this.attemptId();
    if (!this.isTeacher || !attemptId) return;
    this.submitGradeChannel(attemptId, change);
  }

  private submitGradeChannel(
    attemptId: string,
    change: GradeChannelChange,
    onSettled?: () => void,
    codeReviewIdOverride?: string | null,
  ): void {
    const expectedRevision = this.expectedResultRevision();
    if (
      !this.isTeacher ||
      !attemptId ||
      this.rectificationBusy() ||
      this.pendingRectificationRevision() !== null
    ) {
      return;
    }
    // A global grade names no revision and does not depend on the criteria being editable.
    if (
      !isGlobalGrade(change) &&
      (expectedRevision === null ||
        !Number.isInteger(expectedRevision) ||
        expectedRevision < 1 ||
        !Number.isInteger(change.expectedRevision) ||
        change.expectedRevision < 1 ||
        this.criteriaEditingDisabled())
    ) {
      return;
    }

    this.rectificationError.set(null);
    this.rectificationPollTimedOut.set(false);
    this.rectificationPollFailed.set(false);
    this.rectificationBusy.set(true);
    this.rectificationPollCount = 0;

    const codeReviewId =
      codeReviewIdOverride !== undefined
        ? codeReviewIdOverride
        : (this.lastPublished()?.reviewId ?? null);
    this.reviews.adjustGrade(attemptId, { ...change, codeReviewId }).subscribe({
      next: adjustment => {
        if (this.attemptId() !== attemptId) return;
        this.pendingNeedsFreshRead = true;
        this.pendingAdjustmentRetry.set(null);
        const scores: Record<string, number> = {};
        if (isGlobalGrade(change)) {
          this.pendingScoreAck = null;
        } else {
          if ('criteria' in change && change.criteria) {
            for (const entry of change.criteria) scores[entry.criterionId] = entry.score;
          } else if ('dimensions' in change && change.dimensions) {
            for (const entry of change.dimensions) scores[entry.dimension] = entry.score;
          }
          this.pendingScoreAck = { reason: change.reason, scores };
        }
        this.gradePublishOutcome.set('submitted');
        this.pendingRectificationRevision.set(adjustment.gradeRevision);
        this.service.clearCache();
        this.review.reload();
        this.gradeAdjustments.reload();
        onSettled?.();
      },
      error: (error: unknown) => {
        if (this.attemptId() !== attemptId) return;
        const reviewError = error as ReviewError;
        this.rectificationBusy.set(false);
        this.rectificationError.set(reviewError);
        this.gradePublishOutcome.set('failed');

        if (reviewError.kind === 'criteriaDisabled') {
          this.pendingAdjustmentRetry.set(null);
          this.criteriaEditingDisabled.set(true);
          onSettled?.();
          return;
        }

        this.pendingAdjustmentRetry.set(change);

        if (reviewError.kind === 'staleRevision') {
          this.staleReloadInFlight = true;
          this.service.clearCache();
          this.review.reload();
          this.gradeAdjustments.reload();
          this.teacherAttempts.reload();
          this.attempts.reload();
          onSettled?.();
          return;
        }

        if (reviewError.kind === 'conflict' || reviewError.kind === 'manualGrading') {
          this.gradeAdjustments.reload();
        }
        onSettled?.();
      },
    });
  }

  private submitTextChannel(
    attemptId: string,
    criterionFeedback: Readonly<Record<string, string>>,
  ): void {
    if (this.rectificationFeedbackBusy() || Object.keys(criterionFeedback).length === 0) return;

    this.rectificationFeedbackBusy.set(true);
    this.textPublishError.set(null);
    this.textPublishOutcome.set('idle');
    this.pendingTextFeedback.set(criterionFeedback);

    // Always PATCH criterionFeedback before publishing: the server draft may have been replaced
    // or modified at the same baseRevision, so skipping PATCH is unsafe without draft identity.
    const draftKnown =
      !!this.gradingFeedback().draft || this.openedFeedbackDraftFor() === attemptId;
    const draft$: Observable<unknown> = draftKnown
      ? of(null)
      : this.reviews
          .openGradingFeedbackDraft(attemptId)
          .pipe(tap(() => this.openedFeedbackDraftFor.set(attemptId)));
    const request$: Observable<unknown> = draft$.pipe(
      switchMap(() => this.reviews.saveGradingFeedbackDraft(attemptId, { criterionFeedback })),
      switchMap(() => this.reviews.publishGradingFeedbackDraft(attemptId)),
    );

    request$.subscribe({
      next: () => {
        if (this.attemptId() !== attemptId) return;
        this.openedFeedbackDraftFor.set(null);
        this.rectificationFeedbackBusy.set(false);
        this.pendingTextFeedback.set(null);
        this.textPublishError.set(null);
        this.textPublishOutcome.set('published');
        this.acknowledgedFeedback.set({
          seq: ++this.rectificationAckSeq,
          feedback: criterionFeedback,
        });
        this.codeReviews.reload();
      },
      error: (error: unknown) => {
        if (this.attemptId() !== attemptId) return;
        const reviewError = error as ReviewError;
        this.rectificationFeedbackBusy.set(false);
        this.textPublishError.set(reviewError);
        this.textPublishOutcome.set('failed');
        this.codeReviews.reload();
      },
    });
  }

  /** Retries ONLY the failed grade adjustment without re-sending textual explanations. */
  retryGradePublication(): void {
    const attemptId = this.attemptId();
    const adjustment = this.pendingAdjustmentRetry();
    if (!attemptId || !adjustment) return;
    this.submitGradeChannel(attemptId, adjustment);
  }

  /** Retries ONLY the failed textual explanation publication without re-sending grade adjustment. */
  retryTextPublication(): void {
    const attemptId = this.attemptId();
    const feedback = this.pendingTextFeedback();
    if (!attemptId || !feedback) return;
    this.submitTextChannel(attemptId, feedback);
  }

  readonly canRetryGradePublication = computed(() => {
    const error = this.rectificationError();
    const pending = this.pendingAdjustmentRetry();
    return (
      pending !== null &&
      !this.rectificationBusy() &&
      this.pendingRectificationRevision() === null &&
      (!this.criteriaEditingDisabled() || isGlobalGrade(pending)) &&
      error?.kind !== 'staleRevision' &&
      error?.kind !== 'manualGrading'
    );
  });

  /** The last rectification error already told, so a re-render does not toast it twice. */
  private toastedRectificationError: ReviewError | null = null;

  /** A failed rectification is told once, in a toast, instead of a callout that never leaves. */
  private readonly rectificationErrorToast = effect(() => {
    const error = this.rectificationError();
    if (!error) {
      this.toastedRectificationError = null;
      return;
    }
    if (!this.isTeacher || error.kind === 'criteriaDisabled') return;
    if (this.rectificationOutcomeNotice() !== null) return;
    const message = this.rectificationErrorMessage();
    if (message === null || this.toastedRectificationError === error) return;
    this.toastedRectificationError = error;
    const title = untracked(() => this.i18n.t('practicalReview.rectification.error.title'));
    // The default duration closes it by itself (6 s); an error toast would stay 8 s.
    this.toast.show(error.kind === 'staleRevision' ? 'warning' : 'error', title, message);
  });

  readonly rectificationOutcomeNotice = computed<{
    readonly tone: 'warning' | 'danger';
    readonly title: string;
    readonly body: string;
    readonly canRetryGrade: boolean;
    readonly canRetryText: boolean;
  } | null>(() => {
    this.i18n.lang();
    const grade = this.gradePublishOutcome();
    const text = this.textPublishOutcome();
    const textError = this.textPublishError();
    const canRetryGrade = this.canRetryGradePublication();
    const canRetryText = this.pendingTextFeedback() !== null && !this.rectificationFeedbackBusy();

    if (grade === 'submitted' && text === 'failed') {
      return {
        tone: 'warning',
        title: this.i18n.t('practicalReview.rectification.partial.title'),
        body: this.i18n.t('practicalReview.rectification.partial.gradeSubmittedTextFailed'),
        canRetryGrade: false,
        canRetryText,
      };
    }
    if (grade === 'applied' && text === 'failed') {
      return {
        tone: 'warning',
        title: this.i18n.t('practicalReview.rectification.partial.title'),
        body: this.i18n.t('practicalReview.rectification.partial.gradeAppliedTextFailed'),
        canRetryGrade: false,
        canRetryText,
      };
    }
    if (grade === 'conflict' && text === 'failed') {
      return {
        tone: 'danger',
        title: this.i18n.t('practicalReview.rectification.partial.title'),
        body: this.i18n.t('practicalReview.rectification.partial.gradeConflictTextFailed'),
        canRetryGrade: false,
        canRetryText,
      };
    }
    if (grade === 'conflict' && text === 'published') {
      return {
        tone: 'warning',
        title: this.i18n.t('practicalReview.rectification.partial.title'),
        body: this.i18n.t('practicalReview.rectification.partial.textPublishedGradeConflict'),
        canRetryGrade: false,
        canRetryText: false,
      };
    }
    if (grade === 'failed' && text === 'published') {
      return {
        tone: 'warning',
        title: this.i18n.t('practicalReview.rectification.partial.title'),
        body:
          this.rectificationError()?.kind === 'staleRevision'
            ? this.i18n.t('practicalReview.rectification.partial.textPublishedGradeStale')
            : this.i18n.t('practicalReview.rectification.partial.textPublishedGradeFailed'),
        canRetryGrade,
        canRetryText: false,
      };
    }
    if (grade === 'failed' && text === 'failed') {
      return {
        tone: 'danger',
        title: this.i18n.t('practicalReview.rectification.partial.bothFailedTitle'),
        body: this.i18n.t('practicalReview.rectification.partial.bothFailedBody'),
        canRetryGrade,
        canRetryText,
      };
    }
    if (grade === 'idle' && text === 'failed') {
      const textErrorKey =
        textError?.kind === 'conflict'
          ? 'practicalReview.rectification.textErrors.conflict'
          : 'practicalReview.rectification.textErrors.failed';
      return {
        tone: 'danger',
        title: this.i18n.t('practicalReview.rectification.textErrors.title'),
        body: this.i18n.t(textErrorKey),
        canRetryGrade: false,
        canRetryText,
      };
    }
    return null;
  });

  /** Re-reads Motor status after polling timed out or failed, without resending the POST request. */
  retryRectificationStatus(): void {
    this.rectificationPollTimedOut.set(false);
    this.rectificationPollFailed.set(false);
    this.rectificationPollCount = 0;
    this.pendingNeedsFreshRead = true;
    this.staleReloadInFlight =
      this.pendingRectificationRevision() === null && this.rectificationStatus() !== 'PENDING';
    this.service.clearCache();
    this.review.reload();
  }

  private refreshAfterRectificationApplied(): void {
    this.service.clearCache();
    this.gradeAdjustments.reload();
    this.attempts.reload();
    this.teacherAttempts.reload();
    this.progress.reload();
    this.countedAttempt.reload();
  }

  /**
   * Teacher only: the AI criteria still pending, or waiting for review, are graded now instead of
   * at the next background attempt. The correction is read again once Practical accepted it.
   */
  retryAiNow(): void {
    const attemptId = this.attemptId();
    if (!attemptId || !this.isTeacher || this.aiRetryBusy()) return;
    this.aiRetryBusy.set(true);
    this.aiRetryState.set('idle');
    this.reviews.retryAi(attemptId).subscribe({
      next: () => {
        this.aiRetryBusy.set(false);
        this.aiRetryState.set('done');
        this.reloadCorrection();
      },
      error: () => {
        this.aiRetryBusy.set(false);
        this.aiRetryState.set('error');
      },
    });
  }

  /** Runs one review request; the list is read again after it, and a failure is kept for the viewer. */
  private runReview<T>(request: Observable<T>, onSuccess?: (result: T) => void): void {
    this.reviewError.set(null);
    this.reviewBusy.set(true);
    request.subscribe({
      next: result => {
        this.reviewBusy.set(false);
        this.codeReviews.reload();
        this.gradeAdjustments.reload();
        onSuccess?.(result);
      },
      error: (error: unknown) => {
        this.reviewBusy.set(false);
        this.reviewError.set(error as ReviewError);
        // A grade request is not idempotent and may have been saved before it failed: read the
        // revisions (and the round, which may be published already) instead of guessing.
        if ((error as ReviewError).action === 'adjust') {
          this.codeReviews.reload();
          this.gradeAdjustments.reload();
        }
      },
    });
  }

  // The teacher's Motor history has no challenge title, so the teacher route always reads the
  // challenge, which also names the page.
  readonly codeChallenge = this.service.challenge(() => this.challengeId() ?? undefined);
  /** Teacher review of a VPCR attempt reads the submitted review instead of a correction. */
  readonly teacherVpcr = computed(
    () =>
      this.vpcrFlag &&
      this.isTeacher &&
      this.codeChallenge.hasValue() &&
      this.codeChallenge.value()?.type === ChallengeType.VirtualPeerCodeReview,
  );
  /** Student-only: the inline read is owner-authorized, never a teacher fallback. */
  readonly isSqlReview = computed(() => {
    const challenge = this.codeChallenge.hasValue() ? this.codeChallenge.value() : undefined;
    return (
      !this.isTeacher &&
      challenge?.id === this.challengeId() &&
      challenge?.language === 'SQL' &&
      challenge.type === ChallengeType.SqlQuery
    );
  });
  /** The mode of this exact attempt; absent while the read has not answered for it. */
  private readonly sqlResolution = computed<ResolutionMode | undefined>(() => {
    const detail = this.attemptContext.hasValue() ? this.attemptContext.value() : undefined;
    return detail?.id === this.attemptId() ? detail.resolutionMode : undefined;
  });
  /**
   * Whether the SQL answer of the reviewed attempt lives in the attempt row (browser), which is what
   * `/inline` serves. An attempt answered in Git has `resolution_mode` WORKSPACE and no inline
   * answer: its delivery is read from the frozen commit instead. An attempt that does not report a
   * mode keeps the historical read of the inline endpoint.
   */
  readonly sqlInlineDelivery = computed(() => {
    if (!this.isSqlReview()) return false;
    if (!this.attemptContext.hasValue()) return false;
    return this.sqlResolution() !== ResolutionMode.Workspace;
  });
  /** Whether the delivery comes from Git: every non-SQL attempt, and an SQL one answered in Git. */
  private readonly sqlGitDelivery = computed(() => {
    if (!this.isSqlReview()) return true;
    if (!this.attemptContext.hasValue()) return false;
    return this.sqlResolution() === ResolutionMode.Workspace;
  });
  /** The SQL answer mode is not known yet: neither the SQL block nor an error may be shown. */
  readonly sqlModePending = computed(
    () =>
      this.isSqlReview() &&
      this.canInspectSubmission() &&
      this.codeOpen() &&
      !this.attemptContext.hasValue() &&
      !this.attemptContext.error(),
  );
  /** A failed attempt-context read: retry only for a transient failure, never for an access error. */
  readonly sqlModeFailure = computed<'retry' | 'forbidden' | null>(() => {
    if (!this.isSqlReview()) return null;
    const error = this.attemptContext.error();
    if (!error) return null;
    const status = httpStatusOf(error);
    return status === 403 || status === 404 ? 'forbidden' : 'retry';
  });
  /** Asks the attempt mode again after a transient failure. */
  retrySqlMode(): void {
    this.attemptContext.reload();
  }
  /** Wait for the discriminator, but keep delivery reads usable if optional metadata fails. */
  private readonly workspaceReview = computed(() => {
    if (this.codeChallenge.isLoading()) return false;
    if (this.codeChallenge.error()) return true;
    const challenge = this.codeChallenge.hasValue() ? this.codeChallenge.value() : undefined;
    // An SQL attempt answered in Git has a frozen commit to read, like any workspace attempt.
    return challenge?.id === this.challengeId() && (!this.isSqlReview() || this.sqlGitDelivery());
  });
  readonly sqlAnswerResource = this.inlineApi.submittedAnswerResource(() =>
    this.sqlInlineDelivery() && this.canInspectSubmission() && this.codeOpen()
      ? (this.attemptId() ?? undefined)
      : undefined,
  );
  /**
   * A failed SQL answer read: retry only for a transient failure. An access error and an unexpected
   * mode conflict are states of their own, without a retry that would repeat the same answer.
   */
  readonly sqlFailure = computed<SqlFailure | null>(() => {
    const error = this.sqlAnswerResource.error();
    if (!error) return null;
    const status = httpStatusOf(error);
    if (status === 403 || status === 404) return 'forbidden';
    if (status === 409) return 'conflict';
    return status === 0 || (status !== null && status >= 500) ? 'retry' : 'conflict';
  });
  /** An SQL attempt answered in Git that froze without a commit has no query to show, not an error. */
  /** The teacher reads the code of a Git delivery: the tray of draft comments floats over the page. */
  readonly reviewTrayVisible = computed(
    () =>
      this.isTeacher &&
      this.codeOpen() &&
      !this.inlineDelivery() &&
      !this.sqlModePending() &&
      this.sqlModeFailure() === null &&
      !this.sqlInlineDelivery() &&
      !this.sqlGitWithoutDelivery(),
  );

  readonly sqlGitWithoutDelivery = computed(() => {
    if (!this.isSqlReview() || !this.sqlGitDelivery()) return false;
    const data = this.submissionData();
    return !!data && data.submittedAt != null && !data.submittedSha;
  });
  /** Only a closed answer for this exact attempt is a delivery. Never fall back to source. */
  readonly submittedSql = computed(() => {
    const wire = this.sqlAnswerResource.hasValue() ? this.sqlAnswerResource.value() : undefined;
    return wire?.attempt_id === this.attemptId() &&
      wire.challenge_id === this.challengeId() &&
      wire.challenge_type === ChallengeType.SqlQuery &&
      wire.status === 'SUBMITTED'
      ? (wire.answer?.sql ?? null)
      : null;
  });
  readonly codeLanguage = computed(() =>
    this.codeChallenge.hasValue() ? this.codeChallenge.value()?.language : undefined,
  );

  /** Whether the reviewed challenge is a refactoring one, whose evidence lives in Practical. */
  readonly isRefactoringChallenge = computed(
    () =>
      this.codeChallenge.hasValue() &&
      this.codeChallenge.value()?.type === ChallengeType.Refactoring,
  );

  /**
   * Correction read only for the teacher's refactoring review. Motor composes the grade and the
   * generic feedback and never forwards the deterministic refactoring block, so it is always read
   * from Practical. The correction id Motor returned is preferred; when it is absent (LLM
   * publications) or not readable, the latest correction of the attempt is used instead.
   */
  private readonly refactoringByIdTarget = computed(() => {
    if (!this.isTeacher || !this.isRefactoringChallenge()) return undefined;
    const attemptId = this.projectId();
    const correctionId = this.reviewData()?.correctionId;
    return attemptId && correctionId ? { attemptId, correctionId } : undefined;
  });
  private readonly refactoringCorrectionById = this.service.correction(this.refactoringByIdTarget);
  private readonly refactoringLatestTarget = computed(() => {
    if (!this.isTeacher || !this.isRefactoringChallenge()) return undefined;
    const attemptId = this.projectId();
    if (!attemptId) return undefined;
    if (!this.reviewData()?.correctionId) return attemptId;
    if (this.refactoringCorrectionById.error()) return attemptId;
    const byId = this.refactoringCorrectionById.hasValue()
      ? this.refactoringCorrectionById.value()
      : undefined;
    return byId && !byId.refactoring ? attemptId : undefined;
  });
  private readonly refactoringLatestCorrection = this.service.latestCorrection(
    this.refactoringLatestTarget,
  );
  readonly refactoringCorrection = computed(() => {
    const byId = this.refactoringCorrectionById.hasValue()
      ? this.refactoringCorrectionById.value()
      : undefined;
    if (byId?.refactoring) return byId;
    const latest = this.refactoringLatestCorrection.hasValue()
      ? this.refactoringLatestCorrection.value()
      : undefined;
    return latest?.refactoring ? latest : (byId ?? latest);
  });
  readonly refactoringLoading = computed(
    () =>
      this.refactoringCorrectionById.isLoading() || this.refactoringLatestCorrection.isLoading(),
  );
  readonly refactoringError = computed(() => {
    if (this.refactoringLoading()) return false;
    const byId = this.refactoringCorrectionById.hasValue()
      ? this.refactoringCorrectionById.value()
      : undefined;
    const latest = this.refactoringLatestCorrection.hasValue()
      ? this.refactoringLatestCorrection.value()
      : undefined;
    // A readable correction is never an error, even when it has no evidence block: the panel says
    // so instead. Only a failure that can change on retry is offered as one.
    if (byId !== undefined || latest !== undefined) return false;
    return [this.refactoringCorrectionById.error(), this.refactoringLatestCorrection.error()]
      .filter((error): error is Error => !!error)
      .some(error => readFailure(error) !== 'unavailable');
  });
  readonly refactoringEvidence = computed(() =>
    refactoringEvidenceView(this.refactoringCorrection()?.refactoring),
  );
  /** A published LLM grade does not cap its verdict with the deterministic gates. */
  readonly refactoringGradedByLlm = computed(() => !!this.refactoringCorrection()?.gradingFeedback);

  retryRefactoringCorrection(): void {
    if (this.refactoringByIdTarget()) this.refactoringCorrectionById.reload();
    if (this.refactoringLatestTarget()) this.refactoringLatestCorrection.reload();
  }

  /** The correction that set the grade, only once the grade is visible. */
  readonly correctionData = computed(() =>
    this.technicalId() ? correctionOfReview(this.reviewData()) : undefined,
  );
  /** The correction failed (an environment error): the reason to tell instead of "not reviewed yet". */
  readonly correctionError = computed(() => correctionErrorOf(this.correctionData()));
  /** Whether the reason of a failed correction has its own sentence in the dictionary. */
  readonly correctionErrorKnown = computed(() =>
    CORRECTION_ERROR_REASONS.has(this.correctionError()?.reason ?? ''),
  );
  readonly correctionFailure = computed(() =>
    this.technicalId() ? technicalFailureOf(this.feedbackState()) : null,
  );
  readonly correctionLoading = computed(() => this.review.isLoading());
  readonly technical = computed(() => {
    const data = this.correctionData();
    return data ? technicalState(data) : null;
  });
  readonly quality = computed(() => {
    const data = this.correctionData();
    return data ? qualityOf(data) : null;
  });
  readonly feedback = computed(() => {
    const data = this.correctionData();
    return data ? feedbackKind(data) : null;
  });
  readonly legacyLines = computed(() => {
    const data = this.correctionData();
    return data ? legacyFeedback(data) : [];
  });
  readonly remainingFindings = computed(() => {
    const data = this.correctionData();
    const displayed = this.breakdown()?.rows.flatMap(row => row.findings) ?? [];
    return data ? groupFindings(data, displayed) : [];
  });
  /**
   * The legacy lines of the correction that are not already read elsewhere on the page: the
   * published summary is shown by the automatic feedback block, so it is not repeated here.
   */
  private readonly unreadLegacyLines = computed(() => {
    if (this.feedback() !== 'legacy') return [];
    const summary = this.showGradingFeedback()
      ? this.gradingFeedback().published?.content.summary?.trim()
      : undefined;
    return this.legacyLines().filter(line => line.trim() !== summary && !isFixedPlanSummary(line));
  });

  /**
   * The "Feedback técnico" block, which only repeats the result when the breakdown table already
   * shows it. It stays while the correction loads or fails, when it has no usable result (pending,
   * no compile, error), when it carries findings the table does not show and when the correction
   * has legacy text that nothing else on the page says.
   */
  readonly showTechnical = computed(() => {
    if (!this.breakdown() || !this.correctionData()) return true;
    if (this.correctionLoading() || this.inlinePending() || this.correctionFailure()) return true;
    if (this.technical() !== 'completed' || this.remainingFindings().length > 0) return true;
    return this.unreadLegacyLines().length > 0;
  });
  readonly dimensions = computed(() => {
    const data = this.correctionData();
    return data ? dimensionRows(data) : [];
  });
  /**
   * Attempt whose own correction is read for its grading plan. Motor keeps the criteria of the
   * grade but not their minimums, so when it says a minimum failed (and only then) Practical is
   * asked which criterion it was.
   */
  private readonly planMinimumsTarget = computed(() => {
    const result = this.current();
    return this.effectiveRequiredMinimumsMet() === false && result?.criteria?.length
      ? (this.projectId() ?? undefined)
      : undefined;
  });
  /**
   * Attempt whose own correction is read for its AI criteria: Practical's grading plan can carry an
   * AI criterion the Motor result lacks (still pending or provisional). Teachers only.
   */
  private readonly aiPlanTarget = computed(() => {
    if (!this.isTeacher) return undefined;
    const aiGraded =
      (this.current()?.criteria ?? []).some(
        criterion => criterion.source === 'NON_DETERMINISTIC',
      ) ||
      (this.correctionData()?.gradingPlan?.items ?? []).some(
        item => item.source === 'NON_DETERMINISTIC',
      );
    return aiGraded ? (this.projectId() ?? undefined) : undefined;
  });
  private readonly planCorrection = this.service.latestCorrection(
    computed(() => this.planMinimumsTarget() ?? this.aiPlanTarget()),
  );
  /** How the result was computed: the criteria Motor keeps, else the correction's dimensions. */
  readonly breakdown = computed(() =>
    resultBreakdown(
      this.correctionData(),
      this.current(),
      this.llmCriteria.hasValue() ? (this.llmCriteria.value()?.criteria ?? []) : [],
      this.gradingFeedback().published,
      this.planCorrection.hasValue() ? this.planCorrection.value()?.gradingPlan : null,
    ),
  );
  /** Some AI criterion has no grade yet, so the teacher can ask for another attempt now. */
  readonly canRetryAi = computed(
    () =>
      this.isTeacher &&
      (this.breakdown()?.provisional === true ||
        (this.breakdown()?.rows ?? []).some(row => row.state === 'aiPending')),
  );
  readonly breakdownLoading = computed(
    () =>
      this.llmCriteria.isLoading() ||
      this.studentReviews.isLoading() ||
      this.codeReviews.isLoading(),
  );
  /**
   * Whether the grade comes from fixed rules (bug hunting, completion, SQL) instead of a technical
   * correction. Such an attempt never has one, so its missing correction is not a failed read.
   */
  readonly ruleGraded = computed(
    () => this.inlineAnswer() || this.isSqlChallenge() || !!this.inlineResult(),
  );
  readonly breakdownFailed = computed(
    () => !!this.llmCriteria.error() || (!!this.correctionFailure() && !this.ruleGraded()),
  );
  /** Code-review read failure, kept out of the academic breakdown: the grade stays visible. */
  readonly reviewsFailure = computed(() => {
    const error = this.isTeacher ? this.codeReviews.error() : this.studentReviews.error();
    return error ? readFailure(error) : null;
  });

  reloadReviews(): void {
    if (this.isTeacher) this.codeReviews.reload();
    else this.studentReviews.reload();
  }

  reloadBreakdown(): void {
    this.llmCriteria.reload();
    this.reloadCorrection();
  }
  private readonly accountingApi = inject(AccountingApiService);
  private readonly itemMovements = this.accountingApi.myItemsMovementsResource(() => {
    const result = this.current();
    return !this.isTeacher &&
      this.isLegacyEconomicFallback() &&
      result?.courseId &&
      (result.reservedItems?.length || result.consumedItemIds?.length)
      ? { courseId: result.courseId, size: 100 }
      : undefined;
  });
  private readonly summaryInventory = this.accountingApi.myItemsResource(() => {
    const result = this.current();
    return !this.isTeacher &&
      this.isLegacyEconomicFallback() &&
      (result?.reservedItems?.length || result?.consumedItemIds?.length)
      ? (result?.courseId ?? undefined)
      : undefined;
  });
  readonly itemsStatus = computed<EconomicBlockStatus | null>(() =>
    !this.isTeacher && !this.isLegacyEconomicFallback()
      ? (this.activeBreakdown()?.items?.status ?? null)
      : null,
  );
  readonly breakdownAccountNow = computed(() =>
    !this.isTeacher && !this.isLegacyEconomicFallback()
      ? (this.activeBreakdown()?.accountNow ?? null)
      : null,
  );
  readonly consumedItems = computed(() => {
    if (!this.isTeacher && !this.isLegacyEconomicFallback()) {
      const itemsBlock = this.activeBreakdown()?.items;
      if (itemsBlock?.status !== 'CONFIRMED') return null;
      return spentBreakdownItems(itemsBlock.summary).map(item => {
        const effect = item.itemEffect ?? null;
        return {
          id: item.itemInstanceId,
          art: itemArt(item.itemType ?? undefined, item.maxCharges ?? undefined, {
            shape: item.iconShape ?? undefined,
            variant: item.iconVariant ?? undefined,
          }),
          name: item.itemName,
          nameKey:
            effect && Object.hasOwn(ITEM_RECAP_KINDS, effect)
              ? 'challengeItemRecap.itemNames.' + effect
              : 'challengeItemRecap.itemUsed',
        };
      });
    }
    const result = this.current();
    if (result?.consumedItemIds == null) return null;
    if (result.reservedItems?.length === 0 && result.consumedItemIds.length === 0) return [];
    if (this.isTeacher) {
      if (!result.reservedItems) return null;
      const consumed = result.consumedItemIds.map(id =>
        result.reservedItems?.find(item => item.itemInstanceId === id),
      );
      if (consumed.some(item => !item)) return null;
      return consumed.map(item => {
        const effect = item?.itemEffect ?? null;
        return {
          id: item?.itemInstanceId ?? '',
          art: itemArt(effect ?? undefined),
          name: null,
          nameKey:
            effect && Object.hasOwn(ITEM_RECAP_KINDS, effect)
              ? 'challengeItemRecap.itemNames.' + effect
              : 'challengeItemRecap.itemUsed',
        };
      });
    }
    if (!this.itemMovements.hasValue()) return null;
    const ledger = this.itemMovements.value();
    if (!ledger || ledger.content.length < ledger.totalElements) return null;
    const movements = consumedItemsFromLedger(ledger.content, result.attemptId);
    if (movements.length === 0) return null;
    const inventory = this.summaryInventory.hasValue()
      ? (this.summaryInventory.value()?.items ?? [])
      : [];
    return movements.map(movement => {
      const id = movement.itemInstanceId;
      const reserved = result.reservedItems?.find(item => item.itemInstanceId === id);
      const owned = inventory.find(item => item.itemInstanceId === id);
      const effect = reserved?.itemEffect ?? owned?.itemEffect ?? null;
      const art = owned
        ? itemArt(owned.itemType, owned.maxCharges, {
            shape: owned.iconShape,
            variant: owned.iconVariant,
          })
        : itemArt(movement.itemType, movement.maxCharges);
      return {
        id,
        art,
        name: owned?.itemName ?? movement.itemName ?? null,
        nameKey:
          effect && Object.hasOwn(ITEM_RECAP_KINDS, effect)
            ? 'challengeItemRecap.itemNames.' + effect
            : 'challengeItemRecap.itemUsed',
      };
    });
  });
  readonly summaryConsumedItems = computed(() => {
    const items = this.consumedItems();
    if (!items) return null;
    const reserved = this.current()?.reservedItems ?? [];
    const boosts = this.summaryXpBar().boosts.filter(boost => boost.kind === 'item');
    return items.map(item => {
      const effect = reserved.find(entry => entry.itemInstanceId === item.id)?.itemEffect;
      const icon =
        effect === 'BOOST_XP' ? 'xp-boost' : effect === 'BOOST_COINS' ? 'coins-boost' : null;
      if (!icon) return item;
      const sameEffect = items.filter(other =>
        reserved.some(entry => entry.itemInstanceId === other.id && entry.itemEffect === effect),
      );
      const matches = boosts.filter(boost => boost.icon === icon);
      if (sameEffect.length !== 1 || matches.length !== 1) return item;
      const boost = matches[0];
      return {
        ...item,
        name: boost.name,
        art: { kind: boost.icon, tier: boost.tier, variant: undefined },
      };
    });
  });
  readonly summaryDuration = computed(() => {
    this.i18n.lang();
    const parts = durationParts(this.current()?.resolutionDurationSeconds);
    if (!parts) return null;
    const kind = parts.hours > 0 ? 'hms' : parts.minutes > 0 ? 'ms' : 's';
    return this.i18n.t('attemptResult.attempt.durationFormat.' + kind, { ...parts });
  });
  readonly summaryLimit = computed(() => {
    this.i18n.lang();
    const minutes = this.current()?.timeLimitMinutes;
    if (typeof minutes !== 'number' || !Number.isFinite(minutes) || minutes <= 0) return null;
    const rounded = Math.ceil(minutes);
    return this.i18n.t(
      rounded >= 60
        ? 'attemptResult.attempt.durationFormat.hm'
        : 'attemptResult.attempt.durationFormat.m',
      { hours: Math.floor(rounded / 60), minutes: rounded % 60 },
    );
  });
  readonly coinsStatus = computed<EconomicBlockStatus | null>(() =>
    !this.isTeacher && !this.isLegacyEconomicFallback()
      ? (this.activeBreakdown()?.coins?.status ?? null)
      : null,
  );
  readonly coins = computed(() => {
    if (!this.isTeacher && !this.isLegacyEconomicFallback()) {
      const coinsBlock = this.activeBreakdown()?.coins;
      return coinsBlock?.status === 'CONFIRMED' ? coinsBlock.netAmount : null;
    }
    return toNumber(this.current()?.coins);
  });
  readonly coinBoost = computed(() => {
    const modifier = this.current()?.experienceBreakdown?.modifiers.find(
      item => item.type === 'ITEM_COINS_BOOST',
    );
    return modifier?.type === 'ITEM_COINS_BOOST'
      ? {
          multiplier: this.regional.number(modifier.multiplier, '1.0-2'),
          bonus: this.regional.number(modifier.bonusCoins, '1.0-2'),
        }
      : null;
  });
  readonly maxScore = computed(() => toNumber(this.current()?.maxScore));

  /**
   * The four figures of the result card: grade, time, attempt and delivery. Each reads as a big
   * value with its unit and a small line under it, and keeps that line (a blank one) so the four
   * columns stay level.
   */
  readonly summaryKpis = computed<readonly SummaryKpi[]>(() => {
    this.i18n.lang();
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(`attemptResult.attempt.kpi.${key}`, params);
    const blank = '\u00A0';
    const result = this.current();
    const verdict = result?.verdict ?? null;
    const decided = verdict === 'PASSED' || verdict === 'FAILED';
    const score = this.attemptScore() ?? this.originalScore();
    const minimum = this.breakdown()?.passingThreshold ?? null;
    const minimumText = minimum === null ? null : this.regional.number(minimum, '1.0-2');
    let gradeHint = blank;
    if (decided) {
      const passed = verdict === 'PASSED';
      gradeHint =
        minimumText === null
          ? t(passed ? 'passed' : 'failed')
          : t(passed ? 'passedMin' : 'failedMin', { min: minimumText });
    }

    const parts = durationParts(result?.resolutionDurationSeconds);
    // Hours and minutes are the figure; the seconds go in the line under it.
    let time = { value: '—', unit: '' };
    if (parts) {
      time =
        parts.hours > 0
          ? {
              value: `${parts.hours}:${String(parts.minutes).padStart(2, '0')}`,
              unit: t('unitHours'),
            }
          : parts.minutes > 0
            ? { value: `${parts.minutes}`, unit: t('unitMinutes') }
            : { value: `${parts.seconds}`, unit: t('unitSeconds') };
    }
    const limit = this.summaryLimit();
    const limitHint = limit ? this.i18n.t('attemptResult.summary.ofLimit', { limit }) : null;
    // Under a minute the seconds are already the figure, so they are not repeated under it.
    const secondsHint =
      parts && (parts.hours > 0 || parts.minutes > 0)
        ? t('seconds', { seconds: parts.seconds })
        : null;
    const timeHint = [secondsHint, limitHint].filter(part => part !== null).join(' · ') || blank;

    const used = this.attemptsUsed();
    const left = this.attemptsLeft();
    const total = used !== null && left !== null ? used + left : null;
    const number = this.attemptNumber();
    const submitted = result?.submittedAt ? new Date(result.submittedAt) : null;
    const delivery = submitted && !Number.isNaN(submitted.getTime()) ? submitted : null;

    return [
      {
        key: 'score',
        // The grade after the retry penalty, or, when the history has not it, the original one.
        label: this.i18n.t(
          this.attemptScore() !== null
            ? 'practicalReview.metrics.attempt.label'
            : 'practicalReview.metrics.original.label',
        ),
        value: score === null ? '—' : this.regional.number(score, '1.0-2'),
        of: score === null ? '' : `/ ${this.regional.number(this.maxScore() ?? 100, '1.0-2')}`,
        hint: gradeHint,
        tone: verdict === 'PASSED' ? 'success' : verdict === 'FAILED' ? 'danger' : 'neutral',
      },
      {
        key: 'time',
        label: t('time'),
        value: time.value,
        of: time.unit,
        hint: timeHint,
        tone: 'neutral',
      },
      {
        key: 'attempt',
        label: t('attempt'),
        value: number === null ? '—' : String(number),
        of: total === null ? '' : t('ofTotal', { total }),
        hint: left === null ? blank : left > 0 ? t('leftCount', { count: left }) : t('noneLeft'),
        tone: 'neutral',
      },
      {
        key: 'delivered',
        label: t('delivered'),
        // The whole date as every other date of the screen; the clock goes in the line under it.
        value: delivery ? this.regional.date(delivery) : '—',
        of: '',
        hint: delivery ? t('clock', { time: this.regional.time(delivery) }) : blank,
        tone: 'neutral',
      },
    ];
  });

  /** What the student earned with this attempt; null when there is nothing (or nothing confirmed). */
  readonly earnedXp = computed(() => {
    const xp = this.current()?.experience;
    return typeof xp === 'number' && xp > 0 ? `+${this.regional.number(xp, '1.0-2')} XP` : null;
  });
  readonly earnedCoins = computed(() => {
    const coins = this.coins();
    if (coins === null || coins === 0) return null;
    const formatted = this.regional.number(Math.abs(coins), '1.0-2');
    return coins > 0 ? `+${formatted}` : `−${formatted}`;
  });
  readonly telemetry = computed(() => {
    const data = this.correctionData();
    return data ? telemetryOf(data) : null;
  });
  readonly evaluatedAt = computed(() => this.formatDate(this.correctionData()?.evaluatedAt));

  // ---- header ----
  readonly title = computed(
    () =>
      this.list()?.title ??
      (this.codeChallenge.hasValue() ? this.codeChallenge.value()?.title : undefined) ??
      this.i18n.t('practicalReview.fallbackTitle'),
  );
  readonly attemptNumber = computed(
    () => this.current()?.attemptNumber ?? this.entry()?.attemptNumber ?? null,
  );
  readonly attemptCount = computed(() => this.list()?.attempts.length ?? 0);
  readonly stateKey = computed(() => {
    const current = this.current();
    if (!current) return null;
    return `submissionTracking.states.${trackingState({
      attemptId: current.attemptId,
      challengeId: current.challengeId,
      studentId: '',
      courseId: '',
      attemptNumber: current.attemptNumber,
      status: current.status,
      startedAt: current.startedAt,
      submittedAt: current.submittedAt,
      completedAt: current.completedAt,
      score: current.score,
      effectiveScore: null,
      verdict: current.verdict,
      closureReason: current.closureReason,
      late: false,
    })}`;
  });
  readonly late = computed(() => this.entry()?.late ?? null);

  // ---- metrics ----
  /** Score after the retry penalty; unavailable (null) when the history does not have it. */
  readonly attemptScore = computed(() => this.entry()?.effectiveScore ?? null);
  readonly originalScore = computed(() => this.entry()?.score ?? this.current()?.score ?? null);
  readonly penaltyOriginalScore = computed(() => {
    const effective = this.attemptScore();
    const original = this.originalScore();
    return effective !== null && original !== null && effective !== original
      ? this.regional.number(original, '1.0-2')
      : null;
  });
  readonly countedScore = computed(() =>
    this.progress.hasValue() ? (this.progress.value()?.countedScore ?? null) : null,
  );
  /** From the node's counted attempt when there is one, else from the course progress. */
  readonly attemptsLeft = computed(() => {
    const fromNode = this.counted()?.attemptsLeft;
    if (fromNode !== null && fromNode !== undefined) return fromNode;
    return this.progress.hasValue() ? (this.progress.value()?.attemptsLeft ?? null) : null;
  });
  readonly attemptsUsed = computed(() =>
    this.progress.hasValue() ? (this.progress.value()?.attemptsUsed ?? null) : null,
  );

  // ---- delivery and code ----
  readonly deliveredAt = computed(() => this.formatDate(this.submissionData()?.submittedAt));
  readonly headerSubmittedAt = computed(() => this.formatDate(this.current()?.submittedAt));
  /** The whole commit, for the copy button: the short one is only what the teacher reads. */
  readonly fullSha = computed(() => this.submissionData()?.submittedSha ?? null);
  readonly shortSha = computed(() => this.submissionData()?.submittedSha?.slice(0, 7) ?? null);
  readonly elapsed = computed(() => {
    const ms = this.submissionData()?.elapsedToSubmissionMs;
    return ms === null || ms === undefined ? null : formatDuration(ms);
  });
  private readonly submissionData = computed(() => {
    const value = this.submission.hasValue() ? this.submission.value() : undefined;
    return value?.attemptId === this.attemptId() ? value : undefined;
  });
  readonly filesList = computed<readonly SubmissionFile[]>(() =>
    this.files.hasValue() ? (this.files.value()?.files ?? []) : [],
  );
  readonly selectedPath = linkedSignal<readonly SubmissionFile[], string | null>({
    source: this.filesList,
    computation: files => files[0]?.path ?? null,
  });
  readonly diffData = computed(() => (this.diff.hasValue() ? this.diff.value() : undefined));
  private readonly submissionUnavailable = computed(
    () => this.submissionData()?.filesAvailable === false,
  );
  readonly codeFailure = computed<CodeFailure | null>(() => {
    if (this.submissionUnavailable()) return 'notAvailable';
    const error = this.files.error();
    if (error) return readFailure(error);
    if (this.files.hasValue() && this.filesList().length === 0) return 'noFiles';
    return null;
  });
  /**
   * The composer waits for the files it offers, and a read failure lets the teacher retry. Files
   * not asked for yet (changes view) are not loading: "show more lines" must stay clickable to ask.
   */
  readonly codeState = computed<CodeState>(() =>
    stateOf(this.codeFailure(), this.files.hasValue() || this.files.status() === 'idle'),
  );
  readonly changesFailure = computed<CodeFailure | null>(() => {
    if (this.submissionUnavailable()) return 'notAvailable';
    const error = this.diff.error();
    return error ? readFailure(error) : null;
  });
  readonly changesState = computed<CodeState>(() =>
    stateOf(this.changesFailure(), this.diff.hasValue()),
  );

  readonly announcement = computed(() => {
    this.i18n.lang();
    const key = {
      unavailable: 'practicalReview.states.unavailable.title',
      loading: 'practicalReview.states.loading',
      error: 'practicalReview.states.error.title',
      notCorrected: 'practicalReview.states.notCorrected.title',
      awaitingAi: 'practicalReview.states.awaitingAi.title',
      hidden: 'practicalReview.states.hidden.title',
      lifePending: 'practicalReview.states.lifePending.title',
      lifeUnconfirmed: 'practicalReview.states.lifeUnconfirmed.title',
      ready: 'practicalReview.states.ready',
    }[this.view()];
    return this.i18n.t(key);
  });

  constructor() {
    // A tab opened programmatically (a link, a test, a future shortcut) is visited too.
    effect(() => {
      const id = this.activeTab();
      untracked(() => {
        this.visitedTabs.update(visited => (visited.has(id) ? visited : new Set([...visited, id])));
      });
    });
    // On opening and on moving to another attempt, focus goes to the heading.
    afterRenderEffect(() => {
      this.attemptId();
      this.heading().nativeElement.focus();
    });
    // Only the teacher route touches the shared evidence service. It selects the same attempt as
    // the embedded panel, so the summary is read once for both.
    if (this.isTeacher) {
      effect(() => this.evidence.select(this.attemptId() ?? undefined));
      // The web learns an extension made from the desktop, and the other way round.
      pollEvery(() => this.reviewSessionResource.reload(), { intervalMs: 30_000 });
      // Keep the last valid status through a failed poll: hiding the bar or resetting the warning
      // for 30 seconds made the same expiry warn twice.
      effect(() => {
        if (this.reviewSessionResource.status() === 'error') return;
        const status = this.reviewSessionResource.value();
        if (status === undefined) return;
        const attemptId = this.attemptId();
        untracked(() => this.lastReviewSession.set(status === null ? null : { attemptId, status }));
      });
      effect(() => {
        const active = this.reviewSessionStatus()?.active === true;
        untracked(() => this.syncSessionClock(active));
      });
      this.destroyRef.onDestroy(() => this.syncSessionClock(false));
      effect(() => {
        const status = this.reviewSessionStatus();
        const now = this.reviewSessionNow();
        untracked(() => this.warnExpiringReview(status, now));
      });
    }
    // Connects review breadcrumbs to the course hierarchy (grades, tracking, or attempts)
    // instead of referencing the challenge catalog.
    inject(BreadcrumbService).bindParentCrumb(() => this.parentCrumb());
  }

  retryLifeOutcome(): void {
    this.lifeOutcomeReloadNonce.update(value => value + 1);
  }

  /** Starts or stops the countdown with the live session, so an idle page has no timer. */
  private syncSessionClock(active: boolean): void {
    if (active && this.sessionClock === undefined) {
      this.sessionClock = setInterval(() => this.reviewSessionNow.set(Date.now()), 1_000);
    } else if (!active && this.sessionClock !== undefined) {
      clearInterval(this.sessionClock);
      this.sessionClock = undefined;
    }
  }

  /** Asks for one more hour of desktop review; the screen tells its own failure. */
  extendReviewSession(): void {
    const attemptId = this.attemptId();
    if (!attemptId || this.extendingReviewSession()) return;
    this.extendingReviewSession.set(true);
    this.reviewPackages
      .extendReviewSession(attemptId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: status => {
          this.extendingReviewSession.set(false);
          this.reviewSessionResource.set(status);
          this.toast.success(this.i18n.t('practicalReview.reviewSession.extended'));
        },
        error: (error: unknown) => {
          this.extendingReviewSession.set(false);
          const action = this.i18n.t('practicalReview.reviewSession.extendAction');
          this.toast.error(
            this.i18n.t('practicalReview.reviewSession.extendErrorTitle'),
            describeWriteHttpError(this.i18n, error, action) ??
              this.i18n.t('practicalReview.reviewSession.extendFailed'),
          );
        },
      });
  }

  /**
   * Tells the last-minutes warning once per expiry, with the real remaining minutes. The bar keeps
   * counting down inside the delivery package; the toast is only the nudge, it carries no action.
   */
  private warnExpiringReview(status: AttemptReviewSessionStatus | null, now: number): void {
    if (status === null || !status.active || status.expiresAt === null) {
      this.warnedSessionExpiry = null;
      return;
    }
    const expires = Date.parse(status.expiresAt);
    if (Number.isNaN(expires) || now >= expires) return;
    const lastMinutes = 15 * 60 * 1_000;
    const opens = status.extendableAt === null ? Number.NaN : Date.parse(status.extendableAt);
    const opensAt = Number.isNaN(opens) ? expires - lastMinutes : opens;
    if (now < opensAt) {
      this.warnedSessionExpiry = null;
      return;
    }
    if (this.warnedSessionExpiry === status.expiresAt) return;
    this.warnedSessionExpiry = status.expiresAt;
    const minutes = Math.max(1, Math.ceil((expires - now) / 60_000));
    const key = status.canExtend
      ? 'practicalReview.reviewSession.warning'
      : 'practicalReview.reviewSession.warningNoExtend';
    this.toast.show('warning', this.i18n.t(key, { minutes }), undefined, 3_000);
  }

  reloadResult(): void {
    this.service.clearCache();
    this.retryLifeOutcome();
    this.review.reload();
    this.attempts.reload();
    this.teacherAttempts.reload();
    this.progress.reload();
    this.countedAttempt.reload();
    this.submission.reload();
    this.aiEvaluation.reload();
    this.aiUsageFeedback.reload();
    this.retryRefactoringCorrection();
  }

  /** Motor reads the correction again from Practical when the review is read again. */
  reloadCorrection(): void {
    this.service.clearCache();
    this.review.reload();
    this.retryRefactoringCorrection();
  }

  reloadFiles(): void {
    this.service.clearCache();
    this.files.reload();
  }

  reloadDiff(): void {
    this.service.clearCache();
    this.diff.reload();
  }

  selectFile(path: string): void {
    this.selectedPath.set(path);
  }

  /**
   * Whether the code viewer is rendered for the teacher with comments on: a Git delivery, not an
   * inline answer or an SQL one. It mirrors the branches of the technical panel.
   */
  readonly codeCommentable = computed(() => this.isTeacher && this.codeViewable());
  /**
   * Whether the code tab renders the viewer for whoever reads: a Git delivery, not an inline
   * answer or an SQL one. Students get the published comments there too.
   */
  readonly codeViewable = computed(
    () =>
      !this.codeChallenge.isLoading() &&
      !this.inlineDelivery() &&
      !this.sqlModePending() &&
      this.sqlModeFailure() === null &&
      !this.sqlInlineDelivery() &&
      !this.sqlGitWithoutDelivery(),
  );
  /** The line the viewer opens a comment composer on; `seq` makes each request new. */
  readonly codeCommentTarget = signal<{
    readonly path: string;
    readonly line: number;
    readonly seq: number;
    readonly mode: 'compose' | 'reveal';
  } | null>(null);
  private codeCommentSeq = 0;
  /** The inline comments of the attempt, for the links of the feedback texts. */
  readonly codeComments = computed<readonly CodeCommentRef[]>(() => {
    const list = this.reviewList();
    if (!list) return [];
    const toRef = (
      comment: { path: string; startLine: number; endLine: number; body: string },
      draft: boolean,
    ): CodeCommentRef => ({
      path: comment.path,
      startLine: comment.startLine,
      endLine: comment.endLine,
      body: comment.body,
      draft,
    });
    return [
      ...list.published.flatMap(round => round.comments.map(comment => toRef(comment, false))),
      ...(list.draft?.comments ?? []).map(comment => toRef(comment, true)),
    ];
  });
  /** A request from the rubric that waits for the file list to be read. */
  private readonly pendingCodeComment = signal<{
    readonly path: string;
    readonly line: number | null;
    readonly mode: 'compose' | 'reveal';
  } | null>(null);

  /** From the rubric: opens the code tab on the files view and, for a finding, its file and line with the composer. */
  commentCodeFrom(request: { readonly path: string; readonly line: number | null }): void {
    this.selectTab('technical');
    this.codeView.set('files');
    this.filesNeeded.set(true);
    this.pendingCodeComment.set({ ...request, mode: 'compose' });
  }

  /** From a link in a feedback text: shows the teacher's comment at that line in the code. */
  openCodeComment(request: { readonly path: string; readonly line: number }): void {
    this.selectTab('technical');
    this.codeView.set('files');
    this.filesNeeded.set(true);
    this.pendingCodeComment.set({ ...request, mode: 'reveal' });
  }

  /** Resolves the pending request once the file list is read, matching a path by its suffix. */
  private readonly resolveCodeComment = effect(() => {
    const request = this.pendingCodeComment();
    const files = this.filesList();
    if (!request || files.length === 0) return;
    untracked(() => {
      this.pendingCodeComment.set(null);
      const path = this.resolveSubmissionPath(request.path, files);
      if (path === null) return;
      this.selectFile(path);
      if (request.line !== null) {
        this.codeCommentTarget.set({
          path,
          line: request.line,
          seq: ++this.codeCommentSeq,
          mode: request.mode,
        });
      }
    });
  });

  /** The submitted file a finding's path names: the same path, or one that ends the other. */
  private resolveSubmissionPath(raw: string, files: readonly SubmissionFile[]): string | null {
    const paths = files.map(file => file.path);
    return (
      paths.find(path => path === raw) ??
      paths.find(path => path.endsWith('/' + raw)) ??
      paths.find(path => raw.endsWith('/' + path)) ??
      null
    );
  }

  private formatDate(value: string | null | undefined): string | null {
    if (!value) return null;
    const parsed = new Date(value);
    return Number.isNaN(parsed.getTime()) ? null : this.regional.dateTime(parsed);
  }
}
