import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';
import { GenericButton, GenericInput, GenericPopover, GenericSpinner } from '@2026-p4-fe/ui';
import { TPipe } from '../../../../core/i18n';
import type { GitCredentialGroup } from '../../data-access/git-credentials.models';

/**
 * Popover to assign selected credentials to an existing group,
 * remove them from any group ("Sin grupo"), or create a new group.
 */
@Component({
  selector: 'app-git-group-assign',
  standalone: true,
  imports: [GenericButton, GenericInput, GenericPopover, GenericSpinner, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './git-group-assign.component.html',
  styleUrl: './git-group-assign.component.css',
})
export class GitGroupAssignComponent {
  readonly groups = input<GitCredentialGroup[]>([]);
  readonly groupsTotal = input<number>(0);
  readonly groupsPage = input<number>(0);
  readonly groupsQuery = input<string>('');
  readonly groupsLoading = input<boolean>(false);
  readonly groupsError = input<string | null>(null);
  readonly busy = input<boolean>(false);

  readonly groupsQueryChange = output<string>();
  readonly groupsPageChange = output<number>();
  readonly groupsRetry = output<void>();
  readonly assign = output<string | null>();
  readonly createAndAssign = output<string>();

  readonly open = signal(false);
  readonly newGroupName = signal('');

  selectGroup(groupId: string | null): void {
    if (this.busy()) return;
    this.assign.emit(groupId);
    this.open.set(false);
  }

  createGroup(): void {
    const name = this.newGroupName().trim();
    if (!name || this.busy()) return;
    this.createAndAssign.emit(name);
    this.newGroupName.set('');
    this.open.set(false);
  }
}
