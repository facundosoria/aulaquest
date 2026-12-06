import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericInput, GenericSelect, GenericSelectOption } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';
import { SearchableSelectComponent } from '../../../../../../shared/ui/searchable-select/searchable-select.component';

import { dateBounds } from '../../data-access/timeseries-range';

/**
 * Filters of the evolution screen, in reading order: the range first (from, to), then how it is
 * grouped and the domain. Presentational: the page owns the values and validates the range; this
 * shows them, reports each change and keeps the date pickers within what the server accepts, so
 * they never offer a reversed range, one longer than 12 months or a year outside 2000-2100.
 *
 * The four controls sit in one row (the page puts them in the screen head), each named by its own
 * value or, for the dates, by a prefix inside the field; the labels stay for assistive technology.
 * The note about the range is written once under the row and describes both dates.
 */
@Component({
  selector: 'app-timeseries-filters',
  standalone: true,
  imports: [GenericInput, GenericSelect, SearchableSelectComponent, TPipe],
  template: `
    <div
      class="filters"
      role="group"
      [attr.aria-label]="'admin.aiConsumption.timeseries.filters.label' | t"
    >
      <generic-input
        class="date"
        type="date"
        [label]="'admin.aiConsumption.timeseries.filters.from' | t"
        labelHidden
        [prefix]="'admin.aiConsumption.timeseries.filters.from' | t"
        [ariaDescribedBy]="hintId"
        [min]="bounds().fromMin"
        [max]="bounds().fromMax"
        [value]="from()"
        [error]="fromError()"
        (valueChange)="fromChange.emit($event)"
      />
      <generic-input
        class="date"
        type="date"
        [label]="'admin.aiConsumption.timeseries.filters.to' | t"
        labelHidden
        [prefix]="'admin.aiConsumption.timeseries.filters.to' | t"
        [ariaDescribedBy]="hintId"
        [min]="bounds().toMin"
        [max]="bounds().toMax"
        [value]="to()"
        [error]="toError()"
        (valueChange)="toChange.emit($event)"
      />
      <!-- A select like the domain one, not GenericSegmented: the segmented buttons are shorter
           than the form controls, so the four filters would not share one height. -->
      <generic-select
        class="granularity"
        [label]="'admin.aiConsumption.timeseries.filters.granularity' | t"
        labelHidden
        [options]="granularityOptions()"
        [value]="granularity()"
        (valueChange)="granularityChange.emit($event)"
      />
      <!-- The same searchable picker as the course filter of the Backoffice (shared until the kit
           ships its own, ui-kit#162): a list that opens on click and narrows as the admin types. -->
      <app-searchable-select
        class="domain"
        [label]="'admin.aiConsumption.timeseries.filters.domain' | t"
        [labelHidden]="true"
        [placeholder]="'admin.aiConsumption.timeseries.filters.domainSearch' | t"
        [noResultsLabel]="'admin.aiConsumption.timeseries.filters.domainNoResults' | t"
        [options]="domainOptions()"
        [value]="domain()"
        (valueChange)="domainChange.emit($event)"
      />
    </div>
    <p class="hint" [id]="hintId">
      {{ 'admin.aiConsumption.timeseries.filters.rangeHint' | t }}
    </p>
  `,
  styleUrl: './timeseries-filters.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TimeseriesFiltersComponent {
  /** Options of the granularity select, already translated. */
  readonly granularityOptions = input.required<GenericSelectOption[]>();

  /** Options of the domain select, already translated; the empty value means every domain. */
  readonly domainOptions = input.required<GenericSelectOption[]>();

  readonly granularity = input.required<string>();

  /** Selected domain, or `''` for every domain. */
  readonly domain = input.required<string>();

  readonly from = input.required<string>();
  readonly to = input.required<string>();

  /** Range problem shown on "Desde", already translated; empty when it is not about that date. */
  readonly fromError = input('');

  /** Range problem shown on "Hasta", already translated; empty when it is not about that date. */
  readonly toError = input('');

  readonly granularityChange = output<string>();
  readonly domainChange = output<string>();
  readonly fromChange = output<string>();
  readonly toChange = output<string>();

  /** Id of the range note, which both date pickers point to. */
  protected readonly hintId = 'timeseries-range-hint';

  /** What each date picker may offer, given the other date. */
  protected readonly bounds = computed(() => dateBounds(this.from(), this.to()));
}
