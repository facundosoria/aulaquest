import { describe, expect, it } from 'vitest';
import {
  LAVA_CURTAIN_DURATION_MS,
  LAVA_CURTAIN_FILES,
  lavaCurtainFrameAt,
  lavaCurtainSourceTime,
} from './lava-curtain';

describe('Lava curtain manifest timing', () => {
  it('retains the 54 source frames and clamps their indices', () => {
    expect(LAVA_CURTAIN_FILES).toHaveLength(54);
    expect(LAVA_CURTAIN_DURATION_MS).toBe(1970);
    expect(lavaCurtainFrameAt(-1)).toBe(0);
    for (let index = 0; index < 54; index++) {
      expect(lavaCurtainFrameAt(index * 62.5)).toBe(index);
    }
    expect(lavaCurtainFrameAt(3375)).toBe(53);
  });
  it('preserves the entrance and finishes the faster exit without a transparent tail', () => {
    expect(lavaCurtainSourceTime(1000)).toBe(1000);
    expect(lavaCurtainSourceTime(1480)).toBe(1480);
    expect(lavaCurtainSourceTime(1725)).toBe(1970);
    expect(lavaCurtainSourceTime(LAVA_CURTAIN_DURATION_MS)).toBe(2460);
  });
  it('selects the current frame after a delayed render instead of replaying a backlog', () => {
    expect(lavaCurtainFrameAt(2000)).toBe(32);
    expect(LAVA_CURTAIN_FILES[lavaCurtainFrameAt(1140)].phase).toBe('cover');
    expect(LAVA_CURTAIN_FILES[lavaCurtainFrameAt(1250)].phase).toBe('hold');
    expect(LAVA_CURTAIN_FILES[lavaCurtainFrameAt(1875)].phase).toBe('clear');
  });
});
