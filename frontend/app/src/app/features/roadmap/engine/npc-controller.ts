import * as THREE from 'three';

/** One-shot reactions the character can play while talking. */
export type NpcReaction = 'yes' | 'no' | 'wave';

type NpcState = 'patrol' | 'greet' | 'talk';

const WALK_SPEED = 0.55; // world units per second: a calm stroll
const PAUSE_AT_END = 2.5; // seconds looking around at each end of the patrol
const TURN_RATE = 6; // how fast it turns toward where it walks / looks
/** Distance at which it stops patrolling to greet the student (a bit more than the talk radius). */
export const NPC_GREET_RADIUS = 3.2;
const FORGET_RADIUS = NPC_GREET_RADIUS + 0.8;

/** Shortest signed angle from `from` to `to`, in (-π, π]. */
function angleDelta(from: number, to: number): number {
  let d = to - from;
  while (d > Math.PI) d -= Math.PI * 2;
  while (d < -Math.PI) d += Math.PI * 2;
  return d;
}

/**
 * Talking character of the hexagonal world (moon alien, astronaut or mech): patrols between two points, greets the
 * student when they come close, faces them while talking and plays yes/no reactions. Models face
 * +Z like the player (rotation.y = atan2(dx, dz)).
 */
export class NpcController {
  private readonly mixer: THREE.AnimationMixer;
  private readonly clips = new Map<string, THREE.AnimationClip>();
  private loopAction: THREE.AnimationAction | null = null;
  private oneShot: THREE.AnimationAction | null = null;
  private state: NpcState = 'patrol';
  private target: THREE.Vector3;
  private pauseLeft = PAUSE_AT_END;

  constructor(
    readonly root: THREE.Group,
    clips: THREE.AnimationClip[],
    private readonly ends: readonly [THREE.Vector3, THREE.Vector3],
  ) {
    this.mixer = new THREE.AnimationMixer(root);
    // Kit clips are named "CharacterArmature|Idle": keep only the part after the pipe
    for (const c of clips) this.clips.set(c.name.split('|').at(-1)!.toLowerCase(), c);
    // Other rigs name the same moves differently: mechs greet with "Hello"; the KayKit adventurer
    // rig (the student's avatar style) has Idle_A, Walking_A and Interact
    const alias = (name: string, ...from: string[]): void => {
      const hit = from.map(f => this.clips.get(f)).find(c => c !== undefined);
      if (hit && !this.clips.has(name)) this.clips.set(name, hit);
    };
    alias('idle', 'idle_a');
    alias('walk', 'walking_a');
    alias('wave', 'hello', 'interact');
    alias('yes', 'interact');
    this.root.position.copy(ends[0]);
    this.target = ends[1];
    this.mixer.addEventListener('finished', () => {
      this.oneShot?.fadeOut(0.2);
      this.oneShot = null;
      this.loop('idle');
    });
    this.loop('idle');
  }

  /** Advances animation and behaviour; `player` is the student's character position. */
  update(dt: number, player: THREE.Vector3): void {
    const toPlayer = Math.hypot(player.x - this.root.position.x, player.z - this.root.position.z);
    if (this.state === 'patrol' && toPlayer < NPC_GREET_RADIUS) {
      this.state = 'greet';
      this.react('wave');
    } else if (this.state === 'greet' && toPlayer > FORGET_RADIUS) {
      this.state = 'patrol';
    }

    if (this.state === 'patrol') this.patrol(dt);
    else this.faceTowards(player, dt);
    this.mixer.update(dt);
  }

  /** Stops and faces the student for the conversation. */
  startTalk(): void {
    this.state = 'talk';
    if (!this.oneShot) this.loop('idle');
  }

  endTalk(): void {
    this.state = 'greet';
  }

  /** Plays a reaction once, then goes back to idle (unknown clips are ignored). */
  react(reaction: NpcReaction): void {
    const clip = this.clips.get(reaction);
    if (!clip) return;
    this.oneShot?.stop();
    const action = this.mixer.clipAction(clip);
    action.setLoop(THREE.LoopOnce, 1);
    action.clampWhenFinished = true;
    this.loopAction?.fadeOut(0.15);
    action.reset().fadeIn(0.15).play();
    this.oneShot = action;
    this.loopAction = null;
  }

  dispose(): void {
    this.mixer.stopAllAction();
    this.mixer.uncacheRoot(this.root);
  }

  private patrol(dt: number): void {
    if (this.pauseLeft > 0) {
      this.pauseLeft -= dt;
      this.loop('idle');
      return;
    }
    const p = this.root.position;
    const dx = this.target.x - p.x;
    const dz = this.target.z - p.z;
    const d = Math.hypot(dx, dz);
    if (d < 0.05) {
      this.target = this.target === this.ends[0] ? this.ends[1] : this.ends[0];
      this.pauseLeft = PAUSE_AT_END;
      return;
    }
    const step = Math.min(d, WALK_SPEED * dt);
    p.x += (dx / d) * step;
    p.z += (dz / d) * step;
    this.turnTo(Math.atan2(dx, dz), dt);
    this.loop('walk');
  }

  private faceTowards(player: THREE.Vector3, dt: number): void {
    const dx = player.x - this.root.position.x;
    const dz = player.z - this.root.position.z;
    if (Math.hypot(dx, dz) > 0.01) this.turnTo(Math.atan2(dx, dz), dt);
    if (!this.oneShot) this.loop('idle');
  }

  private turnTo(yaw: number, dt: number): void {
    const r = this.root.rotation;
    r.y += angleDelta(r.y, yaw) * (1 - Math.exp(-TURN_RATE * dt));
  }

  /** Crossfades to a looping clip; no-op while a reaction plays or if it is already playing. */
  private loop(name: string): void {
    if (this.oneShot) return;
    const clip = this.clips.get(name);
    if (!clip) return;
    const next = this.mixer.clipAction(clip);
    if (next === this.loopAction) return;
    this.loopAction?.fadeOut(0.2);
    next.reset().setLoop(THREE.LoopRepeat, Infinity).fadeIn(0.2).play();
    this.loopAction = next;
  }
}
