import {
  ConnectedOverlayPositionChange,
  ConnectedPosition,
  Overlay,
  OverlayContainer,
  OverlayModule,
} from '@angular/cdk/overlay';
import {
  afterRenderEffect,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  DestroyRef,
  ElementRef,
  computed,
  inject,
  input,
  linkedSignal,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';

const FOCUSABLE = [
  'a[href]',
  'area[href]',
  'button:not([disabled])',
  'input:not([disabled]):not([type="hidden"])',
  'select:not([disabled])',
  'textarea:not([disabled])',
  'iframe',
  '[contenteditable]:not([contenteditable="false"])',
  '[tabindex]',
].join(',');

/** Preferred side of the trigger where the popover opens. */
export type PopoverPlacement = 'top' | 'right' | 'bottom' | 'left';

/** Alignment of the popover along the trigger edge. */
export type PopoverAlignment = 'start' | 'center' | 'end';

/**
 * Look of the trigger button: `none` leaves it bare around the projected content, `ghost-icon`
 * gives it the frame of the kit's ghost icon button.
 */
export type PopoverTriggerAppearance = 'none' | 'ghost-icon';

/**
 * Floating interactive surface anchored to a projected trigger.
 *
 * The component owns the trigger button and overlay behavior while consumers
 * provide trigger visuals through `[popoverTrigger]` and arbitrary panel content.
 */
@Component({
  selector: 'generic-popover',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [OverlayModule],
  templateUrl: './popover.html',
  styleUrl: './popover.css',
})
export class GenericPopover {
  private readonly overlay = inject(Overlay);
  private readonly overlayContainer = inject(OverlayContainer);
  private readonly document = inject(DOCUMENT);
  private readonly destroyRef = inject(DestroyRef);
  private readonly triggerButton = viewChild<ElementRef<HTMLButtonElement>>('triggerButton');
  private readonly panel = viewChild<ElementRef<HTMLDivElement>>('panel');
  private destroyed = false;
  private overlayAttached = false;
  private attachmentGeneration = 0;

  /** Accessible name announced for the trigger button. */
  readonly triggerLabel = input.required<string>();

  /** Optional accessible name for the dialog; defaults to `triggerLabel`. */
  readonly panelLabel = input('');

  /**
   * Appearance of the trigger button. `ghost-icon` draws the ghost icon button frame (38px square,
   * border, hover and press) around the projected icon, and the `tpi-popover-trigger-open` class
   * marks it while the panel is open.
   */
  readonly triggerAppearance = input<PopoverTriggerAppearance>('none');

  /** Whether the trigger takes the kit's ghost icon button classes. */
  protected readonly ghostIcon = computed(() => this.triggerAppearance() === 'ghost-icon');

  /** Preferred side where the floating panel opens. */
  readonly placement = input<PopoverPlacement>('bottom');

  /** Preferred alignment along the selected side. */
  readonly alignment = input<PopoverAlignment>('start');

  /** Distance in pixels between the trigger and the floating panel. */
  readonly gap = input(8);

  /** Width in pixels before the viewport maximum is applied. */
  readonly width = input(340);

  /** Minimum distance in pixels from the viewport edges. */
  readonly viewportMargin = input(12);

  /** Whether clicking outside the floating panel closes it. */
  readonly closeOnOutsideClick = input(true, { transform: booleanAttribute });

  /** Whether moving focus outside the floating panel closes it. */
  readonly closeOnFocusOut = input(true, { transform: booleanAttribute });

  /** Whether the trigger is disabled. */
  readonly disabled = input(false, { transform: booleanAttribute });

  /**
   * Whether the panel fades out before the overlay is detached, for every way of closing except
   * the scroll auto-close. Reduced motion closes at once.
   */
  readonly animateClose = input(false, { transform: booleanAttribute });

  /**
   * Extra class or classes put on the floating panel. The panel hangs from `<body>` (the overlay
   * container), outside any component, so a class is the only way to style it from a screen: use
   * it to set the `--tpi-popover-shadow` and `--tpi-menu-surface` variables, or to restyle what the
   * panel projects, for this popover only. Define the class in a global stylesheet (or a component
   * with `ViewEncapsulation.None`): in the CSS of a component with the default encapsulation the
   * rule does not match, because the panel is created by the popover template.
   */
  readonly panelClass = input<string | readonly string[]>('');

  /** `panelClass` as one string for the class binding. */
  protected readonly panelClasses = computed(() => {
    const value = this.panelClass();
    return (typeof value === 'string' ? value : value.join(' ')).trim();
  });

  /** Current visibility state; supports two-way binding with `[(open)]`. */
  readonly open = model(false);

  /** Whether the overlay can currently be rendered. */
  readonly visible = computed(() => this.open() && !this.disabled());

  /** Whether the overlay is attached: while visible and, with `animateClose`, while it fades out. */
  readonly overlayOpen = linkedSignal<boolean, boolean>({
    source: this.visible,
    computation: (visible, previous) => visible || (!!previous?.value && this.animateClose()),
  });

  /** Whether the panel is playing its exit animation; it is inert meanwhile. */
  readonly closing = computed(() => this.overlayOpen() && !this.visible());

  /** Rendered panel element, or `undefined` while the overlay is detached. */
  readonly panelElement = computed(() => this.panel()?.nativeElement);

  /** Emits after the popover overlay is attached. */
  readonly opened = output<void>();

  /** Emits after the popover overlay is detached while the host remains active. */
  readonly closed = output<void>();

  /** Unique id connecting the trigger and dialog accessibility attributes. */
  readonly panelId = uniqueId('generic-popover');

  /** Repositions on scroll and closes when the trigger leaves the viewport. */
  readonly scrollStrategy = this.overlay.scrollStrategies.reposition({
    scrollThrottle: 16,
    autoClose: true,
  });

  /** Ordered preferred and fallback positions used by the CDK overlay. */
  readonly positions = computed<ConnectedPosition[]>(() =>
    buildPositions(this.placement(), this.alignment(), Math.max(0, this.gap())),
  );

  /** Accessible panel name resolved from the optional override and trigger label. */
  readonly resolvedPanelLabel = computed(() => this.panelLabel().trim() || this.triggerLabel());

  /** Sanitized panel width applied before its viewport maximum. */
  readonly panelWidth = computed(() => Math.max(0, this.width()));

  /** Viewport-aware maximum dimensions shared by every placement. */
  readonly panelMaxWidth = computed(
    () => `calc(100dvw - ${Math.max(0, this.viewportMargin()) * 2}px)`,
  );
  readonly panelMaxHeight = computed(
    () => `calc(100dvh - ${Math.max(0, this.viewportMargin()) * 2}px)`,
  );

  /** Animation origin updated after the CDK resolves collision fallbacks. */
  readonly transformOrigin = signal('top left');

  constructor() {
    this.destroyRef.onDestroy(() => {
      this.destroyed = true;
    });

    afterRenderEffect(onCleanup => {
      const panel = this.panel()?.nativeElement;
      if (!panel) return;

      panel.focus({ preventScroll: true });

      onCleanup(() => {
        if (!this.destroyed) this.restoreFocus(panel);
      });
    });

    afterRenderEffect(() => {
      const panel = this.panel()?.nativeElement;
      if (!this.closing() || !panel) return;

      this.restoreFocus(panel);
      // getAnimations is missing where there is no layout engine (jsdom); then close at once.
      const animations = panel.getAnimations?.() ?? [];
      void Promise.allSettled(animations.map(animation => animation.finished)).then(() => {
        if (!this.destroyed && this.closing()) this.overlayOpen.set(false);
      });
    });
  }

  /** Opens or closes the popover from the trigger. */
  toggle(): void {
    if (this.disabled()) return;

    if (this.open()) {
      this.close();
      return;
    }

    this.open.set(true);
  }

  /** Closes the popover and restores focus to the opening control. */
  close(): void {
    if (!this.open()) return;

    this.open.set(false);
  }

  /** Emits after the floating panel has been attached to the overlay. */
  onAttach(): void {
    this.attachmentGeneration += 1;
    this.overlayAttached = true;
    this.opened.emit();
  }

  /** Moves focus from the trigger into an already open panel. */
  onTriggerKeydown(event: KeyboardEvent): void {
    if (
      event.key !== 'Tab' ||
      event.shiftKey ||
      event.defaultPrevented ||
      event.isComposing ||
      !this.visible()
    )
      return;

    const panel = this.panel()?.nativeElement;
    if (!panel) return;

    event.preventDefault();
    (tabbables(panel)[0] ?? panel).focus({ preventScroll: true });
  }

  /** Handles an interaction outside the overlay according to component settings. */
  onOutsideClick(event: MouseEvent): void {
    const target = event.target as Node | null;
    if (!target || this.triggerButton()?.nativeElement.contains(target)) return;

    const panel = this.panel()?.nativeElement;
    const clickedAnotherOverlay =
      this.overlayContainer.getContainerElement().contains(target) && !panel?.contains(target);
    if (clickedAnotherOverlay) return;

    if (this.closeOnOutsideClick()) {
      this.close();
    }
  }

  /** Closes the floating panel when Escape is pressed inside the overlay. */
  onOverlayKeydown(event: KeyboardEvent): void {
    if (event.key !== 'Escape' || event.defaultPrevented || event.isComposing) return;

    event.preventDefault();
    event.stopPropagation();
    this.close();
  }

  /** Preserves logical Tab order even though the panel is rendered at the end of `body`. */
  onPanelKeydown(event: KeyboardEvent): void {
    if (event.key !== 'Tab' || event.defaultPrevented || event.isComposing) return;

    const panel = this.panel()?.nativeElement;
    const trigger = this.triggerButton()?.nativeElement;
    if (!panel || !trigger) return;

    const items = tabbables(panel);
    const first = items[0];
    const last = items.at(-1);
    const active = deepActiveElement(this.document);

    if (event.shiftKey && (active === panel || isComposedWithin(active, first))) {
      event.preventDefault();
      this.close();
      trigger.focus();
      return;
    }

    if (!event.shiftKey && (!last || isComposedWithin(active, last))) {
      event.preventDefault();
      const next = this.nextTabbableAfterTrigger(trigger);
      this.close();
      (next ?? trigger).focus();
    }
  }

  /** Closes when focus leaves the panel, its trigger, and any nested overlay. */
  onPanelFocusOut(event: FocusEvent): void {
    if (!this.closeOnFocusOut()) return;

    const next = event.relatedTarget as Node | null;
    const panel = this.panel()?.nativeElement;
    const trigger = this.triggerButton()?.nativeElement;
    const focusMovedToAnotherOverlay =
      !!next && this.overlayContainer.getContainerElement().contains(next);
    if (
      !next ||
      isComposedWithin(next, panel) ||
      isComposedWithin(next, trigger) ||
      focusMovedToAnotherOverlay
    )
      return;

    this.close();
  }

  /** Tracks the placement selected by CDK so the entrance animation pivots from the anchor edge. */
  onPositionChange(event: ConnectedOverlayPositionChange): void {
    this.transformOrigin.set(transformOriginFor(event.connectionPair));
  }

  /** Synchronizes state if the CDK overlay detaches externally. */
  onDetach(): void {
    const wasAttached = this.overlayAttached;
    const detachedGeneration = this.attachmentGeneration;
    const openAtDetach = this.open();
    const disabledAtDetach = this.disabled();
    this.overlayAttached = false;

    queueMicrotask(() => {
      if (
        this.destroyed ||
        !wasAttached ||
        this.overlayAttached ||
        this.attachmentGeneration !== detachedGeneration ||
        (!openAtDetach && this.open())
      )
        return;

      if (openAtDetach && this.open() && !disabledAtDetach) this.open.set(false);
      this.closed.emit();
    });
  }

  /** Returns focus to the trigger when it was inside the panel or was lost with it. */
  private restoreFocus(panel: HTMLElement): void {
    const active = deepActiveElement(this.document);
    const focusWasLost =
      !active || active === this.document.body || isComposedWithin(active, panel);
    const trigger = this.triggerButton()?.nativeElement;
    if (focusWasLost && trigger?.isConnected) trigger.focus({ preventScroll: true });
  }

  private nextTabbableAfterTrigger(trigger: HTMLButtonElement): HTMLElement | null {
    const overlayRoot = this.overlayContainer.getContainerElement();
    const documentOrder = tabbables(this.document.body).filter(item => !overlayRoot.contains(item));
    const triggerIndex = documentOrder.indexOf(trigger);
    return triggerIndex >= 0 ? (documentOrder[triggerIndex + 1] ?? null) : null;
  }
}

function tabbables(root: ParentNode): HTMLElement[] {
  const visible = Array.from(root.querySelectorAll<HTMLElement>(FOCUSABLE)).filter(element => {
    if (element.tabIndex < 0 || element.closest('[hidden], [inert]')) return false;

    const style = getComputedStyle(element);
    return style.visibility !== 'hidden' && style.display !== 'none';
  });

  return visible.filter(element => {
    if (!(element instanceof HTMLInputElement) || element.type !== 'radio' || !element.name)
      return true;

    const group = visible.filter(
      candidate =>
        candidate instanceof HTMLInputElement &&
        candidate.type === 'radio' &&
        candidate.name === element.name &&
        candidate.form === element.form,
    ) as HTMLInputElement[];
    return element === (group.find(candidate => candidate.checked) ?? group[0]);
  });
}

function deepActiveElement(root: Document | ShadowRoot): Element | null {
  let active = root.activeElement;
  while (active?.shadowRoot?.activeElement) active = active.shadowRoot.activeElement;
  return active;
}

function isComposedWithin(node: Node | null, container: Node | null | undefined): boolean {
  if (!node || !container) return false;

  let current: Node | null = node;
  while (current) {
    if (current === container) return true;
    const root = current.getRootNode();
    const shadowHost = 'host' in root ? (root as ShadowRoot).host : null;
    current = root !== current && shadowHost ? shadowHost : current.parentNode;
  }
  return false;
}

function transformOriginFor(position: ConnectedPosition): string {
  const horizontal =
    position.overlayX === 'start' ? 'left' : position.overlayX === 'end' ? 'right' : 'center';
  const vertical =
    position.overlayY === 'top' ? 'top' : position.overlayY === 'bottom' ? 'bottom' : 'center';
  return `${horizontal} ${vertical}`;
}

function buildPositions(
  placement: PopoverPlacement,
  alignment: PopoverAlignment,
  gap: number,
): ConnectedPosition[] {
  const opposite: Record<PopoverPlacement, PopoverPlacement> = {
    top: 'bottom',
    right: 'left',
    bottom: 'top',
    left: 'right',
  };
  const perpendicular: Record<PopoverPlacement, readonly PopoverPlacement[]> = {
    top: ['right', 'left'],
    right: ['bottom', 'top'],
    bottom: ['right', 'left'],
    left: ['bottom', 'top'],
  };

  return [placement, opposite[placement], ...perpendicular[placement]].map(side =>
    positionFor(side, alignment, gap),
  );
}

function positionFor(
  placement: PopoverPlacement,
  alignment: PopoverAlignment,
  gap: number,
): ConnectedPosition {
  if (placement === 'top' || placement === 'bottom') {
    return {
      originX: alignment,
      originY: placement === 'bottom' ? 'bottom' : 'top',
      overlayX: alignment,
      overlayY: placement === 'bottom' ? 'top' : 'bottom',
      offsetY: placement === 'bottom' ? gap : -gap,
    };
  }

  const verticalAlignment: 'top' | 'center' | 'bottom' =
    alignment === 'start' ? 'top' : alignment === 'end' ? 'bottom' : 'center';

  return {
    originX: placement === 'right' ? 'end' : 'start',
    originY: verticalAlignment,
    overlayX: placement === 'right' ? 'start' : 'end',
    overlayY: verticalAlignment,
    offsetX: placement === 'right' ? gap : -gap,
  };
}
