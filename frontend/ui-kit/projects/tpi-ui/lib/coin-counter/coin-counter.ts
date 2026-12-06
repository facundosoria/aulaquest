import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  DOCUMENT,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { ArcadeSize } from '../types';
import { GenericItemIcon } from '../item-icon/item-icon';
import { AppearanceService } from '../theme/appearance.service';

/** Coin balance. Shows the pixel-art coin in the arcade appearance and flattens to text in sober. */
@Component({
  selector: 'generic-coin-counter',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericItemIcon],
  templateUrl: './coin-counter.html',
  styleUrl: './coin-counter.css',
  host: {
    '[attr.role]': "'status'",
    '[attr.aria-label]': 'ariaLabel()',
  },
})
export class GenericCoinCounter {
  private readonly appearance = inject(AppearanceService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly document = inject(DOCUMENT, { optional: true });

  /** Current coin balance. */
  readonly count = input.required<number>();
  /** Component size, which also drives the coin sprite size. */
  readonly size = input<ArcadeSize>('md');
  /** Accessible term that introduces the balance. The count is appended. */
  readonly coinsLabel = input('Monedas:');
  /** Visible unit shown beside the amount in the sober appearance. */
  readonly unitLabel = input('monedas');
  /** BCP 47 locale used to group the digits. */
  readonly locale = input('es-AR');
  /** Whether to animate count changes. Defaults to `false` for backward compatibility. */
  readonly animated = input(false);
  /** Duration of the count-up / count-down animation in milliseconds. */
  readonly animationDurationMs = input(600);

  /** Displayed coin balance, tweened when animation is enabled. */
  readonly displayedCount = signal<number>(0);

  /** Visible balance rendered in the template. Returns count() directly when animation is off. */
  readonly shownCount = computed(() => {
    if (!this.animated() || this.animationDurationMs() <= 0 || this.isReducedMotion()) {
      return this.count();
    }
    return this.displayedCount();
  });

  /** Whether the sober appearance is active, which hides the sprite. */
  readonly isSober = computed(() => this.appearance.appearance() === 'sober');
  /** Accessible name announced by the status region. Always points at the final target value. */
  readonly ariaLabel = computed(() => `${this.coinsLabel()} ${this.count()}`);

  /** Coin sprite size in px, derived from `size`. */
  readonly iconPx = computed(() => {
    if (this.size() === 'sm') return 16;
    if (this.size() === 'lg') return 28;
    return 22;
  });

  private initialized = false;
  private frameId = 0;

  constructor() {
    this.destroyRef.onDestroy(() => this.cancelAnimation());

    effect(() => {
      const target = this.count();
      const isAnimated = this.animated() && !this.isReducedMotion();
      const duration = this.animationDurationMs();

      if (!this.initialized) {
        this.initialized = true;
        this.cancelAnimation();
        this.displayedCount.set(target);
        return;
      }

      if (!isAnimated || duration <= 0) {
        this.cancelAnimation();
        this.displayedCount.set(target);
        return;
      }

      untracked(() => {
        this.startAnimation(target, duration);
      });
    });
  }

  /** Whether the user or environment prefers reduced motion. Guarded for SSR and test environments. */
  private isReducedMotion(): boolean {
    if (typeof window === 'undefined') {
      return false;
    }
    const doc = this.document ?? (typeof document !== 'undefined' ? document : null);
    if (doc?.documentElement?.getAttribute('data-a11y-motion') === 'reduce') {
      return true;
    }
    if (
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches
    ) {
      return true;
    }
    return false;
  }

  private startAnimation(target: number, duration: number): void {
    this.cancelAnimation();
    const startValue = this.displayedCount();
    if (startValue === target) {
      return;
    }

    if (typeof requestAnimationFrame !== 'function') {
      this.displayedCount.set(target);
      return;
    }

    const startTime = typeof performance !== 'undefined' ? performance.now() : Date.now();

    const step = () => {
      const now = typeof performance !== 'undefined' ? performance.now() : Date.now();
      const elapsed = Math.max(0, now - startTime);
      const progress = duration > 0 ? Math.min(elapsed / duration, 1) : 1;
      // Ease-out cubic: 1 - (1 - progress)^3
      const easeOut = 1 - Math.pow(1 - progress, 3);
      const nextValue = Math.round(startValue + (target - startValue) * easeOut);

      this.displayedCount.set(nextValue);

      if (progress < 1) {
        this.frameId = requestAnimationFrame(step);
      } else {
        this.displayedCount.set(target);
        this.frameId = 0;
      }
    };

    this.frameId = requestAnimationFrame(step);
  }

  private cancelAnimation(): void {
    if (this.frameId !== 0 && typeof cancelAnimationFrame === 'function') {
      cancelAnimationFrame(this.frameId);
    }
    this.frameId = 0;
  }
}
