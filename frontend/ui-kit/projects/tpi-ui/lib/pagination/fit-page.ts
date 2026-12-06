import {
  DestroyRef,
  Directive,
  ElementRef,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

/** Measured result capacity. The consumer retains ownership of pagination and data loading. */
export interface GenericPageCapacity {
  /** Columns fitting the measured area, at least one. */
  columns: number;
  /** Rows fitting the measured area, at least one. */
  rows: number;
  /** Product of columns and rows. */
  pageSize: number;
}

/** Observes a bounded result area, reserving footer space even when its pager is hidden. */
@Directive({ selector: '[genericFitPage]', exportAs: 'genericFitPage' })
export class GenericFitPage {
  /** Measured minimum width of an item. */
  readonly itemWidth = input.required<number>();
  /** Measured item height, including text and actions. */
  readonly itemHeight = input.required<number>();
  /** Space between columns and rows. */
  readonly gap = input(16);
  /** Height reserved for the pager regardless of whether it is visible. */
  readonly footerHeight = input(64);
  /** Optional column limit, e.g. one for list views. */
  readonly maxColumns = input(Number.MAX_SAFE_INTEGER);
  /** Emits when a measured capacity changes; never emits from server-side rendering. */
  readonly capacityChange = output<GenericPageCapacity>();

  private readonly area = signal<{ width: number; height: number } | null>(null);

  /** Latest measured capacity, or null until the first observer delivery. */
  readonly capacity = computed<GenericPageCapacity | null>(
    () => {
      const area = this.area();
      if (!area || area.width <= 0 || area.height <= 0) return null;
      const positive = (value: number, fallback: number) =>
        Number.isFinite(value) ? Math.max(fallback, value) : fallback;
      const gap = positive(this.gap(), 0);
      const width = positive(this.itemWidth(), 1);
      const height = positive(this.itemHeight(), 1);
      const columns = Math.max(
        1,
        Math.min(
          Math.floor(positive(this.maxColumns(), 1)),
          Math.floor((area.width + gap) / (width + gap)),
        ),
      );
      const rows = Math.max(
        1,
        Math.floor((area.height - positive(this.footerHeight(), 0) + gap) / (height + gap)),
      );
      return { columns, rows, pageSize: columns * rows };
    },
    { equal: (a, b) => a?.columns === b?.columns && a?.rows === b?.rows },
  );

  constructor() {
    const host = inject<ElementRef<HTMLElement>>(ElementRef);
    const destroy = inject(DestroyRef);
    afterNextRender(() => {
      if (typeof ResizeObserver === 'undefined') return;
      const observer = new ResizeObserver(entries => {
        const rect = entries[0]?.contentRect;
        if (rect) this.area.set({ width: rect.width, height: rect.height });
      });
      observer.observe(host.nativeElement);
      destroy.onDestroy(() => observer.disconnect());
    });
    effect(() => {
      const capacity = this.capacity();
      if (capacity) this.capacityChange.emit(capacity);
    });
  }
}
