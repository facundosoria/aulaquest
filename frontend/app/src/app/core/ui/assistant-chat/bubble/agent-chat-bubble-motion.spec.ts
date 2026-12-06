import { afterEach, describe, expect, it, vi } from 'vitest';

import {
  DRAG_SCALE,
  SETTLE_MS,
  animateDrop,
  animateHide,
  beginDragMotion,
  dragTransform,
  moveBubble,
  resetMotion,
} from './agent-chat-bubble-motion';

function bubbleAt(center: { x: number; y: number }): HTMLElement {
  const bubble = document.createElement('button');
  bubble.getBoundingClientRect = (): DOMRect =>
    ({
      left: center.x - 28,
      top: center.y - 28,
      width: 56,
      height: 56,
      right: center.x + 28,
      bottom: center.y + 28,
    }) as DOMRect;
  return bubble;
}

function reduceMotion(reduced: boolean): void {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: reduced && query.includes('prefers-reduced-motion'),
  }));
}

describe('agent chat bubble motion', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  it('grows the bubble a little while it is held', () => {
    expect(dragTransform(10, -20)).toBe(`translate3d(10px,-20px,0) scale(${DRAG_SCALE})`);
  });

  it('eases the first move in and then follows with no delay', () => {
    reduceMotion(false);
    const bubble = bubbleAt({ x: 0, y: 0 });

    const settledAt = beginDragMotion(bubble, 1000);
    expect(settledAt).toBe(1000 + SETTLE_MS);
    expect(bubble.style.transition).toBe(`transform ${SETTLE_MS}ms ease-out`);
    expect(bubble.style.willChange).toBe('transform');

    moveBubble(bubble, { x: 5, y: 5 }, settledAt, 1010);
    expect(bubble.style.transition).toBe(`transform ${SETTLE_MS}ms ease-out`);

    moveBubble(bubble, { x: 9, y: 9 }, settledAt, settledAt);
    expect(bubble.style.transition).toBe('none');
    expect(bubble.style.transform).toBe(dragTransform(9, 9));
  });

  it('follows the pointer with no easing at all when the student reduces motion', () => {
    reduceMotion(true);
    const bubble = bubbleAt({ x: 0, y: 0 });

    beginDragMotion(bubble);

    expect(bubble.style.transition).toBe('none');
  });

  it('gives the element back to its stylesheet', () => {
    const bubble = bubbleAt({ x: 0, y: 0 });
    Object.assign(bubble.style, {
      transform: 'x',
      transition: 'y',
      opacity: '0',
      willChange: 'transform',
      pointerEvents: 'none',
    });

    resetMotion(bubble);

    expect(bubble.style.transform).toBe('');
    expect(bubble.style.transition).toBe('');
    expect(bubble.style.opacity).toBe('');
    expect(bubble.style.willChange).toBe('');
    expect(bubble.style.pointerEvents).toBe('');
  });

  it('glides a dropped bubble from where it was let go to its place, then lets go of it', () => {
    reduceMotion(false);
    vi.useFakeTimers();
    const bubble = bubbleAt({ x: 900, y: 700 });

    animateDrop(bubble, { x: 400, y: 300 });

    expect(bubble.style.transition).toContain('transform 220ms');
    expect(bubble.style.transform).toBe('');

    vi.advanceTimersByTime(300);
    expect(bubble.style.transition).toBe('');
  });

  it('does not animate a bubble that is already in place', () => {
    reduceMotion(false);
    const bubble = bubbleAt({ x: 900, y: 700 });
    bubble.style.willChange = 'transform';

    animateDrop(bubble, { x: 900.4, y: 700.2 });

    expect(bubble.style.transition).toBe('');
    expect(bubble.style.willChange).toBe('');
  });

  it('puts a dropped bubble in place at once when the student reduces motion', () => {
    reduceMotion(true);
    const bubble = bubbleAt({ x: 900, y: 700 });

    animateDrop(bubble, { x: 400, y: 300 });

    expect(bubble.style.transition).toBe('');
    expect(bubble.style.transform).toBe('');
  });

  it('shrinks and fades the bubble before it goes', () => {
    reduceMotion(false);
    vi.useFakeTimers();
    const bubble = bubbleAt({ x: 0, y: 0 });
    const done = vi.fn();

    animateHide(bubble, { x: 5, y: 6 }, done);

    expect(bubble.style.opacity).toBe('0');
    expect(bubble.style.pointerEvents).toBe('none');
    expect(bubble.style.transform).toContain('scale(0.2)');
    expect(done).not.toHaveBeenCalled();

    vi.advanceTimersByTime(200);
    expect(done).toHaveBeenCalledTimes(1);
  });

  it('never removes the bubble once the hide animation is cancelled, and gives it back', () => {
    reduceMotion(false);
    vi.useFakeTimers();
    const bubble = bubbleAt({ x: 0, y: 0 });
    const done = vi.fn();

    const cancel = animateHide(bubble, { x: 5, y: 6 }, done);
    cancel();
    vi.advanceTimersByTime(500);

    expect(done).not.toHaveBeenCalled();
    expect(bubble.style.opacity).toBe('');
    expect(bubble.style.pointerEvents).toBe('');
  });

  it('stops the drop glide when it is cancelled, so the reset never comes late', () => {
    reduceMotion(false);
    vi.useFakeTimers();
    const bubble = bubbleAt({ x: 100, y: 100 });
    bubble.style.transform = dragTransform(40, 40);

    const cancel = animateDrop(bubble, { x: 400, y: 300 });
    expect(bubble.style.pointerEvents).toBe('none');
    cancel();
    expect(bubble.style.pointerEvents).toBe('');

    // A new press has already started: the old timer must not clear its transform.
    bubble.style.transform = dragTransform(1, 1);
    vi.advanceTimersByTime(500);
    expect(bubble.style.transform).toBe(dragTransform(1, 1));
  });

  it('removes the bubble at once when the student reduces motion', () => {
    reduceMotion(true);
    const done = vi.fn();

    animateHide(bubbleAt({ x: 0, y: 0 }), { x: 0, y: 0 }, done);

    expect(done).toHaveBeenCalledTimes(1);
  });
});
