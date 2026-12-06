import { describe, expect, it } from 'vitest';
import { fogAnchorsOf, fogNodeOf, fogPuffsOf } from './fog-spots';
import type { WorldLayout } from './world-gen';

/** Only the fields the fog reads: where each tower and chest is drawn and what it waits for. */
function fogLayout(): Pick<WorldLayout, 'modules' | 'attachments'> {
  return {
    modules: [
      { moduleId: 't1', q: 1, r: 0, ox: 0, oz: 0 },
      { moduleId: 't2', q: 2, r: 0, ox: 0, oz: 0 },
    ],
    attachments: [
      { attachmentId: 'own', moduleId: 't1', q: 1, r: 1, ox: 0, oz: 0, prerequisites: ['p'] },
      { attachmentId: 'follow', moduleId: 't1', q: 1, r: 2, ox: 0, oz: 0 },
      {
        attachmentId: 'reached',
        moduleId: 't2',
        q: 2,
        r: 1,
        ox: 0,
        oz: 0,
        prerequisites: ['done'],
      },
    ],
  } as unknown as Pick<WorldLayout, 'modules' | 'attachments'>;
}

describe('fogNodeOf', () => {
  it('follows each chest independently of its tower', () => {
    expect(fogNodeOf({ id: 'chest', prerequisites: ['a'] }, 'tower')).toBe('chest');
    expect(fogNodeOf({ id: 'chest', prerequisites: [] }, 'tower')).toBe('chest');
    expect(fogNodeOf({ id: 'chest' }, 'tower')).toBe('chest');
  });
});

describe('fogAnchorsOf', () => {
  it('draws dense fog over a blocked tower and lighter fog over its chests', () => {
    const anchors = fogAnchorsOf(
      fogLayout(),
      id => id === 't2' || id === 'done' || id === 'reached',
    );

    expect(anchors.map(a => [a.nodeId, a.placementId, a.dense])).toEqual([
      ['t1', 't1', true],
      ['own', 'own', false],
      ['follow', 'follow', false],
    ]);
  });

  it('reveals the chest whose own prerequisite is met while its tower stays fogged', () => {
    const anchors = fogAnchorsOf(
      fogLayout(),
      id => id === 't2' || id === 'done' || id === 'own' || id === 'reached',
    );

    expect(anchors.map(a => [a.nodeId, a.placementId])).toEqual([
      ['t1', 't1'],
      ['follow', 'follow'],
    ]);
  });

  it('never fogs the start stretches nor the unit-content stretch', () => {
    const layout = {
      modules: [{ moduleId: '__content_u1', q: 0, r: 0, ox: 0, oz: 0 }],
      attachments: [],
    } as unknown as Pick<WorldLayout, 'modules' | 'attachments'>;

    expect(fogAnchorsOf(layout, () => false)).toEqual([]);
  });

  it('keeps an entry chest visible while the tower waiting for it stays fogged', () => {
    const anchors = fogAnchorsOf(fogLayout(), id => id === 'follow');
    expect(anchors.some(anchor => anchor.placementId === 'follow')).toBe(false);
    expect(anchors.some(anchor => anchor.placementId === 't1')).toBe(true);
  });
});

describe('fogPuffsOf', () => {
  const spot = {
    x: 10,
    z: -4,
    dense: true,
    count: 4,
    seed: 2,
    spread: 5.5,
    baseY: 1.8,
    heightStep: 0.4,
    scale: 3.2,
    scaleStep: 0.4,
  };

  it('gathers the puffs around the spot, never at its centre', () => {
    const puffs = fogPuffsOf(spot);

    expect(puffs).toHaveLength(4);
    for (const puff of puffs) {
      expect(Math.hypot(puff.bx - spot.x, puff.bz - spot.z)).toBeGreaterThan(0);
    }
  });

  it('keeps the same recipe when the map scales it', () => {
    // The hex world and the archipelago call this with their own scale: same shape, same drift.
    const [first, second] = fogPuffsOf(spot);
    const [scaledFirst] = fogPuffsOf({ ...spot, x: 0, z: 0, spread: spot.spread * 2 });

    expect(first.phase).toBe(2);
    expect(second.phase).toBeCloseTo(0.85 + 2);
    expect(first.rotSpeed).toBeCloseTo(0.015);
    expect(scaledFirst.opacity).toBe(first.opacity);
    expect(scaledFirst.scale).toBe(first.scale);
  });

  it('makes dense fog darker than the light fog of a chest', () => {
    const [dense] = fogPuffsOf(spot);
    const [light] = fogPuffsOf({ ...spot, dense: false });

    expect(dense.opacity).toBeGreaterThan(light.opacity);
  });
});
