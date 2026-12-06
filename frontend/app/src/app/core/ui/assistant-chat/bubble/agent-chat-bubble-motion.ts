import { Point } from './agent-chat-bubble';

/**
 * Motion of the agent chat bubble, written straight on its element: it follows the pointer on every
 * move, and a signal plus a render per move would make it trail behind and look rough.
 */

/** The bubble grows a little while it is held, so the student sees it is picked up. */
export const DRAG_SCALE = 1.08;
/** The first move eases in: crossing the drag threshold would otherwise make the bubble jump. */
export const SETTLE_MS = 90;
/** Dropped bubble gliding from where it was let go to its resting place. */
export const DROP_MS = 220;
/**
 * How long the launcher tooltip stays off after the pointer leaves the bubble. The kit's tooltip
 * closes 120 ms after a mouse leave (to let the pointer cross the gap to the bubble), and sits on
 * the launcher's resting place: switching it on any sooner flashes it there after a drop.
 */
export const TOOLTIP_RELEASE_MS = 250;
/** Bubble shrinking and fading as it is dropped on the hide target. */
export const HIDE_MS = 160;

const noop = (): void => undefined;

export function prefersReducedMotion(): boolean {
  return window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
}

/** Transform of a bubble held `dx`, `dy` px away from its resting place. */
export function dragTransform(dx: number, dy: number): string {
  return `translate3d(${dx}px,${dy}px,0) scale(${DRAG_SCALE})`;
}

/** Starts a drag: the first move eases in. Returns the time after which moves follow with no delay. */
export function beginDragMotion(bubble: HTMLElement, now = performance.now()): number {
  bubble.style.willChange = 'transform';
  bubble.style.transition = prefersReducedMotion() ? 'none' : `transform ${SETTLE_MS}ms ease-out`;
  return now + SETTLE_MS;
}

/** Moves the bubble `offset` px from its resting place; after the settling time, with no delay. */
export function moveBubble(
  bubble: HTMLElement,
  offset: Point,
  settledAt: number,
  now = performance.now(),
): void {
  if (now >= settledAt) bubble.style.transition = 'none';
  bubble.style.transform = dragTransform(offset.x, offset.y);
}

/** Gives the element back to its stylesheet. */
export function resetMotion(bubble: HTMLElement): void {
  bubble.style.transform = '';
  bubble.style.transition = '';
  bubble.style.opacity = '';
  bubble.style.willChange = '';
  bubble.style.pointerEvents = '';
}

/**
 * The bubble has just been given its new resting place, with the drag transform still on it. Glides
 * it from where it was let go (`draggedCenter`) to that place instead of making it jump there.
 */
export function animateDrop(bubble: HTMLElement, draggedCenter: Point): () => void {
  // Nothing under the pointer reacts to a bubble that is only gliding past it (hover, tooltip).
  bubble.style.pointerEvents = 'none';
  bubble.style.transition = 'none';
  bubble.style.transform = '';
  const rest = bubble.getBoundingClientRect();
  const dx = draggedCenter.x - (rest.left + rest.width / 2);
  const dy = draggedCenter.y - (rest.top + rest.height / 2);
  if (prefersReducedMotion() || (Math.abs(dx) < 1 && Math.abs(dy) < 1)) {
    resetMotion(bubble);
    return noop;
  }
  bubble.style.transform = dragTransform(dx, dy);
  void bubble.offsetWidth; // Commit the starting point before it is allowed to move.
  bubble.style.transition = `transform ${DROP_MS}ms cubic-bezier(0.2, 0.9, 0.3, 1)`;
  bubble.style.transform = '';
  const timer = setTimeout(() => resetMotion(bubble), DROP_MS + 40);
  return () => {
    clearTimeout(timer);
    resetMotion(bubble);
  };
}

/**
 * Shrinks and fades the bubble where it is, then calls `done` (which removes it). The returned
 * function cancels it: `done` is not called and the bubble is given back to its stylesheet.
 */
export function animateHide(bubble: HTMLElement, offset: Point, done: () => void): () => void {
  if (prefersReducedMotion()) {
    done();
    return noop;
  }
  bubble.style.pointerEvents = 'none';
  bubble.style.transition = `transform ${HIDE_MS}ms ease-in, opacity ${HIDE_MS}ms ease-in`;
  bubble.style.transform = `translate3d(${offset.x}px,${offset.y}px,0) scale(0.2)`;
  bubble.style.opacity = '0';
  const timer = setTimeout(done, HIDE_MS);
  return () => {
    clearTimeout(timer);
    resetMotion(bubble);
  };
}
