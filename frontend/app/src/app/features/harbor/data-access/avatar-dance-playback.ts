import {
  AnimationMixer,
  AnimationClip,
  type AnimationAction,
  LoopOnce,
  LoopRepeat,
  Object3D,
} from 'three';

import { AvatarDanceProp } from './avatar-dance-prop';
import { dancePropForClip } from './avatar-dance-props';
import { AvatarPiratePatch } from './avatar-pirate-patch';

/** A finite, interruptible celebration on an existing rig, returning to its original idle/pose. */
export class AvatarDancePlayback {
  private action: AnimationAction | null = null;
  private elapsed = 0;
  private active = false;
  private repeating = false;
  private patch: AvatarPiratePatch | null = null;
  /** The object in the hands for this dance (guitar, ball...), if it carries one. */
  private prop: AvatarDanceProp | null = null;

  constructor(
    private readonly mixer: AnimationMixer,
    private readonly settled: AnimationAction | null,
  ) {}

  get playing(): boolean {
    return this.active;
  }

  play(clip: AnimationClip, repeat = false): void {
    const previous = this.active ? this.action : this.settled;
    const next = this.mixer.clipAction(clip);
    next
      .reset()
      .setLoop(repeat ? LoopRepeat : LoopOnce, repeat ? Infinity : 1)
      .setEffectiveWeight(1)
      .play();
    next.clampWhenFinished = !repeat;
    if (previous && previous !== next) previous.crossFadeTo(next, 0.3, false);
    this.action = next;
    this.elapsed = 0;
    this.active = true;
    this.repeating = repeat;
    this.patch?.dispose();
    this.prop?.dispose();
    const root = this.mixer.getRoot();
    this.patch =
      clip.name === 'emote-belgrano-pirata' && root instanceof Object3D
        ? new AvatarPiratePatch(root)
        : null;
    const kind = dancePropForClip(clip.name);
    this.prop = kind && root instanceof Object3D ? new AvatarDanceProp(root, kind) : null;
  }

  stop(immediate = false): void {
    if (!this.active && !immediate) return;
    this.active = false;
    this.repeating = false;
    this.patch?.dispose();
    this.patch = null;
    this.prop?.dispose();
    this.prop = null;
    this.settled?.reset().setEffectiveWeight(1).play();
    if (immediate) this.action?.stop();
    else if (this.settled) this.action?.crossFadeTo(this.settled, 0.45, false);
    else this.action?.stop();
  }

  update(dt: number, animate = true): void {
    if (!animate) {
      this.stop(true);
      this.mixer.update(0);
      return;
    }
    if (this.active && this.action) {
      if (this.repeating) {
        this.mixer.update(dt);
        this.elapsed = (this.elapsed + dt) % this.action.getClip().duration;
        this.patch?.update(true, this.elapsed);
        return;
      }
      const remaining = Math.max(0, this.action.getClip().duration - this.elapsed);
      const advance = Math.min(dt, remaining);
      this.mixer.update(advance);
      this.elapsed += advance;
      this.patch?.update(true, this.elapsed);
      // Finish the gesture before blending out; short kicks used to lose their last 450 ms.
      if (this.elapsed >= this.action.getClip().duration) this.stop();
      if (dt > advance) this.mixer.update(dt - advance);
      return;
    }
    this.mixer.update(dt);
  }

  dispose(): void {
    this.stop(true);
  }
}
