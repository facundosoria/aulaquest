import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/** Most coins that fall at once: more would only hide the scene. */
export const MAX_RAIN_COINS = 28;

/** Fewest coins that fall, so a small prize still looks like rain. */
export const MIN_RAIN_COINS = 10;

/**
 * Rain of coins over the arcade scene while the prize is counted: each coin falls once from the top
 * with its own column, delay and speed (set from its position, so the rain is the same every time),
 * and then it is gone. Decoration only: the amount is told by the sign. It does nothing under
 * reduced motion, where the sign shows the final amount at once.
 */
@Component({
  selector: 'app-arcade-coin-rain',
  template: `
    @for (coin of coins(); track coin.index) {
      <span
        class="coin"
        aria-hidden="true"
        [style.left.%]="coin.left"
        [style.animation-delay.ms]="coin.delay"
        [style.animation-duration.ms]="coin.duration"
      ></span>
    }
  `,
  styles: `
    :host {
      position: absolute;
      inset: 0;
      z-index: 6;
      overflow: hidden;
      pointer-events: none;
    }

    .coin {
      position: absolute;
      top: -6cqh;
      width: 4cqh;
      height: 4cqh;
      border: 0.5cqh solid color-mix(in srgb, var(--tpi-warning) 70%, var(--tpi-text));
      border-radius: 50%;
      background: radial-gradient(
        circle at 35% 35%,
        color-mix(in srgb, var(--tpi-surface) 70%, var(--tpi-warning)) 0 18%,
        var(--tpi-warning) 19% 62%,
        color-mix(in srgb, var(--tpi-warning) 70%, var(--tpi-text)) 63%
      );
      box-shadow: 0 0.5cqh 0 color-mix(in srgb, var(--tpi-text) 30%, transparent);
      opacity: 0;
      animation-name: coin-fall;
      animation-timing-function: cubic-bezier(0.45, 0, 0.85, 0.6);
      animation-fill-mode: both;
    }

    @keyframes coin-fall {
      0% {
        opacity: 1;
        transform: translateY(0) rotateY(0deg);
      }

      90% {
        opacity: 1;
      }

      100% {
        opacity: 0;
        transform: translateY(112cqh) rotateY(900deg);
      }
    }

    @media (prefers-reduced-motion: reduce) {
      :host {
        display: none;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeCoinRainComponent {
  /** How many coins the prize is; the rain has as many, between the least and the most. */
  readonly amount = input.required<number>();

  /** The coins that fall, spread over the width and over time. */
  protected readonly coins = computed(() => {
    const count = Math.min(MAX_RAIN_COINS, Math.max(MIN_RAIN_COINS, this.amount()));
    return Array.from({ length: count }, (_, index) => ({
      index,
      // A golden-ratio step spreads the columns without two neighbours falling together.
      left: 4 + ((index * 61.8) % 92),
      delay: (index * 97) % 800,
      duration: 1000 + ((index * 53) % 500),
    }));
  });
}
