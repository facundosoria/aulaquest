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
  SPHINX_ART,
  SPHINX_DURATION_MS,
  mummyProgress,
  sphinxFrame,
  sphinxLayout,
} from './desert-sphinx';

@Component({
  selector: 'app-arcade-desert-finale',
  imports: [ArcadeActorComponent],
  templateUrl: './arcade-desert-finale.component.html',
  styleUrl: './arcade-desert-finale.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true' },
})
export class ArcadeDesertFinaleComponent {
  readonly active = input(false);
  readonly submitted = input(false);
  readonly sceneWidth = input(640);
  readonly sceneHeight = input(360);
  readonly anchorScreenX = input(220);
  readonly npcSize = input(32);
  readonly petOffset = input(0);
  readonly petSize = input(80);
  readonly ground = input(0);
  readonly idleSprite = input.required<Record<string, string>>();
  readonly walkSprite = input.required<Record<string, string>>();
  readonly finished = output<void>();
  readonly art = SPHINX_ART;
  readonly elapsed = signal(0);
  private readonly visualElapsed = computed(() =>
    this.submitted() && !this.active() ? SPHINX_DURATION_MS : this.elapsed(),
  );
  private readonly layout = computed(() =>
    sphinxLayout(this.sceneWidth(), this.sceneHeight(), this.petSize()),
  );
  readonly frame = computed(() => sphinxFrame(this.visualElapsed()));
  readonly width = computed(() => this.layout().width);
  readonly height = computed(() => (this.width() * 192) / 256);
  readonly entryX = computed(() => this.layout().entryX);
  readonly entryY = computed(() => this.height() * 0.116);
  readonly petX = computed(
    () => this.petOffset() + (this.entryX() - this.petOffset()) * this.frame().escape,
  );
  readonly mummies = computed(() =>
    [0, 1, 2].map(index => {
      // Visible body matches the 39-pixel character in the existing 80-pixel desert canvas.
      const height = (((this.sceneHeight() * this.npcSize()) / 100) * 39) / 53;
      const width = (height * 64) / 80;
      const start = -this.anchorScreenX() - width / 2 - index * width * 0.7;
      const stop = this.entryX() - this.petSize() * 0.75 - index * width * 0.7;
      const left = start + (stop - start) * mummyProgress(this.visualElapsed(), index);
      const blocked = this.visualElapsed() >= 2600;
      const stride = Math.max(0, left - start) / Math.max(1, height * 0.45);
      const pose = blocked
        ? Math.floor(this.visualElapsed() / 200) % 2
        : Math.floor(stride * 4) % 4;
      const bounce = blocked ? 0 : Math.sin(stride * Math.PI * 2) ** 2 * height * 0.015;
      return {
        index,
        width,
        height,
        left,
        bottom: bounce - (height * 4) / 80,
        image: `${SPHINX_ART}/mummy_${blocked ? 'reach' : 'walk'}_0${pose + 1}.png`,
      };
    }),
  );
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
            Math.min(SPHINX_DURATION_MS, time + Math.min(50, Math.max(0, now - last))),
          );
          last = now;
          if (this.elapsed() >= SPHINX_DURATION_MS) {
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
