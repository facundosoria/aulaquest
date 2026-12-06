import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericPagination,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { GitCredentialGroup } from '../../data-access/git-credentials.models';

/** Select value that means "no group" (the credential is ungrouped). */
export const GROUP_PICKER_NONE = '__none';
/** Select value that means "do not filter by group". Only offered when `allowAll` is set. */
export const GROUP_PICKER_ALL = '__all';

/**
 * Group chooser shared by the profile and the challenge clone drawer. It only renders the
 * current server page and emits search/page/selection changes: the owner loads the data, so the
 * component never assumes the first page is every group.
 */
@Component({
  selector: 'app-git-group-picker',
  imports: [
    GenericButton,
    GenericCallout,
    GenericPagination,
    GenericSearchField,
    GenericSelect,
    TPipe,
  ],
  templateUrl: './git-group-picker.component.html',
  styleUrl: './git-group-picker.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GitGroupPickerComponent {
  readonly groups = input<readonly GitCredentialGroup[]>([]);
  readonly total = input(0);
  readonly page = input(0);
  readonly pageSize = input(8);
  /** `GROUP_PICKER_ALL`, `GROUP_PICKER_NONE` or a group id. */
  readonly value = input<string>(GROUP_PICKER_NONE);
  /** Name of the selected group when it is not on the current page, so the choice stays visible. */
  readonly selectedGroupName = input<string | null>(null);
  readonly query = input('');
  readonly loading = input(false);
  readonly error = input<string | null>(null);
  readonly disabled = input(false);
  readonly label = input.required<string>();
  readonly hint = input<string | undefined>(undefined);
  /** Adds "all groups": used by the credential filter, omitted when a group must be chosen. */
  readonly allowAll = input(false);
  readonly allLabel = input('');
  readonly noneLabel = input('');
  readonly showSearch = input(true);

  readonly queryChange = output<string>();
  readonly pageChange = output<number>();
  readonly valueChange = output<string>();
  readonly retry = output<void>();

  readonly options = computed<GenericSelectOption[]>(() => {
    const options: GenericSelectOption[] = [];
    if (this.allowAll()) {
      options.push({ value: GROUP_PICKER_ALL, label: this.allLabel() });
    }
    options.push({ value: GROUP_PICKER_NONE, label: this.noneLabel() });
    const selected = this.value();
    const page = this.groups();
    if (
      selected !== GROUP_PICKER_ALL &&
      selected !== GROUP_PICKER_NONE &&
      !page.some(group => group.groupId === selected) &&
      this.selectedGroupName()
    ) {
      options.push({ value: selected, label: this.selectedGroupName() ?? selected });
    }
    for (const group of page) {
      options.push({ value: group.groupId, label: group.name });
    }
    return options;
  });

  readonly showPager = computed(() => this.total() > this.pageSize());

  onQuery(value: string): void {
    this.queryChange.emit(value);
  }

  onPage(page: number): void {
    this.pageChange.emit(page);
  }

  onSelect(value: string): void {
    this.valueChange.emit(value);
  }
}
