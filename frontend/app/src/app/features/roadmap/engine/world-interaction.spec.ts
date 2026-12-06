import '@angular/compiler';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as THREE from 'three';
import { World3dService } from './world-3d.service';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import { LoggerService } from '../../../core/logger/logger.service';
import type { WorldInteractionTarget } from '../domain/world-interaction';

interface InteractionState {
  scene: THREE.Scene;
  layout: unknown;
  controlsBlocked: boolean;
  reducedMotion: boolean;
  walk: Set<string>;
  colliders: [];
  npcs: { spot: { moduleId: string }; ctl: { root: THREE.Group } }[];
  nodeSpots: Map<string, { model: THREE.Object3D }>;
  interactionBuildings: Map<string, THREE.Object3D>;
  interactionSymbols: Map<THREE.Object3D, readonly THREE.Object3D[]>;
  setInteractionTarget?: (target: WorldInteractionTarget | null) => void;
  interactionMarker?: {
    group: THREE.Group;
    update(t: number, animate: boolean): void;
    dispose(): void;
  };
  nearNpc: { spot: { moduleId: string }; ctl: { root: THREE.Group; startTalk(): void } };
  callbacks: { onNearNpc: ReturnType<typeof vi.fn> };
  charController: {
    char: THREE.Group;
    clearTarget(): void;
    setViewFirst(first: boolean): void;
    hexAt(x: number, z: number): string;
    setTarget: ReturnType<typeof vi.fn>;
    hasTarget(): boolean;
  };
  camController: { camera: THREE.Camera; mode: string; startDialogue: ReturnType<typeof vi.fn> };
  clickMarker?: {
    mesh: THREE.Mesh<THREE.BufferGeometry, THREE.MeshBasicMaterial>;
    update(t: number, animate: boolean): void;
    dispose(): void;
  };
  moveToScreenPoint(x: number, y: number, canvas: HTMLCanvasElement): void;
}

function setup(): { world: World3dService; state: InteractionState } {
  TestBed.configureTestingModule({
    providers: [
      World3dService,
      { provide: AssetCacheService, useValue: {} },
      { provide: AvatarModularService, useValue: {} },
      { provide: LoggerService, useValue: { warn: vi.fn(), error: vi.fn() } },
    ],
  });
  const world = TestBed.inject(World3dService),
    state = world as unknown as InteractionState;
  const camera = new THREE.OrthographicCamera(-4, 4, 4, -4, 0.1, 30);
  camera.position.set(0, 10, 0);
  camera.up.set(0, 0, -1);
  camera.lookAt(0, 0, 0);
  camera.updateMatrixWorld();
  state.camController = { camera, mode: 'follow', startDialogue: vi.fn() };
  state.charController = {
    char: new THREE.Group(),
    clearTarget: vi.fn(),
    setViewFirst: vi.fn(),
    hexAt: (): string => '0,0',
    setTarget: vi.fn(),
    hasTarget: (): boolean => true,
  };
  state.layout = { city: false };
  state.reducedMotion = true;
  state.walk = new Set(['0,0']);
  state.colliders = [];
  return { world, state };
}

describe('world click feedback and NPC priority', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('replaces the selected market symbol with the interaction triangle', () => {
    const { state, world } = setup();
    const market = new THREE.Group();
    const symbol = new THREE.Group();
    state.scene.add(market, symbol);
    state.interactionBuildings.set('__market', market);
    // Mirrors the symbols registered when the world places the market model.
    state.interactionSymbols ??= new Map();
    state.interactionSymbols.set(market, [symbol]);

    world.setInteractionTarget({ kind: 'market', id: '__market' });

    expect(state.interactionMarker?.group.visible).toBe(true);
    expect(symbol.visible).toBe(false);
    world.setInteractionTarget(null);
    expect(symbol.visible).toBe(true);
    state.interactionMarker?.dispose();
  });

  it('shows the selected interaction above the NPC independently of the red movement marker', () => {
    const { state } = setup();
    const canvas = document.createElement('canvas');
    vi.spyOn(canvas, 'getBoundingClientRect').mockReturnValue({
      left: 0,
      top: 0,
      width: 800,
      height: 600,
    } as DOMRect);
    state.moveToScreenPoint(400, 300, canvas);
    const click = state.clickMarker!;
    const npc = new THREE.Group();
    const model = new THREE.Mesh(
      new THREE.BoxGeometry(0.5, 1.5, 0.5),
      new THREE.MeshBasicMaterial(),
    );
    npc.add(model);
    npc.position.set(2, 3, 4);
    state.scene.add(npc);
    state.npcs = [{ spot: { moduleId: 'teacher' }, ctl: { root: npc } }];
    state.nodeSpots.set('building', { model });
    expect(typeof state.setInteractionTarget).toBe('function');
    state.setInteractionTarget!({ kind: 'npc', id: 'teacher' });
    const marker = state.interactionMarker!;
    marker.update(0, false);
    expect(marker.group.visible).toBe(true);
    expect(marker.group.position.x).toBe(2);
    expect(marker.group.position.y).toBeGreaterThan(3.75);
    const y = marker.group.position.y;
    npc.position.set(3, 4, 5);
    marker.update(1, false);
    expect(marker.group.position.x).toBe(3);
    expect(marker.group.position.y).toBeCloseTo(y + 1);
    marker.update(2, false);
    expect(marker.group.position.y).toBeCloseTo(y + 1);
    expect(state.clickMarker).toBe(click);
    expect(click.mesh.visible).toBe(true);
    state.setInteractionTarget!(null);
    expect(marker.group.visible).toBe(false);
    expect(click.mesh.visible).toBe(true);
    marker.dispose();
    click.dispose();
    model.geometry.dispose();
    model.material.dispose();
  });

  it('marks the clicked ground point briefly, reuses the marker and stays still with reduced motion', () => {
    const { state } = setup();
    const canvas = document.createElement('canvas');
    vi.spyOn(canvas, 'getBoundingClientRect').mockReturnValue({
      left: 0,
      top: 0,
      width: 800,
      height: 600,
    } as DOMRect);
    state.moveToScreenPoint(400, 300, canvas);
    expect(state.charController.setTarget).toHaveBeenCalled();
    const marker = state.clickMarker;
    expect(marker).toBeDefined();
    expect(marker!.mesh.visible).toBe(true);
    expect(marker!.mesh.position.x).toBeCloseTo(0);
    expect(marker!.mesh.position.z).toBeCloseTo(0);
    const positions = marker!.mesh.geometry.getAttribute('position').array.slice();
    marker!.update(0.2, false);
    expect(marker!.mesh.geometry.getAttribute('position').array).toEqual(positions);
    marker!.update(1.6, false);
    expect(marker!.mesh.visible).toBe(false);
    state.moveToScreenPoint(500, 300, canvas);
    expect(state.clickMarker).toBe(marker);
    expect(marker!.mesh.visible).toBe(true);
    state.controlsBlocked = true;
    state.charController.setTarget.mockClear();
    state.moveToScreenPoint(400, 300, canvas);
    expect(state.charController.setTarget).not.toHaveBeenCalled();
    const dispose = vi.spyOn(marker!.mesh.geometry, 'dispose');
    marker!.dispose();
    expect(dispose).toHaveBeenCalledTimes(1);
    expect(state.scene.children).not.toContain(marker!.mesh);
  });

  it('clears the proximity callback when starting a conversation so an absent NPC cannot remain selected', () => {
    const { state, world } = setup();
    state.nearNpc = {
      spot: { moduleId: 'teacher' },
      ctl: { root: new THREE.Group(), startTalk: vi.fn() },
    };
    state.callbacks = { onNearNpc: vi.fn() };
    world.startDialogue();
    expect(state.callbacks.onNearNpc).toHaveBeenCalledWith(null);
  });
});
