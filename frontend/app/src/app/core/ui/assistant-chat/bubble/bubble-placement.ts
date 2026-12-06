import { computed, signal } from '@angular/core';

import {
  BUBBLE_MARGIN,
  BUBBLE_SIZE,
  BubbleEdge,
  PANEL_GAP,
  PanelSide,
  clampBottom,
  loadBubbleBottom,
  loadBubbleEdge,
  panelSide as choosePanelSide,
  rootScale,
  saveBubbleBottom,
  saveBubbleEdge,
} from './agent-chat-bubble';
import { BubbleDragController } from './agent-chat-bubble-drag';

/** How far one Alt + Up / Down key press moves the bubble, in px at the default font size. */
const KEYBOARD_STEP = 48;

/** What the placement needs from the chat that owns the bubble. */
export interface BubblePlacementOptions {
  /**
   * Prefix of the chat's stylesheet: its container is `.<prefix>`, its bubble
   * `.<prefix>-launcher` and the lowest it may reach `--<prefix>-floor`.
   */
  prefix: string;
  /** Finds an element inside the chat. */
  query: <T extends Element>(selector: string) => T | null;
  /** Runs `fn` once the next render is on screen. */
  afterRender: (fn: () => void) => void;
  /** The panel is open. */
  isOpen: () => boolean;
  /** The panel must go out of sight (the bubble was dropped on the hide target). */
  closePanel: () => void;
  /** The bubble was dropped and has started gliding to its place. */
  dropped: () => void;
  /** The hide animation is over. Absent where the bubble cannot be hidden (no hide target then). */
  hide?: () => void;
}

/**
 * Where the chat bubble is and how it moves: its height and edge (kept in the storage the chats
 * share, so the one on screen is always where the person left it), the side its panel opens on,
 * the drag, the Alt + arrows and the resize. The course agent and the help bubble both own one,
 * so the two cannot drift apart.
 *
 * Plain class, to be created in an injection context (a component field): it holds signals the
 * template reads and no state of its own beyond them.
 */
export class BubblePlacement {
  /** Root font size over 16: the stylesheet sizes the bubble in rem, so the geometry follows it. */
  readonly scale = signal(rootScale());
  readonly bubbleSize = computed(() => BUBBLE_SIZE * this.scale());
  /** Distance of the bubble from the bottom edge once moved; `null` = default. */
  readonly bubbleBottom = signal<number | null>(this.storedBottom());
  /** The side of the screen the bubble sits on; everything else mirrors it. */
  readonly bubbleEdge = signal<BubbleEdge>(loadBubbleEdge());
  /** Where the panel opens, so it never overlaps the bubble nor runs off the screen. */
  readonly panelSide = signal<PanelSide>('above');
  /** The pointer gesture on the bubble. */
  readonly drag: BubbleDragController;

  private resizeFrame = 0;

  constructor(private readonly options: BubblePlacementOptions) {
    this.drag = new BubbleDragController({
      scale: (): number => this.scale(),
      bubbleSize: (): number => this.bubbleSize(),
      afterRender: options.afterRender,
      drop: (bottom: number, edge: BubbleEdge): void => this.place(bottom, edge),
      dropped: options.dropped,
      closePanel: options.closePanel,
      hide: options.hide,
    });
  }

  /** The scale is measured again at every press, as the font size may have changed since. */
  pointerDown(event: PointerEvent): void {
    this.scale.set(rootScale());
    this.drag.pointerDown(event);
  }

  /**
   * Alt + arrows move the bubble without a pointer: up and down by a step, left and right to the
   * other edge of the screen. The arrow keys alone keep their usual job.
   */
  keydown(event: KeyboardEvent): void {
    if (!event.altKey || event.ctrlKey || event.metaKey) return;
    const bubble = event.currentTarget as HTMLElement;
    const rest = window.innerHeight - bubble.getBoundingClientRect().bottom;
    let bottom = rest;
    let edge = this.bubbleEdge();
    switch (event.key) {
      case 'ArrowUp':
        bottom = rest + KEYBOARD_STEP * this.scale();
        break;
      case 'ArrowDown':
        bottom = rest - KEYBOARD_STEP * this.scale();
        break;
      case 'ArrowLeft':
        edge = 'left';
        break;
      case 'ArrowRight':
        edge = 'right';
        break;
      default:
        return;
    }
    // Alt + Left / Right would otherwise go back / forward in the history.
    event.preventDefault();
    this.place(clampBottom(bottom, window.innerHeight, this.bubbleSize()), edge);
  }

  /**
   * A resized window changes the room around the bubble, and may come with another root font
   * size: the geometry is measured again and the open panel picks its side again. Once per
   * frame, so dragging the window edge does not recalculate styles on every event.
   */
  resize(): void {
    if (this.resizeFrame) return;
    this.resizeFrame = requestAnimationFrame(() => {
      this.resizeFrame = 0;
      this.scale.set(rootScale());
      // A smaller window can leave the bubble below its floor: bring it back on screen.
      const bottom = this.bubbleBottom();
      if (bottom !== null) {
        this.bubbleBottom.set(clampBottom(bottom, window.innerHeight, this.bubbleSize()));
      }
      if (this.options.isOpen()) this.updatePanelSide();
    });
  }

  /** Chooses the side of the bubble with room for the panel, from where the bubble really is. */
  updatePanelSide(restBottom?: number): void {
    const bubble = this.options.query<HTMLElement>(`.${this.options.prefix}-launcher`);
    if (!bubble) return;
    // Right after a drop the bubble is still drawn where it was let go: its resting place is given.
    const floor = this.bottomFloor();
    const top =
      restBottom === undefined
        ? bubble.getBoundingClientRect().top
        : window.innerHeight - Math.max(restBottom, floor) - this.bubbleSize();
    const spaceAbove = top - PANEL_GAP - BUBBLE_MARGIN;
    const spaceBelow = window.innerHeight - (top + this.bubbleSize()) - PANEL_GAP - floor;
    this.panelSide.set(choosePanelSide(spaceAbove, spaceBelow));
  }

  /** Cancels the frame in flight and the drag's timers and animation. */
  destroy(): void {
    cancelAnimationFrame(this.resizeFrame);
    this.drag.destroy();
  }

  /** Puts the bubble at a height and an edge, remembers it and gives an open panel its side. */
  private place(bottom: number, edge: BubbleEdge): void {
    this.bubbleBottom.set(bottom);
    this.bubbleEdge.set(edge);
    saveBubbleBottom(bottom);
    saveBubbleEdge(edge);
    if (this.options.isOpen()) this.updatePanelSide(bottom);
  }

  /** The saved height, kept on screen at the size of this window; `null` when never moved. */
  private storedBottom(): number | null {
    const stored = loadBubbleBottom();
    return stored === null
      ? null
      : clampBottom(stored, window.innerHeight, BUBBLE_SIZE * this.scale());
  }

  /** The lowest the panel may reach, as the stylesheet resolved it (screen margin plus bottom nav). */
  private bottomFloor(): number {
    const container = this.options.query<HTMLElement>(`.${this.options.prefix}`);
    const floor = container
      ? parseFloat(getComputedStyle(container).getPropertyValue(`--${this.options.prefix}-floor`))
      : Number.NaN;
    return Number.isFinite(floor) ? floor : BUBBLE_MARGIN;
  }
}
