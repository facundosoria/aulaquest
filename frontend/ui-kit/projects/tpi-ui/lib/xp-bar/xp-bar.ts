import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  OnDestroy,
  TemplateRef,
  booleanAttribute,
  computed,
  effect,
  input,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';
import { GenericProgress } from '../progress/progress';
import { ArcadeSize, ArcadeTone, Tone, toColorTone, toTone } from '../types';
import { DisplayXpBarSegment, XpBarGroup, XpBarSegment } from './xp-bar.models';

export * from './xp-bar.models';

/**
 * Experience bar towards the next level, with optional level chip and
 * interactive segmented XP breakdown support for evaluations and boosts.
 */
@Component({
  selector: 'generic-xp-bar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericProgress, NgTemplateOutlet],
  templateUrl: './xp-bar.html',
  styleUrl: './xp-bar.css',
  host: {
    '[class.animated]': 'isAnimated()',
    '[class.is-disabled]': 'disabled()',
    '[class.is-loading]': 'loading()',
    '[class.is-empty]': 'isEmpty()',
  },
})
export class GenericXpBar implements OnDestroy {
  /** Experience earned towards the current level or total earned in segmented breakdown. */
  readonly currentXp = input.required<number>();

  /** Experience needed to complete the current level or scale maximum. */
  readonly levelXp = input.required<number>();

  /** Level shown next to the bar. `null` hides the chip. */
  readonly level = input<number | null>(null);

  /** Semantic tone for the progress bar when in single-fill mode. */
  readonly tone = input<Exclude<Tone, 'neutral'>, Exclude<ArcadeTone, 'neutral'>>('gold', {
    transform: toColorTone,
  });

  /** Short unit shown beside the amounts. */
  readonly caption = input('XP');

  /** Visible prefix of the level chip. */
  readonly levelLabel = input('Nivel');

  /** Whether to animate experience bar fill changes. Defaults to `false` for backward compatibility. */
  readonly animated = input(false, { transform: booleanAttribute });

  /**
   * Key to re-trigger the segmented entrance animation sequence. The sequence only restarts when
   * this key or the list of segment ids changes: updating the values of the same segments does
   * not replay it, so change the key when the amounts should animate again.
   */
  readonly animationKey = input<string | null>(null);

  /** Builds the accessible name from current and required experience when not in segmented mode. */
  readonly xpLabel = input(
    (current: number, required: number) => `Experiencia: ${current} de ${required}`,
  );

  /** List of evaluation and boost segments for the interactive segmented breakdown. */
  readonly segments = input<readonly XpBarSegment[]>([]);

  /** Optional group summaries displayed above the segmented bar (e.g. Criteria / Boosts). */
  readonly groups = input<readonly XpBarGroup[]>([]);

  /** Custom width percentage of the filled track (e.g. 76 for 76%), clamped to 0-100; non-finite values count as 0. */
  readonly fillPercent = input<number | null>(null);

  /** Explicit accessible name override for the whole bar (takes precedence over `ariaLabel`). */
  readonly ariaLabelOverride = input<string>('');

  /** Whether interactive segments and navigation actions are enabled. */
  readonly interactive = input(true, { transform: booleanAttribute });

  /** Whether the component is in a disabled state. */
  readonly disabled = input(false, { transform: booleanAttribute });

  /** Whether the component is in a loading state. */
  readonly loading = input(false, { transform: booleanAttribute });

  /** Size variant of the bar: 'sm' | 'md' | 'lg'. */
  readonly size = input<ArcadeSize>('md');

  /** Whether to render the chip legend below the segmented bar. */
  readonly showLegend = input(false, { transform: booleanAttribute });

  /** Formatter for each segment's accessible name. */
  readonly segmentAriaLabel = input<(segment: XpBarSegment) => string>((segment: XpBarSegment) => {
    if (segment.ariaLabel) {
      return segment.ariaLabel;
    }
    const name = segment.label ?? '';
    const val = segment.valueText ?? `${segment.value ?? 0}`;
    const sign = segment.striped ? '+' : '';
    const cap = this.caption();
    return `${name}: ${sign}${val} ${cap}`.trim();
  });

  /** Formatter for the active-label action button's accessible name. */
  readonly activeActionAriaLabel = input<(segment: XpBarSegment) => string>(
    (segment: XpBarSegment) => {
      const name = segment.label ?? '';
      const val = segment.valueText ?? `${segment.value ?? 0}`;
      const sign = segment.striped ? '+' : '';
      const cap = this.caption();
      return `Ir a ${name} (${sign}${val} ${cap})`.trim();
    },
  );

  /** Custom template to project or override the active-label floating action. */
  readonly activeActionTemplate = input<TemplateRef<{
    $implicit: DisplayXpBarSegment;
    active: DisplayXpBarSegment;
  }> | null>(null);

  /** Two-way bindable active segment identifier. */
  readonly activeId = model<string | null>(null);

  /** Emitted when a segment or its floating active label is activated via click, Enter, or Space. */
  readonly segmentActivated = output<XpBarSegment>();

  /** Emitted when mouse enters or leaves a segment. */
  readonly segmentHover = output<DisplayXpBarSegment | null>();

  /** Emitted when keyboard focus moves into or out of a segment. */
  readonly segmentFocus = output<DisplayXpBarSegment | null>();

  protected readonly hoveredId = signal<string | null>(null);
  protected readonly focusedId = signal<string | null>(null);
  protected readonly animatedId = signal<string | null>(null);
  protected readonly isBarAnimated = signal(false);

  private sequenceTimers: ReturnType<typeof setTimeout>[] = [];
  private lastAnimatedSignature: string | null = null;
  private animationFrame: number | null = null;

  /** Total earned XP (the `currentXp` input). */
  protected readonly earnedXp = computed(() => this.currentXp());

  /** Effective maximum value used for width calculations and labels (`levelXp` when positive). */
  protected readonly effectiveMax = computed(() => {
    const levelVal = this.levelXp();
    return levelVal > 0 ? levelVal : null;
  });

  /** Fill percentage of the track (0-100), or null for full track default when max is absent. */
  protected readonly effectiveFillPercent = computed<number | null>(() => {
    const explicit = this.fillPercent();
    if (explicit !== null && explicit !== undefined) {
      return Number.isFinite(explicit) ? Math.min(100, Math.max(0, explicit)) : 0;
    }
    const maxVal = this.effectiveMax();
    const earnedVal = this.earnedXp();
    if (maxVal !== null && maxVal > 0) {
      if (earnedVal <= 0) {
        return 0;
      }
      return Math.min(100, (earnedVal / maxVal) * 100);
    }
    return null;
  });

  /** Resolved segment models with normalized labels, colors, and proportional widths. */
  protected readonly resolvedSegments = computed<DisplayXpBarSegment[]>(() => {
    const list = this.segments();
    const total = list.reduce((sum, s) => sum + Math.max(0, s.value ?? 0), 0);

    return list.map((seg, index) => {
      const resolvedLabel = seg.label ?? '';
      const resolvedValue = Math.max(0, seg.value ?? 0);
      const formattedValue = seg.valueText ?? `${resolvedValue}`;
      const isBoost = Boolean(seg.striped);

      let resolvedColor: string;
      if (seg.color) {
        resolvedColor = seg.color;
      } else if (seg.tone) {
        if (seg.tone.startsWith('--')) {
          resolvedColor = `var(${seg.tone})`;
        } else {
          const tone = toTone(seg.tone as ArcadeTone);
          resolvedColor = `var(--accent-${tone})`;
        }
      } else {
        resolvedColor = `var(--category-${(index % 8) + 1})`;
      }

      const flexGrow = total > 0 ? (resolvedValue > 0 ? resolvedValue : 0) : 1;

      return {
        ...seg,
        resolvedLabel,
        resolvedValue,
        formattedValue,
        resolvedColor,
        isBoost,
        flexGrow,
      };
    });
  });

  /** Active segment resolved from hover, focus, two-way activeId, or sequential animation. */
  protected readonly activeSegment = computed<DisplayXpBarSegment | null>(() => {
    const activeId = this.hoveredId() ?? this.focusedId() ?? this.activeId() ?? this.animatedId();
    if (!activeId) {
      return null;
    }
    return this.resolvedSegments().find(segment => segment.id === activeId) ?? null;
  });

  /** Center horizontal percentage of the active segment inside the track. */
  protected readonly activeSegmentCenter = computed(() => {
    const active = this.activeSegment();
    if (!active) {
      return 50;
    }
    const segments = this.resolvedSegments();
    const total = segments.reduce((sum, segment) => sum + segment.resolvedValue, 0);
    const fillScale = (this.effectiveFillPercent() ?? 100) / 100;

    if (total <= 0) {
      const idx = segments.findIndex(s => s.id === active.id);
      if (idx >= 0 && segments.length > 0) {
        return ((idx + 0.5) / segments.length) * 100 * fillScale;
      }
      return 50;
    }

    let before = 0;
    for (const segment of segments) {
      const value = segment.resolvedValue;
      if (segment.id === active.id) {
        return ((before + value / 2) / total) * 100 * fillScale;
      }
      before += value;
    }
    return 50;
  });

  /** Scale maximum used by both the visual and the label in single-fill mode. */
  protected readonly singleMax = computed(() => this.effectiveMax() ?? 100);

  /** Accessible name of the whole XP bar (computed; `ariaLabelOverride` takes precedence). */
  readonly ariaLabel = computed(() => {
    const explicit = this.ariaLabelOverride();
    if (explicit) {
      return explicit;
    }

    const segments = this.resolvedSegments();
    if (segments.length === 0) {
      return this.xpLabel()(this.earnedXp(), this.singleMax());
    }

    const parts = segments.map(
      s => `${s.resolvedLabel}: ${s.isBoost ? '+' : ''}${s.formattedValue} ${this.caption()}`,
    );

    const maxVal = this.effectiveMax();
    const earnedVal = this.earnedXp();
    if (maxVal !== null && maxVal > 0) {
      parts.push(`Total: ${earnedVal} de ${maxVal} ${this.caption()}`);
    } else {
      parts.push(`Total: ${earnedVal} ${this.caption()}`);
    }

    return parts.join('. ');
  });

  /** Whether the user or environment prefers reduced motion. Guarded for SSR and test environments. */
  private isReducedMotion(): boolean {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return false;
    }
    return window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  }

  /** Whether the bar should visually animate, taking reduced-motion preferences into account. */
  readonly isAnimated = computed(() => this.animated() && !this.isReducedMotion());

  /** Whether the bar is empty. */
  protected readonly isEmpty = computed(() => {
    return (
      (this.segments().length === 0 && this.currentXp() === 0) || this.effectiveFillPercent() === 0
    );
  });

  private readonly animationEffect = effect(() => {
    const isAnim = this.animated();
    const key = this.animationKey();
    const segments = this.resolvedSegments();
    const ids = segments.map(s => s.id);
    untracked(() => {
      if (!isAnim || segments.length === 0) {
        this.lastAnimatedSignature = null;
        this.clearHoverIfMissing(ids);
        this.cancelAnimation();
        this.isBarAnimated.set(false);
        return;
      }

      // Identical content: keep the running sequence alive instead of restarting it.
      const signature = `${key ?? ''}::${ids.join(',')}`;
      if (signature === this.lastAnimatedSignature) {
        return;
      }
      this.lastAnimatedSignature = signature;

      this.hoveredId.set(null);
      this.focusedId.set(null);
      this.cancelAnimation();
      this.isBarAnimated.set(false);

      if (this.isReducedMotion()) {
        return;
      }

      if (typeof requestAnimationFrame !== 'function') {
        this.isBarAnimated.set(true);
      } else {
        this.animationFrame = requestAnimationFrame(() => {
          this.animationFrame = null;
          this.isBarAnimated.set(true);
        });
      }

      segments.forEach((segment, index) => {
        const startMs = index * 900;
        if (startMs === 0) {
          this.animatedId.set(segment.id);
        } else {
          this.sequenceTimers.push(setTimeout(() => this.animatedId.set(segment.id), startMs));
        }
      });
      this.sequenceTimers.push(setTimeout(() => this.clearSequence(), segments.length * 900));
    });
  });

  private clearHoverIfMissing(ids: readonly string[]): void {
    const hovered = this.hoveredId();
    if (hovered !== null && !ids.includes(hovered)) {
      this.hoveredId.set(null);
    }
    const focused = this.focusedId();
    if (focused !== null && !ids.includes(focused)) {
      this.focusedId.set(null);
    }
  }

  private cancelAnimation(): void {
    if (this.animationFrame !== null && typeof cancelAnimationFrame === 'function') {
      cancelAnimationFrame(this.animationFrame);
    }
    this.animationFrame = null;
    this.clearSequence();
  }

  ngOnDestroy(): void {
    this.cancelAnimation();
  }

  private clearSequence(): void {
    for (const timer of this.sequenceTimers) {
      clearTimeout(timer);
    }
    this.sequenceTimers = [];
    this.animatedId.set(null);
  }

  protected onSegmentHover(id: string | null): void {
    this.hoveredId.set(id);
    const resolved = id ? (this.resolvedSegments().find(s => s.id === id) ?? null) : null;
    this.segmentHover.emit(resolved);
  }

  protected onSegmentFocus(id: string): void {
    this.focusedId.set(id);
    const resolved = this.resolvedSegments().find(s => s.id === id) ?? null;
    this.segmentFocus.emit(resolved);
  }

  protected onSegmentBlur(event: FocusEvent): void {
    const next = event.relatedTarget as HTMLElement | null;
    if (next?.closest('.bar-active')) {
      return;
    }
    this.focusedId.set(null);
  }

  protected onActiveActionBlur(event: FocusEvent): void {
    const next = event.relatedTarget as HTMLElement | null;
    if (next?.closest('.segment')) {
      return;
    }
    this.focusedId.set(null);
  }

  protected onActivateSegment(segment: XpBarSegment): void {
    if (!this.interactive() || this.disabled() || segment.disabled) {
      return;
    }
    this.activeId.set(segment.id);
    this.segmentActivated.emit(segment);
  }
}
