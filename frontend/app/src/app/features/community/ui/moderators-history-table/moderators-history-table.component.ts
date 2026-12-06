import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericDropdown,
  GenericEmptyState,
  GenericMenuItem,
  GenericPagination,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  Tone,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { AppDateTimePipe } from '../../../../core/format';
import { PAGE_SIZE } from '../../../../core/pagination';
import {
  COMMUNITY_MAX_PAGE_SIZE,
  COMMUNITY_TABLE_PAGE_SIZES,
} from '../../data-access/community.models';
import { ResolvedPersonNameComponent } from '../../../chat/ui/resolved-person-name/resolved-person-name.component';
import type { ModeratorRow, ModeratorStatus } from '../../data-access/cohort-moderators.store';

/** Column and direction the table header asked for. */
export interface ModeratorsTableSort {
  readonly key: string;
  readonly direction: 'asc' | 'desc';
}

const STATUS_TONE: Record<ModeratorStatus, Tone> = {
  active: 'success',
  revoked: 'danger',
  expired: 'neutral',
};

/**
 * Moderator assignment history of a cohort: one page of it, as the backend answered it.
 * Presentational: it asks to revoke an active row or to reassign a past one (revoked or
 * expired, while the student has no active assignment), and passes the sorted column and the
 * page on to the host, which asks the backend for them. The pager stays under the table even
 * with one page, so the total is always in sight.
 */
@Component({
  selector: 'app-community-moderators-history-table',
  imports: [
    AppDateTimePipe,
    GenericBadge,
    GenericDropdown,
    GenericEmptyState,
    GenericPagination,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    ResolvedPersonNameComponent,
    TPipe,
  ],
  templateUrl: './moderators-history-table.component.html',
  styleUrl: './moderators-history-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ModeratorsHistoryTableComponent {
  private readonly i18n = inject(I18nPort);

  /** Rows of the current page, in the order the backend answered them. */
  readonly rows = input<readonly ModeratorRow[]>([]);
  readonly loading = input(false);

  /** Assignments matching the filters across every page. */
  readonly total = input(0);

  /** Zero-based page on screen. */
  readonly page = input(0);

  /** Rows per page. */
  readonly pageSize = input<number>(PAGE_SIZE.dense);

  /**
   * Students with an active assignment in the whole cohort, so a filter or another page that
   * hides that row still blocks reassigning the student (409). `null` reads them from `rows`.
   */
  readonly activeStudentIds = input<ReadonlySet<string> | null>(null);

  /** Whether the caller may revoke and reassign; without it there is no actions column. */
  readonly canManage = input(false);

  readonly revokeRequested = output<ModeratorRow>();

  /** A past assignment to designate again, with its data ready in the form. */
  readonly reassignRequested = output<ModeratorRow>();

  /** A sortable header was activated: the host asks the backend for that order. */
  readonly sortChange = output<ModeratorsTableSort>();

  /** Another page was picked in the pager. */
  readonly pageChange = output<number>();

  /** Another rows-per-page choice was picked in the pager. */
  readonly pageSizeChange = output<number>();

  protected readonly pageSizeOptions = COMMUNITY_TABLE_PAGE_SIZES;
  protected readonly maxPageSize = COMMUNITY_MAX_PAGE_SIZE;

  /** Same order as the other tabs: date, person, detail, status, more detail, reason, actions. */
  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const keys = ['assignedAt', 'student', 'assignedBy', 'status', 'expiresAt', 'reason'];
    const columns: GenericTableColumn[] = keys.map(key => ({
      key,
      header: this.i18n.t(`community.moderators.table.${key}`),
      sortable: true,
    }));
    if (this.canManage()) {
      columns.push({ key: 'actions', header: this.i18n.t('community.moderators.table.actions') });
    }
    return columns;
  });

  /**
   * One row per assignment with the values its columns sort by (dates as ISO), so the order
   * the table keeps on the page is the one the backend used.
   */
  protected readonly tableRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.rows().map(item => ({
      id: item.id,
      assignedAt: item.assignedAt,
      student: item.studentName ?? '',
      assignedBy: item.assignedByName ?? '',
      status: this.i18n.t(`community.moderators.status.${item.status}`),
      expiresAt: item.expiresAt ?? '',
      reason: item.reason ?? '',
    }));
  });

  /** Students with an active assignment: their past rows cannot be reassigned (409). */
  private readonly activeStudents = computed(
    () =>
      this.activeStudentIds() ??
      new Set(
        this.rows()
          .filter(row => row.status === 'active')
          .map(row => row.studentUserId),
      ),
  );

  /** Actions of a row: revoke an active one, reassign a past one; none otherwise. */
  protected menuFor(item: ModeratorRow): GenericMenuItem[] {
    this.i18n.lang();
    if (item.status === 'active') {
      return [{ id: 'revoke', label: this.i18n.t('community.moderators.table.revoke') }];
    }
    if (this.activeStudents().has(item.studentUserId)) return [];
    return [{ id: 'reassign', label: this.i18n.t('community.moderators.table.reassign') }];
  }

  protected onAction(item: ModeratorRow, choice: GenericMenuItem): void {
    if (choice.id === 'revoke') this.revokeRequested.emit(item);
    if (choice.id === 'reassign') this.reassignRequested.emit(item);
  }

  protected itemOf(tableRow: GenericTableRow): ModeratorRow | undefined {
    return this.rows().find(item => item.id === tableRow['id']);
  }

  protected tone(status: ModeratorStatus): Tone {
    return STATUS_TONE[status];
  }

  protected actionsLabel(item: ModeratorRow): string {
    const name = item.studentName ?? this.i18n.t('community.moderators.table.unknownStudent');
    return this.i18n.t('community.moderators.table.actionsFor', { name });
  }
}
