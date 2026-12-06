import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';
import {
  GenericButton,
  GenericIcon,
  GenericPopover,
  GenericSelect,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';
import { TPipe } from '../../../../core/i18n';
import type { GitCredentialGroup } from '../../data-access/git-credentials.models';
import { GitGroupPickerComponent } from './git-group-picker.component';

/**
 * Popover containing filters for the Git credentials table:
 * status, permissions mode, challenge and group.
 */
@Component({
  selector: 'app-git-credential-filters',
  standalone: true,
  imports: [
    GenericButton,
    GenericIcon,
    GenericPopover,
    GenericSelect,
    GitGroupPickerComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './git-credential-filters.component.html',
  styleUrl: './git-credential-filters.component.css',
})
export class GitCredentialFiltersComponent {
  readonly status = input<string>('');
  readonly statusOptions = input<GenericSelectOption[]>([]);
  readonly mode = input<string>('');
  readonly modeOptions = input<GenericSelectOption[]>([]);
  readonly challenge = input<string>('');
  readonly challengeOptions = input<GenericSelectOption[]>([]);
  readonly group = input<string>('');
  readonly groups = input<GitCredentialGroup[]>([]);
  readonly groupsTotal = input<number>(0);
  readonly groupsPage = input<number>(0);
  readonly groupsQuery = input<string>('');
  readonly groupsLoading = input<boolean>(false);
  readonly groupsError = input<string | null>(null);
  readonly hasActiveFilters = input<boolean>(false);

  readonly statusChange = output<string>();
  readonly modeChange = output<string>();
  readonly challengeChange = output<string>();
  readonly groupChange = output<string>();
  readonly groupsQueryChange = output<string>();
  readonly groupsPageChange = output<number>();
  readonly groupsRetry = output<void>();
  readonly clear = output<void>();

  readonly open = signal(false);
}
