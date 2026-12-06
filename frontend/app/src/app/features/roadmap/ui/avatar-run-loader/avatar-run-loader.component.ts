import {
  afterNextRender,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  inject,
  InjectionToken,
  input,
  signal,
  viewChild,
} from '@angular/core';
import type * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';

import { GenericButton, GenericSpinner } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { LoggerService } from '../../../../core/logger/logger.service';
import { regionThemeOf, type RegionAccent } from '../../domain/region-theme';
import type { Biome as WorldBiome } from '../../domain/world-gen/world-types';
import { AvatarModularService, type AvatarBuild } from '../../engine/avatar-modular.service';
import {
  BASE_CADENCE,
  CHEVRON_COUNT,
  TOP_CADENCE,
  boost,
  chevronsOf,
  decay,
  paceOf,
  sideOfKey,
  type StrideSide,
} from './avatar-run-loader.cadence';
import {
  createAvatarRunRenderer,
  type AvatarRunRenderer,
  type AvatarRunRendererFactory,
} from './avatar-run-loader.renderer';

/** The factory the loader uses. Tests replace it with a fake renderer, so no test needs WebGL. */
export const AVATAR_RUN_RENDERER_FACTORY = new InjectionToken<AvatarRunRendererFactory>(
  'AVATAR_RUN_RENDERER_FACTORY',
  { providedIn: 'root', factory: (): AvatarRunRendererFactory => createAvatarRunRenderer },
);

/** Reads the clips of the movement rig. Tests replace it so no test downloads a GLB. */
export const AVATAR_RUN_CLIPS_LOADER = new InjectionToken<() => Promise<THREE.AnimationClip[]>>(
  'AVATAR_RUN_CLIPS_LOADER',
  { providedIn: 'root', factory: (): (() => Promise<THREE.AnimationClip[]>) => loadRunClips },
);

/**
 * Accent of each world plateau, taken from the region theme of the learning map so the loading
 * screen of a unit is tinted like the unit. Typed as a full record: a new biome fails to compile.
 */
const WORLD_ACCENTS: Record<WorldBiome, RegionAccent> = {
  meadow: regionThemeOf('Forest').accent,
  desert: regionThemeOf('Desert').accent,
  snow: regionThemeOf('Snow').accent,
  lava: regionThemeOf('Nether').accent,
  space: regionThemeOf('Space').accent,
  japan: regionThemeOf('Japan').accent,
  zombie: regionThemeOf('Zombie').accent,
  cemetery: regionThemeOf('Cemetery').accent,
  cyberpunk: regionThemeOf('Cyberpunk').accent,
  pirate: regionThemeOf('pirate').accent,
};

/** Rig of the running clips. Its skeleton matches the avatar classes bone for bone. */
const MOVEMENT_CLIPS_URL = '/assets/roadmap/world/characters/Rig_Medium_MovementBasic.glb';
/** Fallback body: the same one the world uses when the student never opened the avatar editor. */
const FALLBACK_AVATAR_URL = '/assets/roadmap/world/characters/Knight.glb';
/** One frame every 33 ms: the loader draws while the world of the page builds on the same thread. */
const FRAME_INTERVAL = 1 / 30;
/** A build this long stops being "instant": the copy changes instead of repeating `Loading…`. */
const SLOW_AFTER_MS = 8000;
/** How long the "full stride" badge stays on screen, in milliseconds. */
const CELEBRATION_MS = 1800;

/** One loader for the screen: the rig is downloaded once per session, however often it opens. */
const loader = new GLTFLoader();
let runClips: Promise<THREE.AnimationClip[]> | null = null;

/**
 * Clips of the movement rig, cached together with the in-flight request. A failure is not cached:
 * the next entry to a world asks again instead of keeping an empty screen for the session.
 */
function loadRunClips(): Promise<THREE.AnimationClip[]> {
  runClips ??= loader
    .loadAsync(MOVEMENT_CLIPS_URL)
    .then(gltf => gltf.animations)
    .catch((error: unknown) => {
      runClips = null;
      throw error;
    });
  return runClips;
}

/**
 * Loading screen of Adventure Mode: the student's avatar running while the 3D world builds.
 *
 * Self-contained: it loads its own model and clips, so it never depends on the page's asset cache
 * and works the same on its own. It is decorative: the copy below it is what gets announced.
 */
@Component({
  selector: 'app-avatar-run-loader',
  imports: [GenericButton, GenericSpinner, TPipe],
  templateUrl: './avatar-run-loader.component.html',
  styleUrl: './avatar-run-loader.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '[attr.data-accent]': 'accent()',
    '[class.is-bare]': 'bare()',
    'aria-busy': 'true',
  },
})
export class AvatarRunLoaderComponent {
  /** Biome of the section being opened; it tints the stage once the backend answers. */
  readonly biome = input<WorldBiome | undefined>(undefined);

  /** Translation key of the text for the screen that opens, instead of the world's own. */
  readonly label = input<string | undefined>(undefined);

  /**
   * Drops the card around the stage, for screens where the loader floats over a scene of its own
   * (the worlds map and the world of the roadmap). The biome accent still tints the meter and the
   * badge.
   */
  readonly bare = input(false, { transform: booleanAttribute });

  /** Announced text. It is the only status of the screen: the canvas is decorative. */
  protected readonly message = computed(() =>
    this.slow() ? 'hexWorld.worldLoadingSlow' : (this.label() ?? 'hexWorld.worldLoading'),
  );
  protected readonly accent = computed<RegionAccent>(() => WORLD_ACCENTS[this.biome() ?? 'meadow']);
  /** True once the avatar is on screen and the loop is running. */
  protected readonly running = signal(false);
  /** True when the sprint can be played: WebGL, clips and no reduced-motion request. */
  protected readonly controls = signal(false);
  /** Filled steps of the meter, 0 to {@link CHEVRON_COUNT}. */
  protected readonly chevrons = signal(0);
  /** Shown once when the student reaches the top pace. */
  protected readonly maxed = signal(false);
  /** True after {@link SLOW_AFTER_MS}: the copy says the wait is normal instead of repeating itself. */
  protected readonly slow = signal(false);

  /** Fixed slots of the meter, so the template does not build an array every render. */
  protected readonly meterSlots: readonly number[] = Array.from(
    { length: CHEVRON_COUNT },
    (_, index) => index,
  );

  private readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('canvas');
  private readonly avatars = inject(AvatarModularService);
  private readonly createRenderer = inject(AVATAR_RUN_RENDERER_FACTORY);
  private readonly clipsLoader = inject(AVATAR_RUN_CLIPS_LOADER);
  private readonly logger = inject(LoggerService);
  private readonly destroyRef = inject(DestroyRef);

  private renderer: AvatarRunRenderer | null = null;
  private build: AvatarBuild | null = null;
  private frame = 0;
  private lastTime = 0;
  private lastDraw = 0;
  private pendingDelta = 0;
  private startedAt = 0;
  private cadence = BASE_CADENCE;
  private lastSide: StrideSide | null = null;
  private slowTimer: ReturnType<typeof setTimeout> | null = null;
  private maxedTimer: ReturnType<typeof setTimeout> | null = null;
  private destroyed = false;

  constructor() {
    afterNextRender(() => void this.start());
    this.destroyRef.onDestroy(() => this.stop());
  }

  private async start(): Promise<void> {
    this.slowTimer = setTimeout(() => this.slow.set(true), SLOW_AFTER_MS);
    if (!supportsWebgl()) return;
    const canvas = this.canvas().nativeElement;
    try {
      this.renderer = this.createRenderer(canvas);
    } catch (error) {
      this.logger.warn('The loading screen has no WebGL renderer', error);
      return;
    }
    if (this.destroyed) {
      this.renderer.dispose();
      this.renderer = null;
      return;
    }
    this.renderer.onContextLost(() => this.stopDrawing());
    const model = await this.loadAvatar();
    if (this.destroyed || !this.renderer) return;
    if (!model) {
      this.renderer.dispose();
      this.renderer = null;
      return;
    }
    const clips = await this.loadClips();
    if (this.destroyed || !this.renderer) return;
    if (clips.length === 0) {
      // Without a clip the avatar would stand in T-pose: the spinner is the honest fallback.
      this.renderer.dispose();
      this.renderer = null;
      return;
    }
    this.renderer.setAvatar(model, clips);
    this.running.set(true);
    this.startedAt = performance.now() / 1000;
    this.lastTime = this.startedAt;
    this.lastDraw = this.startedAt;
    if (prefersReducedMotion()) {
      // A still frame mid-stride: the screen still shows the avatar, it just does not move or play.
      this.renderer.draw(this.startedAt, 0.42);
      return;
    }
    this.controls.set(true);
    window.addEventListener('keydown', this.onKeyDown);
    this.loop();
  }

  /** The student's avatar when the editor ever saved one, the world's default body otherwise. */
  private async loadAvatar(): Promise<THREE.Object3D | null> {
    const config = this.avatars.read();
    if (config) {
      try {
        // No pet: the loading screen shows the body only, and the pet would cost a second GLB.
        this.build = await this.avatars.buildAvatar({ ...config, pet: 'none' });
        return this.build.body;
      } catch (error) {
        this.logger.warn('Could not assemble the avatar of the loading screen', error);
        this.build = null;
      }
    }
    try {
      const gltf = await loader.loadAsync(FALLBACK_AVATAR_URL);
      return gltf.scene;
    } catch (error) {
      this.logger.warn('Could not load the avatar of the loading screen', error);
      return null;
    }
  }

  private async loadClips(): Promise<readonly THREE.AnimationClip[]> {
    try {
      return await this.clipsLoader();
    } catch (error) {
      this.logger.warn('Could not load the running clips of the loading screen', error);
      return [];
    }
  }

  /**
   * One step of the sprint. Both keys and the on-screen buttons end up here, so the pace behaves
   * the same for a keyboard and for a touch screen.
   */
  protected step(side: StrideSide): void {
    if (!this.controls()) return;
    const next = boost(this.cadence, side, this.lastSide);
    if (!next) return;
    this.cadence = next.cadence;
    this.lastSide = next.lastSide;
    this.syncPace();
    if (next.cadence >= TOP_CADENCE && !this.maxed()) this.celebrate();
  }

  /** Takes the keys of the sprint from the 3D world, which ignores events already handled. */
  private readonly onKeyDown = (event: KeyboardEvent): void => {
    if (!this.controls() || event.repeat || event.ctrlKey || event.altKey || event.metaKey) return;
    if (isTypingTarget(event.target)) return;
    const side = sideOfKey(event.key.toLowerCase());
    if (!side) return;
    event.preventDefault();
    this.step(side);
  };

  /** Pushes the pace to the scene; the meter only wakes change detection when a step lights up. */
  private syncPace(): void {
    const filled = chevronsOf(this.cadence);
    if (filled !== this.chevrons()) this.chevrons.set(filled);
    this.renderer?.setPace(paceOf(this.cadence));
  }

  private celebrate(): void {
    this.maxed.set(true);
    if (this.maxedTimer !== null) clearTimeout(this.maxedTimer);
    this.maxedTimer = setTimeout(() => this.maxed.set(false), CELEBRATION_MS);
  }

  private loop(): void {
    const step = (): void => {
      if (this.destroyed || !this.renderer) return;
      const now = performance.now() / 1000;
      const delta = Math.min(now - this.lastTime, 0.1);
      this.lastTime = now;
      // The sprint fades by itself, so the avatar slows down when nobody is playing.
      this.cadence = decay(this.cadence, delta);
      this.syncPace();
      this.pendingDelta += delta;
      if (now - this.lastDraw >= FRAME_INTERVAL) {
        this.renderer.draw(now - this.startedAt, this.pendingDelta);
        this.pendingDelta = 0;
        this.lastDraw = now;
      }
      this.frame = requestAnimationFrame(step);
    };
    this.frame = requestAnimationFrame(step);
  }

  /** Drops the loop and the stage: a lost context must not leave a dead canvas on screen. */
  private stopDrawing(): void {
    if (this.frame) cancelAnimationFrame(this.frame);
    this.frame = 0;
    this.running.set(false);
    this.controls.set(false);
    window.removeEventListener('keydown', this.onKeyDown);
    this.renderer?.dispose();
    this.renderer = null;
  }

  private stop(): void {
    this.destroyed = true;
    if (this.slowTimer !== null) clearTimeout(this.slowTimer);
    if (this.maxedTimer !== null) clearTimeout(this.maxedTimer);
    window.removeEventListener('keydown', this.onKeyDown);
    this.stopDrawing();
    // The assembled avatar shares its geometries with the model cache of the page: no dispose here.
    this.build?.detach();
    this.build = null;
  }
}

/** Inputs, text areas, dialogs and editors keep their keys: the sprint never types for them. */
function isTypingTarget(target: EventTarget | null): boolean {
  return (
    target instanceof Element &&
    target.closest(
      'input, textarea, select, [contenteditable]:not([contenteditable="false"]), [role="dialog"]',
    ) !== null
  );
}

/** Probes for a WebGL context before paying for `three`: jsdom and old browsers stop here. */
function supportsWebgl(): boolean {
  try {
    const probe = document.createElement('canvas');
    return Boolean(probe.getContext('webgl2') ?? probe.getContext('webgl'));
  } catch {
    return false;
  }
}

function prefersReducedMotion(): boolean {
  return window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
}
