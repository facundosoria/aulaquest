import * as THREE from 'three';
export const REWARD_CHEST_MODEL = 'assets/roadmap/chest/chest-animated.glb';

/** Animation ownership only: geometry/textures stay owned by AssetCacheService. */
export class RewardChest {
  private readonly mixer: THREE.AnimationMixer;
  private readonly action: THREE.AnimationAction | null;
  constructor(
    readonly model: THREE.Group,
    clips: readonly THREE.AnimationClip[],
  ) {
    this.mixer = new THREE.AnimationMixer(model);
    this.action = clips[0] ? this.mixer.clipAction(clips[0]) : null;
    if (this.action) {
      this.action.setLoop(THREE.LoopOnce, 1);
      this.action.clampWhenFinished = true;
    }
    this.reset();
  }
  reset(): void {
    if (!this.action) return;
    this.action.reset().play();
    this.mixer.setTime(0);
    this.action.paused = true;
  }
  reveal(reducedMotion: boolean): void {
    if (!this.action) return;
    this.action.reset().play();
    if (reducedMotion) this.mixer.setTime(this.action.getClip().duration);
  }
  update(dt: number): void {
    this.mixer.update(dt);
  }
  dispose(): void {
    this.mixer.stopAllAction();
    this.mixer.uncacheRoot(this.model);
    this.model.removeFromParent();
  }
}
