import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { GenericLiveAnnouncer } from '../a11y/live-announcer';
import { GenericButton } from '../button/button';
import { GenericCard, GenericCardAccent } from '../card/card';
import { GenericDropdown, GenericMenuItem } from '../dropdown/dropdown';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';
import {
  bentoSpanOf,
  fromBentoLayout,
  GENERIC_BENTO_LAYOUTS,
  GENERIC_WIDGET_REORDER,
  GENERIC_WIDGET_SLOT,
  GenericWidgetLayout,
  GenericWidgetMoveDirection,
  GenericWidgetRows,
  GenericWidgetSize,
  toBentoLayout,
} from './widget.models';

/** Texts of {@link GenericWidget}: menu entries, customization labels, and accessible names. */
export interface GenericWidgetLabels {
  /** Accessible name of the ⋮ trigger. */
  readonly menu: (title: string) => string;
  /** Menu entry that opens the size choices. */
  readonly resize: string;
  /** Name of each legacy width size in the size choices. */
  readonly sizes: Readonly<Record<GenericWidgetSize, string>>;
  /** Optional display labels for each 2D Bento proportion in customization menus. */
  readonly layouts?: Partial<Readonly<Record<GenericWidgetLayout, string>>>;
  /** Menu entry that removes the widget. */
  readonly remove: string;
  /** Accessible name of the drag/keyboard reorder grip button. */
  readonly moveGrip?: (title: string) => string;
  /** Accessible label of the 1-click proportion selector menu. */
  readonly proportionMenu?: (title: string) => string;
}

const DEFAULT_BENTO_LAYOUT_LABELS: Readonly<Record<GenericWidgetLayout, string>> = {
  '1x1': '1×1 · Compacto',
  '2x1': '2×1 · Ancho',
  '1x2': '1×2 · Alto',
  '2x2': '2×2 · Destacado',
  '4x1': '4×1 · Panorámico',
  '4x2': '4×2 · Panel completo',
};

/** Spanish defaults used when `labels` does not override a text. */
const DEFAULT_WIDGET_LABELS: GenericWidgetLabels = {
  menu: title => `Opciones de ${title}`,
  resize: 'Cambiar tamaño',
  sizes: { mini: 'Mini', medium: 'Medio', large: 'Grande' },
  layouts: DEFAULT_BENTO_LAYOUT_LABELS,
  remove: 'Quitar widget',
  moveGrip: title => `Mover ${title}. Usá las flechas, Inicio o Fin para reordenar`,
  proportionMenu: title => `Cambiar proporción de ${title}`,
};

/**
 * Card shell shared by dashboard widgets: optional icon badge, title, optional subtitle, a ⋮
 * menu with resize/remove actions, customization controls (1-click Bento proportion pill, keyboard
 * reorder grip, bottom-right snap corner handle), and the projected body content.
 *
 * The shell is presentational: it only reports what the user asked for. The consumer decides how
 * a resize or reorder is applied and updates `layout` / `size` / `rows`.
 *
 * @example
 * ```html
 * <generic-widget
 *   title="Calificaciones"
 *   icon="trophy"
 *   layout="2x1"
 *   actionLabel="Ver calificaciones"
 *   (actionClicked)="open()"
 *   (layoutChange)="layout.set($event)"
 *   (removed)="remove()"
 * >
 *   …content…
 * </generic-widget>
 * ```
 */
@Component({
  selector: 'generic-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButton, GenericCard, GenericDropdown, GenericIcon],
  templateUrl: './widget.html',
  styleUrl: './widget.css',
  host: {
    '[attr.data-layout]': 'resolvedLayout()',
    '[attr.data-size]': 'resolvedSize()',
    '[attr.data-rows]': 'resolvedSpan().rows',
    '[style.--widget-cols]': 'resolvedSpan().cols',
    '[style.--widget-rows]': 'resolvedSpan().rows',
    '[class.is-customizing]': 'customizing()',
    '[class.is-resizing]': 'resizing()',
  },
})
export class GenericWidget {
  private readonly hostEl = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly destroyRef = inject(DestroyRef);
  private readonly announcer = inject(GenericLiveAnnouncer, { optional: true });
  private readonly reorder = inject(GENERIC_WIDGET_REORDER, { optional: true });
  private readonly slot = inject(GENERIC_WIDGET_SLOT, { optional: true });

  /** Visible title of the widget. */
  readonly title = input.required<string>();
  /** Optional line under the title. */
  readonly subtitle = input('');
  /** Optional semantic icon displayed beside the title in a soft tile. */
  readonly icon = input<GenericIconName | null>(null);
  /** Optional decorative top accent passed through to the underlying card. */
  readonly topAccent = input<GenericCardAccent | null>(null);
  /** Explicit 2D Bento footprint (`1x1`, `2x1`, `1x2`, `2x2`, `4x1`, `4x2`). Overrides `size`/`rows`. */
  readonly layout = input<GenericWidgetLayout | null>(null);
  /** Legacy 1D width preset used when `layout` is not set. */
  readonly size = input<GenericWidgetSize>('mini');
  /** Row span used alongside `size` when `layout` is not set. */
  readonly rows = input<GenericWidgetRows>(1);
  /** Heading level for the widget title. */
  readonly headingLevel = input<2 | 3 | 4 | 5 | 6>(3);
  /** Enables internal scrolling and exposes the body as a keyboard-reachable region. */
  readonly scrollable = input(false, { transform: booleanAttribute });
  /** Shows the resize menu entry and corner snap handle in customization mode. */
  readonly resizable = input(true, { transform: booleanAttribute });
  /** Legacy 1D sizes offered in "Cambiar tamaño" when `layouts` is not provided. */
  readonly sizes = input<readonly GenericWidgetSize[]>(['mini', 'medium', 'large']);
  /** 2D Bento footprints offered in menus and customization controls when set. */
  readonly layouts = input<readonly GenericWidgetLayout[] | null>(null);
  /** Shows the "remove" menu entry. */
  readonly removable = input(true, { transform: booleanAttribute });
  /** Text of the "see all" action, e.g. "Ver calificaciones". Empty hides it. */
  readonly actionLabel = input('');
  /** Optional link URL for the "see all" action when navigating as a native link. */
  readonly actionHref = input<string | null>(null);
  /** Shows the "see all" action; turn it off when the widget is the only place that content lives. */
  readonly showAction = input(true, { transform: booleanAttribute });
  /** Shows the ⋮ menu. Off, the widget has no resize or remove entries either. */
  readonly showMenu = input(true, { transform: booleanAttribute });
  /** Overrides any of the default Spanish texts. */
  readonly labels = input<Partial<GenericWidgetLabels>>({});

  /** Emits the chosen 2D Bento proportion. */
  readonly layoutChange = output<GenericWidgetLayout>();
  /** Emits the legacy 1D width mapped from the chosen layout or size. */
  readonly sizeChange = output<GenericWidgetSize>();
  /** Emits the row span mapped from the chosen layout or size. */
  readonly rowsChange = output<GenericWidgetRows>();
  /**
   * @deprecated Use `layoutChange` or `sizeChange`, which carry the selected footprint.
   * Still emitted alongside those outputs so existing `(resizeRequested)` handlers keep working.
   */
  readonly resizeRequested = output<void>();
  /** Emits when the user activates the "see all" action (menu entry or header action). */
  readonly actionClicked = output<void>();
  /** Emits when the user picks "Quitar widget". */
  readonly removed = output<void>();

  protected readonly resizing = signal(false);

  private activeResizeCleanup: (() => void) | null = null;

  constructor() {
    this.destroyRef.onDestroy(() => this.activeResizeCleanup?.());
  }

  protected readonly resolvedLayout = computed<GenericWidgetLayout>(() => {
    const explicit = this.layout();
    if (explicit) return explicit;
    if (this.size() === 'mini' && this.rows() === 1 && this.slot?.hasExplicitLayout()) {
      return this.slot.resolvedLayout();
    }
    return toBentoLayout(this.size(), this.rows());
  });

  protected readonly resolvedSpan = computed(() => bentoSpanOf(this.resolvedLayout()));
  protected readonly resolvedSize = computed(() => fromBentoLayout(this.resolvedLayout()).size);
  protected readonly reorderable = computed(() => this.reorder?.reorderable() ?? false);
  protected readonly customizing = computed(() => this.reorder?.customizing?.() ?? false);
  protected readonly showGrip = computed(() => this.reorderable() || this.customizing());

  protected readonly text = computed(() => ({
    ...DEFAULT_WIDGET_LABELS,
    ...this.labels(),
    layouts: { ...DEFAULT_BENTO_LAYOUT_LABELS, ...this.labels().layouts },
  }));

  protected readonly effectiveLayouts = computed<readonly GenericWidgetLayout[]>(
    () => this.layouts() ?? this.slot?.allowedLayouts() ?? GENERIC_BENTO_LAYOUTS,
  );

  protected readonly compactLayoutLabel = computed(() => {
    const span = this.resolvedSpan();
    return `${span.cols}×${span.rows}`;
  });

  protected readonly proportionMenuLabel = computed(() =>
    (this.text().proportionMenu ?? DEFAULT_WIDGET_LABELS.proportionMenu!)(this.title()),
  );

  protected readonly moveGripLabel = computed(() =>
    (this.text().moveGrip ?? DEFAULT_WIDGET_LABELS.moveGrip!)(this.title()),
  );

  protected readonly layoutDropdownItems = computed<GenericMenuItem[]>(() => {
    const layoutLabels = this.text().layouts;
    return this.effectiveLayouts().map(layout => ({
      id: `layout:${layout}`,
      label: layoutLabels?.[layout] ?? DEFAULT_BENTO_LAYOUT_LABELS[layout],
      checked: layout === this.resolvedLayout(),
    }));
  });

  protected readonly menuItems = computed<GenericMenuItem[]>(() => {
    const items: GenericMenuItem[] = [];
    if (!this.showMenu()) return items;

    if (this.showAction() && this.actionLabel() && this.resolvedSpan().cols === 1) {
      items.push({ id: 'action', label: this.actionLabel() });
    }

    const customLayouts = this.layouts();
    if (this.resizable()) {
      if (customLayouts?.length) {
        items.push({
          id: 'resize',
          label: this.text().resize,
          children: customLayouts.map(layout => ({
            id: `layout:${layout}`,
            label: this.text().layouts?.[layout] ?? DEFAULT_BENTO_LAYOUT_LABELS[layout],
            checked: layout === this.resolvedLayout(),
          })),
        });
      } else if (this.sizes().length) {
        items.push({
          id: 'resize',
          label: this.text().resize,
          children: this.sizes().map(size => ({
            id: `size:${size}`,
            label: this.text().sizes[size],
            checked: size === this.resolvedSize(),
          })),
        });
      }
    }

    if (this.removable()) {
      items.push({ id: 'remove', label: this.text().remove, danger: true });
    }
    return items;
  });

  protected onSelect(item: GenericMenuItem): void {
    if (item.id === 'action') {
      this.actionClicked.emit();
    } else if (item.id.startsWith('layout:')) {
      this.emitLayout(item.id.slice(7) as GenericWidgetLayout);
    } else if (item.id.startsWith('size:')) {
      const size = item.id.slice(5) as GenericWidgetSize;
      this.emitLayout(toBentoLayout(size, 1), size);
    } else if (item.id === 'remove') {
      this.removed.emit();
    }
  }

  protected onGripKeydown(event: KeyboardEvent): void {
    let direction: GenericWidgetMoveDirection | null = null;
    if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') direction = 'prev';
    else if (event.key === 'ArrowRight' || event.key === 'ArrowDown') direction = 'next';
    else if (event.key === 'Home') direction = 'first';
    else if (event.key === 'End') direction = 'last';
    if (!direction) return;

    event.preventDefault();
    event.stopPropagation();

    const host = this.hostEl.nativeElement;
    if (this.reorder?.requestMove) {
      // The grid reports `false` when the widget is already at that edge: nothing to announce.
      if (this.reorder.requestMove(host, direction) === false) return;
    } else {
      this.slot?.emitMove(direction);
    }

    const announcement: Record<GenericWidgetMoveDirection, string> = {
      prev: `${this.title()} movido hacia atrás`,
      next: `${this.title()} movido hacia adelante`,
      first: `${this.title()} movido al inicio`,
      last: `${this.title()} movido al final`,
    };
    this.announcer?.announce(announcement[direction]);
  }

  protected onCornerResizeStart(event: PointerEvent): void {
    if (event.button !== 0 || !this.resizable()) return;
    const host = this.hostEl.nativeElement;
    const doc = host.ownerDocument;
    const win = doc.defaultView;
    const slotEl = host.closest<HTMLElement>('.bento-slot') ?? host;
    const gridEl = slotEl.closest<HTMLElement>('.grid');
    if (!gridEl) return;

    event.preventDefault();
    event.stopPropagation();
    this.activeResizeCleanup?.();

    const gridRect = gridEl.getBoundingClientRect();
    const slotRect = slotEl.getBoundingClientRect();
    const gridStyle = win?.getComputedStyle(gridEl);
    const colTokens = (gridStyle?.gridTemplateColumns ?? '').trim().split(/\s+/).filter(Boolean);
    const gridCols = Math.max(1, colTokens.length || 4);
    const colGap = Number.parseFloat(gridStyle?.columnGap || '16') || 16;
    const rowGap = Number.parseFloat(gridStyle?.rowGap || '16') || 16;
    const currentSpan = this.resolvedSpan();
    const rowHeight = Math.max(
      140,
      (slotRect.height - rowGap * (currentSpan.rows - 1)) / currentSpan.rows,
    );
    const colWidth = Math.max(80, (gridRect.width - colGap * (gridCols - 1)) / gridCols);

    const candidates = this.effectiveLayouts().filter(
      layout => bentoSpanOf(layout).cols <= gridCols,
    );
    if (!candidates.length) return;

    const ghost = doc.createElement('div');
    ghost.className = 'bento-snap-ghost';
    ghost.setAttribute('aria-hidden', 'true');
    const badge = doc.createElement('span');
    badge.className = 'bento-snap-badge';
    ghost.appendChild(badge);
    gridEl.appendChild(ghost);

    const originLeft = slotRect.left - gridRect.left;
    const originTop = slotRect.top - gridRect.top;
    const maxGhostWidth = Math.max(colWidth, gridEl.clientWidth - originLeft);
    ghost.style.left = `${originLeft}px`;
    ghost.style.top = `${originTop}px`;

    let chosenLayout = this.resolvedLayout();

    const updateSnap = (clientX: number, clientY: number) => {
      const targetWidth = Math.max(80, clientX - slotRect.left);
      const targetHeight = Math.max(80, clientY - slotRect.top);
      let best = candidates[0];
      let bestDistance = Number.POSITIVE_INFINITY;

      for (const candidate of candidates) {
        const span = bentoSpanOf(candidate);
        const w = span.cols * colWidth + (span.cols - 1) * colGap;
        const h = span.rows * rowHeight + (span.rows - 1) * rowGap;
        const dist = Math.abs(targetWidth - w) + Math.abs(targetHeight - h);
        if (dist < bestDistance) {
          bestDistance = dist;
          best = candidate;
        }
      }

      chosenLayout = best;
      const span = bentoSpanOf(best);
      const snapWidth = Math.min(maxGhostWidth, span.cols * colWidth + (span.cols - 1) * colGap);
      const snapHeight = span.rows * rowHeight + (span.rows - 1) * rowGap;
      ghost.style.width = `${snapWidth}px`;
      ghost.style.height = `${snapHeight}px`;
      badge.textContent = `${span.cols}×${span.rows}`;
    };

    this.resizing.set(true);
    updateSnap(event.clientX, event.clientY);

    const cleanup = () => {
      doc.removeEventListener('pointermove', onMove);
      doc.removeEventListener('pointerup', onUp);
      doc.removeEventListener('pointercancel', onCancel);
      ghost.remove();
      this.resizing.set(false);
      this.activeResizeCleanup = null;
    };

    const onMove = (moveEvent: PointerEvent) => {
      updateSnap(moveEvent.clientX, moveEvent.clientY);
    };

    const onUp = () => {
      const finalLayout = chosenLayout;
      cleanup();
      if (finalLayout !== this.resolvedLayout()) {
        this.emitLayout(finalLayout);
        const span = bentoSpanOf(finalLayout);
        this.announcer?.announce(`Proporción de ${this.title()}: ${span.cols} por ${span.rows}`);
      }
    };

    const onCancel = () => {
      cleanup();
    };

    doc.addEventListener('pointermove', onMove);
    doc.addEventListener('pointerup', onUp);
    doc.addEventListener('pointercancel', onCancel);
    this.activeResizeCleanup = cleanup;
  }

  private emitLayout(layout: GenericWidgetLayout, legacySize?: GenericWidgetSize): void {
    const mapped = fromBentoLayout(layout);
    this.layoutChange.emit(layout);
    this.sizeChange.emit(legacySize ?? mapped.size);
    this.rowsChange.emit(mapped.rows);
    this.resizeRequested.emit();
    this.slot?.emitLayoutChange(layout);
  }
}
