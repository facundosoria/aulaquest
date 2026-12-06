import { describe, expect, it } from 'vitest';

import { G, getRoadModelAndRot } from './auto-tiler';

// Base exits independently checked against shipped vertex buffers by scripts/tests/road-assets.spec.mjs.
const modelExits: Record<string, number[]> = {
  A: [0, 3],
  B: [1, 3],
  C: [2, 3],
  D: [1, 3, 5],
  E: [0, 1, 3],
  F: [0, 3, 5],
  G: [2, 3, 4],
  H: [0, 2, 3, 4],
  I: [1, 2, 4, 5],
  J: [0, 3, 4, 5],
  K: [1, 2, 3, 4, 5],
  L: [0, 1, 2, 3, 4, 5],
  M: [3],
};

describe('road auto-tiling', () => {
  for (let mask = 1; mask < 64; mask++) {
    const connections = Array.from({ length: 6 }, (_, edge) => edge).filter(
      edge => mask & (1 << edge),
    );

    it(`matches every exit for connections ${connections.join(',')}`, () => {
      const tile = getRoadModelAndRot([...connections].reverse());
      const model = Object.keys(modelExits).find(
        letter => tile.model === `${G}/tiles/roads/hex_road_${letter}.gltf`,
      );
      expect(model).toBeDefined();
      const rotation = Math.round(tile.rotY / (Math.PI / 3));
      const exits = modelExits[model!].map(edge => (edge + rotation) % 6).sort((a, b) => a - b);
      expect(exits).toEqual(connections);
    });
  }
});
