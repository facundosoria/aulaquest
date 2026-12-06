import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterRenderEffect,
  computed,
  inject,
  input,
  model,
  signal,
  viewChild,
  viewChildren,
} from '@angular/core';
import { GenericIcon } from '../icon/icon';

/** One level of a {@link GenericCarousel}. */
export interface GenericCarouselOption {
  /** Stable value stored in the model. */
  value: string;
  /** Visible and accessible option name. */
  label: string;
  /** Skips the option when stepping and ignores clicks on it. */
  disabled?: boolean;
}

let nextId = 0;

/** Pointer travel (px) after which a press is a drag instead of a click. */
const DRAG_START = 4;
/** Pointer travel (px) that moves one step even when it is shorter than an option. */
const DRAG_STEP = 24;
/** Minimum time (ms) between two wheel steps, so one flick does not skip many options. */
const WHEEL_GAP = 150;

/**
 * One-line, data-driven single-value picker. The selected option is centred and bold with a
 * short underline; its neighbours fade out through an edge mask.
 *
 * It moves with the keyboard (Left/Right/Home/End on the focused list), the side arrow buttons,
 * a click on an option, a horizontal drag or swipe, and the wheel. Drag, wheel and arrows are
 * shortcuts: the keyboard always works. The slide animation is off with
 * `prefers-reduced-motion: reduce`.
 *
 * @example
 * ```html
 * <generic-carousel label="Difficulty" [options]="levels" [(value)]="difficulty" />
 * ```
 */
@Component({
  selector: 'generic-carousel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon],
  templateUrl: './carousel.html',
  styleUrl: './carousel.css',
})
export class GenericCarousel {
  /** Levels in display order. */
  readonly options = input<GenericCarouselOption[]>([]);
  /** Accessible name of the list. */
  readonly label = input.required<string>();
  /** Selected option value (two-way). */
  readonly value = model('');
  /** Disables the picker: no focus, no arrows, no input. */
  readonly disabled = input(false);
  /** Wraps from the last option to the first and back. */
  readonly loop = input(true);
  /** Accessible name of the previous arrow. */
  readonly previousLabel = input('Previous');
  /** Accessible name of the next arrow. */
  readonly nextLabel = input('Next');

  private readonly uid = `tpi-carousel-${nextId++}`;
  private readonly viewport = viewChild.required<ElementRef<HTMLElement>>('viewport');
  private readonly track = viewChild.required<ElementRef<HTMLElement>>('track');
  private readonly items = viewChildren<ElementRef<HTMLElement>>('item');
  private readonly size = signal(0);
  private readonly drag = signal(0);
  private pressX: number | null = null;
  private lastWheel = 0;
  private suppressClick = false;

  protected readonly dragging = signal(false);
  protected readonly selectedIndex = computed(() =>
    this.options().findIndex(option => option.value === this.value()),
  );
  protected readonly activeId = computed(() =>
    this.selectedIndex() < 0 ? null : this.optionId(this.selectedIndex()),
  );
  protected readonly canPrevious = computed(() => this.target(-1) !== -1);
  protected readonly canNext = computed(() => this.target(1) !== -1);

  constructor() {
    const observer =
      typeof ResizeObserver === 'undefined'
        ? null
        : new ResizeObserver(() => this.size.set(this.viewport().nativeElement.clientWidth));
    afterRenderEffect(() => {
      observer?.observe(this.viewport().nativeElement);
    });
    inject(DestroyRef).onDestroy(() => observer?.disconnect());

    // Centres the selected option in the viewport, following a drag in progress.
    afterRenderEffect({
      write: () => {
        this.size();
        const selected = this.items()[this.selectedIndex()]?.nativeElement;
        const width = this.viewport().nativeElement.clientWidth;
        const shift = selected ? width / 2 - (selected.offsetLeft + selected.offsetWidth / 2) : 0;
        this.track().nativeElement.style.transform = `translateX(${shift + this.drag()}px)`;
      },
    });
  }

  protected optionId(index: number): string {
    return `${this.uid}-option-${index}`;
  }

  /** Selects an option by click, unless the press was the end of a drag. */
  protected choose(index: number): void {
    if (this.disabled() || this.suppressClick) return;
    const option = this.options()[index];
    if (option && !option.disabled) this.value.set(option.value);
  }

  protected step(direction: 1 | -1): void {
    const index = this.target(direction);
    if (index !== -1 && !this.disabled()) this.value.set(this.options()[index].value);
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (this.disabled()) return;
    const options = this.options();
    let index = -1;
    switch (event.key) {
      case 'ArrowRight':
        this.step(1);
        break;
      case 'ArrowLeft':
        this.step(-1);
        break;
      case 'Home':
        index = options.findIndex(option => !option.disabled);
        break;
      case 'End':
        index = options.length - 1;
        while (index >= 0 && options[index].disabled) index--;
        break;
      default:
        return;
    }
    event.preventDefault();
    if (index !== -1) this.value.set(options[index].value);
  }

  protected onWheel(event: WheelEvent): void {
    if (this.disabled()) return;
    // A vertical wheel only drives the picker while it has focus, so the page still scrolls.
    const horizontal = Math.abs(event.deltaX) > Math.abs(event.deltaY);
    const focused = this.viewport().nativeElement.matches(':focus');
    if (!horizontal && !focused) return;
    const delta = horizontal ? event.deltaX : event.deltaY;
    if (!delta) return;
    event.preventDefault();
    if (event.timeStamp - this.lastWheel < WHEEL_GAP) return;
    this.lastWheel = event.timeStamp;
    this.step(delta > 0 ? 1 : -1);
  }

  protected onPointerDown(event: PointerEvent): void {
    if (this.disabled() || event.button > 0) return;
    this.pressX = event.clientX;
    this.suppressClick = false;
  }

  protected onPointerMove(event: PointerEvent): void {
    if (this.pressX === null) return;
    const dx = event.clientX - this.pressX;
    if (!this.dragging()) {
      if (Math.abs(dx) < DRAG_START) return;
      this.dragging.set(true);
      // Capture only once it is a drag, so a plain click still reaches the option.
      this.viewport().nativeElement.setPointerCapture?.(event.pointerId);
    }
    this.drag.set(dx);
  }

  protected onPointerUp(event: PointerEvent): void {
    if (this.pressX === null) return;
    const dx = event.clientX - this.pressX;
    const wasDragging = this.dragging();
    this.pressX = null;
    this.dragging.set(false);
    this.drag.set(0);
    if (!wasDragging) return;
    this.suppressClick = true;
    setTimeout(() => (this.suppressClick = false));
    const width = this.items()[this.selectedIndex()]?.nativeElement.offsetWidth || 80;
    let steps = Math.round(Math.abs(dx) / width);
    if (steps === 0 && Math.abs(dx) >= DRAG_STEP) steps = 1;
    // Dragging the track to the left reveals the next options.
    for (let i = 0; i < steps; i++) this.step(dx < 0 ? 1 : -1);
  }

  protected onPointerCancel(): void {
    this.pressX = null;
    this.dragging.set(false);
    this.drag.set(0);
  }

  /** Index reached by one step, or -1 when there is none (end of a non-looping list). */
  private target(direction: 1 | -1): number {
    const options = this.options();
    const count = options.length;
    const current = this.selectedIndex();
    // With nothing selected, the first step lands on the first (or last) enabled option.
    const from = current < 0 ? (direction === 1 ? -1 : count) : current;
    for (let offset = 1; offset <= count; offset++) {
      let index = from + direction * offset;
      if (this.loop()) index = ((index % count) + count) % count;
      else if (index < 0 || index >= count) return -1;
      if (index !== current && !options[index].disabled) return index;
    }
    return -1;
  }
}
