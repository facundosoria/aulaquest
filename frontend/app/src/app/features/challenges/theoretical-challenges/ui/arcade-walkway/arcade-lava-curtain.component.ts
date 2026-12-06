import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  InjectionToken,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  LAVA_CURTAIN_COVERED_MS,
  LAVA_CURTAIN_DURATION_MS,
  LAVA_CURTAIN_SOURCES,
  lavaCurtainFrameAt,
  lavaCurtainSourceTime,
} from './lava-curtain';

export interface LavaCurtainClock {
  request(callback: FrameRequestCallback): number;
  cancel(id: number): void;
}

/** Keep the cinematic clock independent of Angular's own rendering scheduler. */
export const LAVA_CURTAIN_CLOCK = new InjectionToken<LavaCurtainClock>('Lava curtain clock', {
  providedIn: 'root',
  factory: (): LavaCurtainClock => ({
    request: (callback): number => requestAnimationFrame(callback),
    cancel: (id): void => cancelAnimationFrame(id),
  }),
});

@Component({
  selector: 'app-arcade-lava-curtain',
  templateUrl: './arcade-lava-curtain.component.html',
  styleUrl: './arcade-lava-curtain.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true', '[class.running]': 'running()' },
})
export class ArcadeLavaCurtainComponent {
  private readonly clock = inject(LAVA_CURTAIN_CLOCK);
  readonly active = input(false);
  readonly covered = output<void>();
  readonly finished = output<void>();
  readonly running = signal(false);
  readonly frame = signal(0);
  readonly source = computed(() => LAVA_CURTAIN_SOURCES[this.frame()]);

  constructor() {
    effect(onCleanup => {
      const active = this.active();
      let cancelled = false;
      let animation: number | null = null;
      const images: HTMLImageElement[] = [];
      onCleanup(() => {
        cancelled = true;
        if (animation !== null) this.clock.cancel(animation);
        for (const image of images) {
          image.onload = null;
          image.onerror = null;
        }
        images.length = 0;
      });
      untracked(() => {
        this.running.set(false);
        this.frame.set(0);
      });
      if (!active) return;
      const loads = LAVA_CURTAIN_SOURCES.map(
        source =>
          new Promise<void>((resolve, reject) => {
            const image = new Image();
            images.push(image);
            image.onload = (): void => resolve();
            image.onerror = (): void =>
              reject(new Error(`Cannot load lava curtain frame: ${source}`));
            image.src = source;
          }),
      );
      void Promise.all(loads)
        .then(() => {
          if (cancelled) return;
          this.running.set(true);
          let lastTime: number | null = null;
          let elapsed = 0;
          let revealed = false;
          const render = (now: number): void => {
            if (cancelled) return;
            elapsed += lastTime === null ? 0 : Math.max(0, now - lastTime);
            lastTime = now;
            this.frame.set(lavaCurtainFrameAt(lavaCurtainSourceTime(elapsed)));
            if (!revealed && elapsed >= LAVA_CURTAIN_COVERED_MS) {
              revealed = true;
              this.covered.emit();
            }
            if (elapsed >= LAVA_CURTAIN_DURATION_MS) {
              animation = null;
              this.running.set(false);
              images.length = 0;
              this.finished.emit();
              return;
            }
            animation = this.clock.request(render);
          };
          animation = this.clock.request(render);
        })
        .catch(() => {
          if (!cancelled) {
            this.running.set(false);
            this.finished.emit();
          }
        });
    });
  }
}
