import * as THREE from 'three';
import { describe, expect, it } from 'vitest';

import {
  TOWER_MARK_COLORS,
  TOWER_MARK_MODELS_BY_STATE,
  changedStates,
  createTowerMark,
  fitProp,
  footprintOutline,
  tintTower,
  type TowerMarkModels,
  type TowerMarkState,
} from './tower-state-marks';

const box = (w: number, h: number, d: number): THREE.Mesh =>
  new THREE.Mesh(
    new THREE.BoxGeometry(w, h, d),
    new THREE.MeshStandardMaterial({ color: 0x884422 }),
  );

function modelsFor(state: TowerMarkState): TowerMarkModels {
  const models: TowerMarkModels = {};
  for (const key of TOWER_MARK_MODELS_BY_STATE[state]) {
    // the cross of the kit lies flat on the ground
    models[key] = key === 'cross' ? box(1, 0.1, 1) : box(1, 2, 3);
  }
  return models;
}

const STILL = {
  unit: 1,
  signHeight: 4,
  animate: false,
  reducedMotion: true,
  clearance: 0,
  halo: null,
} as const;

/** The floating symbol is the last child: props go first. */
const signOf = (mark: { group: THREE.Group }): THREE.Group =>
  mark.group.children[mark.group.children.length - 1] as THREE.Group;

describe('changedStates', () => {
  const map = (...entries: [string, TowerMarkState][]): Map<string, TowerMarkState> =>
    new Map(entries);

  it('names a node that had no result or that had another one', () => {
    const before = map(['a', 'passed'], ['b', 'pending']);
    const after = map(['a', 'passed'], ['b', 'failed'], ['c', 'passed']);

    expect(changedStates(before, after)).toEqual(['b', 'c']);
  });

  it('names nothing when the same results are sent again, so they do not play the entrance', () => {
    const same = map(['a', 'passed'], ['b', 'failed']);

    expect(changedStates(same, new Map(same))).toEqual([]);
  });

  it('does not name a node that lost its result', () => {
    expect(changedStates(map(['a', 'passed']), map())).toEqual([]);
  });
});

describe('tower state marks', () => {
  it('fits a model to the requested height and rests it on the ground', () => {
    const fitted = fitProp(box(2, 4, 2), { h: 2 });
    const bounds = new THREE.Box3().setFromObject(fitted);
    expect(bounds.min.y).toBeCloseTo(0);
    expect(bounds.max.y).toBeCloseTo(2);
  });

  it('draws the passed mark with the planted flag and a green check, and no ring', () => {
    const mark = createTowerMark('passed', modelsFor('passed'), STILL);
    expect(mark.state).toBe('passed');
    // flag and the floating symbol: nothing lies flat on the ground around the node
    expect(mark.group.children).toHaveLength(2);
    const part = signOf(mark).children[0] as THREE.Mesh;
    expect((part.material as THREE.MeshStandardMaterial).color.getHex()).toBe(
      TOWER_MARK_COLORS.passed,
    );
    mark.dispose();
  });

  it('draws the failed mark with the fallen flag, the rocks and the cross over the node', () => {
    const mark = createTowerMark('failed', modelsFor('failed'), STILL);
    // the flag, two rocks and the floating cross: nothing of the cross is left on the ground
    expect(mark.group.children).toHaveLength(4);
    // the flag lies on the ground instead of standing
    expect(mark.group.children[0].rotation.z).toBeLessThan(-1);
    mark.dispose();
  });

  it('floats the cross standing and as big as the check, visible from both sides', () => {
    const sizeOf = (mark: { group: THREE.Group }): THREE.Vector3 => {
      const sign = signOf(mark);
      sign.updateMatrixWorld(true);
      return new THREE.Box3().setFromObject(sign, true).getSize(new THREE.Vector3());
    };
    const check = createTowerMark('passed', modelsFor('passed'), STILL);
    const cross = createTowerMark('failed', modelsFor('failed'), STILL);

    const tick = sizeOf(check);
    const x = sizeOf(cross);
    // as tall as the check: the three symbols are the same size on every node
    expect(Math.abs(x.x - tick.y)).toBeLessThan(tick.y * 0.1);
    // it stands up: as tall as it is wide, and thin (the model is flat)
    expect(x.y).toBeCloseTo(x.x, 1);
    expect(x.z).toBeLessThan(x.x / 4);
    // it hangs at the same height as the check
    expect(signOf(cross).position.y).toBe(signOf(check).position.y);
    // drawn on one face in the kit: the copies have both
    signOf(cross).traverse(node => {
      const mesh = node as THREE.Mesh;
      if (mesh.isMesh) expect((mesh.material as THREE.Material).side).toBe(THREE.DoubleSide);
    });
    check.dispose();
    cross.dispose();
  });

  it('draws a red cross of its own, as small as the kit one, when that one is missing', () => {
    const cross = createTowerMark('failed', {}, STILL);
    const check = createTowerMark('passed', modelsFor('passed'), STILL);
    const sizeOf = (mark: { group: THREE.Group }): THREE.Vector3 => {
      signOf(mark).updateMatrixWorld(true);
      return new THREE.Box3().setFromObject(signOf(mark), true).getSize(new THREE.Vector3());
    };

    expect(signOf(cross).children).toHaveLength(2); // two bars
    const bar = signOf(cross).children[0] as THREE.Mesh;
    expect((bar.material as THREE.MeshStandardMaterial).color.getHex()).toBe(
      TOWER_MARK_COLORS.failed,
    );
    // the same size as the cross of the kit: as tall as the check
    expect(Math.abs(sizeOf(cross).x - sizeOf(check).y)).toBeLessThan(sizeOf(check).y * 0.1);
    check.dispose();
    cross.dispose();
  });

  it('draws the pending mark with a yellow flag and an amber hourglass', () => {
    const mark = createTowerMark('pending', modelsFor('pending'), STILL);
    expect(mark.state).toBe('pending');
    // flag and the floating symbol, nothing fallen or broken
    expect(mark.group.children).toHaveLength(2);
    expect(mark.group.children[0].rotation.z).toBe(0);
    const sign = signOf(mark);
    // an hourglass: two cones and two plates
    expect(sign.children).toHaveLength(4);
    // as tall as the check: the three symbols are the same size on every node
    const check = createTowerMark('passed', modelsFor('passed'), STILL);
    const heightOf = (group: THREE.Object3D): number => {
      group.updateMatrixWorld(true);
      return new THREE.Box3().setFromObject(group, true).getSize(new THREE.Vector3()).y;
    };
    expect(Math.abs(heightOf(sign) - heightOf(signOf(check)))).toBeLessThan(
      heightOf(signOf(check)) * 0.1,
    );
    check.dispose();
    const part = sign.children[0] as THREE.Mesh;
    expect((part.material as THREE.MeshStandardMaterial).color.getHex()).toBe(
      TOWER_MARK_COLORS.pending,
    );
    mark.dispose();
  });

  it('tells the three results apart by color, none of them close to the sky blue of the selection', () => {
    const hues = Object.values(TOWER_MARK_COLORS).map(hex => {
      const hsl = { h: 0, s: 0, l: 0 };
      new THREE.Color(hex).getHSL(hsl);
      return hsl.h;
    });
    expect(new Set(hues.map(h => h.toFixed(2))).size).toBe(3);
    // sky blue (0x38bdf8) is around 0.55
    for (const hue of hues) expect(Math.abs(hue - 0.55)).toBeGreaterThan(0.15);
  });

  it('keeps every prop of a tower close to it', () => {
    const mark = createTowerMark('failed', modelsFor('failed'), STILL);
    mark.group.updateMatrixWorld(true);
    for (const prop of mark.group.children.slice(1, 3)) {
      const bounds = new THREE.Box3().setFromObject(prop);
      const reach = Math.max(
        Math.hypot(bounds.min.x, bounds.min.z),
        Math.hypot(bounds.max.x, bounds.max.z),
      );
      expect(reach).toBeLessThanOrEqual(2.2 * 1.45);
    }
    mark.dispose();
  });

  it('still shows the symbol when a model could not be loaded', () => {
    const mark = createTowerMark('failed', {}, STILL);
    expect(mark.group.children).toHaveLength(1);
    mark.dispose();
  });

  it('plays the entrance and ends in the final pose', () => {
    const mark = createTowerMark('passed', modelsFor('passed'), {
      unit: 1,
      signHeight: 4,
      animate: true,
      reducedMotion: false,
      clearance: 0,
      halo: null,
    });
    const flag = mark.group.children[0];
    mark.update(10);
    expect(flag.position.y).toBeGreaterThan(1); // still falling in
    mark.update(10.5);
    mark.update(13);
    expect(flag.position.y).toBe(0);
    mark.dispose();
  });

  it('does not move anything with reduced motion', () => {
    const mark = createTowerMark('passed', modelsFor('passed'), {
      unit: 1,
      signHeight: 4,
      animate: true,
      reducedMotion: true,
      clearance: 0,
      halo: null,
    });
    const sign = signOf(mark);
    mark.update(1);
    mark.update(2);
    expect(sign.rotation.y).toBe(0);
    expect(sign.position.y).toBe(4);
    mark.dispose();
  });

  it('keeps the props of a content node clear of the building', () => {
    const mark = createTowerMark('passed', modelsFor('passed'), { ...STILL, clearance: 3 });
    const flag = mark.group.children[0];
    expect(Math.hypot(flag.position.x, flag.position.z)).toBeGreaterThanOrEqual(3);
    mark.dispose();
  });

  it('follows the silhouette of the base, in the frame of the mark', () => {
    const wall = box(4, 2, 1);
    wall.updateMatrixWorld(true);
    const flat = footprintOutline(wall, { x: 0, z: 0 }, 0, 1, 0.2);
    expect(flat).not.toBeNull();
    const xs = flat!.points.map(p => p.x);
    const zs = flat!.points.map(p => p.z);
    expect(Math.max(...xs) - Math.min(...xs)).toBeGreaterThan(Math.max(...zs) - Math.min(...zs));

    // the same wall seen from a mark rotated a quarter turn lies along the other axis
    const turned = footprintOutline(wall, { x: 0, z: 0 }, Math.PI / 2, 1, 0.2);
    const txs = turned!.points.map(p => p.x);
    const tzs = turned!.points.map(p => p.z);
    expect(Math.max(...tzs) - Math.min(...tzs)).toBeGreaterThan(
      Math.max(...txs) - Math.min(...txs),
    );
  });

  it('keeps the halo outside of the base instead of shrinking it', () => {
    const wide = box(6, 2, 6);
    wide.updateMatrixWorld(true);
    const outline = footprintOutline(wide, { x: 0, z: 0 }, 0, 1, 0.2);
    // the corner of the base is at 3 * sqrt(2); every point of the loop is farther than that edge
    expect(outline!.radius).toBeGreaterThan(Math.hypot(3, 3));
    for (const p of outline!.points)
      expect(Math.max(Math.abs(p.x), Math.abs(p.z))).toBeGreaterThan(3);
  });

  it('follows the roof overhang only when asked to', () => {
    const tower = new THREE.Group();
    const base = box(2, 1, 2);
    base.position.y = 0.5;
    const roof = box(6, 1, 6);
    roof.position.y = 3.5;
    tower.add(base, roof);
    const lower = footprintOutline(tower, { x: 0, z: 0 }, 0, 1, 0.2, 0.35);
    const whole = footprintOutline(tower, { x: 0, z: 0 }, 0, 1, 0.2, 1);
    expect(lower!.radius).toBeLessThan(2);
    expect(whole!.radius).toBeGreaterThan(4);
  });

  it('keeps the passed color away from the sky blue of the selection ring', () => {
    const hsl = { h: 0, s: 0, l: 0 };
    new THREE.Color(TOWER_MARK_COLORS.passed).getHSL(hsl);
    expect(hsl.h).toBeGreaterThan(0.22); // greener than teal
    expect(hsl.h).toBeLessThan(0.38);
  });

  it('has nothing to follow in a model without geometry', () => {
    expect(footprintOutline(new THREE.Group(), { x: 0, z: 0 }, 0, 1, 0.2)).toBeNull();
  });

  it('draws the halo in the color of the result when given a loop', () => {
    const tower = box(2, 4, 2);
    tower.updateMatrixWorld(true);
    const outline = footprintOutline(tower, { x: 0, z: 0 }, 0, 1, 0.2);
    const mark = createTowerMark(
      'failed',
      {},
      { ...STILL, halo: { points: outline!.points, width: 0.2, dash: 0.5, gap: 0.4 } },
    );
    const halo = mark.group.children[0];
    expect(halo.children).toHaveLength(1); // every dash in a single mesh
    const curb = halo.children[0] as THREE.Mesh;
    expect((curb.material as THREE.MeshStandardMaterial).color.getHex()).toBe(
      TOWER_MARK_COLORS.failed,
    );
    mark.dispose();
  });

  it('darkens a tower with its own materials and restores them', () => {
    const shared = new THREE.MeshStandardMaterial({ color: 0xffffff });
    const tower = new THREE.Mesh(new THREE.BoxGeometry(1, 1, 1), shared);
    const other = new THREE.Mesh(new THREE.BoxGeometry(1, 1, 1), shared);

    tintTower(tower, true);
    expect(tower.material.color.getHex()).not.toBe(0xffffff);
    expect(tower.material).not.toBe(shared);
    expect(shared.color.getHex()).toBe(0xffffff);
    expect(other.material).toBe(shared);

    tintTower(tower, false);
    expect(tower.material.color.getHex()).toBe(0xffffff);
  });
});
