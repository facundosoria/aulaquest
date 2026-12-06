import * as THREE from 'three';

import { releaseRenderer } from '../../../../../core/three/release-renderer';

import type {
  RankingPodiumCutoff,
  RankingPodiumListRow,
  RankingPodiumStageStep,
} from '../ranking-podium-3d.models';
import { PodiumScore } from '../podium-score';
import { CLEARING_TOP } from './environment/clearing';
import { CameraRig, CAMERA_FOV } from './camera-rig';
import { disposeObject } from './dispose';
import { buildEffects, type Effects } from './effects';
import { buildEnvironment, type Environment } from './environment/environment';
import { buildBoard, type Board } from './board';
import { buildTitleBanner, type TitleBanner } from './title-banner';
import { buildLights, setShadowQuality, type StageLights } from './lights';
import type { PodiumAvatar } from './podium-avatar';
import { PodiumStage, type PodiumStageTexts } from './podium-stage';
import { AdaptiveQuality } from './quality';
import { PodiumPresentation, type PodiumPresentationFrame } from './presentation';
import { CeremonyEffects } from './ceremony-effects';

const INTRO_SECONDS = 1.6;
const TITLE_AT = { x: 0, y: 5.4, z: -2.7 };
const BOARD_AT = { x: 9.1, z: 0.4 };
/** The board is wide, so it is drawn smaller than its size in world units. */
const BOARD_SCALE = 0.75;
/** On a narrow stage the board stands in front of the podium instead of beside it. */
const BOARD_NARROW_AT = { x: 3, z: 17 };
const NARROW_ASPECT = 0.9;
/** What the camera looks at, and how close, when the podium or the board is touched. */
/** How far the zoom may stray, as a share, while a character is inspected. */
const INSPECT_ZOOM_MARGIN = 0.15;
const PODIUM_FOCUS = { at: new THREE.Vector3(0, 2.4, 0), zoom: 0.72 };

type Focus = 'overview' | 'podium' | 'board';
const easeOutCubic = (t: number): number => 1 - Math.pow(1 - t, 3);

/**
 * The 3D podium in a canvas. One instance per stage: it builds a renderer (the browser caps the
 * live WebGL contexts, so it must be disposed when the stage goes away), draws the steps the
 * page gives and cares for itself:
 * - it only renders while it is on screen and the tab is visible, so a scrolled-away or hidden
 *   podium costs nothing;
 * - with `prefers-reduced-motion` it shows the final pose and draws only when something changes;
 * - it lowers its resolution and then its shadows when frames are slow.
 * The constructor throws if the browser cannot create a WebGL context.
 */
/** What the scene writes besides the podium. */
export interface PodiumSceneContent {
  rows: readonly RankingPodiumListRow[];
  cutoffs: readonly RankingPodiumCutoff[];
  courseName: string | null;
  texts: PodiumStageTexts & {
    title: string;
    board: string;
    level: string;
    badges: string;
    mandatory: string;
    percentile: string;
  };
}

export class PodiumScene {
  private readonly renderer: THREE.WebGLRenderer;
  private readonly scene = new THREE.Scene();
  private readonly camera: THREE.PerspectiveCamera;
  private readonly rig: CameraRig;
  private readonly stage = new PodiumStage();
  private readonly lights: StageLights;
  private readonly environment: Environment;
  /** Settles once the world and the font of its signs are in: the page shows it all at once. */
  readonly ready: Promise<void>;
  private readonly effects: Effects = buildEffects();
  private readonly avatars = new Map<RankingPodiumStageStep['tier'], PodiumAvatar>();
  private readonly title: TitleBanner = buildTitleBanner();
  private readonly board: Board = buildBoard();
  private stepClick: ((tier: RankingPodiumStageStep['tier']) => void) | null = null;
  private readonly raycaster = new THREE.Raycaster();
  private focus: Focus = 'overview';
  private content: PodiumSceneContent | null = null;
  private pressedAt: { x: number; y: number } | null = null;
  private readonly quality = new AdaptiveQuality(window.devicePixelRatio || 1);
  private readonly canvas: HTMLCanvasElement;
  private readonly resizeObserver?: ResizeObserver;
  private readonly intersectionObserver?: IntersectionObserver;
  private readonly motionQuery = window.matchMedia?.('(prefers-reduced-motion: reduce)');

  private reducedMotion = false;
  private inView = true;
  private contextLost = false;
  private disposed = false;
  private danceListener: ((available: boolean, dancing: boolean) => void) | null = null;
  private previousDanceState = '';
  private tableViewListener: ((active: boolean) => void) | null = null;
  private dragging = false;
  private raf = 0;
  private lastFrame = 0;
  /** Time the entrance started; 0 until the first frame it is visible. */
  private introStart = 0;
  private steps: readonly RankingPodiumStageStep[];
  private readonly presentation = new PodiumPresentation();
  private readonly score: PodiumScore;
  private readonly ceremony = new CeremonyEffects();
  private presenting = false;
  /** A character sheet is open: the camera stays on its character until it closes. */
  private inspecting = false;
  private boardBeforePresentation = true;
  private presentationTier: RankingPodiumStageStep['tier'] | null | undefined;
  private presentationListener: ((frame: PodiumPresentationFrame | null) => void) | null = null;

  constructor(
    private readonly host: HTMLElement,
    steps: readonly RankingPodiumStageStep[],
    musicVolume: () => number,
  ) {
    this.steps = steps;
    this.score = new PodiumScore(musicVolume);
    this.renderer = new THREE.WebGLRenderer({
      antialias: true,
      alpha: true,
      powerPreference: 'high-performance',
    });
    this.canvas = this.renderer.domElement;
    this.renderer.setClearColor(0x000000, 0);
    this.renderer.toneMapping = THREE.ACESFilmicToneMapping;
    this.renderer.toneMappingExposure = 1.1;
    this.renderer.shadowMap.enabled = true;
    this.renderer.shadowMap.type = THREE.PCFShadowMap;
    this.renderer.setPixelRatio(this.quality.pixelRatio);
    Object.assign(this.canvas.style, {
      display: 'block',
      width: '100%',
      height: '100%',
      // Vertical drags keep scrolling the page; the horizontal ones look around the podium.
      touchAction: 'pan-y',
      cursor: 'grab',
    });
    host.appendChild(this.canvas);

    this.camera = new THREE.PerspectiveCamera(CAMERA_FOV, 1, 0.1, 400);
    this.rig = new CameraRig(this.camera);
    this.environment = buildEnvironment(this.renderer, this.scene);
    this.lights = buildLights();
    // The banner hangs above the podium and the board stands beside it.
    this.title.group.position.set(TITLE_AT.x, TITLE_AT.y, TITLE_AT.z);
    this.board.group.position.set(BOARD_AT.x, 0, BOARD_AT.z);
    this.board.group.scale.setScalar(BOARD_SCALE);
    this.scene.add(
      this.lights.group,
      this.stage.group,
      this.effects.group,
      this.title.group,
      this.board.group,
      this.ceremony.group,
    );
    this.stage.group.position.y = CLEARING_TOP;
    this.board.group.rotation.y = -0.08;
    this.stage.update(steps);

    this.reducedMotion = this.motionQuery?.matches ?? false;
    this.motionQuery?.addEventListener('change', this.onMotionChange);
    this.canvas.addEventListener('wheel', this.onWheel, { passive: false });
    this.canvas.addEventListener('pointerdown', this.onPointerDown);
    this.canvas.addEventListener('pointermove', this.onPointerMove);
    this.canvas.addEventListener('pointerup', this.onPointerUp);
    this.canvas.addEventListener('pointercancel', this.onPointerUp);
    this.canvas.addEventListener('webglcontextlost', this.onContextLost);
    this.canvas.addEventListener('webglcontextrestored', this.onContextRestored);
    document.addEventListener('visibilitychange', this.onVisibility);
    if (typeof ResizeObserver !== 'undefined') {
      this.resizeObserver = new ResizeObserver(() => this.fit());
      this.resizeObserver.observe(host);
    }
    if (typeof IntersectionObserver !== 'undefined') {
      this.intersectionObserver = new IntersectionObserver(([entry]) => {
        this.inView = entry?.isIntersecting ?? true;
        this.onVisibility();
      });
      this.intersectionObserver.observe(host);
    }
    this.fit();
    // The texts are drawn on textures: once the page font is there, draw them again with it.
    const fonts = (document.fonts?.ready ?? Promise.resolve()).then(() => {
      if (!this.disposed && this.content) this.setContent(this.content);
    });
    this.ready = Promise.all([this.environment.ready, fonts.catch(() => undefined)]).then(
      () => undefined,
    );
  }

  /** Redraws with new steps (another course, another order): the scene is kept, not rebuilt. */
  setSteps(steps: readonly RankingPodiumStageStep[]): void {
    if (this.disposed) return;
    this.skipPresentation();
    this.steps = steps;
    this.stage.update(steps);
    this.schedule();
  }

  /**
   * Stands an avatar on a step (the own one on the student's, stand-ins on the others); null
   * takes it away and `'figure'` shows the abstract figure. The scene never disposes an avatar:
   * whoever loaded it lets it go.
   */
  setStepAvatar(
    tier: RankingPodiumStageStep['tier'],
    avatar: PodiumAvatar | 'figure' | null,
  ): void {
    if (this.disposed) return;
    this.releaseAvatar(tier);
    if (avatar && avatar !== 'figure') {
      this.avatars.set(tier, avatar);
      this.stage.attachAvatar(tier, avatar.group);
      if (avatar.pet) this.scene.add(avatar.pet);
      avatar.tick(0, 0, false);
      this.notifyDanceState();
    } else {
      this.stage.attachAvatar(tier, avatar);
    }
    this.schedule();
  }

  /**
   * What the scene writes besides the podium: the title and the course above it, the list of the
   * places after it beside it, and the words of the page (units, an empty step).
   */
  setContent(content: PodiumSceneContent): void {
    if (this.disposed) return;
    this.content = content;
    this.title.setContent(content.texts.title, content.courseName);
    this.stage.setTexts(content.texts);
    this.board.setRows(
      content.rows,
      {
        title: content.texts.board,
        xp: content.texts.xp,
        score: content.texts.score,
        level: content.texts.level,
        badges: content.texts.badges,
        mandatory: content.texts.mandatory,
        percentile: content.texts.percentile,
      },
      content.cutoffs,
    );
    if (this.presenting && this.presentationTier !== null) this.board.group.visible = false;
    this.schedule();
  }

  /** A click on a pedestal (or who stands on it) says which step it is. */
  setStepClickListener(listener: ((tier: RankingPodiumStageStep['tier']) => void) | null): void {
    this.stepClick = listener;
  }

  /** One step of the arrows around the podium: -1 to the left, 1 to the right. */
  rotate(direction: -1 | 1): void {
    if (this.disposed) return;
    this.skipPresentation();
    this.rig.nudge(direction);
    this.schedule();
  }

  /** One step of the zoom buttons: -1 comes closer, 1 backs away. */
  zoomStep(direction: -1 | 1): void {
    if (this.disposed) return;
    this.rig.zoomStep(direction);
    this.schedule();
  }

  setTableViewListener(listener: ((active: boolean) => void) | null): void {
    this.tableViewListener = listener;
    listener?.(this.focus === 'board');
  }

  resetCamera(): void {
    this.skipPresentation();
    this.focus = 'overview';
    this.tableViewListener?.(false);
    this.rig.reset();
    this.schedule();
  }

  setDanceStateListener(listener: ((available: boolean, dancing: boolean) => void) | null): void {
    this.danceListener = listener;
    this.previousDanceState = '';
    this.notifyDanceState();
  }

  playStepDance(
    tier: RankingPodiumStageStep['tier'],
    clip: THREE.AnimationClip,
    repeat = false,
  ): void {
    if (this.disposed || this.reducedMotion) return;
    const avatar = this.avatars.get(tier);
    if (!avatar) return;
    avatar.playDance(clip, repeat);
    this.notifyDanceState();
    this.schedule();
  }

  private notifyDanceState(): void {
    let available = false;
    let dancing = false;
    for (const avatar of this.avatars.values()) {
      if (!avatar.canDance()) continue;
      available = available || !this.reducedMotion;
      dancing = dancing || avatar.isDancing();
    }
    const state = String(available) + String(dancing);
    if (state === this.previousDanceState) return;
    this.previousDanceState = state;
    this.danceListener?.(available, dancing);
  }

  /** Keep the selected character on the left, with room for the inspection sheet. */
  inspectCharacter(tier: RankingPodiumStageStep['tier'] | null): void {
    if (this.disposed) return;
    this.skipPresentation();
    this.inspecting = tier !== null;
    if (!tier) {
      for (const avatar of this.avatars.values()) avatar.setDancing(false);
      this.resetCamera();
      return;
    }
    for (const avatar of this.avatars.values()) avatar.setDancing(false);
    this.notifyDanceState();
    const x = tier === 'gold' ? 0 : tier === 'silver' ? -3.35 : 3.35;
    const narrow = this.camera.aspect < 1;
    this.focus = 'podium';
    this.tableViewListener?.(false);
    this.rig.focus(
      new THREE.Vector3(
        x + (narrow ? 0 : 1.65),
        narrow ? 1.6 : 2.9,
        tier === 'gold' ? 0.85 : -0.25,
      ),
      narrow ? 0.7 : 0.5,
    );
    this.rig.limitZoom(INSPECT_ZOOM_MARGIN);
    this.schedule();
  }

  /** The same camera focus as selecting the classification board. */
  viewTable(): void {
    if (!this.disposed) this.focusOn('board');
  }

  /** Plays the entrance again. With reduced motion there is none: the pose is already final. */
  replayIntro(): void {
    this.introStart = 0;
    this.schedule();
  }

  setPresentationListener(
    listener: ((frame: PodiumPresentationFrame | null) => void) | null,
  ): void {
    this.presentationListener = listener;
  }

  /** In the presentation each student dances their equipped dance on their own shot. */
  private danceOnly(tier: RankingPodiumStageStep['tier'] | null | undefined): void {
    for (const [key, avatar] of this.avatars) avatar.setDancing(key === tier);
  }

  startPresentation(): boolean {
    if (this.disposed || this.reducedMotion || this.presenting) return false;
    const frame = this.presentation.start(this.steps);
    if (!frame) return false;
    this.danceOnly(frame.tier);
    this.notifyDanceState();
    this.focus = 'podium';
    this.tableViewListener?.(false);
    this.presenting = true;
    this.boardBeforePresentation = this.board.group.visible;
    this.board.group.visible = false;
    this.presentationTier = frame.tier;
    this.score.pause(!this.running);
    void this.score.enable();
    this.presentationListener?.(frame);
    this.introStart = performance.now() - INTRO_SECONDS * 1000;
    this.schedule();
    return true;
  }

  skipPresentation(): void {
    if (!this.presenting) return;
    this.presenting = false;
    this.danceOnly(null);
    this.board.group.visible = this.boardBeforePresentation;
    this.ceremony.update(null);
    this.presentation.stop();
    this.score.stop();
    this.presentationTier = undefined;
    this.presentationListener?.(null);
    this.focus = 'overview';
    this.rig.reset();
    this.schedule();
  }

  /** Frees everything: the loop, the listeners, the GPU resources and the WebGL context. */
  dispose(): void {
    if (this.disposed) return;
    this.disposed = true;
    this.danceListener = null;
    this.tableViewListener = null;
    this.presentationListener = null;
    this.presentation.stop();
    this.score.dispose();
    cancelAnimationFrame(this.raf);
    this.raf = 0;
    this.resizeObserver?.disconnect();
    this.intersectionObserver?.disconnect();
    this.motionQuery?.removeEventListener('change', this.onMotionChange);
    document.removeEventListener('visibilitychange', this.onVisibility);
    this.canvas.removeEventListener('wheel', this.onWheel);
    this.canvas.removeEventListener('pointerdown', this.onPointerDown);
    this.canvas.removeEventListener('pointermove', this.onPointerMove);
    this.canvas.removeEventListener('pointerup', this.onPointerUp);
    this.canvas.removeEventListener('pointercancel', this.onPointerUp);
    this.canvas.removeEventListener('webglcontextlost', this.onContextLost);
    this.canvas.removeEventListener('webglcontextrestored', this.onContextRestored);
    // Its parts are the avatar service caches: out of the scene before it is disposed.
    this.stepClick = null;
    for (const tier of ['gold', 'silver', 'bronze'] as const) this.releaseAvatar(tier);
    this.environment.dispose();
    disposeObject(this.scene);
    releaseRenderer(this.renderer);
    this.canvas.remove();
  }

  private releaseAvatar(tier: RankingPodiumStageStep['tier']): void {
    const avatar = this.avatars.get(tier);
    this.stage.attachAvatar(tier, null);
    if (!avatar) return;
    if (avatar.pet) this.scene.remove(avatar.pet);
    this.avatars.delete(tier);
    this.notifyDanceState();
  }

  private get running(): boolean {
    return !this.disposed && !this.contextLost && this.inView && !document.hidden;
  }

  private schedule(): void {
    if (this.raf || !this.running) return;
    this.raf = requestAnimationFrame(this.frame);
  }

  private fit(): void {
    const width = Math.max(1, this.host.clientWidth);
    const height = Math.max(1, this.host.clientHeight);
    this.renderer.setSize(width, height, false);
    this.camera.aspect = width / height;
    const at = this.camera.aspect < NARROW_ASPECT ? BOARD_NARROW_AT : BOARD_AT;
    this.board.group.position.set(at.x, 0, at.z);
    this.camera.updateProjectionMatrix();
    this.schedule();
  }

  private applyQuality(): void {
    this.renderer.setPixelRatio(this.quality.pixelRatio);
    setShadowQuality(this.lights.key, this.quality.level);
    this.renderer.shadowMap.enabled = this.quality.level !== 'low';
    this.fit();
  }

  private readonly frame = (now: number): void => {
    this.raf = 0;
    if (!this.running) return;
    const dt = this.lastFrame ? Math.min(0.1, (now - this.lastFrame) / 1000) : 0;
    if (this.lastFrame && this.quality.sample(now - this.lastFrame)) this.applyQuality();
    this.lastFrame = now;

    if (!this.introStart) this.introStart = now;
    const seconds = this.reducedMotion ? Infinity : (now - this.introStart) / 1000;
    this.stage.pose(seconds, now / 1000, !this.reducedMotion);
    this.environment.update(this.reducedMotion ? 0 : now / 1000);
    this.effects.update(now / 1000, !this.reducedMotion);
    this.title.group.position.y = TITLE_AT.y;
    this.title.group.rotation.y = 0;
    this.avatars.forEach(avatar => avatar.tick(now / 1000, dt, !this.reducedMotion));
    const intro = this.reducedMotion ? 1 : easeOutCubic(Math.min(1, seconds / INTRO_SECONDS));
    if (this.presenting) {
      const shot = this.presentation.advance(dt);
      this.ceremony.update(shot);
      if (!shot) this.skipPresentation();
      else {
        if (shot.tier !== this.presentationTier) {
          this.presentationTier = shot.tier;
          this.danceOnly(shot.tier);
          this.score.cue(shot);
          this.presentationListener?.(shot);
        }
        if (shot.tier) {
          const x = shot.tier === 'gold' ? 0 : shot.tier === 'silver' ? -3.35 : 3.35;
          this.rig.present(
            new THREE.Vector3(
              x,
              shot.tier === 'gold' ? 3.0 : 2.65,
              shot.tier === 'gold' ? 0.85 : -0.25,
            ),
            shot.progress,
            shot.tier === 'gold',
          );
        } else {
          this.board.group.visible = this.boardBeforePresentation;
          this.rig.reset();
        }
      }
    }
    const moving = this.rig.update(this.reducedMotion ? 1 : 0.1, intro);
    this.notifyDanceState();
    this.renderer.render(this.scene, this.camera);

    // Animated: keep going. Reduced motion: only while the camera has somewhere to go.
    if (!this.reducedMotion || moving) this.schedule();
  };

  /** Scrolled away, hidden tab, or back on screen: stop or resume the loop. */
  private readonly onVisibility = (): void => {
    this.score.pause(!this.running);
    if (this.running) {
      this.lastFrame = 0;
      this.quality.reset();
      this.schedule();
    } else {
      cancelAnimationFrame(this.raf);
      this.raf = 0;
    }
  };

  private readonly onMotionChange = (event: MediaQueryListEvent): void => {
    this.reducedMotion = event.matches;
    if (this.reducedMotion) this.skipPresentation();
    this.schedule();
  };

  /** The wheel zooms the camera (and does not scroll the page while the pointer is on it). */
  private readonly onWheel = (event: WheelEvent): void => {
    this.skipPresentation();
    event.preventDefault();
    // Lines and pages (some mice) count for more than pixels.
    const scale = event.deltaMode === 1 ? 33 : event.deltaMode === 2 ? 400 : 1;
    this.rig.zoom(event.deltaY * scale);
    this.schedule();
  };

  private readonly onPointerDown = (event: PointerEvent): void => {
    this.skipPresentation();
    this.dragging = true;
    this.pressedAt = { x: event.clientX, y: event.clientY };
    try {
      this.canvas.setPointerCapture(event.pointerId);
    } catch {
      // A synthetic pointer has nothing to capture.
    }
    this.canvas.style.cursor = 'grabbing';
  };

  private readonly onPointerMove = (event: PointerEvent): void => {
    if (!this.dragging) {
      const { tier, board } = this.overWhat(event);
      this.canvas.style.cursor = tier || board ? 'pointer' : 'grab';
      return;
    }
    this.rig.drag(event.movementX, event.movementY);
    this.schedule();
  };

  private readonly onPointerUp = (event: PointerEvent): void => {
    this.dragging = false;
    const pressed = this.pressedAt;
    this.pressedAt = null;
    // A press that did not drag is a click: on a step, it opens its holder.
    if (pressed && Math.hypot(event.clientX - pressed.x, event.clientY - pressed.y) < 6) {
      this.pick(event);
    }
    this.canvas.style.cursor = 'grab';
  };

  private pointerRay(event: PointerEvent): void {
    const rect = this.canvas.getBoundingClientRect();
    const pointer = new THREE.Vector2(
      ((event.clientX - rect.left) / rect.width) * 2 - 1,
      -((event.clientY - rect.top) / rect.height) * 2 + 1,
    );
    this.raycaster.setFromCamera(pointer, this.camera);
  }

  /** What a pointer is over: a step of the podium, the board, or nothing. */
  private overWhat(event: PointerEvent): {
    tier: RankingPodiumStageStep['tier'] | null;
    board: boolean;
  } {
    this.pointerRay(event);
    const step = this.raycaster.intersectObjects(this.stage.pickables, true)[0];
    const board = this.raycaster.intersectObject(this.board.group, true)[0];
    const tier = this.stage.tierOf(step?.object ?? null);
    // The nearer of the two wins when one stands in front of the other.
    if (tier && board)
      return step.distance <= board.distance ? { tier, board: false } : { tier: null, board: true };
    return { tier, board: !!board };
  }

  /**
   * A click: the first one on the podium or on the board flies the camera to it, and the next one
   * on a step opens who holds it; a click on the empty meadow comes back to the whole view.
   */
  private pick(event: PointerEvent): void {
    const { tier, board } = this.overWhat(event);
    if (tier) {
      this.stepClick?.(tier);
    } else if (board) {
      if (this.focus !== 'board') this.focusOn('board');
    } else if (this.focus !== 'overview' && !this.inspecting) {
      this.resetCamera();
    }
  }

  private focusOn(focus: 'podium' | 'board'): void {
    this.skipPresentation();
    this.focus = focus;
    this.tableViewListener?.(focus === 'board');
    if (focus === 'podium') {
      this.rig.focus(PODIUM_FOCUS.at, PODIUM_FOCUS.zoom);
    } else {
      const at = this.board.group.position;
      const tan = Math.tan(THREE.MathUtils.degToRad(CAMERA_FOV / 2));
      const distance =
        Math.max(
          (this.board.width * BOARD_SCALE) / (2 * tan * this.camera.aspect),
          (this.board.centerY * BOARD_SCALE) / tan,
        ) * 1.15;
      this.rig.focus(
        new THREE.Vector3(at.x, this.board.centerY * BOARD_SCALE, at.z),
        distance / this.rig.distance(this.camera.aspect),
      );
    }
    this.schedule();
  }

  private readonly onContextLost = (event: Event): void => {
    this.skipPresentation();
    event.preventDefault();
    this.contextLost = true;
    cancelAnimationFrame(this.raf);
    this.raf = 0;
  };

  private readonly onContextRestored = (): void => {
    this.contextLost = false;
    this.schedule();
  };
}
