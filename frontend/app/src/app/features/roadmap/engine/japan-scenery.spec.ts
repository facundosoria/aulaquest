import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';
import { buildJapanScenery } from './japan-scenery';
import { genSectionWorld } from '../domain/world-gen/world-gen';

describe('Japanese landscape geometry', () => {
  it('keeps Fuji and the coast without detached settlements when the playable map owns its village', () => {
    const scenery = buildJapanScenery(
      0,
      0,
      20,
      [{ x: 0, z: 0 }],
      2,
      [{ x: 0, z: 0, radius: 5 }],
      true,
    );
    expect(scenery.group.getObjectByName('mount-fuji')).toBeDefined();
    expect(scenery.group.getObjectByName('coastal-terrain')).toBeDefined();
    expect(scenery.group.getObjectByName('coastal-villages')).toBeUndefined();
    expect(scenery.group.getObjectByName('shrine-islets')).toBeUndefined();
    scenery.dispose();
  });
  it('keeps small islets near every stretch of a long translated coast', () => {
    const cx = 340;
    const cz = -210;
    const tiles = Array.from({ length: 101 }, (_, i) => ({ x: cx + i * 2 - 100, z: cz }));
    const land = tiles.map(p => ({ ...p, radius: 1.6 }));
    const scenery = buildJapanScenery(cx, cz, 100, tiles, 2, land);
    const foam = scenery.group.getObjectByName('shoreline-foam') as THREE.InstancedMesh;
    const matrix = new THREE.Matrix4();
    const anchors: THREE.Vector3[] = [];
    for (let i = 0; i < foam.count; i += 3) {
      foam.getMatrixAt(i, matrix);
      const p = new THREE.Vector3().setFromMatrixPosition(matrix);
      anchors.push(p);
      const distance = Math.min(
        ...land.map(t => Math.hypot(p.x + cx - t.x, p.z + cz - t.z) - t.radius),
      );
      expect(distance).toBeGreaterThan(6);
      expect(distance).toBeLessThan(25);
    }
    for (const x of [-80, 0, 80]) {
      expect(Math.min(...anchors.map(p => Math.hypot(p.x - x, p.z)))).toBeLessThan(35);
    }
    scenery.dispose();
  });
  it('releases completed meshes when incompatible geometry makes a later merge fail', () => {
    const originalClone = THREE.BufferGeometry.prototype.clone;
    const originalAdd = THREE.Group.prototype.add;
    const completed: THREE.BufferGeometry[] = [];
    const released = vi.fn();
    let corruptNext = false;
    const add = vi.spyOn(THREE.Group.prototype, 'add').mockImplementation(function (
      this: THREE.Group,
      ...objects: THREE.Object3D[]
    ) {
      for (const object of objects) {
        if (object instanceof THREE.Mesh && object.name === 'sailing-boat-0') {
          const geometry = object.geometry as THREE.BufferGeometry;
          completed.push(geometry);
          geometry.addEventListener('dispose', released);
          corruptNext = true;
        }
      }
      return originalAdd.apply(this, objects);
    });
    const clone = vi.spyOn(THREE.BufferGeometry.prototype, 'clone').mockImplementation(function (
      this: THREE.BufferGeometry,
    ) {
      const geometry = originalClone.call(this);
      if (corruptNext) {
        corruptNext = false;
        geometry.setAttribute(
          'incompatible',
          new THREE.BufferAttribute(
            new Float32Array((geometry.getAttribute('position') as THREE.BufferAttribute).count),
            1,
          ),
        );
      }
      return geometry;
    });
    const error = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    try {
      expect(() => buildJapanScenery(0, 0, 20)).toThrow('Could not merge Japan scenery geometry');
      expect(completed).toHaveLength(1);
      expect(released).toHaveBeenCalledTimes(1);
      expect(error).toHaveBeenCalled();
    } finally {
      add.mockRestore();
      clone.mockRestore();
      error.mockRestore();
    }
  });
  it('freezes both ships and water when hidden, and releases instance buffers only once', () => {
    const scenery = buildJapanScenery(0, 0, 20);
    const boat = scenery.group.getObjectByName('sailing-boat-0')!;
    const foam = scenery.group.getObjectByName('shoreline-foam') as THREE.InstancedMesh;
    const releaseInstances = vi.fn();
    foam.addEventListener('dispose', releaseInstances);
    const position = boat.position.clone();
    const matrices = Array.from(foam.instanceMatrix.array);
    scenery.group.visible = false;
    scenery.update(5);
    expect(boat.position.equals(position)).toBe(true);
    expect(Array.from(foam.instanceMatrix.array)).toEqual(matrices);
    scenery.group.visible = true;
    scenery.update(5, true);
    expect(Array.from(foam.instanceMatrix.array)).toEqual(matrices);
    scenery.dispose();
    scenery.dispose();
    scenery.update(5);
    expect(releaseInstances).toHaveBeenCalledTimes(1);
    expect(boat.position.equals(position)).toBe(true);
  });
  it('clears every real generated land hex on both boats, including offset island layouts', () => {
    for (const seed of ['japan-scenery-review', 'japan-navigation-two', 'japan-navigation-large']) {
      const layout = genSectionWorld(
        {
          id: seed,
          title: 'Japan',
          description: '',
          order: 1,
          biome: 'japan',
          modules: Array.from({ length: seed.endsWith('large') ? 4 : 1 }, (_, index) => ({
            id: `node-${index}`,
            title: 'Node',
            description: '',
            order: index + 1,
            attachments: [],
            iconKey: 'generic_sword' as const,
            challenge: 'theoretical' as const,
          })),
        },
        seed,
      );
      const toPoint = (tile: { q: number; r: number }): { x: number; z: number } => ({
        x: 2 * (tile.q + tile.r / 2),
        z: Math.sqrt(3) * tile.r,
      });
      const points = layout.tiles.map(toPoint);
      const cx = points.reduce((sum, p) => sum + p.x, 0) / points.length;
      const cz = points.reduce((sum, p) => sum + p.z, 0) / points.length;
      const radius = Math.max(...points.map(p => Math.hypot(p.x - cx, p.z - cz)));
      const land = [...layout.tiles, ...layout.roads, ...layout.islets].map(tile => ({
        ...toPoint(tile),
        radius: 1.6,
      }));
      const scenery = buildJapanScenery(cx, cz, radius, points, 2, land);
      let minimumClearance = Infinity;
      for (let frame = 0; frame < 1600; frame++) {
        scenery.update(0.5);
        for (let boat = 0; boat < 2; boat++) {
          const position = scenery.group.getObjectByName(`sailing-boat-${boat}`)!.position;
          for (const island of land) {
            minimumClearance = Math.min(
              minimumClearance,
              Math.hypot(position.x + cx - island.x, position.z + cz - island.z) - island.radius,
            );
          }
        }
      }
      expect(minimumClearance, `Hull clearance on ${seed}`).toBeGreaterThan(1.5);
      scenery.dispose();
    }
  });
  it('keeps both boats off detached hex islands during complete sailing loops', () => {
    const land = [
      { x: -27, z: 0, radius: 2.5 },
      { x: 0, z: 28, radius: 3.5 },
      { x: 26, z: 7, radius: 2.5 },
    ];
    const scenery = buildJapanScenery(0, 0, 20, [], 2, land);
    for (let i = 0; i < 2400; i++) {
      scenery.update(0.25);
      for (let boat = 0; boat < 2; boat++) {
        const position = scenery.group.getObjectByName(`sailing-boat-${boat}`)!.position;
        for (const island of land) {
          expect(Math.hypot(position.x - island.x, position.z - island.z)).toBeGreaterThan(
            island.radius + 1.5,
          );
        }
      }
    }
    scenery.dispose();
  });
  it('sails boats continuously outside the playable island and freezes with reduced motion', () => {
    const scenery = buildJapanScenery(17, -9, 20);
    const boat = scenery.group.getObjectByName('sailing-boat-0')!;
    expect(boat).toBeDefined();
    const start = boat.position.clone();
    scenery.update(1);
    expect(boat.position.distanceTo(start)).toBeGreaterThan(0.3);
    for (let i = 0; i < 900; i++) {
      scenery.update(0.1);
      expect(Math.hypot(boat.position.x, boat.position.z)).toBeGreaterThan(25);
    }
    const paused = boat.position.clone();
    scenery.update(2, true);
    expect(boat.position.equals(paused)).toBe(true);
    scenery.dispose();
  });

  it('expands and fades shoreline foam instead of rendering a static torus', () => {
    const scenery = buildJapanScenery(0, 0, 20);
    const foam = scenery.group.getObjectByName('shoreline-foam') as THREE.InstancedMesh;
    expect(foam).toBeDefined();
    const before = new THREE.Matrix4();
    foam.getMatrixAt(1, before);
    const opacity = foam.geometry.getAttribute('rippleOpacity');
    const alpha = opacity.getX(1);
    scenery.update(0.5);
    const after = new THREE.Matrix4();
    foam.getMatrixAt(1, after);
    expect(after.equals(before)).toBe(false);
    expect(opacity.getX(1)).not.toBeCloseTo(alpha, 4);
    expect((foam.material as THREE.ShaderMaterial).depthWrite).toBe(false);
    scenery.dispose();
  });
  it('keeps the mountain and mainland outside even a large playable island', () => {
    const scenery = buildJapanScenery(40, -30, 80);
    scenery.group.updateMatrixWorld(true);
    const fuji = scenery.group.getObjectByName('mount-fuji') as THREE.Mesh;
    const bounds = new THREE.Box3().setFromObject(fuji);
    expect(bounds.min.x).toBeGreaterThan(40 + 80 + 10);
    expect(bounds.max.y).toBeGreaterThan(20);
    expect(bounds.max.y).toBeLessThan(23);
    scenery.dispose();
  });

  it('adds rock skirts only to exposed hex edges, including nonstandard tile sizes', () => {
    const single = buildJapanScenery(0, 0, 4, [{ x: 0, z: 0 }], 3);
    const pair = buildJapanScenery(
      0,
      0,
      4,
      [
        { x: 0, z: 0 },
        { x: 3, z: 0 },
      ],
      3,
    );
    const count = (group: THREE.Group): number =>
      (group.getObjectByName('island-rock-skirt') as THREE.Mesh).geometry.getAttribute('position')
        .count;
    // Two adjacent hexes have ten exposed edges, rather than twelve.
    expect(count(pair.group) / count(single.group)).toBeCloseTo(10 / 6);
    single.dispose();
    pair.dispose();
  });

  it('batches static scenery and animation into at most eleven draw calls and 65000 triangles', () => {
    const scenery = buildJapanScenery(0, 0, 20, [{ x: 0, z: 0 }]);
    let meshes = 0;
    let triangles = 0;
    scenery.group.traverse(object => {
      if (!(object instanceof THREE.Mesh)) return;
      const mesh = object as THREE.Mesh<THREE.BufferGeometry>;
      meshes++;
      const instances = object instanceof THREE.InstancedMesh ? object.count : 1;
      const vertices = mesh.geometry.index?.count ?? mesh.geometry.getAttribute('position').count;
      triangles += (vertices / 3) * instances;
      const positions = mesh.geometry.getAttribute('position');
      for (let i = 0; i < positions.count; i++) {
        expect(Number.isFinite(positions.getX(i))).toBe(true);
        expect(Number.isFinite(positions.getY(i))).toBe(true);
        expect(Number.isFinite(positions.getZ(i))).toBe(true);
      }
    });
    expect(meshes).toBeLessThanOrEqual(11);
    expect(triangles).toBeLessThan(65_000);
    scenery.dispose();
  });
});
