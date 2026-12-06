import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';

/**
 * Full-width "Mis cursos" layout container (`LAYOUT.md`).
 *
 * - **Desktop (≥ 960px):** 3 wide equal columns with `16px` gap. With fewer than 3 courses, cards
 *   keep their `1/3` width (never stretch). With more than 3 courses, becomes a horizontal carousel
 *   showing 3 cards at a time, advancing 1 card per click via side `‹` `›` buttons (≥ 36×36px) or
 *   `ArrowLeft` / `ArrowRight` keyboard navigation, with no visible scrollbar.
 * - **Tablet (< 960px):** 2 equal columns (carousel when > 2 cards).
 * - **Mobile (< 640px):** horizontal carousel with `1.2` cards visible (`200px` height).
 *
 * @example
 * ```html
 * <generic-course-strip title="Mis cursos" [itemCount]="courses().length">
 *   @for (c of courses(); track c.id) {
 *     <generic-course-card [title]="c.name" [level]="c.level" [progress]="c.progress" … />
 *   }
 * </generic-course-strip>
 * ```
 */
@Component({
  selector: 'generic-course-strip',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './course-strip.html',
  styleUrl: './course-strip.css',
})
export class GenericCourseStrip {
  private readonly destroyRef = inject(DestroyRef);
  private readonly trackRef = viewChild<ElementRef<HTMLElement>>('track');

  /** Section heading. Set to `''` to omit the header row. */
  readonly title = input('Mis cursos');
  /** Number of projected course cards; used to switch cleanly between static 5-col grid and carousel. */
  readonly itemCount = input(0);
  /** Accessible label for the previous-course button. */
  readonly prevLabel = input('Cursos anteriores');
  /** Accessible label for the next-course button. */
  readonly nextLabel = input('Cursos siguientes');

  protected readonly canPrev = signal(false);
  protected readonly canNext = signal(false);
  protected readonly isOverflowing = signal(false);
  private readonly visibleSlots = signal(3);

  /** Activates horizontal carousel mode whenever items exceed the visible columns for the container width. */
  protected readonly isCarousel = computed(
    () => this.itemCount() > this.visibleSlots() || this.isOverflowing(),
  );

  constructor() {
    afterNextRender(() => {
      const el = this.trackRef()?.nativeElement;
      if (!el) return;
      this.syncScrollState();

      if (typeof ResizeObserver !== 'undefined') {
        const ro = new ResizeObserver(() => this.syncScrollState());
        ro.observe(el);
        this.destroyRef.onDestroy(() => ro.disconnect());
      }
    });

    effect(() => {
      this.itemCount();
      queueMicrotask(() => this.syncScrollState());
    });
  }

  protected step(direction: -1 | 1): void {
    const el = this.trackRef()?.nativeElement;
    if (!el) return;
    const firstCard = el.firstElementChild as HTMLElement | null;
    const gap =
      parseFloat(getComputedStyle(el).columnGap || getComputedStyle(el).gap || '16') || 16;
    const cardStep = firstCard ? firstCard.getBoundingClientRect().width + gap : el.clientWidth / 3;
    if (typeof el.scrollBy === 'function') {
      el.scrollBy({ left: direction * cardStep, behavior: 'smooth' });
    } else {
      el.scrollLeft += direction * cardStep;
    }
    queueMicrotask(() => this.syncScrollState());
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (!this.isCarousel()) return;
    if (event.key === 'ArrowRight') {
      event.preventDefault();
      this.step(1);
    } else if (event.key === 'ArrowLeft') {
      event.preventDefault();
      this.step(-1);
    }
  }

  protected syncScrollState(): void {
    const el = this.trackRef()?.nativeElement;
    if (!el) return;
    const width = el.clientWidth;
    if (width > 0) {
      this.visibleSlots.set(width < 640 ? 1 : width < 960 ? 2 : 3);
    }
    const maxScroll = Math.max(0, el.scrollWidth - el.clientWidth);
    this.isOverflowing.set(maxScroll > 2);
    this.canPrev.set(el.scrollLeft > 2);
    this.canNext.set(el.scrollLeft < maxScroll - 2);
  }
}
