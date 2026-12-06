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

import { StudentPet } from '../../data-access/student-pet';
import { ArcadeActorComponent } from './arcade-actor.component';
import {
  RESCUE_ART,
  RESCUE_ZOMBIE_ART,
  RESCUE_DURATION_MS,
  rescueAttachment,
  rescueFrame,
  rescueZombieFrame,
  zombieStride,
} from './zombie-rescue';

@Component({
  selector: 'app-arcade-zombie-rescue',
  imports: [ArcadeActorComponent],
  templateUrl: './arcade-zombie-rescue.component.html',
  styleUrl: './arcade-zombie-rescue.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true' },
})
export class ArcadeZombieRescueComponent {
  readonly active = input(false);
  readonly submitted = input(false);
  readonly pixel = input(2);
  readonly sceneWidth = input(640);
  readonly sceneHeight = input(360);
  readonly npcSize = input(36.4);
  readonly anchorScreenX = input(320);
  readonly pet = input<StudentPet | null>(null);
  readonly petSize = input(80);
  readonly petOffset = input(0);
  readonly ground = input(0);
  readonly facingLeft = input(false);
  readonly sprite = input.required<Record<string, string>>();
  readonly finished = output<void>();
  readonly art = RESCUE_ART;
  readonly elapsed = signal(0);
  readonly frame = computed(() => rescueFrame(this.elapsed()));
  readonly zombies = computed(() =>
    [0, 1, 2].map(index => {
      const frame = rescueZombieFrame(this.elapsed(), index);
      // Match visible bodies: the scene zombie occupies 26/64 of its canvas, the cop 53/80.
      const height = ((this.sceneHeight() * this.npcSize()) / 100) * (26 / 64) * (80 / 53);
      const width = (height * 64) / 80;
      const start = -this.anchorScreenX() - width / 2 - index * this.pixel() * 26;
      const stop =
        this.petOffset() -
        Math.max(this.pixel() * 32, this.petSize() * 0.65) -
        index * this.pixel() * 26;
      const left = start + (stop - start) * frame.chase;
      const stride = zombieStride(left - start, height);
      const pose = frame.animation === 'walk' ? stride.frame : frame.frame;
      return {
        index,
        left,
        width,
        height,
        // Every extracted cop frame shares the same feet pivot at (32, 76).
        bottom: (frame.animation === 'walk' ? stride.bounce : 0) - (4 * height) / 80,
        image: `${RESCUE_ZOMBIE_ART}/zombie_${frame.animation}_0${pose + 1}.png`,
      };
    }),
  );
  readonly attachment = computed(() => rescueAttachment(this.pet()));
  readonly cabin = computed(() =>
    Math.min(
      this.sceneHeight() * 0.6,
      Math.max(this.sceneHeight() * 0.4, this.petSize() * 0.8 + this.pixel() * 24),
    ),
  );
  readonly lift = computed(
    () => this.frame().lift * Math.max(0, this.cabin() - this.petSize() * this.attachment().y),
  );
  readonly helicopterX = computed(
    () =>
      (1 - this.frame().entrance - this.frame().departure) *
      (this.sceneWidth() + this.pixel() * 128),
  );
  readonly ropeTop = computed(() => this.cabin() + this.pixel() * 5);
  readonly hookY = computed(() => {
    const target = this.petSize() * this.attachment().y + this.lift();
    return this.ropeTop() + (target - this.ropeTop()) * this.frame().rope;
  });
  readonly beacon = computed(() => {
    const state = this.active()
      ? this.frame().beacon
      : this.submitted()
        ? '03_confirmed'
        : '00_off';
    const file = state === '00_off' ? 'idle' : state.split('_')[1];
    return `${RESCUE_ART}/beacon/beacon_${file}.png`;
  });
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
          const elapsed = Math.min(
            RESCUE_DURATION_MS,
            this.elapsed() + Math.min(50, Math.max(0, now - last)),
          );
          last = now;
          this.elapsed.set(elapsed);
          if (elapsed >= RESCUE_DURATION_MS) {
            this.animation = null;
            this.finished.emit();
          } else {
            this.animation = requestAnimationFrame(step);
          }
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
