import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
} from '@angular/core';
import { GenericIcon } from '../icon/icon';
import { GenericItemIcon } from '../item-icon/item-icon';
import { mergeLabels } from '../labels';

/** Texts of the course pill. Every visible or announced text can be overridden. */
export interface GenericCoursePillLabels {
  /** Term read before the level number. */
  level: string;
  /** Lives phrase read in the accessible name. */
  lives: (count: number) => string;
  /** Coins phrase read in the accessible name. */
  coins: (count: number) => string;
  /** Action read at the end of the accessible name. */
  switchCourse: string;
}

const DEFAULT_COURSE_PILL_LABELS: GenericCoursePillLabels = {
  level: 'nivel',
  lives: count => (count === 1 ? '1 vida' : `${count} vidas`),
  coins: count => (count === 1 ? '1 moneda' : `${count} monedas`),
  switchCourse: 'cambiar de curso',
};

/** Normalizes a counter: `null`, `undefined`, `NaN` and `Infinity` hide the block; other values become whole numbers >= 0. */
const toCount = (value: number | null | undefined): number | null =>
  value == null || !Number.isFinite(value) ? null : Math.max(0, Math.trunc(value));

/**
 * Course chip of the top bar. The student's shows level, course name, lives and coins in a single
 * trigger; the professor's, who has none of them, shows only the course name (pass `[level]="null"`).
 * Presentational: it only emits `menuToggle`; the consumer opens its own menu with the course list.
 */
@Component({
  selector: 'generic-course-pill',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, GenericItemIcon],
  templateUrl: './course-pill.html',
  styleUrl: './course-pill.css',
})
export class GenericCoursePill {
  /** Name of the current course, shown in full unless `--course-pill-name-max` caps it. */
  readonly courseName = input.required<string>();
  /**
   * Level of the student in the course, shown as given. Required on purpose, so a student bar
   * cannot forget it: a professor, who has no level, passes `null` (or `undefined`) and the ring
   * is hidden.
   */
  readonly level = input.required<number | null, number | null | undefined>({
    transform: (value: number | null | undefined) => value ?? null,
  });
  /** Remaining lives; `null` or `undefined` hide the block and its separator. Clamped to >= 0. */
  readonly lives = input<number | null, number | null | undefined>(null, { transform: toCount });
  /** Coin balance; `null` or `undefined` hide the block and its separator. Clamped to >= 0. */
  readonly coins = input<number | null, number | null | undefined>(null, { transform: toCount });
  /** Whether the consumer's course menu is open. Drives `aria-expanded` and the chevron. */
  readonly expanded = input(false);
  /** Id of the menu this pill opens, set as `aria-controls`. */
  readonly controls = input<string | null>(null);
  /** BCP 47 locale used to group the coin digits. */
  readonly locale = input('es-AR');
  /**
   * Abbreviates the visible coin count from 10,000 up (`10K`, `1.7M`, `1B`). The accessible name
   * keeps announcing the exact count.
   */
  readonly compactCoins = input(false, { transform: booleanAttribute });
  /** Overrides for the default Spanish texts. */
  readonly labels = input<Partial<GenericCoursePillLabels>>({});

  /** Emitted when the pill is activated. */
  readonly menuToggle = output<void>();

  /** Defaults merged with the overrides; keys set to `undefined` keep their default. */
  protected readonly text = computed(() => mergeLabels(DEFAULT_COURSE_PILL_LABELS, this.labels()));

  /**
   * Single accessible name that reads the whole chip. It starts with the visible text in its visible
   * order («6 Programación 5», or just «Programación 5» with no level) so voice commands match it
   * (WCAG 2.5.3), then spells out each value.
   */
  protected readonly ariaLabel = computed(() => {
    const t = this.text();
    const level = this.level();
    const lives = this.lives();
    const coins = this.coins();
    const parts: string[] = [];
    if (level !== null) parts.push(`${t.level} ${level}`);
    if (lives !== null) parts.push(t.lives(lives));
    if (coins !== null) parts.push(t.coins(coins));
    parts.push(t.switchCourse);
    const visible = level === null ? this.courseName() : `${level} ${this.courseName()}`;
    return `${visible}: ${parts.join(', ')}`;
  });

  protected readonly formattedCoins = computed(() => {
    const coins = this.coins();
    if (coins === null) return '';
    return this.compactCoins()
      ? compactCount(coins, this.locale())
      : coins.toLocaleString(this.locale());
  });
}

/** `10_000` -> `10K`, `1_700_000` -> `1,7M` (locale decimal), `1_000_000_000` -> `1B`; smaller counts stay whole. */
function compactCount(count: number, locale: string): string {
  const units: [number, string][] = [
    [1_000_000_000, 'B'],
    [1_000_000, 'M'],
    [1_000, 'K'],
  ];
  if (count < 10_000) return count.toLocaleString(locale);
  const [size, suffix] = units.find(([min]) => count >= min)!;
  const value = Math.floor((count / size) * 10) / 10;
  return `${value.toLocaleString(locale, { maximumFractionDigits: 1 })}${suffix}`;
}
