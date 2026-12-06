import '@angular/compiler';
import * as THREE from 'three';
import { describe, expect, it } from 'vitest';
import { World3dService } from './world-3d.service';
import { NodeBarriers, type BarrierTarget } from './node-barriers';
import { CYBER } from '../domain/world-gen/cyberpunk-kit';
import type {
  CyberpunkArchitectureFx,
  CyberpunkArchitecturePlacement,
} from './cyberpunk-architecture-fx';

interface BarrierWorld {
  scene: THREE.Scene;
  nodeBarriers: NodeBarriers;
  barrierTargets: Map<string, BarrierTarget>;
  biome: string;
  layout: { modules: unknown[]; attachments: unknown[] };
  callbacks: { isOpenNode: (id: string) => boolean };
  groups: Map<string, THREE.Object3D[]>;
  grow: unknown[];
  booted: boolean;
  reducedMotion: boolean;
  effectsOn: boolean;
}

describe('World3dService thematic node visibility', () => {
  it('removes detached cyberpunk roof lights while their building is concealed and restores them on unlock', () => {
    const world = Object.create(World3dService.prototype) as World3dService;
    const state = world as unknown as {
      scene: THREE.Scene;
      biome: string;
      effectsOn: boolean;
      cyberpunkArchitecturePlacements: CyberpunkArchitecturePlacement[];
      cyberpunkArchitectureFx: CyberpunkArchitectureFx | null;
      syncCyberpunkArchitectureFx(): void;
    };
    state.scene = new THREE.Scene();
    state.biome = 'cyberpunk';
    state.effectsOn = true;
    state.cyberpunkArchitectureFx = null;
    const accentCount = (): number => state.cyberpunkArchitectureFx?.accentCount ?? 0;
    const tower = new THREE.Mesh(new THREE.BoxGeometry(2, 4, 2), new THREE.MeshStandardMaterial());
    state.scene.add(tower);
    state.cyberpunkArchitecturePlacements = [{ model: CYBER.towers.blue, object: tower }];
    state.syncCyberpunkArchitectureFx();
    expect(accentCount()).toBeGreaterThan(0);
    tower.visible = false;
    state.syncCyberpunkArchitectureFx();
    expect(accentCount()).toBe(0);
    tower.visible = true;
    state.syncCyberpunkArchitectureFx();
    expect(accentCount()).toBeGreaterThan(0);
    state.cyberpunkArchitectureFx!.dispose();
  });
  it('keeps a blocked cover through repeated progress refreshes and reveals only the unlocked node', () => {
    const world = Object.create(World3dService.prototype) as World3dService;
    const state = world as unknown as BarrierWorld;
    state.scene = new THREE.Scene();
    state.nodeBarriers = new NodeBarriers(state.scene);
    const tower = new THREE.Mesh(new THREE.BoxGeometry(2, 4, 2), new THREE.MeshBasicMaterial());
    const chest = new THREE.Mesh(new THREE.BoxGeometry(1, 1, 1), new THREE.MeshBasicMaterial());
    const icon = new THREE.Group();
    const road = new THREE.Group();
    state.scene.add(tower, chest, icon, road);
    state.barrierTargets = new Map([
      ['tower', { id: 'tower', nodeId: 'tower', model: tower, adornments: [icon] }],
      ['chest', { id: 'chest', nodeId: 'content', model: chest }],
    ]);
    state.biome = 'snow';
    state.layout = { modules: [], attachments: [] };
    state.callbacks = { isOpenNode: (id): boolean => id === 'content' };
    state.groups = new Map([['tower', [tower, chest, icon, road]]]);
    state.grow = [];
    state.booted = false;
    state.reducedMotion = true;
    state.effectsOn = false;
    world.refreshVisibility();
    world.refreshVisibility();
    expect(tower.visible).toBe(false);
    expect(icon.visible).toBe(false);
    expect(chest.visible).toBe(true);
    expect(road.visible).toBe(true);
    expect(state.grow).toHaveLength(0);
    expect(state.scene.getObjectByName('node-barrier:tower')).toBeDefined();
    state.callbacks.isOpenNode = (): boolean => true;
    world.refreshVisibility();
    expect(tower.visible).toBe(true);
    expect(icon.visible).toBe(true);
    expect(state.scene.getObjectByName('node-barrier:tower')).toBeUndefined();
    state.nodeBarriers.dispose();
  });
});
