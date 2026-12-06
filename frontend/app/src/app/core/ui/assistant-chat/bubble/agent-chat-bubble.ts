/**
 * Placement of the agent chat bubble: the student drags it along the left or the right edge and
 * can drop it on a target at the bottom center to hide it. Pure functions plus the two small stores, so the
 * component only wires pointer events.
 */

/** Diameter of the bubble, in px (3.5rem). */
export const BUBBLE_SIZE = 56;
/** Space kept between the bubble and the edges of the screen, in px. */
export const BUBBLE_MARGIN = 8;
/** Pointer travel before a press becomes a drag, so a slightly shaky click still opens the chat. */
export const DRAG_THRESHOLD = 6;
/** Diameter of the hide target, in px. */
export const HIDE_TARGET_SIZE = 64;
/** Gap between the hide target and the bottom of the screen, in px. */
export const HIDE_TARGET_OFFSET = 24;

/** Room the panel needs on one side of the bubble to open there without being cramped, in px. */
export const PANEL_MIN_HEIGHT = 320;
/** Gap between the bubble and the panel, in px. */
export const PANEL_GAP = 8;

const POSITION_KEY = 'agent-chat-bubble-bottom';
const EDGE_KEY = 'agent-chat-bubble-edge';
const HIDDEN_KEY = 'agent-chat-bubble-hidden';

export type BubbleEdge = 'left' | 'right';
/** Where the panel opens: over the bubble, under it, or beside it on the side of the screen's middle. */
export type PanelSide = 'above' | 'below' | 'beside';

export interface Point {
  readonly x: number;
  readonly y: number;
}

/** Keeps the bubble fully on screen: the distance from the bottom edge, within the viewport. */
export function clampBottom(bottom: number, viewportHeight: number, bubbleSize: number): number {
  const max = Math.max(BUBBLE_MARGIN, viewportHeight - bubbleSize - BUBBLE_MARGIN);
  return Math.min(Math.max(bottom, BUBBLE_MARGIN), max);
}

/** The edge a dropped bubble snaps to: the nearest one. */
export function snapEdge(centerX: number, viewportWidth: number): BubbleEdge {
  return centerX < viewportWidth / 2 ? 'left' : 'right';
}

/**
 * Side of the bubble the panel opens on, given the free room above and below it. Above is the
 * default; below takes over when the bubble is high; beside (toward the middle of the screen, so
 * mirrored on each edge) when neither side has room, so the panel never overlaps the bubble.
 */
export function panelSide(spaceAbove: number, spaceBelow: number): PanelSide {
  if (spaceAbove >= PANEL_MIN_HEIGHT) return 'above';
  if (spaceBelow >= PANEL_MIN_HEIGHT) return 'below';
  return 'beside';
}

/** Whether the pointer travelled far enough from where it was pressed to count as a drag. */
export function passedDragThreshold(from: Point, to: Point): boolean {
  return Math.hypot(to.x - from.x, to.y - from.y) >= DRAG_THRESHOLD;
}

/** Center of the hide target for a viewport: bottom, horizontally centered. */
export function hideTargetCenter(viewportWidth: number, viewportHeight: number, scale = 1): Point {
  return {
    x: viewportWidth / 2,
    y: viewportHeight - (HIDE_TARGET_OFFSET + HIDE_TARGET_SIZE / 2) * scale,
  };
}

/** Whether the bubble's center is over the hide target (their circles touch). */
export function isOverHideTarget(bubbleCenter: Point, targetCenter: Point, scale: number): boolean {
  const reach = ((BUBBLE_SIZE + HIDE_TARGET_SIZE) / 2) * scale;
  return Math.hypot(bubbleCenter.x - targetCenter.x, bubbleCenter.y - targetCenter.y) <= reach;
}

/**
 * How much the root font size differs from the default 16 px. The stylesheet sizes the bubble and
 * its target in rem, so the geometry done here follows the student's font size setting.
 */
export function rootScale(): number {
  const size = parseFloat(getComputedStyle(document.documentElement).fontSize);
  return Number.isFinite(size) && size > 0 ? size / 16 : 1;
}

/** Saved edge of the bubble; the right one until the student moves it. */
export function loadBubbleEdge(storage?: Pick<Storage, 'getItem'>): BubbleEdge {
  try {
    return (storage ?? localStorage).getItem(EDGE_KEY) === 'left' ? 'left' : 'right';
  } catch {
    return 'right';
  }
}

export function saveBubbleEdge(edge: BubbleEdge, storage?: Pick<Storage, 'setItem'>): void {
  try {
    (storage ?? localStorage).setItem(EDGE_KEY, edge);
  } catch {
    // Storage can be blocked (private window): the edge then lasts until reload.
  }
}

/** Saved distance from the bottom edge, or `null` when the student never moved the bubble. */
export function loadBubbleBottom(storage?: Pick<Storage, 'getItem'>): number | null {
  try {
    const raw = (storage ?? localStorage).getItem(POSITION_KEY);
    const value = raw === null ? Number.NaN : Number(raw);
    return Number.isFinite(value) ? value : null;
  } catch {
    return null;
  }
}

export function saveBubbleBottom(bottom: number, storage?: Pick<Storage, 'setItem'>): void {
  try {
    (storage ?? localStorage).setItem(POSITION_KEY, String(Math.round(bottom)));
  } catch {
    // Storage can be blocked (private window): the position then lasts until reload.
  }
}

/** Whether the student hid the bubble during this browser session. */
export function isBubbleHidden(storage?: Pick<Storage, 'getItem'>): boolean {
  try {
    return (storage ?? sessionStorage).getItem(HIDDEN_KEY) === '1';
  } catch {
    return false;
  }
}

export function saveBubbleHidden(storage?: Pick<Storage, 'setItem'>): void {
  try {
    (storage ?? sessionStorage).setItem(HIDDEN_KEY, '1');
  } catch {
    // Hidden only until the page is reloaded.
  }
}

/** Brings the bubble back for the session. */
export function clearBubbleHidden(storage?: Pick<Storage, 'removeItem'>): void {
  try {
    (storage ?? sessionStorage).removeItem(HIDDEN_KEY);
  } catch {
    // Nothing to undo if storage is blocked: it was never saved.
  }
}
