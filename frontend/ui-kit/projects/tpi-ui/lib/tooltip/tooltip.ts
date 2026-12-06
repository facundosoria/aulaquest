import {
  CdkConnectedOverlay,
  ConnectedOverlayPositionChange,
  ConnectedPosition,
  Overlay,
} from '@angular/cdk/overlay';
import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  DOCUMENT,
  ElementRef,
  computed,
  contentChild,
  effect,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { uniqueId } from '../a11y/ids';
import { GenericTooltipContent } from './tooltip-content';
import { CoordinatedTooltip, TooltipCoordinator } from './tooltip-coordinator';

/**
 * Hover and focus tooltip wrapping a projected trigger. Supports plain `text` or a rich
 * `<ng-template genericTooltipContent>`, and satisfies WCAG 1.4.13 (dismissible, hoverable,
 * persistent).
 */
@Component({
  selector: 'generic-tooltip',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet, CdkConnectedOverlay],
  templateUrl: './tooltip.html',
  styleUrl: './tooltip.css',
  host: {
    '(pointerenter)': 'onPointerEnter($event)',
    '(mouseenter)': 'onMouseEnter()',
    '(mouseleave)': 'onMouseLeave($event)',
    '(focusin)': 'onFocusIn($event)',
    '(focusout)': 'onFocusOut($event)',
    '(keydown)': 'onKeydown($event)',
    '(click)': 'onClick()',
    '(pointerdown)': 'onPointerDown($event)',
  },
})
export class GenericTooltip implements CoordinatedTooltip {
  private readonly coordinator = inject(TooltipCoordinator);
  protected readonly origin = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly overlay = inject(Overlay);
  protected readonly bubble = viewChild<ElementRef<HTMLElement>>('bubble');
  private readonly connectedOverlay = viewChild(CdkConnectedOverlay);
  protected readonly resolvedPosition = signal<'top' | 'bottom' | 'left' | 'right'>('top');
  protected readonly scrollStrategy = this.overlay.scrollStrategies.reposition({
    scrollThrottle: 16,
    autoClose: true,
  });
  protected readonly positions = computed<ConnectedPosition[]>(() => {
    const sides = ['top', 'bottom', 'left', 'right'] as const;
    const opposite = { top: 'bottom', bottom: 'top', left: 'right', right: 'left' } as const;
    const preferred = this.position();
    return [
      preferred,
      opposite[preferred],
      ...sides.filter(side => side !== preferred && side !== opposite[preferred]),
    ].map<ConnectedPosition>(side => ({
      originX: side === 'left' ? 'start' : side === 'right' ? 'end' : 'center',
      originY: side === 'top' ? 'top' : side === 'bottom' ? 'bottom' : 'center',
      overlayX: side === 'left' ? 'end' : side === 'right' ? 'start' : 'center',
      overlayY: side === 'top' ? 'bottom' : side === 'bottom' ? 'top' : 'center',
      offsetX: side === 'left' ? -8 : side === 'right' ? 8 : 0,
      offsetY: side === 'top' ? -8 : side === 'bottom' ? 8 : 0,
    }));
  });
  /** Plain text of the bubble. Optional when a `genericTooltipContent` template is projected. */
  readonly text = input('');
  /** Side of the host where the bubble is placed. */
  readonly position = input<'top' | 'bottom' | 'left' | 'right'>('top');
  /** Suppresses the tooltip bubble when true. */
  readonly disabled = input(false, { transform: booleanAttribute });
  /**
   * Links the bubble to the trigger through `aria-describedby`. Set it to `false` when the text
   * repeats the trigger's accessible name, so screen readers do not announce it twice.
   */
  readonly describe = input(true, { transform: booleanAttribute });
  /**
   * `default` is the inverse bubble for short text. `surface` uses the surface, border and card
   * shadow tokens, for rich content such as badges.
   */
  readonly appearance = input<'default' | 'surface'>('default');
  /** Rich content projected with `<ng-template genericTooltipContent>`; replaces `text`. */
  protected readonly richContent = contentChild(GenericTooltipContent);
  /** Whether there is anything to show: a rich template or non-empty text. */
  protected readonly hasContent = computed(() => !!this.richContent() || !!this.text());

  /** Hover and focus are tracked independently so the tooltip doesn't hide
   * on mouseleave while the trigger still has keyboard focus (or vice versa). */
  readonly hovering = signal(false);
  readonly focused = signal(false);
  /** Set by Escape (WCAG 1.4.13); cleared when the pointer or the focus comes in again. */
  private readonly dismissed = signal(false);
  /** Temporarily hidden because another tooltip took the coordinator turn (preserves focus state). */
  private readonly suppressed = signal(false);
  /** The element that received focus inside the host: the one the tooltip describes. */
  private readonly focusTarget = signal<HTMLElement | null>(null);
  /** Touch fires an emulated mouseenter with no mouseleave, so it cannot hover. A mouse and a pen can. */
  private readonly canHover = signal(true);

  readonly visible = computed(
    () =>
      !this.disabled() &&
      this.hasContent() &&
      !this.dismissed() &&
      !this.suppressed() &&
      (this.hovering() || this.focused()),
  );
  protected readonly hoverable = computed(() => this.hovering() && this.canHover());

  readonly tooltipId = uniqueId('generic-tooltip');

  private readonly host = this.origin.nativeElement;
  private readonly document = inject(DOCUMENT);
  /** Set by a mouse or pen press on the host until the focus it causes arrives (see `onFocusIn`). */
  private pointerFocus = false;
  private readonly endPointerFocus = (): void => {
    this.pointerFocus = false;
    for (const type of POINTER_FOCUS_END_EVENTS) {
      this.document.removeEventListener(type, this.endPointerFocus, true);
    }
  };
  /**
   * The control a mouse or pen press focused. While it holds the focus, a `focusin` on it that
   * arrives with no related target and no press (the browser handing the focus back when the window
   * is activated again) is the same pointer focus, not a keyboard one.
   */
  private pointerFocusedTarget: EventTarget | null = null;
  /** Ends the memory above once the person does something else: a key, or a press elsewhere. */
  private readonly forgetPointerFocusedTarget = (event?: Event): void => {
    if (event instanceof KeyboardEvent && MODIFIER_KEYS.has(event.key)) return;
    if (
      event instanceof PointerEvent &&
      event.target instanceof Node &&
      this.host.contains(event.target)
    ) {
      return;
    }
    this.pointerFocusedTarget = null;
    this.document.removeEventListener('keydown', this.forgetPointerFocusedTarget, true);
    this.document.removeEventListener('pointerdown', this.forgetPointerFocusedTarget, true);
  };
  private leaveTimer: ReturnType<typeof setTimeout> | undefined;
  /** Escape for a tooltip opened by hover alone: no focus inside it, so the key never reaches the
   * host. Registered for the time the pointer is over the host; the key goes on to the focused
   * control elsewhere (a select, a search field, a modal). */
  private readonly onDocumentKeydown = (event: KeyboardEvent) => {
    if (this.visible() && !this.focused() && isUnhandledEscape(event)) this.dismissed.set(true);
  };

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      clearTimeout(this.leaveTimer);
      this.coordinator.release(this);
      this.document.removeEventListener('keydown', this.onDocumentKeydown);
      this.endPointerFocus();
      this.forgetPointerFocusedTarget();
    });

    // Adds the bubble id to the described element's aria-describedby while visible and removes
    // only that id afterwards, so the consumer's own ids stay. The described element is the one
    // focused inside the host or, when nothing is, the host itself.
    effect(onCleanup => {
      const target = this.focusTarget() ?? this.host;
      if (!this.describe() || !this.visible() || describedBy(target).includes(this.tooltipId)) {
        return;
      }
      target.setAttribute('aria-describedby', [...describedBy(target), this.tooltipId].join(' '));
      onCleanup(() => {
        const rest = describedBy(target).filter(token => token !== this.tooltipId);
        if (rest.length) target.setAttribute('aria-describedby', rest.join(' '));
        else target.removeAttribute('aria-describedby');
      });
    });
  }

  /** Escape from the focused element inside the tooltip. It bubbles here after the element's own
   * handlers ran, and stops so the surrounding modal or drawer does not close with the same key. */
  protected onKeydown(event: KeyboardEvent): void {
    if (!this.visible() || !isUnhandledEscape(event)) return;
    this.dismissed.set(true);
    event.stopPropagation();
  }

  /** A click or tap is a new interaction: it shows again a tooltip that Escape had dismissed. */
  protected onClick(): void {
    if (this.focused() || this.hovering()) this.dismissed.set(false);
  }

  /**
   * A mouse or pen press focuses the control right after this event, and that focus must not open
   * the bubble: hover already covers the pointer. A touch tap is left out on purpose, because touch
   * cannot hover and the focus it gives is the only way the bubble shows there.
   */
  protected onPointerDown(event: PointerEvent): void {
    // Only a pointer that is already hovering the host has the bubble open without the focus: a
    // pen that cannot hover, like touch, gets the bubble from the focus or not at all.
    if (event.pointerType === 'touch' || !this.hovering()) return;
    this.pointerFocus = true;
    // A press that focuses nothing must not turn a later keyboard focus into pointer focus: the mark
    // ends with the press (or a key), so it never outlives the interaction that set it.
    for (const type of POINTER_FOCUS_END_EVENTS) {
      this.document.addEventListener(type, this.endPointerFocus, true);
    }
  }

  protected onPointerEnter(event: PointerEvent): void {
    this.canHover.set(event.pointerType !== 'touch');
  }

  protected onMouseEnter(): void {
    clearTimeout(this.leaveTimer);
    if (!this.canHover()) return;
    this.coordinator.activate(this);
    this.suppressed.set(false);
    this.dismissed.set(false);
    this.hovering.set(true);
    this.document.addEventListener('keydown', this.onDocumentKeydown);
  }

  protected onMouseLeave(event: MouseEvent): void {
    const next = event.relatedTarget;
    if (
      next instanceof Node &&
      (this.host.contains(next) || this.bubble()?.nativeElement.contains(next))
    )
      return;
    clearTimeout(this.leaveTimer);
    const close = (): void => {
      this.hovering.set(false);
      this.document.removeEventListener('keydown', this.onDocumentKeydown);
      if (!this.focused()) {
        this.suppressed.set(false);
        this.coordinator.release(this);
      }
    };
    // The overlay is outside the host. Allow crossing the small gap without hiding it.
    if (next instanceof Node) this.leaveTimer = setTimeout(close, 120);
    else close();
  }

  /** Hides the tooltip bubble at once while preserving focus state so it can resume. */
  closeNow(): void {
    clearTimeout(this.leaveTimer);
    this.hovering.set(false);
    this.suppressed.set(true);
    this.document.removeEventListener('keydown', this.onDocumentKeydown);
  }

  /** Restores visibility when this tooltip regains its turn and still holds keyboard focus. */
  restore(): boolean {
    if (!this.focused() || this.dismissed() || this.disabled() || !this.hasContent()) return false;
    this.suppressed.set(false);
    return true;
  }

  protected onPositionChange(event: ConnectedOverlayPositionChange): void {
    const pair = event.connectionPair;
    this.resolvedPosition.set(
      pair.offsetX
        ? pair.offsetX < 0
          ? 'left'
          : 'right'
        : pair.offsetY && pair.offsetY < 0
          ? 'top'
          : 'bottom',
    );
  }

  protected onAttach(): void {
    // A focus-only tooltip must not turn the overlay pane into a transparent click blocker.
    const pane = this.connectedOverlay()?.overlayRef?.overlayElement;
    if (pane) pane.style.pointerEvents = 'none';
  }

  protected onDetach(): void {
    if (this.visible()) this.dismissed.set(true);
  }

  protected onFocusIn(event: FocusEvent): void {
    // Focus given by a mouse press is not a keyboard interaction: hover already covers it. Keeping it
    // would leave the bubble open after the pointer leaves, for instance when a double click on a
    // link that navigates on the first click lands the second one on an already-routed page.
    // The same goes for the focus the browser hands back to that control when the window is
    // activated again: it comes with no related target and no press.
    const regained = event.relatedTarget === null && event.target === this.pointerFocusedTarget;
    if (this.pointerFocus || regained) {
      this.endPointerFocus();
      this.rememberPointerFocusedTarget(event.target);
      // Any keyboard focus held before the press is over: the pressed control owns the focus now.
      this.focused.set(false);
      this.focusTarget.set(event.target instanceof HTMLElement ? event.target : null);
      if (!this.hovering()) {
        this.suppressed.set(false);
        this.coordinator.release(this);
      }
      return;
    }
    // Focus coming in from outside is a new interaction; moving between controls inside is not.
    if (!this.focused()) this.dismissed.set(false);
    this.coordinator.activate(this);
    this.suppressed.set(false);
    this.focusTarget.set(event.target instanceof HTMLElement ? event.target : null);
    this.focused.set(true);
  }

  private rememberPointerFocusedTarget(target: EventTarget | null): void {
    this.pointerFocusedTarget = target;
    this.document.addEventListener('keydown', this.forgetPointerFocusedTarget, true);
    this.document.addEventListener('pointerdown', this.forgetPointerFocusedTarget, true);
  }

  protected onFocusOut(event: FocusEvent): void {
    // The focus moved to another control: the one that held it is no longer remembered.
    if (event.relatedTarget instanceof Node) this.forgetPointerFocusedTarget();
    if (event.relatedTarget instanceof Node && this.host.contains(event.relatedTarget)) return;
    this.focused.set(false);
    this.focusTarget.set(null);
    if (!this.hovering()) {
      this.suppressed.set(false);
      this.coordinator.release(this);
    }
  }
}

/** Keys that say nothing about where the person is working: Alt+Tab to another window sends Alt. */
const MODIFIER_KEYS = new Set(['Alt', 'Control', 'Meta', 'Shift', 'AltGraph', 'OS']);

/** Events that end a pointer press (or prove the next focus comes from the keyboard). */
const POINTER_FOCUS_END_EVENTS = ['pointerup', 'pointercancel', 'keydown'] as const;

function isUnhandledEscape(event: KeyboardEvent): boolean {
  return event.key === 'Escape' && !event.defaultPrevented && !event.isComposing;
}

function describedBy(element: HTMLElement): string[] {
  return (element.getAttribute('aria-describedby') ?? '').split(' ').filter(Boolean);
}
