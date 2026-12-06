import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { GenericItemIcon } from '../item-icon/item-icon';

/** Day-streak flame. Dims and changes its accessible name once the streak is lost. */
@Component({
  selector: 'generic-streak-flame',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericItemIcon],
  templateUrl: './streak-flame.html',
  styleUrl: './streak-flame.css',
  host: {
    '[attr.role]': "'status'",
    '[attr.aria-label]': 'ariaLabel()',
    '[class.inactive]': '!active()',
  },
})
export class GenericStreakFlame {
  /** Length of the streak in days. */
  readonly days = input.required<number>();
  /** Whether the streak is alive. `false` dims the flame. */
  readonly active = input(true);
  /** Localized unit label for singular day count. */
  readonly dayUnitSingular = input('día');
  /** Localized unit label for plural day count. */
  readonly dayUnitPlural = input('días');
  /** Visible day unit, localized and pluralized by the consumer when provided. Takes precedence when set. */
  readonly dayUnit = input<string | undefined>(undefined);

  /** Builds the accessible name while the streak is alive. Receives the days and resolved unit. */
  readonly activeLabel = input<(days: number, unit: string) => string>(
    (days: number, unit: string) => `Racha de ${days} ${unit}`,
  );
  /** Accessible name used once the streak is lost. */
  readonly lostLabel = input('Racha perdida');

  /** Resolved day unit based on dayUnit precedence or singular/plural day count. */
  readonly resolvedUnit = computed(
    () => this.dayUnit() || (this.days() === 1 ? this.dayUnitSingular() : this.dayUnitPlural()),
  );

  /** Accessible name announced by the status region. */
  readonly ariaLabel = computed(() =>
    this.active() ? this.activeLabel()(this.days(), this.resolvedUnit()) : this.lostLabel(),
  );
}
