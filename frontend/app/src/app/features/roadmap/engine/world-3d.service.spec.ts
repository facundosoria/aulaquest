import { TestBed } from '@angular/core/testing';
import * as THREE from 'three';
import { beforeEach, describe, expect, it, vi, type Mock } from 'vitest';
import { LoggerService } from '../../../core/logger/logger.service';
import { AssetCacheService } from './asset-cache.service';
import { AvatarModularService } from './avatar-modular.service';
import { buildProcedural } from './world-3d.procedural';
import { buildFire, seededRand } from './zombie-props';
import { ZOMBIE_CAMPFIRE, ZOMBIE_WRECK } from '../domain/world-gen/zombie-assets';
import { CharacterController } from './character-controller';
import { World3dService } from './world-3d.service';

interface Disposable {
  dispose(): void;
}

/** The private zombie-backdrop state and methods under test. */
interface ZombieInternals {
  scene: THREE.Scene;
  zombieSkyline: THREE.Group | null;
  zombieOwned: Set<Disposable>;
  zombieActors: unknown[];
  campfires: unknown[];
  stormSkyTime: THREE.IUniform<number> | null;
  disposeZombieBackdrop(): void;
  applyZombieBackdrop(): void;
  buildStormSky(owned: Set<Disposable>): THREE.Mesh;
  buildZombieSkyline(
    root: THREE.Group,
    radius: number,
    islandR: number,
    owned: Set<Disposable>,
  ): Promise<void>;
  registerCampfire(g: THREE.Object3D, owner?: THREE.Object3D): void;
  buildBrokenCar(
    load: (model: string) => Promise<THREE.Group | null>,
    rand: () => number,
    burning: boolean,
    withLight: boolean,
    owned?: Set<Disposable>,
    scale?: number,
  ): Promise<THREE.Group>;
  decorSeed(d: { q: number; r: number; ox?: number; oz?: number; model: string }): number;
  updateZombies(dt: number, px: number, pz: number): void;
  updateCampfires(t: number, dt: number): void;
  applyCampfireFx(c: unknown): void;
  effectsOn: boolean;
  reducedMotion: boolean;
}

type SpiedDisposable = Disposable & { dispose: Mock<() => void> };

function spied(): SpiedDisposable {
  return { dispose: vi.fn<() => void>() };
}

describe('World3dService zombie biome teardown', () => {
  const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
  const assets = { load: vi.fn(), loadClips: vi.fn(), dispose: vi.fn() };
  let world: World3dService;
  let internals: ZombieInternals;

  it('retains the input block for controllers created during initial load and reload', () => {
    const state = world as unknown as {
      createCharacterController(): CharacterController;
      charController: CharacterController | null;
    };
    const setBlocked = vi.spyOn(CharacterController.prototype, 'setInputBlocked');
    world.setControlsBlocked(true);
    const initial = state.createCharacterController();
    expect(setBlocked).toHaveBeenLastCalledWith(true);
    const initialBlock = vi.spyOn(initial, 'setInputBlocked');
    state.charController = initial;
    world.setControlsBlocked(false);
    expect(initialBlock).toHaveBeenCalledWith(false);
    world.setControlsBlocked(true);
    state.charController = null;
    state.createCharacterController();
    expect(setBlocked).toHaveBeenLastCalledWith(true);
    setBlocked.mockRestore();
  });

  it('releases the WebGL context of the map on destroy', () => {
    const renderer = {
      forceContextLoss: vi.fn(),
      dispose: vi.fn(),
    } as unknown as THREE.WebGLRenderer;
    const target = world as unknown as { renderer: THREE.WebGLRenderer | null };
    target.renderer = renderer;

    world.destroy();

    expect(renderer.forceContextLoss).toHaveBeenCalledOnce();
    expect(renderer.dispose).toHaveBeenCalledOnce();
    expect(target.renderer).toBeNull();
  });

  it('focuses a node location without unlocking it or starting a challenge', () => {
    const point = new THREE.Vector3(3, 0, 8);
    const camera = { focusOn: vi.fn() };
    const target = world as unknown as {
      nodeRingPoint: (id: string) => THREE.Vector3 | null;
      camController: typeof camera;
      reducedMotion: boolean;
      isDestroyed: boolean;
      focusNode: (id: string) => boolean;
    };
    target.nodeRingPoint = vi.fn().mockReturnValue(point);
    target.camController = camera;
    target.isDestroyed = false;
    target.reducedMotion = true;
    expect(target.focusNode('locked')).toBe(true);
    expect(camera.focusOn).toHaveBeenCalledWith(point, { duration: 0, hold: 2 });
    expect(target.nodeRingPoint).toHaveBeenCalledWith('locked');
  });

  beforeEach(() => {
    vi.clearAllMocks();
    // jsdom has no 2D canvas: the textures are created, just not painted
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(null);
    TestBed.configureTestingModule({
      providers: [
        World3dService,
        { provide: AssetCacheService, useValue: assets },
        { provide: AvatarModularService, useValue: { resetCaches: vi.fn() } },
        { provide: LoggerService, useValue: logger },
      ],
    });
    world = TestBed.inject(World3dService);
    internals = world as unknown as ZombieInternals;
  });

  /** A skyline group in the scene with a fire (owned by it) and tracked resources. */
  function seedBackdrop(): {
    root: THREE.Group;
    owned: SpiedDisposable;
    fire: THREE.Group;
  } {
    const root = new THREE.Group();
    const fire = buildFire(1, true, true);
    root.add(fire);
    internals.scene.add(root);
    internals.zombieSkyline = root;
    const owned = spied();
    internals.zombieOwned = new Set<Disposable>([owned]);
    internals.registerCampfire(fire, root);
    return { root, owned, fire };
  }

  describe('disposeZombieBackdrop', () => {
    it('takes the skyline out of the scene and releases what it built', () => {
      const { root, owned } = seedBackdrop();

      internals.disposeZombieBackdrop();

      expect(internals.scene.children).not.toContain(root);
      expect(internals.zombieSkyline).toBeNull();
      expect(owned.dispose).toHaveBeenCalledTimes(1);
      expect(internals.zombieOwned.size).toBe(0);
    });

    it('drops its campfires and frees their light, flames and particles', () => {
      const { fire } = seedBackdrop();
      const parts: { dispose: Mock<() => void> }[] = [];
      let light: THREE.PointLight | undefined;
      fire.traverse(o => {
        if ((o as THREE.Mesh).isMesh || (o as THREE.Points).isPoints) {
          const part = o as THREE.Mesh | THREE.Points;
          parts.push({ dispose: vi.spyOn(part.geometry, 'dispose') });
        }
        if ((o as THREE.PointLight).isPointLight) light = o as THREE.PointLight;
      });
      const lightDispose = vi.spyOn(light!, 'dispose');
      expect(internals.campfires).toHaveLength(1);

      internals.disposeZombieBackdrop();

      expect(internals.campfires).toHaveLength(0);
      expect(parts.length).toBeGreaterThan(0);
      for (const p of parts) expect(p.dispose).toHaveBeenCalled();
      expect(lightDispose).toHaveBeenCalled();
    });

    it('keeps the fires of other owners', () => {
      seedBackdrop();
      internals.registerCampfire(buildFire(1, false, false));

      internals.disposeZombieBackdrop();

      expect(internals.campfires).toHaveLength(1);
    });

    it('forgets the storm sky clock', () => {
      internals.stormSkyTime = { value: 3 };
      internals.disposeZombieBackdrop();
      expect(internals.stormSkyTime).toBeNull();
    });

    it('is safe to call when there is no backdrop', () => {
      expect(() => internals.disposeZombieBackdrop()).not.toThrow();
    });
  });

  describe('storm sky', () => {
    it('exposes the time uniform so the render loop can drift the clouds', () => {
      const owned = new Set<Disposable>();
      const sky = internals.buildStormSky(owned);

      const material = sky.material as THREE.ShaderMaterial;
      expect(internals.stormSkyTime).toBe(material.uniforms['uTime']);
      internals.stormSkyTime!.value = 12;
      expect(material.uniforms['uTime'].value).toBe(12);
      expect(owned.has(sky.geometry)).toBe(true);
      expect(owned.has(material)).toBe(true);
    });
  });

  describe('applyZombieBackdrop', () => {
    it('replaces a previous skyline instead of leaving it behind', () => {
      const { root, owned } = seedBackdrop();
      assets.load.mockRejectedValue(new Error('offline'));

      internals.applyZombieBackdrop();

      expect(internals.scene.children).not.toContain(root);
      expect(owned.dispose).toHaveBeenCalled();
      expect(internals.zombieSkyline).not.toBe(root);
      expect(internals.scene.children).toContain(internals.zombieSkyline);
    });

    it('logs a build that rejects instead of leaving an unhandled rejection', async () => {
      const boom = new Error('boom');
      vi.spyOn(
        world as unknown as { buildZombieSkyline: () => Promise<void> },
        'buildZombieSkyline',
      ).mockRejectedValue(boom);

      internals.applyZombieBackdrop();
      await Promise.resolve();
      await Promise.resolve();

      expect(logger.error).toHaveBeenCalledWith('Zombie skyline could not be built', boom);
    });

    it('restores the tabletop environment and room lighting on FX OFF and apocalyptic skyline on FX ON', () => {
      const state = world as unknown as {
        biome: string;
        environmentGroup: THREE.Group | null;
        applyZombieEffectsState(on: boolean): void;
      };
      state.biome = 'zombie';
      state.environmentGroup = new THREE.Group();
      internals.scene.add(state.environmentGroup);

      internals.applyZombieBackdrop();
      expect(state.environmentGroup.visible).toBe(false);
      expect(internals.zombieSkyline?.visible).toBe(true);
      expect(internals.scene.background).toEqual(new THREE.Color(0x2a302e));

      world.setEffectsEnabled(false);
      expect(state.environmentGroup.visible).toBe(true);
      expect(internals.zombieSkyline?.visible).toBe(false);

      world.setEffectsEnabled(true);
      expect(state.environmentGroup.visible).toBe(false);
      expect(internals.zombieSkyline?.visible).toBe(true);
      expect(internals.scene.background).toEqual(new THREE.Color(0x2a302e));
    });

    it('defers building storm sky and ruined skyline when FX is OFF until FX is enabled', () => {
      const state = world as unknown as {
        biome: string;
        environmentGroup: THREE.Group | null;
      };
      state.biome = 'zombie';
      state.environmentGroup = new THREE.Group();
      internals.scene.add(state.environmentGroup);
      world.setEffectsEnabled(false);

      internals.applyZombieBackdrop();
      expect(state.environmentGroup.visible).toBe(true);
      expect(internals.zombieSkyline).toBeNull();

      world.setEffectsEnabled(true);
      expect(state.environmentGroup.visible).toBe(false);
      expect(internals.zombieSkyline).not.toBeNull();
      expect(internals.zombieSkyline?.visible).toBe(true);
      expect(internals.scene.background).toEqual(new THREE.Color(0x2a302e));
    });
  });

  describe('buildZombieSkyline', () => {
    /** A one-box model like the loaded GLBs: every clone shares the geometry and material. */
    function stubModels(): { geometry: THREE.BufferGeometry; material: THREE.Material } {
      const geometry = new THREE.BoxGeometry(1, 1, 1);
      const material = new THREE.MeshStandardMaterial();
      assets.load.mockImplementation(() => {
        const g = new THREE.Group();
        g.add(new THREE.Mesh(geometry, material));
        return Promise.resolve(g);
      });
      return { geometry, material };
    }

    function build(): { root: THREE.Group; owned: Set<Disposable>; done: Promise<void> } {
      const root = new THREE.Group();
      internals.scene.add(root);
      internals.zombieSkyline = root;
      const owned = new Set<Disposable>();
      internals.zombieOwned = owned;
      return { root, owned, done: internals.buildZombieSkyline(root, 30, 14, owned) };
    }

    it('draws the repeated pieces as a few instanced meshes, not hundreds of loose ones', async () => {
      stubModels();
      const { root, done } = build();
      await done;

      const instanced = root.children.filter(c => (c as THREE.InstancedMesh).isInstancedMesh);
      expect(instanced.length).toBeGreaterThanOrEqual(2);
      expect(instanced.length).toBeLessThanOrEqual(4);
      const total = instanced.reduce((n, c) => n + (c as THREE.InstancedMesh).count, 0);
      expect(total).toBeGreaterThan(100);
      // blocks + props + roads + plain + mist + instanced: far below the old ~1,800 meshes
      expect(root.children.length).toBeLessThan(350);
    });

    it('never frees what the asset cache shares, only what it built', async () => {
      const { geometry, material } = stubModels();
      const geometryDispose = vi.spyOn(geometry, 'dispose');
      const materialDispose = vi.spyOn(material, 'dispose');
      const { done } = build();
      await done;

      internals.disposeZombieBackdrop();

      expect(geometryDispose).not.toHaveBeenCalled();
      expect(materialDispose).not.toHaveBeenCalled();
    });

    it('tracks the canvas textures and releases them with the backdrop', async () => {
      stubModels();
      const { owned, done } = build();
      await done;

      const textures = [...owned].filter(o => (o as THREE.Texture).isTexture);
      expect(textures.length).toBeGreaterThanOrEqual(4); // asphalt, avenue, shadow, mist
      const disposers = textures.map(t => vi.spyOn(t, 'dispose'));

      internals.disposeZombieBackdrop();

      for (const d of disposers) expect(d).toHaveBeenCalled();
    });

    it('skips a model that fails to load and keeps building the rest', async () => {
      const failing = 'broken.glb';
      const geometry = new THREE.BoxGeometry(1, 1, 1);
      const material = new THREE.MeshStandardMaterial();
      let first = true;
      assets.load.mockImplementation(() => {
        if (first) {
          first = false;
          return Promise.reject(new Error(`404 ${failing}`));
        }
        const g = new THREE.Group();
        g.add(new THREE.Mesh(geometry, material));
        return Promise.resolve(g);
      });
      const { root, done } = build();

      await expect(done).resolves.toBeUndefined();

      expect(logger.warn).toHaveBeenCalledTimes(1);
      expect(root.children.length).toBeGreaterThan(10);
    });

    it('survives every model failing, logging each one once', async () => {
      assets.load.mockRejectedValue(new Error('offline'));
      const { root, done } = build();

      await expect(done).resolves.toBeUndefined();

      const urls = logger.warn.mock.calls.map(c => c[0] as string);
      expect(new Set(urls).size).toBe(urls.length);
      // the procedural wasteland (wrecks, dead trees) and the mist still stand
      expect(root.children.length).toBeGreaterThan(5);
    });

    it('frees its work when the backdrop is replaced while it loads', async () => {
      stubModels();
      const { root, owned, done } = build();
      internals.zombieSkyline = null; // replaced by another build
      const probe = spied();
      owned.add(probe);

      await done;

      expect(probe.dispose).toHaveBeenCalled();
      expect(root.children.filter(c => (c as THREE.InstancedMesh).isInstancedMesh)).toHaveLength(0);
    });
  });

  describe('applyZombieBackdrop rebuilds', () => {
    it('keeps the skyline when the theme changes and only the background is reapplied', () => {
      const build = vi
        .spyOn(
          world as unknown as { buildZombieSkyline: () => Promise<void> },
          'buildZombieSkyline',
        )
        .mockResolvedValue();

      internals.applyZombieBackdrop();
      const first = internals.zombieSkyline;
      internals.scene.background = null;
      internals.applyZombieBackdrop();

      expect(build).toHaveBeenCalledTimes(1);
      expect(internals.zombieSkyline).toBe(first);
      expect(internals.scene.background).not.toBeNull();
      expect(internals.scene.fog).not.toBeNull();
    });

    it('builds again once the backdrop was disposed', () => {
      const build = vi
        .spyOn(
          world as unknown as { buildZombieSkyline: () => Promise<void> },
          'buildZombieSkyline',
        )
        .mockResolvedValue();

      internals.applyZombieBackdrop();
      internals.disposeZombieBackdrop();
      internals.applyZombieBackdrop();

      expect(build).toHaveBeenCalledTimes(2);
    });
  });

  describe('reduced motion and effects', () => {
    function actor(): { mixer: THREE.AnimationMixer; update: Mock<(dt: number) => void> } {
      const root = new THREE.Group();
      const mixer = new THREE.AnimationMixer(root);
      const clip = new THREE.AnimationClip('Idle', 1, []);
      const idle = mixer.clipAction(clip);
      const reach = mixer.clipAction(clip);
      internals.zombieActors = [{ root, mixer, idle, reach, baseYaw: 0, near: false }];
      return { mixer, update: vi.spyOn(mixer, 'update') as unknown as Mock<(dt: number) => void> };
    }

    it('animates the zombies by default', () => {
      const { update } = actor();
      internals.updateZombies(0.016, 0, 0);
      expect(update).toHaveBeenCalled();
    });

    it('leaves the zombies still with reduced motion', () => {
      const { update } = actor();
      internals.reducedMotion = true;
      internals.updateZombies(0.016, 0, 0);
      expect(update).not.toHaveBeenCalled();
    });

    it('leaves the fires still with reduced motion', () => {
      const fire = buildFire(1, true, false);
      internals.registerCampfire(fire);
      const flame = fire.children.find(c => c.userData['flame']) as THREE.Mesh;
      const before = flame.scale.y;
      internals.reducedMotion = true;

      internals.updateCampfires(1.3, 0.016);

      expect(flame.scale.y).toBe(before);
    });

    it('flickers the fires otherwise', () => {
      const fire = buildFire(1, true, false);
      internals.registerCampfire(fire);
      const flame = fire.children.find(c => c.userData['flame']) as THREE.Mesh;
      const before = flame.scale.y;

      internals.updateCampfires(1.3, 0.016);

      expect(flame.scale.y).not.toBe(before);
    });

    it('turns a fire light off with its intensity, not its visibility', () => {
      const fire = buildFire(1, true, false);
      internals.registerCampfire(fire);
      const light = fire.children.find(
        c => (c as THREE.PointLight).isPointLight,
      ) as THREE.PointLight;
      expect(light.intensity).toBeGreaterThan(0);

      world.setEffectsEnabled(false);
      expect(light.intensity).toBe(0);
      expect(light.visible).toBe(true);

      world.setEffectsEnabled(true);
      expect(light.intensity).toBeGreaterThan(0);
      expect(light.visible).toBe(true);
    });
  });

  describe('procedural zombie decor', () => {
    const tile = { q: 3, r: -2, ox: 0.25, oz: 0, model: ZOMBIE_WRECK };

    it('gives the same piece the same seed on every visit', () => {
      expect(internals.decorSeed(tile)).toBe(internals.decorSeed({ ...tile }));
    });

    it('gives different pieces different seeds', () => {
      const seeds = new Set([
        internals.decorSeed(tile),
        internals.decorSeed({ ...tile, q: 4 }),
        internals.decorSeed({ ...tile, r: 5 }),
        internals.decorSeed({ ...tile, ox: 0.5 }),
        internals.decorSeed({ ...tile, model: 'proc:tronco' }),
      ]);
      expect(seeds.size).toBe(5);
    });

    it('builds the same wreck from the same seed', () => {
      const a = buildProcedural(ZOMBIE_WRECK, seededRand(internals.decorSeed(tile)));
      const b = buildProcedural(ZOMBIE_WRECK, seededRand(internals.decorSeed(tile)));
      expect(a.children[0].rotation.y).toBe(b.children[0].rotation.y);
    });

    it('builds the campfire with the shared fire: three flames, a light and sparks', () => {
      const camp = buildProcedural(ZOMBIE_CAMPFIRE);
      const flagged = (flag: string): number => {
        let n = 0;
        camp.traverse(o => {
          if (o.userData[flag]) n++;
        });
        return n;
      };
      let lights = 0;
      camp.traverse(o => {
        if ((o as THREE.PointLight).isPointLight) lights++;
      });
      expect(flagged('flame')).toBe(3);
      expect(flagged('sparks')).toBe(1);
      expect(lights).toBe(1);
    });
  });

  describe('broken car', () => {
    const modelLoader = (): Promise<THREE.Group> => {
      const g = new THREE.Group();
      g.add(new THREE.Mesh(new THREE.BoxGeometry(1.9, 0.6, 0.9), new THREE.MeshBasicMaterial()));
      return Promise.resolve(g);
    };
    const noModel = (): Promise<null> => Promise.resolve(null);
    const flames = (g: THREE.Object3D): number => {
      let n = 0;
      g.traverse(o => {
        if (o.userData['flame']) n++;
      });
      return n;
    };

    it('comes out at the same size with the model and with the fallback', async () => {
      const withModel = await internals.buildBrokenCar(modelLoader, seededRand(1), false, false);
      const fallback = await internals.buildBrokenCar(noModel, seededRand(1), false, false);
      expect(withModel.scale.x).toBe(1);
      expect(fallback.scale.x).toBe(1.5);
    });

    it('applies the requested scale exactly once on either path', async () => {
      const owned = new Set<Disposable>();
      const withModel = await internals.buildBrokenCar(
        modelLoader,
        seededRand(1),
        false,
        false,
        owned,
        2,
      );
      const fallback = await internals.buildBrokenCar(
        noModel,
        seededRand(1),
        false,
        false,
        owned,
        2,
      );
      expect(withModel.scale.x).toBe(2);
      expect(fallback.scale.x).toBe(3);
    });

    it('puts the fire on the roof only when burning, and owns just the fire', async () => {
      const calm = new Set<Disposable>();
      const idle = await internals.buildBrokenCar(modelLoader, seededRand(1), false, false, calm);
      expect(flames(idle)).toBe(0);
      expect(calm.size).toBe(0);

      const owned = new Set<Disposable>();
      const burning = await internals.buildBrokenCar(
        modelLoader,
        seededRand(1),
        true,
        false,
        owned,
      );
      expect(flames(burning)).toBeGreaterThan(0);
      expect(owned.size).toBeGreaterThan(0);
    });
  });

  describe('destroy', () => {
    it('stops and uncaches the animation mixers of the zombies', () => {
      const root = new THREE.Group();
      const mixer = new THREE.AnimationMixer(root);
      const stop = vi.spyOn(mixer, 'stopAllAction');
      const uncache = vi.spyOn(mixer, 'uncacheRoot');
      internals.zombieActors = [{ root, mixer }];

      world.destroy();

      expect(stop).toHaveBeenCalledTimes(1);
      expect(uncache).toHaveBeenCalledWith(root);
      expect(internals.zombieActors).toHaveLength(0);
    });

    it('removes the skyline and frees campfires, even those that no backdrop owns', () => {
      const { root, owned } = seedBackdrop();
      const loose = buildFire(1, true, true);
      internals.scene.add(loose);
      internals.registerCampfire(loose);
      const looseLight = loose.children.find(c => (c as THREE.PointLight).isPointLight);
      const lightDispose = vi.spyOn(looseLight as THREE.PointLight, 'dispose');

      world.destroy();

      expect(owned.dispose).toHaveBeenCalled();
      expect(lightDispose).toHaveBeenCalled();
      expect(internals.campfires).toHaveLength(0);
      expect(internals.zombieSkyline).toBeNull();
      expect(root.parent).toBeNull();
      expect(assets.dispose).toHaveBeenCalled();
    });
    it('does not let a delayed room texture overwrite the active zombie sky when FX is ON', () => {
      const state = world as unknown as {
        biome: string;
        effectsOn: boolean;
        loadBackground(theme: string): void;
      };
      state.biome = 'zombie';
      internals.applyZombieBackdrop();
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

      expect(internals.scene.background).toEqual(new THREE.Color(0x2a302e));

      world.setEffectsEnabled(false);
      expect(internals.scene.background).toBe(loadedTexture);
    });
  });
});
