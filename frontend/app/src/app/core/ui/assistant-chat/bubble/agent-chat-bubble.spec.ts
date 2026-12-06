import { afterEach, describe, expect, it, vi } from 'vitest';

import {
  BUBBLE_MARGIN,
  BUBBLE_SIZE,
  DRAG_THRESHOLD,
  clampBottom,
  clearBubbleHidden,
  hideTargetCenter,
  isBubbleHidden,
  isOverHideTarget,
  loadBubbleBottom,
  loadBubbleEdge,
  PANEL_MIN_HEIGHT,
  panelSide,
  passedDragThreshold,
  rootScale,
  saveBubbleBottom,
  saveBubbleEdge,
  snapEdge,
  saveBubbleHidden,
} from './agent-chat-bubble';

interface MemoryStorage extends Pick<Storage, 'getItem' | 'setItem' | 'removeItem'> {
  data: Map<string, string>;
}

const memory = (initial: Record<string, string> = {}): MemoryStorage => {
  const data = new Map(Object.entries(initial));
  return {
    getItem: (key: string): string | null => data.get(key) ?? null,
    setItem: (key: string, value: string): void => void data.set(key, value),
    removeItem: (key: string): void => void data.delete(key),
    data,
  };
};

const broken: Pick<Storage, 'getItem' | 'setItem' | 'removeItem'> = {
  getItem: (): string | null => {
    throw new Error('blocked');
  },
  setItem: (): void => {
    throw new Error('blocked');
  },
  removeItem: (): void => {
    throw new Error('blocked');
  },
};

describe('clampBottom', () => {
  it('keeps a position that fits', () => {
    expect(clampBottom(300, 900, BUBBLE_SIZE)).toBe(300);
  });

  it('never goes under the bottom margin', () => {
    expect(clampBottom(-40, 900, BUBBLE_SIZE)).toBe(BUBBLE_MARGIN);
  });

  it('keeps the whole bubble under the top edge', () => {
    expect(clampBottom(5000, 900, BUBBLE_SIZE)).toBe(900 - BUBBLE_SIZE - BUBBLE_MARGIN);
  });

  it('still returns a valid value in a tiny viewport', () => {
    expect(clampBottom(100, 40, BUBBLE_SIZE)).toBe(BUBBLE_MARGIN);
  });
});

describe('snapEdge', () => {
  it('snaps to the nearest side of the screen', () => {
    expect(snapEdge(100, 1000)).toBe('left');
    expect(snapEdge(900, 1000)).toBe('right');
  });

  it('breaks the tie toward the right, where the bubble lives by default', () => {
    expect(snapEdge(500, 1000)).toBe('right');
  });
});

describe('panelSide', () => {
  it('opens above whenever there is room above', () => {
    expect(panelSide(PANEL_MIN_HEIGHT, 900)).toBe('above');
    expect(panelSide(800, 0)).toBe('above');
  });

  it('opens below when the bubble is too high for the panel above it', () => {
    expect(panelSide(PANEL_MIN_HEIGHT - 1, PANEL_MIN_HEIGHT)).toBe('below');
    expect(panelSide(40, 700)).toBe('below');
  });

  it('opens beside the bubble when neither side has room, so it never overlaps', () => {
    expect(panelSide(PANEL_MIN_HEIGHT - 1, PANEL_MIN_HEIGHT - 1)).toBe('beside');
    expect(panelSide(-20, 100)).toBe('beside');
  });
});

describe('passedDragThreshold', () => {
  it('ignores a shaky click', () => {
    expect(passedDragThreshold({ x: 10, y: 10 }, { x: 12, y: 13 })).toBe(false);
  });

  it('counts real movement in any direction as a drag', () => {
    expect(passedDragThreshold({ x: 10, y: 10 }, { x: 10 + DRAG_THRESHOLD, y: 10 })).toBe(true);
    expect(passedDragThreshold({ x: 10, y: 10 }, { x: 10, y: 10 - DRAG_THRESHOLD })).toBe(true);
  });
});

describe('hide target', () => {
  const target = hideTargetCenter(1000, 800, 1);

  it('sits at the bottom center', () => {
    expect(target.x).toBe(500);
    expect(target.y).toBeGreaterThan(700);
    expect(target.y).toBeLessThan(800);
  });

  it('is reached when the bubble touches it, not before', () => {
    expect(isOverHideTarget({ x: 500, y: target.y }, target, 1)).toBe(true);
    expect(isOverHideTarget({ x: 500 + 40, y: target.y - 40 }, target, 1)).toBe(true);
    expect(isOverHideTarget({ x: 500 + 200, y: target.y }, target, 1)).toBe(false);
    expect(isOverHideTarget({ x: 950, y: 400 }, target, 1)).toBe(false);
  });
});

describe('stored placement', () => {
  it('remembers where the bubble was dropped', () => {
    const store = memory();

    expect(loadBubbleBottom(store)).toBeNull();
    saveBubbleBottom(312.6, store);
    expect(loadBubbleBottom(store)).toBe(313);
  });

  it('remembers the edge, and the right one is the default', () => {
    const store = memory();

    expect(loadBubbleEdge(store)).toBe('right');
    saveBubbleEdge('left', store);
    expect(loadBubbleEdge(store)).toBe('left');
    saveBubbleEdge('right', store);
    expect(loadBubbleEdge(store)).toBe('right');
  });

  it('falls back to the right edge for an unknown saved value', () => {
    expect(loadBubbleEdge(memory({ 'agent-chat-bubble-edge': 'top' }))).toBe('right');
  });

  it('ignores a corrupt saved value', () => {
    expect(loadBubbleBottom(memory({ 'agent-chat-bubble-bottom': 'abc' }))).toBeNull();
  });

  it('remembers that the bubble was hidden for the session', () => {
    const store = memory();

    expect(isBubbleHidden(store)).toBe(false);
    saveBubbleHidden(store);
    expect(isBubbleHidden(store)).toBe(true);
  });

  it('brings the bubble back', () => {
    const store = memory();
    saveBubbleHidden(store);

    clearBubbleHidden(store);

    expect(isBubbleHidden(store)).toBe(false);
  });

  it('survives storage being blocked', () => {
    expect(loadBubbleBottom(broken)).toBeNull();
    expect(loadBubbleEdge(broken)).toBe('right');
    expect(() => saveBubbleEdge('left', broken)).not.toThrow();
    expect(() => saveBubbleBottom(100, broken)).not.toThrow();
    expect(isBubbleHidden(broken)).toBe(false);
    expect(() => saveBubbleHidden(broken)).not.toThrow();
    expect(() => clearBubbleHidden(broken)).not.toThrow();
  });

  afterEach(() => vi.restoreAllMocks());

  it('survives the browser refusing to hand over the storage at all', () => {
    // Blocked cookies make the `localStorage` / `sessionStorage` getters themselves throw.
    const blocked = (): never => {
      throw new DOMException('denied', 'SecurityError');
    };
    vi.spyOn(window, 'localStorage', 'get').mockImplementation(blocked);
    vi.spyOn(window, 'sessionStorage', 'get').mockImplementation(blocked);

    expect(loadBubbleBottom()).toBeNull();
    expect(loadBubbleEdge()).toBe('right');
    expect(() => saveBubbleEdge('left')).not.toThrow();
    expect(() => saveBubbleBottom(100)).not.toThrow();
    expect(isBubbleHidden()).toBe(false);
    expect(() => saveBubbleHidden()).not.toThrow();
    expect(() => clearBubbleHidden()).not.toThrow();
  });
});

describe('geometry that follows the root font size', () => {
  it('grows the bubble and the hide target with a larger scale', () => {
    expect(clampBottom(5000, 900, BUBBLE_SIZE * 2)).toBe(900 - BUBBLE_SIZE * 2 - BUBBLE_MARGIN);
    expect(hideTargetCenter(1000, 800, 2).y).toBeLessThan(hideTargetCenter(1000, 800, 1).y);

    const target = hideTargetCenter(1000, 800, 2);
    const apart = { x: target.x + 90, y: target.y };
    expect(isOverHideTarget(apart, target, 1)).toBe(false);
    expect(isOverHideTarget(apart, target, 2)).toBe(true);
  });

  describe('rootScale', () => {
    const withFontSize = (fontSize: string): ReturnType<typeof vi.spyOn> =>
      vi.spyOn(window, 'getComputedStyle').mockReturnValue({ fontSize } as CSSStyleDeclaration);

    afterEach(() => vi.restoreAllMocks());

    it('is the root font size over the default 16 px', () => {
      withFontSize('24px');

      expect(rootScale()).toBe(1.5);
    });

    it('falls back to 1 when the size is missing or not a length', () => {
      withFontSize('');
      expect(rootScale()).toBe(1);

      withFontSize('large');
      expect(rootScale()).toBe(1);
    });
  });
});
