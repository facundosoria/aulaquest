import {
  AfterViewInit,
  Component,
  ElementRef,
  OnDestroy,
  effect,
  input,
  signal,
  viewChild,
} from '@angular/core';
import * as THREE from 'three';

import { releaseRenderer } from '../../../../core/three/release-renderer';

import {
  type ArcadeStage,
  type SparkShape,
  animateArcadeStage,
  arcadeMoment,
  buildArcadeStage,
  disposeArcadeStage,
} from './icon-3d-arcade';
import {
  ICON_CAMERA_POSITION,
  NEEDS_CAMERA_FACING,
  buildIconObject,
  faceObjectToCamera,
  type RoadmapIconKey,
} from './icon-3d-geometries';

import { IconRenderCache } from './icon-render-cache';

/**
 * Any 3D object the component can draw instead of a catalog icon: a builder with the key its
 * render is cached under, and whether it is built face-first and must be turned toward the camera.
 */
export interface IconModel {
  /** Identifies the model for the render cache; two models with the same key look the same. */
  readonly key: string;
  /** Builds a fresh instance of the object in its neutral pose. */
  readonly build: () => THREE.Object3D;
  /** The object is built face-first (along +z) and is turned toward the camera when still. */
  readonly faceCamera?: boolean;
  /**
   * Where the camera looks from and how wide, instead of the picker's close, high camera: a
   * farther, narrower camera keeps the verticals of a flat sprite straight.
   */
  readonly camera?: { readonly position: THREE.Vector3; readonly fov: number };
}

/** Cache of rendered 2D icon canvases to prevent WebGL context exhaustion across rapid toggles. */
const ICON_CACHE = new IconRenderCache();

/** Cool back light of the arcade stage: the rim of the icon against the dark card. */
const RIM_LIGHT = 0x7dd3fc;

/** Sharper than one device pixel per CSS pixel, capped so a big icon does not cost a big buffer. */
function devicePixelRatio(): number {
  return typeof window === 'undefined' ? 1 : Math.min(window.devicePixelRatio || 1, 2);
}

/** Whether the person asked the system for less motion: the icon then stands still. */
function prefersReducedMotion(): boolean {
  return (
    typeof window !== 'undefined' &&
    typeof window.matchMedia === 'function' &&
    window.matchMedia('(prefers-reduced-motion: reduce)').matches
  );
}

/**
 * 3D render (Three.js) of one icon of the catalog — used by the challenge icon picker (HU-43,
 * T-43.3) so it matches the roadmap's 3D worlds instead of pixel art — or of any `model` another
 * feature hands it (the market items). Still by default, drawn once and cached on a 2D canvas to
 * prevent browser WebGL context exhaustion when toggling panels; `animated` turns it on its
 * arcade stage (see icon-3d-arcade.ts) with a frame loop that pauses while the tab is hidden or
 * the icon is out of view, rests after a few seconds (a pointer over it plays it again), and stays
 * still where the person prefers reduced motion. Disposed cleanly on destroy with forced context
 * loss.
 * Degrades to a blank canvas (no throw) where WebGL isn't available, e.g. jsdom in tests.
 */
@Component({
  selector: 'app-icon-3d',
  host: { '(pointerenter)': 'replay()' },
  templateUrl: './icon-3d.component.html',
  styleUrl: './icon-3d.component.css',
})
export class Icon3dComponent implements AfterViewInit, OnDestroy {
  /** Icon of the challenge catalog to draw; `model` takes precedence when both are given. */
  readonly iconKey = input<RoadmapIconKey>();
  /** Any other 3D object to draw, with the key its render is cached under. */
  readonly model = input<IconModel>();
  readonly size = input(32);
  /**
   * Turns, floats and flashes like a pickup of an arcade game. Read with the icon: a still icon
   * that is later animated on the same canvas stays blank (its canvas is 2D), so create a new
   * one instead of switching this on.
   */
  readonly animated = input(false);
  /** How the sparks of the arcade stage are cut: gems for modelled icons, cubes for pixel art. */
  readonly sparks = input<SparkShape>('gem');
  /** Turns straight up on the stage, without leaning toward the viewer or swaying. */
  readonly upright = input(false);
  /** Keeps the arcade stage playing instead of resting after one play. */
  readonly loop = input(false);

  private readonly canvasRef = viewChild.required<ElementRef<HTMLCanvasElement>>('canvas');
  private renderer?: THREE.WebGLRenderer;
  /** Set once the canvas exists, so the effect below never draws before AfterViewInit. */
  private readonly viewReady = signal(false);
  /** The live scene of an animated icon; absent while it is still. */
  private stage?: { scene: THREE.Scene; camera: THREE.PerspectiveCamera; arcade: ArcadeStage };
  /** Pending frame of the loop, 0 while it is paused. */
  private frame = 0;
  private startedAt = 0;
  private inView = true;
  private intersection?: IntersectionObserver;
  private readonly onVisibility = (): void => this.syncLoop();

  constructor() {
    // The icon and its size are inputs: a picker that swaps them has to repaint, not only the
    // first render. Without this the canvas kept the icon it was created with.
    effect(() => {
      this.iconKey();
      this.model();
      this.size();
      this.animated();
      if (!this.viewReady()) return;
      this.draw();
    });
  }

  ngAfterViewInit(): void {
    this.viewReady.set(true);
    this.draw();
    document.addEventListener('visibilitychange', this.onVisibility);
    if (typeof IntersectionObserver === 'function') {
      this.intersection = new IntersectionObserver(entries => {
        this.inView = entries.some(entry => entry.isIntersecting);
        this.syncLoop();
      });
      this.intersection.observe(this.canvasRef().nativeElement);
    }
  }

  ngOnDestroy(): void {
    this.stopLoop();
    this.disposeStage();
    document.removeEventListener('visibilitychange', this.onVisibility);
    this.intersection?.disconnect();
    if (this.renderer) {
      try {
        releaseRenderer(this.renderer);
      } catch {
        // Ignored on teardown
      }
      this.renderer = undefined;
    }
  }

  /** What to draw: the model handed in, or the catalog icon; nothing until one of them is set. */
  private resolveModel(): IconModel | undefined {
    const model = this.model();
    if (model) return model;
    const iconKey = this.iconKey();
    if (!iconKey) return undefined;
    return {
      key: iconKey,
      build: () => buildIconObject(iconKey),
      faceCamera: NEEDS_CAMERA_FACING.has(iconKey),
    };
  }

  private draw(): void {
    const model = this.resolveModel();
    if (!model) return;
    try {
      if (this.animated() && !prefersReducedMotion()) {
        this.startArcade(model);
      } else {
        this.stopLoop();
        this.disposeStage();
        this.renderStill(model);
      }
    } catch {
      /* WebGL unavailable in this environment (e.g. jsdom in tests) — blank canvas, no crash. */
    }
  }

  // ---- Still icon.

  private renderStill(model: IconModel): void {
    const canvas = this.canvasRef().nativeElement;
    const size = this.size();
    const ratio = devicePixelRatio();
    const cacheKey = `${model.key}_${size}_${ratio}`;

    // A canvas that already drew with WebGL cannot take a 2D context: it renders again instead.
    const cached = ICON_CACHE.get(cacheKey);
    if (cached && !this.renderer) {
      canvas.width = cached.width;
      canvas.height = cached.height;
      const ctx = canvas.getContext('2d');
      ctx?.drawImage(cached, 0, 0);
      return;
    }

    const renderer = this.ensureRenderer(canvas, size, ratio);
    const scene = new THREE.Scene();
    const camera = buildCamera(model);
    addLights(scene, false);
    const object = model.build();
    scene.add(model.faceCamera ? faceObjectToCamera(object, camera.position) : object);

    renderer.render(scene, camera);

    // The scene is rebuilt per icon: release its geometry and materials so the cache — not the GPU —
    // is what keeps a rendered icon around.
    scene.traverse(node => {
      const mesh = node as THREE.Mesh;
      mesh.geometry?.dispose();
      const material = mesh.material;
      if (Array.isArray(material)) material.forEach(entry => entry.dispose());
      else material?.dispose();
    });

    try {
      const copy = document.createElement('canvas');
      copy.width = canvas.width;
      copy.height = canvas.height;
      const copyCtx = copy.getContext('2d');
      copyCtx?.drawImage(canvas, 0, 0);
      ICON_CACHE.set(cacheKey, copy);
    } catch {
      // Ignored if 2d context or draw fails
    }
  }

  // ---- Animated icon.

  private startArcade(model: IconModel): void {
    const canvas = this.canvasRef().nativeElement;
    const renderer = this.ensureRenderer(canvas, this.size(), devicePixelRatio());
    this.disposeStage();

    const scene = new THREE.Scene();
    const camera = buildCamera(model);
    addLights(scene, true);
    const arcade = buildArcadeStage(model.build(), {
      sparks: this.sparks(),
      upright: this.upright(),
      cameraPosition: camera.position,
    });
    scene.add(arcade.root);
    this.stage = { scene, camera, arcade };
    this.startedAt = performance.now();

    // The first frame is drawn at once, so a hidden tab still shows the icon when it comes back.
    renderer.render(scene, camera);
    this.syncLoop();
  }

  /** Runs the loop only while there is a stage to draw, the tab is shown and the icon is in view. */
  private syncLoop(): void {
    const shouldRun = !!this.stage && !document.hidden && this.inView;
    if (shouldRun) {
      if (!this.frame && typeof requestAnimationFrame === 'function') {
        this.frame = requestAnimationFrame(this.tick);
      }
    } else {
      this.stopLoop();
    }
  }

  private readonly tick = (now: number): void => {
    this.frame = 0;
    const stage = this.stage;
    const renderer = this.renderer;
    if (!stage || !renderer) return;
    // Once it has played, the stage rests in its first pose and the loop ends, unless it loops.
    const elapsed = (now - this.startedAt) / 1000;
    const moment = this.loop() ? elapsed : arcadeMoment(elapsed);
    animateArcadeStage(stage.arcade, moment ?? 0);
    renderer.render(stage.scene, stage.camera);
    if (moment !== null) this.frame = requestAnimationFrame(this.tick);
  };

  /** Plays a resting stage again from the start: a pointer over the icon brings it back. */
  replay(): void {
    if (!this.stage || this.frame || prefersReducedMotion()) return;
    this.startedAt = performance.now();
    this.syncLoop();
  }

  private stopLoop(): void {
    if (this.frame) {
      cancelAnimationFrame(this.frame);
      this.frame = 0;
    }
  }

  private disposeStage(): void {
    if (!this.stage) return;
    disposeArcadeStage(this.stage.arcade);
    this.stage = undefined;
  }

  // ---- Shared.

  /**
   * One renderer per instance, reused: creating a new one on every icon change leaked a WebGL
   * context each time, and browsers cap them (after that the canvas falls back to software).
   */
  private ensureRenderer(
    canvas: HTMLCanvasElement,
    size: number,
    ratio: number,
  ): THREE.WebGLRenderer {
    const renderer =
      this.renderer ?? new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true });
    this.renderer = renderer;
    renderer.setPixelRatio(ratio);
    renderer.setSize(size, size, false);
    return renderer;
  }
}

/** The picker's camera, unless the model brings its own. */
function buildCamera(model: IconModel): THREE.PerspectiveCamera {
  const camera = new THREE.PerspectiveCamera(model.camera?.fov ?? 40, 1, 0.1, 10);
  camera.position.copy(model.camera?.position ?? ICON_CAMERA_POSITION);
  camera.lookAt(0, 0, 0);
  return camera;
}

/** The picker's lights; the arcade stage adds a cool rim light from behind. */
function addLights(scene: THREE.Scene, arcade: boolean): void {
  scene.add(new THREE.AmbientLight(0xffffff, 0.65));
  const key = new THREE.DirectionalLight(0xffffff, 0.9);
  key.position.set(2, 3, 2);
  scene.add(key);
  const fill = new THREE.DirectionalLight(0xffffff, 0.3);
  fill.position.set(-2, -1, -1);
  scene.add(fill);
  if (arcade) {
    const rim = new THREE.DirectionalLight(RIM_LIGHT, 0.8);
    rim.position.set(-2, 1.5, -2.5);
    scene.add(rim);
  }
}
