import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';
import type { GLTF } from 'three/examples/jsm/loaders/GLTFLoader.js';
import * as SkeletonUtils from 'three/examples/jsm/utils/SkeletonUtils.js';
import { I18nPort } from '../../../core/i18n';
import { skipErrorToast } from '../../../core/http';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import { ApiResponse } from '../../../core/models/api-response.model';
import { ToastService } from '../../../core/services/toast.service';
import { TokenStoreService } from '../../../core/services/token-store.service';
import {
  AvatarModularConfig,
  readModularConfig,
  MODULAR_CONFIG_KEY,
  sanitizeModularConfig,
} from './avatar-config';
import { PET_GLB, FLIGHT_PROFILES, pickAnimationClip } from './pet-catalog';
import {
  applyShoesTint,
  LoadClassFn,
  createAvatarMounter,
  extractFaceGeometry,
  isHeadMesh,
  remapSkinnedMesh,
  splitLegGeometry,
} from './avatar-modular-core';
import {
  AnimTick,
  LoadSceneFn,
  createBackpack,
  createCape,
  createFlowerAntennae,
  createFlyingOwl,
  createGamerGlasses,
  createGamerHeadphones,
  createGamerKeyboard,
  createGamingMouse,
  createGiantUSB,
  createGroundChicken,
  createKeyboardBack,
  createMate,
  createPokeball,
  createPropellerHat,
  createRedBullCan,
  createRubberDuck,
  createSaiyanScouter,
  createStarOrbit,
  RgbTick,
} from './avatar-procedural';

const SAVE_DEBOUNCE_MS = 400;
/** A failed upload is retried this many times, waiting a little longer each time, before the student is told. */
const MAX_SAVE_ATTEMPTS = 3;
const SAVE_RETRY_MS = 3000;
/** Global avatar of the student: one per student, shared by every course. */
const GLOBAL_AVATAR_ENDPOINT = '/roadmap/students/me/avatar';

const BASE_CHARACTERS = 'assets/harbor/character-v2/characters/gltf/';
const BASE_GEAR = 'assets/harbor/character-v2/assets/gltf/';
const BASE_MIXED = 'assets/harbor/cosmetics/mixed/';
const BASE_PETS = 'assets/harbor/mascotas/';
const BASE_STARS = 'assets/harbor/cosmetics/stars/';

const PRELOAD_JERSEYS = [
  'Jersey_Belgrano',
  'Jersey_River',
  'Jersey_Independiente',
  'Jersey_MercadoLibre',
] as const;

const PRELOAD_BODY_CLASSES = [
  ...PRELOAD_JERSEYS,
  'Knight',
  'Barbarian',
  'Mage',
  'Ranger',
  'Rogue',
  'Rogue_Hooded',
  'Mannequin',
] as const;

const PRELOAD_BACK_GEAR = [
  'guitar_A.gltf',
  'guitar_B.gltf',
  'shield_badge.gltf',
  'shield_badge_color.gltf',
  'shield_round.gltf',
  'shield_round_barbarian.gltf',
  'shield_round_color.gltf',
  'shield_spikes.gltf',
  'shield_square.gltf',
  'Skeleton_Shield_Small_A.gltf',
  'Skeleton_Shield_Large_A.gltf',
] as const;

const PRELOAD_HAND_GEAR = [
  'sword_1handed.gltf',
  'sword_2handed.gltf',
  'axe_1handed.gltf',
  'axe_2handed.gltf',
  'dagger.gltf',
  'staff.gltf',
  'wand.gltf',
  'bow_withString.gltf',
  'crossbow_1handed.gltf',
  'Skeleton_Blade.gltf',
  'Skeleton_Axe.gltf',
  'Skeleton_Staff.gltf',
  'Skeleton_Crossbow.gltf',
  'mug_full.gltf',
  'puzzlecube_complete.gltf',
] as const;

const PRELOAD_HEAD_STARS = ['yellow', 'blue', 'green', 'red'] as const;
const PRELOAD_HEAD_FLOWERS = ['flax_flower_A.gltf', 'flax_flower_B.gltf'] as const;
const PRELOAD_HEAD_CLASSES = [
  'Knight',
  'Barbarian',
  'Skeleton_Warrior',
  'Skeleton_Mage',
  'Skeleton_Rogue',
] as const;

/** Scene-owned terrain motion; returns whether the ground companion actually advanced. */
export type GroundPetMotion = (pet: THREE.Group, time: number, delta: number) => boolean;

/** Assembled character ready to enter the scene. */
export interface AvatarBuild {
  /** Player group (rig + modular parts + cosmetics + flying pet). */
  group: THREE.Group;
  /** Body (no pet): what hides in first person. */
  body: THREE.Group;
  /** Body height already scaled to 0.32 (preview/city composition): normalizes the world. */
  baseHeight: number;
  /** Ground pet in world space (added to the scene by whoever owns the scene). */
  groundPet: THREE.Group | null;
  /** Per-frame advance: RGB + pets. Called by the world loop. */
  tick(t: number, dt: number, groundMotion?: GroundPetMotion): void;
  /** Detaches the ground pet and releases references (no GPU dispose: cached geometries). */
  detach(): void;
  /** Incremental in-place update when the base torso class has not changed. */
  updateInPlace?(
    prevConfig: AvatarModularConfig,
    nextConfig: AvatarModularConfig,
  ): Promise<{ groundPetChanged: boolean }>;
}

/** A scene-owned pet only; shared GLB geometry remains owned by the model cache. */
export interface PetPreviewBuild {
  group: THREE.Group;
  tick(time: number, delta: number): void;
  detach(): void;
}

/**
 * Assembles the 3D character created in the city for the hexagonal world.
 * Orchestration port of the origin `avatar-preview.html``
 * (applyModularParts, applyCosmetics, attachItems, applyPet + pets).
 */
/* ui-review: 3D avatar and pet procedural material colors (domain 3D scene data, not UI theme tokens) */
@Injectable({ providedIn: 'root' })
export class AvatarModularService {
  private readonly http = inject(HttpGenericService, { optional: true });
  private readonly toast = inject(ToastService, { optional: true });
  private readonly i18n = inject(I18nPort, { optional: true });
  private readonly identity = inject(TokenStoreService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly loader = new GLTFLoader();
  private readonly classCache = new Map<string, GLTF | null>();
  private readonly classPromises = new Map<string, Promise<GLTF | null>>();
  private readonly mixed = new Map<string, THREE.Group | null>();
  private readonly mixedPromises = new Map<string, Promise<THREE.Group | null>>();
  private readonly gearCache = new Map<string, THREE.Group | null>();
  private readonly gearPromises = new Map<string, Promise<THREE.Group | null>>();
  private readonly petsCache = new Map<string, THREE.Group | null>();
  private readonly petPromises = new Map<string, Promise<THREE.Group | null>>();
  private readonly petClips = new Map<string, THREE.AnimationClip[]>();
  private readonly starsCache = new Map<string, THREE.Group | null>();
  private readonly starPromises = new Map<string, Promise<THREE.Group | null>>();
  private readonly faceGeomCache = new Map<string, THREE.BufferGeometry>();
  private readonly legGeomCache = new Map<
    string,
    { pantsGeom: THREE.BufferGeometry; shoesGeom: THREE.BufferGeometry }
  >();
  private bullGltfPromise: Promise<GLTF | null> | null = null;
  private preloadingStarted = false;
  private readonly preloadedCategories = new Set<string>();
  private readonly preloadedSubtabs = new Set<string>();
  private readonly queuedPreloadTasks: (() => Promise<unknown>)[] = [];
  private activePreloadWorkers = 0;
  private readonly MAX_CONCURRENT_PRELOADS = 2;
  protected preloadTaskDelayMs = 0;
  private readonly hatsCache = new Map<
    string,
    { hMesh?: THREE.SkinnedMesh; vMesh?: THREE.SkinnedMesh; bMesh?: THREE.SkinnedMesh }
  >();

  /**
   * Config loaded from the backend: `null` when the student has no avatar yet, `undefined` when
   * there is no answer (the backend failed) and localStorage applies as a cache.
   */
  private readonly remote = signal<AvatarModularConfig | null | undefined>(undefined);
  /** Guards an in-flight load from replacing a newer edit or a newer load. */
  private loadToken = 0;
  /** Pending debounced backend write. */
  private saveTimer: ReturnType<typeof setTimeout> | null = null;
  /** Config waiting for that write, so `flush()` can send it without waiting for the debounce. */
  private pending: AvatarModularConfig | null = null;
  /** Latest local edit, retained until its own upload succeeds. */
  private draft: { key: string; config: AvatarModularConfig } | null = null;
  /** Serializes uploads so an older request cannot overwrite a newer edit on the server. */
  private uploading = false;
  /** Failed uploads in a row for the config being sent; a new edit starts over. */
  private failedUploads = 0;
  /** True while the last avatar could not be uploaded to the backend (it only lives in this browser). */
  readonly saveFailed = signal(false);

  constructor() {
    this.destroyRef.onDestroy(() => {
      if (this.saveTimer) clearTimeout(this.saveTimer);
      this.queuedPreloadTasks.length = 0;
    });
  }

  /** Only a student has a global avatar in Roadmap (`/students/me/avatar`). */
  private ownsGlobalAvatar(): boolean {
    return this.identity.hasAnyRole(['STUDENT']);
  }

  private draftKey(): string | null {
    const userId = this.identity.userId();
    return userId ? `${MODULAR_CONFIG_KEY}_draft:${userId}` : null;
  }

  /** Unconfirmed edits are isolated by account and never inferred from an old shared cache. */
  private readDraft(): AvatarModularConfig | null {
    const key = this.draftKey();
    if (!key) return null;
    if (this.draft?.key === key) return this.draft.config;
    try {
      const raw = localStorage.getItem(key);
      if (!raw) return null;
      const value: unknown = JSON.parse(raw);
      if (!value || typeof value !== 'object' || Array.isArray(value)) return null;
      return sanitizeModularConfig(value);
    } catch {
      return null;
    }
  }

  /**
   * Enqueues background preload tasks with bounded concurrency (max 2 parallel requests)
   * and short delays between tasks, ensuring the browser network pool is never choked
   * and the server is never overloaded.
   */
  private enqueuePreloadTasks(tasks: (() => Promise<unknown>)[], highPriority = false): void {
    if (highPriority) {
      this.queuedPreloadTasks.unshift(...tasks);
    } else {
      this.queuedPreloadTasks.push(...tasks);
    }
    this.pumpPreloadQueue();
  }

  private pumpPreloadQueue(): void {
    while (
      this.activePreloadWorkers < this.MAX_CONCURRENT_PRELOADS &&
      this.queuedPreloadTasks.length > 0
    ) {
      const task = this.queuedPreloadTasks.shift();
      if (!task) break;
      this.activePreloadWorkers++;
      void (async (): Promise<void> => {
        try {
          await task();
        } catch {
          // Failure in background warmup must never throw or disrupt user flows.
        } finally {
          this.activePreloadWorkers--;
          if (this.preloadTaskDelayMs > 0 && this.queuedPreloadTasks.length > 0) {
            setTimeout((): void => {
              this.pumpPreloadQueue();
            }, this.preloadTaskDelayMs);
          } else {
            this.pumpPreloadQueue();
          }
        }
      })();
    }
  }

  /** Awaits until all queued preload tasks have completed. Useful for test suites or full prewarm. */
  async flushPreloadQueue(): Promise<void> {
    while (this.queuedPreloadTasks.length > 0 || this.activePreloadWorkers > 0) {
      this.pumpPreloadQueue();
      await new Promise<void>((resolve): void => {
        setTimeout(resolve, 5);
      });
    }
  }

  /**
   * Pre-warms the core avatar editor assets (all football jerseys / remeras,
   * popular accessories, and base character archetypes) with bounded
   * concurrency (max 2 workers) so as not to saturate network bandwidth or server capacity.
   */
  preloadEditorAssets(): void {
    if (this.preloadingStarted) return;
    this.preloadingStarted = true;

    // 1. High-priority editor targets: all football jerseys (remeras) and most common accessories
    const popularAccessories: (() => Promise<unknown>)[] = [
      (): Promise<unknown> => this.loadMixedGltf('guitar_A.gltf'),
      (): Promise<unknown> => this.loadMixedGltf('guitar_B.gltf'),
      (): Promise<unknown> => this.loadGearGltf('shield_badge.gltf'),
      (): Promise<unknown> => this.loadGearGltf('shield_round.gltf'),
      (): Promise<unknown> => this.loadGearGltf('sword_1handed.gltf'),
      (): Promise<unknown> => this.loadGearGltf('axe_1handed.gltf'),
      (): Promise<unknown> => this.loadGearGltf('bow_withString.gltf'),
      (): Promise<unknown> => this.loadStar('yellow'),
    ];

    // 2. Base character archetypes
    const coreClasses = [
      'Knight',
      'Barbarian',
      'Mage',
      'Ranger',
      'Rogue',
      'Mannequin',
      'Rogue_Hooded',
    ];

    const tasks: (() => Promise<unknown>)[] = [
      ...PRELOAD_JERSEYS.map(
        (cls: string): (() => Promise<unknown>) =>
          (): Promise<unknown> =>
            this.getClass(cls),
      ),
      ...popularAccessories,
      ...coreClasses.map(
        (cls: string): (() => Promise<unknown>) =>
          (): Promise<unknown> =>
            this.getClass(cls),
      ),
    ];

    this.enqueuePreloadTasks(tasks, false);

    // 3. Common pets loaded subsequently in idle queue
    const commonPets = ['fox', 'penguin', 'chicken', 'owl', 'drone', 'robot'];
    const petTasks: (() => Promise<unknown>)[] = commonPets
      .filter((id: string): boolean => Boolean(PET_GLB[id]))
      .map(
        (id: string): (() => Promise<unknown>) =>
          (): Promise<unknown> =>
            this.loadPet(id, 'A'),
      );
    this.enqueuePreloadTasks(petTasks, false);
  }

  private buildBackGearPreloadTasks(): (() => Promise<unknown>)[] {
    return PRELOAD_BACK_GEAR.map(
      (file: string): (() => Promise<unknown>) =>
        (): Promise<unknown> =>
          file.startsWith('guitar_') ? this.loadMixedGltf(file) : this.loadGearGltf(file),
    );
  }

  private buildHandGearPreloadTasks(): (() => Promise<unknown>)[] {
    return PRELOAD_HAND_GEAR.map(
      (file: string): (() => Promise<unknown>) =>
        (): Promise<unknown> =>
          file === 'puzzlecube_complete.gltf' ? this.loadMixedGltf(file) : this.loadGearGltf(file),
    );
  }

  private buildHeadPreloadTasks(): (() => Promise<unknown>)[] {
    return [
      ...PRELOAD_HEAD_STARS.map(
        (color: string): (() => Promise<unknown>) =>
          (): Promise<unknown> =>
            this.loadStar(color),
      ),
      ...PRELOAD_HEAD_FLOWERS.map(
        (file: string): (() => Promise<unknown>) =>
          (): Promise<unknown> =>
            this.loadMixedGltf(file),
      ),
      ...PRELOAD_HEAD_CLASSES.map(
        (cls: string): (() => Promise<unknown>) =>
          (): Promise<unknown> =>
            this.getClass(cls),
      ),
    ];
  }

  /**
   * Warms up assets specific to an editor category when the user focuses or switches tabs,
   * giving on-demand responsiveness without downloading entire catalogues upfront.
   */
  preloadCategory(category: string): void {
    if (this.preloadedCategories.has(category)) return;
    this.preloadedCategories.add(category);

    const tasks: (() => Promise<unknown>)[] = [];

    switch (category) {
      case 'body': {
        tasks.push(
          ...PRELOAD_BODY_CLASSES.map(
            (cls: string): (() => Promise<unknown>) =>
              (): Promise<unknown> =>
                this.getClass(cls),
          ),
        );
        break;
      }
      case 'back': {
        tasks.push(...this.buildBackGearPreloadTasks());
        break;
      }
      case 'hands': {
        tasks.push(...this.buildHandGearPreloadTasks());
        break;
      }
      case 'head': {
        tasks.push(...this.buildHeadPreloadTasks());
        break;
      }
      case 'pet': {
        for (const petId of Object.keys(PET_GLB)) {
          tasks.push((): Promise<unknown> => this.loadPet(petId, 'A'));
        }
        break;
      }
    }

    if (tasks.length > 0) {
      this.enqueuePreloadTasks(tasks, true);
    }
  }

  /**
   * Prioritizes warming up items belonging to a specific subtab (e.g. topStyle / remeras,
   * backItem, rightHandItem) at the front of the queue when that subtab is opened.
   */
  preloadSubtab(subtab: string): void {
    if (this.preloadedSubtabs.has(subtab)) return;
    this.preloadedSubtabs.add(subtab);

    const tasks: (() => Promise<unknown>)[] = [];
    switch (subtab) {
      case 'topStyle': {
        tasks.push(
          ...PRELOAD_JERSEYS.map(
            (j: string): (() => Promise<unknown>) =>
              (): Promise<unknown> =>
                this.getClass(j),
          ),
        );
        break;
      }
      case 'backItem': {
        tasks.push(...this.buildBackGearPreloadTasks());
        break;
      }
      case 'rightHandItem':
      case 'leftHandItem': {
        tasks.push(...this.buildHandGearPreloadTasks());
        break;
      }
      case 'headItem': {
        tasks.push(...this.buildHeadPreloadTasks());
        break;
      }
    }

    if (tasks.length > 0) {
      this.enqueuePreloadTasks(tasks, true);
    }
  }

  /**
   * Preloads a single item on hover or focus so by the time the user clicks,
   * the 3D model is already downloaded or in flight.
   */
  preloadSingleItem(subtab: string, value: string): void {
    if (!value || value === 'none') return;
    const task = this.resolveItemTask(subtab, value);
    if (task) {
      this.enqueuePreloadTasks([task], true);
    }
  }

  private resolveItemTask(subtab: string, value: string): (() => Promise<unknown>) | null {
    if (!value || value === 'none') return null;
    switch (subtab) {
      case 'topStyle':
      case 'characterClass':
      case 'headStyle':
      case 'pantsStyle':
      case 'shoesStyle': {
        const cls = value === 'sneakers' ? 'Rogue' : value;
        return (): Promise<unknown> => this.getClass(cls);
      }
      case 'backItem': {
        if (value === 'guitar') {
          return (): Promise<unknown> => this.loadMixedGltf('guitar_A.gltf');
        }
        if (value.endsWith('.gltf')) {
          if (value.startsWith('guitar_')) {
            return (): Promise<unknown> => this.loadMixedGltf(value);
          }
          return (): Promise<unknown> => this.loadGearGltf(value);
        }
        return null;
      }
      case 'rightHandItem':
      case 'leftHandItem': {
        if (value === 'puzzlecube_complete.gltf') {
          return (): Promise<unknown> => this.loadMixedGltf(value);
        }
        if (value.endsWith('.gltf')) {
          return (): Promise<unknown> => this.loadGearGltf(value);
        }
        return null;
      }
      case 'headItem': {
        if (value === 'helmet') return (): Promise<unknown> => this.getClass('Knight');
        if (value === 'bear_hat') return (): Promise<unknown> => this.getClass('Barbarian');
        if (value === 'skel_helmet')
          return (): Promise<unknown> => this.getClass('Skeleton_Warrior');
        if (value === 'skel_mage_hat')
          return (): Promise<unknown> => this.getClass('Skeleton_Mage');
        if (value === 'skel_hood') return (): Promise<unknown> => this.getClass('Skeleton_Rogue');
        if (value === 'flower_antennae')
          return (): Promise<unknown> => this.loadMixedGltf('flax_flower_A.gltf');
        if (value.startsWith('star_')) return (): Promise<unknown> => this.loadStar('yellow');
        return null;
      }
      case 'pet': {
        return (): Promise<unknown> => this.loadPet(value, 'A');
      }
      default:
        return null;
    }
  }

  /** Config saved by the avatar editor; `null` when the student has no character yet. */
  read(): AvatarModularConfig | null {
    const remote = this.remote();
    return remote === undefined ? readModularConfig() : remote;
  }

  /** Persists the panel config (shared `MODULAR_CONFIG_KEY` cache and the global backend avatar). */
  save(config: AvatarModularConfig): AvatarModularConfig {
    const sanitized = sanitizeModularConfig(config);
    this.loadToken += 1;
    this.remote.set(sanitized);
    const key = this.draftKey();
    this.draft = key ? { key, config: sanitized } : null;
    try {
      if (key) localStorage.setItem(key, JSON.stringify(sanitized));
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify(sanitized));
    } catch {
      /* ignore: without storage the change does not survive refresh */
    }
    this.persist(sanitized);
    return sanitized;
  }

  /**
   * Loads the student's global avatar (#203): one avatar shared by every course and device.
   * Unconfirmed local edits take precedence and are uploaded again on entry. Otherwise the server
   * is the source of truth, with the local cache used only when the backend does not answer.
   */
  async load(): Promise<void> {
    const token = ++this.loadToken;
    const draft = this.readDraft();
    if (draft) {
      this.draft = { key: this.draftKey()!, config: draft };
      this.remote.set(draft);
      this.persist(draft);
      return;
    }
    this.remote.set(undefined);
    if (!this.http) return;
    // The global avatar is the student's (Roadmap answers 403 to staff): a teacher previewing the
    // world keeps the local copy without asking.
    if (!this.ownsGlobalAvatar()) return;
    try {
      const response = await firstValueFrom(
        // Quiet: a failed load falls back to the local cache without bothering the student.
        this.http.get<ApiResponse<{ avatar: Partial<AvatarModularConfig> | null }>>(
          GLOBAL_AVATAR_ENDPOINT,
          { context: skipErrorToast() },
        ),
      );
      if (token !== this.loadToken) return;
      const saved = response.data?.avatar;
      this.remote.set(saved ? sanitizeModularConfig(saved) : null);
    } catch {
      if (token === this.loadToken) this.remote.set(undefined);
    }
  }

  /**
   * Drops every cached scene (character classes, cosmetics, stars, pets and hats).
   */
  resetCaches(): void {
    this.classCache.clear();
    this.classPromises.clear();
    this.mixed.clear();
    this.mixedPromises.clear();
    this.gearCache.clear();
    this.gearPromises.clear();
    this.petsCache.clear();
    this.petPromises.clear();
    this.petClips.clear();
    this.starsCache.clear();
    this.starPromises.clear();
    this.faceGeomCache.clear();
    this.legGeomCache.clear();
    this.hatsCache.clear();
    this.bullGltfPromise = null;
  }

  private persist(config: AvatarModularConfig): void {
    this.pending = config;
    this.failedUploads = 0;
    if (this.saveTimer) clearTimeout(this.saveTimer);
    this.saveTimer = setTimeout(() => this.sendPending(), SAVE_DEBOUNCE_MS);
  }

  /**
   * Uploads the pending avatar now instead of waiting for the debounce. The editor calls it when it
   * closes, so leaving the page (or entering the world right after a change) does not drop the last
   * one while the backend still holds the previous avatar.
   */
  flush(): void {
    if (!this.saveTimer) return;
    clearTimeout(this.saveTimer);
    this.sendPending();
  }

  /** Sends the config `persist()` kept, if any, and clears the pending state. */
  private sendPending(): void {
    this.saveTimer = null;
    if (this.uploading) return;
    const pending = this.pending;
    this.pending = null;
    if (!pending || !this.http || !this.ownsGlobalAvatar()) return;
    const draft = this.draft;
    if (draft && draft.key !== this.draftKey()) return;
    this.uploading = true;
    this.http
      // Quiet: a failed upload is retried and, if it never goes through, `retryUpload` says so
      // once; a toast per attempt would repeat the same failure.
      .put<ApiResponse<{ avatar: AvatarModularConfig }>, { avatar: AvatarModularConfig }>(
        GLOBAL_AVATAR_ENDPOINT,
        { avatar: pending },
        { context: skipErrorToast() },
      )
      .subscribe({
        next: () => {
          this.uploading = false;
          this.failedUploads = 0;
          if (draft && this.draft === draft) {
            try {
              // Another tab may have saved a newer draft while this request was in flight.
              if (localStorage.getItem(draft.key) === JSON.stringify(pending)) {
                localStorage.removeItem(draft.key);
              }
            } catch {
              /* Storage may be unavailable; keep the in-memory avatar. */
            }
            this.draft = null;
          }
          // A newer edit is still waiting: the avatar is not saved until that one goes out.
          if (!this.pending) this.saveFailed.set(false);
          else if (!this.saveTimer) this.sendPending();
        },
        error: () => {
          this.uploading = false;
          if (draft !== this.draft || (draft && draft.key !== this.draftKey())) {
            if (this.pending && !this.saveTimer) this.sendPending();
            return;
          }
          this.retryUpload(pending);
        },
      });
  }

  /**
   * An upload failed: the backend still holds the previous avatar, so the change is retried a few
   * times and, if it never goes through, the student is told. A newer edit replaces the failed one.
   */
  private retryUpload(failed: AvatarModularConfig): void {
    this.saveFailed.set(true);
    this.failedUploads += 1;
    this.pending ??= failed;
    if (this.failedUploads >= MAX_SAVE_ATTEMPTS) {
      this.toast?.error(
        this.i18n?.t('avatarPanel.saveFailedTitle') ?? '',
        this.i18n?.t('avatarPanel.saveFailedDetail'),
      );
      return;
    }
    this.saveTimer ??= setTimeout(() => this.sendPending(), SAVE_RETRY_MS * this.failedUploads);
  }

  /**
   * Applies an archetype by propagating the class to head, torso, pants, shoes, default
   * hair and beard per class - but KEEPS accessories, pet, hands and colors
   * (including the face mask). Same as the city preset: switching archetypes
   * never wipes what was already picked.
   */
  applyArchetype(config: AvatarModularConfig, className: string): AvatarModularConfig {
    const next: AvatarModularConfig = {
      ...config,
      characterClass: className,
      headStyle: className,
      hairStyle: 'default',
      topStyle: className,
      pantsStyle: className,
      shoesStyle: className,
    };
    if (next.beardStyle !== 'mask') {
      next.beardStyle =
        className === 'Barbarian' ? 'long' : className === 'Ranger' ? 'short' : 'none';
    }
    return next;
  }

  /**
   * Applies a head swap (same rule as the city
   * index.html select-head-style): hair back to default + beard per head.
   */
  applyHead(config: AvatarModularConfig, headName: string): AvatarModularConfig {
    const next: AvatarModularConfig = { ...config, headStyle: headName, hairStyle: 'default' };
    if (headName === 'Barbarian') next.beardStyle = 'long';
    else if (headName === 'Ranger') next.beardStyle = 'short';
    return next;
  }

  private getClass(className: string): Promise<GLTF | null> {
    const hit = this.classCache.get(className);
    if (hit !== undefined) return Promise.resolve(hit);
    const existing = this.classPromises.get(className);
    if (existing) return existing;
    const p = (async (): Promise<GLTF | null> => {
      try {
        const gltf = await this.loader.loadAsync(BASE_CHARACTERS + className + '.glb');
        this.classCache.set(className, gltf);
        return gltf;
      } catch {
        return null;
      } finally {
        this.classPromises.delete(className);
      }
    })();
    this.classPromises.set(className, p);
    return p;
  }

  private readonly loadClass: LoadClassFn = className => this.getClass(className);

  private loadMixedGltf(fileName: string): Promise<THREE.Group | null> {
    const hit = this.mixed.get(fileName);
    if (hit !== undefined) return Promise.resolve(hit);
    const existing = this.mixedPromises.get(fileName);
    if (existing) return existing;
    const p = (async (): Promise<THREE.Group | null> => {
      try {
        const gltf = await this.loader.loadAsync(BASE_MIXED + fileName);
        gltf.scene.traverse(c => {
          if ((c as THREE.Mesh).isMesh) c.castShadow = true;
        });
        this.mixed.set(fileName, gltf.scene);
        return gltf.scene;
      } catch {
        return null;
      } finally {
        this.mixedPromises.delete(fileName);
      }
    })();
    this.mixedPromises.set(fileName, p);
    return p;
  }

  private readonly loadMixedScene: LoadSceneFn = async (fileName: string) => {
    const scene = await this.loadMixedGltf(fileName);
    return scene ? scene.clone(true) : null;
  };

  /** Pet GLB fitted to the catalog `targetSize` (cached, cloned per use). */
  private async loadPet(id: string, robotVariant = 'A'): Promise<THREE.Group | null> {
    const def = PET_GLB[id];
    if (!def) return null;
    const key = id === 'robot' ? `${id}|${robotVariant}` : id;
    const hit = this.petsCache.get(key);
    // SkeletonUtils.clone: skinned GLBs collapse with a flat clone().
    if (hit !== undefined) return hit ? (SkeletonUtils.clone(hit) as THREE.Group) : null;

    let p = this.petPromises.get(key);
    if (!p) {
      p = (async (): Promise<THREE.Group | null> => {
        try {
          const gltf = await this.loader.loadAsync(BASE_PETS + def.file);
          const src = gltf.scene;
          this.enhancePetMaterial(id, src, robotVariant);
          const box = new THREE.Box3().setFromObject(src);
          const size = box.getSize(new THREE.Vector3());
          const maxDim = Math.max(size.x, size.y, size.z) || 1;
          const s = def.targetSize / maxDim;
          src.scale.setScalar(s);
          src.traverse(c => {
            if ((c as THREE.Mesh).isMesh) c.castShadow = true;
          });
          // Recomputes bounds with scale applied: ground pets rest their feet at y = 0.
          const fit = new THREE.Box3().setFromObject(src);
          if (def.type === 'ground') src.position.y -= fit.min.y;
          else src.position.sub(fit.getCenter(new THREE.Vector3()));
          // Clips are shared by key (mixers are created per clone, never shared).
          this.petClips.set(key, gltf.animations ?? []);
          this.petsCache.set(key, src);
          return src;
        } catch {
          return null;
        } finally {
          this.petPromises.delete(key);
        }
      })();
      this.petPromises.set(key, p);
    }
    const cachedSrc = await p;
    return cachedSrc ? (SkeletonUtils.clone(cachedSrc) as THREE.Group) : null;
  }

  /**
   * Recolors raw pet GLB materials (raw GLBs ship nearly black): spectral ghost, imp, robot, bull, fox, etc.
   * ui-review: 3D pet mesh material colors (in-game domain data, not UI theme tokens).
   */
  private enhancePetMaterial(id: string, obj: THREE.Object3D, robotVariant = 'A'): void {
    obj.traverse(c => {
      const mesh = c as THREE.Mesh;
      if (!mesh.isMesh || !mesh.material) return;
      const mats = (
        Array.isArray(mesh.material) ? mesh.material : [mesh.material]
      ) as THREE.MeshStandardMaterial[];
      for (const m of mats) {
        if (!m || !('emissive' in m)) continue;
        const name = (m.name || '').toLowerCase();
        const paint = (color: number, emissive: number, intensity: number): void => {
          m.color.setHex(color);
          m.emissive.setHex(emissive);
          m.emissiveIntensity = intensity;
        };
        if (id === 'ghost') {
          if (name.includes('secondary')) {
            paint(0x475569, 0x1e293b, 0.15);
            m.roughness = 0.55;
            m.metalness = 0.12;
            m.transparent = false;
            m.opacity = 1.0;
          } else {
            paint(0xe0f2fe, 0x38bdf8, 0.55);
            m.transparent = true;
            m.opacity = 0.9;
            m.roughness = 0.15;
          }
        } else if (id === 'demon') {
          if (name.includes('white')) paint(0xfef08a, 0xfbbf24, 1.0);
          else if (name.includes('black')) {
            paint(0x27272a, 0x450a0a, 0.2);
            m.roughness = 0.4;
          } else {
            paint(0xef4444, 0x991b1b, 0.4);
            m.roughness = 0.35;
          }
        } else if (id === 'robot') {
          // Variant A blue / Variant B red (matching HUD and city picker).
          const main = robotVariant === 'B' ? 0xef4444 : 0x3b82f6;
          const glow = robotVariant === 'B' ? 0x991b1b : 0x2563eb;
          if (name.includes('main')) {
            paint(main, glow, 0.5);
            m.metalness = 0.75;
            m.roughness = 0.25;
          } else if (name.includes('grey')) {
            m.color.setHex(0xe2e8f0);
            m.metalness = 0.85;
            m.roughness = 0.2;
          } else if (name.includes('black')) {
            m.color.setHex(0x334155);
            m.metalness = 0.6;
            m.roughness = 0.4;
          }
        } else if (id === 'fox') {
          if (name.includes('light')) m.color.setHex(0xffedd5);
          else if (name.includes('main') || name.includes('grey')) m.color.setHex(0xe05615);
          else if (name.includes('black')) m.color.setHex(0x1c1917);
          else if (name.includes('eyes')) m.color.setHex(0x0f172a);
          m.roughness = 0.65;
        } else if (id === 'yeti') {
          if (name.includes('secondary')) {
            paint(0x38bdf8, 0x0284c7, 0.2);
            m.roughness = 0.55;
          } else if (name.includes('teeth') || name.includes('white')) {
            paint(0xffffff, 0xffffff, 0.35);
            m.roughness = 0.4;
          } else if (name.includes('tongue')) {
            paint(0xf472b6, 0x000000, 0);
            m.roughness = 0.5;
          } else if (name.includes('black')) {
            paint(0x1e293b, 0x000000, 0);
          } else {
            paint(0xf8fafc, 0xe2e8f0, 0.2);
            m.roughness = 0.6;
          }
          m.metalness = 0;
        } else if (id === 'cactoro') {
          if (name.includes('secondary')) {
            paint(0xd97706, 0x92400e, 0.15);
            m.roughness = 0.7;
          } else if (name.includes('red')) {
            paint(0xef4444, 0xdc2626, 0.35);
            m.roughness = 0.5;
          } else if (name.includes('white')) {
            paint(0xffffff, 0xffffff, 0.35);
          } else if (name.includes('black')) {
            paint(0x1e293b, 0x000000, 0);
          } else {
            paint(0x22c55e, 0x16a34a, 0.2);
            m.roughness = 0.6;
          }
          m.metalness = 0;
        } else if (id === 'alpaking') {
          if (name.includes('secondary')) {
            paint(0xf472b6, 0xdb2777, 0.2);
            m.roughness = 0.6;
          } else if (name.includes('wings')) {
            paint(0xa5f3fc, 0x38bdf8, 0.4);
            m.roughness = 0.3;
          } else if (name.includes('white')) {
            paint(0xffffff, 0xffffff, 0.35);
          } else if (name.includes('black')) {
            paint(0x1e293b, 0x000000, 0);
          } else {
            paint(0xfef08a, 0xfde047, 0.25);
            m.roughness = 0.55;
          }
          m.metalness = 0;
        } else if (id === 'dragon') {
          if (name.includes('secondary')) {
            paint(0xfde047, 0xeab308, 0.2);
            m.roughness = 0.6;
          } else if (name.includes('horn')) {
            paint(0xfef3c7, 0xfde047, 0.25);
            m.roughness = 0.4;
          } else if (name.includes('white')) {
            paint(0xffffff, 0xffffff, 0.35);
          } else if (name.includes('black')) {
            paint(0x1e293b, 0x000000, 0);
          } else {
            paint(0xf97316, 0xea580c, 0.25);
            m.roughness = 0.5;
          }
          m.metalness = 0;
        } else if (id === 'alien') {
          if (name.includes('secondary')) {
            paint(0x4ade80, 0x22c55e, 0.25);
            m.roughness = 0.55;
          } else if (name.includes('tongue')) {
            paint(0xf472b6, 0x000000, 0);
          } else if (name.includes('white')) {
            paint(0xffffff, 0xffffff, 0.35);
          } else if (name.includes('black')) {
            paint(0x1e293b, 0x000000, 0);
          } else {
            paint(0xa855f7, 0x9333ea, 0.25);
            m.roughness = 0.55;
          }
          m.metalness = 0;
        } else if (id === 'demon_walk') {
          if (name.includes('white')) {
            paint(0xfef08a, 0xfbbf24, 1.0);
          } else if (name.includes('black')) {
            paint(0x27272a, 0x450a0a, 0.2);
            m.roughness = 0.4;
          } else {
            paint(0xef4444, 0x991b1b, 0.4);
            m.roughness = 0.35;
          }
          m.metalness = 0;
        } else if (id === 'ninja') {
          if (name.includes('secondary')) {
            paint(0xd97706, 0xb45309, 0.15);
            m.roughness = 0.6;
          } else if (name.includes('gold')) {
            paint(0xfbbf24, 0xd97706, 0.4);
            m.roughness = 0.3;
            m.metalness = 0.2;
          } else if (name.includes('white')) {
            paint(0xffffff, 0xffffff, 0.4);
          } else if (name.includes('black')) {
            paint(0x18181b, 0x000000, 0);
          } else {
            paint(0x27272a, 0x09090b, 0.1);
            m.roughness = 0.5;
          }
        } else if (id === 'robot_v2') {
          if (name.includes('main2') || name.includes('edge')) {
            paint(0xf1f5f9, 0x94a3b8, 0.1);
            m.metalness = 0.3;
          } else if (name.includes('dark')) {
            paint(0x334155, 0x0f172a, 0.1);
            m.metalness = 0.4;
          } else if (name.includes('eye')) {
            paint(0xef4444, 0xef4444, 1.5);
          } else {
            paint(0xf59e0b, 0xd97706, 0.35);
            m.metalness = 0.35;
            m.roughness = 0.3;
          }
        } else if (id === 'snowman') {
          if (name.includes('orange')) {
            paint(0xf97316, 0xea580c, 0.2);
          } else if (name.includes('brown')) {
            paint(0x92400e, 0x78350f, 0.1);
          } else if (name.includes('black')) {
            paint(0x1e293b, 0x000000, 0);
          } else {
            paint(0xffffff, 0xe0f2fe, 0.25);
            m.roughness = 0.6;
          }
          m.metalness = 0;
        } else if (id === 'penguin') {
          if (name.includes('blue')) {
            paint(0x0284c7, 0x0369a1, 0.2);
          } else if (name.includes('beak')) {
            paint(0xfbbf24, 0xd97706, 0.2);
          } else if (name.includes('white')) {
            paint(0xffffff, 0xffffff, 0.25);
          }
          m.metalness = 0;
        } else if (id === 'zombie') {
          m.metalness = 0;
          m.roughness = 0.75;
          m.emissive.setHex(0x14532d);
          m.emissiveIntensity = 0.12;
        } else if (id === 'ovni') {
          m.metalness = 0.25;
          m.roughness = 0.45;
        } else if (id === 'bat') {
          if (name.includes('eyes')) {
            paint(0xfef08a, 0xfacc15, 0.9);
            m.roughness = 0.2;
          } else if (name.includes('belly')) {
            paint(0xa5b4fc, 0x818cf8, 0.15);
            m.roughness = 0.6;
          } else if (name.includes('nose')) {
            paint(0xf472b6, 0xdb2777, 0.2);
            m.roughness = 0.5;
          } else if (name.includes('black')) {
            paint(0x1e1b4b, 0x000000, 0);
            m.roughness = 0.6;
          } else {
            paint(0x3730a3, 0x1e1b4b, 0.2);
            m.roughness = 0.6;
          }
          m.metalness = 0;
        } else if (id === 'bull') {
          if (name.includes('muzzle')) {
            paint(0xfde68a, 0xfde68a, 0.15);
            m.roughness = 0.6;
          } else if (name.includes('horns')) {
            paint(0xfef08a, 0xfef08a, 0.25);
            m.roughness = 0.4;
          } else if (name.includes('hooves') || name.includes('black')) {
            paint(0x1e293b, 0x000000, 0);
            m.roughness = 0.5;
          } else if (name.includes('white')) {
            paint(0xffffff, 0xffffff, 0.2);
          } else {
            paint(0x78350f, 0x451a03, 0.15);
            m.roughness = 0.65;
          }
          m.metalness = 0;
        } else {
          if (name.includes('white')) paint(0xffffff, 0xffffff, 0.35);
          if (m.metalness > 0.1) m.metalness = 0;
        }
        m.needsUpdate = true;
      }
    });
  }

  /** Ghost fire eyes (port of the mock): glowing embers + aura + PointLight + flicker. */
  private addFireEyes(model: THREE.Group, group: THREE.Group): void {
    let headBone: THREE.Object3D | null = null;
    model.traverse(c => {
      if (c.name === 'Head') headBone = c;
    });
    const flameMat = new THREE.MeshStandardMaterial({
      color: 0x22c55e,
      emissive: 0x10b981,
      emissiveIntensity: 3.5,
      roughness: 0.1,
    });
    const auraMat = new THREE.MeshBasicMaterial({
      color: 0x4ade80,
      transparent: true,
      opacity: 0.7,
    });
    const eyeGroup = new THREE.Group();
    eyeGroup.name = 'ghost_fire_eyes';
    const flames: { core: THREE.Mesh; aura: THREE.Mesh }[] = [];
    for (const side of [-1, 1]) {
      const eyeHolder = new THREE.Group();
      eyeHolder.position.set(side * 0.00198, 0.00535, -0.0003);
      const core = new THREE.Mesh(new THREE.SphereGeometry(0.0008, 12, 10), flameMat);
      core.scale.set(1.0, 1.35, 0.9);
      eyeHolder.add(core);
      const aura = new THREE.Mesh(new THREE.SphereGeometry(0.00115, 10, 8), auraMat);
      aura.scale.set(1.0, 1.45, 0.95);
      eyeHolder.add(aura);
      flames.push({ core, aura });
      eyeGroup.add(eyeHolder);
    }
    const fireLight = new THREE.PointLight(0x22c55e, 1.1, 0.8);
    fireLight.position.set(0, 0.00535, 0.0001);
    eyeGroup.add(fireLight);
    if (headBone) (headBone as THREE.Object3D).add(eyeGroup);
    else {
      eyeGroup.position.set(0, 2.063, 0.581);
      eyeGroup.scale.setScalar(100);
      model.add(eyeGroup);
    }
    group.userData['updateAnim'] = (time: number): void => {
      const flicker = 3.4 + Math.sin(time * 13.5) * 0.8 + Math.sin(time * 28.0) * 0.4;
      flameMat.emissiveIntensity = flicker;
      auraMat.opacity = 0.6 + Math.sin(time * 18.0) * 0.2;
      fireLight.intensity = 0.95 + Math.sin(time * 14.0) * 0.3;
      const sY = 1.0 + Math.sin(time * 19.0) * 0.16;
      for (const f of flames) {
        f.core.scale.y = 1.35 * sY;
        f.aura.scale.y = 1.45 * sY;
      }
    };
  }

  /** Placeholder named `pet_<id>`: the GLB loads asynchronously while the tick runs safely on an empty group. */
  private createGlbPet(id: string, robotVariant = 'A'): THREE.Group {
    const def = PET_GLB[id];
    const group = new THREE.Group();
    group.name = 'pet_' + id;
    group.userData['isGroundPet'] = def.type === 'ground';
    group.userData['petId'] = id;
    group.userData['targetSize'] = def.targetSize;
    const key = id === 'robot' ? `${id}|${robotVariant}` : id;
    void this.loadPet(id, robotVariant).then(model => {
      if (!model || group.children.length) return;
      group.add(model);
      // Per-instance mixer (mock rules): ground walk/idle with cross-fade, flying single loop.
      const clips = this.petClips.get(key) ?? [];
      if (clips.length) {
        const mixer = new THREE.AnimationMixer(model);
        group.userData['mixer'] = mixer;
        const byName = (n: string | null): THREE.AnimationClip | null =>
          clips.find(c => c.name === n) ?? null;
        if (def.type === 'ground') {
          const sel = pickAnimationClip(
            clips.map(c => c.name),
            'ground',
          );
          if (sel && typeof sel !== 'string') {
            const idleClip = sel.idle ? byName(sel.idle) : null;
            const walkClip = sel.walk ? byName(sel.walk) : null;
            const idleAction = idleClip ? mixer.clipAction(idleClip) : null;
            const walkAction = walkClip ? mixer.clipAction(walkClip) : null;
            let current = idleAction;
            idleAction?.play();
            group.userData['setWalking'] = (isWalking: boolean): void => {
              if (idleAction && walkAction && idleAction === walkAction) {
                // Permanent ground crawler: slows down when stopped without ever standing up.
                idleAction.timeScale = isWalking ? 1.0 : 0.35;
                return;
              }
              const target = isWalking && walkAction ? walkAction : idleAction;
              if (target && target !== current) {
                target.reset().fadeIn(0.2).play();
                current?.fadeOut(0.2);
                current = target;
              }
            };
          }
        } else {
          const fly = pickAnimationClip(
            clips.map(c => c.name),
            'flying',
          );
          const clip = typeof fly === 'string' ? byName(fly) : null;
          if (clip) mixer.clipAction(clip).play();
        }
      }
      if (id === 'drone') {
        const rotors: THREE.Object3D[] = [];
        model.traverse(c => {
          if (c.name && /rotor/i.test(c.name)) rotors.push(c);
        });
        group.userData['updateAnim'] = (_t: number, delta: number): void => {
          const dt = delta || 0.016;
          rotors.forEach((r, i) => {
            r.rotation.y += (i % 2 === 0 ? 1 : -1) * dt * 35;
          });
        };
      }
      if (id === 'ghost') this.addFireEyes(model, group);
      if (id === 'ovni') this.addUfoAbduction(model, group);
    });
    return group;
  }

  /**
   * Mounts the translucent green tractor beam and the abducted bull floating beneath the UFO saucer.
   * Includes smooth volumetric vertical fade-out (fading to 0% at the base without a hard edge),
   * high-luminosity additive blending, light pulsation, gentle spin, and cosmic sway.
   */
  private addUfoAbduction(model: THREE.Group, group: THREE.Group): void {
    const beamGroup = new THREE.Group();
    beamGroup.name = 'ovni_tractor_beam';

    // Shader for smooth vertical gradient (fades gradually into the air toward the base)
    const createBeamMaterial = (colorHex: number, baseOpacity: number): THREE.ShaderMaterial => {
      return new THREE.ShaderMaterial({
        uniforms: {
          uColor: { value: new THREE.Color(colorHex) },
          uOpacity: { value: baseOpacity },
        },
        vertexShader: `
          varying vec2 vUv;
          void main() {
            vUv = uv;
            gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
          }
        `,
        fragmentShader: `
          uniform vec3 uColor;
          uniform float uOpacity;
          varying vec2 vUv;
          void main() {
            // vUv.y: 0.0 at the lower base -> 1.0 at the emitter attached to the UFO.
            // Smooth transition: fades to 0 before reaching the lower edge.
            float fade = smoothstep(0.0, 0.85, vUv.y);
            gl_FragColor = vec4(uColor, fade * uOpacity);
          }
        `,
        transparent: true,
        blending: THREE.AdditiveBlending,
        depthWrite: false,
        side: THREE.DoubleSide,
      });
    };

    // Outer cone of alien light gently enveloping the bull (height 0.28m)
    const beamGeom = new THREE.CylinderGeometry(0.045, 0.19, 0.28, 32, 1, true);
    const beamMat = createBeamMaterial(0x4ade80, 0.42);
    const beamMesh = new THREE.Mesh(beamGeom, beamMat);
    beamMesh.position.set(0, -0.18, 0);
    beamGroup.add(beamMesh);

    // Bright inner core (height 0.26m)
    const coreGeom = new THREE.CylinderGeometry(0.018, 0.1, 0.26, 20, 1, true);
    const coreMat = createBeamMaterial(0x86efac, 0.28);
    const coreMesh = new THREE.Mesh(coreGeom, coreMat);
    coreMesh.position.set(0, -0.17, 0);
    beamGroup.add(coreMesh);

    // Point light of the beam centered on the abducted bull
    const beamLight = new THREE.PointLight(0x4ade80, 0.85, 1.2);
    beamLight.position.set(0, -0.15, 0);
    beamGroup.add(beamLight);

    group.add(beamGroup);

    // Bull suspended inside the tractor beam
    const bullHolder = new THREE.Group();
    bullHolder.name = 'abducted_bull';
    bullHolder.position.set(0, -0.15, 0);
    group.add(bullHolder);

    this.bullGltfPromise ??= this.loader
      .loadAsync(BASE_PETS + 'bull.glb')
      .catch((): GLTF | null => {
        this.bullGltfPromise = null;
        return null;
      });
    void this.bullGltfPromise.then(bullGltf => {
      if (!bullGltf) return;
      const bull = SkeletonUtils.clone(bullGltf.scene) as THREE.Group;
      this.enhancePetMaterial('bull', bull);
      const bBox = new THREE.Box3().setFromObject(bull);
      const bSize = bBox.getSize(new THREE.Vector3());
      const bMax = Math.max(bSize.x, bSize.y, bSize.z) || 1;
      // Miniature comedic proportion (0.11m)
      const targetBullSize = 0.11;
      bull.scale.setScalar(targetBullSize / bMax);
      bull.traverse(c => {
        if ((c as THREE.Mesh).isMesh) {
          c.castShadow = true;
          c.receiveShadow = false;
        }
      });
      const fitB = new THREE.Box3().setFromObject(bull);
      bull.position.sub(fitB.getCenter(new THREE.Vector3()));
      bullHolder.add(bull);

      if (bullGltf.animations?.length) {
        const bMixer = new THREE.AnimationMixer(bull);
        const floatClip = bullGltf.animations.find(a => /jump|gallop|idle/i.test(a.name));
        if (floatClip) {
          const act = bMixer.clipAction(floatClip);
          act.timeScale = 0.75;
          act.play();
        }
        bullHolder.userData['mixer'] = bMixer;
      }
    });

    group.userData['updateAnim'] = (time: number, dt: number): void => {
      // Smooth saucer rotation
      model.rotation.y += dt * 2.2;

      // Tractor beam pulsation
      const pulse = Math.sin(time * 3.5);
      beamMat.uniforms['uOpacity'].value = 0.42 + pulse * 0.1;
      coreMat.uniforms['uOpacity'].value = 0.28 + pulse * 0.06;
      beamLight.intensity = 0.85 + pulse * 0.25;

      // Comedic animation of the abducted bull (slow spin, sway, and levitation)
      bullHolder.rotation.y += dt * 0.85;
      bullHolder.rotation.z = Math.sin(time * 2.2) * 0.14;
      bullHolder.rotation.x = Math.sin(time * 1.7 + 0.8) * 0.09;
      bullHolder.position.y = -0.15 + Math.sin(time * 2.8) * 0.015;
      (bullHolder.userData['mixer'] as THREE.AnimationMixer | undefined)?.update(dt);
    };
  }

  private loadStar(color: string): Promise<THREE.Group | null> {
    const hit = this.starsCache.get(color);
    if (hit !== undefined) return Promise.resolve(hit);
    const existing = this.starPromises.get(color);
    if (existing) return existing;
    const p = (async (): Promise<THREE.Group | null> => {
      try {
        const gltf = await this.loader.loadAsync(BASE_STARS + 'star_' + color + '.gltf');
        gltf.scene.traverse(c => {
          if ((c as THREE.Mesh).isMesh) c.castShadow = true;
        });
        this.starsCache.set(color, gltf.scene);
        return gltf.scene;
      } catch {
        return null;
      } finally {
        this.starPromises.delete(color);
      }
    })();
    this.starPromises.set(color, p);
    return p;
  }

  private readonly loadStarScene: LoadSceneFn = async (fileName: string) => {
    const color = fileName.replace(/^star_/, '').replace(/\.gltf$/, '');
    const scene = await this.loadStar(color);
    return scene ? scene.clone(true) : null;
  };

  /** Reuse the equipped pet and its variants without downloading the character's body or clothing. */
  buildPetPreview(config: AvatarModularConfig): PetPreviewBuild {
    const origin = new THREE.Group();
    const group = new THREE.Group();
    const rgb = new Set<THREE.Object3D>();
    const assembled = this.applyPet(origin, config, rgb, 2.15);
    const pet = assembled.ground ?? origin.children[0];
    if (pet) group.add(pet);
    return {
      group,
      tick: (time, delta): void => {
        assembled.tick(time, delta);
        // A dashboard pet idles in place rather than following an invisible character's orbit.
        pet?.position.set(0, 0, 0);
        pet?.rotation.set(0, 0, 0);
        for (const object of rgb) (object.userData['updateRGB'] as RgbTick | undefined)?.(time);
      },
      detach: (): void => {
        group.clear();
        rgb.clear();
      },
    };
  }

  async buildAvatar(config: AvatarModularConfig): Promise<AvatarBuild> {
    const rgb = new Set<THREE.Object3D>();
    const topClass = config.topStyle || config.characterClass || 'Knight';
    const base = await this.getClass(topClass);
    const group = new THREE.Group();
    group.name = 'modular_player';
    // Preview/city composition: the body runs at 0.32 and the pet unscaled.
    // The world normalizes by baseHeight, so the pet/character ratio matches.
    let baseHeight = 0;
    // Without a base model there is no body to hide in first person.
    let body = group;
    if (base) {
      const model = SkeletonUtils.clone(base.scene) as THREE.Group;
      model.scale.setScalar(0.32);
      await this.applyModularParts(model, config);
      await this.applyCosmetics(model, config, rgb);
      await this.attachItems(model, config, rgb);
      group.add(model);
      body = model;
      baseHeight = new THREE.Box3().setFromObject(model).getSize(new THREE.Vector3()).y;
    }
    let currentPet = this.applyPet(group, config, rgb, baseHeight);

    const tick = (t: number, dt: number, groundMotion?: GroundPetMotion): void => {
      for (const o of rgb) {
        if (!o.parent) {
          rgb.delete(o);
          continue;
        }
        (o.userData['updateRGB'] as RgbTick)(t);
      }
      currentPet.tick(t, dt, groundMotion);
    };

    let modularGen = 0;
    let cosmeticsGen = 0;
    let handsGen = 0;
    let petGen = 0;
    const buildResult: AvatarBuild = {
      group,
      body,
      baseHeight,
      groundPet: currentPet.ground,
      tick,
      detach: (): void => {
        modularGen++;
        cosmeticsGen++;
        handsGen++;
        petGen++;
        currentPet.ground?.parent?.remove(currentPet.ground);
        rgb.clear();
      },
      updateInPlace: async (
        prev: AvatarModularConfig,
        next: AvatarModularConfig,
      ): Promise<{ groundPetChanged: boolean }> => {
        const modularChanged =
          prev.headStyle !== next.headStyle ||
          prev.hairStyle !== next.hairStyle ||
          prev.hairColor !== next.hairColor ||
          prev.beardStyle !== next.beardStyle ||
          prev.beardColor !== next.beardColor ||
          prev.pantsStyle !== next.pantsStyle ||
          prev.shoesStyle !== next.shoesStyle ||
          prev.shoesColor !== next.shoesColor;

        const cosmeticsChanged =
          modularChanged ||
          prev.headItem !== next.headItem ||
          prev.backItem !== next.backItem ||
          prev.backpackColor !== next.backpackColor ||
          prev.guitarColor !== next.guitarColor ||
          prev.starOrbitColor !== next.starOrbitColor;

        const handsChanged =
          prev.rightHandItem !== next.rightHandItem || prev.leftHandItem !== next.leftHandItem;

        const petChanged =
          prev.pet !== next.pet ||
          prev.robotVariant !== next.robotVariant ||
          prev.chickenVariant !== next.chickenVariant;

        let groundPetChanged = false;
        let myPetGen = petGen;
        if (petChanged) {
          myPetGen = ++petGen;
          groundPetChanged = true;
          const oldFlying: THREE.Object3D[] = [];
          group.children.forEach(c => {
            if (c !== body && c.name?.startsWith('pet_')) oldFlying.push(c);
          });
          oldFlying.forEach(c => group.remove(c));
          currentPet.ground?.parent?.remove(currentPet.ground);
          currentPet = this.applyPet(group, next, rgb, baseHeight);
          buildResult.groundPet = currentPet.ground;
        }

        const updates: Promise<void>[] = [];

        if (modularChanged && body !== group) {
          const myModularGen = ++modularGen;
          const isStale = (): boolean => myModularGen !== modularGen;
          updates.push(this.applyModularParts(body, next, isStale));
        }
        if (cosmeticsChanged && body !== group) {
          const myCosmeticsGen = ++cosmeticsGen;
          const isStale = (): boolean => myCosmeticsGen !== cosmeticsGen;
          updates.push(this.applyCosmetics(body, next, rgb, isStale));
        }
        if (handsChanged && body !== group) {
          const myHandsGen = ++handsGen;
          const isStale = (): boolean => myHandsGen !== handsGen;
          updates.push(this.attachItems(body, next, rgb, isStale));
        }

        if (updates.length > 0) {
          await Promise.all(updates);
        }

        if (modularChanged || cosmeticsChanged || handsChanged) {
          body.traverse(c => {
            if (c instanceof THREE.Mesh) {
              c.castShadow = true;
              c.receiveShadow = true;
              const mats = Array.isArray(c.material) ? c.material : [c.material];
              mats.forEach(m => {
                if (m instanceof THREE.MeshStandardMaterial) m.roughness = 0.65;
              });
            }
          });
        }

        return { groundPetChanged: groundPetChanged && myPetGen === petGen };
      },
    };
    return buildResult;
  }

  private getRigAndSkin(
    model: THREE.Group,
  ): { rig: THREE.Object3D; skin: THREE.SkinnedMesh } | null {
    const rig = model.getObjectByName('Rig_Medium') ?? model.getObjectByName('Rig');
    let skin: THREE.SkinnedMesh | null = null;
    model.traverse(c => {
      if ((c as THREE.SkinnedMesh).isSkinnedMesh && !skin) skin = c as THREE.SkinnedMesh;
    });
    if (!rig || !skin) return null;
    return { rig, skin };
  }

  private async applyModularParts(
    model: THREE.Group,
    config: AvatarModularConfig,
    isStale?: () => boolean,
  ): Promise<void> {
    const found = this.getRigAndSkin(model);
    if (!found) return;
    const { rig: targetRig, skin: targetSkin } = found;
    const mounter = createAvatarMounter(className => this.loadClass(className));

    // 1. Clean up previous modular parts
    const removeModularParts = (parent: THREE.Object3D): void => {
      const toRemove: THREE.Object3D[] = [];
      parent.children.forEach(c => {
        if (c.name?.startsWith('modular_')) toRemove.push(c);
      });
      toRemove.forEach(c => parent.remove(c));
    };
    removeModularParts(targetRig);
    const headBone = model.getObjectByName('head');
    if (headBone) removeModularParts(headBone);

    // 2. Hide original base head and leg meshes
    model.traverse(c => {
      if ((c as THREE.Mesh).isMesh) {
        if (isHeadMesh(c.name)) c.visible = false;
        if (c.name.includes('Leg')) c.visible = false;
      }
    });

    // 3. Modular head, hair, and face cosmetic
    const headClass = config.headStyle || config.characterClass || 'Knight';
    const beardType =
      config.beardStyle ??
      (headClass === 'Barbarian' ? 'long' : headClass === 'Ranger' ? 'short' : 'none');
    const hairType = config.hairStyle || 'default';

    let effectiveHeadClass: string;
    let shouldMountSeparateBeard: boolean;
    const wantMask = beardType === 'mask';
    const isHoodedNative = headClass === 'Rogue_Hooded';
    const shouldMountMask = wantMask && !isHoodedNative;

    if (wantMask) {
      effectiveHeadClass = headClass;
      shouldMountSeparateBeard = false;
    } else if (headClass === 'Barbarian') {
      if (beardType === 'long') {
        effectiveHeadClass = 'Barbarian';
        shouldMountSeparateBeard = true;
      } else {
        effectiveHeadClass = 'Knight';
        shouldMountSeparateBeard = beardType === 'short';
      }
    } else if (headClass === 'Ranger') {
      if (beardType === 'short') {
        effectiveHeadClass = 'Ranger';
        shouldMountSeparateBeard = true;
      } else {
        effectiveHeadClass = 'Knight';
        shouldMountSeparateBeard = beardType === 'long';
      }
    } else {
      effectiveHeadClass = headClass;
      shouldMountSeparateBeard = beardType === 'long' || beardType === 'short';
    }

    const hasCustomHairColor = (config.hairColor || '#ffffff').toLowerCase() !== '#ffffff';
    const shouldTintDefaultHair =
      hairType === 'default' &&
      hasCustomHairColor &&
      ['Knight', 'Mage', 'Ranger', 'Rogue'].includes(effectiveHeadClass);
    const effectiveHairType = shouldTintDefaultHair ? effectiveHeadClass.toLowerCase() : hairType;

    const hairedStyles = ['mage', 'ranger', 'knight', 'rogue'];
    const trimBangs =
      hairedStyles.includes(effectiveHairType) &&
      effectiveHairType !== effectiveHeadClass.toLowerCase();
    const stretchForehead = effectiveHairType !== 'default';

    const headGltf = await this.getClass(effectiveHeadClass);
    if (isStale?.()) return;
    if (headGltf) {
      if (effectiveHeadClass === 'Rogue_Hooded') {
        const origHead = headGltf.scene.getObjectByName('RogueHooded_Head') as
          THREE.SkinnedMesh | undefined;
        if (origHead) {
          const remappedHead = remapSkinnedMesh(origHead, targetSkin.skeleton);
          remappedHead.name = 'modular_head';
          targetRig.add(remappedHead);
        }
        const origMask = headGltf.scene.getObjectByName('RogueHooded_Mask') as
          THREE.SkinnedMesh | undefined;
        if (origMask) {
          const remappedMask = remapSkinnedMesh(origMask, targetSkin.skeleton);
          remappedMask.name = 'modular_head_mask';
          targetRig.add(remappedMask);
        }
      } else if (effectiveHeadClass === 'Mannequin') {
        const origHead = headGltf.scene.getObjectByName('Mannequin_Medium_Head') as
          THREE.SkinnedMesh | undefined;
        if (origHead) {
          const remappedHead = remapSkinnedMesh(origHead, targetSkin.skeleton);
          remappedHead.name = 'modular_head';
          // Mannequin head proportional adjustment (pivoting at the base of the neck).
          const pos = remappedHead.geometry.attributes['position'] as THREE.BufferAttribute;
          const pivotY = 1.2414;
          const scale = 0.87;
          for (let i = 0; i < pos.count; i++) {
            pos.setX(i, pos.getX(i) * scale);
            pos.setY(i, pivotY + (pos.getY(i) - pivotY) * scale);
            pos.setZ(i, pos.getZ(i) * scale);
          }
          pos.needsUpdate = true;
          remappedHead.geometry.computeVertexNormals();
          remappedHead.geometry.computeBoundingBox();
          remappedHead.geometry.computeBoundingSphere();
          targetRig.add(remappedHead);
        }
      } else if (effectiveHeadClass.startsWith('Skeleton_')) {
        let skullName = `${effectiveHeadClass}_Head`;
        if (effectiveHeadClass === 'Skeleton_Mage') skullName = 'Skeleton_Mage_Skull';
        [`${skullName}`, `${effectiveHeadClass}_Jaw`, `${effectiveHeadClass}_Eyes`].forEach(
          (partName, idx) => {
            const origPart = headGltf.scene.getObjectByName(partName) as
              THREE.SkinnedMesh | undefined;
            if (origPart) {
              const remappedPart = remapSkinnedMesh(origPart, targetSkin.skeleton);
              remappedPart.name = `modular_head_part_${idx}`;
              targetRig.add(remappedPart);
            }
          },
        );
        let innateHatName: string | null = null;
        if (effectiveHeadClass === 'Skeleton_Warrior') innateHatName = 'Skeleton_Warrior_Helmet';
        else if (effectiveHeadClass === 'Skeleton_Mage') innateHatName = 'Skeleton_Mage_Hat';
        else if (effectiveHeadClass === 'Skeleton_Rogue') innateHatName = 'Skeleton_Rogue_Hood';
        if (innateHatName && headBone) {
          const origHat = headGltf.scene.getObjectByName(innateHatName);
          if (origHat) {
            const clonedHat = origHat.clone();
            clonedHat.name = 'modular_head_hat';
            clonedHat.visible = !config.headItem || config.headItem === 'none';
            if (innateHatName === 'Skeleton_Rogue_Hood') clonedHat.scale.multiplyScalar(1.15);
            headBone.add(clonedHat);
          }
        }
      } else {
        const origHead = headGltf.scene.getObjectByName(`${effectiveHeadClass}_Head`) as
          THREE.SkinnedMesh | undefined;
        if (origHead) {
          const headMesh = origHead.clone();
          const isHumanHead = ['Knight', 'Barbarian', 'Mage', 'Ranger', 'Rogue'].includes(
            effectiveHeadClass,
          );
          if (isHumanHead && effectiveHairType !== 'default') {
            const faceCacheKey = `${effectiveHeadClass}|${trimBangs ? 1 : 0}|${stretchForehead ? 1 : 0}`;
            let cachedFaceGeom = this.faceGeomCache.get(faceCacheKey);
            if (!cachedFaceGeom) {
              cachedFaceGeom = extractFaceGeometry(
                origHead,
                effectiveHeadClass,
                false,
                trimBangs,
                stretchForehead,
              );
              this.faceGeomCache.set(faceCacheKey, cachedFaceGeom);
            }
            headMesh.geometry = cachedFaceGeom;
          }
          const remappedHead = remapSkinnedMesh(headMesh, targetSkin.skeleton);
          remappedHead.name = 'modular_head';
          targetRig.add(remappedHead);
        }
      }
    }

    if (effectiveHairType !== 'default') {
      await mounter.mountHair(
        targetRig,
        targetSkin,
        effectiveHairType,
        effectiveHeadClass,
        trimBangs,
        config.hairColor || '#ffffff',
      );
      if (isStale?.()) return;
    }
    if (shouldMountSeparateBeard) {
      await mounter.mountBeard(targetRig, targetSkin, beardType, config.beardColor || '#ffffff');
      if (isStale?.()) return;
    }
    if (shouldMountMask) {
      await mounter.mountMask(targetRig, targetSkin, config.beardColor || '#ffffff');
      if (isStale?.()) return;
    }

    const getCachedLegSplit = (
      legClass: string,
      side: string,
      origLeg: THREE.SkinnedMesh,
    ): { pantsGeom: THREE.BufferGeometry; shoesGeom: THREE.BufferGeometry } => {
      const key = `${legClass}|${side}`;
      let hit = this.legGeomCache.get(key);
      if (!hit) {
        hit = splitLegGeometry(origLeg, 0.15);
        this.legGeomCache.set(key, hit);
      }
      return hit;
    };

    // 4. Modular pants
    const pantsClass = config.pantsStyle || config.characterClass || 'Knight';
    const pantsGltf = await this.getClass(pantsClass);
    if (isStale?.()) return;
    if (pantsGltf) {
      for (const side of ['Left', 'Right']) {
        let legName = `${pantsClass}_Leg${side}`;
        if (pantsClass === 'Rogue_Hooded') legName = `RogueHooded_Leg${side}`;
        if (pantsClass === 'Mannequin') legName = `Mannequin_Medium_Leg${side}`;
        const origLeg = pantsGltf.scene.getObjectByName(legName) as THREE.SkinnedMesh | undefined;
        if (origLeg) {
          const { pantsGeom } = getCachedLegSplit(pantsClass, side, origLeg);
          const pMesh = origLeg.clone();
          pMesh.geometry = pantsGeom;
          const remappedPants = remapSkinnedMesh(pMesh, targetSkin.skeleton);
          remappedPants.name = `modular_pants_${side.toLowerCase()}`;
          targetRig.add(remappedPants);
        }
      }
    }

    // 5. Modular shoes
    const isSneakers = config.shoesStyle === 'sneakers';
    const shoesClass = isSneakers
      ? 'Rogue'
      : config.shoesStyle || config.characterClass || 'Knight';
    const shoesGltf = await this.getClass(shoesClass);
    if (isStale?.()) return;
    if (shoesGltf) {
      for (const side of ['Left', 'Right']) {
        let legName = `${shoesClass}_Leg${side}`;
        if (shoesClass === 'Rogue_Hooded') legName = `RogueHooded_Leg${side}`;
        if (shoesClass === 'Mannequin') legName = `Mannequin_Medium_Leg${side}`;
        const origLeg = shoesGltf.scene.getObjectByName(legName) as THREE.SkinnedMesh | undefined;
        if (origLeg) {
          const { shoesGeom } = getCachedLegSplit(shoesClass, side, origLeg);
          const sMesh = origLeg.clone();
          sMesh.geometry = isSneakers || config.shoesColor ? shoesGeom.clone() : shoesGeom;
          const remappedShoes = remapSkinnedMesh(sMesh, targetSkin.skeleton);
          remappedShoes.name = `modular_shoes_${side.toLowerCase()}`;
          if (isSneakers || config.shoesColor) {
            applyShoesTint(remappedShoes, config.shoesColor || '#ffffff');
          }
          targetRig.add(remappedShoes);
        }
      }
    }
  }

  private async getSharedHat(
    type: 'helmet' | 'bear_hat',
    model: THREE.Group,
  ): Promise<THREE.Group | null> {
    const found = this.getRigAndSkin(model);
    if (!found) return null;
    const { skin: targetSkin } = found;

    const scaleGeometry = (
      mesh: THREE.SkinnedMesh,
      s: number,
      originY: number,
      originZ: number,
    ): THREE.SkinnedMesh => {
      const g = mesh.geometry.clone();
      const pos = g.attributes['position'] as THREE.BufferAttribute;
      for (let i = 0; i < pos.count; i++) {
        pos.setXYZ(
          i,
          pos.getX(i) * s,
          originY + (pos.getY(i) - originY) * s,
          originZ + (pos.getZ(i) - originZ) * s,
        );
      }
      pos.needsUpdate = true;
      g.computeVertexNormals();
      const cloned = mesh.clone();
      cloned.geometry = g;
      return cloned;
    };

    if (type === 'helmet') {
      let hit = this.hatsCache.get('helmet');
      if (!hit) {
        const gltf = await this.getClass('Knight');
        const hMesh = gltf?.scene.getObjectByName('Knight_Helmet') as THREE.SkinnedMesh | undefined;
        const vMesh = gltf?.scene.getObjectByName('Knight_HelmetVisor') as
          THREE.SkinnedMesh | undefined;
        if (!hMesh || !vMesh) return null;
        hit = {
          hMesh: scaleGeometry(hMesh, 1.1, 1.68, 0.04),
          vMesh: scaleGeometry(vMesh, 1.1, 1.68, 0.04),
        };
        this.hatsCache.set('helmet', hit);
      }
      const group = new THREE.Group();
      group.name = 'custom_shared_hat';
      if (hit.hMesh) group.add(remapSkinnedMesh(hit.hMesh, targetSkin.skeleton));
      if (hit.vMesh) group.add(remapSkinnedMesh(hit.vMesh, targetSkin.skeleton));
      return group;
    }
    let hit = this.hatsCache.get('bear_hat');
    if (!hit) {
      const gltf = await this.getClass('Barbarian');
      const bMesh = gltf?.scene.getObjectByName('Barbarian_BearHat') as
        THREE.SkinnedMesh | undefined;
      if (!bMesh) return null;
      hit = { bMesh: scaleGeometry(bMesh, 1.15, 1.72, 0.05) };
      this.hatsCache.set('bear_hat', hit);
    }
    const group = new THREE.Group();
    group.name = 'custom_shared_hat';
    if (hit.bMesh) group.add(remapSkinnedMesh(hit.bMesh, targetSkin.skeleton));
    return group;
  }

  private async applyCosmetics(
    model: THREE.Group,
    config: AvatarModularConfig,
    rgb: Set<THREE.Object3D>,
    isStale?: () => boolean,
  ): Promise<void> {
    const rig = model.getObjectByName('Rig_Medium') ?? model.getObjectByName('Rig');
    if (rig) {
      const oldShared = rig.getObjectByName('custom_shared_hat');
      if (oldShared) rig.remove(oldShared);
    }

    // Base mesh visibility: heads are always hidden; glTF base capes are hidden
    // to make way for the universal procedural cape on the chest bone
    // (helmet and bear hat are mounted via getSharedHat with scaled geometry).
    model.traverse(child => {
      if ((child as THREE.Mesh).isMesh && !child.name.startsWith('modular_')) {
        if (child.name.includes('Cape') || child.name.includes('Cloak')) {
          child.visible = false;
        } else if (isHeadMesh(child.name)) {
          child.visible = false;
        }
      }
    });

    if (config.headItem === 'helmet' || config.headItem === 'bear_hat') {
      const requestedItem = config.headItem;
      const isMannequin =
        config.headStyle === 'Mannequin' ||
        (!config.headStyle && config.characterClass === 'Mannequin');
      const sharedHat = await this.getSharedHat(requestedItem, model);
      if (isStale?.()) return;
      if (sharedHat && config.headItem === requestedItem) {
        const currentRig = model.getObjectByName('Rig_Medium') ?? model.getObjectByName('Rig');
        if (currentRig) {
          const old = currentRig.getObjectByName('custom_shared_hat');
          if (old) currentRig.remove(old);
          if (isMannequin) sharedHat.scale.multiplyScalar(0.87);
          currentRig.add(sharedHat);
        }
      }
    }

    const isMannequinConfig = (c: AvatarModularConfig): boolean =>
      c.headStyle === 'Mannequin' || (!c.headStyle && c.characterClass === 'Mannequin');

    const chestBone = model.getObjectByName('chest');
    if (chestBone) {
      const oldBacks = chestBone.children.filter(
        c => c.name === 'custom_back_item' || c.name.startsWith('guitar_'),
      );
      oldBacks.forEach(c => chestBone.remove(c));

      let backObj: THREE.Object3D | null = null;
      if (config.backItem === 'backpack') {
        backObj = createBackpack(config.backpackColor || '#2563eb');
        backObj.scale.setScalar(1.45);
        backObj.position.set(0, -0.06, -0.25);
      } else if (config.backItem === 'cape') {
        backObj = createCape((config as unknown as { capeColor?: string }).capeColor ?? '#b91c1c');
        backObj.position.set(0, 0.08, -0.27);
      } else if (config.backItem === 'keyboard_back') {
        backObj = createKeyboardBack();
        backObj.position.set(0, 0.05, -0.27);
      } else if (config.backItem === 'giant_usb' || config.backItem === 'giant_keychain') {
        backObj = createGiantUSB();
        backObj.position.set(0, 0.05, -0.27);
      } else if (typeof config.backItem === 'string' && config.backItem.endsWith('.gltf')) {
        const reqBack = config.backItem;
        const bObj = await this.loadWeapon(reqBack, rgb);
        if (isStale?.()) return;
        if (bObj && config.backItem === reqBack) {
          bObj.name = 'custom_back_item';
          bObj.position.set(0, -0.08, -0.28);
          bObj.rotation.set(0, Math.PI, 0);
          const curChest = model.getObjectByName('chest');
          if (curChest) {
            const curBacks = curChest.children.filter(
              c => c.name === 'custom_back_item' || c.name.startsWith('guitar_'),
            );
            curBacks.forEach(c => curChest.remove(c));
            curChest.add(bObj);
          }
        }
      } else if (config.backItem === 'guitar') {
        // The glTF variants are swapped in the pack (guitar_A is blue, guitar_B is pink): invert mapping.
        const gVar = config.guitarColor === 'B' ? 'A' : 'B';
        const gScene = await this.loadMixedGltf('guitar_' + gVar + '.gltf');
        if (isStale?.()) return;
        if (gScene && config.backItem === 'guitar') {
          const g = gScene.clone(true);
          g.name = 'custom_back_item';
          g.scale.setScalar(1.0);
          g.position.set(-0.4, 0.6, -0.32);
          g.rotation.set(0, Math.PI, -Math.PI / 5);
          const curChest = model.getObjectByName('chest');
          if (curChest) {
            const curBacks = curChest.children.filter(
              c => c.name === 'custom_back_item' || c.name.startsWith('guitar_'),
            );
            curBacks.forEach(c => curChest.remove(c));
            curChest.add(g);
          }
        }
      }
      if (backObj) {
        backObj.name = 'custom_back_item';
        chestBone.add(backObj);
        if (backObj.userData['updateRGB']) rgb.add(backObj);
      }
    }

    const headBone = model.getObjectByName('head');
    if (headBone) {
      const oldHead = headBone.getObjectByName('custom_head_item');
      if (oldHead) headBone.remove(oldHead);

      const innateHat = headBone.getObjectByName('modular_head_hat');
      if (innateHat) innateHat.visible = !config.headItem || config.headItem === 'none';

      let headObj: THREE.Object3D | null = null;
      if (config.headItem === 'headphones') {
        headObj = createGamerHeadphones();
        headObj.position.set(0, 0, 0);
      } else if (config.headItem === 'propeller_hat') {
        headObj = createPropellerHat();
        // +0.10 offset to compensate for vertical flattening (pivots at the origin).
        headObj.position.set(0, 0.4, 0);
      } else if (config.headItem === 'saiyan_scouter') {
        headObj = createSaiyanScouter();
        headObj.position.set(0, 0, 0);
      } else if (config.headItem === 'gamer_glasses') {
        headObj = createGamerGlasses();
        headObj.position.set(0, 0, 0);
      } else if (
        config.headItem === 'star_orbit' ||
        /^star_orbit_(yellow|blue|green|red)$/.test(config.headItem || '')
      ) {
        const legacyMatch = /^star_orbit_(yellow|blue|green|red)$/.exec(
          String(config.headItem || ''),
        );
        headObj = createStarOrbit(
          legacyMatch ? legacyMatch[1] : config.starOrbitColor || 'yellow',
          this.loadStarScene,
        );
        headObj.position.set(0, 0, 0);
      } else if (config.headItem === 'flower_antennae') {
        headObj = createFlowerAntennae(this.loadMixedScene);
        headObj.position.set(0, 0, 0);
      } else if (['skel_helmet', 'skel_mage_hat', 'skel_hood'].includes(config.headItem)) {
        const req = config.headItem;
        const src =
          req === 'skel_helmet'
            ? 'Skeleton_Warrior'
            : req === 'skel_mage_hat'
              ? 'Skeleton_Mage'
              : 'Skeleton_Rogue';
        const mName =
          req === 'skel_helmet'
            ? 'Skeleton_Warrior_Helmet'
            : req === 'skel_mage_hat'
              ? 'Skeleton_Mage_Hat'
              : 'Skeleton_Rogue_Hood';
        const gltf = await this.getClass(src);
        if (isStale?.()) return;
        if (config.headItem === req && gltf) {
          const h = gltf.scene.getObjectByName(mName);
          if (h) {
            headObj = h.clone();
            if (req === 'skel_hood') headObj.scale.multiplyScalar(1.15);
          }
        }
      }
      if (headObj) {
        if (isMannequinConfig(config)) headObj.scale.multiplyScalar(0.87);
        headObj.name = 'custom_head_item';
        headBone.add(headObj);
        if (headObj.userData['updateRGB']) rgb.add(headObj);
      }
    }
  }

  private loadGearGltf(fileName: string): Promise<THREE.Group | null> {
    const hit = this.gearCache.get(fileName);
    if (hit !== undefined) return Promise.resolve(hit);
    const existing = this.gearPromises.get(fileName);
    if (existing) return existing;
    const p = (async (): Promise<THREE.Group | null> => {
      try {
        const gltf = await this.loader.loadAsync(BASE_GEAR + fileName);
        this.gearCache.set(fileName, gltf.scene);
        return gltf.scene;
      } catch {
        return null;
      } finally {
        this.gearPromises.delete(fileName);
      }
    })();
    this.gearPromises.set(fileName, p);
    return p;
  }

  private async loadWeapon(
    fileName: string,
    rgb: Set<THREE.Object3D>,
  ): Promise<THREE.Object3D | null> {
    if (!fileName || fileName === 'none') return null;
    const RGB = (o: THREE.Object3D): THREE.Object3D => {
      if (o.userData['updateRGB']) rgb.add(o);
      return o;
    };
    if (fileName === 'keyboard_gamer' || fileName.includes('spellbook')) {
      const kb = createGamerKeyboard();
      kb.position.set(0, 0.06, -0.1);
      kb.scale.set(1.15, 1.15, 1.15);
      return RGB(kb);
    }
    if (fileName === 'mouse_gamer') {
      const mouse = createGamingMouse();
      mouse.position.set(0, 0.08, -0.12);
      mouse.scale.set(1.25, 1.25, 1.25);
      return RGB(mouse);
    }
    if (fileName === 'rubber_duck') {
      const duck = createRubberDuck();
      duck.position.set(0, 0.1, -0.12);
      duck.scale.set(1.25, 1.25, 1.25);
      return duck;
    }
    if (fileName === 'mate_argentino') {
      const mate = createMate();
      mate.position.set(0, 0.1, -0.12);
      mate.scale.set(1.25, 1.25, 1.25);
      return mate;
    }
    if (fileName === 'energy_can') {
      const can = createRedBullCan();
      can.position.set(0, 0.08, -0.12);
      can.scale.set(1.25, 1.25, 1.25);
      return can;
    }
    if (fileName === 'pokeball') {
      const poke = createPokeball();
      poke.position.set(0, 0.1, -0.12);
      poke.scale.set(1.25, 1.25, 1.25);
      return poke;
    }
    if (fileName === 'puzzlecube_complete.gltf') {
      const scene = await this.loadMixedGltf(fileName);
      if (!scene) return null;
      const r = scene.clone(true);
      r.scale.setScalar(0.6);
      r.position.set(0, 0.08, -0.05);
      return r;
    }
    const cachedGear = await this.loadGearGltf(fileName);
    return cachedGear ? cachedGear.clone(true) : null;
  }

  /**
   * Resolves the hand attachment slot (`handslotr` / `handslotl`).
   * If the base rig only exposes the raw hand bone (`handr` / `handl`, as in `Mannequin.glb`),
   * synthesizes the missing `handslot` child node with the standard KayKit grip offset and
   * +/-90 deg Z rotation so held weapons point forward (+Y) with the blade edge downward (+X).
   */
  private findHandSlot(model: THREE.Group, side: 'r' | 'l'): THREE.Object3D | null {
    // Three.js GLTFLoader sanitizes dotted node names: 'handslot.r' -> 'handslotr'.
    const slotNames =
      side === 'r'
        ? ['handslotr', 'handslot.r', 'handslot_r']
        : ['handslotl', 'handslot.l', 'handslot_l'];
    for (const name of slotNames) {
      const obj = model.getObjectByName(name);
      if (obj) return obj;
    }
    let found: THREE.Object3D | null = null;
    const slotPattern = new RegExp(`handslot[._-]?${side}$`, 'i');
    model.traverse(node => {
      if (!found && node.name && slotPattern.test(node.name)) {
        found = node;
      }
    });
    if (found) return found;

    const handBoneNames = side === 'r' ? ['handr', 'hand.r'] : ['handl', 'hand.l'];
    for (const boneName of handBoneNames) {
      const handBone = model.getObjectByName(boneName);
      if (handBone) {
        const slot = new THREE.Group();
        slot.name = side === 'r' ? 'handslotr' : 'handslotl';
        slot.position.set(0, 0.096125, -0.0575);
        slot.rotation.set(0, 0, side === 'r' ? Math.PI / 2 : -Math.PI / 2);
        handBone.add(slot);
        return slot;
      }
    }
    return null;
  }

  /**
   * Aligns a loaded hand accessory within the target handslot frame so that:
   * - In `handslotr` (+Y = Forward, +X = Downward, +Z = Outward Right) and
   *   `handslotl` (+Y = Forward, +X = Upward, +Z = Outward Left),
   *   every weapon points forward (`world +Z`) with its cutting edge or lower grip downward (`world -Y`),
   *   and upright items stand vertically (`world +Y`).
   */
  private orientHandItem(item: THREE.Object3D, fileName: string, side: 'r' | 'l'): void {
    if (fileName === 'axe_1handed.gltf') {
      // Single-bit axe blade is modeled on -X; rotate 180 deg around Y in right hand so -X points downward.
      item.rotation.set(0, side === 'r' ? Math.PI : 0, 0);
    } else if (fileName === 'crossbow_1handed.gltf' || fileName === 'Skeleton_Crossbow.gltf') {
      // Crossbow barrel is along +Z and top sight is +Y; align barrel forward (+Y) and sight upward.
      item.rotation.set(-Math.PI / 2, 0, side === 'r' ? Math.PI / 2 : -Math.PI / 2);
    } else if (fileName === 'bow_withString.gltf') {
      // Bow riser faces +X and limbs span Z; align riser forward (+Y) and limbs vertically (+-X).
      item.rotation.set(
        side === 'r' ? -Math.PI / 2 : Math.PI / 2,
        side === 'r' ? -Math.PI / 2 : Math.PI / 2,
        0,
      );
    } else if (fileName === 'mug_full.gltf' || fileName === 'mug_empty.gltf') {
      // Mug top is +Y and handle is +X; align top upward and mug body (-X) forward.
      item.rotation.set(side === 'r' ? Math.PI : 0, 0, side === 'r' ? Math.PI / 2 : -Math.PI / 2);
    } else if (
      fileName === 'smokebomb.gltf' ||
      fileName === 'mate_argentino' ||
      fileName === 'rubber_duck' ||
      fileName === 'energy_can' ||
      fileName === 'pokeball'
    ) {
      // Upright handheld items (top at +Y, front at +Z); keep upright in the palm facing forward.
      item.rotation.set(-Math.PI / 2, 0, side === 'r' ? Math.PI / 2 : -Math.PI / 2);
    } else if (fileName.endsWith('.gltf')) {
      // Blades, staffs, and wands have tip along +Y and sharp edge along +X (or crest along -X).
      // In left handslot (+X = Upward), rotate 180 deg around Y so +X points downward.
      item.rotation.set(0, side === 'l' ? Math.PI : 0, 0);
    }
  }

  private async attachItems(
    model: THREE.Group,
    config: AvatarModularConfig,
    rgb: Set<THREE.Object3D>,
    isStale?: () => boolean,
  ): Promise<void> {
    const rHand = this.findHandSlot(model, 'r');
    const lHand = this.findHandSlot(model, 'l');

    const [rItem, lItem] = await Promise.all([
      config.rightHandItem && config.rightHandItem !== 'none'
        ? this.loadWeapon(config.rightHandItem, rgb)
        : Promise.resolve(null),
      config.leftHandItem && config.leftHandItem !== 'none'
        ? this.loadWeapon(config.leftHandItem, rgb)
        : Promise.resolve(null),
    ]);

    if (isStale?.()) return;

    if (rHand) {
      while (rHand.children.length > 0) rHand.remove(rHand.children[0]);
      if (rItem) {
        this.orientHandItem(rItem, config.rightHandItem, 'r');
        rHand.add(rItem);
      }
    }
    if (lHand) {
      while (lHand.children.length > 0) lHand.remove(lHand.children[0]);
      if (lItem) {
        this.orientHandItem(lItem, config.leftHandItem, 'l');
        lHand.add(lItem);
      }
    }
  }

  private applyPet(
    playerGroup: THREE.Group,
    config: AvatarModularConfig,
    rgb: Set<THREE.Object3D>,
    baseHeight = 0,
  ): {
    ground: THREE.Group | null;
    tick: (t: number, dt: number, motion?: GroundPetMotion) => void;
  } {
    const petType = config.pet || 'none';
    if (petType === 'none') return { ground: null, tick: () => undefined };

    let flyingPet: THREE.Group | null = null;
    let groundPet: THREE.Group | null = null;
    const glb = PET_GLB[petType];
    if (glb) {
      const pet = this.createGlbPet(petType, config.robotVariant || 'A');
      if (glb.type === 'flying') flyingPet = pet;
      else {
        groundPet = pet;
        groundPet.userData['playerRef'] = playerGroup;
      }
    } else if (petType === 'owl') flyingPet = createFlyingOwl();
    else if (petType === 'chicken') {
      groundPet = createGroundChicken(this.loadMixedScene, config.chickenVariant || 'A');
      groundPet.userData['playerRef'] = playerGroup;
      groundPet.userData['targetSize'] = 0.35;
    }
    if (flyingPet) {
      playerGroup.add(flyingPet);
      if (flyingPet.userData['updateRGB']) rgb.add(flyingPet);
    }

    // Radius/height from catalog (mock parity); remaining flight dynamics are preserved.
    const pv = FLIGHT_PROFILES;
    const profiles: Record<
      string,
      {
        speed: number;
        radius: number;
        height: number;
        bob: number;
        bobFreq: number;
        wobble: number;
        bank: number;
        erratic?: boolean;
      }
    > = {
      owl: {
        speed: 1.05,
        radius: pv['owl'].r,
        height: pv['owl'].h,
        bob: 0.07,
        bobFreq: 2.4,
        wobble: 0.14,
        bank: 0.45,
      },
      ghost: {
        speed: 0.8,
        radius: pv['ghost'].r,
        height: pv['ghost'].h,
        bob: 0.09,
        bobFreq: 2.2,
        wobble: 0.18,
        bank: 0.3,
        erratic: true,
      },
      demon: {
        speed: 1.0,
        radius: pv['demon'].r,
        height: pv['demon'].h,
        bob: 0.09,
        bobFreq: 2.6,
        wobble: 0.18,
        bank: 0.35,
      },
      bat: {
        speed: 1.5,
        radius: pv['bat'].r,
        height: pv['bat'].h,
        bob: 0.08,
        bobFreq: 3.4,
        wobble: 0.16,
        bank: 0.55,
      },
      drone: {
        speed: 1.35,
        radius: pv['drone'].r,
        height: pv['drone'].h,
        bob: 0.035,
        bobFreq: 4.2,
        wobble: 0.05,
        bank: 0.35,
      },
      alpaking: {
        speed: 1.0,
        radius: pv['alpaking'].r,
        height: pv['alpaking'].h,
        bob: 0.07,
        bobFreq: 2.3,
        wobble: 0.14,
        bank: 0.35,
      },
      dragon: {
        speed: 1.15,
        radius: pv['dragon'].r,
        height: pv['dragon'].h,
        bob: 0.08,
        bobFreq: 2.8,
        wobble: 0.16,
        bank: 0.4,
      },
      ovni: {
        speed: 1.25,
        radius: pv['ovni']?.r ?? 0.84,
        height: pv['ovni']?.h ?? 2.07,
        bob: 0.05,
        bobFreq: 3.0,
        wobble: 0.07,
        bank: 0.3,
      },
    };

    // Helper vector to convert the world-space orbit position into player-local space.
    const worldVec = new THREE.Vector3();
    const worldScale = new THREE.Vector3();

    const tick = (t: number, dt: number, groundMotion?: GroundPetMotion): void => {
      if (flyingPet) {
        const kind = (flyingPet.name || '').replace('pet_', '') || 'drone';
        const p = profiles[kind] ?? profiles['drone'];
        const ud = flyingPet.userData as Record<string, number>;
        let slow = 1;
        try {
          if (
            typeof window !== 'undefined' &&
            window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches
          )
            slow = 0.4;
        } catch {
          /* noop */
        }

        // Standard reference height (3D Harbor: 2.15m).
        // When scaling the avatar for the map (e.g. ~1.125m) or shop (~3.36m), the orbit
        // scales proportionally to preserve the same relative position above the head.
        playerGroup.getWorldScale(worldScale);
        const sY = worldScale.y || playerGroup.scale.y || 1;
        const refHeight = 2.15;
        const charH = baseHeight > 0 ? baseHeight * sY : refHeight;
        const scaleRatio = charH / refHeight;

        const pRadius = p.radius * scaleRatio;
        const pHeight = p.height * scaleRatio;
        const pBob = p.bob * scaleRatio;
        const pWobble = p.wobble * scaleRatio;

        if (ud['orbitAngle'] === undefined) {
          ud['orbitAngle'] = 0;
          const groundY = playerGroup.position.y;
          ud['prevWX'] = playerGroup.position.x + pRadius;
          ud['prevWY'] = groundY + pHeight;
          ud['prevWZ'] = playerGroup.position.z;
          ud['smoothYaw'] = 0;
          ud['smoothRoll'] = 0;
          ud['smoothPitch'] = 0;
        }
        const step = Math.min(Math.max(dt || 0.016, 0.001), 0.05);
        const drift = 1 + Math.sin(t * 0.5) * 0.18 + Math.sin(t * 0.23 + 1.7) * 0.12;
        ud['orbitAngle'] = ud['orbitAngle'] + step * p.speed * drift * slow;
        const angle = ud['orbitAngle'];
        let r =
          pRadius + Math.sin(t * 0.7) * pWobble * 0.5 + Math.sin(t * 1.3 + 0.8) * pWobble * 0.3;
        if (p.erratic) r += (Math.sin(t * 2.1) * 0.05 + Math.sin(t * 3.7 + 2) * 0.03) * scaleRatio;
        r = Math.max(0.54 * scaleRatio, r);
        // World frame: orbit and heading ignore player rotation so turning does not
        // whip the flying pet around. Applies to drone, owl, bat, and ghost.
        const yawN = playerGroup.rotation.y;
        const wx = playerGroup.position.x + Math.cos(angle) * r;
        const wz = playerGroup.position.z + Math.sin(angle) * r * 0.92;
        const wy =
          playerGroup.position.y +
          pHeight +
          Math.sin(t * p.bobFreq) * pBob +
          Math.sin(t * (p.bobFreq * 2.3) + 1) * pBob * 0.25;
        worldVec.set(wx, wy, wz);
        playerGroup.updateMatrixWorld();
        playerGroup.worldToLocal(worldVec);
        flyingPet.position.copy(worldVec);
        const vx = (wx - ud['prevWX']) / step;
        const vz = (wz - ud['prevWZ']) / step;
        const vy = (wy - ud['prevWY']) / step;
        ud['prevWX'] = wx;
        ud['prevWZ'] = wz;
        ud['prevWY'] = wy;
        const targetYaw = Math.atan2(vx, vz);
        let dy = targetYaw - (ud['smoothYaw'] ?? targetYaw);
        while (dy > Math.PI) dy -= Math.PI * 2;
        while (dy < -Math.PI) dy += Math.PI * 2;
        const k = 1 - Math.exp(-6 * step);
        ud['smoothYaw'] = (ud['smoothYaw'] ?? targetYaw) + dy * k;
        const turnRate = THREE.MathUtils.clamp(dy / Math.max(step, 0.001), -4, 4);
        const targetRoll = THREE.MathUtils.clamp(-turnRate * 0.18 * p.bank * 2.2, -0.5, 0.5) - 0.08;
        const normVy = vy / (scaleRatio || 1);
        const targetPitch = THREE.MathUtils.clamp(-normVy * 0.35, -0.3, 0.3);
        ud['smoothRoll'] = (ud['smoothRoll'] || 0) + (targetRoll - (ud['smoothRoll'] || 0)) * k;
        ud['smoothPitch'] = (ud['smoothPitch'] || 0) + (targetPitch - (ud['smoothPitch'] || 0)) * k;
        // Parent only rotates around Y: subtracting player yaw keeps the heading in world space.
        flyingPet.rotation.set(ud['smoothPitch'], ud['smoothYaw'] - yawN, ud['smoothRoll'], 'YXZ');
        (flyingPet.userData['mixer'] as THREE.AnimationMixer | undefined)?.update(step);
        (flyingPet.userData['updateAnim'] as AnimTick | undefined)?.(t, step);
      }
      if (groundPet) {
        if (groundMotion) {
          const walking = groundMotion(groundPet, t, dt);
          (groundPet.userData['mixer'] as THREE.AnimationMixer | undefined)?.update(
            Math.min(dt, 0.1),
          );
          (groundPet.userData['setWalking'] as ((moving: boolean) => void) | undefined)?.(walking);
        } else this.updateGroundPet(groundPet, t, dt, playerGroup, baseHeight);
      }
    };
    return { ground: groundPet, tick };
  }

  /**
   * Ground pet in world space: follows the player on a diagonal rear flank
   * (RPG companion style) and wanders around when idle.
   * Uses circular 2D (XZ) collision shapes proportional to character scale and pet size;
   * physics gently pushes the pet out and slides it tangentially along the outer boundary
   * so it never clips through the avatar.
   */
  private updateGroundPet(
    obj: THREE.Group,
    time: number,
    delta: number,
    player: THREE.Group,
    baseHeight = 2.15,
  ): void {
    const ud = obj.userData as Record<string, number | undefined>;
    const dt = Math.min(delta, 0.1);
    const ppx = player.position.x;
    const ppz = player.position.z;
    // Ground = player Y elevation (harbor deck: 0.58; hex map / shop: 0).
    const groundY = player.position.y;
    const yaw = player.rotation.y;

    // Character scale factor relative to environment (Harbor 2.15m vs Hex Map ~1.125m)
    const worldScale = new THREE.Vector3();
    player.getWorldScale(worldScale);
    const sY = worldScale.y || player.scale.y || 1;
    const refHeight = 2.15;
    const charH = baseHeight > 0 ? baseHeight * sY : refHeight;
    const scaleRatio = Math.max(0.2, charH / refHeight);

    // 2D XZ collision shapes
    const rPlayer = 0.35 * scaleRatio;
    const targetSize = ud['targetSize']! || 0.4;
    const rPet = (targetSize / 2) * scaleRatio;
    const minSeparation = rPlayer + rPet + 0.05 * scaleRatio;

    // Diagonal rear flank positioning (RPG companion style, ~32 deg behind lateral flank)
    const followDist = Math.max(minSeparation + 0.25 * scaleRatio, 0.85 * scaleRatio);
    const followAngle = yaw + 0.55;
    const vax = ppx - Math.sin(followAngle) * followDist;
    const vaz = ppz - Math.cos(followAngle) * followDist;

    if (ud['groundYaw'] === undefined) {
      ud['groundYaw'] = Math.PI;
      obj.rotation.y = Math.PI;
      obj.position.set(vax + 0.2 * scaleRatio, groundY, vaz + 0.1 * scaleRatio);
      ud['groundHop'] = 0;
      ud['thinkAt'] = 0;
      ud['peckAt'] = time + 3 + Math.random() * 3;
      ud['peckUntil'] = 0;
    }
    if (Math.hypot(obj.position.x - ppx, obj.position.z - ppz) > 8 * scaleRatio) {
      obj.position.set(vax, groundY, vaz);
      ud['tx'] = undefined;
    }

    const LEASH = Math.max(minSeparation * 2.2, 1.6 * scaleRatio);
    const WANDER_R = minSeparation + 0.55 * scaleRatio;
    const distP = Math.hypot(obj.position.x - ppx, obj.position.z - ppz);

    if (ud['lastPpx'] === undefined) {
      ud['lastPpx'] = ppx;
      ud['lastPpz'] = ppz;
      ud['lastMoveAt'] = -10;
      ud['lockStart'] = undefined;
    }
    const playerMoved = Math.hypot(ppx - ud['lastPpx'], ppz - ud['lastPpz']!) > 0.005;
    ud['lastPpx'] = ppx;
    ud['lastPpz'] = ppz;
    if (playerMoved) {
      ud['lockStart'] ??= time;
      ud['lastMoveAt'] = time;
    } else if (time - ud['lastMoveAt']! > 1.0) {
      ud['lockStart'] = undefined;
    }
    const mayWalk = ud['lockStart'] !== undefined && time - ud['lockStart'] >= 2;
    const fresh = ud['lockStart'] === undefined && ud['lastMoveAt'] === -10;

    const hasTarget = ud['tx'] !== undefined;
    const arrived =
      hasTarget &&
      Math.hypot(ud['tx']! - obj.position.x, ud['tz']! - obj.position.z) < 0.08 * scaleRatio;
    if ((!hasTarget || arrived) && time >= ud['thinkAt']!) {
      ud['tx'] = undefined;
      for (let k = 0; k < 6; k++) {
        const a = Math.random() * Math.PI * 2;
        const r = minSeparation + Math.random() * (WANDER_R - minSeparation);
        ud['tx'] = ppx + Math.cos(a) * r;
        ud['tz'] = ppz + Math.sin(a) * r;
        break;
      }
      ud['thinkAt'] = time + 2 + Math.random() * 2;
    }

    let gx = ud['tx']! ?? vax;
    let gz = ud['tz']! ?? vaz;
    let maxSpeed = 0.5 * scaleRatio;
    if (distP > LEASH) {
      gx = vax;
      gz = vaz;
      maxSpeed = 4.5 * scaleRatio;
    }
    const dx = gx - obj.position.x;
    const dz = gz - obj.position.z;
    const dist = Math.hypot(dx, dz);
    const wantWalk = dist > 0.05 * scaleRatio;
    const hopping =
      wantWalk && (fresh || mayWalk || (ud['wasHopping'] === 1 && ud['lockStart'] === undefined));
    ud['wasHopping'] = hopping ? 1 : 0;
    const speed = Math.min(maxSpeed, (0.15 + dist * (maxSpeed > 1 ? 2.5 : 1.5)) * scaleRatio);
    let advanced = false;

    if (hopping) {
      const step = Math.min(dist, speed * dt);
      let moveX = (dx / (dist || 1)) * step;
      let moveZ = (dz / (dist || 1)) * step;

      // Predictive collision detection against player collision shape
      const nextX = obj.position.x + moveX;
      const nextZ = obj.position.z + moveZ;
      const nextDistToPlayer = Math.hypot(nextX - ppx, nextZ - ppz);

      if (nextDistToPlayer < minSeparation) {
        // Normal pointing from player toward pet
        const curDistToPlayer = Math.hypot(obj.position.x - ppx, obj.position.z - ppz);
        const normX =
          curDistToPlayer > 0.001
            ? (obj.position.x - ppx) / curDistToPlayer
            : Math.sin(yaw + Math.PI);
        const normZ =
          curDistToPlayer > 0.001
            ? (obj.position.z - ppz) / curDistToPlayer
            : Math.cos(yaw + Math.PI);

        // Tangential decomposition: slide along the outer boundary
        const dot = moveX * normX + moveZ * normZ;
        if (dot < 0) {
          moveX -= dot * normX;
          moveZ -= dot * normZ;
        }

        // If tangential motion cancels out or is negligible, steer toward the closer side
        if (Math.hypot(moveX, moveZ) < 0.001 * scaleRatio) {
          const dotT1 = dx * -normZ + dz * normX;
          const sign = dotT1 >= 0 ? 1 : -1;
          moveX = sign * -normZ * step;
          moveZ = sign * normX * step;
        }
      }

      obj.position.x += moveX;
      obj.position.z += moveZ;
      advanced = true;

      const targetYaw = Math.atan2(moveX, moveZ);
      let cur = ud['groundYaw'];
      let d = targetYaw - cur;
      while (d > Math.PI) d -= Math.PI * 2;
      while (d < -Math.PI) d += Math.PI * 2;
      cur += d * (1 - Math.exp(-6 * dt));
      ud['groundYaw'] = cur;
      obj.rotation.y = cur;
      ud['groundHop'] = (ud['groundHop']! ?? 0) + step * 22;
    }

    // Strict physics resolution (Player priority):
    // If the player walks into the pet or they overlap, push the pet outside minSeparation
    const finalDist = Math.hypot(obj.position.x - ppx, obj.position.z - ppz);
    if (finalDist < minSeparation) {
      const pNormX =
        finalDist > 0.001 ? (obj.position.x - ppx) / finalDist : Math.sin(yaw + Math.PI);
      const pNormZ =
        finalDist > 0.001 ? (obj.position.z - ppz) / finalDist : Math.cos(yaw + Math.PI);
      obj.position.x = ppx + pNormX * minSeparation;
      obj.position.z = ppz + pNormZ * minSeparation;
    }

    (ud['mixer'] as THREE.AnimationMixer | undefined)?.update(dt);
    (ud['setWalking'] as ((w: boolean) => void) | undefined)?.(advanced);
    obj.position.y = groundY;
    obj.rotation.z = 0;

    if (!advanced && time >= ud['peckAt']!) {
      ud['peckUntil'] = time + 0.6;
      ud['peckAt'] = time + 4 + Math.random() * 3;
    }
    const pecking = !advanced && time < ud['peckUntil']!;
    obj.rotation.x = pecking
      ? Math.sin(((time - (ud['peckUntil']! - 0.6)) / 0.6) * Math.PI) * 0.35
      : 0;
  }
}
