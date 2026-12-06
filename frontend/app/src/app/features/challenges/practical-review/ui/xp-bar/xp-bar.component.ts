import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import { I18nPort, TPipe } from '../../../../../core/i18n';

/**
 * One clock drives the whole animation: the bar paints with the same number the label is placed
 * with. A segment takes time in proportion to its width, so the bar grows at one speed, but never
 * less than `MIN_GROW_MS` (a sliver of XP still gets a label long enough to read) nor more than
 * `MAX_GROW_MS`; `HOLD_MS` keeps its label on screen once it is whole.
 */
const BAR_MS = 3000;
const MIN_GROW_MS = 500;
const MAX_GROW_MS = 1400;
const HOLD_MS = 150;

/** When a segment starts to draw and how long it takes. */
export interface XpBarStep {
  readonly start: number;
  readonly grow: number;
}

/** Prefix of every text of the XP bar. */
const KEY = 'practicalReview.outcome.bar';

/** One section of the XP bar: a criterion or a boost, as wide as the XP it added. */
export interface XpBarSegment {
  readonly id: string;
  readonly name: string;
  readonly xp: number;
  readonly xpText: string;
  readonly color: string;
  readonly striped: boolean;
}

/** The negative adjustments of the attempt, drawn as the last segment of the bar. */
export interface XpBarPenalty {
  /** Magnitude taken back, positive (43 for −43). */
  readonly xp: number;
  readonly name: string;
  readonly xpText: string;
}

/** Id of the penalty segment, which is never a criterion or a boost. */
const PENALTY_ID = '__penalty';

/** One group label above the XP bar (Criterios / Boosts / Ajustes). */
export interface XpBarGroup {
  readonly key: 'criteria' | 'boosts' | 'adjustments';
  readonly label: string;
  readonly xp: number;
  readonly xpText: string;
}

/** Event emitted when the user activates a segment or its floating active label. */
export interface XpBarTarget {
  readonly id: string;
  readonly kind: 'criterion' | 'boost' | 'adjustments';
}

/**
 * Shared stacked XP bar used in both the summary and delivery-review tabs.
 * Hover or focus on a segment reveals its floating active label; activating a segment or its
 * active label navigates to the corresponding criterion row or boost entry. Legend chips are
 * purely informative.
 */
@Component({
  selector: 'app-xp-bar',
  imports: [TPipe],
  templateUrl: './xp-bar.component.html',
  styleUrl: './xp-bar.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class XpBarComponent {
  private readonly i18n = inject(I18nPort);

  readonly segments = input.required<readonly XpBarSegment[]>();
  readonly groups = input<readonly XpBarGroup[]>([]);
  readonly fillPercent = input<number | null>(null);
  /** Adjustments that take XP back from the end of the bar. */
  readonly penalty = input<XpBarPenalty | null>(null);
  readonly ariaLabel = input('');
  readonly animationActive = input(false);
  readonly animationKey = input<string | null>(null);
  readonly interactive = input(true);
  /** The chips under the bar; the segments keep their names for hover, focus and screen readers. */
  readonly showLegend = input(true);

  readonly segmentActivated = output<XpBarTarget>();

  protected readonly penaltyId = PENALTY_ID;

  readonly hoveredId = signal<string | null>(null);
  readonly focusedId = signal<string | null>(null);
  /**
   * Milliseconds the animation has run, or `null` when it is not running. It is the only clock:
   * how much of each segment is drawn, which label shows and where it hangs all derive from it,
   * so the bar and the text cannot drift apart.
   */
  readonly elapsedMs = signal<number | null>(null);
  readonly isBarAnimated = computed(() => this.elapsedMs() !== null);

  private readonly positiveTotal = computed(() =>
    this.segments().reduce((sum, segment) => sum + Math.max(0, segment.xp), 0),
  );

  /** Share of the fill the penalty takes back, in percent. */
  readonly penaltyWidth = computed(() => {
    const penalty = this.penalty();
    const total = this.positiveTotal();
    if (!penalty || total <= 0) return 0;
    return Math.min(100, Math.max(0, (penalty.xp / total) * 100));
  });

  /** The penalty as a segment, for the active label. */
  private readonly penaltySegment = computed<XpBarSegment | null>(() => {
    const penalty = this.penalty();
    return penalty
      ? {
          id: PENALTY_ID,
          name: penalty.name,
          xp: -penalty.xp,
          xpText: penalty.xpText,
          color: 'var(--tpi-danger)',
          striped: false,
        }
      : null;
  });

  /** The steps of the animation: segment by segment, each one after the previous one's label. */
  readonly timeline = computed<readonly XpBarStep[]>(() => {
    const segments = this.segments();
    const total = segments.reduce((sum, segment) => sum + Math.max(0, segment.xp), 0);
    const fillScale = (this.fillPercent() ?? 100) / 100;
    let start = 0;
    const steps = segments.map(segment => {
      const share = total > 0 ? Math.max(0, segment.xp) / total : 1 / segments.length;
      const grow = Math.min(MAX_GROW_MS, Math.max(MIN_GROW_MS, share * fillScale * BAR_MS));
      const step = { start, grow };
      start += grow + HOLD_MS;
      return step;
    });
    // The penalty is the last step: it takes its share back once everything earned is drawn.
    if (this.penalty() && segments.length > 0) {
      const share = this.penaltyWidth() / 100;
      const grow = Math.min(MAX_GROW_MS, Math.max(MIN_GROW_MS, share * fillScale * BAR_MS));
      steps.push({ start, grow });
    }
    return steps;
  });

  /** Length of the whole animation. */
  readonly totalMs = computed(() => {
    const steps = this.timeline();
    const last = steps[steps.length - 1];
    return last ? last.start + last.grow + HOLD_MS : 0;
  });

  /** How much of each segment is drawn right now, from 0 to 1, at a constant speed. */
  readonly reveals = computed<readonly number[]>(() => {
    const elapsed = this.elapsedMs();
    if (elapsed === null) return [];
    return this.timeline().map(step =>
      Math.min(1, Math.max(0, (elapsed - step.start) / step.grow)),
    );
  });

  /** The segment being drawn: its label shows from the first instant of its growth. */
  readonly animatedId = computed<string | null>(() => {
    const elapsed = this.elapsedMs();
    if (elapsed === null) return null;
    const steps = this.timeline();
    const index = steps.findIndex(step => elapsed < step.start + step.grow + HOLD_MS);
    if (index < 0) return null;
    return index < this.segments().length ? (this.segments()[index]?.id ?? null) : PENALTY_ID;
  });

  /** How much of the penalty is drawn (0-1); 1 when the bar is not animating. */
  readonly penaltyReveal = computed(() => this.reveals()[this.segments().length] ?? 1);

  /**
   * How much each segment gets of the bar. Shares of a thousand, not the XP itself: flex-grow
   * values that add up to less than one leave part of the bar empty, which is what a few XP did.
   */
  growOf(segment: XpBarSegment): number {
    const total = this.segments().reduce((sum, item) => sum + Math.max(0, item.xp), 0);
    return total > 0 ? (Math.max(0, segment.xp) / total) * 1000 : 1;
  }

  /** How much of the labels row a group takes; the adjustments count by their magnitude. */
  groupGrow(group: XpBarGroup): number {
    if (group.key === 'adjustments') return Math.abs(group.xp);
    return group.xp > 0 ? group.xp : 0;
  }

  /**
   * What identifies this run: the attempt and the segments. A new array with the same segments is
   * the same run, so the effect that plays the animation does not restart on every re-render.
   */
  private readonly animationSignature = computed(
    () =>
      `${this.animationKey() ?? ''}::${this.segments()
        .map(segment => segment.id)
        .join(',')}${this.penalty() ? `,${PENALTY_ID}` : ''}`,
  );

  readonly activeSegment = computed(() => {
    const activeId = this.hoveredId() ?? this.focusedId() ?? this.animatedId();
    if (!activeId) return null;
    if (activeId === PENALTY_ID) return this.penaltySegment();
    return this.segments().find(segment => segment.id === activeId) ?? null;
  });

  /**
   * Where the label of the active segment goes. While the bar draws itself the labels take turns,
   * one above the bar and the next one below it, so two neighbours never sit on top of each other;
   * a hover or a focus always opens it above, where the reader expects it.
   */
  readonly activeSide = computed<'above' | 'below'>(() => {
    if (this.hoveredId() ?? this.focusedId()) return 'above';
    const id = this.animatedId();
    if (!id) return 'above';
    const index =
      id === PENALTY_ID
        ? this.segments().length
        : this.segments().findIndex(segment => segment.id === id);
    return index % 2 === 1 ? 'below' : 'above';
  });

  readonly activeSegmentCenter = computed(() => {
    const active = this.activeSegment();
    if (!active) return 50;
    if (active.id === PENALTY_ID) {
      const fillScale = (this.fillPercent() ?? 100) / 100;
      return fillScale * (1 - this.penaltyWidth() / 100 / 2) * 100;
    }
    const segments = this.segments();
    const total = segments.reduce((sum, segment) => sum + Math.max(0, segment.xp), 0);
    if (total <= 0) return 50;
    let before = 0;
    for (const segment of segments) {
      const value = Math.max(0, segment.xp);
      if (segment.id === active.id) {
        const fillScale = (this.fillPercent() ?? 100) / 100;
        // While the segment grows the label hangs over the part already drawn, so it moves with
        // the leading edge of the bar; a hover or a focus sees the finished segment.
        const manual = this.hoveredId() !== null || this.focusedId() !== null;
        const drawn = manual ? 1 : (this.reveals()[segments.indexOf(segment)] ?? 1);
        // The penalty cuts the end of the bar, so a segment it reaches centres on what is left.
        const cut = (this.penalty()?.xp ?? 0) * (manual ? 1 : this.penaltyReveal());
        const visibleEnd = Math.max(before, Math.min(before + value * drawn, total - cut));
        return ((before + visibleEnd) / 2 / total) * 100 * fillScale;
      }
      before += value;
    }
    return 50;
  });

  /** How much of a segment is drawn (0-1); 1 when the bar is not animating. */
  revealOf(index: number): number {
    return this.reveals()[index] ?? 1;
  }

  private readonly animationEffect = effect(onCleanup => {
    const active = this.animationActive();
    this.animationSignature();
    if (!active) {
      this.hoveredId.set(null);
      this.focusedId.set(null);
      this.elapsedMs.set(null);
      return;
    }
    const total = untracked(() => this.totalMs());
    if (total === 0) {
      this.elapsedMs.set(null);
      return;
    }

    // Every entry to the tab draws the bar again. Inside the tab nothing restarts it: the effect
    // only runs when the tab turns active or the attempt or its segments change, not when the
    // parent hands over a new array of the same segments.
    this.hoveredId.set(null);
    this.focusedId.set(null);

    const reducedMotion =
      typeof window !== 'undefined' &&
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    if (reducedMotion || typeof requestAnimationFrame !== 'function') {
      this.elapsedMs.set(null);
      return;
    }

    let start: number | null = null;
    let frame: number | null = null;
    const tick = (now: number): void => {
      start ??= now;
      const elapsed = now - start;
      if (elapsed >= total) {
        frame = null;
        this.elapsedMs.set(null);
        return;
      }
      this.elapsedMs.set(elapsed);
      frame = requestAnimationFrame(tick);
    };
    this.elapsedMs.set(0);
    frame = requestAnimationFrame(tick);

    onCleanup(() => {
      if (frame !== null) cancelAnimationFrame(frame);
      this.elapsedMs.set(null);
    });
  });

  penaltyAria(): string {
    const segment = this.penaltySegment();
    return segment ? this.segmentAria(segment) : '';
  }

  activatePenalty(): void {
    const segment = this.penaltySegment();
    if (segment) this.activateSegment(segment);
  }

  segmentAria(segment: XpBarSegment): string {
    return `${segment.name}: ${segment.striped ? '+' : ''}${segment.xpText} XP`;
  }

  actionAria(segment: XpBarSegment): string {
    this.i18n.lang();
    const key =
      segment.id === PENALTY_ID
        ? 'goToAdjustments'
        : segment.striped
          ? 'goToBoost'
          : 'goToCriterion';
    return this.i18n.t(`${KEY}.${key}`, {
      name: segment.name,
      xp: segment.xpText,
    });
  }

  onSegmentHover(id: string | null): void {
    this.hoveredId.set(id);
  }

  onSegmentFocus(id: string): void {
    this.focusedId.set(id);
  }

  onSegmentBlur(event: FocusEvent): void {
    const next = event.relatedTarget as HTMLElement | null;
    if (next?.closest('[data-testid="bar-active"]')) return;
    this.focusedId.set(null);
  }

  onActiveActionBlur(event: FocusEvent): void {
    const next = event.relatedTarget as HTMLElement | null;
    if (next?.closest('.segment')) return;
    this.focusedId.set(null);
  }

  activateSegment(segment: XpBarSegment): void {
    if (!this.interactive()) return;
    this.segmentActivated.emit({
      id: segment.id,
      kind: segment.id === PENALTY_ID ? 'adjustments' : segment.striped ? 'boost' : 'criterion',
    });
  }
}
