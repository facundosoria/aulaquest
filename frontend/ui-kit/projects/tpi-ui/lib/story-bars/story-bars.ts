import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  input,
  model,
  signal,
  viewChildren,
} from '@angular/core';

/**
 * Instagram-stories-style pagination bar for bento widgets.
 *
 * Each segment is 36px wide with a 3px visual track inside a 28px tall hit area (WCAG 2.2 AA).
 * Supports `manual` mode and `auto` mode (6s progress fill per slide, pauses on hover/focus or
 * when `paused` is true, and stops after one full pass). ArrowLeft / ArrowRight navigate while
 * focus is inside the group.
 *
 * @example
 * ```html
 * <generic-story-bars
 *   [count]="3"
 *   [(activeIndex)]="current"
 *   mode="auto"
 *   groupLabel="Elegir desafío"
 * />
 * ```
 */
@Component({
  selector: 'generic-story-bars',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './story-bars.html',
  styleUrl: './story-bars.css',
  host: {
    '[class.is-paused]': 'paused()',
  },
})
export class GenericStoryBars {
  private readonly buttons = viewChildren<ElementRef<HTMLButtonElement>>('barBtn');

  /** Total number of slides. Component renders nothing when `count <= 1`. */
  readonly count = input.required<number>();
  /** Zero-based index of the currently active slide (two-way bindable). */
  readonly activeIndex = model(0);
  /** `auto` fills the active bar over `durationMs` and advances once through the slides. */
  readonly mode = input<'auto' | 'manual'>('manual');
  /** Duration of each slide in milliseconds when `mode === 'auto'`. Defaults to `6000`. */
  readonly durationMs = input(6000);
  /** External pause trigger (e.g. when the parent widget is hovered or focused). */
  readonly paused = input(false, { transform: booleanAttribute });
  /** Accessible name of the pagination group. */
  readonly groupLabel = input('Paginación');
  /** Optional per-slide accessible labels. Falls back to `"Elemento i de N"`. */
  readonly itemLabels = input<readonly string[]>([]);

  /** Tracks whether the single automatic pass has already completed. */
  protected readonly finishedCycle = signal(false);

  protected readonly indices = computed(() =>
    Array.from({ length: Math.max(0, Math.floor(this.count())) }, (_, i) => i),
  );

  protected readonly safeIndex = computed(() => {
    const total = this.indices().length;
    if (total === 0) return 0;
    return Math.min(Math.max(0, this.activeIndex()), total - 1);
  });

  protected readonly isAutoRunning = computed(
    () => this.mode() === 'auto' && !this.finishedCycle() && this.indices().length > 1,
  );

  protected labelFor(index: number): string {
    const custom = this.itemLabels()[index];
    if (custom) return custom;
    return `Elemento ${index + 1} de ${this.indices().length}`;
  }

  protected select(index: number): void {
    const total = this.indices().length;
    if (total <= 0) return;
    const clamped = Math.min(Math.max(0, index), total - 1);
    this.finishedCycle.set(false);
    this.activeIndex.set(clamped);
  }

  protected onAnimationEnd(index: number): void {
    if (!this.isAutoRunning() || index !== this.safeIndex()) return;
    const next = index + 1;
    if (next >= this.indices().length) {
      this.finishedCycle.set(true);
      return;
    }
    this.activeIndex.set(next);
  }

  protected onKeydown(event: KeyboardEvent): void {
    const total = this.indices().length;
    if (total <= 1) return;

    let next: number | null = null;
    if (event.key === 'ArrowRight') {
      next = (this.safeIndex() + 1) % total;
    } else if (event.key === 'ArrowLeft') {
      next = (this.safeIndex() - 1 + total) % total;
    } else if (event.key === 'Home') {
      next = 0;
    } else if (event.key === 'End') {
      next = total - 1;
    }

    if (next === null) return;
    event.preventDefault();
    this.select(next);
    this.buttons()[next]?.nativeElement.focus();
  }
}
