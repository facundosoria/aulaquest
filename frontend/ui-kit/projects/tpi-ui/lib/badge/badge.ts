import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
} from '@angular/core';
import { ArcadeTone, Tone, toTone } from '../types';
import { NgTemplateOutlet } from '@angular/common';
import { GenericTooltip } from '../tooltip/tooltip';
import { GenericIcon } from '../icon/icon';
import type { GenericIconName } from '../icon/icon-names';
import { mix, normalizeHex, readableFill } from '../theme/accent-color';
import { isThemeCategory, type ThemeCategory } from '../styles/category-colors';

const TONE_CLASSES = new Set<string>(['primary', 'secondary', 'gold', 'success', 'danger']);

/** Supported badge fill styles. */
export type BadgeAppearance = 'soft' | 'outline' | 'solid' | 'state';

/** Number of a `--category-N` colour of the theme. */
export type BadgeCategory = ThemeCategory;

/**
 * Status chip with soft semantic colours (or outline), as in the mock.
 * Content is projected, so a leading `<generic-icon>` can precede the label.
 */
@Component({
  selector: 'generic-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './badge.html',
  styleUrl: './badge.css',
  imports: [NgTemplateOutlet, GenericTooltip, GenericIcon],
  host: {
    '[class.is-corner]': 'corner()',
    '[class.is-dot]': 'dot()',
  },
})
export class GenericBadge {
  /** Optional explanation exposed by a focusable badge trigger and the kit tooltip. */
  readonly explanation = input('');
  /**
   * Renders the badge as a native `type="button"` with the badge height, with no tooltip of its
   * own. Wrap it in `<generic-tooltip>` to reveal rich content on hover and focus. Name it with
   * `ariaLabel` when its visible content is not a name (e.g. "…"). Ignored with `explanation`.
   */
  readonly interactive = input(false, { transform: booleanAttribute });
  /** Accessible name of the button rendered by `explanation` or `interactive`, or description for dot mode. */
  readonly ariaLabel = input('');
  /** Semantic colour. `neutral` renders the institutional grey chip. */
  readonly tone = input<Tone, ArcadeTone>('primary', { transform: toTone });
  /**
   * Tints the badge with a `--category-N` colour, whose base hue is the same in every theme. Wins
   * over `tone`; `customColor` wins over it, and a value outside 1-8 falls back to `tone`. The colour
   * identifies: the label must still name the category.
   */
  readonly category = input<BadgeCategory | null | undefined>(null);
  /**
   * `soft` uses a tint, `outline` has no fill, `solid` uses the high-contrast accent pair, and
   * `state` renders a leading status dot before the label.
   */
  readonly appearance = input<BadgeAppearance>('soft');
  /** `sm` is the compact chip for dense rows and tables. */
  readonly size = input<'sm' | 'md'>('md');
  /** When true, renders an 8px circular indicator dot with no inner text. */
  readonly dot = input(false, { transform: booleanAttribute });
  /** When true, pins the badge or dot to the top-right corner of its positioned container. */
  readonly corner = input(false, { transform: booleanAttribute });
  /**
   * Optional leading icon name. The icon is decorative (`aria-hidden`) next to text; for an
   * icon-only badge set `ariaLabel`, which names it with `role="img"`. Ignored in `dot` mode.
   */
  readonly icon = input<GenericIconName | null>(null);
  /** Optional course colour. It is normalised and paired with an accessible foreground. */
  readonly customColor = input<string | null, string | null>(null, {
    transform: value => normalizeHex(value),
  });

  /** The category that paints the badge: a valid one, unless `customColor` takes over. */
  private readonly activeCategory = computed(() => {
    const category = this.category();
    return isThemeCategory(category) && !this.customColor() ? category : null;
  });

  protected readonly customColorStyle = computed(() => {
    const category = this.activeCategory();
    if (category) return { '--badge-category': `var(--category-${category})` };
    const color = this.customColor();
    if (!color) return null;
    const readable = readableFill(color);
    const soft = readableFill(mix(color, '#ffffff', 0.84));
    return {
      '--badge-custom-fill': readable.fill,
      '--badge-custom-on': readable.on,
      '--badge-custom-soft-fill': soft.fill,
      '--badge-custom-soft-on': soft.on,
    };
  });

  /** Modifier classes of the chip, shared by its three renderings (span, button, tooltip trigger). */
  protected readonly chipClasses = computed(() => {
    const appearance = this.appearance();
    const classes: string[] = [];
    const category = this.activeCategory() !== null;
    if (category) classes.push('tpi-badge-category');
    if (!category && appearance !== 'outline' && TONE_CLASSES.has(this.tone())) {
      classes.push(`tpi-badge-${this.tone()}`);
    }
    if (appearance === 'solid') classes.push('tpi-badge-solid');
    if (appearance === 'outline') classes.push('tpi-badge-outline');
    if (appearance === 'state') classes.push('tpi-badge-state');
    if (this.size() === 'sm') classes.push('tpi-sm');
    if (this.customColor()) classes.push('tpi-badge-custom');
    if (this.dot()) classes.push('tpi-badge-dot');
    if (this.corner()) classes.push('tpi-badge-corner');
    return classes.join(' ');
  });
}
