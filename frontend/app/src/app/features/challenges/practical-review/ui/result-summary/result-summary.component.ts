import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericItemIcon,
  GenericStatusIcon,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nParams, I18nPort, TPipe } from '../../../../../core/i18n';

import { AiUsageVerdict } from '../../data-access/ai-usage-feedback.rules';
import { BreakdownRow, ResultBreakdown } from '../../data-access/attempt-feedback.rules';
import {
  MotorExperienceBreakdown,
  StreakBoostModifier,
} from '../../data-access/attempt-feedback.models';
import {
  adjustmentModifiersOf,
  streakBonusesOf,
  streakBoostsOf,
} from '../../data-access/experience-modifiers.rules';
import { breakdownRowName, criterionIdName, rowNamers } from '../../data-access/breakdown-row-name';
import { experienceBreakdownLines } from '../../../data-access/experience-breakdown-lines';
import { breakdownColor } from '../result-breakdown/breakdown-colors';

/** Prefix of every text of the summary. */
const KEY = 'practicalReview.resultSummary';
const TEXT_COUNT_DURATION_MS = 650;
const XP_SEGMENT_FILL_DURATION_MS = 800;
const XP_ADJUSTMENT_DURATION_MS = 120;

/** Tells apart the summaries of the two tabs, which are both in the page. */
let nextSummaryId = 0;

type CheckStatus = 'pass' | 'fail' | 'pending' | 'off';

/** One reason of the verdict, in the fixed order of the summary. */
interface CheckView {
  readonly key: string;
  readonly status: CheckStatus;
  readonly label: string;
  readonly value: string | null;
  /** The reason that decided a failed verdict, set apart from the others. */
  readonly decisive: boolean;
}

/** One segment of the bar: what an evaluation added, in its own colour. */
interface SegmentView {
  readonly id: string;
  readonly label: string;
  readonly width: number;
  readonly color: string;
  readonly pending: boolean;
  readonly failed: boolean;
  readonly title: string;
}

/** One base-XP contribution, shown as a segment before modifiers are applied. */
interface ExperienceSegmentView {
  readonly id: string;
  readonly kind: 'row' | 'item-boost' | 'streak-boost';
  readonly criterionId: string | null;
  readonly label: string;
  readonly xp: number;
  readonly xpText: string;
  readonly width: number;
  readonly center: number;
  readonly delay: number;
  readonly color: string;
}

/** Badge tone of each AI usage verdict; the badge also says it in words. */
const AI_VERDICT_TONES: Readonly<Record<AiUsageVerdict, 'success' | 'gold' | 'neutral'>> = {
  good: 'success',
  improve: 'gold',
  none: 'neutral',
};

/** Tone of the glyph of each reason; the reason also says it in words. */
const STATUS_TONES: Readonly<Record<CheckStatus, 'success' | 'danger' | 'warning' | 'neutral'>> = {
  pass: 'success',
  fail: 'danger',
  pending: 'warning',
  off: 'neutral',
};

/**
 * Result of the attempt at a glance: the verdict in one sentence, the reasons behind it, the
 * challenge result and the experience earned, and a bar where each evaluation is a segment as
 * wide as the points it added, with the pass mark on it. Every number is the back's.
 */
@Component({
  selector: 'app-result-summary',
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericItemIcon,
    GenericStatusIcon,
    TPipe,
  ],
  templateUrl: './result-summary.component.html',
  styleUrl: './result-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ResultSummaryComponent {
  private readonly i18n = inject(I18nPort);
  private readonly namers = rowNamers(this.i18n);
  private readonly regional = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);

  readonly breakdown = input<ResultBreakdown | null>(null);
  /** Motor's academic verdict, `PASSED` or `FAILED`; null while it is not known. */
  readonly verdict = input<string | null>(null);
  /** Motor's result of the challenge; the breakdown total stands in when it is missing. */
  readonly score = input<number | null>(null);
  readonly maxScore = input<number | null>(null);
  readonly experience = input<number | null>(null);
  readonly maxExperience = input<number | null>(null);
  readonly coins = input<number | null>(null);
  readonly experienceBreakdown = input<MotorExperienceBreakdown | null>(null);
  readonly courseId = input<string | null>(null);
  readonly selectedCriterionId = input<string | null>(null);
  readonly activeCriterionId = input<string | null>(null);
  readonly criteriaInteractive = input(false);
  readonly criterionSelected = output<string>();
  readonly criterionHovered = output<string | null>();
  readonly reviewRequested = output<void>();
  /** Verdict on how the student used the AI; null hides the line (no feedback available). */
  readonly aiUsageVerdict = input<AiUsageVerdict | null>(null);
  /** The student asked to jump to the AI usage section. */
  readonly aiUsageRequested = output<void>();
  readonly aiVerdictTone = computed(() => AI_VERDICT_TONES[this.aiUsageVerdict() ?? 'none']);
  readonly textAnimationActive = input(false);
  readonly textAnimationKey = input<string | null>(null);
  private readonly animationPlayedThisEntry = signal(false);
  private readonly runningAnimationKey = signal<string | null>(null);
  private readonly animatedResult = signal<number | null>(null);
  private readonly animatedExperience = signal<number | null>(null);
  private readonly animatedCoins = signal<number | null>(null);
  readonly animatedXpColor = signal<string | null>(null);
  private animationTimer: ReturnType<typeof setTimeout> | null = null;
  private animationStartedAt = 0;
  private animationDurationMs = TEXT_COUNT_DURATION_MS;
  private animationExperienceSegments: ExperienceSegmentView[] = [];
  private animationModifierDelta = 0;
  private animationAdjustmentStartMs = 0;
  private animationAdjustmentDurationMs = 0;
  private animationResultTarget: number | null = null;
  private animationExperienceTarget: number | null = null;
  private animationCoinsTarget: number | null = null;
  private animationEntryActive = false;
  private lastAnimationKey: string | null = null;

  private readonly textAnimationEffect = effect(() => {
    const key = this.textAnimationKey();
    const active = this.textAnimationActive();
    const result = this.resultValue();
    const experience = this.experience();
    const segments = this.compact() ? [] : this.experienceSegments();
    if (!active || !key) {
      this.animationEntryActive = false;
      this.animationPlayedThisEntry.set(false);
      this.animatedXpColor.set(null);
      this.animatedCoins.set(null);
      this.animationCoinsTarget = null;
      this.stopTextAnimation();
      return;
    }
    const experienceArrived = this.animationExperienceTarget === null && experience !== null;
    const segmentsArrived = this.animationExperienceSegments.length === 0 && segments.length > 0;
    if (
      this.animationEntryActive &&
      this.lastAnimationKey === key &&
      !experienceArrived &&
      !segmentsArrived
    )
      return;
    if (result === null && experience === null) return;

    this.stopTextAnimation();
    this.animationEntryActive = true;
    this.lastAnimationKey = key;
    this.animationPlayedThisEntry.set(true);
    if (this.prefersReducedMotion()) return;

    this.animationResultTarget = this.compact() ? result : null;
    this.animationExperienceTarget = experience;
    this.animationCoinsTarget = this.compact() ? null : this.coins();
    this.animatedResult.set(result === null || !this.compact() ? null : 0);
    this.animatedExperience.set(experience === null ? null : 0);
    this.animatedCoins.set(this.animationCoinsTarget === null ? null : 0);
    this.animationExperienceSegments = segments;
    const modifiers = this.experienceBreakdown()?.modifiers ?? [];
    this.animationModifierDelta = this.compact()
      ? 0
      : [...adjustmentModifiersOf(modifiers), ...streakBonusesOf(modifiers)].reduce(
          (total, modifier) => total + modifier.bonusXp,
          0,
        );
    const rowSegments = this.animationExperienceSegments.filter(segment => segment.kind === 'row');
    this.animationAdjustmentStartMs = Math.max(
      0,
      ...rowSegments.map(segment => segment.delay + XP_SEGMENT_FILL_DURATION_MS),
    );
    const boostSegment = this.animationExperienceSegments.find(segment => segment.kind !== 'row');
    this.animationAdjustmentDurationMs =
      this.animationModifierDelta === 0
        ? 0
        : boostSegment
          ? Math.max(1, boostSegment.delay - this.animationAdjustmentStartMs)
          : XP_ADJUSTMENT_DURATION_MS;
    this.animatedXpColor.set(this.animationExperienceSegments[0]?.color ?? null);
    this.animationDurationMs = this.compact()
      ? TEXT_COUNT_DURATION_MS
      : Math.max(
          TEXT_COUNT_DURATION_MS,
          ...this.animationExperienceSegments.map(
            segment => segment.delay + XP_SEGMENT_FILL_DURATION_MS,
          ),
          this.animationAdjustmentStartMs + this.animationAdjustmentDurationMs,
        );
    this.animationStartedAt = Date.now();
    this.runningAnimationKey.set(key);
    this.animateTextValues();
  });

  constructor() {
    this.destroyRef.onDestroy(() => this.stopTextAnimation());
  }

  readonly showAnimatedText = computed(() => {
    const key = this.textAnimationKey();
    if (!key || this.prefersReducedMotion()) return false;
    return (
      this.runningAnimationKey() === key ||
      (this.textAnimationActive() && !this.animationPlayedThisEntry())
    );
  });

  readonly displayedResultText = computed(() => {
    const key = this.textAnimationKey();
    const value =
      this.compact() && this.showAnimatedText()
        ? this.runningAnimationKey() === key
          ? (this.animatedResult() ?? 0)
          : 0
        : this.resultValue();
    return value === null ? null : this.regional.number(value, '1.0-1');
  });

  readonly displayedExperienceText = computed(() => {
    const key = this.textAnimationKey();
    const value = this.showAnimatedText()
      ? this.runningAnimationKey() === key
        ? (this.animatedExperience() ?? 0)
        : 0
      : this.experience();
    return value === null ? null : this.regional.number(value, '1.0-0');
  });
  /**
   * The lines of the shared breakdown (the same one the theoretical result draws): the rubric rows
   * by the name of their criterion, the AI usage adjustment, the cap and the streak bonuses.
   */
  private readonly experienceLines = computed(() => {
    this.i18n.lang();
    return experienceBreakdownLines(this.experienceBreakdown(), this.i18n, this.regional, {
      rowLabel: rowId => this.rowName(rowId),
    });
  });
  /** What the XP of the attempt was adjusted by besides the boosts the summary draws on their own. */
  readonly bonusLabels = computed(() =>
    this.experienceLines()
      .filter(line => line.kind === 'adjustment' || line.kind === 'streak-bonus')
      .map(line => line.label),
  );
  readonly baseExperienceLabel = computed(
    () => this.experienceLines().find(line => line.kind === 'base')?.label ?? null,
  );
  /** The criterion (or dimension) of the rubric an XP row of the breakdown belongs to, if any. */
  private criterionOfRow(rowId: string): BreakdownRow | null {
    const rubricRows = this.breakdown()?.rows ?? [];
    if (rowId.startsWith('dimension-')) {
      const dimension = rowId.slice('dimension-'.length);
      return rubricRows.find(item => item.dimension === dimension) ?? null;
    }
    const rawId = rowId.startsWith('criterion-') ? rowId.slice('criterion-'.length) : rowId;
    return (
      rubricRows.find(item => item.dimension === null && item.id === rawId) ??
      rubricRows.find(item => item.dimension === null && item.id === rowId) ??
      null
    );
  }

  /** The name an XP row goes by: "base" for the base row, else its criterion or dimension. */
  private rowName(rowId: string): string {
    if (rowId === 'base') return this.t('baseCriterion');
    const criterion = this.criterionOfRow(rowId);
    if (criterion) return this.nameOf(criterion);
    return criterionIdName(
      rowId.startsWith('criterion-')
        ? rowId.slice('criterion-'.length)
        : rowId.startsWith('dimension-')
          ? rowId.slice('dimension-'.length)
          : rowId,
      this.namers,
    );
  }

  readonly experienceSegments = computed<ExperienceSegmentView[]>(() => {
    this.i18n.lang();
    const breakdown = this.experienceBreakdown();
    const rows =
      breakdown?.rows.filter(row => Number.isFinite(row.xpAwarded) && row.xpAwarded > 0) ?? [];
    const total = rows.reduce((sum, row) => sum + row.xpAwarded, 0);
    if (total <= 0) return [];

    const boost = breakdown?.modifiers.find(
      modifier => modifier.type === 'ITEM_XP_BOOST' && modifier.bonusXp > 0,
    );
    const streakBoosts = streakBoostsOf(breakdown?.modifiers ?? []);
    const maximum = this.maxExperience();
    // Negative modifiers can make the final award fit the cap even when raw rows plus boost do not.
    const scale = Math.max(
      maximum ?? 0,
      total + (boost?.bonusXp ?? 0) + streakBoosts.reduce((sum, item) => sum + item.bonusXp, 0),
    );
    const rubricRows = this.breakdown()?.rows ?? [];
    const matchedCriteria = rows.map(row =>
      row.rowId === 'base' ? null : this.criterionOfRow(row.rowId),
    );
    let offset = 0;
    const segments = rows.map((row, index) => {
      const criterion = matchedCriteria[index] ?? undefined;
      const criterionId = criterion?.id ?? null;
      const criterionIndex = criterion
        ? rubricRows.findIndex(item => item.id === criterion.id)
        : -1;
      const label = this.rowName(row.rowId);
      const width = Math.max(0, Math.min(100 - offset, (row.xpAwarded / scale) * 100));
      const segment: ExperienceSegmentView = {
        id: row.rowId,
        kind: 'row',
        criterionId: criterion ? criterionId : null,
        label,
        xp: row.xpAwarded,
        xpText: this.regional.number(row.xpAwarded, '1.0-1'),
        width,
        center: offset + width / 2,
        delay: index * 900,
        color: criterionIndex >= 0 ? breakdownColor(criterionIndex) : 'var(--accent-primary-fill)',
      };
      offset += width;
      return segment;
    });
    if (boost?.type === 'ITEM_XP_BOOST') {
      const width = Math.max(0, Math.min(100 - offset, (boost.bonusXp / scale) * 100));
      segments.push({
        id: 'boost',
        kind: 'item-boost',
        criterionId: 'boost',
        label: this.t('xpBoostName', {
          multiplier: this.regional.number(boost.multiplier, '1.0-2'),
        }),
        xp: boost.bonusXp,
        xpText: this.regional.number(boost.bonusXp, '1.0-1'),
        width,
        center: offset + width / 2,
        delay: segments.length * 900,
        color: 'var(--accent-gold-fill)',
      });
      offset += width;
    }
    for (const streak of streakBoosts) {
      const id = streak.type === 'DAILY_STREAK_BOOST' ? 'streak-daily' : 'streak-challenges';
      const width = Math.max(0, Math.min(100 - offset, (streak.bonusXp / scale) * 100));
      segments.push({
        id,
        kind: 'streak-boost',
        criterionId: id,
        label: this.streakLabel(streak),
        xp: streak.bonusXp,
        xpText: this.regional.number(streak.bonusXp, '1.0-1'),
        width,
        center: offset + width / 2,
        delay: segments.length * 900,
        color: 'var(--category-4)',
      });
      offset += width;
    }
    return segments;
  });
  readonly experienceBaseTotalText = computed(() => {
    const total = this.experienceBreakdown()?.rows.reduce((sum, row) => sum + row.xpAwarded, 0);
    return total === undefined ? null : this.regional.number(total, '1.0-1');
  });
  readonly xpHeader = computed(() => {
    this.i18n.lang();
    const activeId = this.activeCriterionId();
    const active = this.experienceSegments().find(segment => segment.criterionId === activeId);
    const baseTotal = this.experienceBaseTotalText();
    if (!active || !activeId) {
      return {
        label: this.t('xpBeforeBoost'),
        value: baseTotal === null ? '' : `+${baseTotal} / ${this.maxExperienceText() ?? baseTotal}`,
      };
    }
    if (active.kind !== 'row') {
      return { label: active.label, value: `${this.signedXp(active.xp)} XP` };
    }
    return {
      label: active.label,
      value: `${this.signedXp(active.xp)} / ${baseTotal ?? this.regional.number(active.xp, '1.0-1')}`,
    };
  });
  readonly xpHighlightColor = computed(() => {
    if (this.runningAnimationKey()) return this.animatedXpColor();
    const activeId = this.activeCriterionId();
    if (!activeId) return this.animatedXpColor();
    return (
      this.experienceSegments().find(segment => segment.criterionId === activeId)?.color ?? null
    );
  });
  readonly activeXpLabel = computed(() => {
    this.i18n.lang();
    const activeId = this.activeCriterionId();
    const active = this.experienceSegments().find(segment => segment.criterionId === activeId);
    if (!active || !activeId) return null;
    if (active.kind !== 'row') {
      return {
        name: active.label,
        xp: this.signedXp(active.xp),
        detail: this.t(
          active.kind === 'item-boost' ? 'xpBoostAnnotation' : 'streakBoostAnnotation',
        ),
        color: active.color,
      };
    }
    return {
      name: active.label,
      xp: this.signedXp(active.xp),
      detail: this.t('xpCriterionTotal', { total: this.experienceBaseTotalText() ?? '' }),
      color: active.color,
    };
  });
  readonly activeXpLabelPosition = computed(() => {
    const active = this.experienceSegments().find(
      segment => segment.criterionId === this.activeCriterionId(),
    );
    return active ? Math.max(8, Math.min(92, active.center)) : 50;
  });
  xpSegmentAriaLabel(segment: ExperienceSegmentView): string {
    return this.t(this.compact() ? 'goToReview' : 'xpSegmentAria', {
      name: segment.label,
      xp: segment.xpText,
    });
  }

  barSegmentAriaLabel(segment: SegmentView): string {
    return this.compact()
      ? this.t('goToReview', {
          name: segment.label,
          xp: this.regional.number(segment.width, '1.0-1'),
        })
      : this.t('openCriterion', { name: segment.label });
  }

  readonly experienceBarLabel = computed(() => {
    this.i18n.lang();
    const base = this.experienceBaseTotalText();
    if (base === null) return '';
    const awarded = this.experienceText() ?? base;
    const max = this.maxExperienceText() ?? awarded;
    const criteria = this.experienceSegments()
      .map(segment => `${segment.label}: +${segment.xpText} XP`)
      .join('. ');
    return this.t('xpBarAria', { base, awarded, max, criteria });
  });
  readonly streakBoosts = computed(() => {
    this.i18n.lang();
    return streakBoostsOf(this.experienceBreakdown()?.modifiers ?? []).map(streak => ({
      ...streak,
      label: this.streakLabel(streak),
      unit: this.streakUnit(streak),
      delta: this.signedXp(streak.bonusXp),
    }));
  });

  private streakUnit(streak: StreakBoostModifier): string {
    return this.t(
      streak.type === 'DAILY_STREAK_BOOST'
        ? streak.streakLength === 1
          ? 'streakDayOne'
          : 'streakDayOther'
        : streak.streakLength === 1
          ? 'streakChallengeOne'
          : 'streakChallengeOther',
    );
  }

  private streakLabel(streak: StreakBoostModifier): string {
    return this.t(
      streak.type === 'DAILY_STREAK_BOOST' ? 'streakDailyBoost' : 'streakChallengeBoost',
      {
        count: this.regional.number(streak.streakLength, '1.0-0'),
        percent: this.regional.number(streak.boostPercent, '1.0-2'),
        unit: this.streakUnit(streak),
      },
    );
  }

  readonly xpBoostItem = computed(() => {
    const boost = this.experienceBreakdown()?.modifiers.find(
      modifier => modifier.type === 'ITEM_XP_BOOST',
    );
    if (boost?.type !== 'ITEM_XP_BOOST') return null;
    return {
      tier: Math.max(1, Math.min(3, Math.round(boost.multiplier))),
      multiplier: this.regional.number(boost.multiplier, '1.0-2'),
      delta: this.signedXp(boost.bonusXp),
    };
  });
  /** Only the verdict, the two numbers and the bar, for the summary tab; no reasons, no notes. */
  readonly compact = input(false);
  readonly barOnly = input(false);

  readonly verdictId = `result-summary-verdict-${nextSummaryId++}`;

  readonly passed = computed(() => this.verdict() === 'PASSED');
  readonly failed = computed(() => this.verdict() === 'FAILED');

  private readonly threshold = computed(() => this.breakdown()?.passingThreshold ?? null);

  /** Academic score on the bar's 0-100 scale, independent of the technical correction total. */
  private readonly academicScore = computed(() => {
    const score = this.score();
    if (score === null) return this.breakdown()?.total ?? null;
    const max = this.maxScore() ?? 100;
    return max > 0 ? (score * 100) / max : null;
  });

  readonly resultValue = computed(() => this.score() ?? this.breakdown()?.total ?? null);
  readonly resultText = computed(() => {
    const value = this.resultValue();
    return value === null ? null : this.regional.number(value, '1.0-1');
  });
  readonly scaleText = computed(() => this.regional.number(this.maxScore() ?? 100, '1.0-0'));

  readonly experienceText = computed(() => {
    const experience = this.experience();
    return experience === null ? null : this.regional.number(experience, '1.0-0');
  });
  readonly maxExperienceText = computed(() => {
    const max = this.maxExperience();
    return max === null ? null : this.regional.number(max, '1.0-0');
  });
  readonly coinsText = computed(() => {
    this.i18n.lang();
    const targetCoins = this.coins();
    const isAnimating =
      !this.compact() &&
      this.showAnimatedText() &&
      this.runningAnimationKey() === this.textAnimationKey();
    if (targetCoins === null || targetCoins === 0) return null;
    const coins = isAnimating ? (this.animatedCoins() ?? 0) : targetCoins;
    return this.t('coinsAmount', { value: this.regional.number(coins, '1.0-2') });
  });
  readonly displayedBoostXpText = computed(() => {
    const boost = this.xpBoostItem();
    if (!boost) return null;
    const key = this.textAnimationKey();
    const isAnimating =
      !this.compact() && this.showAnimatedText() && this.runningAnimationKey() === key;
    if (!isAnimating || this.animatedExperience() === null) return boost.delta;
    const segment = this.animationExperienceSegments.find(item => item.kind === 'item-boost');
    if (!segment) return boost.delta;
    const elapsed = Date.now() - this.animationStartedAt;
    const progress = Math.max(
      0,
      Math.min(1, (elapsed - segment.delay) / XP_SEGMENT_FILL_DURATION_MS),
    );
    const animatedBoostXp = segment.xp * progress;
    return animatedBoostXp === 0 ? '+0' : this.signedXp(animatedBoostXp);
  });

  private readonly failingRows = computed(() =>
    (this.breakdown()?.rows ?? []).filter(row => row.belowMinimum),
  );

  readonly verdictText = computed(() => {
    this.i18n.lang();
    const threshold = this.threshold();
    const value = threshold === null ? '' : this.regional.number(threshold, '1.0-1');
    if (this.passed()) {
      return threshold === null
        ? this.t('verdict.passed')
        : this.t('verdict.passedOver', { value });
    }
    if (!this.failed()) return this.t('verdict.pending');
    const names = this.failingRows()
      .map(row => this.nameOf(row))
      .join(', ');
    if (names && threshold !== null && this.overThreshold()) {
      return this.t('verdict.failedMinimum', { value, names });
    }
    if (names) return this.t('verdict.failedMinimumOnly', { names });
    if (threshold === null) return this.t('verdict.failed');
    // At exactly the mark a strict threshold still fails, so "did not reach" would be false:
    // the result is there, it just does not clear the bar the mode requires.
    return this.reachedThreshold(threshold)
      ? this.t('verdict.failedAtThreshold', { value })
      : this.t('verdict.failedUnder', { value });
  });

  /**
   * Whether the academic result stands at the pass mark or above it, under the same rounding the
   * engine applies before comparing (`score_rounding`, `HALF_UP` by default), so the boundary and
   * the verdict never disagree.
   * @param threshold pass mark on the 0-100 academic scale
   */
  private reachedThreshold(threshold: number): boolean {
    const score = this.academicScore();
    if (score === null) return false;
    return Math.round(score) >= threshold;
  }

  /** Reasons of the verdict: the pass mark, then every minimum, then what added nothing. */
  readonly checks = computed<CheckView[]>(() => {
    this.i18n.lang();
    const breakdown = this.breakdown();
    if (!breakdown) return [];
    const checks: CheckView[] = [];
    const threshold = breakdown.passingThreshold;
    const total = this.academicScore();
    if (threshold !== null && total !== null) {
      const over = this.overThreshold();
      const value = this.regional.number(threshold, '1.0-1');
      checks.push({
        key: 'threshold',
        status: over ? 'pass' : 'fail',
        label: this.t(breakdown.thresholdInclusive ? 'check.atLeast' : 'check.over', { value }),
        value: this.regional.number(total, '1.0-1'),
        decisive: !over,
      });
    }
    for (const row of breakdown.rows) {
      if (row.minimum !== null) {
        const status: CheckStatus = row.belowMinimum
          ? 'fail'
          : row.state === 'graded'
            ? 'pass'
            : 'pending';
        checks.push({
          key: `minimum-${row.id}`,
          status,
          label: this.t('check.minimum', {
            name: this.nameOf(row),
            value: this.regional.number(row.minimum, '1.0-1'),
          }),
          value:
            row.score === null
              ? this.t('check.pending')
              : this.t('check.percent', { value: this.regional.number(row.score, '1.0-1') }),
          decisive: row.belowMinimum,
        });
      }
      if (row.cappedByCorrectness) {
        checks.push({
          key: `capped-${row.id}`,
          status: 'off',
          label: this.t('check.capped', { name: this.nameOf(row) }),
          value: this.regional.number(0, '1.1-1'),
          decisive: false,
        });
      }
    }
    return checks;
  });

  readonly segments = computed<SegmentView[]>(() => {
    this.i18n.lang();
    return (this.breakdown()?.rows ?? []).flatMap((row, index): SegmentView[] => {
      const pending =
        row.state === 'pending' || row.state === 'pendingReview' || row.state === 'aiPending';
      const width = pending ? (row.weight ?? 0) : Math.max(0, row.contribution ?? 0);
      if (width <= 0) return [];
      const amount = pending
        ? this.t('segmentPending')
        : `+${this.regional.number(row.contribution ?? 0, '1.1-1')}`;
      return [
        {
          id: row.id,
          label: this.nameOf(row),
          width,
          color: breakdownColor(index),
          pending,
          failed: row.belowMinimum,
          title: `${this.nameOf(row)}: ${amount}`,
        },
      ];
    });
  });

  readonly thresholdLabel = computed(() => {
    this.i18n.lang();
    const breakdown = this.breakdown();
    const threshold = this.threshold();
    if (threshold === null) return null;
    return this.t(breakdown?.thresholdInclusive ? 'marker.atLeast' : 'marker.over', {
      value: this.regional.number(threshold, '1.0-1'),
    });
  });

  readonly thresholdPosition = computed(() => Math.min(100, Math.max(0, this.threshold() ?? 0)));

  /** Under the bar, where the first evaluation under its minimum starts. */
  readonly gateFlag = computed(() => {
    this.i18n.lang();
    let offset = 0;
    for (const segment of this.segments()) {
      if (segment.failed) {
        const row = this.breakdown()?.rows.find(item => item.id === segment.id);
        return {
          left: Math.min(offset, 85),
          text: this.t('gateFlag', { name: row ? this.nameOf(row) : '' }),
        };
      }
      offset += segment.width;
    }
    return null;
  });

  readonly barLabel = computed(() => {
    this.i18n.lang();
    const parts = this.segments().map(segment => segment.title);
    const result = this.resultText();
    if (result !== null) parts.push(this.t('barTotal', { value: result }));
    const marker = this.thresholdLabel();
    if (marker) parts.push(marker);
    return parts.join('. ');
  });

  statusTone(status: CheckStatus): 'success' | 'danger' | 'warning' | 'neutral' {
    return STATUS_TONES[status];
  }

  private overThreshold(): boolean {
    const breakdown = this.breakdown();
    const threshold = breakdown?.passingThreshold ?? null;
    const total = this.academicScore();
    if (threshold === null || total === null) return false;
    return breakdown?.thresholdInclusive ? total >= threshold : total > threshold;
  }

  private nameOf(row: BreakdownRow): string {
    return breakdownRowName(row, this.namers);
  }

  private t(key: string, params?: I18nParams): string {
    return this.i18n.t(`${KEY}.${key}`, params);
  }

  private signedXp(value: number): string {
    const formatted = this.regional.number(value, '1.0-0');
    return value > 0 ? `+${formatted}` : formatted;
  }

  private animateTextValues(): void {
    const progress = Math.min(1, (Date.now() - this.animationStartedAt) / this.animationDurationMs);
    const eased = progress;
    if (this.animationResultTarget !== null) {
      this.animatedResult.set(this.animationResultTarget * eased);
    }
    if (this.animationExperienceTarget !== null) {
      const elapsed = Date.now() - this.animationStartedAt;
      const segmentProgress = (segment: ExperienceSegmentView): number =>
        Math.max(0, Math.min(1, (elapsed - segment.delay) / XP_SEGMENT_FILL_DURATION_MS));
      const rowXp = this.animationExperienceSegments.reduce((total, segment) => {
        if (segment.kind !== 'row') return total;
        return total + segment.xp * segmentProgress(segment);
      }, 0);
      const boostXp = this.animationExperienceSegments.reduce((total, segment) => {
        if (segment.kind === 'row') return total;
        return total + segment.xp * segmentProgress(segment);
      }, 0);
      const adjustmentProgress =
        this.animationAdjustmentDurationMs === 0
          ? 0
          : Math.max(
              0,
              Math.min(
                1,
                (elapsed - this.animationAdjustmentStartMs) / this.animationAdjustmentDurationMs,
              ),
            );
      const activeSegment = [...this.animationExperienceSegments]
        .reverse()
        .find(segment => elapsed >= segment.delay);
      if (activeSegment) this.animatedXpColor.set(activeSegment.color);
      const experienceValue =
        this.animationExperienceSegments.length > 0
          ? progress >= 1
            ? this.animationExperienceTarget
            : Math.min(
                this.animationExperienceTarget,
                rowXp + this.animationModifierDelta * adjustmentProgress + boostXp,
              )
          : this.animationExperienceTarget * eased;
      this.animatedExperience.set(experienceValue);
    }
    if (this.animationCoinsTarget !== null) {
      this.animatedCoins.set(this.animationCoinsTarget * progress);
    }

    if (progress >= 1) {
      this.stopTextAnimation();
      return;
    }
    this.animationTimer = setTimeout(() => this.animateTextValues(), 32);
  }

  private stopTextAnimation(): void {
    if (this.animationTimer !== null) clearTimeout(this.animationTimer);
    this.animationTimer = null;
    this.runningAnimationKey.set(null);
  }

  private prefersReducedMotion(): boolean {
    return (
      typeof window === 'undefined' ||
      (typeof window.matchMedia === 'function' &&
        window.matchMedia('(prefers-reduced-motion: reduce)').matches)
    );
  }
}
