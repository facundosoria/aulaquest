// @vitest-environment node
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { getRoadModelAndRot } from '../../src/app/features/roadmap/domain/world-gen/auto-tiler.ts';

const exitCache = new Map();

/** Read the shipped mesh, independently of the auto-tiler's connector tables. */
function meshExits(model) {
  if (exitCache.has(model)) return exitCache.get(model);
  const file = resolve(`src${model}`);
  const gltf = JSON.parse(readFileSync(file, 'utf8'));
  const buffers = gltf.buffers.map(buffer =>
    buffer.uri.startsWith('data:')
      ? Buffer.from(buffer.uri.split(',')[1], 'base64')
      : readFileSync(resolve(dirname(file), buffer.uri)),
  );
  const vectors = (index, size) => {
    const accessor = gltf.accessors[index];
    const view = gltf.bufferViews[accessor.bufferView];
    expect(accessor.componentType).toBe(5126);
    return Array.from({ length: accessor.count }, (_, vertex) =>
      Array.from({ length: size }, (_, component) =>
        buffers[view.buffer].readFloatLE(
          (view.byteOffset ?? 0) +
            (accessor.byteOffset ?? 0) +
            vertex * (view.byteStride ?? size * 4) +
            component * 4,
        ),
      ),
    );
  };
  const { POSITION, NORMAL, TEXCOORD_0 } = gltf.meshes[0].primitives[0].attributes;
  const positions = vectors(POSITION, 3);
  const normals = vectors(NORMAL, 3);
  const uv = vectors(TEXCOORD_0, 2);
  const top = positions.filter((_, i) => normals[i][1] > 0.9);
  // KayKit's atlas places the pale road surface at U~0.45 and terrain at U~0.08.
  const road = positions.filter((_, i) => normals[i][1] > 0.9 && uv[i][0] > 0.4);
  expect(road.length).toBeGreaterThan(0);
  const exits = [];
  for (let edge = 0; edge < 6; edge++) {
    const angle = (edge * Math.PI) / 3;
    const projection = point => point[0] * Math.cos(angle) - point[2] * Math.sin(angle);
    const boundary = Math.max(...top.map(projection));
    const roadBoundary = Math.max(...road.map(projection));
    if (Math.abs(boundary - roadBoundary) < 0.01) exits.push(edge);
  }
  exitCache.set(model, exits);
  return exits;
}

describe('shipped road mesh exits', () => {
  for (let mask = 1; mask < 64; mask++) {
    const connections = Array.from({ length: 6 }, (_, edge) => edge).filter(
      edge => mask & (1 << edge),
    );
    it(`aligns the actual glTF road surface with edges ${connections.join(',')}`, () => {
      const tile = getRoadModelAndRot(connections);
      const rotation = Math.round(tile.rotY / (Math.PI / 3));
      const exits = meshExits(tile.model)
        .map(edge => (edge + rotation) % 6)
        .sort((a, b) => a - b);
      expect(exits).toEqual(connections);
    });
  }
});
