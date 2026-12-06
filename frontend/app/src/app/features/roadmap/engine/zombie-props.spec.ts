import * as THREE from 'three';
import { beforeEach, describe, vi, expect, it } from 'vitest';
import {
  buildDeadTree,
  buildFallenTrunk,
  buildFire,
  buildWreckedCar,
  disposeSmokeTexture,
  seededRand,
} from './zombie-props';

// jsdom has no 2D canvas: the textures are created, just not painted
beforeEach(() => {
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(null);
});

function meshesOf(obj: THREE.Object3D): THREE.Mesh[] {
  const found: THREE.Mesh[] = [];
  obj.traverse(o => {
    if ((o as THREE.Mesh).isMesh) found.push(o as THREE.Mesh);
  });
  return found;
}

function flaggedOf(obj: THREE.Object3D, flag: string): THREE.Object3D[] {
  const found: THREE.Object3D[] = [];
  obj.traverse(o => {
    if (o.userData[flag]) found.push(o);
  });
  return found;
}

describe('seededRand', () => {
  it('repeats the same sequence for the same seed', () => {
    const a = seededRand(42);
    const b = seededRand(42);
    const first = Array.from({ length: 8 }, () => a());
    const second = Array.from({ length: 8 }, () => b());
    expect(second).toEqual(first);
  });

  it('gives different sequences for different seeds', () => {
    expect(seededRand(1)()).not.toBe(seededRand(2)());
  });

  it('stays inside [0, 1)', () => {
    const rand = seededRand(7);
    for (let i = 0; i < 500; i++) {
      const v = rand();
      expect(v).toBeGreaterThanOrEqual(0);
      expect(v).toBeLessThan(1);
    }
  });
});

describe('buildFire', () => {
  it('builds three flames and a spark cloud, without light or smoke by default', () => {
    const fire = buildFire(1, false, false);
    expect(flaggedOf(fire, 'flame')).toHaveLength(3);
    expect(flaggedOf(fire, 'sparks')).toHaveLength(1);
    expect(flaggedOf(fire, 'smoke')).toHaveLength(0);
    const lights: THREE.Object3D[] = [];
    fire.traverse(o => {
      if ((o as THREE.PointLight).isPointLight) lights.push(o);
    });
    expect(lights).toHaveLength(0);
  });

  it('adds a warm point light when asked', () => {
    const fire = buildFire(1, true, false);
    let light: THREE.PointLight | undefined;
    fire.traverse(o => {
      if ((o as THREE.PointLight).isPointLight) light = o as THREE.PointLight;
    });
    expect(light).toBeDefined();
  });

  it('adds smoke that remembers the scale, and spark clouds that scale with the fire', () => {
    const fire = buildFire(2, false, true);
    const [smoke] = flaggedOf(fire, 'smoke');
    const [sparks] = flaggedOf(fire, 'sparks');
    expect(smoke.userData['scale']).toBe(2);
    expect(sparks.userData['scale']).toBe(2);
  });

  it('shares one smoke texture between fires until it is disposed', () => {
    const mapOf = (fire: THREE.Group): THREE.Texture | null => {
      const smoke = flaggedOf(fire, 'smoke')[0] as THREE.Points;
      return (smoke.material as THREE.PointsMaterial).map;
    };
    const first = mapOf(buildFire(1, false, true));
    const second = mapOf(buildFire(1, false, true));
    expect(first).not.toBeNull();
    expect(second).toBe(first);

    disposeSmokeTexture();
    const third = mapOf(buildFire(1, false, true));
    expect(third).not.toBe(first);
    disposeSmokeTexture();
  });
});

describe('buildWreckedCar', () => {
  it('is deterministic for a given seed', () => {
    const a = buildWreckedCar(seededRand(5), false);
    const b = buildWreckedCar(seededRand(5), false);
    expect(meshesOf(a)).toHaveLength(meshesOf(b).length);
    expect(a.rotation.y).toBe(b.rotation.y);
  });

  it('has a shell and loses at most one wheel', () => {
    for (let seed = 0; seed < 20; seed++) {
      const wheels = meshesOf(buildWreckedCar(seededRand(seed), false)).filter(
        m => m.geometry instanceof THREE.CylinderGeometry,
      );
      expect(wheels.length).toBeGreaterThanOrEqual(3);
      expect(wheels.length).toBeLessThanOrEqual(4);
    }
  });

  it('carries a fire only when it is burning', () => {
    expect(flaggedOf(buildWreckedCar(seededRand(1), false), 'flame')).toHaveLength(0);
    const burning = buildWreckedCar(seededRand(1), true);
    expect(flaggedOf(burning, 'flame')).toHaveLength(3);
    expect(flaggedOf(burning, 'smoke')).toHaveLength(1);
  });

  it('lights the fire only when asked to', () => {
    const hasLight = (g: THREE.Group): boolean => {
      let found = false;
      g.traverse(o => {
        if ((o as THREE.PointLight).isPointLight) found = true;
      });
      return found;
    };
    expect(hasLight(buildWreckedCar(seededRand(2), true, false))).toBe(false);
    expect(hasLight(buildWreckedCar(seededRand(2), true, true))).toBe(true);
  });
});

describe('buildDeadTree', () => {
  it('builds a trunk with bare branches', () => {
    const tree = buildDeadTree(seededRand(3));
    // trunk + 4-6 branches (+ a twig on most of them)
    expect(meshesOf(tree).length).toBeGreaterThanOrEqual(5);
  });

  it('leans only a little', () => {
    for (let seed = 0; seed < 20; seed++) {
      expect(Math.abs(buildDeadTree(seededRand(seed)).rotation.z)).toBeLessThanOrEqual(0.09);
    }
  });

  it('is deterministic for a given seed', () => {
    const a = buildDeadTree(seededRand(9));
    const b = buildDeadTree(seededRand(9));
    expect(meshesOf(a)).toHaveLength(meshesOf(b).length);
    expect(a.rotation.y).toBe(b.rotation.y);
  });
});

describe('buildFallenTrunk', () => {
  it('is a log, a splintered end and a snapped branch', () => {
    expect(meshesOf(buildFallenTrunk(seededRand(4)))).toHaveLength(3);
  });

  it('lies on the ground: its parts stay close to y = 0', () => {
    const trunk = buildFallenTrunk(seededRand(4));
    for (const mesh of meshesOf(trunk)) expect(mesh.position.y).toBeLessThan(0.5);
  });
});
