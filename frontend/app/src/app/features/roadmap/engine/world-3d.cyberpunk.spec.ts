import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import * as THREE from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { CYBER, cyberFitOf } from '../domain/world-gen/cyberpunk-kit';
import type { Biome, WorldLayout } from '../domain/world-gen/world-gen';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import type {
  CyberpunkArchitectureFx,
  CyberpunkArchitecturePlacement,
} from './cyberpunk-architecture-fx';
import type { CyberpunkTraffic } from './cyberpunk-traffic';
import { trailRoad } from './world-3d.procedural';
import { World3dService } from './world-3d.service';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // The Angular test builder initializes this environment for the full suite.
}

interface LightingInternals {
  biome: Biome;
  scene: THREE.Scene;
  renderer: THREE.WebGLRenderer;
  hemiLight: THREE.HemisphereLight;
  dirLight: THREE.DirectionalLight;
  accentLight1: THREE.PointLight;
  accentLight2: THREE.PointLight;
  islandBounds(): { cx: number; cz: number; radius: number };
  applyBiome(): void;
  applyRoomLighting(theme: 'tabletop' | 'arcade'): void;
}

interface FitInternals {
  biome: Biome;
  fitCyber(group: THREE.Group, model: string): void;
}

interface TrafficInternals {
  biome: Biome;
  scene: THREE.Scene;
  reducedMotion: boolean;
  cyberpunkTraffic: CyberpunkTraffic | null;
  cyberpunkTrafficBounds: {
    centerX: number;
    centerZ: number;
    playableRadius: number;
    skylineInnerRadius: number;
  } | null;
  setEffectsEnabled(on: boolean): void;
  configureCyberpunkTraffic(layout: WorldLayout): void;
  advanceCyberpunkTraffic(dt: number): void;
  disposeCyberpunkTraffic(): void;
  destroy(): void;
}

interface ArchitectureInternals {
  biome: Biome;
  scene: THREE.Scene;
  cyberpunkArchitectureFx: CyberpunkArchitectureFx | null;
  setEffectsEnabled(on: boolean): void;
  configureCyberpunkArchitectureFx(placements: readonly CyberpunkArchitecturePlacement[]): void;
  disposeCyberpunkArchitectureFx(): void;
  destroy(): void;
}

function fittedBuilding(model: string, x: number): CyberpunkArchitecturePlacement {
  const object = new THREE.Group();
  object.position.x = x;
  const body = new THREE.Mesh(new THREE.BoxGeometry(1.8, 12, 1.8));
  body.position.y = 6;
  object.add(body);
  return { model, object };
}

const trafficLayout = {
  tiles: [
    { q: 0, r: 0 },
    { q: 6, r: 0 },
    { q: 0, r: 6 },
  ],
  islets: [],
  roads: [],
  waters: [],
  ridge: [
    { q: -2, r: -2 },
    { q: 8, r: 0 },
  ],
} as unknown as WorldLayout;

function createWorld(): World3dService {
  TestBed.configureTestingModule({
    providers: [
      World3dService,
      { provide: AssetCacheService, useValue: { dispose: vi.fn() } },
      { provide: AvatarModularService, useValue: { resetCaches: vi.fn() } },
    ],
  });
  return TestBed.inject(World3dService);
}

// HU-55 scenario 2: the X key turns the cyberpunk ambience off (neon halo and cloud sea).
describe('World3dService cyberpunk effects', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('caps playable tower heights while preserving their door and footprint', () => {
    const world = createWorld() as unknown as FitInternals;
    world.biome = 'cyberpunk';
    for (const [model, maximum] of [
      [CYBER.towers.blue, 5.2],
      [CYBER.castle, 6.6],
      [CYBER.homes[0], 3.6],
    ] as const) {
      const root = new THREE.Group();
      const body = new THREE.Mesh(new THREE.BoxGeometry(1, 12, 1));
      body.position.y = 6;
      root.add(body);
      root.scale.setScalar(1.7);
      world.fitCyber(root, model);
      const bounds = new THREE.Box3().setFromObject(root);
      expect(bounds.getSize(new THREE.Vector3()).y).toBeLessThanOrEqual(maximum + 0.001);
      expect(bounds.getSize(new THREE.Vector3()).x).toBeCloseTo(1.7 * cyberFitOf(model).s);
      expect(bounds.min.y).toBeCloseTo(0);
    }
  });

  it('raises city buildings without widening their footprints or lifting their doors', () => {
    const world = createWorld() as unknown as FitInternals;
    world.biome = 'cyberpunk';
    const cases: [string, number, number][] = [
      ...[...new Set(Object.values(CYBER.towers))].map(
        model => [model, 1.7, 2.6] as [string, number, number],
      ),
      [CYBER.castle, 1.5, 2.4],
      ...CYBER.homes.map(model => [model, 1, 1.45] as [string, number, number]),
      [CYBER.market, 1, 1],
    ];
    for (const [model, layoutScale, heightMultiplier] of cases) {
      const group = new THREE.Group();
      const mesh = new THREE.Mesh(new THREE.BoxGeometry(1, 1, 1));
      mesh.position.y = 0.5;
      group.add(mesh);
      group.scale.setScalar(layoutScale);

      world.fitCyber(group, model);

      const bounds = new THREE.Box3().setFromObject(group);
      const size = bounds.getSize(new THREE.Vector3());
      expect(size.x, model).toBeCloseTo(layoutScale * cyberFitOf(model).s);
      expect(size.z, model).toBeCloseTo(layoutScale * cyberFitOf(model).s);
      expect(size.y, model).toBeCloseTo(layoutScale * cyberFitOf(model).s * heightMultiplier);
      expect(bounds.min.y, model).toBeCloseTo(cyberFitOf(model).lift);
      expect(group.position.x, model).toBe(0);
      expect(group.position.z, model).toBe(0);
    }
  });

  it('does not fit cyberpunk models outside the cyberpunk biome', () => {
    const world = createWorld() as unknown as FitInternals;
    world.biome = 'meadow';
    const group = new THREE.Group();
    group.scale.setScalar(1.7);
    world.fitCyber(group, CYBER.towers.blue);
    expect(group.scale.toArray()).toEqual([1.7, 1.7, 1.7]);
    expect(group.position.y).toBe(0);
  });

  it('hides the neon halo and the clouds with X and shows them again', () => {
    const world = createWorld();
    const glow = new THREE.MeshBasicMaterial();
    const cloud = new THREE.Sprite();
    const fx = world as unknown as { neonGlow: THREE.Material[]; skylineClouds: THREE.Sprite[] };
    fx.neonGlow = [glow];
    fx.skylineClouds = [cloud];

    world.setEffectsEnabled(false);
    expect(glow.visible).toBe(false);
    expect(cloud.visible).toBe(false);

    world.setEffectsEnabled(true);
    expect(glow.visible).toBe(true);
    expect(cloud.visible).toBe(true);
  });

  it('does not create traffic while FX are off before cyberpunk scenery is configured', () => {
    const world = createWorld() as unknown as TrafficInternals;
    world.biome = 'cyberpunk';
    world.setEffectsEnabled(false);
    world.configureCyberpunkTraffic(trafficLayout);

    expect(world.cyberpunkTraffic).toBeNull();
    expect(world.scene.getObjectByName('cyberpunk-hover-traffic')).toBeUndefined();
    world.setEffectsEnabled(true);
    expect(world.cyberpunkTraffic?.group.parent).toBe(world.scene);
    world.destroy();
  });

  it('detaches on FX OFF and reattaches the same four cars without a phase jump', () => {
    const world = createWorld() as unknown as TrafficInternals;
    world.biome = 'cyberpunk';
    world.configureCyberpunkTraffic(trafficLayout);
    const traffic = world.cyberpunkTraffic;
    expect(traffic).not.toBeNull();
    const body = traffic?.group.children[0] as THREE.InstancedMesh;
    const before = Array.from(body.instanceMatrix.array);
    const matrix = new THREE.Matrix4();
    const position = new THREE.Vector3();
    const bounds = world.cyberpunkTrafficBounds;
    if (!bounds) throw new Error('Expected traffic bounds');
    for (let index = 0; index < body.count; index++) {
      body.getMatrixAt(index, matrix);
      position.setFromMatrixPosition(matrix);
      const distance = Math.hypot(position.x - bounds.centerX, position.z - bounds.centerZ);
      expect(distance).toBeGreaterThan(bounds.playableRadius);
      expect(distance).toBeLessThan(bounds.skylineInnerRadius);
    }

    world.setEffectsEnabled(false);
    world.advanceCyberpunkTraffic(10);
    expect(traffic?.group.parent).toBeNull();
    expect(Array.from(body.instanceMatrix.array)).toEqual(before);

    world.setEffectsEnabled(true);
    world.setEffectsEnabled(true);
    expect(world.cyberpunkTraffic).toBe(traffic);
    expect(
      world.scene.children.filter(child => child.name === 'cyberpunk-hover-traffic'),
    ).toHaveLength(1);
    world.advanceCyberpunkTraffic(0.016);
    expect(Array.from(body.instanceMatrix.array)).not.toEqual(before);
    world.destroy();
  });

  it('keeps traffic static under reduced motion and disposes once on teardown', () => {
    const world = createWorld() as unknown as TrafficInternals;
    world.biome = 'cyberpunk';
    world.configureCyberpunkTraffic(trafficLayout);
    const traffic = world.cyberpunkTraffic;
    if (!traffic) throw new Error('Expected traffic');
    const meshes = traffic.group.children as THREE.InstancedMesh[];
    const matrices = meshes.map(mesh => Array.from(mesh.instanceMatrix.array));
    const disposals = meshes.map(mesh => vi.spyOn(mesh.geometry, 'dispose'));
    world.reducedMotion = true;
    world.advanceCyberpunkTraffic(0.016);
    expect(meshes.map(mesh => Array.from(mesh.instanceMatrix.array))).toEqual(matrices);
    world.destroy();
    world.disposeCyberpunkTraffic();
    for (const dispose of disposals) expect(dispose).toHaveBeenCalledOnce();
    expect(world.cyberpunkTraffic).toBeNull();
    vi.restoreAllMocks();
  });

  it('releases the previous traffic before a new cyberpunk configuration', () => {
    const world = createWorld() as unknown as TrafficInternals;
    world.biome = 'cyberpunk';
    world.configureCyberpunkTraffic(trafficLayout);
    const previous = world.cyberpunkTraffic;
    if (!previous) throw new Error('Expected traffic');
    const dispose = vi.spyOn(previous, 'dispose');

    world.disposeCyberpunkTraffic();
    world.configureCyberpunkTraffic(trafficLayout);
    expect(dispose).toHaveBeenCalledOnce();
    expect(world.cyberpunkTraffic).not.toBe(previous);
    expect(
      world.scene.children.filter(child => child.name === 'cyberpunk-hover-traffic'),
    ).toHaveLength(1);
    world.destroy();
    vi.restoreAllMocks();
  });

  it('gates skyscraper-only accents with FX without duplicating them or lighting the market', () => {
    const world = createWorld() as unknown as ArchitectureInternals;
    world.biome = 'cyberpunk';
    world.setEffectsEnabled(false);
    world.configureCyberpunkArchitectureFx([
      fittedBuilding(CYBER.castle, 0),
      fittedBuilding(CYBER.towers.blue, 4),
      fittedBuilding(CYBER.market, 8),
    ]);
    expect(world.cyberpunkArchitectureFx).toBeNull();
    expect(world.scene.getObjectByName('CyberpunkArchitectureFx')).toBeUndefined();

    world.setEffectsEnabled(true);
    const fx = world.cyberpunkArchitectureFx;
    expect(fx?.drawCalls).toBe(2);
    expect(fx?.accentCount, 'two skyscrapers add 10 accents each; the market adds none').toBe(20);
    world.setEffectsEnabled(true);
    expect(world.cyberpunkArchitectureFx).toBe(fx);
    expect(fx?.group.visible).toBe(true);
    expect(
      world.scene.children.filter(child => child.name === 'CyberpunkArchitectureFx'),
    ).toHaveLength(1);
    world.setEffectsEnabled(false);
    expect(fx?.group.visible).toBe(false);
    expect(world.scene.getObjectByName('CyberpunkArchitectureFx')).toBeUndefined();
    world.destroy();
  });

  it('disposes architecture accent geometry once before generic scene teardown', () => {
    const world = createWorld() as unknown as ArchitectureInternals;
    world.biome = 'cyberpunk';
    world.configureCyberpunkArchitectureFx([fittedBuilding(CYBER.towers.green, 0)]);
    const fx = world.cyberpunkArchitectureFx;
    if (!fx) throw new Error('Expected architecture FX');
    const [neon] = fx.group.children as THREE.InstancedMesh[];
    const geometryDispose = vi.spyOn(neon.geometry, 'dispose');

    world.destroy();
    world.disposeCyberpunkArchitectureFx();
    expect(geometryDispose).toHaveBeenCalledOnce();
    expect(world.cyberpunkArchitectureFx).toBeNull();
    vi.restoreAllMocks();
  });

  it('does not create architecture accents for other biomes', () => {
    const world = createWorld() as unknown as ArchitectureInternals;
    world.biome = 'meadow';
    world.configureCyberpunkArchitectureFx([fittedBuilding(CYBER.towers.blue, 0)]);
    expect(world.cyberpunkArchitectureFx).toBeNull();
    expect(world.scene.getObjectByName('CyberpunkArchitectureFx')).toBeUndefined();
  });

  it('lights the cyberpunk island without clipping its highlights or fogging its edges', () => {
    const world = createWorld() as unknown as LightingInternals;
    const renderer = {
      toneMapping: THREE.NoToneMapping,
      toneMappingExposure: 1,
    } as THREE.WebGLRenderer;
    world.biome = 'cyberpunk';
    world.scene = new THREE.Scene();
    world.scene.fog = new THREE.Fog(0x000000, 40, 110);
    world.renderer = renderer;
    world.hemiLight = new THREE.HemisphereLight(0xffffff, 0x000000, 0.5);
    world.dirLight = new THREE.DirectionalLight(0xffffff, 0.55);
    world.accentLight1 = new THREE.PointLight();
    world.accentLight2 = new THREE.PointLight();
    world.islandBounds = (): { cx: number; cz: number; radius: number } => ({
      cx: 30,
      cz: -15,
      radius: 50,
    });

    world.applyBiome();

    expect(renderer.toneMapping).toBe(THREE.ACESFilmicToneMapping);
    expect(renderer.toneMappingExposure).toBeLessThanOrEqual(1.25);
    expect(world.hemiLight.intensity).toBeGreaterThanOrEqual(1.6);
    expect(world.dirLight.intensity).toBeGreaterThanOrEqual(1.3);
    const fog = world.scene.fog;
    expect(fog).toBeInstanceOf(THREE.Fog);
    if (!(fog instanceof THREE.Fog)) throw new Error('Expected linear cyberpunk fog');
    expect(fog.near).toBe(100);
    expect(fog.far).toBe(225);
    expect(world.accentLight1.position.toArray()).toEqual([10, 14, -5]);
    expect(world.accentLight2.position.toArray()).toEqual([50, 14, -5]);

    world.applyRoomLighting('tabletop');
    expect(renderer.toneMapping).toBe(THREE.NoToneMapping);
    expect(renderer.toneMappingExposure).toBe(1);
  });

  it('adds emissive radiance only to cyberpunk road trails', () => {
    const group = new THREE.Group();
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(), new THREE.MeshStandardMaterial());
    group.add(mesh);
    trailRoad(group, 0x140f4f, 0x00e5ff, false, false, 0.4);
    const shader = { fragmentShader: '#include <map_fragment>' };
    mesh.material.onBeforeCompile(
      shader as THREE.WebGLProgramParametersWithUniforms,
      {} as THREE.WebGLRenderer,
    );
    expect(shader.fragmentShader).toContain('totalEmissiveRadiance += darkC * (1.0 - k) * 0.40');

    trailRoad(group, 0x140f4f, 0x00e5ff);
    const otherShader = { fragmentShader: '#include <map_fragment>' };
    mesh.material.onBeforeCompile(
      otherShader as THREE.WebGLProgramParametersWithUniforms,
      {} as THREE.WebGLRenderer,
    );
    expect(otherShader.fragmentShader).not.toContain('totalEmissiveRadiance +=');
  });

  it('restores the tabletop environment on FX OFF and cyberpunk night city on FX ON, resetting lighting and tone mapping', () => {
    const world = createWorld();
    const table = new THREE.Group();
    const shell = new THREE.InstancedMesh(
      new THREE.BoxGeometry(1, 1, 1),
      new THREE.MeshBasicMaterial(),
      1,
    );
    const state = world as unknown as {
      biome: string;
      environmentGroup: THREE.Group | null;
      cyberpunkSkylineShell: THREE.InstancedMesh | null;
      scene: THREE.Scene;
      renderer: THREE.WebGLRenderer | null;
      accentLight1: THREE.PointLight | null;
      accentLight2: THREE.PointLight | null;
      hemiLight: THREE.HemisphereLight | null;
      dirLight: THREE.DirectionalLight | null;
      islandBounds(): { cx: number; cz: number; radius: number };
      applyBiome(): void;
    };
    state.biome = 'cyberpunk';
    state.environmentGroup = table;
    state.cyberpunkSkylineShell = shell;
    state.accentLight1 = new THREE.PointLight(0xf59e0b, 0.6, 70);
    state.accentLight2 = new THREE.PointLight(0xec4899, 0, 70);
    state.hemiLight = new THREE.HemisphereLight(0xfff1e0, 0x3d271d, 1.1);
    state.dirLight = new THREE.DirectionalLight(0xffedd5, 1.8);
    state.renderer = {
      toneMapping: THREE.NoToneMapping,
      toneMappingExposure: 1,
    } as unknown as THREE.WebGLRenderer;
    state.islandBounds = (): { cx: number; cz: number; radius: number } => ({
      cx: 0,
      cz: 0,
      radius: 20,
    });
    state.applyBiome();

    expect(table.visible).toBe(false);
    expect(shell.visible).toBe(true);
    expect(state.scene.background).toEqual(new THREE.Color(0x0a0221));
    expect(state.renderer?.toneMapping).toBe(THREE.ACESFilmicToneMapping);
    expect(state.renderer?.toneMappingExposure).toBe(1.15);
    expect(state.accentLight1?.visible).toBe(true);
    expect(state.accentLight1?.intensity).toBe(4.5);
    expect(state.accentLight1?.distance).toBe(90);
    expect(state.accentLight2?.visible).toBe(true);
    expect(state.accentLight2?.intensity).toBe(4.5);
    expect(state.accentLight2?.distance).toBe(90);

    // Transition ON -> OFF
    world.setEffectsEnabled(false);
    expect(table.visible).toBe(true);
    expect(shell.visible).toBe(false);
    expect(state.renderer?.toneMapping).toBe(THREE.NoToneMapping);
    expect(state.renderer?.toneMappingExposure).toBe(1);
    expect(state.accentLight1?.visible).toBe(true);
    expect(state.accentLight1?.intensity).toBe(0.6);
    expect(state.accentLight1?.distance).toBe(70);
    expect(state.accentLight2?.visible).toBe(false);
    expect(state.accentLight2?.distance).toBe(70);
    expect(state.hemiLight?.intensity).toBe(1.1);
    expect(state.dirLight?.intensity).toBe(1.8);

    // Transition OFF -> ON
    world.setEffectsEnabled(true);
    expect(table.visible).toBe(false);
    expect(shell.visible).toBe(true);
    expect(state.scene.background).toEqual(new THREE.Color(0x0a0221));
    expect(state.renderer?.toneMapping).toBe(THREE.ACESFilmicToneMapping);
    expect(state.renderer?.toneMappingExposure).toBe(1.15);
    expect(state.accentLight2?.visible).toBe(true);
    expect(state.accentLight2?.distance).toBe(90);
  });
  it('does not let a delayed room texture overwrite the active cyberpunk night sky when FX is ON', () => {
    const world = createWorld();
    const state = world as unknown as {
      biome: string;
      effectsOn: boolean;
      scene: THREE.Scene;
      islandBounds(): { cx: number; cz: number; radius: number };
      applyBiome(): void;
      loadBackground(theme: string): void;
    };
    state.biome = 'cyberpunk';
    state.islandBounds = (): { cx: number; cz: number; radius: number } => ({
      cx: 0,
      cz: 0,
      radius: 20,
    });
    state.applyBiome();
    world.setEffectsEnabled(true);

    let finishLoad: Parameters<THREE.TextureLoader['load']>[1];
    vi.spyOn(THREE.TextureLoader.prototype, 'load').mockImplementation((_url, onLoad) => {
      finishLoad = onLoad;
      return new THREE.Texture();
    });

    state.loadBackground('tabletop');
    const loadedTexture = new THREE.Texture(document.createElement('img'));
    expect(finishLoad).toBeDefined();
    finishLoad!(loadedTexture);

    expect(state.scene.background).toEqual(new THREE.Color(0x0a0221));

    world.setEffectsEnabled(false);
    expect(state.scene.background).toBe(loadedTexture);
  });
});
