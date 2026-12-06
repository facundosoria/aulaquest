import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input, model } from '@angular/core';
import { ArcadeTone, Tone, toTone } from '../types';
import { GenericIconName } from '../icon/icon-names';
import { GenericIcon } from '../icon/icon';
import { GenericItemIcon, ItemKind } from '../item-icon/item-icon';

/** `'boxed'` draws the strip with border, fill and padding; `'plain'` draws only the figures. */
export type GenericStatAppearance = 'boxed' | 'plain';

@Component({
  selector: 'generic-stat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, GenericItemIcon, NgTemplateOutlet],
  templateUrl: './stat.html',
  styleUrl: './stat.css',
})
export class GenericStat {
  readonly label = input('');
  readonly value = input<string | number>('');
  readonly hint = input('');
  readonly tone = input<Tone, ArcadeTone>('neutral', { transform: toTone });
  readonly icon = input<GenericIconName | undefined>(undefined);
  /** Decorative item sprite; takes precedence over the generic icon. */
  readonly itemKind = input<ItemKind | undefined>(undefined);
  /** Strength tier of the item sprite. */
  readonly itemTier = input(1);
  /** Compact horizontal presentation for resource summary bars. */
  readonly layout = input<'stacked' | 'inline'>('stacked');
  /** Muted suffix next to the value, e.g. "/ 500". */
  readonly of = input('');
  /** Progress bar fill in percent (0-100). Hidden when undefined. */
  readonly bar = input<number | undefined>(undefined);
  /** Renders the stat as a toggle button (filter) with `aria-pressed`. */
  readonly pressable = input(false);
  /** Pressed state of a `pressable` stat (two-way). */
  readonly pressed = model(false);
  /** Small link-like label shown in a `pressable` stat, e.g. "Filtrar movimientos". */
  readonly filterLabel = input('');
  /**
   * `'plain'` drops the strip's border, fill, radius and padding, so several stats read as one
   * row of figures inside a card or a page header instead of a row of boxes.
   */
  readonly appearance = input<GenericStatAppearance>('boxed');
  /** `'display'` draws the value at the display size (`--fs-display`), for a page's headline figures. */
  readonly size = input<'md' | 'display'>('md');
  /**
   * Fill of the progress bar: `'reward'` (gold, for XP and rewards) or `'accent'` (the primary
   * accent, for a plain share such as the percentage of students).
   */
  readonly barTone = input<'reward' | 'accent'>('reward');

  /** Uses the wallet-strip look whenever the extra mock features are in play. */
  readonly wallet = computed(() => this.pressable() || !!this.of() || this.bar() !== undefined);
}
