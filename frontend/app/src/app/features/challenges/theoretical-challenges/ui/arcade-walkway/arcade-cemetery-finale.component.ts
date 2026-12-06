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
import {
  FERRYMAN_ART,
  FERRYMAN_DURATION_MS,
  cemeteryDockWidth,
  cemeteryShoreOffset,
  ferrymanFrame,
} from './cemetery-ferryman';

@Component({
  selector: 'app-arcade-cemetery-finale',
  imports: [ArcadeActorComponent],
  templateUrl: './arcade-cemetery-finale.component.html',
  styleUrl: './arcade-cemetery-finale.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true' },
})
export class ArcadeCemeteryFinaleComponent {
  readonly active = input(false);
  readonly sceneWidth = input(640);
  readonly sceneHeight = input(360);
  readonly anchorScreenX = input(220);
  readonly petOffset = input(0);
  readonly petSize = input(80);
  readonly ground = input(0);
  readonly sprite = input.required<Record<string, string>>();
  readonly finished = output<void>();
  readonly art = FERRYMAN_ART;
  readonly elapsed = signal(0);
  readonly frame = computed(() => ferrymanFrame(this.elapsed()));
  readonly boatWidth = computed(() =>
    Math.max(
      1,
      Math.min(
        this.sceneHeight() * 0.6,
        this.sceneWidth() * 0.65,
        this.sceneWidth() -
          this.anchorScreenX() -
          this.dockWidth() * 0.2 -
          this.sceneWidth() * 0.025,
      ),
    ),
  );
  readonly boatHeight = computed(() => (this.boatWidth() * 160) / 256);
  readonly dockWidth = computed(() => cemeteryDockWidth(this.sceneWidth(), this.sceneHeight()));
  readonly shoreX = computed(() => cemeteryShoreOffset(this.sceneWidth(), this.sceneHeight()));
  readonly dockHeight = computed(() => (this.dockWidth() * 80) / 128);
  readonly bellHeight = computed(() => this.sceneHeight() * 0.36);
  readonly waterHeight = computed(() => this.sceneHeight() * 0.2);
  readonly boatX = computed(() => {
    const start = this.sceneWidth() - this.anchorScreenX() + this.boatWidth();
    const stop = this.dockWidth() * 0.2;
    const end = start;
    return start + (stop - start) * this.frame().approach + (end - stop) * this.frame().departure;
  });
  readonly boatY = computed(() => -this.dockHeight() * 0.18 + Math.sin(this.elapsed() / 250) * 2);
  readonly petX = computed(
    () =>
      this.petOffset() +
      (this.boatX() + this.boatWidth() * 0.35 - this.petOffset()) * this.frame().boarding,
  );
  readonly petY = computed(
    () =>
      (this.boatY() + this.boatHeight() * 0.25) * this.frame().boarding +
      Math.sin(this.frame().boarding * Math.PI) * this.petSize() * 0.08,
  );
  private animation: number | null = null;
  private audio: HTMLAudioElement | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.stop());
    effect(() => {
      const active = this.active();
      untracked(() => {
        this.stop();
        if (!active) return;
        this.elapsed.set(0);
        if (typeof Audio !== 'undefined') {
          this.audio = new Audio(`${FERRYMAN_ART}/bell.wav`);
          this.audio.volume = 0.25;
          void this.audio.play().catch(() => {
            /* Autoplay policy must not block delivery. */
          });
        }
        let last = performance.now();
        const step = (now: number): void => {
          this.elapsed.update(time =>
            Math.min(FERRYMAN_DURATION_MS, time + Math.min(50, Math.max(0, now - last))),
          );
          last = now;
          if (this.frame().done) {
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
    this.audio?.pause();
    this.audio = null;
  }
}
