import { signal } from '@angular/core';

import {
  BubbleEdge,
  Point,
  clampBottom,
  hideTargetCenter,
  isOverHideTarget,
  passedDragThreshold,
  snapEdge,
} from './agent-chat-bubble';
import {
  TOOLTIP_RELEASE_MS,
  animateDrop,
  animateHide,
  beginDragMotion,
  moveBubble,
  resetMotion,
} from './agent-chat-bubble-motion';

/** How long a drop waits for the click it may be followed by before giving up on it. */
export const SWALLOW_CLICK_MS = 250;

/** What the drag needs from the widget that owns the bubble. */
export interface BubbleDragOptions {
  /** Root font size over 16: the sizes the drag works with grow with it. */
  scale: () => number;
  /** The size of the bubble, already scaled. */
  bubbleSize: () => number;
  /** Runs `fn` once the next render is on screen. */
  afterRender: (fn: () => void) => void;
  /** The bubble was let go: it rests at this height and edge. */
  drop: (bottom: number, edge: BubbleEdge) => void;
  /** The drop is rendered and the bubble has started gliding to its place. */
  dropped: () => void;
  /** The bubble was let go over the hide target, before it animates away. */
  closePanel: () => void;
  /**
   * The hide animation is over: the bubble can go. Absent where the bubble has no way back, and
   * then there is no hide target either: a drop anywhere is just a drop.
   */
  hide?: () => void;
}

/**
 * The pointer gesture on the chat bubble: a press that becomes a drag after a few pixels, the
 * easing while it moves, the drop that snaps to an edge and the hide target. The widget decides
 * what a drop or a hide means; this only tracks the finger and keeps the bubble's look in step.
 */
export class BubbleDragController {
  /** The bubble is being dragged. */
  readonly dragging = signal(false);
  /** The dragged bubble is over the hide target. */
  readonly overHideTarget = signal(false);
  /**
   * The launcher's tooltip stays off from the moment the bubble is picked up until the pointer has
   * really left it: while a pointer is captured the browser still counts it over the bubble, so
   * enabling the tooltip on drop would flash it where the bubble is no longer.
   */
  readonly suppressTooltip = signal(false);

  /** The press in progress: where it started and the bubble's center and distance from the bottom. */
  private press: {
    pointerId: number;
    bubble: HTMLElement;
    from: Point;
    center: Point;
    bottom: number;
  } | null = null;
  /** How far the pointer is from where it was pressed. Plain field: it changes on every move. */
  private offset: Point = { x: 0, y: 0 };
  /** When the first, easing-in move of a drag is over and the bubble follows with no delay. */
  private settledAt = 0;
  /** A drag ends in a click event that must not open or close the panel. */
  private swallowClick = false;
  /** Stops the drop or hide animation in progress, so it never touches a stale element. */
  private cancelMotion: (() => void) | undefined;
  private tooltipTimer: ReturnType<typeof setTimeout> | undefined;
  private swallowTimer: ReturnType<typeof setTimeout> | undefined;

  constructor(private readonly options: BubbleDragOptions) {}

  /** Starts tracking a press on the bubble; it becomes a drag once the pointer travels enough. */
  pointerDown(event: PointerEvent): void {
    // A second finger must not take over a press in progress.
    if (event.button !== 0 || this.press) return;
    this.cancelMotion?.();
    this.cancelMotion = undefined;
    const bubble = event.currentTarget as HTMLElement;
    const rect = bubble.getBoundingClientRect();
    this.press = {
      pointerId: event.pointerId,
      bubble,
      from: { x: event.clientX, y: event.clientY },
      center: { x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 },
      bottom: window.innerHeight - rect.bottom,
    };
    bubble.setPointerCapture?.(event.pointerId);
  }

  pointerMove(event: PointerEvent): void {
    const press = this.press;
    if (press?.pointerId !== event.pointerId) return;
    const at = { x: event.clientX, y: event.clientY };
    if (!this.dragging()) {
      if (!passedDragThreshold(press.from, at)) return;
      this.dragging.set(true);
      clearTimeout(this.tooltipTimer);
      this.suppressTooltip.set(true);
      this.settledAt = beginDragMotion(press.bubble);
      // The panel is anchored to the bubble: it stays open but out of sight while it moves.
    }
    const offset = { x: at.x - press.from.x, y: at.y - press.from.y };
    this.offset = offset;
    moveBubble(press.bubble, offset, this.settledAt);
    const center = { x: press.center.x + offset.x, y: press.center.y + offset.y };
    const scale = this.options.scale();
    this.overHideTarget.set(
      !!this.options.hide &&
        isOverHideTarget(
          center,
          hideTargetCenter(window.innerWidth, window.innerHeight, scale),
          scale,
        ),
    );
  }

  pointerUp(event: PointerEvent): void {
    const press = this.press;
    if (press?.pointerId !== event.pointerId) return;
    // Read before the capture is released: losing it ends the press and clears all of this.
    const { offset } = this;
    const wasDragging = this.dragging();
    const overTarget = this.overHideTarget();
    (event.currentTarget as HTMLElement).releasePointerCapture?.(event.pointerId);
    if (!wasDragging) {
      this.endPress();
      return;
    }
    const dropped = { x: press.center.x + offset.x, y: press.center.y + offset.y };
    // The click that follows a drag must not toggle the panel.
    this.swallowClick = true;
    // Gone with that click; the timer covers a browser that sends none (released off the bubble).
    clearTimeout(this.swallowTimer);
    this.swallowTimer = setTimeout(() => (this.swallowClick = false), SWALLOW_CLICK_MS);
    press.bubble.blur();
    const hide = this.options.hide;
    if (overTarget && hide) {
      this.endPress();
      this.options.closePanel();
      this.cancelMotion = animateHide(press.bubble, offset, hide);
      return;
    }
    // Dropped anywhere: it settles on the nearest side edge at the height it was let go.
    const bottom = clampBottom(
      press.bottom - offset.y,
      window.innerHeight,
      this.options.bubbleSize(),
    );
    this.options.drop(bottom, snapEdge(dropped.x, window.innerWidth));
    this.endPress();
    // It keeps its dragged look until the new place is rendered, then glides there.
    this.options.afterRender(() => {
      this.cancelMotion = animateDrop(press.bubble, dropped);
      this.options.dropped();
    });
  }

  /** The browser took the pointer back (or it was lost): the press can never end by itself. */
  pointerCancel(): void {
    const bubble = this.press?.bubble;
    const wasDragging = this.dragging();
    this.endPress();
    if (bubble) resetMotion(bubble);
    // A drag cut short never gets a pointer leave of its own: the tooltip comes back as after one.
    if (wasDragging) this.pointerLeave();
  }

  /**
   * The pointer left the bubble. The tooltip may come back, but only after the kit's own tooltip
   * has had time to close: it hangs on for 120 ms after a mouse leave, at the launcher's place.
   */
  pointerLeave(): void {
    if (this.dragging()) return;
    clearTimeout(this.tooltipTimer);
    this.tooltipTimer = setTimeout(() => this.suppressTooltip.set(false), TOOLTIP_RELEASE_MS);
  }

  /** A fresh hover: the student really is over the bubble, so its tooltip may show. */
  pointerEnter(): void {
    if (this.dragging()) return;
    clearTimeout(this.tooltipTimer);
    this.suppressTooltip.set(false);
  }

  /**
   * Whether this click is the one that follows a drop, and so must be ignored. Only a pointer click
   * (detail > 0) can be that one; a keyboard one never is.
   */
  consumeClick(event?: MouseEvent): boolean {
    if (!this.swallowClick || (event?.detail ?? 0) <= 0) return false;
    this.swallowClick = false;
    clearTimeout(this.swallowTimer);
    return true;
  }

  /** Clears the timers and stops the animation in progress. */
  destroy(): void {
    clearTimeout(this.tooltipTimer);
    clearTimeout(this.swallowTimer);
    this.cancelMotion?.();
  }

  /** Ends the press. A bubble left mid-air by a drop is handed to its own animation, not reset. */
  private endPress(): void {
    const press = this.press;
    const wasDragging = this.dragging();
    this.press = null;
    this.offset = { x: 0, y: 0 };
    this.dragging.set(false);
    this.overHideTarget.set(false);
    if (press && !wasDragging) resetMotion(press.bubble);
  }
}
