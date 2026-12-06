import { TestBed } from '@angular/core/testing';
import * as THREE from 'three';
import { describe, expect, it, vi } from 'vitest';
import { World3dService } from './world-3d.service';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import { LoggerService } from '../../../core/logger/logger.service';
import { CharacterController } from './character-controller';
import { genCitySectionWorld } from '../domain/world-gen/city-world';
import { cityGroundHeight } from './city-terrain';
import type { WorldLayout } from '../domain/world-gen/world-gen';

interface CityInternals {
  layout: WorldLayout;
  sx: number;
  sz: number;
  charController: CharacterController;
  walk: Set<string>;
  roadKeys: Set<string>;
  colliders: { x: number; z: number; r: number }[];
  walkTo(x: number, z: number): void;
}

describe('city navigation in the world service', () => {
  it('walks from the entrance to elevated buildings through connected streets', () => {
    TestBed.configureTestingModule({
      providers: [
        World3dService,
        { provide: AssetCacheService, useValue: {} },
        { provide: AvatarModularService, useValue: {} },
        { provide: LoggerService, useValue: { warn: vi.fn(), error: vi.fn() } },
      ],
    });
    const world = TestBed.inject(World3dService),
      state = world as unknown as CityInternals;
    const layout = genCitySectionWorld(
      {
        id: 'city',
        title: 'City',
        description: '',
        order: 1,
        biome: 'japan',
        modules: Array.from({ length: 20 }, (_, i) => ({
          id: `n${i}`,
          title: 'Node',
          description: '',
          order: i,
          attachments: [],
          iconKey: 'generic_sword',
        })),
      },
      'course',
    );
    state.layout = layout;
    state.sx = 2;
    state.sz = Math.sqrt(3);
    const ctl = new CharacterController({} as never, 2, Math.sqrt(3));
    ctl.char = new THREE.Group();
    state.charController = ctl;
    ctl.terrainHeight = (x, z) => cityGroundHeight(layout, x, z, 2, Math.sqrt(3));
    state.walk = new Set([...layout.tiles, ...layout.roads].map(p => `${p.q},${p.r}`));
    state.roadKeys = new Set(layout.roads.map(p => `${p.q},${p.r}`));
    state.colliders = layout.modules
      .filter(m => !m.moduleId.startsWith('__flag'))
      .map(m => ({ x: 2 * (m.q + m.r / 2), z: Math.sqrt(3) * m.r, r: 0.84 }));
    const goals = layout.modules
      .filter(
        m =>
          !m.moduleId.startsWith('__') &&
          cityGroundHeight(layout, 2 * (m.q + m.r / 2), Math.sqrt(3) * m.r, 2, Math.sqrt(3)) > 0,
      )
      .slice(0, 3);
    expect(goals.length).toBeGreaterThan(0);
    for (const m of goals) {
      const x = 2 * (m.q + (m.r - 1) / 2),
        z = Math.sqrt(3) * (m.r - 1);
      state.walkTo(x, z);
      for (let i = 0; i < 3000; i++)
        ctl.update(0.05, i * 0.05, 0, false, state.colliders, state.walk, 1000, null);
      expect(
        Math.hypot(ctl.char.position.x - x, ctl.char.position.z - z),
        JSON.stringify({ goal: [m.q, m.r], pose: ctl.char.position.toArray() }),
      ).toBeLessThan(0.3);
      expect(ctl.char.position.y).toBeCloseTo(ctl.terrainHeight(x, z), 1);
    }
  });
});
