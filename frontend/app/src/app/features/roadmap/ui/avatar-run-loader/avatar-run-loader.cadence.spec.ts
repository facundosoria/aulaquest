import { describe, expect, it } from 'vitest';

import {
  BASE_CADENCE,
  CHEVRON_COUNT,
  MAX_CADENCE,
  boost,
  chevronsOf,
  decay,
  paceOf,
  sideOfKey,
} from './avatar-run-loader.cadence';

describe('avatar run loader cadence', () => {
  it('maps A/D and the arrows to the two sides', () => {
    expect(sideOfKey('a')).toBe('left');
    expect(sideOfKey('d')).toBe('right');
    expect(sideOfKey('arrowleft')).toBe('left');
    expect(sideOfKey('arrowright')).toBe('right');
    expect(sideOfKey('w')).toBeNull();
    expect(sideOfKey('enter')).toBeNull();
  });

  it('grows the pace only when the side alternates', () => {
    const first = boost(BASE_CADENCE, 'left', null);
    expect(first?.cadence).toBeCloseTo(BASE_CADENCE + 0.11);
    expect(first?.lastSide).toBe('left');

    expect(boost(first!.cadence, 'left', 'left')).toBeNull();

    const second = boost(first!.cadence, 'right', 'left');
    expect(second!.cadence).toBeGreaterThan(first!.cadence);
    expect(second!.lastSide).toBe('right');
  });

  it('never passes flat out', () => {
    expect(boost(MAX_CADENCE, 'right', 'left')?.cadence).toBe(MAX_CADENCE);
  });

  it('decays to the idle pace and no further', () => {
    expect(decay(MAX_CADENCE, 1)).toBeCloseTo(MAX_CADENCE - 0.4);
    expect(decay(BASE_CADENCE, 5)).toBe(BASE_CADENCE);
    expect(decay(0.5, 0)).toBe(0.5);
    expect(decay(0.5, -3)).toBe(0.5);
  });

  it('normalises the pace for the scene and counts the filled steps', () => {
    expect(paceOf(BASE_CADENCE)).toBe(0);
    expect(paceOf(MAX_CADENCE)).toBe(1);
    expect(paceOf(MAX_CADENCE + 1)).toBe(1);
    expect(chevronsOf(BASE_CADENCE)).toBe(0);
    expect(chevronsOf(MAX_CADENCE)).toBe(CHEVRON_COUNT);
    expect(chevronsOf(0.4)).toBe(1);
  });
});
