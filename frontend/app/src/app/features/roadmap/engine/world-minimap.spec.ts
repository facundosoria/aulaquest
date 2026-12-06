import '@angular/compiler';
import { TestBed } from '@angular/core/testing';
import * as THREE from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { World3dService } from './world-3d.service';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import { LoggerService } from '../../../core/logger/logger.service';
import { CharacterController, type Collider } from './character-controller';
import { genOrganicSectionWorld } from '../domain/world-gen/organic-world';
import { WORLD_BIOMES, type WorldLayout } from '../domain/world-gen/world-gen';
import { key } from '../domain/world-gen/hex-math';
import { insideAny } from '../domain/world-gen/stand-spot';

interface Snapshot {
  player: { x: number; z: number; heading: number };
  points: { id: string; kind: string; x: number; z: number; title: string; locked: boolean }[];
  route: { x: number; z: number }[];
}
interface Internals {
  layout: WorldLayout;
  sx: number;
  sz: number;
  charController: CharacterController;
  walk: Set<string>;
  roadKeys: Set<string>;
  colliders: Collider[];
  callbacks: { isOpenNode(id: string): boolean };
  npcs: { spot: WorldLayout['npcs'][number]; ctl: { root: THREE.Group } }[];
  guideTarget: { nodeId: string; status: 'ready' | 'blocked' } | null;
  movementPath(x: number, z: number): { x: number; z: number }[] | null;
  minimapSnapshot?: () => Snapshot | null;
}

describe('world minimap snapshot', () => {
  afterEach(() => TestBed.resetTestingModule());
  it.each(WORLD_BIOMES)(
    'tracks the real player and NPCs, masks locked content and routes safely in %s',
    biome => {
      TestBed.configureTestingModule({
        providers: [
          World3dService,
          { provide: AssetCacheService, useValue: {} },
          { provide: AvatarModularService, useValue: {} },
          { provide: LoggerService, useValue: { warn: vi.fn(), error: vi.fn() } },
        ],
      });
      const state = TestBed.inject(World3dService) as unknown as Internals;
      const layout = genOrganicSectionWorld(
        {
          id: 'minimap',
          title: 'Map',
          description: '',
          order: 1,
          biome,
          modules: Array.from({ length: 3 }, (_, i) => ({
            id: `n${i}`,
            title: `Node ${i}`,
            description: '',
            order: i,
            iconKey: 'generic_sword',
            challenge: i === 2 ? undefined : ('theoretical' as const),
            attachments: [
              { id: `a${i}`, title: 'Document', description: '', type: 'document' as const },
            ],
          })),
        },
        'course',
      );
      state.layout = layout;
      state.sx = 2;
      state.sz = Math.sqrt(3);
      const controller = new CharacterController({} as never, state.sx, state.sz);
      controller.char = new THREE.Group();
      controller.char.position.set(
        2 * (layout.spawn.q + layout.spawn.r / 2),
        0,
        Math.sqrt(3) * layout.spawn.r,
      );
      controller.char.rotation.y = Math.PI / 2;
      state.charController = controller;
      state.walk = new Set([...layout.tiles, ...layout.roads].map(p => key(p.q, p.r)));
      state.roadKeys = new Set(layout.roads.map(p => key(p.q, p.r)));
      state.colliders = layout.modules
        .filter(m => !m.moduleId.startsWith('__flag'))
        .map(m => ({ x: 2 * (m.q + m.r / 2), z: Math.sqrt(3) * m.r, r: 0.84 }));
      state.callbacks = { isOpenNode: (id: string): boolean => id !== 'n1' };
      const visible = new THREE.Group(),
        hidden = new THREE.Group();
      hidden.visible = false;
      visible.position.set(4, 0, 5);
      state.npcs = [
        { spot: { ...layout.npcs[0], moduleId: '__guide' }, ctl: { root: visible } },
        { spot: { ...layout.npcs[0], moduleId: '__hidden' }, ctl: { root: hidden } },
      ];
      state.guideTarget = { nodeId: 'n0', status: 'ready' };
      const pathfinding = vi.spyOn(state, 'movementPath');
      expect(typeof state.minimapSnapshot).toBe('function');
      const snapshot = state.minimapSnapshot!()!;
      expect(snapshot.player.heading).toBeCloseTo(Math.PI / 2);
      expect(snapshot.player.x).toBeCloseTo(controller.char.position.x);
      expect(snapshot.points.some(p => p.kind === 'market')).toBe(true);
      expect(snapshot.points.find(p => p.id === 'tower:n0')).toMatchObject({ kind: 'challenge' });
      expect(snapshot.points.find(p => p.id === 'tower:n2')).toMatchObject({ kind: 'content' });
      expect(snapshot.points.find(p => p.id === 'content:a0')).toMatchObject({ kind: 'content' });
      expect(snapshot.points.some(p => p.id === 'npc:__hidden')).toBe(false);
      expect(snapshot.points.find(p => p.id === 'npc:__guide')).toMatchObject({ x: 4, z: 5 });
      expect(snapshot.points.find(p => p.id === 'tower:n1')).toMatchObject({
        locked: true,
        title: '',
      });
      expect(snapshot.route).toHaveLength(0);
      // The radar observes navigation; it must never search paths on the rendering thread.
      for (const road of layout.roads.slice(0, 12)) {
        controller.char.position.set(2 * (road.q + road.r / 2), 0, Math.sqrt(3) * road.r);
        state.minimapSnapshot!();
      }
      expect(pathfinding).not.toHaveBeenCalled();
      const route = layout.roads
        .slice(0, 3)
        .map(p => ({ x: 2 * (p.q + p.r / 2), z: Math.sqrt(3) * p.r }))
        .filter(p => !insideAny(p, state.colliders, 0.49));
      controller.setRoute(route);
      expect(state.minimapSnapshot!()!.route.slice(1)).toEqual(route);
      expect(controller.remainingRoute()).toEqual(route);
      visible.position.x = 7;
      expect(state.minimapSnapshot!()!.points.find(p => p.id === 'npc:__guide')?.x).toBe(7);
      state.guideTarget = { nodeId: 'n1', status: 'blocked' };
      controller.clearTarget();
      expect(state.minimapSnapshot!()!.route).toHaveLength(0);
      controller.clearTarget();
    },
  );
});
