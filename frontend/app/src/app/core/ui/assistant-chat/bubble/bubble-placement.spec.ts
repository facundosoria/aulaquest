import { beforeEach, describe, expect, it, vi } from 'vitest';

import { BubblePlacement } from './bubble-placement';

function setup(open = false): { placement: BubblePlacement; closePanel: () => void } {
  const closePanel = vi.fn();
  const placement = new BubblePlacement({
    prefix: 'test-chat',
    query: <T extends Element>(): T | null => null,
    afterRender: (fn: () => void): void => fn(),
    isOpen: (): boolean => open,
    closePanel,
    dropped: vi.fn(),
  });
  return { placement, closePanel };
}

function altKey(key: string): KeyboardEvent {
  const bubble = document.createElement('button');
  vi.spyOn(bubble, 'getBoundingClientRect').mockReturnValue({ bottom: 700 } as DOMRect);
  const event = new KeyboardEvent('keydown', { key, altKey: true, cancelable: true });
  Object.defineProperty(event, 'currentTarget', { value: bubble });
  return event;
}

describe('BubblePlacement', () => {
  beforeEach(() => {
    localStorage.clear();
    Object.defineProperty(window, 'innerHeight', { value: 768, configurable: true });
  });

  it('starts at the default place when the person never moved it', () => {
    const { placement } = setup();
    expect(placement.bubbleBottom()).toBeNull();
    expect(placement.bubbleEdge()).toBe('right');
    expect(placement.panelSide()).toBe('above');
  });

  it('moves up with Alt + ArrowUp, remembers it and is shared with the next chat', () => {
    const { placement } = setup();
    const event = altKey('ArrowUp');
    placement.keydown(event);
    expect(event.defaultPrevented).toBe(true);
    expect(placement.bubbleBottom()).toBe(68 + 48);
    expect(setup().placement.bubbleBottom()).toBe(68 + 48);
  });

  it('goes to the other edge with Alt + ArrowLeft', () => {
    const { placement } = setup();
    placement.keydown(altKey('ArrowLeft'));
    expect(placement.bubbleEdge()).toBe('left');
    expect(setup().placement.bubbleEdge()).toBe('left');
  });

  it('ignores the arrow keys without Alt', () => {
    const { placement } = setup();
    const event = new KeyboardEvent('keydown', { key: 'ArrowUp', cancelable: true });
    placement.keydown(event);
    expect(event.defaultPrevented).toBe(false);
    expect(placement.bubbleBottom()).toBeNull();
  });
});
