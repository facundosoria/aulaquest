import { describe, expect, it, vi } from 'vitest';
import { genSectionWorld } from './world-gen';
import { placeRewardChestArea } from './reward-area-placement';
import type { Section } from './world-types';

describe('reward approach road ownership', () => {
  it('preserves module groups when the shore approach reuses their roads', () => {
    const section: Section = {
      id: 'shared-approach',
      title: '',
      description: '',
      order: 0,
      modules: Array.from({ length: 8 }, (_, i) => ({
        id: `m${i}`,
        title: '',
        description: '',
        order: i,
        iconKey: 'generic_sword',
        attachments: [],
      })),
    };
    const before = genSectionWorld(section, 'course');
    // Placing the chest by the castle makes the approach from the market walk the module roads.
    // The placement is handed in: the test runner cannot mock or spy on a relative module.
    const placeByTheCastle = vi.fn((input: Parameters<typeof placeRewardChestArea>[0]) =>
      placeRewardChestArea({ ...input, marketDoor: before.castle }),
    );
    const after = genSectionWorld(section, 'course', placeByTheCastle);
    expect(placeByTheCastle).toHaveBeenCalledTimes(1);
    expect(after.rewardChestArea!.entry.q).toBeGreaterThan(0);
    const groups = new Map(after.roads.map(t => [`${t.q},${t.r}`, t.group]));
    for (const road of before.roads.filter(t => t.group !== '__start')) {
      expect(groups.get(`${road.q},${road.r}`), `ownership at ${road.q},${road.r}`).toBe(
        road.group,
      );
    }
  });
});
