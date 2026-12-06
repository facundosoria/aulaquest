import {
  afterNextRender,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  contentChild,
  Directive,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  output,
  signal,
  TemplateRef,
  untracked,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { GenericBadge } from '../badge/badge';
import { GenericIcon } from '../icon/icon';

/** Item in the reorderable list. */
export interface GenericReorderItem<T = unknown> {
  readonly id: string;
  readonly label: string;
  readonly description?: string;
  readonly data?: T;
  readonly disabled?: boolean;
}

/** Texts of {@link GenericReorderList}: live announcements and accessible names. */
export interface GenericReorderListLabels {
  /** Announcement when an item is grabbed with the keyboard. */
  readonly grabbed: (label: string, position: number, total: number) => string;
  /** Announcement when a grabbed item is dropped. */
  readonly dropped: (label: string, position: number, total: number) => string;
  /** Announcement when keyboard reordering is cancelled. */
  readonly cancelled: (label: string) => string;
  /** Announcement after an item moves to a new position. */
  readonly moved: (label: string, position: number, total: number) => string;
  /** Accessible name of the drag handle. */
  readonly reorder: (label: string, position: number, total: number) => string;
  /** Accessible name of the move-up button. */
  readonly moveUp: (label: string) => string;
  /** Accessible name of the move-down button. */
  readonly moveDown: (label: string) => string;
}

/** Context of a {@link GenericReorderItemActions} template. */
export interface GenericReorderItemActionsContext<T = unknown> {
  /** The item of the row (`let-item`). */
  readonly $implicit: GenericReorderItem<T>;
  /** Current index of the item (`let-index="index"`). */
  readonly index: number;
  /**
   * Whether the list or the item is disabled. Only a disabled list makes the actions inert, so the
   * consumer decides which actions a disabled item keeps.
   */
  readonly disabled: boolean;
  /**
   * Whether the whole list is disabled (`let-listDisabled="listDisabled"`). Bind it to controls that
   * render outside the row, such as `generic-dropdown`, which `inert` cannot reach: its open menu
   * lives in an overlay and closes when its `disabled` input turns true.
   */
  readonly listDisabled: boolean;
}

/**
 * Marks an `ng-template` with the consumer's actions of each item, rendered after the move buttons.
 * Dragging never starts from them. Its context is {@link GenericReorderItemActionsContext}.
 */
@Directive({ selector: 'ng-template[genericReorderItemActions]' })
export class GenericReorderItemActions {
  /** The projected template. */
  readonly template = inject<TemplateRef<GenericReorderItemActionsContext>>(TemplateRef);

  /** Makes the item, index and disabled state available to Angular's template checker. */
  static ngTemplateContextGuard(
    _directive: GenericReorderItemActions,
    _context: unknown,
  ): _context is GenericReorderItemActionsContext {
    void _context;
    return true;
  }
}

/** Spanish defaults used when `labels` does not override a text. */
const DEFAULT_REORDER_LABELS: GenericReorderListLabels = {
  grabbed: (label, position, total) =>
    `Tomado "${label}", posición ${position} de ${total}. Usá flecha arriba o abajo para mover, Espacio o Enter para soltar, o Escape para cancelar.`,
  dropped: (label, position, total) => `Soltado "${label}" en posición ${position} de ${total}.`,
  cancelled: label => `Reordenamiento cancelado. "${label}" restaurado a posición inicial.`,
  moved: (label, position, total) => `Movido "${label}", posición ${position} de ${total}.`,
  reorder: (label, position, total) => `Reordenar ${label}, posición ${position} de ${total}`,
  moveUp: label => `Mover ${label} hacia arriba`,
  moveDown: label => `Mover ${label} hacia abajo`,
};

/**
 * GenericReorderList
 *
 * Drag-and-drop and 100% accessible keyboard-controlled reorder list.
 * Supports Space/Enter grab, ArrowUp/ArrowDown movement, Escape cancellation,
 * and assertive screen reader live announcements (WCAG 2.2 AA).
 */
@Component({
  selector: 'generic-reorder-list',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, GenericBadge, NgTemplateOutlet],
  templateUrl: './reorder-list.html',
  styleUrl: './reorder-list.css',
})
export class GenericReorderList<T = unknown> {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  /** Items to order. */
  readonly items = input.required<readonly GenericReorderItem<T>[]>();

  /** Accessible label describing the list purpose. */
  readonly ariaLabel = input.required<string>();

  /** Whether reordering is disabled. Default false. */
  readonly disabled = input(false, { transform: booleanAttribute });

  /** Overrides for the announcements and accessible names. Defaults are Spanish. */
  readonly labels = input<Partial<GenericReorderListLabels>>({});

  /** Shows the position badge of each item. */
  readonly showPosition = input(true, { transform: booleanAttribute });

  /** Consumer's per-item actions, if any. */
  protected readonly itemActions = contentChild(GenericReorderItemActions);

  /** Labels with the defaults filled in. */
  protected readonly text = computed<GenericReorderListLabels>(() => ({
    ...DEFAULT_REORDER_LABELS,
    ...this.labels(),
  }));

  /** Emits reordered items when order changes. */
  readonly reordered = output<GenericReorderItem<T>[]>();

  /** Local working list of items. */
  readonly currentItems = signal<GenericReorderItem<T>[]>([]);

  /** Index of currently grabbed item in keyboard reorder mode. */
  readonly grabbedIndex = signal<number | null>(null);

  /** Index of currently dragged item in HTML5 drag mode. */
  readonly draggedIndex = signal<number | null>(null);

  /** Drag over target index. */
  readonly dragOverIndex = signal<number | null>(null);

  /** Live announcement message for screen readers. */
  readonly announcement = signal<string>('');

  private initialSnapshot: GenericReorderItem<T>[] = [];

  constructor() {
    effect(() => {
      const next = [...this.items()];
      untracked(() => {
        // The parent applying the order we just emitted keeps the grab. A different list (a
        // background refresh) leaves every index we hold pointing at the wrong row, or at none:
        // the keyboard grab, and the mouse drag too, which would drop onto a stale position.
        const current = this.currentItems();
        const sameOrder =
          next.length === current.length && next.every((item, i) => item.id === current[i].id);
        if (!sameOrder) {
          const grabbed = this.grabbedIndex();
          if (grabbed !== null) {
            this.grabbedIndex.set(null);
            // Tell the live region the grab is over, or it keeps describing one that is gone.
            const label = current[grabbed]?.label;
            if (label !== undefined) this.announcement.set(this.text().cancelled(label));
          }
          this.draggedIndex.set(null);
          this.dragOverIndex.set(null);
        }
        if (this.grabbedIndex() === null) this.initialSnapshot = [...next];
      });
      this.currentItems.set(next);
    });
  }

  // --- Keyboard reordering ---

  toggleGrab(index: number, event: Event): void {
    if (this.disabled()) return;
    event.preventDefault();
    event.stopPropagation();

    const currentGrabbed = this.grabbedIndex();
    if (currentGrabbed === index) {
      // Drop item
      this.dropGrabbed(index);
    } else {
      // Grabbing another item settles the previous move, so the parent never misses it.
      if (currentGrabbed !== null) this.dropGrabbed(currentGrabbed);
      // Grab item
      this.initialSnapshot = [...this.currentItems()];
      this.grabbedIndex.set(index);
      const item = this.currentItems()[index];
      const total = this.currentItems().length;
      this.announcement.set(this.text().grabbed(item.label, index + 1, total));
    }
  }

  dropGrabbed(index: number): void {
    const item = this.currentItems()[index];
    const total = this.currentItems().length;
    this.grabbedIndex.set(null);
    if (!item) return;
    this.announcement.set(this.text().dropped(item.label, index + 1, total));
    // A grab that ends in the same order is not a change: the parent must not save it.
    const moved = this.currentItems().some((it, i) => it.id !== this.initialSnapshot[i]?.id);
    if (moved) this.reordered.emit([...this.currentItems()]);
  }

  /** Tabbing away settles the grab, because the arrows and Escape only work on the handle. */
  onHandleFocusOut(index: number, event: FocusEvent): void {
    // No related target means a re-render or another window: the grab goes on.
    if (event.relatedTarget && this.grabbedIndex() === index) this.dropGrabbed(index);
  }

  cancelGrab(event: Event): void {
    if (this.grabbedIndex() === null) return;
    event.preventDefault();
    event.stopPropagation();

    const item = this.currentItems()[this.grabbedIndex()!];
    this.currentItems.set([...this.initialSnapshot]);
    this.grabbedIndex.set(null);
    this.announcement.set(this.text().cancelled(item.label));
    this.focusAfterRender(item.id, null);
  }

  moveGrabbedUp(event: Event): void {
    const idx = this.grabbedIndex();
    if (idx === null || idx <= 0) return;
    event.preventDefault();
    event.stopPropagation();
    if (!this.canSwap(idx, idx - 1)) return;
    this.swapItems(idx, idx - 1);
    this.grabbedIndex.set(idx - 1);
  }

  moveGrabbedDown(event: Event): void {
    const idx = this.grabbedIndex();
    if (idx === null || idx >= this.currentItems().length - 1) return;
    event.preventDefault();
    event.stopPropagation();
    if (!this.canSwap(idx, idx + 1)) return;
    this.swapItems(idx, idx + 1);
    this.grabbedIndex.set(idx + 1);
  }

  moveUp(index: number, event?: Event): void {
    if (this.disabled() || index <= 0 || !this.canSwap(index, index - 1)) return;
    if (event) event.stopPropagation();
    this.swapItems(index, index - 1);
    this.reordered.emit([...this.currentItems()]);
  }

  moveDown(index: number, event?: Event): void {
    if (
      this.disabled() ||
      index >= this.currentItems().length - 1 ||
      !this.canSwap(index, index + 1)
    )
      return;
    if (event) event.stopPropagation();
    this.swapItems(index, index + 1);
    this.reordered.emit([...this.currentItems()]);
  }

  /** A swap is allowed only when both rows exist and neither item is disabled. */
  private canSwap(from: number, to: number): boolean {
    const items = this.currentItems();
    const source = items[from];
    const target = items[to];
    return !!source && !!target && !source.disabled && !target.disabled;
  }

  /**
   * Element that must get focus back once the new order is rendered. `@for` tracks by id, so a moved
   * row keeps its DOM nodes, the consumer's own controls included: the element itself is the exact
   * handle. A position among the row's controls would shift when an action appears or goes away
   * with the index, and focus would land on another one.
   */
  private pendingFocus: { id: string; element: HTMLElement | null } | null = null;

  private swapItems(from: number, to: number): void {
    const items = () =>
      Array.from(this.host.nativeElement.querySelectorAll<HTMLElement>('.tpi-reorder-item'));
    const active = this.host.nativeElement.ownerDocument.activeElement as HTMLElement | null;
    // Focus is already lost when keys repeat faster than a render: keep the control of the
    // previous move instead of dropping it.
    const focused = items()[from]?.contains(active) ? active : (this.pendingFocus?.element ?? null);

    const list = [...this.currentItems()];
    const [moved] = list.splice(from, 1);
    list.splice(to, 0, moved);
    this.currentItems.set(list);
    const total = list.length;
    this.announcement.set(this.text().moved(moved.label, to + 1, total));

    // The @for re-inserts the swapped <li> nodes, which drops focus: hand it back to the same
    // control of the moved item (found by id, so a later move wins) once the order is rendered.
    if (focused) this.focusAfterRender(moved.id, focused);
  }

  /** Gives focus back to `element` in the row of item `id`, or to its handle if it cannot hold it. */
  private focusAfterRender(id: string, element: HTMLElement | null): void {
    this.pendingFocus = { id, element };
    afterNextRender(
      () => {
        const pending = this.pendingFocus;
        this.pendingFocus = null;
        if (!pending) return;
        const index = this.currentItems().findIndex(item => item.id === pending.id);
        const rows = this.host.nativeElement.querySelectorAll<HTMLElement>('.tpi-reorder-item');
        const row = rows[index];
        if (!row) return;
        // Focus already inside the row stays (a consumer's action may hold it). A control that has
        // just become disabled, like "move down" on the last row, still reads as the active element
        // for an instant but cannot keep focus, so the handle takes it.
        const active = this.host.nativeElement.ownerDocument
          .activeElement as HTMLButtonElement | null;
        if (active && row.contains(active) && !active.disabled) return;
        const element = pending.element as HTMLButtonElement | null;
        const usable = element && element.isConnected && row.contains(element) && !element.disabled;
        (usable
          ? element
          : row.querySelector<HTMLElement>('[data-reorder-control="handle"]')
        )?.focus();
      },
      { injector: this.injector },
    );
  }

  // --- HTML5 Drag and Drop ---

  onDragStart(index: number, event: DragEvent): void {
    if (this.disabled()) return;
    this.draggedIndex.set(index);
    if (event.dataTransfer) {
      event.dataTransfer.effectAllowed = 'move';
      event.dataTransfer.setData('text/plain', String(index));
    }
  }

  onDragOver(index: number, event: DragEvent): void {
    if (this.disabled() || this.draggedIndex() === null) return;
    event.preventDefault();
    if (event.dataTransfer) {
      event.dataTransfer.dropEffect = 'move';
    }
    this.dragOverIndex.set(index);
  }

  onDrop(targetIndex: number, event: DragEvent): void {
    if (this.disabled()) return;
    event.preventDefault();
    const sourceIndex = this.draggedIndex();
    if (
      sourceIndex !== null &&
      sourceIndex !== targetIndex &&
      this.canSwap(sourceIndex, targetIndex)
    ) {
      this.swapItems(sourceIndex, targetIndex);
      this.reordered.emit([...this.currentItems()]);
    }
    this.onDragEnd();
  }

  /** Dragging from the consumer's actions must not move the row. */
  preventDrag(event: Event): void {
    event.preventDefault();
    event.stopPropagation();
  }

  onDragEnd(): void {
    this.draggedIndex.set(null);
    this.dragOverIndex.set(null);
  }
}
