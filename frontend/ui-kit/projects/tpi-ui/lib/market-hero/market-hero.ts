import { ChangeDetectionStrategy, Component, computed, input, model } from '@angular/core';
import { uniqueId } from '../a11y/ids';

/** Gradient palette of the banner; same names as the shop cards. */
export type GenericMarketHeroTone =
  'primary' | 'secondary' | 'danger' | 'gold' | 'success' | 'neutral';

/** Builds the accessible label of a carousel dot from its zero-based `index` and `total`. */
export type GenericMarketHeroDotLabel = string | ((index: number, total: number) => string);

/**
 * Featured banner that opens the store tabs: gradient with decorative circles, art, tag, title,
 * main value, call to action and an aside column. Content comes from slots (`heroArt`, `heroValue`,
 * `heroAction`, `heroAside`). The optional carousel dots only report the selected index; the
 * consumer owns any rotation.
 */
@Component({
  selector: 'generic-market-hero',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './market-hero.html',
  styleUrl: './market-hero.css',
})
export class GenericMarketHero {
  /** Small label above the title («Destacado»). */
  readonly tag = input('');
  /** Large headline; it also names the region. */
  readonly title = input.required<string>();
  /** Gradient palette. */
  readonly tone = input<GenericMarketHeroTone>('primary');
  /** Number of featured items; the dots render when it is greater than 1. */
  readonly count = input(0);
  /** Selected featured item (0-based); two-way bindable. */
  readonly index = model(0);
  /** Accessible name of the dots group. */
  readonly dotsLabel = input('Elementos destacados');
  /**
   * Accessible name of each dot button. Accepts a template (`{index}` is 1-based, `{total}` is
   * the dot count) or a formatter `(index, total) => string` (0-based `index`).
   */
  readonly dotLabel = input<GenericMarketHeroDotLabel>('Destacado {index} de {total}');

  protected readonly titleId = `${uniqueId('tpi-market-hero')}-title`;
  protected readonly dots = computed(() =>
    Array.from({ length: Math.max(0, Math.floor(this.count())) }, (_, i) => i),
  );

  protected dotAriaLabel(dot: number, total: number): string {
    const label = this.dotLabel();
    if (typeof label === 'function') return label(dot, total);
    return label.replaceAll('{index}', String(dot + 1)).replaceAll('{total}', String(total));
  }

  protected select(i: number): void {
    this.index.set(i);
  }
}
