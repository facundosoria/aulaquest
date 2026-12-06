import { ChangeDetectionStrategy, Component, computed, input, model } from '@angular/core';

import { GenericFilterChipOption, GenericFilterChips } from '@2026-p4-fe/ui';

/**
 * One single-choice filter of the market filters popover: a visible label over wrapping toggle
 * chips (`GenericFilterChips`). The chips hold a list; this keeps the page's single-value signal,
 * and picking the chip that is already on keeps it on, so the value is never empty.
 */
@Component({
  selector: 'app-manage-market-filter',
  imports: [GenericFilterChips],
  template: `
    <div class="group">
      <!-- The chips name their own group for assistive technology; this is only the visible title. -->
      <span class="label" aria-hidden="true">{{ label() }}</span>
      <generic-filter-chips
        [label]="label()"
        [options]="options()"
        [multiple]="false"
        [value]="selected()"
        (valueChange)="pick($event)"
      />
    </div>
  `,
  styleUrl: './manage-market-filter.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ManageMarketFilterComponent {
  /** Title of the filter, also the accessible name of its chips (translated by the caller). */
  readonly label = input.required<string>();
  /** The choices in display order. */
  readonly options = input.required<GenericFilterChipOption[]>();
  /** The chosen value (two-way). */
  readonly value = model.required<string>();

  protected readonly selected = computed(() => [this.value()]);

  protected pick(next: string[]): void {
    if (next.length > 0) this.value.set(next[0]);
  }
}
