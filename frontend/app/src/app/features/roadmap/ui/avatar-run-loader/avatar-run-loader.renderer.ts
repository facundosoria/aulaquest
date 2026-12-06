import * as THREE from 'three';

import { releaseRenderer } from '../../../../core/three/release-renderer';

/**
 * Draws the avatar running on the loading screen of the roadmap. Split from the component so the
 * stage logic is covered by tests without WebGL: they inject a fake through
 * {@link AVATAR_RUN_RENDERER_FACTORY}.
 */
export interface AvatarRunRenderer {
  /**
   * Puts the avatar on stage and starts the run loop over the clips it was given.
   * @param model avatar root; the renderer does not own it and never disposes it
   * @param clips animation clips of the avatar rig; a `run` one is required
   */
  setAvatar(model: THREE.Object3D, clips: readonly THREE.AnimationClip[]): void;
  /** Draws one frame. `time` and `delta` are in seconds. */
  draw(time: number, delta: number): void;
  /**
   * How hard the avatar is running, from 0 (nobody playing) to 1 (flat out). It only changes the
   * pace of what is already on screen: clips, ground and camera.
   */
  setPace(pace: number): void;
  /** Copies the size the CSS gives the canvas into the drawing buffer. */
  resize(): void;
  /** Calls `listener` when the browser takes the WebGL context away (GPU reset, tab memory). */
  onContextLost(listener: () => void): void;
  /** Releases the canvas and this scene's own resources; the avatar belongs to the caller. */
  dispose(): void;
}

/** Creates the renderer of a canvas. Tests replace it with a fake; it is sync because `three` is shared. */
export type AvatarRunRendererFactory = (canvas: HTMLCanvasElement) => AvatarRunRenderer;

/** Height of the avatar in scene units: it fills most of a square stage. */
const AVATAR_HEIGHT = 1.05;
/** The avatar runs to the right, in profile, so the stride reads without moving the camera. */
const RUN_FACING = Math.PI / 2;
/** Seconds each running take stays on screen before the other one fades in. */
const TAKE_SECONDS = 2.6;
/** Cross-fade between the two takes; long enough to hide the foot change. */
const TAKE_FADE = 0.55;
/** Ground stripes that sell the speed: they travel under the avatar and wrap around. */
const STRIPE_COUNT = 14;
const STRIPE_SPAN = 6;
const STRIPE_SPEED = 2.4;
/** Extra stripe speed at the top pace, added to {@link STRIPE_SPEED}. */
const STRIPE_SPRINT = 7;
/** Dust puffs raised at the feet. */
const DUST_COUNT = 10;
const DUST_LIFE = 0.85;
const DUST_INTERVAL = 0.16;
/** How much the interval between puffs shrinks at the top pace. */
const DUST_SPRINT = 0.11;
/** Camera: it leans in as the avatar speeds up, so the sprint reads on screen. */
const BASE_FOV = 32;
const SPRINT_FOV = 6;
/** Clip playback at the idle pace and at the top one. */
const BASE_TIME_SCALE = 0.85;
const SPRINT_TIME_SCALE = 1.1;

/* ui-review: 3D scene palette (WebGL materials), not UI theme tokens */
const STRIPE_COLOR = 0x7d8fa1;
const DUST_COLOR = 0xe8eef4;
const SHADOW_COLOR = 0x000000;
const KEY_LIGHT = 0xffffff;
const SKY_LIGHT = 0xffffff;
const GROUND_LIGHT = 0x3a4a58;

/**
 * Creates the three.js renderer of the loading screen. The scene is deliberately cheap: one skinned
 * model, no shadows, no environment map and a ground made of thin stripes, because it draws while
 * the world of the roadmap is being built on the same thread.
 * @param canvas transparent canvas the stage owns
 */
export function createAvatarRunRenderer(canvas: HTMLCanvasElement): AvatarRunRenderer {
  const renderer = new THREE.WebGLRenderer({ canvas, alpha: true, antialias: true });
  const lostListeners: (() => void)[] = [];
  const onLost = (event: Event): void => {
    event.preventDefault();
    for (const listener of lostListeners) listener();
  };
  canvas.addEventListener('webglcontextlost', onLost);

  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5));
  renderer.setClearColor(0x000000, 0);

  const scene = new THREE.Scene();
  const camera = new THREE.PerspectiveCamera(BASE_FOV, 1, 0.1, 40);
  camera.position.set(2.5, 1.45, 3.1);
  camera.lookAt(0, AVATAR_HEIGHT * 0.52, 0);

  scene.add(new THREE.HemisphereLight(SKY_LIGHT, GROUND_LIGHT, 1.35));
  const keyLight = new THREE.DirectionalLight(KEY_LIGHT, 1.9);
  keyLight.position.set(2.5, 4, 3);
  scene.add(keyLight);

  // Everything this scene owns. The avatar is added and removed by `setAvatar`, never disposed here.
  const owned = new THREE.Group();
  scene.add(owned);

  // No ground plane: it would need a horizon (and the background is the biome tint of the page).
  // A soft contact shadow plus the stripes below are enough to read the avatar as standing on it.
  const shadowGeometry = new THREE.CircleGeometry(0.42, 24);
  const shadowMaterial = new THREE.MeshBasicMaterial({
    color: SHADOW_COLOR,
    transparent: true,
    opacity: 0.22,
    depthWrite: false,
  });
  const contactShadow = new THREE.Mesh(shadowGeometry, shadowMaterial);
  contactShadow.rotation.x = -Math.PI / 2;
  contactShadow.position.y = 0.002;
  owned.add(contactShadow);

  const stripeGeometry = new THREE.PlaneGeometry(0.045, 2.4);
  const stripeMaterial = new THREE.MeshBasicMaterial({
    color: STRIPE_COLOR,
    transparent: true,
    opacity: 0.5,
    depthWrite: false,
  });
  const stripes: THREE.Mesh[] = [];
  for (let index = 0; index < STRIPE_COUNT; index += 1) {
    const stripe = new THREE.Mesh(stripeGeometry, stripeMaterial);
    stripe.rotation.x = -Math.PI / 2;
    stripe.position.set(-STRIPE_SPAN / 2 + (index * STRIPE_SPAN) / STRIPE_COUNT, 0.004, 0);
    stripes.push(stripe);
    owned.add(stripe);
  }

  const dustGeometry = new THREE.PlaneGeometry(0.2, 0.2);
  const dust: { mesh: THREE.Mesh; material: THREE.MeshBasicMaterial; age: number }[] = [];
  for (let index = 0; index < DUST_COUNT; index += 1) {
    const material = new THREE.MeshBasicMaterial({
      color: DUST_COLOR,
      transparent: true,
      opacity: 0,
      depthWrite: false,
    });
    const mesh = new THREE.Mesh(dustGeometry, material);
    mesh.rotation.x = -Math.PI / 2;
    mesh.visible = false;
    dust.push({ mesh, material, age: DUST_LIFE });
    owned.add(mesh);
  }

  let avatar: THREE.Object3D | null = null;
  let mixer: THREE.AnimationMixer | null = null;
  let actions: THREE.AnimationAction[] = [];
  let activeTake = 0;
  let nextTakeAt = TAKE_SECONDS;
  let dustTimer = DUST_INTERVAL;
  let lastDust = 0;
  let pace = 0;
  let width = 1;
  let height = 1;

  /** Scales the model to {@link AVATAR_HEIGHT} and stands it on the ground, centred on the origin. */
  function fit(object: THREE.Object3D): void {
    object.updateMatrixWorld(true);
    object.traverse(node => {
      // A skinned mesh leaves its bind box while it animates: culling it would blink it away.
      if ((node as THREE.SkinnedMesh).isSkinnedMesh) node.frustumCulled = false;
    });
    const box = new THREE.Box3().setFromObject(object);
    const size = box.getSize(new THREE.Vector3());
    const center = box.getCenter(new THREE.Vector3());
    const scale = AVATAR_HEIGHT / (size.y || 1);
    object.scale.multiplyScalar(scale);
    object.position.set(-center.x * scale, -box.min.y * scale, -center.z * scale);
  }

  function resize(): void {
    const nextWidth = canvas.clientWidth;
    const nextHeight = canvas.clientHeight;
    if (!nextWidth || !nextHeight || (nextWidth === width && nextHeight === height)) return;
    width = nextWidth;
    height = nextHeight;
    renderer.setSize(nextWidth, nextHeight, false);
    camera.aspect = nextWidth / nextHeight;
    camera.updateProjectionMatrix();
  }

  function startRun(clips: readonly THREE.AnimationClip[], object: THREE.Object3D): void {
    const running = clips.filter(clip => /run/i.test(clip.name));
    const chosen = running.length > 0 ? running : clips.slice(0, 1);
    if (chosen.length === 0) return;
    mixer = new THREE.AnimationMixer(object);
    const created = chosen.map(clip => mixer?.clipAction(clip));
    actions = created.filter((action): action is THREE.AnimationAction => Boolean(action));
    for (const action of actions) action.setLoop(THREE.LoopRepeat, Number.POSITIVE_INFINITY);
    activeTake = 0;
    nextTakeAt = TAKE_SECONDS;
    actions[0]?.reset().play();
  }

  /** Alternates the running takes, so five seconds of loading do not look like a frozen GIF. */
  function advanceTake(time: number): void {
    if (actions.length < 2 || time < nextTakeAt) return;
    nextTakeAt = time + TAKE_SECONDS;
    const current = actions[activeTake];
    activeTake = (activeTake + 1) % actions.length;
    const next = actions[activeTake];
    next.reset().play();
    current.crossFadeTo(next, TAKE_FADE, false);
  }

  function advanceStripes(delta: number): void {
    const speed = STRIPE_SPEED + pace * STRIPE_SPRINT;
    for (const stripe of stripes) {
      stripe.position.x -= speed * delta;
      if (stripe.position.x < -STRIPE_SPAN / 2) stripe.position.x += STRIPE_SPAN;
    }
  }

  /** One puff every few frames behind the feet: small, cheap, and it reads as speed. */
  function advanceDust(delta: number): void {
    dustTimer -= delta;
    if (dustTimer <= 0) {
      dustTimer = DUST_INTERVAL - pace * DUST_SPRINT;
      const puff = dust[lastDust % dust.length];
      lastDust += 1;
      puff.age = 0;
      puff.mesh.visible = true;
      puff.mesh.position.set(-0.1, 0.02, (Math.random() - 0.5) * 0.36);
    }
    for (const puff of dust) {
      if (!puff.mesh.visible) continue;
      puff.age += delta;
      if (puff.age >= DUST_LIFE) {
        puff.mesh.visible = false;
        puff.material.opacity = 0;
        continue;
      }
      const progress = puff.age / DUST_LIFE;
      puff.mesh.position.x -= 0.42 * delta;
      puff.mesh.scale.setScalar(0.6 + progress * 1.5);
      puff.material.opacity = 0.28 * (1 - progress);
    }
  }

  return {
    setAvatar(model: THREE.Object3D, clips: readonly THREE.AnimationClip[]): void {
      const holder = new THREE.Group();
      holder.add(model);
      fit(holder);
      holder.rotation.y = RUN_FACING;
      owned.add(holder);
      avatar = holder;
      startRun(clips, holder);
      resize();
    },

    draw(time: number, delta: number): void {
      if (!avatar) return;
      if (mixer) mixer.timeScale = BASE_TIME_SCALE + pace * SPRINT_TIME_SCALE;
      mixer?.update(delta);
      advanceTake(time);
      advanceStripes(delta);
      advanceDust(delta);
      const fov = BASE_FOV + pace * SPRINT_FOV;
      if (Math.abs(camera.fov - fov) > 0.05) {
        camera.fov = fov;
        camera.updateProjectionMatrix();
      }
      renderer.render(scene, camera);
    },

    setPace(next: number): void {
      pace = Math.min(1, Math.max(0, next));
      // A still frame (reduced motion) must already be drawn at the pace it was asked for.
      if (mixer) mixer.timeScale = BASE_TIME_SCALE + pace * SPRINT_TIME_SCALE;
    },

    resize,

    onContextLost(listener: () => void): void {
      lostListeners.push(listener);
    },

    dispose(): void {
      canvas.removeEventListener('webglcontextlost', onLost);
      mixer?.stopAllAction();
      mixer = null;
      actions = [];
      if (avatar) owned.remove(avatar);
      avatar = null;
      scene.remove(owned);
      shadowGeometry.dispose();
      shadowMaterial.dispose();
      stripeGeometry.dispose();
      stripeMaterial.dispose();
      dustGeometry.dispose();
      for (const puff of dust) puff.material.dispose();
      releaseRenderer(renderer);
    },
  };
}
