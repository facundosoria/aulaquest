import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink, type Params } from '@angular/router';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericEmptyState,
  GenericPagination,
  GenericSelect,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  type GenericSelectOption,
  type GenericTableColumn,
  type GenericTableRow,
  type Tone,
} from '@2026-p4-fe/ui';

import { AppDateTimePipe } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE } from '../../../../core/pagination';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { ResolvedPersonNameComponent } from '../../../chat/ui/resolved-person-name/resolved-person-name.component';
import { ModerationFiltersComponent } from '../moderation-filters/moderation-filters.component';
import {
  COMMUNITY_MAX_PAGE_SIZE,
  COMMUNITY_TABLE_PAGE_SIZES,
  MODERATION_AUDIT_ACTIONS,
  type ModerationAuditItem,
} from '../../data-access/community.models';
import {
  moderationAuditActionLabel,
  moderationAuditActionTone,
  moderationAuditRoleLabel,
} from '../../data-access/moderation-audit';

/** Badge tone of each role: the text always names the role, the tone only supports it. */
const ROLE_TONE: Readonly<Record<string, Tone>> = {
  ADMIN: 'gold',
  GESTOR: 'secondary',
  PROFESSOR: 'primary',
  PROFESSOR_READ_ONLY: 'neutral',
  STUDENT: 'neutral',
};

/**
 * Presentational table displaying immutable moderation audit records (HU-C6.6).
 * Follows Container/Presentational pattern: only emits filter and pagination events upward.
 */
@Component({
  selector: 'app-community-moderation-audit-table',
  imports: [
    AnnouncePaginationDirective,
    AppDateTimePipe,
    GenericBadge,
    GenericButtonStyle,
    GenericEmptyState,
    GenericPagination,
    GenericSelect,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    ModerationFiltersComponent,
    ResolvedPersonNameComponent,
    RouterLink,
    TPipe,
  ],
  templateUrl: './moderation-audit-table.component.html',
  styleUrl: './moderation-audit-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ModerationAuditTableComponent {
  private readonly i18n = inject(I18nPort);

  readonly items = input<readonly ModerationAuditItem[]>([]);
  readonly loading = input(false);
  readonly total = input(0);
  readonly page = input(0);
  readonly pageSize = input<number>(PAGE_SIZE.dense);
  readonly actionFilter = input<string | null>(null);
  readonly moderatorFilter = input<string | null>(null);
  readonly knownModerators = input<readonly { readonly id: string; readonly name: string }[]>([]);
  readonly cohortId = input<string | null>(null);
  /** Query of the links to a thread: where the moderator is, so the thread can bring them back. */
  readonly targetQuery = input<Params>({});
  /** Raw text of the search field, as the user typed it. */
  readonly searchValue = input('');
  /** Term the list is filtered by; empty while not searching. */
  readonly searchTerm = input('');
  /** What a screen reader hears about the search (wait or result count). */
  readonly searchFeedback = input('');

  readonly pageChange = output<number>();
  /** Records per page the moderator picked in the pager. */
  readonly pageSizeChange = output<number>();
  readonly actionFilterChange = output<string | null>();
  readonly moderatorFilterChange = output<string | null>();
  /** Every keystroke of the search field; the container debounces it. */
  readonly searchChange = output<string>();
  /** Enter in the search field, with the term as it stands. */
  readonly searchSubmit = output<string>();
  /** The search field was emptied: the search ends without waiting. */
  readonly searchClear = output<void>();
  readonly resetFilters = output<void>();

  protected readonly hasActiveFilters = computed(
    () => !!this.actionFilter() || !!this.moderatorFilter() || !!this.searchTerm(),
  );

  /** Always under the table, even with one page, so the total of entries is in sight. */
  protected readonly showPagination = computed(() => this.total() > 0);

  protected readonly pageSizeOptions = COMMUNITY_TABLE_PAGE_SIZES;
  protected readonly maxPageSize = COMMUNITY_MAX_PAGE_SIZE;

  /** Same order as the other tabs: date, person, content, action, role, delegated, reason. */
  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string => this.i18n.t(`community.moderation.audit.table.${key}`);
    return [
      { key: 'createdAt', header: header('date'), sortable: true },
      { key: 'moderator', header: header('moderator'), sortable: true },
      { key: 'target', header: header('target'), sortable: true },
      { key: 'action', header: header('action'), sortable: true },
      { key: 'role', header: header('role'), sortable: true },
      { key: 'delegated', header: header('delegated'), sortable: true },
      { key: 'reason', header: header('reason'), sortable: true },
    ];
  });

  /**
   * One row per entry with the values its columns sort by (the date as ISO, so it sorts by
   * time). The table sorts the page it has; the backend answers newest first.
   */
  protected readonly tableRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return this.items().map(item => ({
      id: item.id,
      createdAt: item.createdAt,
      moderator: item.moderatorDisplayName ?? '',
      target: this.targetLabel(item),
      action: this.actionLabel(item.action),
      role: this.roleLabel(item.moderatorRole),
      delegated: this.i18n.t(
        item.isDelegated
          ? 'community.moderation.audit.delegated.yes'
          : 'community.moderation.audit.delegated.no',
      ),
      reason: item.reason ?? '',
    }));
  });

  protected readonly actionOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('community.moderation.audit.filterActionAll') },
      ...MODERATION_AUDIT_ACTIONS.map(action => ({
        value: action,
        label: this.actionLabel(action),
      })),
    ];
  });

  protected readonly moderatorOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const options: GenericSelectOption[] = [
      { value: '', label: this.i18n.t('community.moderation.audit.filterModeratorAll') },
    ];
    for (const mod of this.knownModerators()) {
      options.push({ value: mod.id, label: mod.name });
    }
    return options;
  });

  itemOf(tableRow: GenericTableRow): ModerationAuditItem | undefined {
    return this.items().find(item => item.id === tableRow['id']);
  }

  onActionChange(value: string): void {
    this.actionFilterChange.emit(value === '' ? null : value);
  }

  onModeratorChange(value: string): void {
    this.moderatorFilterChange.emit(value === '' ? null : value);
  }

  actionTone(action: string): Tone {
    return moderationAuditActionTone(action);
  }

  actionLabel(action: string): string {
    return moderationAuditActionLabel(this.i18n, action);
  }

  roleLabel(role: string | null): string {
    return moderationAuditRoleLabel(this.i18n, role);
  }

  roleTone(role: string | null): Tone {
    return role ? (ROLE_TONE[role] ?? 'neutral') : 'neutral';
  }

  targetLink(item: ModerationAuditItem): readonly (string | number)[] | null {
    const cohort = this.cohortId();
    if (!cohort) return null;
    const postId = item.targetPostId ?? (item.targetType === 'POST' ? item.targetId : null);
    if (!postId) return null;
    return ['/courses', cohort, 'community', 'posts', postId];
  }

  /**
   * Fragment of the link to an answer or a comment: the id the thread gives to that content, so
   * the thread page scrolls to it and highlights it. A question has none, since its thread opens
   * at the top.
   *
   * @param item Entry of the audit log.
   * @returns `answer-<id>` or `comment-<id>`, or `undefined` for any other target.
   */
  targetFragment(item: ModerationAuditItem): string | undefined {
    if (item.targetType === 'ANSWER') return `answer-${item.targetId}`;
    if (item.targetType === 'COMMENT') return `comment-${item.targetId}`;
    return undefined;
  }

  targetLabel(item: ModerationAuditItem): string {
    if (item.targetExcerpt && item.targetExcerpt.trim() !== '') {
      const trimmed = item.targetExcerpt.trim();
      return trimmed.length > 30 ? `${trimmed.slice(0, 30)}…` : trimmed;
    }
    const typeKey =
      item.targetType === 'POST'
        ? 'viewPost'
        : item.targetType === 'ANSWER'
          ? 'viewAnswer'
          : item.targetType === 'COMMENT'
            ? 'viewComment'
            : 'unknown';
    return this.i18n.t(`community.moderation.audit.target.${typeKey}`);
  }
}
