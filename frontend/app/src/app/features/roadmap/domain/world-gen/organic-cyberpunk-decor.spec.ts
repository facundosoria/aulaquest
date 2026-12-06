import { describe, expect, it } from 'vitest';
import { genOrganicSectionWorld } from './organic-world';
import { CYBER } from './cyberpunk-kit';
import { dd } from './hex-math';

describe('cyberpunk roadside lighting', () => {
  it.each([10, 100])('uses separated path-facing lights for %s nodes', count => {
    const layout = genOrganicSectionWorld(
      {
        id: 'cyber',
        title: 'Cyber',
        description: '',
        order: 1,
        biome: 'cyberpunk',
        modules: Array.from({ length: count }, (_, i) => ({
          id: `n-${i}`,
          title: 'Node',
          description: '',
          order: i,
          iconKey: 'generic_sword',
          attachments: [],
        })),
      },
      'course',
    );
    const lampModel = CYBER.decor.find(model => model.endsWith('/streetlight.glb'))!;
    const lamps = layout.decor.filter(d => d.model === lampModel);
    expect(lamps.length).toBeGreaterThan(0);
    expect(lamps.length).toBeLessThanOrEqual(
      Math.min(48, Math.max(2, Math.ceil(layout.roads.length / 8))),
    );
    for (const lamp of lamps) {
      expect(layout.roads.some(road => dd(road, lamp) === 1)).toBe(true);
      expect(lamp.s).toBeLessThanOrEqual(0.85);
      expect(lamps.every(other => other === lamp || dd(lamp, other) >= 6)).toBe(true);
    }
  });
});
