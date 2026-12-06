import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import * as THREE from 'three';

import { TPipe } from '../../../../core/i18n';
import { releaseRenderer } from '../../../../core/three/release-renderer';
import { AvatarModularService } from '../../engine/avatar-modular.service';
import { mentorAvatarConfig } from '../../domain/npc/mentor-look';
import type { AvatarModularConfig } from '../../../harbor/data-access/avatar-config';
import { AvatarAnimationsService } from '../../../harbor/data-access/avatar-animations.service';
import type { AvatarBuild } from '../../engine/avatar-modular.service';

/* ui-review: 3D scene colors (WebGL clear color and lights), not UI theme tokens */
const SCENE_BACKGROUND = 0x0f172a;
/* ui-review: 3D scene clear color (fully transparent black), not a UI theme token */
const TRANSPARENT_CLEAR_COLOR = 0x000000;
/* ui-review: 3D scene proportions in world units (not colors or UI sizes): companion height as a fraction of the guide's */
const COMPANION_HEIGHT = 0.4;
/* ui-review: 3D scene proportions in world units: gap between the guide and the companion */
const COMPANION_GAP = 0.05;
/* ui-review: 3D camera headroom factor so the waving arm, fox and shadow are never clipped */
const TRANSPARENT_FRAMING = 1.7;
/* Profile previews use the available space more closely while keeping the full avatar in frame. */
const PLAYER_PREVIEW_FRAMING = 1.15;
const PREVIEW_KEY_ROTATION = 0.18;
const PREVIEW_DRAG_SENSITIVITY = 0.01;

const normalizeBoneName = (name: string): string => name.replace(/[._]/g, '').toLowerCase();

/**
 * Finds a bone by name, ignoring case, dots and underscores: the rig's `upperarm.r` is
 * `upperarmr` at runtime because GLTFLoader strips the dots from node names.
 */
export function findBone(root: THREE.Object3D, name: string): THREE.Bone | null {
  const wanted = normalizeBoneName(name);
  let found: THREE.Bone | null = null;
  root.traverse(o => {
    if (!found && (o as THREE.Bone).isBone && normalizeBoneName(o.name) === wanted) {
      found = o as THREE.Bone;
    }
  });
  return found;
}

const RIG_BONE_NAMES = [
  'hips',
  'spine',
  'chest',
  'head',
  'upperarml',
  'lowerarml',
  'wristl',
  'upperarmr',
  'lowerarmr',
  'wristr',
] as const;
type RigBoneName = (typeof RIG_BONE_NAMES)[number];

/**
 * Where a hanging arm points: down, drifting a little away from the body. `outwardSign` is the
 * side of the body the arm is on (-1 camera-left, 1 camera-right).
 */
export function relaxedArmDirection(outwardSign: number, outward = 0.3): THREE.Vector3 {
  return new THREE.Vector3(Math.sign(outwardSign) * outward, -1, 0).normalize();
}

const AXIS_X = new THREE.Vector3(1, 0, 0);
const AXIS_Y = new THREE.Vector3(0, 1, 0);
const AXIS_Z = new THREE.Vector3(0, 0, 1);

/** Turns `bone` by `angle` radians around a WORLD axis (the rig's local axes are unknown). */
function rotateBone(bone: THREE.Object3D, axis: THREE.Vector3, angle: number): void {
  bone.updateWorldMatrix(true, false);
  const boneWorld = bone.getWorldQuaternion(new THREE.Quaternion());
  const parentWorld = bone.parent?.getWorldQuaternion(new THREE.Quaternion());
  const turned = new THREE.Quaternion().setFromAxisAngle(axis, angle).multiply(boneWorld);
  bone.quaternion.copy(parentWorld ? parentWorld.invert().multiply(turned) : turned);
  bone.updateWorldMatrix(false, true);
}

/** Flat, soft, transparent disc that plants a character on the ground. */
function createContactShadow(radius: number): THREE.Mesh {
  const size = 64;
  const data = new Uint8Array(size * size * 4);
  for (let y = 0; y < size; y++) {
    for (let x = 0; x < size; x++) {
      const d = Math.hypot(x - size / 2 + 0.5, y - size / 2 + 0.5) / (size / 2);
      const alpha = Math.max(0, 1 - d) ** 1.5;
      /* ui-review: 3D shadow texel, black with computed alpha; not a UI theme token */
      data.set([0, 0, 0, Math.round(alpha * 150)], (y * size + x) * 4);
    }
  }
  const texture = new THREE.DataTexture(data, size, size, THREE.RGBAFormat);
  texture.needsUpdate = true;
  const mesh = new THREE.Mesh(
    new THREE.CircleGeometry(radius, 32),
    new THREE.MeshBasicMaterial({ map: texture, transparent: true, depthWrite: false }),
  );
  mesh.rotation.x = -Math.PI / 2;
  return mesh;
}

/** Rotates `bone` (in its parent space) so the direction to `child` points along `target`. */
function aimBone(bone: THREE.Object3D, child: THREE.Object3D, target: THREE.Vector3): void {
  bone.updateWorldMatrix(true, true);
  const dir = child
    .getWorldPosition(new THREE.Vector3())
    .sub(bone.getWorldPosition(new THREE.Vector3()))
    .normalize();
  const boneWorld = bone.getWorldQuaternion(new THREE.Quaternion());
  const parentWorld = bone.parent?.getWorldQuaternion(new THREE.Quaternion()) ?? boneWorld.clone();
  const turned = new THREE.Quaternion().setFromUnitVectors(dir, target.normalize());
  bone.quaternion.copy(parentWorld.invert().multiply(turned.multiply(boneWorld)));
  bone.updateWorldMatrix(false, true);
}

/**
 * 3D preview of an avatar: the guide (Archibaldo, the mage the world builds) or the appearance it
 * is given, turning slowly (still when the user prefers reduced motion). Without WebGL it shows a
 * short note instead. Only presentation.
 */
@Component({
  selector: 'app-mentor-preview',
  imports: [TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div
      class="preview"
      [class.transparent]="transparent()"
      [class.companion]="!!companion()"
      [class.player-preview]="!!avatarConfig()"
      [attr.role]="avatarConfig() ? 'group' : null"
      [attr.tabindex]="avatarConfig() ? 0 : null"
      [attr.aria-label]="avatarConfig() ? ('mentorEditor.rotateHint' | t) : null"
      (keydown)="onPreviewKeydown($event)"
      (pointerdown)="onPointerDown($event)"
      (pointermove)="onPointerMove($event)"
      (pointerup)="onPointerEnd($event)"
      (pointercancel)="onPointerEnd($event)"
    >
      <canvas
        #canvas
        class="preview-canvas"
        role="img"
        [attr.aria-label]="'mentorEditor.previewAria' | t: { name: name() }"
      ></canvas>
      @if (!webgl()) {
        <p class="preview-note">{{ 'mentorEditor.noPreview' | t }}</p>
      }
    </div>
  `,
  styleUrl: './mentor-preview.component.css',
})
export class MentorPreviewComponent {
  /** Name of the guide, for the screen reader description. */
  readonly name = input.required<string>();
  /** Renders without the scene background so the guide stands on the page. */
  readonly transparent = input(false);
  /** Optional full character appearance for compact player-profile previews. */
  readonly avatarConfig = input<AvatarModularConfig | null>(null);
  /** Faces the camera and waves with the right arm instead of turning slowly. */
  readonly waving = input(false);
  /** Pet id (e.g. 'fox') that stands beside the guide, on the side opposite his waving arm. */
  readonly companion = input<string | null>(null);
  /** Optional custom framing distance multiplier. */
  readonly framing = input<number | null>(null);
  /** Current player yaw is kept outside the rebuilt model so changing cosmetics preserves rotation. */
  readonly rotationY = signal(0);

  protected readonly webgl = signal(true);

  private readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('canvas');
  private readonly avatars = inject(AvatarModularService);
  private readonly animations = inject(AvatarAnimationsService);
  private avatarBuild: AvatarBuild | null = null;
  private currentAvatarConfig: AvatarModularConfig | null = null;
  private mixer: THREE.AnimationMixer | null = null;

  private renderer: THREE.WebGLRenderer | null = null;
  private readonly scene = new THREE.Scene();
  private readonly camera = new THREE.PerspectiveCamera(30, 3 / 4, 0.01, 100);
  private guide: THREE.Group | null = null;
  private frame = 0;
  private build = 0;
  private destroyed = false;
  private rig: Partial<Record<RigBoneName, THREE.Bone>> = {};
  private readonly rest = new Map<THREE.Bone, THREE.Quaternion>();
  private armSide = -1;
  private shadows: THREE.Mesh[] = [];
  private pet: THREE.Group | null = null;
  private petFitted = false;
  private lastTime = 0;
  private observer: ResizeObserver | null = null;
  private guideBox: THREE.Box3 | null = null;
  private dragPointerId: number | null = null;
  private previousPointerX: number | null = null;

  constructor() {
    afterNextRender(() => this.start());
    effect(() => {
      this.avatarConfig();
      if (this.renderer) void this.show();
    });
    inject(DestroyRef).onDestroy(() => this.stop());
  }

  /** Rotate with arrow keys so the 3D editor is usable without dragging. */
  onPreviewKeydown(event: KeyboardEvent): void {
    if (!this.avatarConfig()) return;
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
    event.preventDefault();
    this.setPlayerRotation(
      this.rotationY() +
        (event.key === 'ArrowRight' ? PREVIEW_KEY_ROTATION : -PREVIEW_KEY_ROTATION),
    );
  }

  onPointerDown(event: PointerEvent): void {
    if (!this.avatarConfig() || !event.isPrimary || event.button !== 0) return;
    this.dragPointerId = event.pointerId;
    this.previousPointerX = event.clientX;
    (event.currentTarget as HTMLElement).setPointerCapture?.(event.pointerId);
  }

  onPointerMove(event: PointerEvent): void {
    if (event.pointerId !== this.dragPointerId || this.previousPointerX === null) return;
    const delta = event.clientX - this.previousPointerX;
    this.previousPointerX = event.clientX;
    this.setPlayerRotation(this.rotationY() + delta * PREVIEW_DRAG_SENSITIVITY);
  }

  onPointerEnd(event: PointerEvent): void {
    if (event.pointerId !== this.dragPointerId) return;
    this.dragPointerId = null;
    this.previousPointerX = null;
  }

  private setPlayerRotation(yaw: number): void {
    this.rotationY.set(yaw);
    if (this.guide && this.avatarConfig()) this.guide.rotation.y = yaw;
  }

  private start(): void {
    const canvas = this.canvas().nativeElement;
    try {
      this.renderer = new THREE.WebGLRenderer({
        canvas,
        antialias: true,
        alpha: this.transparent(),
      });
    } catch {
      this.webgl.set(false);
      return;
    }
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    this.resize();
    // The buffer and the camera always follow the box CSS actually gives the canvas.
    if (typeof ResizeObserver !== 'undefined') {
      this.observer = new ResizeObserver(() => this.resize());
      this.observer.observe(canvas);
    }
    if (this.transparent()) this.renderer.setClearColor(TRANSPARENT_CLEAR_COLOR, 0);
    else this.scene.background = new THREE.Color(SCENE_BACKGROUND);
    this.scene.add(new THREE.HemisphereLight(0xffedd5, 0x334155, 1.4));
    const sun = new THREE.DirectionalLight(0xffffff, 2);
    sun.position.set(-2, 4, 3);
    this.scene.add(sun);
    void this.show();
    const still = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
    const loop = (): void => {
      if (this.destroyed || !this.renderer) return;
      const now = performance.now() / 1000;
      const dt = Math.min(now - (this.lastTime || now), 0.1);
      this.lastTime = now;
      if (this.avatarConfig()) {
        // The assembler's tick positions flying pets and advances their animation/RGB effects.
        if (!still) {
          this.avatarBuild?.tick(now, dt);
          this.mixer?.update(dt);
        }
      } else this.placeCompanion();
      // The idle clip advances first; the procedural arm pose is written afterwards.
      if (!still && !this.avatarConfig())
        (this.pet?.userData['mixer'] as THREE.AnimationMixer | undefined)?.update(dt);
      if (this.waving()) this.animate(now, still);
      else if (this.guide && !still && !this.avatarConfig()) this.guide.rotation.y += 0.008;
      this.renderer.render(this.scene, this.camera);
      this.frame = requestAnimationFrame(loop);
    };
    loop();
  }

  /** Builds the guide (or the given appearance) and frames it; a slower build never replaces a newer one. */
  private async show(): Promise<void> {
    const ticket = ++this.build;
    let group: THREE.Group;
    let built: Awaited<ReturnType<AvatarModularService['buildAvatar']>>;
    const companion = this.companion();
    const config =
      this.avatarConfig() ??
      (companion ? { ...mentorAvatarConfig(), pet: companion } : mentorAvatarConfig());
    try {
      if (this.avatarConfig() && this.avatarBuild?.updateInPlace && this.currentAvatarConfig) {
        const prevClass =
          this.currentAvatarConfig.topStyle || this.currentAvatarConfig.characterClass || 'Knight';
        const nextClass = config.topStyle || config.characterClass || 'Knight';

        if (prevClass === nextClass) {
          const prevSnapshot = structuredClone(this.currentAvatarConfig);
          this.currentAvatarConfig = structuredClone(config);
          const { groundPetChanged } = await this.avatarBuild.updateInPlace(prevSnapshot, config);
          if (this.destroyed || ticket !== this.build) return;

          this.avatarBuild.tick(0, 0);
          if (groundPetChanged) {
            if (this.pet) this.scene.remove(this.pet);
            this.pet = this.avatarBuild.groundPet;
            this.petFitted = false;
            if (this.pet) this.scene.add(this.pet);
          }
          return;
        }
      }

      built = await this.avatars.buildAvatar(config);
      group = built.group;
    } catch {
      return;
    }
    if (this.destroyed || ticket !== this.build) {
      built.detach();
      return;
    }
    // Player previews use the same rig clip and pet positioning as the harbor, including reduced motion.
    let mixer: THREE.AnimationMixer | null = null;
    if (this.avatarConfig()) {
      try {
        const clips = await this.animations.loadClips();
        const idle = clips.find(clip => clip.name.toLowerCase() === 'idle_a');
        if (idle) {
          mixer = new THREE.AnimationMixer(built.body);
          mixer.clipAction(idle).play();
          mixer.update(0);
        }
      } catch {
        // A missing animation must not prevent changing or saving appearance.
      }
    }
    if (this.destroyed || ticket !== this.build) {
      mixer?.stopAllAction();
      mixer?.uncacheRoot(built.body);
      built.detach();
      return;
    }
    this.releaseAvatar();
    this.avatarBuild = built;
    this.currentAvatarConfig = this.avatarConfig() ? structuredClone(config) : null;
    this.mixer = mixer;
    if (this.avatarConfig()) built.tick(0, 0);
    if (this.guide) this.scene.remove(this.guide);
    group.rotation.y = this.avatarConfig()
      ? this.rotationY()
      : this.waving()
        ? 0
        : (this.guide?.rotation.y ?? 0.4);
    this.rig = {};
    this.rest.clear();
    if (this.waving()) {
      for (const name of RIG_BONE_NAMES) {
        const bone = findBone(group, name);
        if (bone) {
          this.rig[name] = bone;
          this.rest.set(bone, bone.quaternion.clone());
        }
      }
      group.updateMatrixWorld(true);
      // The character's right arm is on the -x side while it faces the camera.
      const upper = this.rig.upperarmr;
      this.armSide = upper ? Math.sign(upper.getWorldPosition(new THREE.Vector3()).x) || -1 : -1;
    }
    this.guide = group;
    this.scene.add(group);
    if (this.pet) this.scene.remove(this.pet);
    this.pet = built.groundPet;
    this.petFitted = false;
    if (this.pet) this.scene.add(this.pet);
    // Frame the player body only: pet models and flight positions must not change the zoom.
    const box = new THREE.Box3().setFromObject(this.avatarConfig() ? built.body : group);
    const size = box.getSize(new THREE.Vector3());
    const center = box.getCenter(new THREE.Vector3());
    // Flying pets must not shift the player away from the center of the preview column.
    if (this.avatarConfig())
      center.x = new THREE.Box3().setFromObject(built.body).getCenter(new THREE.Vector3()).x;
    const framingHeight = this.avatarConfig() && built.baseHeight ? built.baseHeight : size.y;
    const framingFactor =
      this.framing() ??
      (this.avatarConfig()
        ? PLAYER_PREVIEW_FRAMING
        : this.transparent()
          ? TRANSPARENT_FRAMING
          : 1.25);
    const distance =
      (framingHeight / 2 / Math.tan(THREE.MathUtils.degToRad(this.camera.fov / 2))) * framingFactor;
    // With a companion the pair is centred: the pet stands on the +x side (the guide's left).
    // Looking a bit above the middle puts the feet lower in the frame: less dead space under them.
    // Center player previews on the complete body so the camera does not crop the legs.
    const lookUp = this.avatarConfig() ? 0 : this.transparent() ? 0.15 : 0.05;
    const shift = this.pet && !this.avatarConfig() ? size.y * 0.25 : 0;
    const targetY =
      this.avatarConfig() && built.baseHeight
        ? box.min.y + built.baseHeight * 0.5
        : center.y + size.y * lookUp;
    this.camera.position.set(center.x + shift, targetY, center.z + distance);
    this.camera.lookAt(center.x + shift, targetY, center.z);
    this.guideBox = box;
    this.clearShadows();
    if (this.transparent()) this.addShadow(center.x, box.min.y, center.z, size.y * 0.3);
  }

  /** Once the pet model has loaded: sizes it against the guide and stands it beside him. */
  private placeCompanion(): void {
    const pet = this.pet;
    const guide = this.guideBox;
    if (!pet || !guide || this.petFitted || !pet.children.length) return;
    this.petFitted = true;
    pet.scale.setScalar(1);
    const own = new THREE.Box3().setFromObject(pet).getSize(new THREE.Vector3());
    pet.scale.setScalar((guide.getSize(new THREE.Vector3()).y * COMPANION_HEIGHT) / (own.y || 1));
    // Turned slightly toward the guide (-x), still mostly facing the camera.
    pet.rotation.y = -0.45;
    const fit = new THREE.Box3().setFromObject(pet);
    pet.position.set(
      guide.max.x + COMPANION_GAP - fit.min.x,
      guide.min.y - fit.min.y,
      guide.getCenter(new THREE.Vector3()).z,
    );
    if (this.transparent()) {
      const petBox = new THREE.Box3().setFromObject(pet);
      const c = petBox.getCenter(new THREE.Vector3());
      this.addShadow(c.x, petBox.min.y, c.z, petBox.getSize(new THREE.Vector3()).x * 0.6);
    }
  }

  /**
   * The rig has no wave clip, so the pose is procedural: every bone resets to rest first (offsets
   * never accumulate), then small out-of-phase motions are layered on, the waving arm last.
   * `still` keeps the raised arm and skips the idle motion.
   */
  private animate(t: number, still: boolean): void {
    const { hips, spine, chest, head, upperarml, lowerarml, wristl } = this.rig;
    const { upperarmr, lowerarmr, wristr } = this.rig;
    for (const [bone, q] of this.rest) bone.quaternion.copy(q);
    this.guide?.updateMatrixWorld(true);
    // The left arm hangs relaxed whatever the rig's rest pose is (it may be an A or T pose).
    if (upperarml && lowerarml && wristl) {
      const out = relaxedArmDirection(-this.armSide);
      aimBone(upperarml, lowerarml, out);
      // About 17 degrees of abduction for the upper arm, a little more for the forearm.
      aimBone(lowerarml, wristl, relaxedArmDirection(-this.armSide, 0.42));
    }
    if (!still) {
      if (hips) {
        rotateBone(hips, AXIS_Z, 0.035 * Math.sin(t * 0.9));
        rotateBone(hips, AXIS_Y, 0.05 * Math.sin(t * 0.55 + 1));
      }
      // Breathing, about 0.25 Hz.
      if (spine) rotateBone(spine, AXIS_X, 0.025 * Math.sin(t * 1.57));
      if (chest) {
        rotateBone(chest, AXIS_X, 0.02 * Math.sin(t * 1.57 + 0.4));
        rotateBone(chest, AXIS_Z, -0.03 * Math.sin(t * 0.9));
      }
      if (head) {
        // Drifts around, and now and then glances toward the companion (+x).
        const glance = Math.max(0, Math.sin(t * 0.4 + 1)) ** 3 * 0.45;
        rotateBone(head, AXIS_Y, 0.12 * Math.sin(t * 0.5) + glance);
        rotateBone(head, AXIS_X, 0.05 * Math.sin(t * 0.7 + 2));
        rotateBone(head, AXIS_Z, 0.04 * Math.sin(t * 0.6 + 4));
      }
      // The resting arm sways a little instead of hanging frozen.
      if (upperarml) rotateBone(upperarml, AXIS_Z, 0.03 * Math.sin(t * 0.9 + 2));
    }
    if (!upperarmr || !lowerarmr || !wristr) return;
    const side = this.armSide;
    // Upper arm raised about 30 degrees above horizontal, well out to the side so it clears the head.
    const lift = still ? 0 : 0.06 * Math.sin(t * 1.2);
    aimBone(upperarmr, lowerarmr, new THREE.Vector3(side * 1.8, 1 + lift, 0));
    // The forearm swings between vertical and 55 degrees outward (never toward the head): the wave.
    const swing = still ? 0.5 : 0.5 + 0.45 * Math.sin(t * 8);
    aimBone(lowerarmr, wristr, new THREE.Vector3(side * Math.sin(swing), Math.cos(swing), 0));
    // The hand follows through a beat later.
    if (!still) rotateBone(wristr, AXIS_Z, 0.35 * Math.sin(t * 8 - 1.2));
  }

  private addShadow(x: number, y: number, z: number, radius: number): void {
    const shadow = createContactShadow(radius);
    shadow.position.set(x, y + 0.002, z);
    this.scene.add(shadow);
    this.shadows.push(shadow);
  }

  private clearShadows(): void {
    for (const shadow of this.shadows) {
      this.scene.remove(shadow);
      shadow.geometry.dispose();
      const material = shadow.material as THREE.MeshBasicMaterial;
      material.map?.dispose();
      material.dispose();
    }
    this.shadows = [];
  }

  /** Syncs drawing buffer and camera aspect with the rendered canvas box. */
  private resize(): void {
    if (!this.renderer) return;
    const { width, height } = this.canvas().nativeElement.getBoundingClientRect();
    // No layout (e.g. a test DOM): fall back to the editor's default 3:4 box.
    const w = width > 0 && height > 0 ? width : 240;
    const h = width > 0 && height > 0 ? height : 320;
    this.renderer.setSize(w, h, false);
    this.camera.aspect = w / h;
    this.camera.updateProjectionMatrix();
  }

  private stop(): void {
    this.observer?.disconnect();
    this.destroyed = true;
    cancelAnimationFrame(this.frame);
    this.pet = null;
    this.releaseAvatar();
    this.clearShadows();
    releaseRenderer(this.renderer);
    this.renderer = null;
  }

  /** Scene-owned mixers are released; shared cached geometries remain owned by the avatar service. */
  private releaseAvatar(): void {
    this.mixer?.stopAllAction();
    if (this.avatarBuild) this.mixer?.uncacheRoot(this.avatarBuild.body);
    this.mixer = null;
    this.avatarBuild?.detach();
    this.avatarBuild = null;
    this.currentAvatarConfig = null;
  }
}
