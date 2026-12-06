import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { TOOLTIP_RELEASE_MS } from './agent-chat-bubble-motion';
import {
  BubbleDragController,
  BubbleDragOptions,
  SWALLOW_CLICK_MS,
} from './agent-chat-bubble-drag';

function options(): BubbleDragOptions {
  return {
    scale: (): number => 1,
    bubbleSize: (): number => 56,
    afterRender: (fn: () => void): void => fn(),
    drop: vi.fn(),
    dropped: vi.fn(),
    closePanel: vi.fn(),
    hide: vi.fn(),
  };
}

function pointer(type: string, init: { x: number; y: number }, target: HTMLElement): PointerEvent {
  const event = new MouseEvent(type, { clientX: init.x, clientY: init.y, button: 0 });
  Object.defineProperties(event, {
    pointerId: { value: 1 },
    currentTarget: { value: target },
  });
  return event as PointerEvent;
}

describe('BubbleDragController', () => {
  let bubble: HTMLElement;

  beforeEach(() => {
    vi.useFakeTimers();
    vi.stubGlobal('matchMedia', () => ({ matches: true }));
    bubble = document.createElement('button');
    bubble.getBoundingClientRect = (): DOMRect =>
      ({ left: 100, top: 100, width: 56, height: 56, right: 156, bottom: 156 }) as DOMRect;
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('is not a drag until the pointer travels enough', () => {
    const drag = new BubbleDragController(options());

    drag.pointerDown(pointer('pointerdown', { x: 120, y: 120 }, bubble));
    drag.pointerMove(pointer('pointermove', { x: 122, y: 121 }, bubble));

    expect(drag.dragging()).toBe(false);
  });

  it('turns the press into a drag, keeps the tooltip off and drops on an edge', () => {
    const opts = options();
    const drag = new BubbleDragController(opts);

    drag.pointerDown(pointer('pointerdown', { x: 120, y: 120 }, bubble));
    drag.pointerMove(pointer('pointermove', { x: 220, y: 160 }, bubble));
    expect(drag.dragging()).toBe(true);
    expect(drag.suppressTooltip()).toBe(true);

    drag.pointerUp(pointer('pointerup', { x: 220, y: 160 }, bubble));

    expect(drag.dragging()).toBe(false);
    expect(opts.drop).toHaveBeenCalledTimes(1);
    expect(opts.dropped).toHaveBeenCalledTimes(1);
    expect(opts.hide).not.toHaveBeenCalled();
  });

  it('swallows only the pointer click that follows a drop, and gives up after a while', () => {
    const drag = new BubbleDragController(options());
    drag.pointerDown(pointer('pointerdown', { x: 120, y: 120 }, bubble));
    drag.pointerMove(pointer('pointermove', { x: 220, y: 160 }, bubble));
    drag.pointerUp(pointer('pointerup', { x: 220, y: 160 }, bubble));

    expect(drag.consumeClick(new MouseEvent('click', { detail: 0 }))).toBe(false);
    expect(drag.consumeClick(new MouseEvent('click', { detail: 1 }))).toBe(true);
    expect(drag.consumeClick(new MouseEvent('click', { detail: 1 }))).toBe(false);

    drag.pointerDown(pointer('pointerdown', { x: 120, y: 120 }, bubble));
    drag.pointerMove(pointer('pointermove', { x: 220, y: 160 }, bubble));
    drag.pointerUp(pointer('pointerup', { x: 220, y: 160 }, bubble));
    vi.advanceTimersByTime(SWALLOW_CLICK_MS);

    expect(drag.consumeClick(new MouseEvent('click', { detail: 1 }))).toBe(false);
  });

  it('brings the tooltip back only after the pointer has been away long enough', () => {
    const drag = new BubbleDragController(options());
    drag.pointerDown(pointer('pointerdown', { x: 120, y: 120 }, bubble));
    drag.pointerMove(pointer('pointermove', { x: 220, y: 160 }, bubble));
    drag.pointerUp(pointer('pointerup', { x: 220, y: 160 }, bubble));

    drag.pointerLeave();
    vi.advanceTimersByTime(TOOLTIP_RELEASE_MS - 1);
    expect(drag.suppressTooltip()).toBe(true);
    vi.advanceTimersByTime(1);
    expect(drag.suppressTooltip()).toBe(false);
  });

  it('still drops the bubble when losing the capture ends the press at once', () => {
    const opts = options();
    const drag = new BubbleDragController(opts);
    // Some browsers fire lostpointercapture while the capture is being released.
    bubble.releasePointerCapture = (): void => drag.pointerCancel();
    drag.pointerDown(pointer('pointerdown', { x: 120, y: 120 }, bubble));
    drag.pointerMove(pointer('pointermove', { x: 220, y: 160 }, bubble));

    drag.pointerUp(pointer('pointerup', { x: 220, y: 160 }, bubble));

    expect(opts.drop).toHaveBeenCalledTimes(1);
    expect(drag.consumeClick(new MouseEvent('click', { detail: 1 }))).toBe(true);
  });

  it('brings the tooltip back after a drag the browser cancelled', () => {
    const drag = new BubbleDragController(options());
    drag.pointerDown(pointer('pointerdown', { x: 120, y: 120 }, bubble));
    drag.pointerMove(pointer('pointermove', { x: 220, y: 160 }, bubble));
    expect(drag.suppressTooltip()).toBe(true);

    drag.pointerCancel();
    vi.advanceTimersByTime(TOOLTIP_RELEASE_MS);

    expect(drag.suppressTooltip()).toBe(false);
  });

  it('ends a press the browser took back', () => {
    const drag = new BubbleDragController(options());
    drag.pointerDown(pointer('pointerdown', { x: 120, y: 120 }, bubble));
    drag.pointerMove(pointer('pointermove', { x: 220, y: 160 }, bubble));

    drag.pointerCancel();

    expect(drag.dragging()).toBe(false);
    expect(drag.overHideTarget()).toBe(false);
  });
});
