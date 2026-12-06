import {
  afterNextRender,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  contentChildren,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';
import {
  handleWidgetDragOver,
  isLeavingDropTarget,
  parseWidgetDrop,
} from '../widget-picker/widget-drop';
import { GenericWidgetPickerSelection } from '../widget-picker/widget-picker';
import { DASHBOARD_GRID_ENGINE_LOADER } from './dashboard-grid-engine-loader';
import { GenericDashboardItem } from './dashboard-grid-item';
import {
  DEFAULT_DASHBOARD_BREAKPOINTS,
  GenericDashboardBreakpoint,
  GenericDashboardLayoutItem,
} from './dashboard-grid.models';

/** Minimal internal engine handle so no third-party types leak outside this directory. */
interface DashboardEngineInstance {
  on(event: string, cb: () => void): void;
  off(event: string): void;
  makeWidget(el: HTMLElement): unknown;
  removeWidget(el: HTMLElement, removeDOM?: boolean, triggerEvent?: boolean): unknown;
  update(el: HTMLElement, opts: { x?: number; y?: number; w?: number; h?: number }): unknown;
  enableMove(doEnable: boolean): void;
  enableResize(doEnable: boolean): void;
  /** Layout mode (gridstack 13+ replaced `float(val)` with it): 'float' keeps widgets where dropped. */
  mode(val: 'top' | 'float'): unknown;
  save(saveContent?: boolean): unknown;
  destroy(removeDOM?: boolean): void;
}

interface RawSavedWidget {
  readonly id?: string | number;
  readonly x?: number;
  readonly y?: number;
  readonly w?: number;
  readonly h?: number;
  readonly minW?: number;
  readonly minH?: number;
}

/**
 * Interactive 2D coordinate dashboard grid (`LAYOUT.md`) backed by a lazily loaded GridStack core.
 *
 * - **Zero initial bundle cost:** the engine is loaded via dynamic `import()` through an internal
 *   `InjectionToken`, keeping the consumer's main bundle clean when this component is not used.
 * - **Angular owns all DOM & content:** widgets are projected via `<ng-content>` with
 *   `[genericDashboardItem]`. The engine's `content` / `innerHTML` / `renderCB` APIs are never
 *   used, and layout persistence always calls `save(false)` (coordinates only, never HTML).
 * - **Engine-agnostic public API:** exposes only {@link GenericDashboardLayoutItem} and signals.
 *
 * @example
 * ```html
 * <generic-dashboard-grid [(layout)]="items" [draggable]="editing()" [resizable]="editing()">
 *   @for (item of items(); track item.id) {
 *     <div [genericDashboardItem]="item">
 *       <div class="grid-stack-item-content">…</div>
 *     </div>
 *   }
 * </generic-dashboard-grid>
 * ```
 */
@Component({
  selector: 'generic-dashboard-grid',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './dashboard-grid.html',
  styleUrl: './dashboard-grid.css',
})
export class GenericDashboardGrid {
  private readonly loadEngine = inject(DASHBOARD_GRID_ENGINE_LOADER);
  private readonly destroyRef = inject(DestroyRef);
  private readonly containerRef = viewChild<ElementRef<HTMLElement>>('container');
  private readonly projectedItems = contentChildren(GenericDashboardItem);

  /** Current widget coordinates (`{ id, x, y, w, h }`). Two-way bindable; updated on drag/resize. */
  readonly layout = model<readonly GenericDashboardLayoutItem[]>([]);
  /** Number of columns at desktop width. Defaults to `4` (`LAYOUT.md`). */
  readonly columns = input(4);
  /** Height of one grid row in pixels (`216` = `200px` card + `8px` top/bottom margin = `16px` gap). */
  readonly cellHeight = input(216);
  /** Margin per side in pixels (`8` = `16px` gap between cards). Defaults to `8`. */
  readonly margin = input(8);
  /** When `false` (default), widgets compact upward so no empty holes remain. */
  readonly float = input(false, { transform: booleanAttribute });
  /** Enables pointer drag-and-drop repositioning. Defaults to `true`. */
  readonly draggable = input(true, { transform: booleanAttribute });
  /** Enables corner/edge resizing within each item's `minW`/`maxW`/`minH`/`maxH`. Defaults to `false`. */
  readonly resizable = input(false, { transform: booleanAttribute });
  /** Responsive column breakpoints. Defaults to `1100px -> 2 cols`, `640px -> 1 col`. */
  readonly breakpoints = input<readonly GenericDashboardBreakpoint[]>(
    DEFAULT_DASHBOARD_BREAKPOINTS,
  );
  /** Shows a height-preserving Bento skeleton instead of the widgets while data loads. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Accessible label for the dashboard region. */
  readonly ariaLabel = input('Mi resumen');

  /** Emits when a widget preview from {@link GenericWidgetPicker} is dropped onto the dashboard. */
  readonly externalDrop = output<GenericWidgetPickerSelection>();

  protected readonly dropActive = signal(false);
  private readonly engine = signal<DashboardEngineInstance | null>(null);
  protected readonly showSkeleton = computed(() => this.loading() || this.engine() === null);
  protected readonly skeletonCells = computed(() => {
    const items = this.layout();
    if (items.length > 0) {
      return items.map(item => ({ id: item.id, w: item.w, h: item.h }));
    }
    return [
      { id: 'sk-1', w: 2, h: 1 },
      { id: 'sk-2', w: 2, h: 2 },
      { id: 'sk-3', w: 1, h: 1 },
      { id: 'sk-4', w: 1, h: 1 },
      { id: 'sk-5', w: 2, h: 1 },
      { id: 'sk-6', w: 2, h: 1 },
    ];
  });
  private readonly registeredEls = new Set<HTMLElement>();
  private readonly appliedCoords = new Map<string, string>();
  private destroyed = false;

  constructor() {
    afterNextRender(() => {
      void this.initEngine();
    });

    // Sync projected Angular items with the engine whenever the list changes.
    effect(() => {
      const grid = this.engine();
      const items = this.projectedItems();
      if (!grid) return;

      const activeEls = new Set(items.map(i => i.elementRef.nativeElement));
      const activeIds = new Set(items.map(i => i.item().id));
      for (const el of this.registeredEls) {
        if (!activeEls.has(el)) {
          grid.removeWidget(el, false, false);
          this.registeredEls.delete(el);
        }
      }
      for (const id of this.appliedCoords.keys()) {
        if (!activeIds.has(id)) {
          this.appliedCoords.delete(id);
        }
      }
      for (const item of items) {
        const el = item.elementRef.nativeElement;
        if (!this.registeredEls.has(el)) {
          grid.makeWidget(el);
          this.registeredEls.add(el);
          const data = item.item();
          this.appliedCoords.set(data.id, this.coordKey(data));
        }
      }
    });

    // Sync external `layout()` coordinate updates (e.g. reset or preset switch) into the engine.
    effect(() => {
      const grid = this.engine();
      const layoutItems = this.layout();
      const projected = this.projectedItems();
      if (!grid) return;

      const byId = new Map(layoutItems.map(item => [item.id, item]));
      for (const dir of projected) {
        const el = dir.elementRef.nativeElement;
        if (!this.registeredEls.has(el)) continue;
        const id = dir.item().id;
        const target = byId.get(id);
        if (!target) continue;
        const key = this.coordKey(target);
        if (this.appliedCoords.get(id) === key) continue;
        this.appliedCoords.set(id, key);
        grid.update(el, { x: target.x, y: target.y, w: target.w, h: target.h });
      }
    });

    // Sync interactive flags reactively.
    effect(() => {
      const grid = this.engine();
      if (!grid) return;
      grid.enableMove(this.draggable());
      grid.enableResize(this.resizable());
      grid.mode(this.float() ? 'float' : 'top');
    });

    this.destroyRef.onDestroy(() => {
      this.destroyed = true;
      const grid = this.engine();
      if (grid) {
        grid.off('change');
        grid.destroy(false);
        this.engine.set(null);
      }
      this.registeredEls.clear();
      this.appliedCoords.clear();
    });
  }

  protected onDragOver(event: DragEvent): void {
    if (handleWidgetDragOver(event)) {
      this.dropActive.set(true);
    }
  }

  protected onDragLeave(event: DragEvent): void {
    if (isLeavingDropTarget(event)) {
      this.dropActive.set(false);
    }
  }

  protected onDrop(event: DragEvent): void {
    this.dropActive.set(false);
    const selection = parseWidgetDrop(event);
    if (selection) {
      this.externalDrop.emit(selection);
    }
  }

  private async initEngine(): Promise<void> {
    const el = this.containerRef()?.nativeElement;
    if (!el || this.destroyed) return;

    const { GridStack } = await this.loadEngine();
    if (this.destroyed) return;

    const instance = GridStack.init(
      {
        column: this.columns(),
        cellHeight: this.cellHeight(),
        margin: this.margin(),
        disableDrag: !this.draggable(),
        disableResize: !this.resizable(),
        draggable: {
          cancel: 'button, a, input, select, textarea, [role="listbox"]',
        },
        columnOpts: {
          columnMax: this.columns(),
          breakpoints: this.breakpoints().map(b => ({ w: b.w, c: b.c })),
        },
      },
      el,
    ) as unknown as DashboardEngineInstance;

    // Mark already-present projected elements as registered so the effect does not double-add them.
    for (const item of this.projectedItems()) {
      this.registeredEls.add(item.elementRef.nativeElement);
      const data = item.item();
      this.appliedCoords.set(data.id, this.coordKey(data));
    }

    instance.on('change', () => this.emitCoordinates(instance));
    this.engine.set(instance);
  }

  private emitCoordinates(instance: DashboardEngineInstance): void {
    // Always call save(false) so only coordinates are serialized, never innerHTML.
    // Without a column argument the engine reports its widest cached layout, so a responsive
    // breakpoint switch never leaks the narrow reflow into the persisted desktop layout.
    const saved = instance.save(false);
    if (!Array.isArray(saved)) return;

    const savedById = new Map<string, RawSavedWidget>();
    for (const raw of saved as readonly RawSavedWidget[]) {
      if (raw.id === undefined || raw.id === null) continue;
      savedById.set(String(raw.id), raw);
    }
    if (savedById.size === 0) return;

    const next: GenericDashboardLayoutItem[] = [];
    // Keep the consumer's order and every entry the engine does not track (e.g. widgets hidden
    // behind an `@if`), replacing only the coordinates of the widgets the engine reported.
    for (const prev of this.layout()) {
      const raw = savedById.get(prev.id);
      if (!raw) {
        next.push(prev);
        continue;
      }
      savedById.delete(prev.id);
      next.push(this.applySavedCoords(prev.id, raw, prev));
    }
    for (const [id, raw] of savedById) {
      next.push(this.applySavedCoords(id, raw));
    }

    this.layout.set(next);
  }

  private applySavedCoords(
    id: string,
    raw: RawSavedWidget,
    prev?: GenericDashboardLayoutItem,
  ): GenericDashboardLayoutItem {
    // The engine omits `w`/`h` when they equal `1` or the item's `minW`/`minH`, so a missing
    // value means that default, never the previous size.
    const minW = raw.minW ?? prev?.minW;
    const minH = raw.minH ?? prev?.minH;
    const updated: GenericDashboardLayoutItem = {
      ...(prev ?? {}),
      id,
      x: raw.x ?? 0,
      y: raw.y ?? 0,
      w: raw.w ?? minW ?? 1,
      h: raw.h ?? minH ?? 1,
    };
    this.appliedCoords.set(id, this.coordKey(updated));
    return updated;
  }

  private coordKey(item: Pick<GenericDashboardLayoutItem, 'x' | 'y' | 'w' | 'h'>): string {
    return `${item.x},${item.y},${item.w},${item.h}`;
  }
}
