import {
  ChangeDetectionStrategy,
  Component,
  afterNextRender,
  computed,
  DestroyRef,
  ElementRef,
  Injector,
  viewChild,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericSelect,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';
import {
  CohortModeratorsStore,
  type ModeratorRow,
} from '../../../data-access/cohort-moderators.store';
import type { AssignModeratorRequest } from '../../../data-access/community.models';
import { CommunityStore } from '../../../data-access/community.store';
import { DebouncedSearch } from '../../../data-access/debounced-search';
import type {
  ModeratorSortColumn,
  ModeratorStatusCode,
} from '../../../data-access/community.models';
import { COMMUNITY_HELP_TOPICS } from '../../../help-topics';
import { ModerationFiltersComponent } from '../../../ui/moderation-filters/moderation-filters.component';
import { ModerationIntroComponent } from '../../../ui/moderation-intro/moderation-intro.component';
import type { ModeratorsTableSort } from '../../../ui/moderators-history-table/moderators-history-table.component';

/** Statuses of the filter, in the order the select offers them. */
const STATUSES: readonly ModeratorStatusCode[] = ['ACTIVE', 'REVOKED', 'EXPIRED'];

/** Column of the history table → column the backend orders by. */
const SORT_COLUMN: Readonly<Record<string, ModeratorSortColumn>> = {
  assignedAt: 'ASSIGNED_AT',
  student: 'STUDENT',
  assignedBy: 'ASSIGNED_BY',
  status: 'STATUS',
  expiresAt: 'EXPIRES_AT',
  reason: 'REASON',
};
import {
  ModeratorAssignDrawerComponent,
  type AssignPrefill,
} from '../../../ui/moderator-assign-drawer/moderator-assign-drawer.component';
import { ModeratorRevokeConfirmComponent } from '../../../ui/moderator-revoke-confirm/moderator-revoke-confirm.component';
import { ModeratorsHistoryTableComponent } from '../../../ui/moderators-history-table/moderators-history-table.component';

/** Moderator the revoke confirmation is about. */
interface RevokeTarget {
  readonly studentUserId: string;
  readonly studentName: string | null;
}

/**
 * Moderadores tab of the moderation screen: assign a student, revoke an assignment and read
 * the history.
 *
 * The moderation screen waits for the caller's permissions and only offers this tab with
 * `canAssignModerators`; the panel still checks it before calling the moderators endpoints.
 * The drawer and the revoke dialog keep their own form state; this panel only wires them
 * to the store and owns the toasts, which it dismisses when it goes away.
 */
@Component({
  selector: 'app-community-moderators-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericSelect,
    ModerationFiltersComponent,
    ModerationIntroComponent,
    ModeratorAssignDrawerComponent,
    ModeratorRevokeConfirmComponent,
    ModeratorsHistoryTableComponent,
    TPipe,
  ],
  providers: [CohortModeratorsStore],
  template: `
    <div class="moderators">
      <app-community-moderation-intro
        [text]="'community.moderators.page.subtitle' | t"
        [topic]="help.moderators"
      >
        @if (store.canAssign()) {
          <button
            genericButton
            data-assign
            #assignTrigger
            type="button"
            variant="primary"
            (click)="openAssign(null)"
          >
            {{ 'community.moderators.page.assignButton' | t }}
          </button>
        }
      </app-community-moderation-intro>

      <app-community-moderation-filters
        [searchValue]="search.input()"
        [searchLabel]="'community.moderators.filters.searchLabel' | t"
        [searchPlaceholder]="'community.moderators.filters.searchPlaceholder' | t"
        [clearLabel]="'community.moderation.search.clear' | t"
        [searchFeedback]="searchFeedback()"
        (searchChange)="search.change($event)"
        (searchSubmit)="search.submit($event)"
        (searchClear)="search.clear()"
      >
        <generic-select
          class="moderators-status"
          [label]="'community.moderators.filters.statusLabel' | t"
          [options]="statusOptions()"
          [value]="store.status() ?? ''"
          (valueChange)="selectStatus($event)"
        />
      </app-community-moderation-filters>

      <div class="moderators-content" [attr.aria-busy]="store.loading()">
        @if (store.loadError()) {
          <generic-callout
            tone="danger"
            [title]="'community.moderators.page.loadError.title' | t"
            [live]="true"
          >
            <p class="message">{{ 'community.moderators.page.loadError.description' | t }}</p>
            <button genericButton type="button" variant="secondary" (click)="store.load()">
              {{ 'community.moderators.page.retry' | t }}
            </button>
          </generic-callout>
        } @else if (filteredOut()) {
          <generic-empty-state
            [title]="'community.moderators.filters.noResultsTitle' | t"
            [description]="'community.moderators.filters.noResultsDescription' | t"
          >
            <button action genericButton type="button" variant="secondary" (click)="resetFilters()">
              {{ 'community.moderators.filters.reset' | t }}
            </button>
          </generic-empty-state>
        } @else {
          <app-community-moderators-history-table
            [rows]="store.rows()"
            [total]="store.total()"
            [page]="store.page()"
            [pageSize]="store.pageSize()"
            [activeStudentIds]="store.activeStudentIds()"
            (pageChange)="store.selectPage($event)"
            (pageSizeChange)="store.setPageSize($event)"
            (sortChange)="onSort($event)"
            [loading]="store.loading()"
            [canManage]="store.canAssign()"
            (revokeRequested)="requestRevoke($event)"
            (reassignRequested)="requestReassign($event)"
          />
        }
      </div>
    </div>

    <app-community-moderator-assign-drawer
      [(open)]="assignOpen"
      [studentOptions]="store.studentOptions()"
      [saving]="store.saving()"
      [serverErrors]="store.fieldErrors()"
      [actionError]="store.actionError() ?? store.studentsError()"
      [prefill]="assignPrefill()"
      (studentSearch)="store.searchStudents($event)"
      (submitted)="assign($event)"
      (closed)="store.clearFieldErrors()"
      (edited)="store.clearFieldErrors()"
    />

    <app-community-moderator-revoke-confirm
      [(open)]="revokeOpen"
      [studentName]="revokeTarget()?.studentName ?? null"
      [saving]="store.saving()"
      [serverErrors]="store.fieldErrors()"
      [actionError]="store.actionError()"
      (confirmed)="revoke($event)"
      (cancelled)="revokeTarget.set(null)"
      (edited)="store.clearFieldErrors()"
    />
  `,
  styleUrl: './moderators-panel.component.css',
})
export class ModeratorsPanelComponent {
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly community = inject(CommunityStore);
  private readonly injector = inject(Injector);
  private readonly assignTrigger = viewChild<ElementRef<HTMLElement>>('assignTrigger');

  protected readonly help = COMMUNITY_HELP_TOPICS;

  /** Store of the panel; the panel owns it, so leaving the tab drops the state. */
  protected readonly store = inject(CohortModeratorsStore);

  protected readonly assignOpen = signal(false);

  /** Data of the past assignment being reassigned, or `null` for a new assignment. */
  protected readonly assignPrefill = signal<AssignPrefill | null>(null);
  protected readonly revokeOpen = signal(false);
  protected readonly revokeTarget = signal<RevokeTarget | null>(null);

  /** Search field of the tab: same rules as the other tabs (2 characters, or Enter). */
  protected readonly search = new DebouncedSearch(term => this.store.setSearch(term));

  protected readonly statusOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('community.moderators.filters.all') },
      ...STATUSES.map(status => ({
        value: status,
        label: this.i18n.t(`community.moderators.status.${status.toLowerCase()}`),
      })),
    ];
  });

  /** Nothing passes the filters (not an empty cohort): the empty state offers to clear them. */
  protected readonly filteredOut = computed(
    () =>
      !this.store.loading() &&
      !this.store.loadError() &&
      this.store.total() === 0 &&
      (this.store.search() !== '' || this.store.status() !== null),
  );

  /** What a screen reader hears about the search: the count once a filter is applied. */
  protected readonly searchFeedback = computed(() => {
    this.i18n.lang();
    if (!this.store.search() && !this.store.status()) return '';
    return this.i18n.t('community.moderators.filters.results', {
      count: String(this.store.total()),
    });
  });

  /** Toasts opened by this panel, dismissed when it is left. */
  private readonly toastIds: string[] = [];

  constructor() {
    // Loads once the permission and the cohort are known; never without the permission.
    effect(() => {
      if (!this.store.canAssign() || !this.community.currentCohortId()) return;
      untracked(() => this.store.load());
    });

    inject(DestroyRef).onDestroy(() => {
      this.search.cancel();
      this.toastIds.forEach(id => this.toast.dismiss(id));
    });
  }

  protected async assign(request: AssignModeratorRequest): Promise<void> {
    if (!(await this.store.assign(request))) return;
    this.assignOpen.set(false);
    this.notify('community.moderators.page.toast.assigned');
  }

  protected selectStatus(value: string): void {
    this.store.setStatus(STATUSES.find(candidate => candidate === value) ?? null);
  }

  /** Clears the search and the status, and brings the whole history back. */
  protected resetFilters(): void {
    this.search.clear();
    this.store.setStatus(null);
  }

  /** A sorted header: the backend orders the whole history, so the first page comes back. */
  protected onSort(sort: ModeratorsTableSort): void {
    const column = SORT_COLUMN[sort.key];
    if (column) this.store.setSort(column, sort.direction === 'asc' ? 'ASC' : 'DESC');
  }

  /** Opens the drawer, empty or with the data of the assignment to reassign. */
  protected openAssign(prefill: AssignPrefill | null): void {
    this.store.clearFieldErrors();
    this.assignPrefill.set(prefill);
    this.assignOpen.set(true);
  }

  /** Reasignar on a past row: the same student and reason, ready to send. */
  protected requestReassign(row: ModeratorRow): void {
    this.openAssign({
      student: {
        value: row.studentUserId,
        label: row.studentName ?? this.i18n.t('community.moderators.table.unknownStudent'),
      },
      reason: row.reason,
    });
  }

  protected requestRevoke(row: { studentUserId: string; studentName: string | null }): void {
    this.store.clearFieldErrors();
    this.revokeTarget.set({ studentUserId: row.studentUserId, studentName: row.studentName });
    this.revokeOpen.set(true);
  }

  protected async revoke(reason: string): Promise<void> {
    const target = this.revokeTarget();
    if (!target) return;
    if (!(await this.store.revoke(target.studentUserId, reason))) return;
    this.revokeOpen.set(false);
    // The row's ⋮ is gone after the refresh, so the dialog has nowhere to return the focus.
    afterNextRender(() => this.assignTrigger()?.nativeElement.focus(), {
      injector: this.injector,
    });
    this.notify('community.moderators.page.toast.revoked');
  }

  private notify(key: string): void {
    this.toastIds.push(this.toast.success(this.i18n.t(key)));
  }
}
