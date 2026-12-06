import * as THREE from 'three';
import { AssetCacheService } from './asset-cache.service';
import { isAssetLoadCancelled } from './asset-load-cancelled';
import { AvatarDancePlayback } from '../../harbor/data-access/avatar-dance-playback';
import type { AvatarBuild } from './avatar-modular.service';
import type { View } from './camera-controller';
import type { Avatar } from '../domain/world-gen/world-gen';
import { insideAny, pushOutside, type GroundCircle } from '../domain/world-gen/stand-spot';
import { GroundPetFollower } from './ground-pet-follower';

export type Collider = GroundCircle;

export interface FogFrontier {
  x: number;
  z: number;
  dx: number;
  dz: number;
}

// Base speed (+20% over the original 1.6) and run multiplier (Shift).
const SPEED_BASE = 1.92;
const MULT_RUN = 1.75;
// Third-person turn (rad/s): A/D turn, W/S advance (tank controls).
const VEL_TURN = 2.6;
const MOVE_KEYS = ['w', 'a', 's', 'd', 'arrowup', 'arrowdown', 'arrowleft', 'arrowright'];

export class CharacterController {
  /** Shared ground sampler; flat legacy layouts retain their previous behaviour. */
  terrainHeight: (x: number, z: number) => number = () => 0;
  public char: THREE.Group | null = null;
  public mixer: THREE.AnimationMixer | null = null;

  private walkClip: THREE.AnimationClip | null = null;
  private runClip: THREE.AnimationClip | null = null;
  private idleClip: THREE.AnimationClip | null = null;
  private curAction: THREE.AnimationAction | null = null;
  /** The emote on the student's character; it ends on its own, or when they move. */
  private emote: AvatarDancePlayback | null = null;
  private keys = new Set<string>();
  private disposers: (() => void)[] = [];
  private wallToastAt = 0;
  private target: { x: number; z: number } | null = null;
  /** Points still to walk after `target` (a route along the road), in order. */
  private route: { x: number; z: number }[] = [];
  private stuckFrames = 0;
  /** Modular avatar effects (RGB + pets): advanced by the world loop. */
  private fxTick: ((t: number, dt: number) => void) | null = null;
  private groundPet: THREE.Object3D | null = null;
  private readonly groundPetFollower: GroundPetFollower;
  private petWalkable: Set<string> | null = null;
  private petColliders: readonly Collider[] = [];
  private avatarBuild: AvatarBuild | null = null;
  private stepElapsed = 0;
  private inputBlocked = false;
  /** Body without pet (what is hidden in first person). */
  private body: THREE.Object3D | null = null;

  constructor(
    private assets: AssetCacheService,
    private sx: number,
    private sz: number,
    private readonly onFootstep?: (running: boolean) => void,
  ) {
    this.groundPetFollower = new GroundPetFollower(
      sx * 0.5,
      sx * SPEED_BASE,
      (x, z) => this.terrainHeight(x, z),
      (x, z) =>
        (this.petWalkable?.has(this.hexAt(x, z)) ?? true) &&
        !insideAny({ x, z }, this.petColliders, this.sx * 0.12),
    );
  }

  bindInput(canvas?: HTMLCanvasElement): void {
    const kd = (e: KeyboardEvent): void => {
      if (
        this.inputBlocked ||
        e.defaultPrevented ||
        (e.target instanceof Element &&
          e.target.closest(
            'input, textarea, select, [role="dialog"], [contenteditable]:not([contenteditable="false"])',
          ))
      )
        return;
      const k = e.key.toLowerCase();
      // Space belongs to the focused HUD control; WASD/arrows may still steer after a click.
      if (
        k === ' ' &&
        e.target instanceof Element &&
        e.target.closest('button, [role="button"], a[href], summary')
      )
        return;
      if (['arrowup', 'arrowdown', 'arrowleft', 'arrowright', ' '].includes(k)) e.preventDefault();
      if (['w', 'a', 's', 'd', 'arrowup', 'arrowdown', 'arrowleft', 'arrowright'].includes(k)) {
        this.clearTarget(); // the keyboard takes control (also of a route)
      }
      this.keys.add(k);
    };
    const ku = (e: KeyboardEvent): void => {
      this.keys.delete(e.key.toLowerCase());
    };
    const stop = (): void => this.stopMovement();
    const visibility = (): void => {
      if (document.visibilityState !== 'visible') stop();
    };
    // ponytail: pressing any control outside the canvas (including HUD buttons over the map) intentionally
    // cancels the active walk so the avatar does not enter a tower, chest, or portal while the user
    // interacts with the HUD; HUD node-navigation actions assign their new route on the subsequent click.
    const outside = (event: Event): void => {
      if (canvas && event.target instanceof Node && !canvas.contains(event.target)) stop();
    };

    window.addEventListener('keydown', kd);
    window.addEventListener('keyup', ku);
    window.addEventListener('blur', stop);
    document.addEventListener('visibilitychange', visibility);
    document.addEventListener('pointerdown', outside, true);

    this.disposers.push(() => {
      window.removeEventListener('keydown', kd);
      window.removeEventListener('keyup', ku);
      window.removeEventListener('blur', stop);
      document.removeEventListener('visibilitychange', visibility);
      document.removeEventListener('pointerdown', outside, true);
    });
  }

  /** A lost focus may swallow keyup; discard both held keys and the entire click route. */
  private stopMovement(): void {
    this.keys.clear();
    this.clearTarget();
    this.stepElapsed = 0;
    this.play(this.idleClip);
  }

  setInputBlocked(blocked: boolean): void {
    this.inputBlocked = blocked;
    this.keys.clear();
    // Opening an overlay stops movement; releasing it must preserve a newly requested node trip.
    if (blocked) this.clearTarget();
    this.stepElapsed = 0;
  }

  /** Click-to-move destination (left click / tap). */
  setTarget(x: number, z: number): void {
    this.route = [];
    this.target = { x, z };
  }

  /** Walks through every point in order (e.g. the road to a node), stopping at the last one. */
  setRoute(points: { x: number; z: number }[]): void {
    const [first, ...rest] = points;
    this.target = first ?? null;
    this.route = first ? rest : [];
  }

  clearTarget(): void {
    this.target = null;
    this.route = [];
  }

  hasTarget(): boolean {
    return this.target !== null;
  }

  /** Read-only navigation preview; the minimap never changes movement state. */
  remainingRoute(): readonly { x: number; z: number }[] {
    return this.target ? [this.target, ...this.route] : [];
  }

  async loadAnimations(): Promise<void> {
    try {
      const [mclips, gclips] = await Promise.all([
        this.assets.loadClips('/assets/roadmap/world/characters/Rig_Medium_MovementBasic.glb'),
        this.assets.loadClips('/assets/roadmap/world/characters/Rig_Medium_General.glb'),
      ]);
      this.walkClip =
        mclips.find(c => /walk/i.test(c.name)) ?? mclips.find(c => /run/i.test(c.name)) ?? null;
      // Run with Shift: Running_A/B from the same GLB; if missing, it runs with the walk one.
      this.runClip = mclips.find(c => /run/i.test(c.name)) ?? this.walkClip;
      this.idleClip = gclips.find(c => /idle/i.test(c.name)) ?? null;
    } catch (error) {
      if (isAssetLoadCancelled(error)) throw error;
      this.walkClip = null;
      this.runClip = null;
      this.idleClip = null;
    }
  }

  async setAvatar(avatar: Avatar | AvatarBuild, scene: THREE.Scene): Promise<void> {
    this.groundPetFollower.reset();
    const prevPos = this.char?.position ? this.char.position.clone() : null;
    const prevRot = this.char?.rotation.y ?? 0;

    if (this.char) {
      scene.remove(this.char);
      this.stopEmote(true);
      this.mixer?.stopAllAction();
      this.mixer = null;
      this.curAction = null;
    }
    if (this.groundPet) {
      this.groundPet.parent?.remove(this.groundPet);
      this.groundPet = null;
    }
    this.avatarBuild?.detach();
    this.avatarBuild = null;
    this.fxTick = null;

    let g: THREE.Group;
    let h: number;
    if (typeof avatar === 'string') {
      g = await this.assets.load(`/assets/roadmap/world/characters/${avatar}.glb`);
      this.body = g;
      h = new THREE.Box3().setFromObject(g).getSize(new THREE.Vector3()).y || 1;
    } else {
      // Modular character created in the avatar editor: it already comes assembled.
      this.avatarBuild = avatar;
      g = avatar.group;
      this.body = avatar.body;
      // Preview/city composition (body at 0.32, pet unscaled): it is
      // normalized by the body to match that proportion instead of measuring the
      // whole group (the orbit would inflate the height and shrink everything).
      h =
        avatar.baseHeight > 0
          ? avatar.baseHeight
          : new THREE.Box3().setFromObject(g).getSize(new THREE.Vector3()).y || 1;
      if (avatar.groundPet) {
        this.groundPet = avatar.groundPet;
        scene.add(avatar.groundPet);
      }
      const motion = (pet: THREE.Group, _time: number, dt: number): boolean =>
        this.groundPetFollower.update(pet, g, dt);
      this.fxTick = (t, dt): void => avatar.tick(t, dt, motion);
    }
    const scale = (this.sx / h) * 0.5625;
    g.scale.setScalar(scale);
    // The ground pet lives at scene level (same as in preview/city):
    // it is scaled separately to accompany the body's normalization.
    this.groundPet?.scale.multiplyScalar(scale);
    g.traverse(o => {
      if ((o as THREE.Mesh).isMesh) o.castShadow = true;
    });

    if (prevPos) {
      g.position.copy(prevPos);
      g.rotation.y = prevRot;
    }

    this.char = g;
    scene.add(g);

    try {
      this.mixer = new THREE.AnimationMixer(g);
    } catch {
      this.mixer = null;
    }
  }

  play(clip: THREE.AnimationClip | null): void {
    if (!clip || !this.mixer) return;
    if (this.curAction?.getClip() === clip) return;
    const next = this.mixer.clipAction(clip);
    this.curAction?.fadeOut(0.15);
    next.reset().fadeIn(0.15).play();
    this.curAction = next;
  }

  /**
   * Plays an emote clip once from the standing pose and goes back to idle when it ends.
   * Refused while the character walks; moving or a click destination cuts it short.
   */
  playEmote(clip: THREE.AnimationClip): boolean {
    if (!this.mixer || !this.char || this.inputBlocked || this.isMoving()) return false;
    this.play(this.idleClip);
    this.emote ??= new AvatarDancePlayback(this.mixer, this.curAction);
    this.emote.play(clip);
    return true;
  }

  isEmoting(): boolean {
    return this.emote?.playing ?? false;
  }

  /** Back to the idle pose; `immediate` skips the blend (rebuilt or leaving avatar). */
  stopEmote(immediate = false): void {
    this.emote?.stop(immediate);
    if (immediate) this.emote = null;
  }

  private isMoving(): boolean {
    return this.target !== null || [...this.keys].some(k => MOVE_KEYS.includes(k));
  }

  hexAt(x: number, z: number): string {
    const rf = z / this.sz;
    const qf = x / this.sx - rf / 2;
    const yf = -qf - rf;
    let q = Math.round(qf);
    const y = Math.round(yf);
    let r = Math.round(rf);
    if (Math.abs(q - qf) > Math.abs(y - yf) && Math.abs(q - qf) > Math.abs(r - rf)) q = -y - r;
    else if (Math.abs(y - yf) <= Math.abs(r - rf)) r = -q - y;
    return `${q},${r}`;
  }

  update(
    dt: number,
    t: number,
    camYaw: number,
    isLocked: boolean,
    colliders: Collider[],
    walkableHexes: Set<string>,
    maxRadius: number,
    frontier: FogFrontier | null,
    onHitBarrier?: () => void,
    view: View = 'free',
  ): void {
    const char = this.char;
    if (!char) return;
    this.petWalkable = walkableHexes;
    this.petColliders = colliders;
    isLocked ||= this.inputBlocked;

    const f = new THREE.Vector2(-Math.sin(camYaw), -Math.cos(camYaw));
    const r = new THREE.Vector2(-f.y, f.x);
    const mv = new THREE.Vector2(0, 0);
    let seekingTarget = false;

    if (!isLocked) {
      if (view === 'third') {
        // Tank controls: A/D turn in place, W/S advance along the front.
        // (With strafe + instant turn, A/D fed back into the turn and the
        // character pirouetted without moving.)
        const left = this.keys.has('a') || this.keys.has('arrowleft') ? 1 : 0;
        const right = this.keys.has('d') || this.keys.has('arrowright') ? 1 : 0;
        char.rotation.y += (left - right) * VEL_TURN * dt;
        const av =
          (this.keys.has('w') || this.keys.has('arrowup') ? 1 : 0) -
          (this.keys.has('s') || this.keys.has('arrowdown') ? 1 : 0);
        if (av !== 0) {
          mv.set(Math.sin(char.rotation.y) * av, Math.cos(char.rotation.y) * av);
        }
      } else {
        if (this.keys.has('w') || this.keys.has('arrowup')) mv.add(f);
        if (this.keys.has('s') || this.keys.has('arrowdown')) mv.sub(f);
        if (this.keys.has('d') || this.keys.has('arrowright')) mv.add(r);
        if (this.keys.has('a') || this.keys.has('arrowleft')) mv.sub(r);
      }
      if (mv.lengthSq() === 0 && this.target && char) {
        const dx = this.target.x - char.position.x;
        const dz = this.target.z - char.position.z;
        // A route's middle points are passed loosely (wider radius), so the walk does not zigzag
        const reach = this.route.length ? 0.5 : 0.3;
        if (Math.hypot(dx, dz) < reach) {
          this.target = this.route.shift() ?? null; // arrived: next point of the route, or stop
        } else {
          mv.set(dx, dz);
          seekingTarget = true;
        }
      }
    } else {
      this.clearTarget();
    }

    const moving = mv.lengthSq() > 0;
    // Walking, or a blocked overlay, ends the emote: the character must not slide while dancing.
    if (this.emote && (moving || isLocked)) this.stopEmote(true);
    const emoting = this.isEmoting();
    const px0 = char.position.x;
    const pz0 = char.position.z;
    // Run with Shift: 75% faster than walking (which is already 20% more than before).
    const running = moving && this.keys.has('shift');

    if (moving) {
      mv.normalize();
      const sp = this.sx * SPEED_BASE * (running ? MULT_RUN : 1) * dt;
      char.position.x += mv.x * sp;
      char.position.z += mv.y * sp;
      // In tank mode A/D command the turn: auto-facing would flip the character on
      // S (per-frame flip-flop, zero displacement). It only faces when following
      // a click destination.
      if (view !== 'third' || seekingTarget) char.rotation.y = Math.atan2(mv.x, mv.y);
      this.play(running ? this.runClip : this.walkClip);
      if (!this.mixer) char.position.y = Math.abs(Math.sin(t * (running ? 14 : 10))) * 0.08;
    } else if (!emoting) {
      this.play(this.idleClip);
      if (!this.mixer) char.position.y = 0;
    }

    for (const c of colliders) pushOutside(char.position, c, this.sx * 0.25);

    // Island boundary clamp
    const dc = Math.hypot(char.position.x, char.position.z);
    if (dc > maxRadius) {
      char.position.x *= maxRadius / dc;
      char.position.z *= maxRadius / dc;
    }

    // Water constraint
    if (moving && !walkableHexes.has(this.hexAt(char.position.x, char.position.z))) {
      char.position.x = px0;
      char.position.z = pz0;
    }

    // Fog barrier constraint
    if (frontier) {
      const along =
        (char.position.x - frontier.x) * frontier.dx + (char.position.z - frontier.z) * frontier.dz;
      if (along > 0) {
        char.position.x -= frontier.dx * along;
        char.position.z -= frontier.dz * along;
        const now = performance.now();
        if (now - this.wallToastAt > 5000) {
          this.wallToastAt = now;
          onHitBarrier?.();
        }
      }
    }

    // Unreachable destination (water/wall): if it does not advance, it is cancelled
    if (seekingTarget) {
      if (Math.hypot(char.position.x - px0, char.position.z - pz0) < 0.0005) {
        this.stuckFrames++;
        if (this.stuckFrames > 60) {
          this.clearTarget();
          this.stuckFrames = 0;
        }
      } else {
        this.stuckFrames = 0;
      }
    } else {
      this.stuckFrames = 0;
    }

    if (
      Math.abs(
        this.terrainHeight(char.position.x, char.position.z) - this.terrainHeight(px0, pz0),
      ) >
      this.sx * 0.3 + 1e-6
    ) {
      char.position.x = px0;
      char.position.z = pz0;
    }
    const advanced = Math.hypot(char.position.x - px0, char.position.z - pz0) > 0.0005;
    if (moving && advanced && !isLocked) {
      this.stepElapsed += dt;
      if (this.stepElapsed >= (running ? 0.26 : 0.43)) {
        this.stepElapsed = 0;
        this.onFootstep?.(running);
      }
    } else {
      this.stepElapsed = 0;
    }
    if (emoting && this.emote) this.emote.update(dt);
    else this.mixer?.update(dt);
    if (!emoting)
      char.position.y =
        this.terrainHeight(char.position.x, char.position.z) +
        (!this.mixer && moving && advanced
          ? Math.abs(Math.sin(t * (running ? 14 : 10))) * 0.08
          : 0);
  }

  /** Advances RGB and pets of the modular avatar (no-op with a legacy body). */
  tickFx(t: number, dt: number): void {
    this.fxTick?.(t, dt);
  }

  /** In first person the body is hidden; the pet stays visible. */
  setViewFirst(first: boolean): void {
    if (this.body) this.body.visible = !first;
  }

  dispose(): void {
    this.groundPetFollower.reset();
    this.petWalkable = null;
    this.petColliders = [];
    this.stopMovement();
    this.disposers.forEach(d => d());
    this.disposers = [];
    this.stopEmote(true);
    this.mixer?.stopAllAction();
    this.mixer = null;
    this.curAction = null;
    if (this.groundPet) {
      this.groundPet.parent?.remove(this.groundPet);
      this.groundPet = null;
    }
    this.avatarBuild?.detach();
    this.avatarBuild = null;
    this.fxTick = null;
  }
}
