import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  ElementRef,
  afterRenderEffect,
  booleanAttribute,
  computed,
  inject,
  input,
  model,
  output,
  viewChild,
} from '@angular/core';
import { useDialogFocus } from '../modal/dialog-focus';
import { ArcadeSize } from '../types';

/**
 * Side panel over a backdrop that blocks the page. Use it for long content or side editing
 * that does not warrant leaving the page; prefer `generic-edit-view` for editing a record.
 *
 * With `modal` false it becomes a non-modal panel: no backdrop, no `aria-modal`, no focus trap,
 * and the page behind stays interactive (see `push` to make room for it).
 */
type DrawerSide = 'left' | 'right' | 'top' | 'bottom';

const activePushedInsets = new Map<DrawerSide, Map<HTMLElement, number>>();

function updatePushedInset(root: HTMLElement, side: DrawerSide): void {
  const property = `--tpi-drawer-inset-${side}`;
  const sideMap = activePushedInsets.get(side);
  if (!sideMap || sideMap.size === 0) {
    root.style.removeProperty(property);
    return;
  }
  const max = Math.max(...sideMap.values());
  root.style.setProperty(property, `${max}px`);
}

function registerPushedInset(
  root: HTMLElement,
  side: DrawerSide,
  element: HTMLElement,
  size: number,
): void {
  let sideMap = activePushedInsets.get(side);
  if (!sideMap) {
    sideMap = new Map();
    activePushedInsets.set(side, sideMap);
  }
  sideMap.set(element, size);
  updatePushedInset(root, side);
}

function unregisterPushedInset(root: HTMLElement, side: DrawerSide, element: HTMLElement): void {
  const sideMap = activePushedInsets.get(side);
  if (sideMap) {
    sideMap.delete(element);
    if (sideMap.size === 0) activePushedInsets.delete(side);
  }
  updatePushedInset(root, side);
}

@Component({
  selector: 'generic-drawer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet],
  templateUrl: './drawer.html',
  styleUrl: './drawer.css',
  host: {
    '(document:keydown.escape)': 'onEscape($event)',
  },
})
export class GenericDrawer {
  readonly open = model(false);
  /**
   * Blocks the page behind a backdrop and traps focus (default). When false there is no backdrop,
   * no `aria-modal`, no focus trap and no scroll lock: the page stays interactive and in the Tab
   * order. Escape and the close button still close it, focus moves into the panel on open and
   * returns to the opener on close, and clicking the page does not close it.
   */
  readonly modal = input(true, { transform: booleanAttribute });
  /**
   * Only with `modal` false: while open, publishes the panel size as `--tpi-drawer-inset-<side>`
   * (e.g. `--tpi-drawer-inset-right: 520px`) on the document element, so the page can reserve
   * space instead of being covered: `padding-right: var(--tpi-drawer-inset-right, 0)`.
   */
  readonly push = input(false, { transform: booleanAttribute });
  readonly dismissable = input(true);
  readonly side = input<'left' | 'right' | 'top' | 'bottom'>('right');
  /** Panel width on `left`/`right`; `xl` is the wide "ver detalle" panel. */
  readonly size = input<ArcadeSize | 'xl'>('md');
  /**
   * Custom width for `left`/`right` panels. Accepts a preset token (`'sm' | 'md' | 'lg' | 'xl'`)
   * or any CSS length/expression (e.g. `'min(40vw, 720px)'`, `'40vw'`, `'480px'`). Always capped
   * at `100vw` so the panel never overflows the viewport on narrow screens or at 200% zoom.
   * When empty, falls back to `size` (or the `--drawer-width` CSS custom property if set).
   */
  readonly width = input<ArcadeSize | 'xl' | string>('');
  /** Optional heading rendered in the drawer head (also used as the accessible name). */
  readonly title = input('');
  /** Optional muted line under the title. */
  readonly subtitle = input('');
  readonly closeLabel = input('Cerrar');
  /** Accessible name of the dialog when it has no `title`, e.g. "Filtros". */
  readonly ariaLabel = input('');
  /**
   * Hands the close decision to the host: when true, X, Escape and the backdrop only emit
   * `closeRequested` and leave `open` untouched, so the host sets `open` to false itself (e.g.
   * after confirming discarded changes). Takes precedence over `beforeClose`.
   */
  readonly confirmClose = input(false, { transform: booleanAttribute });
  /**
   * Optional guard run after `closeRequested`. The drawer closes only if it returns (or resolves)
   * true. Ignored while `confirmClose` is true. A result that arrives after the drawer was closed
   * or reopened is discarded. A newer dismissal attempt supersedes a pending async guard (whose
   * late result is then ignored), so a guard that never settles cannot block closing for good.
   */
  readonly beforeClose = input<(() => boolean | Promise<boolean>) | null>(null);
  /** Emits on every dismissal attempt (X, Escape, backdrop), before the drawer closes or not. */
  readonly closeRequested = output<void>();
  /**
   * Emits after the drawer closed itself because of a dismissal (Esc, the backdrop or the close
   * button); setting `open` directly, e.g. from the host in `confirmClose` mode, does not emit.
   */
  readonly closed = output<void>();

  private readonly document = inject(DOCUMENT);
  /** Bumped on every close attempt and every open/close change; stale guard results are dropped. */
  private generation = 0;
  private readonly panel = viewChild<ElementRef<HTMLElement>>('panel');

  /** Preset size class applied to the panel; a preset token in `width` overrides `size`. */
  protected readonly effectiveSize = computed<ArcadeSize | 'xl'>(() => {
    const w = this.width().trim();
    if (w === 'sm' || w === 'md' || w === 'lg' || w === 'xl') {
      return w;
    }
    return this.size();
  });

  /** Inline CSS width applied to `left`/`right` panels when `width` is a custom CSS expression. */
  protected readonly customWidth = computed<string | null>(() => {
    const side = this.side();
    if (side !== 'left' && side !== 'right') return null;
    const w = this.width().trim();
    if (!w || w === 'sm' || w === 'md' || w === 'lg' || w === 'xl') return null;
    return w;
  });

  constructor() {
    useDialogFocus(this.panel, this.modal);
    this.open.subscribe(() => this.generation++);
    afterRenderEffect(onCleanup => {
      const element = this.panel()?.nativeElement;
      if (!element || this.modal() || !this.push()) return;
      const root = this.document.documentElement;
      const side = this.side();
      const horizontal = side === 'left' || side === 'right';
      const publish = () => {
        const size = horizontal ? element.offsetWidth : element.offsetHeight;
        registerPushedInset(root, side, element, size);
      };
      publish();
      const observer = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(publish);
      observer?.observe(element);
      onCleanup(() => {
        observer?.disconnect();
        unregisterPushedInset(root, side, element);
      });
    });
  }

  /**
   * Dismissal entry point for X, Escape and the backdrop. Emits `closeRequested`, then closes
   * (setting `open` to false and emitting `closed`) unless `confirmClose` or `beforeClose` vetoes.
   */
  close(): void {
    if (!this.open() || !this.dismissable()) return;
    const attempt = ++this.generation;
    this.closeRequested.emit();
    if (this.confirmClose()) return;
    const guard = this.beforeClose();
    if (!guard) {
      this.finishClose();
      return;
    }
    const result = guard();
    if (typeof result === 'boolean') {
      if (result) this.finishClose();
      return;
    }
    result.then(
      allowed => {
        if (allowed && attempt === this.generation && this.open()) this.finishClose();
      },
      () => undefined,
    );
  }

  onBackdrop(): void {
    this.close();
  }

  /** Escape belongs to a dialog nested above the drawer (e.g. a confirm modal), not to the drawer. */
  protected onEscape(event: Event): void {
    // A non-modal drawer shares the page with controls that use Escape themselves (a combobox, a
    // popover): leave it to them when they handled the key.
    if (!this.modal() && event.defaultPrevented) return;
    const own = this.panel()?.nativeElement;
    if (!own) return;
    const others = Array.from(this.document.querySelectorAll<HTMLElement>('[aria-modal="true"]'));
    if (others.some(el => this.isStackedAbove(el, own))) return;
    this.close();
  }

  /** True for a visible modal that comes later in DOM order than `own` (i.e. stacked above it). */
  private isStackedAbove(el: HTMLElement, own: HTMLElement): boolean {
    if (el === own || !(own.compareDocumentPosition(el) & Node.DOCUMENT_POSITION_FOLLOWING)) {
      return false;
    }
    if (el.closest('[hidden], [inert]')) return false;
    const view = this.document.defaultView;
    for (let node: HTMLElement | null = el; node; node = node.parentElement) {
      const style = view?.getComputedStyle(node);
      if (style?.display === 'none') return false;
    }
    return view?.getComputedStyle(el).visibility !== 'hidden';
  }

  private finishClose(): void {
    this.open.set(false);
    this.closed.emit();
  }
}
