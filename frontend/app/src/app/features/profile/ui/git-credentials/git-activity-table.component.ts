import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericPagination,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { LocalDateTimePipe } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE_OPTIONS } from '../../../../core/pagination';
import {
  GitCredentialActivity,
  gitCredentialActivityActionKey,
  gitCredentialActivityOutcomeKey,
} from '../../data-access/git-credentials.models';

/**
 * Presentational table displaying personal Git credentials activity audit records.
 */
@Component({
  selector: 'app-git-activity-table',
  imports: [
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericPagination,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    LocalDateTimePipe,
    TPipe,
  ],
  templateUrl: './git-activity-table.component.html',
  styleUrl: './git-activity-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GitActivityTableComponent {
  private readonly i18n = inject(I18nPort);

  readonly activities = input<GitCredentialActivity[]>([]);
  readonly total = input(0);
  readonly page = input(0);
  readonly pageSize = input(10);
  readonly pageSizeOptions = input<number[]>([...PAGE_SIZE_OPTIONS.list]);
  readonly loading = input(false);
  readonly error = input<string | null>(null);

  readonly pageChange = output<number>();
  readonly pageSizeChange = output<number>();
  readonly retry = output<void>();

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      {
        key: 'occurredAt',
        header: this.i18n.t('profile.gitCredentials.history.columns.occurredAt'),
      },
      {
        key: 'action',
        header: this.i18n.t('profile.gitCredentials.history.columns.action'),
      },
      {
        key: 'outcome',
        header: this.i18n.t('profile.gitCredentials.history.columns.outcome'),
        dot: (row: GenericTableRow): string | null => this.outcomeDotColor(row),
      },
      {
        key: 'credential',
        header: this.i18n.t('profile.gitCredentials.history.columns.credential'),
      },
    ];
  });

  readonly rows = computed<GenericTableRow[]>(() =>
    this.activities().map(activity => this.mapActivityToRow(activity)),
  );

  private mapActivityToRow(activity: GitCredentialActivity): GenericTableRow {
    return {
      id: activity.eventId,
      occurredAt: activity.occurredAt,
      action: this.actionLabel(activity),
      outcome: activity.outcome,
      outcomeLabel: this.outcomeLabel(activity),
      credential: this.credentialLabel(activity),
    };
  }

  outcomeDotColor(row: GenericTableRow): string | null {
    const outcome = String(row['outcome'] ?? '');
    switch (outcome) {
      case 'SUCCEEDED':
        return 'var(--tpi-success)';
      case 'REJECTED':
        return 'var(--tpi-danger)';
      case 'FAILED':
        return 'var(--tpi-warning)';
      default:
        return 'var(--tpi-text-secondary)';
    }
  }

  private actionLabel(activity: GitCredentialActivity): string {
    return this.i18n.t(gitCredentialActivityActionKey(activity.action));
  }

  private outcomeLabel(activity: GitCredentialActivity): string {
    return this.i18n.t(gitCredentialActivityOutcomeKey(activity.outcome));
  }

  /** Credential name; a group event (until the API can leave them out) shows its group. */
  private credentialLabel(activity: GitCredentialActivity): string {
    if (activity.deviceLabel) {
      return activity.deviceLabel;
    }
    if (activity.groupName) {
      return activity.groupName;
    }
    return '—';
  }
}
