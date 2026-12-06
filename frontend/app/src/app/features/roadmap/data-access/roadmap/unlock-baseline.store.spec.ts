import { describe, expect, it } from 'vitest';

import { takeUnlockSnapshot, type UnlockContext } from '../../domain/unlock-celebration';
import { UnlockBaselineStore } from './unlock-baseline.store';

const UNITS: UnlockContext = { roadmapId: 'rm-1', groupId: 'com-1', unitId: null };
const NODES: UnlockContext = { ...UNITS, unitId: 'u1' };

describe('UnlockBaselineStore', () => {
  it('has no baseline until a screen saves one', () => {
    const store = new UnlockBaselineStore();
    expect(store.read('unit', UNITS)).toBeNull();
  });

  it('keeps one baseline per screen kind and context', () => {
    const store = new UnlockBaselineStore();
    const units = takeUnlockSnapshot(UNITS, [{ id: 'u2', locked: true }]);
    const nodes = takeUnlockSnapshot(NODES, [{ id: 'n1', locked: false }]);
    store.write('unit', units);
    store.write('node', nodes);

    expect(store.read('unit', UNITS)).toBe(units);
    expect(store.read('node', NODES)).toBe(nodes);
    expect(store.read('unit', NODES)).toBeNull();
    expect(store.read('node', UNITS)).toBeNull();
  });

  it('forgets every baseline when asked (signing out)', () => {
    const store = new UnlockBaselineStore();
    store.write('unit', takeUnlockSnapshot(UNITS, [{ id: 'u2', locked: true }]));
    store.clear();
    expect(store.read('unit', UNITS)).toBeNull();
  });
});
