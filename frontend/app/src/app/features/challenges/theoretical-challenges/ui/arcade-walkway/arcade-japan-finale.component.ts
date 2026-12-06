import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { ArcadeActorComponent } from './arcade-actor.component';

const ART = 'assets/theoretical-challenges/arcade/japan/shrine/finale';
const DURATION = 4200;
const progress = (time: number, start: number, end: number): number => {
  const value = Math.max(0, Math.min(1, (time - start) / (end - start)));
  return value * value * (3 - 2 * value);
};

@Component({
  selector: 'app-arcade-japan-finale',
  imports: [ArcadeActorComponent],
  templateUrl: './arcade-japan-finale.component.html',
  styleUrl: './arcade-japan-finale.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true' },
})
export class ArcadeJapanFinaleComponent {
  readonly active = input(false);
  readonly submitted = input(false);
  readonly sceneWidth = input(640);
  readonly sceneHeight = input(360);
  readonly anchorScreenX = input(220);
  readonly petOffset = input(0);
  readonly petSize = input(80);
  readonly ground = input(0);
  readonly sprite = input.required<Record<string, string>>();
  readonly finished = output<void>();
  readonly art = ART;
  readonly elapsed = signal(0);
  readonly dragonWidth = computed(() => Math.min(600, this.sceneHeight() * 1.1));
  readonly dragonHeight = computed(() => this.dragonWidth() * 0.6);
  readonly boarding = computed(() => progress(this.elapsed(), 1450, 2200));
  readonly flight = computed(() => progress(this.elapsed(), 2450, 3900));
  readonly dragonX = computed(
    () =>
      Math.min(64, this.sceneHeight() * 0.1) +
      this.flight() * (this.sceneWidth() - this.anchorScreenX() + this.dragonWidth()),
  );
  readonly dragonY = computed(
    () => (-this.dragonHeight() * 20) / 360 + this.flight() * this.sceneHeight() * 0.55,
  );
  readonly dragonPose = computed(() => {
    const time = this.elapsed();
    if (!this.active() || time < 600) return 'sleep_01';
    if (time < 1000) return 'awake_01';
    if (time < 1350) return 'awake_02';
    if (time < 2200) return 'stand';
    if (time < 2450) return 'takeoff';
    if (time < 2750) return 'turn';
    return Math.floor(time / 180) % 2 === 0 ? 'fly_01' : 'fly_02';
  });
  readonly dragonSource = computed(() => `${ART}/dragon_${this.dragonPose()}.png`);
  readonly petX = computed(() => {
    const seat = this.dragonX() + this.dragonWidth() * 0.5;
    return this.petOffset() + (seat - this.petOffset()) * this.boarding();
  });
  readonly petY = computed(
    () =>
      this.boarding() * (this.dragonY() + this.dragonHeight() * 0.42) +
      Math.sin(this.boarding() * Math.PI) * this.petSize() * 0.5,
  );
  readonly dragonTransform = computed(
    () => `translate3d(${this.dragonX()}px, ${-this.dragonY()}px, 0)`,
  );
  readonly petTransform = computed(() => `translate3d(${this.petX()}px, ${-this.petY()}px, 0)`);
  private animation: number | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stop());
    effect(() => {
      const active = this.active();
      untracked(() => {
        this.stop();
        if (!active) return;
        this.elapsed.set(0);
        let last = performance.now();
        const step = (now: number): void => {
          this.elapsed.update(time =>
            Math.min(DURATION, time + Math.min(50, Math.max(0, now - last))),
          );
          last = now;
          if (this.elapsed() >= DURATION) {
            this.animation = null;
            this.finished.emit();
          } else this.animation = requestAnimationFrame(step);
        };
        this.animation = requestAnimationFrame(step);
      });
    });
  }
  private stop(): void {
    if (this.animation !== null) cancelAnimationFrame(this.animation);
    this.animation = null;
  }
}
