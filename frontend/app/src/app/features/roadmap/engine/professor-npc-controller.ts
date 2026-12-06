import * as THREE from 'three';
import type { Collider } from './character-controller';
import type { NpcReaction } from './npc-controller';
import { NPC_GREET_RADIUS } from './npc-controller';

type NpcState = 'patrol' | 'greet' | 'talk';

const WALK_SPEED = 0.55;
const TURN_RATE = 6;
const FORGET_RADIUS = NPC_GREET_RADIUS + 0.8;

function angleDelta(from: number, to: number): number {
  let d = to - from;
  while (d > Math.PI) d -= Math.PI * 2;
  while (d < -Math.PI) d += Math.PI * 2;
  return d;
}

/**
 * Autonomous wandering NPC controller for course professors.
 *
 * Strolls freely across walkable hexes of the map, pauses for 3-6 seconds
 * between movements playing idle animations, greets students who approach,
 * and turns to face them during conversation.
 */
export class ProfessorNpcController {
  private readonly mixer: THREE.AnimationMixer;
  private readonly clips = new Map<string, THREE.AnimationClip>();
  private loopAction: THREE.AnimationAction | null = null;
  private oneShot: THREE.AnimationAction | null = null;
  private state: NpcState = 'patrol';
  private target: THREE.Vector3;
  private pauseLeft = 0.5;
  private greetDuration = 0;
  private greetCooldown = 0;
  private readonly prevPos = new THREE.Vector3();
  private stuckTime = 0;

  constructor(
    readonly root: THREE.Group,
    clips: THREE.AnimationClip[],
    startPos: THREE.Vector3,
    private readonly pickNextTarget: (currentPos: THREE.Vector3) => THREE.Vector3,
    private readonly colliders: readonly Collider[] = [],
  ) {
    this.mixer = new THREE.AnimationMixer(root);
    for (const c of clips) this.clips.set(c.name.split('|').at(-1)!.toLowerCase(), c);
    const alias = (name: string, ...from: string[]): void => {
      const hit = from.map(f => this.clips.get(f)).find(c => c !== undefined);
      if (hit && !this.clips.has(name)) this.clips.set(name, hit);
    };
    alias('idle', 'idle_a');
    alias('walk', 'walking_a');
    alias('wave', 'hello', 'interact');
    alias('yes', 'interact');

    this.root.position.copy(startPos);
    this.prevPos.copy(startPos);
    this.target = this.pickNextTarget(startPos);

    this.mixer.addEventListener('finished', () => {
      this.oneShot?.fadeOut(0.2);
      this.oneShot = null;
      if (this.state === 'patrol') {
        this.loop(this.pauseLeft > 0 ? 'idle' : 'walk');
      } else {
        this.loop('idle');
      }
    });
    this.loop('idle');
  }

  update(dt: number, player: THREE.Vector3): void {
    if (this.greetCooldown > 0) {
      this.greetCooldown = Math.max(0, this.greetCooldown - dt);
    }

    const toPlayer = Math.hypot(player.x - this.root.position.x, player.z - this.root.position.z);

    if (this.state === 'patrol') {
      if (toPlayer < NPC_GREET_RADIUS && this.greetCooldown <= 0) {
        this.state = 'greet';
        this.greetDuration = 2.5;
        this.react('wave');
      }
    } else if (this.state === 'greet') {
      this.greetDuration -= dt;
      if (this.greetDuration <= 0 || toPlayer > FORGET_RADIUS) {
        this.state = 'patrol';
        this.greetCooldown = 15.0;
      }
    }

    if (this.state === 'patrol') {
      this.patrol(dt);
    } else {
      this.faceTowards(player, dt);
    }
    this.mixer.update(dt);
  }

  startTalk(): void {
    this.state = 'talk';
    if (!this.oneShot) this.loop('idle');
  }

  endTalk(): void {
    this.state = 'patrol';
    this.greetCooldown = 10.0;
  }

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

    if (d < 0.1) {
      this.pauseLeft = 3.0 + Math.random() * 3.0;
      this.target = this.pickNextTarget(p);
      this.loop('idle');
      return;
    }

    const step = Math.min(d, WALK_SPEED * dt);
    p.x += (dx / d) * step;
    p.z += (dz / d) * step;

    // Obstacle push-out so it cannot penetrate structures
    for (const c of this.colliders) {
      const ox = p.x - c.x;
      const oz = p.z - c.z;
      const dist = Math.hypot(ox, oz);
      const min = c.r + 0.35;
      if (dist > 0.001 && dist < min) {
        p.x = c.x + (ox / dist) * min;
        p.z = c.z + (oz / dist) * min;
      }
    }

    if (Math.hypot(p.x - this.prevPos.x, p.z - this.prevPos.z) < 0.002) {
      this.stuckTime += dt;
      if (this.stuckTime > 1.2) {
        this.stuckTime = 0;
        this.target = this.pickNextTarget(p);
      }
    } else {
      this.stuckTime = 0;
    }
    this.prevPos.copy(p);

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
