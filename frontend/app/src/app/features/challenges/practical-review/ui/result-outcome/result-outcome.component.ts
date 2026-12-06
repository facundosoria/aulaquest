import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterEveryRender,
  afterRenderEffect,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
  viewChildren,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericIcon,
  GenericInput,
  GenericItemIcon,
  GenericSkeleton,
  GenericSpinner,
  GenericStatusIcon,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nParams, I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';

import { PRACTICAL_REVIEW_HELP_TOPICS } from '../../help-topics';
import { BreakdownRow, ResultBreakdown } from '../../data-access/attempt-feedback.rules';
import {
  FeedbackAckSnapshot,
  GradeCorrection,
  RectificationPublicationRequest,
  ScoreAckSnapshot,
} from '../../data-access/code-review.models';
import {
  ExperienceModifier,
  MotorExperienceBreakdown,
  isStreakBonus,
  isStreakBoost,
} from '../../data-access/attempt-feedback.models';
import { buildOutcomeXpBar, formatSignedOutcomeXp } from '../../data-access/xp-bar.rules';
import { parseQuality } from '../../data-access/grade-adjustment.rules';
import {
  RectificationPublishDecision,
  RectificationPublishModalComponent,
} from '../rectification-publish-modal/rectification-publish-modal.component';
import {
  CodeCommentRef,
  ResultBreakdownComponent,
} from '../result-breakdown/result-breakdown.component';
import { XpBarComponent, XpBarTarget } from '../xp-bar/xp-bar.component';

/** Stands for the grade while the sentence of the row is split around it. */
const PROMPT_MARK = '@@grade@@';

/** Prefix of every text of the card. */
const KEY = 'practicalReview.outcome';

/** Which sections start open for each verdict; the person can still fold them. */
const INITIAL_OPEN: Readonly<Record<'passed' | 'failed', { criteria: boolean; boosts: boolean }>> =
  {
    passed: { criteria: true, boosts: true },
    failed: { criteria: true, boosts: false },
  };

/** One signed adjustment or bonus modifier from the backend ledger. */
/** Symbol of a modifier line: its kind, or the direction of its XP. */
type AdjustmentIcon = 'undo' | 'heart-empty' | 'arrow-down' | 'trending-up';

interface AdjustmentView {
  readonly id: string;
  readonly icon: AdjustmentIcon;
  readonly label: string;
  readonly xp: number;
  readonly xpText: string;
}

/**
 * How the attempt ended, in one card: the verdict, the result, the reward and the coins, the XP
 * bar where each criterion and each boost is a segment, and two sections that open in place (the
 * criteria and the boosts). Every number is the backend's.
 */
@Component({
  selector: 'app-result-outcome',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericIcon,
    GenericInput,
    GenericItemIcon,
    GenericSkeleton,
    GenericSpinner,
    GenericStatusIcon,
    HelpHintComponent,
    RectificationPublishModalComponent,
    ResultBreakdownComponent,
    TPipe,
    XpBarComponent,
  ],
  templateUrl: './result-outcome.component.html',
  styleUrl: './result-outcome.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ResultOutcomeComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);
  private readonly hostElement = inject(ElementRef) as ElementRef<HTMLElement>;

  /** Draws the section of the AI-use evaluation, whose texts the host projects into it. */
  readonly aiEvaluation = input(false);
  readonly teacherPreview = input(false);
  /** The code can be commented from here (a teacher with a reviewable repository). */
  readonly codeCommentable = input(false);
  /** A feedback link can open the code tab (teacher or student). */
  readonly codeViewable = input(false);
  /** Every inline comment of the attempt, to link from a feedback text. */
  readonly codeComments = input<readonly CodeCommentRef[]>([]);
  readonly aiOpen = signal(true);
  protected readonly help = PRACTICAL_REVIEW_HELP_TOPICS;

  readonly breakdown = input<ResultBreakdown | null>(null);
  readonly verdict = input<string | null>(null);
  readonly score = input<number | null>(null);
  readonly maxScore = input<number | null>(null);
  readonly experience = input<number | null>(null);
  readonly rewardsSuppressionReason = input<string | null>(null);
  readonly maxExperience = input<number | null>(null);
  readonly coins = input<number | null>(null);
  readonly experienceBreakdown = input<MotorExperienceBreakdown | null>(null);
  readonly rectified = input(false);
  readonly expectedRevision = input<number | null>(null);
  readonly rectificationBusy = input(false);
  readonly feedbackBusy = input(false);
  readonly criteriaEditingDisabled = input(false);
  readonly editableFeedbackIds = input<readonly string[]>([]);
  readonly rectificationReset = input(0);
  readonly acknowledgedScores = input<ScoreAckSnapshot | null>(null);
  readonly acknowledgedFeedback = input<FeedbackAckSnapshot | null>(null);
  /** The teacher published the saved rubric edits. */
  readonly publicationRequested = output<RectificationPublicationRequest>();
  /** A link in a feedback text asks to show its comment in the code. */
  readonly codeCommentOpen = output<{ readonly path: string; readonly line: number }>();
  /** The teacher asks to comment the code at a finding's file and line. */
  readonly codeCommentRequest = output<{
    readonly path: string;
    readonly line: number | null;
  }>();
  /** Motor is processing a rectification: the criteria say so while it lasts. */
  readonly rectificationPending = input(false);
  readonly editableChange = output<boolean>();
  /** The global grade the professor set over the automatic one; null when there is none. */
  readonly gradeCorrection = input<GradeCorrection | null>(null);
  /** The teacher may fix the grade: the same condition that enables the global adjustment. */
  readonly canCorrectGrade = input(false);
  /** Whether the attempt met the required minimums of its plan; null when it has no such fact. */
  readonly requiredMinimumsMet = input<boolean | null>(null);
  /** The grade in force waived the minimums. */
  readonly minimumsWaived = input(false);
  /** The grade in force is the automatic 0 of the integrity sanction. */
  readonly integritySanction = input(false);
  readonly originalCriteriaTotal = computed(() => {
    const result = this.breakdown();
    if (!this.rectified() || result?.kind !== 'criteria' || this.maxScore() !== 100) return null;
    const rows = result.rows.filter(row => row.state !== 'notApplicable' && row.weight !== 0);
    if (
      !rows.length ||
      rows.some(
        row =>
          row.state !== 'graded' ||
          (row.originalContribution ?? row.contribution) === null ||
          row.weight === null,
      )
    )
      return null;
    const weight = rows.reduce((total, row) => total + (row.weight ?? 0), 0);
    if (Math.abs(weight - 100) > 0.1) return null;
    return (
      Math.round(
        rows.reduce(
          (total, row) => total + (row.originalContribution ?? row.contribution ?? 0),
          0,
        ) * 100,
      ) / 100
    );
  });
  readonly breakdownFooterTotal = computed(() => {
    const result = this.breakdown();
    if (!result) return null;
    const hasRectifiedRows = result.rows.some(
      row => row.originalContribution != null || row.originalScore != null,
    );
    return hasRectifiedRows ? null : this.originalCriteriaTotal();
  });
  readonly breakdownLoading = input(false);
  readonly breakdownFailed = input(false);
  readonly ruleGraded = input(false);
  readonly labelsLoading = input(false);
  readonly labelsFailed = input(false);
  /** Reproduces the bar animation when the review tab comes into view. */
  readonly animationActive = input(false);
  /** Changes when a new attempt loads so the bar animation replays cleanly. */
  readonly animationKey = input<string | null>(null);
  /** Target criterion or boost requested when navigating from the Summary tab's XP bar. */
  readonly pendingTarget = input<(XpBarTarget & { readonly seq: number }) | null>(null);
  readonly retryBreakdown = output<void>();
  readonly retryLabels = output<void>();

  readonly selectedCriterionId = signal<string | null>(null);
  readonly markedCriterionId = signal<string | null>(null);
  readonly activeBoostId = signal<string | null>(null);
  private readonly activeBoostRequest = signal<{ id: string; seq: number } | null>(null);
  readonly focusRowRequest = signal<{ id: string; seq: number } | null>(null);
  private focusSeq = 0;

  private readonly criteriaSection = viewChild<ElementRef<HTMLElement>>('criteriaSection');
  private readonly boostItems = viewChildren<ElementRef<HTMLLIElement>>('boostItem');
  private readonly adjustmentList = viewChild<ElementRef<HTMLElement>>('adjustmentList');
  private readonly adjustmentsRequest = signal<number | null>(null);
  private pendingEditFocus = false;
  private pendingFinalFocus = false;
  private pendingRowFocus = false;

  constructor() {
    effect(() => {
      this.editableChange.emit(this.canStartGlobalEdit());
    });
  }

  /**
   * Scrolls the criteria section to the top and takes the focus to the first criterion when editing starts: its editable mini achievement bar
   * in the table cell, or, when the bars are disabled, the first control of its opened editor, or
   * its row toggle. The final grade never takes it.
   */
  private readonly focusFirstRowEffect = afterEveryRender(() => {
    if (!this.pendingRowFocus) return;
    const host = this.hostElement.nativeElement;
    // The first criterion (opened ready to edit) gets the focus, never the final grade.
    const firstDetail = host.querySelector<HTMLElement>(
      'app-result-breakdown .detail-row .criterion-preview',
    );
    const target =
      host.querySelector<HTMLElement>(
        'app-result-breakdown .mini.is-editable[role="slider"][tabindex="0"]',
      ) ??
      firstDetail?.querySelector<HTMLElement>('textarea:not(:disabled)') ??
      firstDetail?.querySelector<HTMLElement>('[role="slider"][tabindex="0"]') ??
      host.querySelector<HTMLElement>('app-result-breakdown .row-toggle');
    if (!target) return;
    this.pendingRowFocus = false;
    const reduced =
      typeof window !== 'undefined' &&
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    this.criteriaSection()?.nativeElement.scrollIntoView?.({
      block: 'start',
      behavior: reduced ? 'auto' : 'smooth',
    });
    target.focus?.({ preventScroll: true });
  });

  private readonly focusFinalGradeEffect = afterEveryRender(() => {
    if (!this.pendingFinalFocus) return;
    const input =
      this.hostElement.nativeElement.querySelector<HTMLInputElement>('.minimal-grade input');
    if (!input) return;
    this.pendingFinalFocus = false;
    const reduced =
      typeof window !== 'undefined' &&
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    input.scrollIntoView?.({ block: 'center', behavior: reduced ? 'auto' : 'smooth' });
    input.focus?.({ preventScroll: true });
  });

  private readonly focusEditedCriteriaEffect = afterEveryRender(() => {
    if (!this.pendingEditFocus) return;
    this.pendingEditFocus = false;
    const section = this.criteriaSection()?.nativeElement;
    if (section) {
      const reduced =
        typeof window !== 'undefined' &&
        window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
      section.scrollIntoView?.({ block: 'start', behavior: reduced ? 'auto' : 'smooth' });
    }
    const host = this.hostElement.nativeElement;
    const banner = host.querySelector<HTMLElement>('.editing-banner');
    if (banner) {
      banner.focus?.({ preventScroll: true });
      return;
    }
    const firstToggle = host.querySelector<HTMLElement>('app-result-breakdown .row-toggle');
    firstToggle?.focus?.({ preventScroll: true });
  });
  private readonly scrollToBoostEffect = afterRenderEffect(() => {
    const request = this.activeBoostRequest();
    if (!request) return;
    const item = this.boostItems().find(
      el => el.nativeElement.dataset['boostId'] === request.id,
    )?.nativeElement;
    if (!item) return;
    const reduced =
      typeof window !== 'undefined' &&
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    item.scrollIntoView?.({ behavior: reduced ? 'auto' : 'smooth', block: 'start' });
    item.focus?.({ preventScroll: true });
  });

  private readonly scrollToAdjustmentsEffect = afterRenderEffect(() => {
    if (this.adjustmentsRequest() === null) return;
    const list = this.adjustmentList()?.nativeElement;
    if (!list) return;
    const reduced =
      typeof window !== 'undefined' &&
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    list.scrollIntoView?.({ behavior: reduced ? 'auto' : 'smooth', block: 'start' });
    list.focus?.({ preventScroll: true });
  });

  private readonly attemptResetEffect = effect(() => {
    this.animationKey();
    this.selectedCriterionId.set(null);
    this.markedCriterionId.set(null);
    this.activeBoostId.set(null);
    this.activeBoostRequest.set(null);
    this.adjustmentsRequest.set(null);
    this.focusRowRequest.set(null);
  });

  private readonly pendingTargetEffect = effect(() => {
    const target = this.pendingTarget();
    if (!target) return;
    this.onSegmentActivated({ id: target.id, kind: target.kind });
  });

  /** Text of a zero reward: why the Motor suppressed it, or the plain "no XP" when it did not say. */
  readonly noExperienceKey = computed(() => {
    if (this.experience() === 0) {
      const reason = this.rewardsSuppressionReason();
      if (reason === 'ALREADY_APPROVED') return 'attemptResult.reward.xp.alreadyApproved';
      if (reason === 'IDE_TUTORIAL') return 'attemptResult.reward.xp.ideTutorial';
    }
    return 'practicalReview.resultSummary.noExperience';
  });
  readonly passed = computed(() => this.verdict() === 'PASSED');
  readonly failed = computed(() => this.verdict() === 'FAILED');

  readonly criteriaOpen = linkedSignal<boolean, boolean>({
    source: this.passed,
    computation: passed => INITIAL_OPEN[passed ? 'passed' : 'failed'].criteria,
  });
  readonly boostsOpen = linkedSignal<boolean, boolean>({
    source: this.passed,
    computation: passed => INITIAL_OPEN[passed ? 'passed' : 'failed'].boosts,
  });

  private readonly visibleRows = computed<readonly BreakdownRow[]>(() =>
    (this.breakdown()?.rows ?? []).filter(row => row.state !== 'notApplicable' && row.weight !== 0),
  );

  readonly startEditingRequest = signal(0);
  readonly editingSessionOpen = signal(false);

  readonly canStartGlobalEdit = computed(() => {
    if (!this.teacherPreview()) return false;
    const result = this.breakdown();
    if (!result) return false;
    const feedbackIds = this.editableFeedbackIds();
    return this.visibleRows().some(row => {
      const canScore =
        !this.criteriaEditingDisabled() &&
        row.weight !== null &&
        row.weight > 0 &&
        row.score !== null;
      const canFeedback = result.kind === 'criteria' && feedbackIds.includes(row.id);
      return canScore || canFeedback;
    });
  });

  onStartGlobalEdit(): void {
    if (this.rectificationBusy() || this.feedbackBusy() || !this.canStartGlobalEdit()) return;
    this.criteriaOpen.set(true);
    this.startEditingRequest.update(n => n + 1);
  }

  /**
   * The single row that invites the teacher to fix the grade, whether the automatic one is in force
   * or the teacher already fixed it. It leaves its place to the editing of the rubric.
   */
  readonly correctionPromptVisible = computed(
    () => this.canCorrectGrade() && !this.editingSessionOpen() && this.score() !== null,
  );
  /** The sentence of the row around the grade, which is shown in bold. */
  readonly promptParts = computed(() => {
    this.i18n.lang();
    const key =
      this.gradeCorrection() !== null || this.rectified()
        ? 'practicalReview.outcome.gradeCorrection.promptCorrected'
        : 'practicalReview.outcome.gradeCorrection.prompt';
    const [before = '', after = ''] = this.i18n.t(key, { score: PROMPT_MARK }).split(PROMPT_MARK);
    return { before, after };
  });
  readonly aiGrade = computed(() => this.gradeCorrection()?.original ?? this.score());
  readonly originalText = computed(() => {
    const original = this.gradeCorrection()?.original ?? null;
    return original === null ? null : this.regional.number(original, '1.0-2');
  });
  readonly passingThreshold = computed(() => this.breakdown()?.passingThreshold ?? null);

  /** The minimal editor of the final grade, for attempts whose criteria cannot be edited. */
  readonly minimalBusy = computed(
    () => this.rectificationBusy() || this.feedbackBusy() || this.rectificationPending(),
  );
  readonly minimalOpen = linkedSignal<number, boolean>({
    source: () => this.rectificationReset(),
    computation: () => false,
  });
  readonly minimalText = linkedSignal<number, string>({
    source: () => this.rectificationReset(),
    computation: () => '',
  });
  readonly minimalPublishOpen = signal(false);
  readonly minimalGrade = computed(() => parseQuality(this.minimalText()));
  readonly minimalError = computed(() =>
    this.minimalText().trim() === '' || this.minimalGrade() !== null
      ? ''
      : this.i18n.t('practicalReview.code.review.grade.errors.quality.invalid'),
  );
  readonly minimalBelowMinimum = computed(() => {
    const grade = this.minimalGrade();
    const threshold = this.passingThreshold();
    return grade !== null && threshold !== null && grade < threshold;
  });
  readonly minimalSummary = computed<readonly string[]>(() => {
    const grade = this.minimalGrade();
    return grade === null
      ? []
      : [
          this.i18n.t('practicalReview.code.review.rectification.summaryDirect', {
            score: this.regional.number(grade, '1.0-2'),
          }),
        ];
  });

  /**
   * Fixes the grade: it enters the editing of the rubric with its first editable row focused, or, when
   * the attempt has no criteria to edit, opens the minimal editor of the final grade in its place.
   */
  onCorrectGrade(): void {
    if (!this.canCorrectGrade() || this.minimalBusy()) return;
    if (!this.canStartGlobalEdit()) {
      this.pendingFinalFocus = true;
      this.minimalOpen.set(true);
      return;
    }
    this.pendingRowFocus = true;
    this.criteriaOpen.set(true);
    if (!this.editingSessionOpen()) this.onStartGlobalEdit();
  }

  cancelMinimal(): void {
    if (this.minimalBusy()) return;
    this.minimalOpen.set(false);
    this.minimalText.set('');
  }

  requestMinimalPublish(): void {
    if (this.minimalBusy() || this.minimalGrade() === null) return;
    this.minimalPublishOpen.set(true);
  }

  publishMinimal(decision: RectificationPublishDecision): void {
    const quality = this.minimalGrade();
    this.minimalPublishOpen.set(false);
    if (quality === null) return;
    this.publicationRequested.emit({
      adjustment: null,
      globalGrade: {
        quality,
        reason: decision.reason,
        ...(decision.minimumsWaived ? { minimumsWaived: true as const } : {}),
      },
      criterionFeedback: {},
    });
  }

  readonly verdictLabel = computed(() => {
    this.i18n.lang();
    const key = this.passed() ? 'passed' : this.failed() ? 'failed' : 'pending';
    return this.t(`verdict.${key}`);
  });

  readonly criteriaHelpSteps = computed<readonly string[]>(() => {
    this.i18n.lang();
    const steps = [this.i18n.t('practicalReview.resultBreakdown.hint')];
    if ((this.experienceBreakdown()?.rows?.length ?? 0) > 0) {
      steps.push(this.i18n.t('practicalReview.resultBreakdown.xpExact'));
    }
    return steps;
  });

  readonly resultText = computed(() => {
    const score = this.score() ?? this.breakdown()?.total ?? null;
    return score === null ? null : this.regional.number(score, '1.0-1');
  });

  readonly maxScoreText = computed(() => this.regional.number(this.maxScore() ?? 100, '1.0-0'));

  readonly experienceText = computed(() => {
    const value = this.awardedExperience();
    return value === null || value <= 0 ? null : `+${this.formatXp(value)}`;
  });

  readonly experienceUnknown = computed(() => this.awardedExperience() === null);

  readonly coinsText = computed(() => {
    const coins = this.coins();
    if (coins === null || coins === 0) return null;
    const formatted = this.regional.number(Math.abs(coins), '1.0-0');
    return coins > 0 ? `+${formatted}` : `−${formatted}`;
  });

  /** The backend's final award: the result field, else the breakdown total. */
  private readonly awardedExperience = computed<number | null>(() => {
    const experience = this.experience();
    if (experience !== null) return experience;
    return this.experienceBreakdown()?.totalAwarded ?? null;
  });

  private readonly belowMinimumRows = computed(() =>
    this.visibleRows().filter(row => row.belowMinimum),
  );

  private readonly minimumRows = computed(() =>
    this.visibleRows().filter(row => row.minimum !== null),
  );

  readonly criteriaSummary = computed(() => {
    this.i18n.lang();
    const rows = this.visibleRows();
    if (this.failed()) {
      return this.t('criteria.below', {
        below: this.regional.number(this.belowMinimumRows().length, '1.0-0'),
        total: this.regional.number(this.minimumRows().length || rows.length, '1.0-0'),
      });
    }
    if (this.minimumRows().length === 0) {
      return this.t('criteria.count', { count: this.regional.number(rows.length, '1.0-0') });
    }
    return this.t('criteria.over', {
      met: this.regional.number(
        this.minimumRows().length - this.belowMinimumRows().length,
        '1.0-0',
      ),
      total: this.regional.number(this.minimumRows().length, '1.0-0'),
    });
  });

  readonly criteriaSubtotal = computed(() => {
    this.i18n.lang();
    if (this.failed()) {
      const score = this.resultText();
      return score === null
        ? null
        : this.t('criteria.scoreTotal', { score, max: this.maxScoreText() });
    }
    const xp = this.criteriaXp();
    return xp === null ? null : this.t('criteria.xpTotal', { xp: this.formatXp(xp) });
  });

  private readonly xpBarModel = computed(() => {
    this.i18n.lang();
    return buildOutcomeXpBar({
      breakdown: this.breakdown(),
      verdict: this.verdict(),
      experience: this.experience(),
      experienceBreakdown: this.experienceBreakdown(),
      maxExperience: this.maxExperience(),
      i18n: this.i18n,
      regional: this.regional,
    });
  });

  /** Sum of the per-criterion XP the backend split; null if any visible row lacks an entry. */
  private readonly criteriaXp = computed<number | null>(() => this.xpBarModel().criteriaXp);
  readonly boosts = computed(() => this.xpBarModel().boosts);
  readonly otherModifiers = computed(() => this.xpBarModel().otherModifiers);
  readonly exactBarMatch = computed(() => this.xpBarModel().exactBarMatch);
  readonly rewardDiscrepancy = computed(() => this.xpBarModel().discrepancy);
  readonly segments = computed(() => this.xpBarModel().segments);
  readonly barGroups = computed(() => this.xpBarModel().groups);
  readonly fillPercent = computed(() => this.xpBarModel().fillPercent);
  readonly penalty = computed(() => this.xpBarModel().penalty);
  readonly barAria = computed(() => this.xpBarModel().ariaLabel);

  private readonly hasUnappliedBoostModifier = computed(() =>
    (this.experienceBreakdown()?.modifiers ?? []).some(
      modifier =>
        (modifier.type === 'ITEM_XP_BOOST' ||
          modifier.type === 'ITEM_COINS_BOOST' ||
          isStreakBoost(modifier) ||
          isStreakBonus(modifier)) &&
        modifier.bonusXp === 0 &&
        (!('bonusCoins' in modifier) || modifier.bonusCoins <= 0),
    ),
  );

  readonly boostsLocked = computed(
    () => this.failed() && this.boosts().length === 0 && this.adjustmentLines().length === 0,
  );

  readonly adjustmentLines = computed<AdjustmentView[]>(() => {
    this.i18n.lang();
    return this.otherModifiers().map((modifier, index) => ({
      id: `${modifier.type}-${index}`,
      icon: this.modifierIcon(modifier),
      label: this.modifierLabel(modifier),
      xp: modifier.bonusXp,
      xpText: this.signedXp(modifier.bonusXp),
    }));
  });

  readonly modifiersNetNegative = computed(() => {
    const boostsXp = this.boosts().reduce((sum, boost) => sum + boost.xp, 0);
    const adjustmentsXp = this.adjustmentLines().reduce((sum, item) => sum + item.xp, 0);
    return boostsXp + adjustmentsXp < 0;
  });

  readonly boostSubtotal = computed(() => {
    const boosts = this.boosts();
    const adjustments = this.adjustmentLines();
    if (boosts.length === 0 && adjustments.length === 0) return this.failed() ? '—' : null;
    const boostsXp = boosts.reduce((sum, boost) => sum + boost.xp, 0);
    const adjustmentsXp = adjustments.reduce((sum, item) => sum + item.xp, 0);
    const net = boostsXp + adjustmentsXp;
    if (net === 0) {
      return adjustments.length > 0 ? `${this.formatXp(0)} XP` : null;
    }
    return `${this.signedXp(net)} XP`;
  });

  readonly boostsSummary = computed(() => {
    this.i18n.lang();
    const count = this.boosts().length + this.adjustmentLines().length;
    if (count > 0) {
      return this.t(count === 1 ? 'boosts.activeOne' : 'boosts.activeMany', {
        count: this.regional.number(count, '1.0-0'),
      });
    }
    if (this.failed()) {
      return this.t(
        this.hasUnappliedBoostModifier() ? 'boosts.notAppliedFailed' : 'boosts.lockedFailed',
      );
    }
    return this.t('boosts.none');
  });

  /** "60 XP de criterios + 40 XP de boosts = 100 XP", only when it matches the backend total. */
  readonly rewardFormula = computed(() => {
    this.i18n.lang();
    if (!this.exactBarMatch()) return null;
    const criteria = this.criteriaXp();
    const total = this.awardedExperience();
    if (criteria === null || total === null) return null;
    const boosts = this.boosts().reduce((sum, boost) => sum + boost.xp, 0);
    const adjustments = this.adjustmentLines().reduce((sum, item) => sum + item.xp, 0);
    const adjSign = adjustments < 0 ? '−' : '+';
    const adjAbs = this.formatXp(Math.abs(adjustments));
    const totalText = this.formatXp(total);
    if (boosts === 0 && adjustments === 0) {
      return this.t('boosts.formulaNoBoosts', {
        criteria: this.formatXp(criteria),
        total: totalText,
      });
    }
    if (boosts === 0) {
      return this.t('boosts.formulaAdjustment', {
        criteria: this.formatXp(criteria),
        sign: adjSign,
        adjustments: adjAbs,
        total: totalText,
      });
    }
    if (adjustments === 0) {
      return this.t('boosts.formula', {
        criteria: this.formatXp(criteria),
        boosts: this.formatXp(boosts),
        total: totalText,
      });
    }
    return this.t('boosts.formulaBoostsAdjustment', {
      criteria: this.formatXp(criteria),
      boosts: this.formatXp(boosts),
      sign: adjSign,
      adjustments: adjAbs,
      total: totalText,
    });
  });

  onSegmentActivated(target: XpBarTarget): void {
    if (target.kind === 'adjustments') {
      this.boostsOpen.set(true);
      this.selectedCriterionId.set(null);
      this.markedCriterionId.set(null);
      this.activeBoostId.set(null);
      this.activeBoostRequest.set(null);
      this.adjustmentsRequest.set(++this.focusSeq);
      return;
    }
    if (target.kind === 'boost') {
      this.boostsOpen.set(true);
      this.selectedCriterionId.set(null);
      this.markedCriterionId.set(null);
      this.activeBoostId.set(target.id);
      this.activeBoostRequest.set({ id: target.id, seq: ++this.focusSeq });
      return;
    }
    this.criteriaOpen.set(true);
    this.activeBoostId.set(null);
    this.activeBoostRequest.set(null);
    this.adjustmentsRequest.set(null);
    this.selectedCriterionId.set(null);
    this.markedCriterionId.set(target.id);
    this.focusRowRequest.set({ id: target.id, seq: ++this.focusSeq });
  }

  onCriterionToggled(rowId: string | null): void {
    this.selectedCriterionId.set(rowId);
    this.markedCriterionId.set(rowId);
  }

  private modifierIcon(modifier: ExperienceModifier): AdjustmentIcon {
    if (modifier.type === 'RETRY_PENALTY') return 'undo';
    if (modifier.type === 'LIFE_LOSS_PENALTY') return 'heart-empty';
    return modifier.bonusXp < 0 ? 'arrow-down' : 'trending-up';
  }

  private modifierLabel(modifier: ExperienceModifier): string {
    const delta = this.signedXp(modifier.bonusXp);
    const count = (value: number): string => this.regional.number(value, '1.0-0');
    switch (modifier.type) {
      case 'AI_ADJUSTMENT':
        return this.i18n.t('practicalReview.resultSummary.aiAdjustment', {
          score: count(modifier.aiUsageScore),
          delta,
        });
      case 'CAP':
        return this.i18n.t('practicalReview.resultSummary.capAdjustment', { delta });
      case 'RETRY_PENALTY': {
        const occurrences = modifier.occurrences;
        const penaltyPercent = modifier.penaltyPercent;
        if (typeof occurrences === 'number' && typeof penaltyPercent === 'number') {
          return this.t('boosts.retryPenalty', {
            count: count(occurrences),
            unit: this.t(occurrences === 1 ? 'boosts.retryOne' : 'boosts.retryOther'),
            percent: this.regional.number(penaltyPercent, '1.0-2'),
          });
        }
        return this.t('boosts.retryPenaltySimple');
      }
      case 'LIFE_LOSS_PENALTY':
      case 'RECOVERY_PENALTY': {
        const key = modifier.type === 'LIFE_LOSS_PENALTY' ? 'lifeLossPenalty' : 'recoveryPenalty';
        return typeof modifier.penaltyPercent === 'number'
          ? this.t(`boosts.${key}`, {
              percent: this.regional.number(modifier.penaltyPercent, '1.0-2'),
            })
          : this.t(`boosts.${key}Simple`);
      }
      case 'DAILY_GOAL':
        return this.i18n.t('practicalReview.resultSummary.dailyGoalBonus', {
          count: count(modifier.streakLength),
          delta,
          coins: count(modifier.bonusCoins),
        });
      case 'DAILY_STREAK':
        return this.i18n.t('practicalReview.resultSummary.dailyStreakBonus', {
          count: count(modifier.streakLength),
          delta,
          coins: count(modifier.bonusCoins),
        });
      case 'CHALLENGE_STREAK':
        return this.i18n.t('practicalReview.resultSummary.challengeStreakBonus', {
          count: count(modifier.streakLength),
          delta,
          coins: count(modifier.bonusCoins),
        });
      default:
        return this.t('boosts.otherAdjustment', { delta });
    }
  }

  private signedXp(value: number): string {
    return formatSignedOutcomeXp(this.regional, value);
  }

  private experienceRow(row: BreakdownRow): number | null {
    const prefixedId =
      row.dimension === null ? `criterion-${row.id}` : `dimension-${row.dimension}`;
    const entry = this.experienceBreakdown()?.rows.find(
      item => item.rowId === prefixedId || item.rowId === row.id,
    );
    return entry?.xpAwarded ?? null;
  }

  private formatXp(value: number): string {
    return this.regional.number(value, '1.0-2');
  }

  private t(key: string, params?: I18nParams): string {
    return this.i18n.t(`${KEY}.${key}`, params);
  }
}
