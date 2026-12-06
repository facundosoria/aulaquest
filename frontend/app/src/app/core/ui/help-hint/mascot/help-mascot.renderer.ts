import type * as Three from 'three';
import type { GLTF } from 'three/examples/jsm/loaders/GLTFLoader.js';

import type { PetSpec } from './help-mascot.catalog';
import { resolveClipRoles } from './help-mascot.clips';
import { MaterialFade } from './help-mascot.fade';
import { releaseRenderer } from '../../../three/release-renderer';
import type { ClipRequest, ClipRole, MascotPose } from './help-mascot.pose';
import { createFlyingOwl, enhancePetMaterial, ProceduralAnimTick } from './help-mascot.scene';

/** The area of the screen where the mascot stands, in CSS pixels. */
export interface StageArea {
  readonly left: number;
  readonly top: number;
  readonly width: number;
  readonly height: number;
}

/**
 * Draws the mascot on a canvas. The real implementation uses three.js; tests use a fake, so the
 * stage logic is covered without WebGL.
 */
export interface MascotRenderer {
  /**
   * Puts a pet on stage, loading its model the first time.
   * @returns the clip roles the model can play, or `null` when it could not be loaded
   */
  setPet(kind: string, spec: PetSpec): Promise<ReadonlySet<ClipRole> | null>;
  /**
   * Downloads and keeps the model of a pet without showing it, so the first `setPet` does not
   * wait for the download. Never rejects: a model that cannot be loaded is tried again later.
   */
  preload(spec: PetSpec): Promise<void>;
  /** Scene units per CSS pixel for a stage of that height (the stage is 1.6 units tall). */
  unitsPerPixel(areaHeight: number): number;
  /** Draws one frame. `time` and `delta` are in seconds. */
  draw(
    pose: MascotPose,
    requests: readonly ClipRequest[],
    area: StageArea,
    time: number,
    delta: number,
  ): void;
  /** Empties the canvas (nothing is on stage). */
  clear(): void;
  /** Calls `listener` when the browser takes the WebGL context away (the GPU reset, tab memory). */
  onContextLost(listener: () => void): void;
  dispose(): void;
}

/** Height of the stage in scene units: a pet fitted to ~1.1 fills most of it. */
const STAGE_HEIGHT = 1.6;
const HALF_FOV = (15 * Math.PI) / 180;

interface Loaded {
  readonly object: Three.Object3D;
  readonly clips: Three.AnimationClip[];
}

/**
 * Creates the three.js renderer. `three` and its loaders are imported here, on demand: a page
 * that never shows a mascot never downloads them.
 * @param canvas full-screen transparent canvas the stage owns
 */
export async function createThreeRenderer(canvas: HTMLCanvasElement): Promise<MascotRenderer> {
  const [THREE, loaderModule, skeletonUtils] = await Promise.all([
    import('three'),
    import('three/examples/jsm/loaders/GLTFLoader.js'),
    import('three/examples/jsm/utils/SkeletonUtils.js'),
  ]);

  const renderer = new THREE.WebGLRenderer({ canvas, alpha: true, antialias: true });
  // A lost context leaves the canvas blank for good: the stage is told, so it can drop the mascot.
  const lostListeners: (() => void)[] = [];
  const onLost = (event: Event): void => {
    event.preventDefault();
    for (const listener of lostListeners) listener();
  };
  canvas.addEventListener('webglcontextlost', onLost);
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5));
  renderer.setClearColor(0x000000, 0);

  const scene = new THREE.Scene();
  const camera = new THREE.PerspectiveCamera(30, 1, 0.1, 50);
  scene.add(new THREE.AmbientLight(0xffffff, 1.1));
  const keyLight = new THREE.DirectionalLight(0xffffff, 1.6);
  keyLight.position.set(2, 3, 3);
  scene.add(keyLight);

  // anchor: where the mascot stands. pivot: what the pose moves. holder: the fitted model.
  const anchor = new THREE.Group();
  const pivot = new THREE.Group();
  anchor.add(pivot);
  scene.add(anchor);

  const loader = new loaderModule.GLTFLoader();
  const cache = new Map<string, Promise<GLTF>>();

  let holder: Three.Group | null = null;
  let procedural: Three.Object3D | null = null;
  let mixer: Three.AnimationMixer | null = null;
  let clipsByRole: Partial<Record<ClipRole, Three.AnimationClip>> = {};
  let idle: Three.AnimationAction | null = null;
  let running: { action: Three.AnimationAction; until: number } | null = null;
  let spinners: { node: Three.Object3D; speed: number }[] = [];
  const fade = new MaterialFade();
  let token = 0;
  let width = 1;
  let height = 1;

  /** The downloaded model of a url, kept so each file is fetched once. */
  function download(url: string): Promise<GLTF> {
    let pending = cache.get(url);
    if (!pending) {
      pending = loader.loadAsync(url);
      cache.set(url, pending);
      // A failed load must not be remembered: the file may appear later (merged assets).
      void pending.catch(() => cache.delete(url));
    }
    return pending;
  }

  function load(url: string): Promise<Loaded> {
    return download(url).then(gltf => ({
      object: skeletonUtils.clone(gltf.scene),
      clips: gltf.animations,
    }));
  }

  /** Scales the model to `size` and centers it on the origin, in a wrapper of its own. */
  function fit(object: Three.Object3D, size: number): Three.Group {
    object.updateMatrixWorld(true);
    object.traverse(node => {
      if ((node as Three.SkinnedMesh).isSkinnedMesh) (node as Three.SkinnedMesh).skeleton.update();
    });
    const box = new THREE.Box3().setFromObject(object, true);
    const dim = box.getSize(new THREE.Vector3());
    const center = box.getCenter(new THREE.Vector3());
    const factor = size / 1.1;
    const scale = Math.min(
      (1.25 * factor) / (Math.max(dim.x, dim.z) || 1),
      (1.2 * factor) / (dim.y || 1),
    );
    const wrapper = new THREE.Group();
    wrapper.add(object);
    wrapper.scale.setScalar(scale);
    wrapper.position.set(-center.x * scale, -center.y * scale, -center.z * scale);
    return wrapper;
  }

  function endClip(fadeDuration: number): void {
    if (!running) return;
    const { action } = running;
    running = null;
    if (idle && idle !== action) {
      idle.reset();
      idle.play();
      action.crossFadeTo(idle, Math.max(fadeDuration, 0.25), false);
    } else {
      action.fadeOut(fadeDuration);
    }
  }

  function playClip(role: ClipRole, cap: number, time: number): void {
    const clip = clipsByRole[role];
    if (!mixer || !clip) return;
    if (running) endClip(0.18);
    const action = mixer.clipAction(clip);
    action.reset();
    action.setLoop(THREE.LoopOnce, 1);
    action.clampWhenFinished = true;
    action.play();
    if (idle && idle !== action) idle.crossFadeTo(action, 0.28, false);
    else action.fadeIn(0.2);
    running = { action, until: time + Math.min(clip.duration, cap) };
  }

  function resize(): void {
    const w = canvas.clientWidth;
    const h = canvas.clientHeight;
    if (!w || !h || (w === width && h === height)) return;
    width = w;
    height = h;
    renderer.setSize(w, h, false);
    camera.aspect = w / h;
    camera.updateProjectionMatrix();
  }

  function clearStage(): void {
    if (holder) pivot.remove(holder);
    holder = null;
    procedural = null;
    mixer = null;
    idle = null;
    running = null;
    clipsByRole = {};
    spinners = [];
    fade.reset();
  }

  return {
    async preload(spec): Promise<void> {
      if (spec.url === null) return;
      try {
        await download(spec.url);
      } catch {
        // Nothing to do: `setPet` asks again, and shows no mascot if the model still fails.
      }
    },
    async setPet(petKind, spec): Promise<ReadonlySet<ClipRole> | null> {
      const mine = ++token;
      let loaded: Loaded;
      if (spec.url === null) {
        if (petKind !== 'owl') return null;
        loaded = { object: createFlyingOwl(THREE), clips: [] };
      } else {
        try {
          loaded = await load(spec.url);
        } catch {
          return null;
        }
      }
      if (mine !== token) return null;
      clearStage();

      const object = loaded.object;
      if (spec.url !== null && petKind !== 'chicken') {
        enhancePetMaterial(petKind, object, spec.variant);
      } else if (spec.url === null) {
        procedural = object;
      }

      object.traverse(node => {
        // Skinned rigs ship a culling sphere computed in bind pose: with scaled armatures the
        // model disappears. It is a single model, so it is always drawn.
        if ((node as Three.Mesh).isMesh) node.frustumCulled = false;
      });

      const roles = resolveClipRoles(loaded.clips.map(clip => clip.name));
      if (loaded.clips.length > 0) {
        mixer = new THREE.AnimationMixer(object);
        for (const [role, name] of Object.entries(roles) as [ClipRole, string][]) {
          const clip = loaded.clips.find(candidate => candidate.name === name);
          if (clip) clipsByRole[role] = clip;
        }
        const idleClip = clipsByRole.idle;
        if (idleClip) {
          idle = mixer.clipAction(idleClip);
          idle.play();
        }
        mixer.update(0.001); // rest pose before measuring the model
      }

      // Rotors of the drone and the saucer of the ovni turn by code (they have no clip).
      object.traverse(node => {
        if (petKind === 'drone' && /^Rotor_/i.test(node.name)) {
          spinners.push({ node, speed: 30 });
        } else if (petKind === 'ovni' && /^Flying_Saucer$/i.test(node.name)) {
          spinners.push({ node, speed: 1.4 });
        }
        const mesh = node as Three.Mesh;
        if (mesh.isMesh) {
          const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
          for (const material of materials) {
            fade.track(material);
          }
        }
      });

      holder = fit(object, spec.size);
      pivot.add(holder);
      return new Set(Object.keys(clipsByRole) as ClipRole[]);
    },

    unitsPerPixel(areaHeight: number): number {
      return STAGE_HEIGHT / Math.max(areaHeight, 1);
    },

    draw(pose, requests, area, time, delta): void {
      resize();
      if (!holder) {
        renderer.clear();
        return;
      }
      // Camera: looks straight on from the distance at which the z = 0 plane is the screen.
      const units = STAGE_HEIGHT / Math.max(area.height, 1);
      camera.position.set(0, 0, (height * units) / (2 * Math.tan(HALF_FOV)));
      camera.lookAt(0, 0, 0);
      anchor.position.set(
        (area.left + area.width / 2 - width / 2) * units,
        (height / 2 - (area.top + area.height / 2)) * units,
        0,
      );

      if (running && time >= running.until) endClip(0.2);
      for (const request of requests) playClip(request.role, request.cap, time);

      for (const spinner of spinners) spinner.node.rotation.y += delta * spinner.speed * pose.spin;
      if (procedural) {
        const ud = procedural.userData as Record<string, unknown>;
        ud['flapBoost'] = pose.flap;
        ud['lookFixed'] = pose.look ?? undefined;
        (ud['updateAnim'] as ProceduralAnimTick | undefined)?.(time, delta);
      }
      mixer?.update(delta);
      fade.apply(pose.fade);

      pivot.position.set(pose.x, pose.y, 0);
      pivot.scale.set(
        pose.scale * pose.squashX,
        pose.scale * pose.squashY,
        pose.scale * pose.squashX,
      );
      pivot.rotation.set(pose.pitch, pose.yaw, pose.roll);
      renderer.render(scene, camera);
    },

    clear(): void {
      renderer.clear();
    },

    onContextLost(listener): void {
      lostListeners.push(listener);
    },

    dispose(): void {
      canvas.removeEventListener('webglcontextlost', onLost);
      lostListeners.length = 0;
      token++;
      clearStage();
      cache.clear();
      releaseRenderer(renderer);
    },
  };
}
