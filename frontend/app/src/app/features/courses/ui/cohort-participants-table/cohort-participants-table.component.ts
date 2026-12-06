import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericEmptyState,
  GenericPagination,
  GenericSelect,
  type GenericSelectOption,
  GenericTable,
  GenericTableCell,
  type GenericTableColumn,
  type GenericTableRow,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS } from '../../../../core/pagination';
import { UserMiniProfileComponent } from '../../../../shared/ui/user-mini-profile/user-mini-profile.component';

import { CohortGroup } from '../../data-access/cohort-groups.models';
import {
  canManageParticipantHierarchically,
  CohortParticipant,
  CohortParticipantRole,
  formatRelativeTime,
  getParticipantDisplayName,
  getParticipantLastConnection,
  getParticipantRoleBadge,
  getParticipantStatusBadge,
  isParticipantInactive,
  getParticipantGroups,
  isParticipantInGroup,
  ROLE_HIERARCHY_LEVEL,
} from '../../data-access/cohort-participant.models';
import { ParticipantGroupsMenuComponent } from '../participant-groups-menu/participant-groups-menu.component';
import { ParticipantRowActionsComponent } from '../participant-row-actions/participant-row-actions.component';

/**
 * Presentational table displaying cohort participants (students, professors and gestors), built
 * on `GenericTable`. The page filters, sorts (its "Ordenar por" select is the only sort control)
 * and slices the whole roster; this table shows one page of it, in the order it comes, and
 * `GenericPagination` moves between pages. The headers do not sort: they would only see one page.
 */
@Component({
  selector: 'app-cohort-participants-table',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    GenericBadge,
    GenericEmptyState,
    GenericPagination,
    GenericSelect,
    GenericTable,
    GenericTableCell,
    GenericTooltip,
    ParticipantGroupsMenuComponent,
    ParticipantRowActionsComponent,
    TPipe,
    UserMiniProfileComponent,
  ],
  templateUrl: './cohort-participants-table.component.html',
  styleUrl: './cohort-participants-table.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortParticipantsTableComponent {
  private readonly i18n = inject(I18nPort);

  /** List of participants for the active page. */
  readonly participants = input.required<CohortParticipant[]>();

  /** Available groups for selection in the group menu. */
  readonly availableGroups = input<CohortGroup[]>([]);

  /** Whether the user has permissions to modify roles or groups. */
  readonly canEdit = input<boolean>(true);

  /** Whether each student row offers to open the progress of that student. */
  readonly showProgress = input<boolean>(false);

  /**
   * Whether the table has an actions column. Editing needs a write role, but reading the progress
   * of a student does not, so a read-only professor or an admin still gets the menu.
   */
  protected readonly showActions = computed<boolean>(() => this.canEdit() || this.showProgress());

  /** Authenticated user's identifier for hierarchy and self-action prevention. */
  readonly currentUserId = input<string | null>(null);

  /** Authenticated user's active role ('ADMIN' | 'GESTOR' | 'PROFESSOR' | etc.). */
  readonly currentUserRole = input<string | null>(null);

  /** Zero-based active page index. */
  readonly page = input<number>(0);

  /** Items per page. */
  readonly pageSize = model<number>(PAGE_SIZE.dense);

  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  /** Total pages available. */
  readonly totalPages = input<number>(1);

  /** Total count of items matching the query. */
  readonly total = input<number>(0);

  /** i18n key of the empty state title when no participants match. */
  readonly emptyTitle = input<string>('courses.participants.emptyTitle');

  /** i18n key of the empty state description when no participants match. */
  readonly emptyDescription = input<string>('courses.participants.emptyDescription');

  /** Emitted when the user asks to open the progress of a student. */
  readonly viewProgress = output<CohortParticipant>();

  /** Emitted when edit mode is toggled for a participant. */
  readonly editRow = output<CohortParticipant>();

  /** Emitted when a role is selected in the role select of an edited row. */
  readonly changeRole = output<{
    participant: CohortParticipant;
    newRole: CohortParticipantRole;
  }>();

  /** Emitted when a group is toggled (added or removed) in the groups menu. */
  readonly toggleGroup = output<{
    participant: CohortParticipant;
    group: CohortGroup;
    selected: boolean;
  }>();

  /** Emitted when the user requests deactivating a participant (dar de baja). */
  readonly deactivate = output<CohortParticipant>();

  /** Emitted when the user requests reactivating a participant (volver a activar). */
  readonly reactivate = output<CohortParticipant>();

  /** Emitted when page navigation occurs. */
  readonly pageChange = output<number>();

  /** ID of the participant whose row is currently in edit mode. */
  readonly activeEditId = signal<string | null>(null);

  /** The row the table marks as edited: only while it can still be edited (not inactive or own). */
  readonly editingRowKey = computed<string | null>(() => {
    const id = this.activeEditId();
    const participant = id ? this.participantsById().get(id) : undefined;
    return participant && this.isRowEditing(participant) ? participant.id : null;
  });

  /** Roles the role select offers: those up to the rank of the current user; labels are i18n keys. */
  readonly assignableRoles = computed<{ value: CohortParticipantRole; label: string }[]>(() => {
    const actorLevel = ROLE_HIERARCHY_LEVEL[this.currentUserRole()?.toUpperCase() ?? ''] ?? -1;
    const allRoles: CohortParticipantRole[] = [
      'STUDENT',
      'PROFESSOR_READ_ONLY',
      'PROFESSOR',
      'GESTOR',
    ];
    return allRoles
      .filter(role => (ROLE_HIERARCHY_LEVEL[role] ?? 0) <= actorLevel)
      .map(value => ({ value, label: `courses.participantsTable.roles.${value}` }));
  });

  /** Assignable roles as translated options of the role select. */
  private readonly assignableRoleOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return this.assignableRoles().map(option => ({
      value: option.value,
      label: this.i18n.t(option.label),
    }));
  });

  /** Columns of the table; the actions column only when the row menu has something to offer. */
  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string => this.i18n.t(`courses.participantsTable.${key}`);
    const columns: GenericTableColumn[] = [
      { key: 'name', header: header('name'), width: '32%', minWidth: '16rem' },
      // Fixed width: the longest role ("Profesor de solo lectura") fits whole in its select.
      {
        key: 'role',
        header: header('role'),
        width: '15rem',
        minWidth: '15rem',
        priority: 'secondary',
      },
      {
        key: 'group',
        header: header('group'),
        width: '18%',
        minWidth: '10rem',
        priority: 'secondary',
      },
      { key: 'status', header: header('status'), width: '15%', minWidth: '8rem' },
      {
        key: 'lastConnection',
        header: header('lastConnection'),
        width: '20%',
        minWidth: '9rem',
        priority: 'secondary',
      },
    ];
    if (this.showActions()) {
      columns.push({ key: 'actions', header: header('actions'), align: 'right', width: '6rem' });
    }
    return columns;
  });

  /** Participants of the page by id, so each cell template finds the participant of its row. */
  private readonly participantsById = computed(
    () => new Map(this.participants().map(participant => [participant.id, participant])),
  );

  /**
   * Rows of the table, in the order the page sorted them. Each one only carries the participant id:
   * every column renders from its cell template, which finds the participant by that id.
   */
  readonly rows = computed<GenericTableRow[]>(() =>
    this.participants().map(participant => ({ id: participant.id })),
  );

  /**
   * The page size handed to the table: the length of the page it gets, so its own pager never
   * shows. The page paginates the whole roster with `GenericPagination`; the table must never get
   * more rows than one page.
   */
  readonly tablePageSize = computed<number>(() => Math.max(1, this.participants().length));

  /** Participant of a table row. */
  participantOf(row: GenericTableRow): CohortParticipant | undefined {
    return this.participantsById().get(String(row['id']));
  }

  /** Role options for a participant; a role above the current user stays shown, but disabled. */
  roleOptionsFor(participant: CohortParticipant): GenericSelectOption[] {
    const options = this.assignableRoleOptions();
    if (options.some(option => option.value === participant.role)) {
      return options;
    }
    return [
      { value: participant.role, label: this.getRoleLabel(participant.role), disabled: true },
      ...options,
    ];
  }

  getDisplayName(participant: CohortParticipant): string {
    return getParticipantDisplayName(participant);
  }

  formatTime(participantOrDate: CohortParticipant | string | null | undefined): string {
    const translate = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(key, params);
    if (typeof participantOrDate === 'object' && participantOrDate !== null) {
      return formatRelativeTime(
        getParticipantLastConnection(participantOrDate),
        translate,
        Date.now(),
        this.i18n.locale(),
      );
    }
    return formatRelativeTime(participantOrDate, translate, Date.now(), this.i18n.locale());
  }

  getRoleTone(role: CohortParticipantRole): 'primary' | 'neutral' {
    return getParticipantRoleBadge(role).tone;
  }

  getRoleLabel(role: CohortParticipantRole): string {
    return this.translateLabel(getParticipantRoleBadge(role).label);
  }

  getStatusTone(status: string): 'success' | 'gold' | 'neutral' {
    return getParticipantStatusBadge(status).tone;
  }

  getStatusLabel(status: string): string {
    return this.translateLabel(getParticipantStatusBadge(status).label);
  }

  /** Translates a label key; values that are not keys (unknown backend codes) are shown as is. */
  private translateLabel(label: string): string {
    return this.i18n.has(label) ? this.i18n.t(label) : label;
  }

  isSelf(participant: CohortParticipant): boolean {
    const myId = this.currentUserId();
    return Boolean(myId && (participant.userId === myId || participant.id === myId));
  }

  isRowEditing(participant: CohortParticipant): boolean {
    if (this.isInactive(participant) || this.isSelf(participant)) {
      return false;
    }
    return this.activeEditId() === participant.id;
  }

  isInactive(participant: CohortParticipant): boolean {
    return isParticipantInactive(participant.status);
  }

  isStudent(participant: CohortParticipant): boolean {
    return participant.role === 'STUDENT';
  }

  /**
   * Whether the row offers the progress of the participant. Only a student has progress, and the
   * screen is addressed by the user id of the student, which a participant without one cannot give.
   */
  canViewProgress(participant: CohortParticipant): boolean {
    return this.showProgress() && this.isStudent(participant) && !!participant.userId;
  }

  canManage(participant: CohortParticipant): boolean {
    return canManageParticipantHierarchically(
      this.currentUserRole(),
      this.currentUserId(),
      participant,
    );
  }

  readonly getParticipantGroups = getParticipantGroups;
  readonly isParticipantInGroup = isParticipantInGroup;

  toggleGroupOption(participant: CohortParticipant, group: CohortGroup): void {
    if (participant.role !== 'STUDENT' || this.isInactive(participant)) {
      return;
    }
    const isCurrentlyMember = this.isParticipantInGroup(participant, group.id);
    this.toggleGroup.emit({
      participant,
      group,
      selected: !isCurrentlyMember,
    });
  }

  onDeactivateClick(participant: CohortParticipant): void {
    if (!this.canManage(participant) || this.isInactive(participant)) {
      return;
    }
    this.deactivate.emit(participant);
  }

  onReactivateClick(participant: CohortParticipant): void {
    if (!this.canManage(participant) || !this.isInactive(participant)) {
      return;
    }
    this.reactivate.emit(participant);
  }

  toggleEditRow(participant: CohortParticipant): void {
    if (this.isInactive(participant) || this.isSelf(participant)) {
      return;
    }
    if (this.activeEditId() === participant.id) {
      this.activeEditId.set(null);
    } else {
      this.activeEditId.set(participant.id);
      this.editRow.emit(participant);
    }
  }

  /** The role select of an edited row changed; picking the current role again does nothing. */
  onSelectRole(participant: CohortParticipant, newRole: string): void {
    if (!newRole || newRole === participant.role) {
      return;
    }
    this.changeRole.emit({ participant, newRole: newRole as CohortParticipantRole });
  }

  /** A new page size always goes back to the first page. */
  onPageSizeChange(size: number): void {
    this.pageSize.set(size);
    this.pageChange.emit(0);
  }

  onPageChange(nextPage: number): void {
    this.pageChange.emit(nextPage);
  }
}
