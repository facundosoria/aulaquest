import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericCheckbox,
  GenericDropdown,
  GenericMenuItem,
  GenericSearchField,
} from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import { TPipe } from '../../../../../../core/i18n/t.pipe';

@Component({
  selector: 'app-test-list-filter',
  standalone: true,
  imports: [GenericCheckbox, GenericDropdown, GenericSearchField, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './test-list-filter.component.html',
  styleUrl: './test-list-filter.component.css',
})
export class TestListFilterComponent {
  private readonly i18n = inject(I18nPort);

  readonly searchQuery = input<string>('');
  readonly onlyErrors = input<boolean>(false);
  readonly totalCount = input<number>(0);
  readonly shownCount = input<number>(0);
  /** Singular noun of a test class in the profile ("clase" or "archivo"). */
  readonly classNoun = input<string>('clase');
  /** Singular noun of what a class holds ("método" or "test"). */
  readonly methodNoun = input<string>('método');

  readonly searchQueryChange = output<string>();
  readonly onlyErrorsChange = output<boolean>();
  readonly bulkAction = output<'mode' | 'vis'>();

  readonly isFiltering = computed(() => !!this.searchQuery().trim() || this.onlyErrors());

  readonly placeholder = computed(() => {
    this.i18n.lang();
    return this.i18n.t('autoGrading.listTools.searchPlaceholder', {
      classNoun: this.classNoun(),
      methodNoun: this.methodNoun(),
    });
  });

  readonly bulkItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'mode', label: this.i18n.t('autoGrading.listTools.bulkMenu.changeMode') },
      { id: 'vis', label: this.i18n.t('autoGrading.listTools.bulkMenu.changeVisibility') },
    ];
  });

  onSearchChange(value: string): void {
    this.searchQueryChange.emit(value);
  }

  onOnlyErrorsChange(value: boolean): void {
    this.onlyErrorsChange.emit(value);
  }

  onBulkItemSelect(item: GenericMenuItem): void {
    if (item.id === 'mode' || item.id === 'vis') {
      this.bulkAction.emit(item.id);
    }
  }
}
