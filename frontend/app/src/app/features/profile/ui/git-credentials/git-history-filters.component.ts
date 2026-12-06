import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCombobox,
  type GenericComboboxOption,
  GenericDateField,
  GenericIcon,
  GenericPopover,
  GenericSelect,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import type { HistoryPeriod } from './git-history-period';

/**
 * Presentational filter trigger and popover for the Git credentials history audit trail.
 */
@Component({
  selector: 'app-git-history-filters',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCombobox,
    GenericDateField,
    GenericIcon,
    GenericPopover,
    GenericSelect,
    TPipe,
  ],
  templateUrl: './git-history-filters.component.html',
  styleUrl: './git-history-filters.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GitHistoryFiltersComponent {
  readonly i18n = inject(I18nPort);

  /** Selected credential (`authorizationId`), or '' for every credential. */
  readonly credential = input<string>('');
  readonly credentialOptions = input<GenericComboboxOption[]>([]);
  readonly action = input<string>('');
  readonly outcome = input<string>('');
  readonly period = input<HistoryPeriod>('all');
  readonly from = input<string>('');
  readonly to = input<string>('');
  readonly actionOptions = input<GenericSelectOption[]>([]);
  readonly outcomeOptions = input<GenericSelectOption[]>([]);

  readonly credentialChange = output<string>();
  readonly actionChange = output<string>();
  readonly outcomeChange = output<string>();
  readonly periodChange = output<HistoryPeriod>();
  readonly fromChange = output<string>();
  readonly toChange = output<string>();
  readonly clear = output<void>();

  readonly open = signal(false);

  readonly periodOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'all', label: this.i18n.t('profile.gitCredentials.history.filters.period.all') },
      { value: '24h', label: this.i18n.t('profile.gitCredentials.history.filters.period.last24h') },
      { value: '7d', label: this.i18n.t('profile.gitCredentials.history.filters.period.last7d') },
      { value: '30d', label: this.i18n.t('profile.gitCredentials.history.filters.period.last30d') },
      {
        value: 'custom',
        label: this.i18n.t('profile.gitCredentials.history.filters.period.custom'),
      },
    ];
  });

  readonly activeCount = computed(() => {
    let count = 0;
    if (this.credential()) count++;
    if (this.action()) count++;
    if (this.outcome()) count++;
    if (this.period() !== 'all') {
      if (this.period() === 'custom') {
        if (this.from() || this.to()) count++;
      } else {
        count++;
      }
    }
    return count;
  });

  readonly hasActiveFilters = computed(() => this.activeCount() > 0);

  onPeriodChange(value: string): void {
    this.periodChange.emit(value as HistoryPeriod);
  }

  clearFilters(): void {
    this.clear.emit();
  }
}
