import * as THREE from 'three';
import { HttpContext } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { ToastService } from '../../../core/services/toast.service';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { MODULAR_CONFIG_KEY, sanitizeModularConfig } from './avatar-config';
import { AvatarModularService } from './avatar-modular.service';

const draftKey = `${MODULAR_CONFIG_KEY}_draft:avatar-student`;

/** The avatar's backend reads and writes never reach the global toast: the service tells once. */
describe('AvatarModularService error channel', () => {
  const contexts: { method: string; context: HttpContext | undefined }[] = [];
  const toast = { error: vi.fn() };
  const http = {
    get: (_url: string, options?: { context?: HttpContext }): Observable<unknown> => {
      contexts.push({ method: 'GET', context: options?.context });
      return of({ data: { avatar: null } });
    },
    put: (
      _url: string,
      _body: unknown,
      options?: { context?: HttpContext },
    ): Observable<unknown> => {
      contexts.push({ method: 'PUT', context: options?.context });
      return throwError(() => new Error('offline'));
    },
  };

  beforeEach(() => {
    contexts.length = 0;
    toast.error.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: TokenStoreService,
          useValue: {
            userId: (): string => 'avatar-student',
            // Only a student owns a global avatar in Roadmap.
            hasAnyRole: (roles: readonly string[]): boolean => roles.includes('STUDENT'),
          },
        },
        { provide: HttpGenericService, useValue: http },
        { provide: ToastService, useValue: toast },
      ],
    });
  });

  afterEach(() => {
    localStorage.removeItem(MODULAR_CONFIG_KEY);
    localStorage.removeItem(draftKey);
  });

  it('loads the avatar quietly: a failure falls back to the local cache', async () => {
    await TestBed.inject(AvatarModularService).load();

    expect(contexts.map(({ method }) => method)).toEqual(['GET']);
    expect(contexts[0]?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('uploads quietly, so a failed save is told once and not once per attempt', () => {
    const srv = TestBed.inject(AvatarModularService);
    srv.save(sanitizeModularConfig({ characterClass: 'Rogue' }));
    srv.flush();

    expect(contexts.map(({ method }) => method)).toEqual(['PUT']);
    expect(contexts[0]?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(srv.saveFailed()).toBe(true);
    expect(toast.error).not.toHaveBeenCalled();
  });
});

interface AttachItemsAccess {
  attachItems(
    model: THREE.Group,
    config: { rightHandItem?: string },
    rgb: Set<THREE.MeshStandardMaterial>,
    isStale: () => boolean,
  ): Promise<void>;
  findHandSlot(model: THREE.Group, side: 'r' | 'l'): THREE.Object3D | null;
  loadWeapon(name: string): Promise<THREE.Group>;
}

describe('AvatarModularService attachItems concurrency', () => {
  it('discards a deferred weapon load when superseded by none', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: TokenStoreService,
          useValue: { userId: (): string => 'user-1', hasAnyRole: (): boolean => true },
        },
        {
          provide: HttpGenericService,
          useValue: {
            get: (): Observable<unknown> => of({}),
            put: (): Observable<unknown> => of({}),
          },
        },
        { provide: ToastService, useValue: { error: vi.fn() } },
      ],
    });
    const srv = TestBed.inject(AvatarModularService);
    const srvPrivate = srv as unknown as AttachItemsAccess;
    const model = new THREE.Group();
    const rHand = new THREE.Group();
    rHand.name = 'handr';
    model.add(rHand);

    let resolveWeapon!: (weapon: THREE.Group) => void;
    const weaponPromise = new Promise<THREE.Group>(res => {
      resolveWeapon = res;
    });

    vi.spyOn(srvPrivate, 'findHandSlot').mockImplementation(
      (_model: THREE.Group, side: 'r' | 'l'): THREE.Object3D | null =>
        side === 'r' ? rHand : null,
    );
    vi.spyOn(srvPrivate, 'loadWeapon').mockReturnValue(weaponPromise);

    let gen = 0;
    const isStale1 = (): boolean => gen !== 1;
    const isStale2 = (): boolean => gen !== 2;

    // Call 1: weapon load starts (deferred)
    gen = 1;
    const call1 = srvPrivate.attachItems(
      model,
      { rightHandItem: 'sword_1handed.gltf' },
      new Set(),
      isStale1,
    );

    // Call 2 arrives immediately with 'none'
    gen = 2;
    const call2 = srvPrivate.attachItems(model, { rightHandItem: 'none' }, new Set(), isStale2);
    await call2;
    expect(rHand.children.length).toBe(0);

    // Call 1's deferred weapon finishes last
    const sword = new THREE.Group();
    sword.name = 'sword';
    resolveWeapon(sword);
    await call1;

    // Hand must still be empty because Call 1 was stale
    expect(rHand.children.length).toBe(0);
  });

  it('preserves a deferred weapon load when hands generation has not advanced', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: TokenStoreService,
          useValue: { userId: (): string => 'user-1', hasAnyRole: (): boolean => true },
        },
        {
          provide: HttpGenericService,
          useValue: {
            get: (): Observable<unknown> => of({}),
            put: (): Observable<unknown> => of({}),
          },
        },
        { provide: ToastService, useValue: { error: vi.fn() } },
      ],
    });
    const srv = TestBed.inject(AvatarModularService);
    const srvPrivate = srv as unknown as AttachItemsAccess;
    const model = new THREE.Group();
    const rHand = new THREE.Group();
    rHand.name = 'handr';
    model.add(rHand);

    let resolveWeapon!: (weapon: THREE.Group) => void;
    const weaponPromise = new Promise<THREE.Group>(res => {
      resolveWeapon = res;
    });

    vi.spyOn(srvPrivate, 'findHandSlot').mockImplementation(
      (_model: THREE.Group, side: 'r' | 'l'): THREE.Object3D | null =>
        side === 'r' ? rHand : null,
    );
    vi.spyOn(srvPrivate, 'loadWeapon').mockReturnValue(weaponPromise);

    const handsGen = 1;
    const isHandsStale = (): boolean => handsGen !== 1;

    // Call 1: weapon load starts with handsGen = 1
    const call1 = srvPrivate.attachItems(
      model,
      { rightHandItem: 'sword_1handed.gltf' },
      new Set(),
      isHandsStale,
    );

    // Call 2 only changes pet, so handsGen stays 1 (not advanced)

    // Call 1's weapon finishes loading
    const sword = new THREE.Group();
    sword.name = 'sword';
    resolveWeapon(sword);
    await call1;

    // Hand must have the loaded weapon
    expect(rHand.children.length).toBe(1);
    expect(rHand.children[0].name).toBe('sword');
  });

  it('does not restore an obsolete pet when a deferred weapon resolves after pet is set to none (real updateInPlace)', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: TokenStoreService,
          useValue: { userId: (): string => 'user-1', hasAnyRole: (): boolean => true },
        },
        {
          provide: HttpGenericService,
          useValue: {
            get: (): Observable<unknown> => of({}),
            put: (): Observable<unknown> => of({}),
          },
        },
        { provide: ToastService, useValue: { error: vi.fn() } },
      ],
    });
    const srv = TestBed.inject(AvatarModularService);
    const bodyScene = new THREE.Group();
    const rHand = new THREE.Group();
    rHand.name = 'handr';
    bodyScene.add(rHand);

    let resolveWeapon!: (weapon: THREE.Group) => void;
    const weaponPromise = new Promise<THREE.Group>(res => {
      resolveWeapon = res;
    });

    const srvAccess = srv as unknown as {
      classCache: Map<string, unknown>;
      classPromises: Map<string, unknown>;
      findHandSlot(model: THREE.Group, side: 'r' | 'l'): THREE.Object3D | null;
      loadWeapon(name: string): Promise<THREE.Group>;
      applyModularParts(): Promise<void>;
      applyCosmetics(): Promise<void>;
    };
    srvAccess.classPromises.clear();
    srvAccess.classCache.set('Knight', { scene: bodyScene });
    vi.spyOn(srvAccess, 'applyModularParts').mockResolvedValue(undefined);
    vi.spyOn(srvAccess, 'applyCosmetics').mockResolvedValue(undefined);
    vi.spyOn(srvAccess, 'findHandSlot').mockImplementation(
      (_model: THREE.Group, side: 'r' | 'l'): THREE.Object3D | null =>
        side === 'r' ? rHand : null,
    );
    vi.spyOn(srvAccess, 'loadWeapon').mockImplementation((name: string): Promise<THREE.Group> => {
      if (name.includes('sword')) return weaponPromise;
      return Promise.resolve(new THREE.Group());
    });

    const initialConfig = sanitizeModularConfig({
      characterClass: 'Knight',
      rightHandItem: 'none',
      leftHandItem: 'none',
      headItem: 'none',
      backItem: 'none',
      pet: 'none',
    });

    const build = await srv.buildAvatar(initialConfig);
    expect(build.updateInPlace).toBeDefined();

    const swordGhostConfig = sanitizeModularConfig({
      characterClass: 'Knight',
      rightHandItem: 'sword_1handed.gltf',
      pet: 'ghost',
    });
    const call1 = build.updateInPlace!(initialConfig, swordGhostConfig);

    expect(build.group.children.some(c => c.name === 'pet_ghost')).toBe(true);

    const swordNoneConfig = sanitizeModularConfig({
      characterClass: 'Knight',
      rightHandItem: 'sword_1handed.gltf',
      pet: 'none',
    });
    const call2 = build.updateInPlace!(swordGhostConfig, swordNoneConfig);
    await call2;

    expect(build.group.children.some(c => c.name === 'pet_ghost')).toBe(false);

    const swordMesh = new THREE.Group();
    swordMesh.name = 'sword';
    resolveWeapon(swordMesh);
    await call1;

    expect(build.group.children.some(c => c.name === 'pet_ghost')).toBe(false);
    expect(rHand.children).toHaveLength(1);
    expect(rHand.children[0].name).toBe('sword');
  });
});

describe('AvatarModularService handslot synthesis and weapon orientation', () => {
  interface HandOrientationAccess {
    findHandSlot(model: THREE.Group, side: 'r' | 'l'): THREE.Object3D | null;
    orientHandItem(item: THREE.Object3D, fileName: string, side: 'r' | 'l'): void;
  }

  function createService(): HandOrientationAccess {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: TokenStoreService,
          useValue: { userId: (): string => 'user-1', hasAnyRole: (): boolean => true },
        },
        {
          provide: HttpGenericService,
          useValue: {
            get: (): Observable<unknown> => of({}),
            put: (): Observable<unknown> => of({}),
          },
        },
        { provide: ToastService, useValue: { error: vi.fn() } },
      ],
    });
    return TestBed.inject(AvatarModularService) as unknown as HandOrientationAccess;
  }

  it('synthesizes handslotr and handslotl with +/-90 deg Z rotation when a rig only exposes hand.r/hand.l (Mannequin)', () => {
    const srv = createService();
    const model = new THREE.Group();
    const handR = new THREE.Group();
    handR.name = 'hand.r';
    const handL = new THREE.Group();
    handL.name = 'hand.l';
    model.add(handR, handL);

    const slotR = srv.findHandSlot(model, 'r');
    const slotL = srv.findHandSlot(model, 'l');

    expect(slotR?.name).toBe('handslotr');
    expect(slotR?.parent).toBe(handR);
    expect(slotR?.rotation.z).toBeCloseTo(Math.PI / 2, 5);
    expect(slotL?.name).toBe('handslotl');
    expect(slotL?.parent).toBe(handL);
    expect(slotL?.rotation.z).toBeCloseTo(-Math.PI / 2, 5);
  });

  it('reuses each synthesized slot when equipping another item', () => {
    const service = createService();
    const model = new THREE.Group();
    const hand = new THREE.Bone();
    hand.name = 'handr';
    model.add(hand);

    const first = service.findHandSlot(model, 'r');
    const second = service.findHandSlot(model, 'r');

    expect(second).toBe(first);
    expect(hand.children).toEqual([first]);
  });

  it('keeps a synthesized weapon attached when its hand moves and rotates', () => {
    const service = createService();
    const model = new THREE.Group();
    const hand = new THREE.Bone();
    hand.name = 'handr';
    model.add(hand);
    const slot = service.findHandSlot(model, 'r');
    expect(slot).not.toBeNull();
    const sword = new THREE.Group();
    slot!.add(sword);
    service.orientHandItem(sword, 'sword_1handed.gltf', 'r');
    const grip = new THREE.Vector3(0, 0.096125, -0.0575);

    for (const angle of [0, Math.PI / 2, Math.PI]) {
      hand.position.set(angle, 1, -angle);
      hand.rotation.set(0, angle, 0);
      model.updateMatrixWorld(true);

      const expected = hand.localToWorld(grip.clone());
      expect(sword.getWorldPosition(new THREE.Vector3()).distanceTo(expected)).toBeLessThan(1e-6);
    }
  });

  it('preserves an existing native slot and its authored grip transform', () => {
    const service = createService();
    const model = new THREE.Group();
    const hand = new THREE.Bone();
    hand.name = 'handr';
    const native = new THREE.Group();
    native.name = 'handslotr';
    native.position.set(0.1, 0.2, 0.3);
    native.rotation.set(0.2, 0.4, 0.6);
    hand.add(native);
    model.add(hand);

    expect(service.findHandSlot(model, 'r')).toBe(native);
    expect(native.position.toArray()).toEqual([0.1, 0.2, 0.3]);
    expect(native.rotation.toArray()).toEqual([0.2, 0.4, 0.6, 'XYZ']);
    expect(hand.children).toEqual([native]);
  });

  it('orients blades, axes, bows, crossbows, and upright items forward (+Z) with edge/bottom downward (-Y) in both hands', () => {
    const srv = createService();
    // Standard Idle_A world basis for handslotr (+X = Down, +Y = Forward, +Z = Outward Right)
    // and handslotl (+X = Up, +Y = Forward, +Z = Outward Left)
    const mRight = new THREE.Matrix4().makeBasis(
      new THREE.Vector3(0, -1, 0),
      new THREE.Vector3(0, 0, 1),
      new THREE.Vector3(-1, 0, 0),
    );
    const mLeft = new THREE.Matrix4().makeBasis(
      new THREE.Vector3(0, 1, 0),
      new THREE.Vector3(0, 0, 1),
      new THREE.Vector3(1, 0, 0),
    );

    const cases: {
      file: string;
      localFwd: [number, number, number];
      localDown: [number, number, number];
    }[] = [
      { file: 'sword_1handed.gltf', localFwd: [0, 1, 0], localDown: [1, 0, 0] },
      { file: 'dagger.gltf', localFwd: [0, 1, 0], localDown: [1, 0, 0] },
      { file: 'Skeleton_Blade.gltf', localFwd: [0, 1, 0], localDown: [1, 0, 0] },
      { file: 'axe_1handed.gltf', localFwd: [0, 1, 0], localDown: [-1, 0, 0] },
      { file: 'crossbow_1handed.gltf', localFwd: [0, 0, 1], localDown: [0, -1, 0] },
      { file: 'Skeleton_Crossbow.gltf', localFwd: [0, 0, 1], localDown: [0, -1, 0] },
      { file: 'bow_withString.gltf', localFwd: [1, 0, 0], localDown: [0, 0, -1] },
      { file: 'mug_full.gltf', localFwd: [-1, 0, 0], localDown: [0, -1, 0] },
      { file: 'mate_argentino', localFwd: [0, 0, 1], localDown: [0, -1, 0] },
      { file: 'rubber_duck', localFwd: [0, 0, 1], localDown: [0, -1, 0] },
    ];

    for (const c of cases) {
      for (const [side, mSlot] of [
        ['r', mRight],
        ['l', mLeft],
      ] as const) {
        const obj = new THREE.Object3D();
        srv.orientHandItem(obj, c.file, side);
        obj.updateMatrix();
        const mWorld = mSlot.clone().multiply(obj.matrix);
        const worldFwd = new THREE.Vector3(...c.localFwd).transformDirection(mWorld);
        const worldDown = new THREE.Vector3(...c.localDown).transformDirection(mWorld);

        expect(worldFwd.z).toBeCloseTo(1, 4);
        expect(worldDown.y).toBeCloseTo(-1, 4);
      }
    }
  });
});

interface PreloadServiceAccess {
  loader: {
    loadAsync(url: string): Promise<unknown>;
  };
  classCache: Map<string, unknown>;
  gearCache: Map<string, unknown>;
  mixed: Map<string, unknown>;
  starsCache: Map<string, unknown>;
  petsCache: Map<string, unknown>;
  preloadTaskDelayMs: number;
  flushPreloadQueue(): Promise<void>;
  getClass(name: string): Promise<unknown>;
  loadGearGltf(name: string): Promise<unknown>;
  loadMixedGltf(name: string): Promise<unknown>;
  loadStar(color: string): Promise<unknown>;
  loadPet(id: string, variant: string): Promise<unknown>;
}

describe('AvatarModularService - editor preload bounded concurrency', () => {
  let srv: AvatarModularService;
  let srvAccess: PreloadServiceAccess;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: TokenStoreService,
          useValue: {
            userId: (): string => 'avatar-student',
            hasAnyRole: (): boolean => true,
          },
        },
      ],
    });
    srv = TestBed.inject(AvatarModularService);
    srvAccess = srv as unknown as PreloadServiceAccess;
    srvAccess.preloadTaskDelayMs = 0;
  });

  it('preloads football jerseys, classes, and popular accessories in preloadEditorAssets()', async () => {
    const getClassSpy = vi.spyOn(srvAccess, 'getClass').mockResolvedValue(null);
    const getGearSpy = vi.spyOn(srvAccess, 'loadGearGltf').mockResolvedValue(null);
    const getMixedSpy = vi.spyOn(srvAccess, 'loadMixedGltf').mockResolvedValue(null);
    const getStarSpy = vi.spyOn(srvAccess, 'loadStar').mockResolvedValue(null);
    const getPetSpy = vi.spyOn(srvAccess, 'loadPet').mockResolvedValue(null);

    srv.preloadEditorAssets();

    // Verify calling again does not re-trigger
    srv.preloadEditorAssets();

    // Drain preload queue
    await srv.flushPreloadQueue();

    expect(getClassSpy).toHaveBeenCalledWith('Jersey_Belgrano');
    expect(getClassSpy).toHaveBeenCalledWith('Jersey_River');
    expect(getClassSpy).toHaveBeenCalledWith('Jersey_Independiente');
    expect(getClassSpy).toHaveBeenCalledWith('Jersey_MercadoLibre');
    expect(getClassSpy).toHaveBeenCalledWith('Knight');
    expect(getMixedSpy).toHaveBeenCalledWith('guitar_A.gltf');
    expect(getGearSpy).toHaveBeenCalledWith('shield_badge.gltf');
    expect(getStarSpy).toHaveBeenCalledWith('yellow');
    expect(getPetSpy).toHaveBeenCalledWith('fox', 'A');
  });

  it('preloads on-demand gear when preloadCategory is invoked for back and hands', async () => {
    const getGearSpy = vi.spyOn(srvAccess, 'loadGearGltf').mockResolvedValue(null);
    const getMixedSpy = vi.spyOn(srvAccess, 'loadMixedGltf').mockResolvedValue(null);

    srv.preloadCategory('back');
    await srv.flushPreloadQueue();

    expect(getMixedSpy).toHaveBeenCalledWith('guitar_A.gltf');
    expect(getGearSpy).toHaveBeenCalledWith('shield_round.gltf');
    expect(getGearSpy).toHaveBeenCalledWith('Skeleton_Shield_Large_A.gltf');

    // Calling again does not re-add
    const callCount = getGearSpy.mock.calls.length;
    srv.preloadCategory('back');
    expect(getGearSpy.mock.calls.length).toBe(callCount);

    srv.preloadCategory('hands');
    await srv.flushPreloadQueue();

    expect(getGearSpy).toHaveBeenCalledWith('sword_1handed.gltf');
    expect(getGearSpy).toHaveBeenCalledWith('axe_1handed.gltf');
    expect(getGearSpy).toHaveBeenCalledWith('bow_withString.gltf');
    expect(getGearSpy).toHaveBeenCalledWith('mug_full.gltf');
  });

  it('preloads subtab and single item on demand', async () => {
    const getClassSpy = vi.spyOn(srvAccess, 'getClass').mockResolvedValue(null);
    const getGearSpy = vi.spyOn(srvAccess, 'loadGearGltf').mockResolvedValue(null);

    srv.preloadSubtab('topStyle');
    await srv.flushPreloadQueue();
    expect(getClassSpy).toHaveBeenCalledWith('Jersey_River');

    srv.preloadSingleItem('backItem', 'shield_spikes.gltf');
    await srv.flushPreloadQueue();
    expect(getGearSpy).toHaveBeenCalledWith('shield_spikes.gltf');
  });

  it('bounds concurrent worker requests to max 2', async () => {
    let active = 0;
    let maxObserved = 0;

    vi.spyOn(srvAccess, 'getClass').mockImplementation(async (): Promise<unknown> => {
      active++;
      maxObserved = Math.max(maxObserved, active);
      await new Promise<void>((resolve): void => {
        setTimeout(resolve, 15);
      });
      active--;
      return null;
    });
    vi.spyOn(srvAccess, 'loadGearGltf').mockResolvedValue(null);
    vi.spyOn(srvAccess, 'loadMixedGltf').mockResolvedValue(null);
    vi.spyOn(srvAccess, 'loadStar').mockResolvedValue(null);
    vi.spyOn(srvAccess, 'loadPet').mockResolvedValue(null);

    srv.preloadCategory('body');

    await new Promise<void>((resolve): void => {
      setTimeout(resolve, 80);
    });
    expect(maxObserved).toBeLessThanOrEqual(2);
  });

  it('does not permanently cache null on preload failure, allowing user selection to retry and succeed', async () => {
    let attempts = 0;
    const mockScene = new THREE.Group();
    mockScene.name = 'shield_round';

    vi.spyOn(srvAccess.loader, 'loadAsync').mockImplementation((url: string): Promise<unknown> => {
      if (url.includes('shield_round.gltf')) {
        attempts++;
        if (attempts === 1) {
          return Promise.reject(new Error('Transient network error during preload'));
        }
        return Promise.resolve({ scene: mockScene });
      }
      return Promise.resolve({ scene: new THREE.Group() });
    });

    // 1. Speculative warmup fails transitorily
    srv.preloadCategory('back');
    await srv.flushPreloadQueue();

    expect(attempts).toBe(1);
    // Cache must NOT have poisoned the entry with null
    expect(srvAccess.gearCache.has('shield_round.gltf')).toBe(false);

    // 2. Network recovered: user explicitly selects the accessory
    const result = await srvAccess.loadGearGltf('shield_round.gltf');

    expect(attempts).toBe(2);
    expect(result).toBe(mockScene);
    expect(srvAccess.gearCache.get('shield_round.gltf')).toBe(mockScene);
  });

  it('does not cache null on transient failures for classes, mixed assets, stars or pets', async () => {
    vi.spyOn(srvAccess.loader, 'loadAsync').mockRejectedValue(new Error('Network drop'));

    const classRes = await srvAccess.getClass('Jersey_River');
    const mixedRes = await srvAccess.loadMixedGltf('guitar_A.gltf');
    const starRes = await srvAccess.loadStar('yellow');
    const petRes = await srvAccess.loadPet('fox', 'A');

    expect(classRes).toBeNull();
    expect(mixedRes).toBeNull();
    expect(starRes).toBeNull();
    expect(petRes).toBeNull();

    expect(srvAccess.classCache.has('Jersey_River')).toBe(false);
    expect(srvAccess.mixed.has('guitar_A.gltf')).toBe(false);
    expect(srvAccess.starsCache.has('yellow')).toBe(false);
    expect(srvAccess.petsCache.has('fox')).toBe(false);
  });
});
