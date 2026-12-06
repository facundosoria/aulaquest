import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  model,
} from '@angular/core';

import {
  GenericCard,
  GenericFilterChipOption,
  GenericFilterChips,
  GenericSearchField,
  GenericSwitch,
} from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import {
  EVIDENCE_MOMENT_CATEGORIES,
  EvidenceMomentCategoryFilter,
  EvidenceMomentCounts,
} from '../../data-access/evidence-moments.models';

const I18N = 'evidencePanel.explorer.filters';

/** The chips in the order the bar shows them. */
const CHIP_ORDER: readonly EvidenceMomentCategoryFilter[] = ['all', ...EVIDENCE_MOMENT_CATEGORIES];

/**
 * The filter bar of the process explorer, in one row of fixed height: search, the category chips
 * with their counts, "only signals" and "technical events". It only edits the filters; the shell
 * decides what they show.
 */
@Component({
  selector: 'app-evidence-process-filters',
  imports: [GenericCard, GenericFilterChips, GenericSearchField, GenericSwitch, TPipe],
  templateUrl: './evidence-process-filters.component.html',
  styleUrl: './evidence-process-filters.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceProcessFiltersComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** How many moments each chip would show with the other filters applied. */
  readonly counts = input.required<EvidenceMomentCounts>();
  /** How many technical moments the list hides, or shows when they are on. */
  readonly technicalCount = input(0);
  /** The chip chosen. */
  readonly category = model<EvidenceMomentCategoryFilter>('all');
  /** The raw search text; the shell lower-cases and trims it. */
  readonly query = model('');
  /** Whether the technical moments show. */
  readonly showTechnical = model(false);
  /** Whether only the moments that carry a review signal show. */
  readonly signalsOnly = model(false);

  /** The chips with their counts; an empty chip is disabled unless it is the active one. */
  protected readonly options = computed<GenericFilterChipOption[]>(() => {
    this.i18n.lang();
    const counts = this.counts();
    const active = this.category();
    return CHIP_ORDER.map(value => ({
      value,
      label: this.i18n.t(`${I18N}.chips.${value}`),
      count: counts[value],
      disabled: counts[value] === 0 && value !== active,
    }));
  });

  /** The kit chips hold a list of values; this bar keeps exactly one. */
  protected readonly chipValue = computed(() => [this.category()]);

  /** The hidden or visible technical events, said once for a screen reader. */
  protected readonly technicalLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${I18N}.technical${this.showTechnical() ? 'Shown' : 'Hidden'}`, {
      count: this.technicalCount(),
    });
  });

  /**
   * Reads the chips back into the single category. Pressing the active chip would clear it, and
   * a bar with no chip chosen means everything.
   * @param next the values the kit reports
   */
  protected onChipsChange(next: string[]): void {
    const value = next.find(item => item !== this.category()) ?? next[0];
    this.category.set(isCategoryFilter(value) ? value : 'all');
  }

  /** Puts the cursor in the search field (the `/` shortcut of the explorer). */
  focusSearch(): void {
    this.host.nativeElement.querySelector<HTMLInputElement>('input[type="search"], input')?.focus();
  }
}

function isCategoryFilter(value: string | undefined): value is EvidenceMomentCategoryFilter {
  return value !== undefined && (CHIP_ORDER as readonly string[]).includes(value);
}
