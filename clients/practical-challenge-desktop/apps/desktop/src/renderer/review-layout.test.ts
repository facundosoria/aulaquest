import { describe, expect, it } from 'vitest';
import {
  COMMENTS_MAX_WIDTH,
  COMMENTS_MIN_WIDTH,
  EDITOR_MIN_WIDTH,
  SPLITTER_WIDTH,
  TREE_MAX_WIDTH,
  TREE_MIN_WIDTH,
  clampPanelWidths,
  maxCommentsWidth,
  maxTreeWidth,
} from './review-layout';

describe('review panel widths', () => {
  it('keeps the preferred widths when both panels and the editor fit', () => {
    expect(clampPanelWidths(1280, 240, 320)).toEqual({ tree: 240, comments: 320 });
  });

  it('clamps each panel to its own limits', () => {
    expect(clampPanelWidths(1280, 80, 900)).toEqual({
      tree: TREE_MIN_WIDTH,
      comments: COMMENTS_MAX_WIDTH,
    });
  });

  it('takes the slack from the wider panel to keep the editor usable', () => {
    // 420 + 520 + 340 + 12 > 1000: the comments panel gives its own slack first, then the tree.
    expect(clampPanelWidths(1000, 420, 520)).toEqual({ tree: 408, comments: 240 });
  });

  it('never pushes a panel below its minimum', () => {
    const widths = clampPanelWidths(700, 240, 320);
    expect(widths).toEqual({ tree: TREE_MIN_WIDTH, comments: COMMENTS_MIN_WIDTH });
  });

  it('bounds a dragged panel by what the other panels need', () => {
    expect(maxTreeWidth(1280, 320)).toBe(TREE_MAX_WIDTH);
    expect(maxTreeWidth(1000, 320)).toBe(1000 - 2 * SPLITTER_WIDTH - 320 - EDITOR_MIN_WIDTH);
    expect(maxCommentsWidth(1280, 240)).toBe(COMMENTS_MAX_WIDTH);
    expect(maxCommentsWidth(1000, 240)).toBe(1000 - 2 * SPLITTER_WIDTH - 240 - EDITOR_MIN_WIDTH);
    // A narrow window still reports at least the minimum, never a negative maximum.
    expect(maxTreeWidth(400, 520)).toBe(TREE_MIN_WIDTH);
    expect(maxCommentsWidth(400, 420)).toBe(COMMENTS_MIN_WIDTH);
  });
});
