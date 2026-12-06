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
  CABLECAR_ART,
  CABLECAR_DURATION_MS,
  CABLE_SLOPE,
  CABLE_HANGER_Y,
  cablecarFrame,
} from './snow-cablecar';

@Component({
  selector: 'app-arcade-snow-finale',
  imports: [ArcadeActorComponent],
  templateUrl: './arcade-snow-finale.component.html',
  styleUrl: './arcade-snow-finale.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true', '[class.avalanche]': 'active() && frame().avalanche > 0' },
})
export class ArcadeSnowFinaleComponent {
  readonly active = input(false);
  readonly sceneWidth = input(640);
  readonly sceneHeight = input(360);
  readonly anchorScreenX = input(220);
  readonly petOffset = input(0);
  readonly petSize = input(80);
  readonly ground = input(0);
  readonly sprite = input.required<Record<string, string>>();
  readonly finished = output<void>();
  readonly art = CABLECAR_ART;
  readonly elapsed = signal(0);
  readonly frame = computed(() => cablecarFrame(this.elapsed()));
  readonly stationWidth = computed(() =>
    Math.min(this.sceneHeight() * 0.35, this.sceneWidth() * 0.5),
  );
  readonly stationHeight = computed(() => (this.stationWidth() * 160) / 128);
  readonly stopX = computed(() => this.stationWidth() * 0.3);
  readonly cabinWidth = computed(() =>
    Math.max(
      1,
      Math.min(
        this.sceneHeight() * 0.32,
        this.sceneWidth() * 0.58,
        this.sceneWidth() - this.anchorScreenX() - this.stopX() - this.sceneWidth() * 0.025,
      ),
    ),
  );
  readonly cabinHeight = computed(() => (this.cabinWidth() * 160) / 128);
  readonly cabinX = computed(() => {
    const outside = this.sceneWidth() - this.anchorScreenX() + this.cabinWidth();
    return (
      outside +
      (this.stopX() - outside) * this.frame().approach +
      (outside - this.stopX()) * this.frame().departure
    );
  });
  readonly cabinY = computed(() => CABLE_SLOPE * (this.cabinX() - this.stopX()));
  readonly cabinImage = computed(
    () => `${CABLECAR_ART}/cabin-${this.frame().open ? 'open' : 'closed'}.png`,
  );
  readonly cableBottom = computed(
    () =>
      this.cabinHeight() * (1 - CABLE_HANGER_Y) -
      CABLE_SLOPE * (this.anchorScreenX() + this.stopX() + this.cabinWidth() * 0.5),
  );
  readonly petX = computed(
    () =>
      this.petOffset() +
      (this.cabinX() + this.cabinWidth() * 0.5 - this.petOffset()) * this.frame().boarding,
  );
  readonly petY = computed(
    () => (this.cabinY() + this.cabinHeight() * 0.09) * this.frame().boarding,
  );
  readonly frontClip = computed(() => {
    const bottom = this.frame().open ? 92 : 79;
    return `polygon(evenodd, 0 0, 100% 0, 100% 100%, 0 100%, 0 0, 28% 53%, 72% 53%, 72% ${bottom}%, 28% ${bottom}%, 28% 53%)`;
  });
  readonly particles = Array.from({ length: 18 }, (_, index) => ({
    index,
    x: (index * 37) % 100,
    y: (index * 23) % 100,
    size: 2 + (index % 3),
  }));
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
          this.audio = new Audio(`${CABLECAR_ART}/bell.wav`);
          this.audio.volume = 0.25;
          void this.audio.play().catch(() => {
            /* Audio policy must never block the submitted attempt. */
          });
        }
        let last = performance.now();
        const step = (now: number): void => {
          this.elapsed.update(time =>
            Math.min(CABLECAR_DURATION_MS, time + Math.min(50, Math.max(0, now - last))),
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
