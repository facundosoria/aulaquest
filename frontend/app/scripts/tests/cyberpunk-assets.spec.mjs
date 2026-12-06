// @vitest-environment node
import { existsSync, readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import {
  CYBER,
  cyberFitOf,
} from '../../src/app/features/roadmap/domain/world-gen/cyberpunk-kit.ts';

const buildings = [CYBER.library, CYBER.castle, ...Object.values(CYBER.towers), ...CYBER.homes];
const props = [
  CYBER.flag,
  CYBER.market,
  ...CYBER.robots.ground,
  ...CYBER.robots.flying,
  ...CYBER.platforms,
  ...CYBER.decor,
  ...CYBER.marketProps,
  ...CYBER.isletProps,
];

function rawSizeOf(path) {
  const glb = readFileSync(`src${path}`);
  const jsonLength = glb.readUInt32LE(12);
  const document = JSON.parse(glb.toString('utf8', 20, 20 + jsonLength));
  const positions = document.meshes.flatMap(mesh =>
    mesh.primitives.map(primitive => document.accessors[primitive.attributes.POSITION]),
  );
  return [0, 1, 2].map(
    axis =>
      Math.max(...positions.map(position => position.max[axis])) -
      Math.min(...positions.map(position => position.min[axis])),
  );
}

describe('cyberpunk asset catalog', () => {
  it('ships every referenced GLB and uses actual city buildings for primary structures', () => {
    for (const path of new Set([...buildings, ...props])) {
      const local = `src${path}`;
      expect(existsSync(local), local).toBe(true);
      if (existsSync(local)) expect(readFileSync(local).toString('ascii', 0, 4)).toBe('glTF');
    }
    expect(buildings.every(path => path.includes('/zombie/city/'))).toBe(true);
    expect(buildings.every(path => !path.includes('/platform-'))).toBe(true);
  });

  it('grounds the city GLBs, whose actual mesh bounds start at y=0', () => {
    for (const path of new Set(buildings)) {
      const glb = readFileSync(`src${path}`);
      const jsonLength = glb.readUInt32LE(12);
      const document = JSON.parse(glb.toString('utf8', 20, 20 + jsonLength));
      const meshBounds = document.meshes.flatMap(mesh =>
        mesh.primitives.map(primitive => document.accessors[primitive.attributes.POSITION].min[1]),
      );
      expect(Math.min(...meshBounds), path).toBe(0);
      expect(cyberFitOf(path).lift, path).toBe(0);
      expect(cyberFitOf(path).s, path).toBeGreaterThan(0);
    }
  });

  it('gives towers and homes a tall silhouette without changing their tile footprint', () => {
    const fittedSizeOf = (path, layoutScale) => {
      const [width, height, depth] = rawSizeOf(path);
      const { s, height: vertical = 1 } = cyberFitOf(path);
      return [
        width * s * layoutScale,
        height * s * layoutScale * vertical,
        depth * s * layoutScale,
      ];
    };

    for (const tower of new Set(Object.values(CYBER.towers))) {
      const [width, height, depth] = fittedSizeOf(tower, 1.7);
      expect(width, tower).toBeLessThan(2);
      expect(depth, tower).toBeLessThan(2);
      expect(height, tower).toBeGreaterThan(10);
      expect(cyberFitOf(tower).height, tower).toBe(2.6);
    }
    const [castleWidth, castleHeight, castleDepth] = fittedSizeOf(CYBER.castle, 1.5);
    expect(castleWidth).toBeLessThan(2);
    expect(castleDepth).toBeLessThan(2);
    expect(castleHeight).toBeGreaterThan(14);
    expect(cyberFitOf(CYBER.castle).height).toBe(2.4);

    for (const home of CYBER.homes) {
      const [width, height, depth] = fittedSizeOf(home, 1);
      expect(width, home).toBeCloseTo(1);
      expect(depth, home).toBeCloseTo(1);
      expect(height, home).toBeGreaterThan(5);
      expect(cyberFitOf(home).height, home).toBe(1.45);
    }
    expect(cyberFitOf(CYBER.market).height).toBeUndefined();
  });
});
