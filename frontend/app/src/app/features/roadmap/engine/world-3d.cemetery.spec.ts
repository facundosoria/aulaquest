import { TestBed } from '@angular/core/testing';
import * as THREE from 'three';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { BIOME_BUILDINGS } from '../domain/world-gen/world-gen';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import { World3dService } from './world-3d.service';

interface Internals {
  fitCemetery(g: THREE.Group, model: string): void;
  addParts(g: THREE.Group, parts: string[]): Promise<void>;
}

/** A model as the asset cache returns it: a group with a box standing on the ground. */
function box(w: number, h: number, d: number): THREE.Group {
  const mesh = new THREE.Mesh(new THREE.BoxGeometry(w, h, d));
  mesh.position.y = h / 2;
  return new THREE.Group().add(mesh);
}

// Sizes of the kit models, as measured from the .glb files (width, height, depth).
const KIT_SIZE: Record<string, [number, number, number]> = {
  crypt_small: [1.35, 1.0, 1.4],
  crypt_small_roof: [1.5, 0.74, 1.44],
  crypt_a: [0.62, 0.52, 1.12],
  crypt_b: [0.62, 0.52, 1.12],
  altar_stone: [1.04, 0.49, 0.65],
};
const sizeOf = (model: string): [number, number, number] =>
  KIT_SIZE[model.split('/').at(-1)!.replace('.glb', '')];

// HU-52 (T-52.3): the graveyard kit buildings are scaled to fit a tile like the medieval ones.
describe('World3dService cemetery buildings', () => {
  const kit = BIOME_BUILDINGS.cemetery!;
  let internals: Internals;

  beforeEach(() => {
    const assets = { load: vi.fn((model: string) => Promise.resolve(box(...sizeOf(model)))) };
    TestBed.configureTestingModule({
      providers: [
        World3dService,
        { provide: AssetCacheService, useValue: assets },
        { provide: AvatarModularService, useValue: {} },
      ],
    });
    internals = TestBed.inject(World3dService) as unknown as Internals;
  });

  it('seats the roof on top of the crypt walls, measured from the model', async () => {
    const [, wallHeight] = sizeOf(kit.tower!.model);
    const [, roofHeight] = sizeOf(kit.tower!.parts![0]);
    const crypt = box(...sizeOf(kit.tower!.model));

    await internals.addParts(crypt, kit.tower!.parts!);

    const roof = crypt.children.at(-1)!;
    expect(roof.position.y).toBeCloseTo(wallHeight);
    // Walls plus roof read as one building
    expect(new THREE.Box3().setFromObject(crypt).max.y).toBeCloseTo(wallHeight + roofHeight);
  });

  it('fits every cemetery node building in the footprint of a medieval one', async () => {
    // A medieval tower is 1.0 x 1.15 on a 2-unit tile and a house 0.8 x 0.85: stay in that range
    for (const model of [kit.tower!.model, ...kit.annexes!]) {
      const g = box(...sizeOf(model));
      if (model === kit.tower!.model) await internals.addParts(g, kit.tower!.parts!);
      internals.fitCemetery(g, model);
      const size = new THREE.Box3().setFromObject(g).getSize(new THREE.Vector3());
      expect(Math.max(size.x, size.z)).toBeLessThanOrEqual(1.4);
      expect(Math.max(size.x, size.z)).toBeGreaterThanOrEqual(0.7);
    }
  });

  it('scales the crypt down and the tombs up, each with its own entry', () => {
    const scaleOf = (model: string): number => {
      const g = new THREE.Group();
      internals.fitCemetery(g, model);
      return g.scale.x;
    };
    expect(scaleOf(kit.tower!.model)).toBe(0.8);
    expect(kit.annexes!.map(scaleOf)).toEqual([1.2, 1.2, 1.1]);
  });

  it('leaves the buildings of the other packs untouched', () => {
    const g = new THREE.Group();
    internals.fitCemetery(g, '/gltf/buildings/blue/building_tower_A_blue.gltf');
    expect(g.scale.x).toBe(1);
  });
});
