import { createDragRef, createDropListRef, DragRef, DropListRef } from '@angular/cdk/drag-drop';
import {
  afterNextRender,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  forwardRef,
  inject,
  Injector,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';
import {
  GENERIC_WIDGET_REORDER,
  GenericWidgetMoveDirection,
  GenericWidgetReorderContext,
} from '../widget/widget.models';
import {
  handleWidgetDragOver,
  isLeavingDropTarget,
  parseWidgetDrop,
} from '../widget-picker/widget-drop';
import { GenericWidgetPickerSelection } from '../widget-picker/widget-picker';
import { GenericWidgetGridReorder, toGridReorder } from './reorder-indices';

/** Texts of {@link GenericWidgetGrid}. */
export interface GenericWidgetGridLabels {
  /** Accessible name of the group of widgets. */
  readonly grid: string;
  /** Text of the empty state, which is also the button that asks to add widgets. */
  readonly empty: string;
}

/** Spanish defaults used when `labels` does not override a text. */
const DEFAULT_GRID_LABELS: GenericWidgetGridLabels = {
  grid: 'Widgets',
  empty: 'Hacé clic acá para agregar widgets',
};

export type { GenericWidgetGridReorder } from './reorder-indices';

/**
 * 2D Bento grid that lays out student and professor dashboard widgets across 4 columns (2 on
 * medium containers, 1 on narrow containers) with uniform modular row height (`--tpi-bento-row`).
 *
 * Project widgets directly or wrapped in `[genericWidgetSlot]`. Every cell stretches to 100% of
 * its assigned row height so adjacent cards always align cleanly.
 *
 * Toggle `[(customizing)]` to surface Bento guidelines, 1-click/keyboard proportion selectors,
 * keyboard move grips, and bottom-right corner snap resizing without conflicting with `cdkDrag`.
 * Use `runTransition(() => ...)` around layout mutations for crisp 2D FLIP animations.
 *
 * @example
 * ```html
 * <generic-widget-grid #grid reorderable [(customizing)]="editing" (reordered)="move($event)">
 *   <generic-graded-work-widget layout="2x1" [items]="grades()" (layoutChange)="resize('grades', $event)" />
 * </generic-widget-grid>
 * ```
 */
@Component({
  selector: 'generic-widget-grid',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './widget-grid.html',
  styleUrl: './widget-grid.css',
  providers: [
    { provide: GENERIC_WIDGET_REORDER, useExisting: forwardRef(() => GenericWidgetGrid) },
  ],
})
export class GenericWidgetGrid implements GenericWidgetReorderContext {
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly gridEl = viewChild<ElementRef<HTMLElement>>('grid');

  /** Shows the dashed "add widgets" box instead of the widgets. */
  readonly empty = input(false, { transform: booleanAttribute });
  /** Lets widgets be dragged by their header to reorder them. Off by default. */
  readonly reorderable = input(false, { transform: booleanAttribute });
  /** Activates Bento customization controls (guides, 1-click proportion selector, corner resize handle). */
  readonly customizing = model(false);
  /** Enables crisp 2D FLIP transitions when calling `runTransition`. Respects `prefers-reduced-motion`. */
  readonly animateLayout = input(true, { transform: booleanAttribute });
  /**
   * Enables CSS `grid-auto-flow: dense`. Off by default because visual backfilling can diverge
   * from DOM tab order (WCAG 2.4.3); prefer `packBentoLayout()` on the layout array instead.
   */
  readonly dense = input(false, { transform: booleanAttribute });
  /** Overrides the default Spanish texts. */
  readonly labels = input<Partial<GenericWidgetGridLabels>>({});

  /** Emits when the user activates the empty box. */
  readonly addRequested = output<void>();
  /** Emits when the user drops a dragged widget in a new position; the consumer reorders its list. */
  readonly reordered = output<GenericWidgetGridReorder>();
  /** Emits when a widget preview from {@link GenericWidgetPicker} is dropped onto the grid. */
  readonly externalDrop = output<GenericWidgetPickerSelection>();

  protected readonly dropActive = signal(false);
  protected readonly text = computed(() => ({ ...DEFAULT_GRID_LABELS, ...this.labels() }));

  constructor() {
    effect(onCleanup => {
      const grid = this.gridEl()?.nativeElement;
      if (!grid || !this.reorderable()) return;
      onCleanup(this.enableDragging(grid));
    });
  }

  protected onDragOver(event: DragEvent): void {
    if (handleWidgetDragOver(event)) this.dropActive.set(true);
  }

  protected onDragLeave(event: DragEvent): void {
    if (isLeavingDropTarget(event)) this.dropActive.set(false);
  }

  protected onDrop(event: DragEvent): void {
    this.dropActive.set(false);
    const selection = parseWidgetDrop(event);
    if (selection) this.externalDrop.emit(selection);
  }

  /**
   * Captures slot positions before `mutate()`, executes `mutate()`, and plays a 2D FLIP transition
   * on moved or resized widgets without deforming typography (`translate3d` on slots, soft reveal
   * on resized bodies). Honors `prefers-reduced-motion: reduce`.
   */
  runTransition(mutate: () => void, addedSelector?: string): void {
    const grid = this.gridEl()?.nativeElement;
    if (!grid || !this.animateLayout() || this.prefersReducedMotion()) {
      mutate();
      return;
    }

    const children = this.animatableBoxes(grid);
    const before = new Map<HTMLElement | string, DOMRect>();
    children.forEach((box, idx) => {
      const key = this.trackKeyOf(box, idx);
      before.set(key, box.getBoundingClientRect());
    });

    mutate();

    afterNextRender(
      () => {
        const currentGrid = this.gridEl()?.nativeElement;
        if (!currentGrid) return;
        const addedEl = addedSelector
          ? currentGrid.querySelector<HTMLElement>(addedSelector)
          : null;
        const afterChildren = this.animatableBoxes(currentGrid);

        afterChildren.forEach((box, idx) => {
          if (typeof box.animate !== 'function') return;
          if (addedEl && (box === addedEl || box.contains(addedEl))) {
            box.animate(
              [
                { opacity: 0, transform: 'translate3d(0, 8px, 0) scale(0.985)' },
                { opacity: 1, transform: 'none' },
              ],
              { duration: 220, easing: 'cubic-bezier(0.16, 1, 0.3, 1)' },
            );
            return;
          }

          const key = this.trackKeyOf(box, idx);
          const prev = before.get(key);
          if (!prev) return;
          const after = box.getBoundingClientRect();
          const dx = prev.left - after.left;
          const dy = prev.top - after.top;
          const resized =
            Math.abs(prev.width - after.width) > 3 || Math.abs(prev.height - after.height) > 3;
          if (Math.abs(dx) < 1 && Math.abs(dy) < 1 && !resized) return;

          box.animate(
            [
              {
                opacity: resized ? 0.92 : 1,
                transform: `translate3d(${dx}px, ${dy}px, 0)`,
              },
              { opacity: 1, transform: 'none' },
            ],
            { duration: 220, easing: 'cubic-bezier(0.16, 1, 0.3, 1)' },
          );

          if (resized) {
            const body = box.querySelector<HTMLElement>('.widget-body');
            body?.animate?.(
              [
                { opacity: 0.35, transform: 'translate3d(0, 4px, 0)' },
                { opacity: 1, transform: 'none' },
              ],
              { duration: 180, delay: 40, easing: 'cubic-bezier(0.16, 1, 0.3, 1)' },
            );
          }
        });
      },
      { injector: this.injector },
    );
  }

  /**
   * Keyboard-accessible alternative to pointer dragging: moves the slot containing `element`
   * by one step or to the start/end of the grid, animates via FLIP, and preserves grip focus.
   * Returns `false` when nothing moved (already at that edge, or the element is not in the grid).
   */
  readonly requestMove = (element: HTMLElement, direction: GenericWidgetMoveDirection): boolean => {
    const grid = this.gridEl()?.nativeElement;
    if (!grid) return false;
    const children = Array.from(grid.children) as HTMLElement[];
    const previousIndex = children.findIndex(child => child === element || child.contains(element));
    if (previousIndex === -1) return false;

    let currentIndex = previousIndex;
    if (direction === 'prev') currentIndex = Math.max(0, previousIndex - 1);
    else if (direction === 'next') currentIndex = Math.min(children.length - 1, previousIndex + 1);
    else if (direction === 'first') currentIndex = 0;
    else if (direction === 'last') currentIndex = children.length - 1;
    if (currentIndex === previousIndex) return false;

    const move: GenericWidgetGridReorder = { previousIndex, currentIndex };
    this.runTransition(() => {
      this.reordered.emit(move);
    });
    afterNextRender(
      () => {
        const currentGrid = this.gridEl()?.nativeElement;
        if (!currentGrid) return;
        const target = (Array.from(currentGrid.children) as HTMLElement[])[currentIndex];
        target?.querySelector<HTMLElement>('.widget-grip')?.focus();
      },
      { injector: this.injector },
    );
    return true;
  };

  private prefersReducedMotion(): boolean {
    const doc = this.host.nativeElement.ownerDocument;
    if (doc.documentElement.getAttribute('data-a11y-motion') === 'reduce') return true;
    const win = doc.defaultView;
    return (
      typeof win?.matchMedia === 'function' &&
      win.matchMedia('(prefers-reduced-motion: reduce)').matches
    );
  }

  private animatableBoxes(grid: HTMLElement): HTMLElement[] {
    return (Array.from(grid.children) as HTMLElement[]).map(child => this.boxOf(child));
  }

  private trackKeyOf(box: HTMLElement, fallbackIndex: number): HTMLElement | string {
    const attr =
      box.getAttribute('data-widget') ??
      box.closest('[data-widget]')?.getAttribute('data-widget') ??
      box.getAttribute('id');
    return attr ? `id:${attr}` : box || `idx:${fallbackIndex}`;
  }

  /**
   * The element of `child` that draws the box on the grid. The specific widgets (`generic-graded-work-widget`
   * and the like) are `display: contents` and the `generic-widget` inside is the grid item: dragging
   * the empty wrapper would measure a 0×0 box and show an empty copy.
   */
  private boxOf(child: HTMLElement): HTMLElement {
    const view = child.ownerDocument.defaultView;
    let box = child;
    while (view?.getComputedStyle(box).display === 'contents' && box.firstElementChild) {
      box = box.firstElementChild as HTMLElement;
    }
    return box;
  }

  /**
   * The copy that follows the pointer is appended to `<body>`: the grid is a layout container,
   * and inside it the copy would be positioned and clipped against the grid instead of the page.
   * Out there the component styles do not reach it, so it is lifted with crisp 2D elevation.
   */
  private liftPreview(document: Document): void {
    const preview = document.querySelector<HTMLElement>('.cdk-drag-preview');
    if (!preview) return;
    Object.assign(preview.style, {
      boxSizing: 'border-box',
      cursor: 'grabbing',
      opacity: '0.96',
      borderRadius: 'var(--radius-card, 12px)',
      boxShadow: 'var(--shadow-popover, 0 14px 32px rgb(15 23 42 / 0.22))',
    });
  }

  /**
   * Makes every child of `grid` draggable by its header and sorts them in place. The widgets are
   * projected, so the grid finds them in the DOM and follows the ones the consumer adds or removes.
   * Returns the function that undoes it all.
   */
  private enableDragging(grid: HTMLElement): () => void {
    const dropList: DropListRef = createDropListRef(this.injector, grid).withOrientation('mixed');
    const drags = new Map<HTMLElement, DragRef>();
    // The header each item was given `touch-action: pan-y` on, to give it back when dragging stops.
    const headers = new Map<HTMLElement, HTMLElement>();
    let dragging = false;
    // Position among the grid's children of each registered item: the CDK counts only those.
    const positions: number[] = [];

    const sync = () => {
      const items: DragRef[] = [];
      const present = new Set<HTMLElement>();
      positions.length = 0;
      for (const [position, child] of (Array.from(grid.children) as HTMLElement[]).entries()) {
        const item = this.boxOf(child);
        const header = item.querySelector<HTMLElement>('.widget-head, .wc-header, header');
        if (!header) continue;
        present.add(item);
        let drag = drags.get(item);
        if (!drag) {
          drag = createDragRef(this.injector, item, {
            dragStartThreshold: 5,
            pointerDirectionChangeThreshold: 5,
          }).withPreviewContainer('global');
          drag.dragStartDelay = { touch: 250, mouse: 0 };
          drag.started.subscribe(() => {
            dragging = true;
            queueMicrotask(() => this.liftPreview(grid.ownerDocument));
          });
          drag.ended.subscribe(() => {
            dragging = false;
            sync();
          });
          drags.set(item, drag);
        }
        drag.withHandles([header]);
        positions.push(position);
        // The CDK blocks scrolling from a handle (touch-action: none). A finger that starts on a
        // header must still scroll the page, so touch drags only after a short press and the
        // handle allows vertical panning until then.
        header.style.touchAction = 'pan-y';
        header.style.cursor = 'grab';
        headers.set(item, header);
        items.push(drag);
      }
      for (const [item, drag] of drags) {
        if (present.has(item)) continue;
        drag.dispose();
        drags.delete(item);
        const gone = headers.get(item);
        if (gone) {
          gone.style.touchAction = '';
          gone.style.cursor = '';
        }
        headers.delete(item);
      }
      dropList.withItems(items);
    };

    const dropped = dropList.dropped.subscribe(({ previousIndex, currentIndex }) => {
      // A child without a header is not draggable, so the CDK's indices skip it: map them back to
      // the consumer's list.
      const move = toGridReorder(positions, previousIndex, currentIndex);
      if (move) this.reordered.emit(move);
    });
    // The CDK moves and adds nodes while a drag is on; only the consumer's changes matter.
    const observer = new MutationObserver(() => {
      if (!dragging) sync();
    });
    observer.observe(grid, { childList: true });
    sync();

    return () => {
      observer.disconnect();
      dropped.unsubscribe();
      for (const drag of drags.values()) drag.dispose();
      drags.clear();
      // Without dragging, a header scrolls and zooms like any other element again.
      for (const header of headers.values()) {
        header.style.touchAction = '';
        header.style.cursor = '';
      }
      headers.clear();
      dropList.dispose();
    };
  }
}
