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

import pack from '../../../../../../assets/theoretical-challenges/arcade/pirate-island/event-v1/manifest.json';
import { ArcadeActorComponent } from './arcade-actor.component';

const ART = 'assets/theoretical-challenges/arcade/pirate-island/event-v1';
type BoatFrame = Extract<
  (typeof pack.boat.frames)[keyof typeof pack.boat.frames],
  { waterline_y: number }
>;
const framesFor = (keys: readonly string[]): BoatFrame[] =>
  keys.map(key => {
    const frame = pack.boat.frames[key as keyof typeof pack.boat.frames];
    if (!('waterline_y' in frame)) throw new Error('Invalid pirate boat frame');
    return frame;
  });
const BOATS = {
  left: framesFor(pack.boat.cycles.boat_left),
  right: framesFor(pack.boat.cycles.boat_right),
};
const DURATION = 3900;
const progress = (time: number, start: number, end: number): number => {
  const value = Math.max(0, Math.min(1, (time - start) / (end - start)));
  return value * value * (3 - 2 * value);
};

@Component({
  selector: 'app-arcade-pirate-finale',
  imports: [ArcadeActorComponent],
  templateUrl: './arcade-pirate-finale.component.html',
  styleUrl: './arcade-pirate-finale.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true' },
})
export class ArcadePirateFinaleComponent {
  readonly active = input(false);
  readonly pixelPreview = input(false);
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
  readonly chestSize = computed(
    () =>
      Math.min(this.sceneHeight(), this.sceneWidth()) *
      0.2 *
      (this.pixelPreview() ? 1374 / 1106 : 330 / 241),
  );
  readonly chestBottom = computed(() => {
    // Generated states share a canvas; align their visible bases rather than its transparent edge.
    if (this.pixelPreview()) return (-this.chestSize() * (this.submitted() ? 98 : 97)) / 1374;
    return (
      (-this.chestSize() * (pack.chest.size_px[1] - pack.chest.ground_anchor_px[1])) /
      pack.chest.size_px[0]
    );
  });
  readonly chestFile = computed(() =>
    this.pixelPreview()
      ? `sprites/chest/chest-pixel-${this.submitted() ? 'open' : 'closed'}.png`
      : this.submitted()
        ? pack.chest.open
        : pack.chest.closed,
  );
  readonly mapFile = pack.map.file;
  readonly boatWidth = computed(
    () =>
      Math.min(this.sceneHeight() * 0.43, this.sceneWidth() * 0.55) *
      (this.pixelPreview() ? 1 : 332 / 212),
  );
  readonly departing = computed(() => this.elapsed() >= 2450);
  readonly boatFrame = computed(() => (Math.floor(this.elapsed() / 120) % 4) + 1);
  readonly frame = computed(() => {
    const frame = BOATS[this.departing() ? 'right' : 'left'][this.boatFrame() - 1];
    if (!this.pixelPreview()) return frame;
    return {
      ...frame,
      file: 'sprites/boat/boat-pixel-preview.png',
      front_overlay: 'sprites/boat/boat-pixel-preview.png',
      size_px: [1374, 1145],
      waterline_y: 1065,
      passenger_feet: [this.departing() ? 800 : 1374 - 800, 940],
    };
  });
  readonly scale = computed(() => this.boatWidth() / this.frame().size_px[0]);
  readonly boatHeight = computed(() => this.frame().size_px[1] * this.scale());
  readonly boarding = computed(() => progress(this.elapsed(), 1600, 2350));
  readonly shoreOffset = computed(() =>
    Math.max(48, Math.min(this.sceneWidth(), this.sceneHeight()) * 0.16),
  );
  readonly boatX = computed(() => {
    const start = this.sceneWidth() - this.anchorScreenX() + this.boatWidth();
    const stop = this.shoreOffset() + this.boatWidth() * 0.05;
    // Keep the passenger's world position continuous when switching the authored directions.
    const anchorOffset =
      ((this.pixelPreview() ? 800 : BOATS.left[0].passenger_feet[0]) -
        this.frame().passenger_feet[0]) *
      this.scale();
    return (
      start +
      (stop - start) * progress(this.elapsed(), 700, 1550) +
      (start - stop) * progress(this.elapsed(), 2450, 3750) +
      anchorOffset
    );
  });
  readonly boatY = computed(
    () => -(this.frame().size_px[1] - this.frame().waterline_y) * this.scale(),
  );
  readonly boatTransform = computed(
    () =>
      `translate3d(${this.boatX()}px, ${-this.boatY()}px, 0) scaleX(${this.pixelPreview() && !this.departing() ? -1 : 1})`,
  );
  readonly petX = computed(
    () =>
      this.petOffset() +
      (this.boatX() + this.frame().passenger_feet[0] * this.scale() - this.petOffset()) *
        this.boarding(),
  );
  readonly petY = computed(
    () =>
      (this.frame().waterline_y - this.frame().passenger_feet[1]) * this.scale() * this.boarding(),
  );
  readonly wake = computed(() => {
    const frame = this.frame();
    const key = frame.wake.split('/').pop()?.replace('.png', '') as keyof typeof pack.boat.frames;
    const size = pack.boat.frames[key].size_px;
    return {
      width: size[0] * this.scale(),
      height: size[1] * this.scale(),
      x: Math.max(this.shoreOffset(), this.boatX() + frame.wake_anchor[0] * this.scale()),
      y: this.boatY() + (frame.size_px[1] - frame.wake_anchor[1] - size[1]) * this.scale(),
    };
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
