import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  viewChild,
  WritableSignal,
} from '@angular/core';

import { catchError, finalize, forkJoin, map, Observable, of } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericDropdown,
  GenericEmptyState,
  GenericIcon,
  GenericMenuItem,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, persistedPageSize } from '../../../../core/pagination';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { pollEvery } from '../../../../core/utils/poll-every';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { COURSES_POLL_FAST_MS } from '../../data-access/courses-poll';
import {
  CohortGroup,
  CohortParticipant,
  cohortParticipantName,
  participantBelongsToGroup,
} from '../../data-access/cohort-groups.models';
import { CohortGroupsService } from '../../data-access/cohort-groups.service';
import {
  courseCodeMessage,
  errorStatus,
  userErrorMessage,
} from '../../data-access/http-error.utils';
import { CohortGroupCreateModalComponent } from '../../ui/cohort-group-create-modal/cohort-group-create-modal.component';
import { CohortGroupMembersManagerComponent } from '../../ui/cohort-group-members-manager/cohort-group-members-manager.component';
import { CohortGroupsNavigatorComponent } from '../../ui/cohort-groups-navigator/cohort-groups-navigator.component';
import { COURSES_HELP_TOPICS } from '../../help-topics';
import { CourseTabHeaderComponent } from '../../../../shared/ui/course-tab-header/course-tab-header.component';
import { CourseRoadmapsService } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.service';
import { GroupRoadmapAssignmentComponent } from '../../../roadmap/ui/group-roadmap-assignment/group-roadmap-assignment.component';

/**
 * Message for a failed group request: the specific reason the backend reports with its `code`,
 * else a text per status, else the fallback. Never the backend text, which can carry ids.
 */
function groupErrorMessage(error: unknown, fallback: string, i18n: I18nPort): string {
  const specific = courseCodeMessage(error, i18n);
  if (specific) return specific;
  switch (errorStatus(error)) {
    case 403:
      return i18n.t('courses.groups.errors.forbidden');
    case 404:
      return i18n.t('courses.groups.errors.notFound');
    default:
      return userErrorMessage(error, i18n, i18n.t(fallback));
  }
}

/** A 409 when creating or renaming a group means its name is taken: it belongs to the field. */
function isNameConflict(error: unknown): boolean {
  return errorStatus(error) === 409;
}

interface MembershipChangeResult {
  participant?: CohortParticipant;
  error?: unknown;
}

interface PendingMembershipMove {
  group: CohortGroup;
  participantIds: readonly string[];
  conflictingParticipantIds: readonly string[];
  description: string;
}

/** Id of the delete entry of the group actions menu. */
const DELETE_GROUP_ACTION = 'delete';

/**
 * Container page for cohort groups and their student memberships: a groups navigator on the
 * side and the members workspace of the selected group next to it.
 */
@Component({
  selector: 'app-cohort-groups-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericDropdown,
    GenericEmptyState,
    GenericIcon,
    GenericSkeleton,
    ErrorStateComponent,
    CohortGroupCreateModalComponent,
    CohortGroupMembersManagerComponent,
    CohortGroupsNavigatorComponent,
    CourseTabHeaderComponent,
    GroupRoadmapAssignmentComponent,
    HelpHintComponent,
    TPipe,
  ],
  template: `
    <section class="groups-page">
      <app-course-tab-header
        [heading]="'courses.groups.title' | t"
        [description]="'courses.groups.subtitle' | t"
      >
        <app-help-hint titleExtra [topic]="help.groups" />
        @if (canWrite()) {
          <generic-button
            actions
            variant="primary"
            size="sm"
            [disabled]="isDraft()"
            (click)="openCreateModal()"
          >
            {{ 'courses.groups.create' | t }}
          </generic-button>
        }
      </app-course-tab-header>

      <!-- A draft course has no students yet: groups are created once it is activated. -->
      @if (canWrite() && isDraft()) {
        <generic-callout tone="info" [title]="'courses.groups.draft.title' | t">
          <p>{{ 'courses.groups.draft.body' | t }}</p>
        </generic-callout>
      }

      <p class="tpi-sr-only" role="status">
        {{
          groupsResource.isLoading() && !groupsResource.hasValue()
            ? ('courses.groups.loading' | t)
            : ''
        }}
      </p>
      @if (groupsResource.isLoading() && !groupsResource.hasValue()) {
        <div class="loading-skeleton">
          <generic-skeleton variant="title" aria-hidden="true" />
          <generic-skeleton variant="text" [lines]="6" aria-hidden="true" />
        </div>
      } @else if (groupsResource.error()) {
        <app-error-state
          [title]="'courses.groups.loadErrorTitle' | t"
          [description]="'courses.groups.loadErrorBody' | t"
          [retryLabel]="'common.actions.retry' | t"
          (retry)="groupsResource.reload()"
        />
      } @else if (groups().length === 0) {
        <generic-empty-state
          [title]="'courses.groups.emptyTitle' | t"
          [description]="'courses.groups.emptyBody' | t"
        >
          <span icon class="empty-group-icon" aria-hidden="true">
            <generic-icon name="user" [size]="26" label="" />
            <generic-icon name="user" [size]="20" label="" />
          </span>
          @if (canWrite()) {
            <generic-button
              action
              variant="primary"
              size="sm"
              [disabled]="isDraft()"
              (click)="openCreateModal()"
            >
              {{ 'courses.groups.createFirst' | t }}
            </generic-button>
          }
        </generic-empty-state>
      } @else {
        <div class="groups-layout">
          <app-cohort-groups-navigator
            class="groups-navigator"
            [groups]="groups()"
            [selectedGroupId]="selectedGroupId()"
            (groupSelect)="selectGroup($event)"
          />

          <div class="groups-workspace">
            @if (selectedGroup(); as group) {
              <p class="tpi-sr-only" role="status">
                {{
                  studentsResource.isLoading() && !studentsResource.hasValue()
                    ? ('courses.groups.loadingStudents' | t)
                    : ''
                }}
              </p>
              @if (studentsResource.isLoading() && !studentsResource.hasValue()) {
                <div class="loading-skeleton workspace-state">
                  <generic-skeleton variant="title" aria-hidden="true" />
                  <generic-skeleton variant="text" [lines]="4" aria-hidden="true" />
                </div>
              } @else if (studentsResource.error()) {
                <app-error-state
                  class="workspace-state"
                  [title]="'courses.groups.studentsErrorTitle' | t"
                  [description]="'courses.groups.studentsErrorBody' | t"
                  [retryLabel]="'common.actions.retry' | t"
                  (retry)="studentsResource.reload()"
                />
              } @else {
                <app-cohort-group-members-manager
                  [group]="group"
                  [participants]="participants()"
                  [search]="search()"
                  [page]="page()"
                  [pageSize]="pageSize()"
                  [totalPages]="totalPages()"
                  [totalElements]="totalElements()"
                  [canWrite]="canWrite()"
                  [busy]="isMutatingMembership()"
                  [availableGroups]="groups()"
                  [memberCount]="selectedGroupMemberCount()"
                  (searchChange)="setSearch($event)"
                  (addParticipants)="addParticipants($event)"
                  (removeParticipants)="removeParticipants($event)"
                  (pageChange)="goToPage($event)"
                  (pageSizeChange)="setPageSize($event)"
                >
                  @if (canWrite()) {
                    <div groupActions class="group-actions">
                      <generic-button variant="secondary" size="sm" (click)="openEditModal(group)">
                        <generic-icon name="edit" [size]="16" label="" />
                        {{ 'courses.groups.edit' | t }}
                      </generic-button>
                      <generic-dropdown
                        iconOnly
                        align="right"
                        [label]="'courses.groups.moreActions' | t: { name: group.name }"
                        [items]="groupMenuItems()"
                        (itemSelect)="onGroupMenuSelect(group, $event)"
                      />
                    </div>
                  }
                </app-cohort-group-members-manager>
              }
            }
          </div>
        </div>
      }
    </section>

    @if (isCreateModalOpen()) {
      <app-cohort-group-create-modal
        [submitting]="isCreatingGroup()"
        [requestError]="createError()"
        [nameError]="nameError()"
        (created)="createGroup($event)"
        (cancelled)="closeCreateModal()"
      />
    }

    @if (editingGroup(); as groupToEdit) {
      <app-cohort-group-create-modal
        [group]="groupToEdit"
        [submitting]="isEditingGroup()"
        [requestError]="editError()"
        [nameError]="nameError()"
        (saved)="updateGroup($event)"
        (cancelled)="closeEditModal()"
      />
    }

    <!-- Deleting a group cannot be undone, so it is destructive: the focus starts on cancel. It waits
         for the server, so it stays open and cannot be cancelled until the delete answers. -->
    @if (deletingGroup(); as groupToDelete) {
      <generic-confirm-modal
        destructive
        [open]="true"
        [closeOnConfirm]="false"
        [confirmDisabled]="isDeletingGroup() || deletingGroupHasMembers()"
        [cancelDisabled]="isDeletingGroup()"
        [title]="'courses.groups.deleteConfirmTitle' | t"
        [message]="'courses.groups.deleteConfirmBody' | t: { name: groupToDelete.name }"
        [confirmLabel]="'courses.groups.deleteConfirmAction' | t"
        [cancelLabel]="'courses.common.cancel' | t"
        (confirmed)="confirmDeleteGroup()"
        (cancelled)="closeDeleteModal()"
      >
        @if (deleteError()) {
          <generic-callout tone="danger" [title]="'courses.general.actionErrorTitle' | t">
            <p>{{ deleteError() }}</p>
          </generic-callout>
        }
      </generic-confirm-modal>
    }

    @if (roadmapAssignmentGroup(); as groupToAssign) {
      <app-group-roadmap-assignment
        [courseId]="activeCohortId()!"
        [group]="groupToAssign"
        [previousGroups]="previousGroups()"
        (finished)="closeRoadmapAssignment($event)"
      />
    }

    <generic-confirm-modal
      [(open)]="moveConfirmOpen"
      [title]="'courses.groups.moveConfirmTitle' | t"
      [message]="moveConfirmMessage()"
      [confirmLabel]="'courses.groups.moveConfirmAction' | t"
      [cancelLabel]="'common.actions.cancel' | t"
      (confirmed)="confirmPendingMove()"
      (cancelled)="cancelPendingMove()"
    />
  `,
  styles: `
    .groups-page {
      display: grid;
      gap: var(--page-gap);
    }

    .groups-layout {
      display: grid;
      grid-template-columns: minmax(13rem, 23fr) minmax(0, 77fr);
      gap: var(--space-5);
      align-items: start;
    }

    .groups-navigator {
      position: sticky;
      top: var(--space-4);
    }

    .groups-workspace {
      min-width: 0;
    }

    .workspace-state {
      display: block;
      padding: var(--space-5);
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-card);
      background: var(--tpi-surface);
    }

    .empty-group-icon {
      display: inline-flex;
      align-items: flex-end;
      color: var(--tpi-primary);
    }

    .empty-group-icon generic-icon + generic-icon {
      margin-left: calc(var(--space-1) * -1);
    }

    .loading-skeleton {
      display: grid;
      gap: var(--space-3);
      padding: var(--space-4) 0;
    }

    .group-actions {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
    }

    @media (max-width: 64rem) {
      .groups-layout {
        grid-template-columns: minmax(0, 1fr);
      }

      .groups-navigator {
        position: static;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortGroupsPageComponent {
  private readonly service = inject(CohortGroupsService);
  private readonly courseRoadmaps = inject(CourseRoadmapsService);
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);

  readonly cohortId = input<string>();
  readonly activeCohortId = computed(() => this.cohortId() ?? this.facade.cohort()?.id);
  readonly canWrite = this.facade.canManageGroups;
  /** A draft course can't have groups yet: the backend only accepts them once it is active. */
  readonly isDraft = computed(() => this.facade.cohort()?.status === 'DRAFT');

  /** Help of the groups, beside the page title. */
  protected readonly help = COURSES_HELP_TOPICS;
  readonly selectedGroupId = signal('');
  readonly pendingCreatedGroupId = signal('');
  readonly search = signal('');
  readonly appliedSearch = signal('');
  private searchTimer?: ReturnType<typeof setTimeout>;
  private readonly _cleanupTimer = inject(DestroyRef).onDestroy(() =>
    clearTimeout(this.searchTimer),
  );
  readonly page = signal(0);
  readonly pageSize = persistedPageSize(PAGE_SIZE.dense, 'courses.groups.students');
  readonly participantOverrides = signal<ReadonlyMap<string, CohortParticipant>>(new Map());

  readonly groupsResource = this.service.listGroups(() => this.activeCohortId(), { quiet: true });
  readonly courseRoadmapsResource = this.courseRoadmaps.listResource(
    () => this.activeCohortId() ?? '',
  );
  readonly roadmapAssignmentGroup = signal<CohortGroup | null>(null);
  readonly previousGroups = signal<readonly CohortGroup[]>([]);
  // `value()` throws while a resource is in error; the page shows the error state instead.
  readonly groups = computed(() =>
    this.groupsResource.hasValue() ? (this.groupsResource.value() ?? []) : [],
  );
  private readonly studentsPage = computed(() =>
    this.studentsResource.hasValue() ? this.studentsResource.value() : undefined,
  );
  readonly selectedGroup = computed<CohortGroup | undefined>(() =>
    this.groups().find(group => group.id === this.selectedGroupId()),
  );
  readonly studentsResource = this.service.listStudents(
    () => (this.selectedGroupId() ? this.activeCohortId() : undefined),
    () => this.page(),
    () => this.appliedSearch(),
    { quiet: true, size: () => this.pageSize() },
  );
  readonly participants = computed(() => {
    const overrides = this.participantOverrides();
    return (this.studentsPage()?.content ?? []).map(participant =>
      participant.id ? (overrides.get(participant.id) ?? participant) : participant,
    );
  });
  readonly totalPages = computed(() => this.studentsPage()?.totalPages ?? 0);
  readonly totalElements = computed(
    () =>
      this.studentsPage()?.totalElements ??
      this.studentsPage()?.total ??
      this.participants().length,
  );

  /**
   * Members per group. The count is only exact when the loaded page holds the whole cohort
   * (no search and a single page), so it keeps the last exact counts while the user searches or
   * pages, and is `null` (no counts shown) for cohorts larger than one page.
   */
  readonly groupMemberCounts = linkedSignal<
    { complete: boolean; groups: readonly CohortGroup[]; participants: CohortParticipant[] },
    ReadonlyMap<string, number> | null
  >({
    source: () => ({
      complete:
        !this.studentsResource.isLoading() &&
        this.studentsPage() !== undefined &&
        this.search().trim() === '' &&
        this.totalPages() <= 1,
      groups: this.groups(),
      participants: this.participants(),
    }),
    computation: (source, previous) =>
      source.complete
        ? new Map(
            source.groups.map(group => [
              group.id,
              source.participants.filter(
                participant =>
                  participant.id !== undefined && participantBelongsToGroup(participant, group.id),
              ).length,
            ]),
          )
        : (previous?.value ?? null),
  });
  readonly selectedGroupMemberCount = computed(
    () => this.groupMemberCounts()?.get(this.selectedGroupId()) ?? null,
  );

  /** The members manager on screen, whose ticked students a background read would clear. */
  private readonly membersManager = viewChild(CohortGroupMembersManagerComponent);

  /**
   * Groups and members changed by other professors show up without F5: both are read again in the
   * background, keeping what is on screen. Skipped while a modal, a change or a selection of
   * students is open, since a new read clears the ticked students.
   */
  private readonly keepFresh = pollEvery(
    () => {
      this.groupsResource.reload();
      if (this.selectedGroupId()) this.studentsResource.reload();
    },
    {
      intervalMs: COURSES_POLL_FAST_MS,
      isBusy: () => {
        const manager = this.membersManager();
        return (
          this.groupsResource.isLoading() ||
          this.studentsResource.isLoading() ||
          this.isCreateModalOpen() ||
          this.editingGroup() !== null ||
          this.deletingGroup() !== null ||
          this.roadmapAssignmentGroup() !== null ||
          this.moveConfirmOpen() ||
          this.isMutatingMembership() ||
          (manager?.selectedMemberIds().size ?? 0) > 0 ||
          (manager?.selectedCandidateIds().size ?? 0) > 0
        );
      },
    },
  );
  /** Secondary actions of the selected group, behind the ⋮ menu next to Edit. */
  readonly groupMenuItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [{ id: DELETE_GROUP_ACTION, label: this.i18n.t('courses.groups.delete'), danger: true }];
  });

  readonly isCreateModalOpen = signal(false);
  readonly isCreatingGroup = signal(false);
  readonly createError = signal('');
  /** Name refused by the server, shown under the field of the open create or edit modal. */
  readonly nameError = signal('');
  readonly editingGroup = signal<CohortGroup | null>(null);
  readonly isEditingGroup = signal(false);
  readonly editError = signal('');
  readonly deletingGroup = signal<CohortGroup | null>(null);
  readonly isDeletingGroup = signal(false);
  readonly deleteError = signal('');
  readonly isMutatingMembership = signal(false);
  readonly pendingMembershipMove = signal<PendingMembershipMove | null>(null);
  readonly moveConfirmOpen = signal(false);
  readonly moveConfirmMessage = computed(() => {
    const pending = this.pendingMembershipMove();
    if (!pending) return '';
    return this.i18n.t(
      pending.conflictingParticipantIds.length === 1
        ? 'courses.groups.moveConfirmBody'
        : 'courses.groups.moveConfirmBodyMultiple',
      { students: pending.description, group: pending.group.name },
    );
  });

  constructor() {
    effect(() => {
      const groups = this.groups();
      const selectedId = this.selectedGroupId();
      const pendingId = this.pendingCreatedGroupId();
      if (pendingId && groups.some(group => group.id === pendingId)) {
        this.selectedGroupId.set(pendingId);
        this.pendingCreatedGroupId.set('');
      } else if (
        !pendingId &&
        groups.length > 0 &&
        !groups.some(group => group.id === selectedId)
      ) {
        this.selectedGroupId.set(groups[0].id);
      }
    });
  }

  selectGroup(groupId: string): void {
    if (groupId === this.selectedGroupId()) return;
    this.selectedGroupId.set(groupId);
    this.search.set('');
    // The search of the previous group must not keep filtering this one, nor fire late.
    clearTimeout(this.searchTimer);
    this.appliedSearch.set('');
    this.page.set(0);
  }

  openCreateModal(): void {
    if (!this.canWrite() || this.isDraft()) return;
    this.createError.set('');
    this.nameError.set('');
    this.isCreateModalOpen.set(true);
  }

  closeCreateModal(): void {
    if (!this.isCreatingGroup()) this.isCreateModalOpen.set(false);
  }

  createGroup(name: string): void {
    const cohortId = this.activeCohortId();
    if (!cohortId || this.isCreatingGroup()) return;
    const groupsBeforeCreate = this.groups();

    this.isCreatingGroup.set(true);
    this.createError.set('');
    this.nameError.set('');
    this.service
      .createGroup(cohortId, { name })
      .pipe(finalize(() => this.isCreatingGroup.set(false)))
      .subscribe({
        next: group => {
          this.isCreateModalOpen.set(false);
          this.selectedGroupId.set(group.id);
          this.pendingCreatedGroupId.set(group.id);
          this.toast.success(this.i18n.t('courses.groups.created', { name: group.name }));
          this.groupsResource.reload();
          if (
            this.canWrite() &&
            groupsBeforeCreate.length > 0 &&
            this.courseRoadmapsResource.hasValue() &&
            (this.courseRoadmapsResource.value()?.length ?? 0) > 0
          ) {
            this.previousGroups.set(groupsBeforeCreate);
            this.roadmapAssignmentGroup.set(group);
          }
        },
        error: (error: unknown) => this.showGroupFormError(error, this.createError, 'createError'),
      });
  }

  closeRoadmapAssignment(saved: boolean): void {
    this.roadmapAssignmentGroup.set(null);
    if (saved) this.courseRoadmapsResource.reload();
  }

  openEditModal(group: CohortGroup): void {
    if (!this.canWrite()) return;
    this.editError.set('');
    this.nameError.set('');
    this.editingGroup.set(group);
  }

  closeEditModal(): void {
    if (!this.isEditingGroup()) this.editingGroup.set(null);
  }

  updateGroup(name: string): void {
    const cohortId = this.activeCohortId();
    const group = this.editingGroup();
    if (!cohortId || !group || this.isEditingGroup()) return;

    this.isEditingGroup.set(true);
    this.editError.set('');
    this.nameError.set('');
    this.service
      .updateGroup(cohortId, group.id, { name })
      .pipe(finalize(() => this.isEditingGroup.set(false)))
      .subscribe({
        next: updated => {
          this.editingGroup.set(null);
          this.toast.success(this.i18n.t('courses.groups.edited', { name: updated.name }));
          this.groupsResource.reload();
          this.studentsResource.reload();
        },
        error: (error: unknown) => this.showGroupFormError(error, this.editError, 'editError'),
      });
  }

  /** A taken name goes under the field; any other failure above the form of the modal. */
  private showGroupFormError(
    error: unknown,
    target: WritableSignal<string>,
    fallbackKey: 'createError' | 'editError',
  ): void {
    if (isNameConflict(error)) {
      this.nameError.set(
        courseCodeMessage(error, this.i18n) ?? this.i18n.t('courses.groups.errors.conflict'),
      );
      return;
    }
    target.set(groupErrorMessage(error, `courses.groups.${fallbackKey}`, this.i18n));
  }

  /** Students still in the group being deleted; they must be moved before it can go. */
  readonly deletingGroupHasMembers = computed(() => {
    const group = this.deletingGroup();
    // Unknown counts (for example, a multi-page cohort) defer the final check to the server.
    return !!group && (this.groupMemberCounts()?.get(group.id) ?? 0) > 0;
  });

  openDeleteModal(group: CohortGroup): void {
    if (!this.canWrite()) return;
    const members = this.groupMemberCounts()?.get(group.id) ?? 0;
    this.deleteError.set(
      members > 0 ? this.i18n.t('courses.groups.errors.hasMembers', { n: members }) : '',
    );
    this.deletingGroup.set(group);
  }

  onGroupMenuSelect(group: CohortGroup, item: GenericMenuItem): void {
    if (item.id === DELETE_GROUP_ACTION) this.openDeleteModal(group);
  }

  closeDeleteModal(): void {
    if (!this.isDeletingGroup()) this.deletingGroup.set(null);
  }

  confirmDeleteGroup(): void {
    const cohortId = this.activeCohortId();
    const group = this.deletingGroup();
    if (!cohortId || !group || this.isDeletingGroup() || this.deletingGroupHasMembers()) return;

    this.isDeletingGroup.set(true);
    this.deleteError.set('');
    this.service
      .deleteGroup(cohortId, group.id)
      .pipe(finalize(() => this.isDeletingGroup.set(false)))
      .subscribe({
        next: () => {
          const wasSelected = this.selectedGroupId() === group.id;
          this.deletingGroup.set(null);
          this.toast.success(this.i18n.t('courses.groups.deleted'));
          if (wasSelected) {
            const nextGroup = this.groups().find(g => g.id !== group.id);
            this.selectedGroupId.set(nextGroup?.id ?? '');
          }
          this.groupsResource.reload();
          this.studentsResource.reload();
        },
        error: (error: unknown) =>
          this.deleteError.set(
            // The only conflict of a delete is a group still used by an access restriction.
            errorStatus(error) === 409
              ? this.i18n.t('courses.groups.errors.usedByRestriction')
              : groupErrorMessage(error, 'courses.groups.deleteError', this.i18n),
          ),
      });
  }

  setSearch(search: string): void {
    this.search.set(search);
    this.page.set(0);
    clearTimeout(this.searchTimer);
    if (!search.trim()) {
      this.appliedSearch.set('');
    } else {
      this.searchTimer = setTimeout(() => this.appliedSearch.set(search.trim()), 300);
    }
  }

  /** Moves to a zero-based page, ignoring indexes outside the available pages. */
  goToPage(index: number): void {
    if (index >= 0 && index < this.totalPages()) this.page.set(index);
  }

  setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }

  addParticipants(participantIds: readonly string[]): void {
    const group = this.selectedGroup();
    if (!group || this.isMutatingMembership()) return;

    const conflictingParticipantIds = participantIds.filter(participantId =>
      this.participants().some(
        participant =>
          participant.id === participantId &&
          (participant.groups ?? []).some(existingGroup => existingGroup.id !== group.id),
      ),
    );
    if (conflictingParticipantIds.length === 0) {
      this.changeMemberships(participantIds, true);
      return;
    }

    const conflictDetails = conflictingParticipantIds.flatMap(participantId => {
      const participant = this.participants().find(candidate => candidate.id === participantId);
      if (!participant) return [];
      const previousGroupNames = (participant.groups ?? [])
        .filter(existingGroup => existingGroup.id !== group.id)
        .map(existingGroup => existingGroup.name);
      return previousGroupNames.length > 0
        ? [
            this.i18n.t('courses.groups.moveStudentDescription', {
              name: cohortParticipantName(participant),
              commission: previousGroupNames.join(', '),
            }),
          ]
        : [];
    });
    this.pendingMembershipMove.set({
      group,
      participantIds,
      conflictingParticipantIds,
      description: conflictDetails.join('; '),
    });
    this.moveConfirmOpen.set(true);
  }

  confirmPendingMove(): void {
    const pending = this.pendingMembershipMove();
    this.pendingMembershipMove.set(null);
    if (!pending) return;
    this.changeMemberships(
      pending.participantIds,
      true,
      new Set(pending.conflictingParticipantIds),
    );
  }

  /** Cancelling (button or Esc) leaves everything as it was: it adds no one. */
  cancelPendingMove(): void {
    this.pendingMembershipMove.set(null);
  }

  removeParticipants(participantIds: readonly string[]): void {
    this.changeMemberships(participantIds, false);
  }

  private changeMemberships(
    participantIds: readonly string[],
    add: boolean,
    moveParticipantIds: ReadonlySet<string> = new Set(),
  ): void {
    const cohortId = this.activeCohortId();
    const group = this.selectedGroup();
    if (
      !cohortId ||
      !group ||
      participantIds.length === 0 ||
      !this.canWrite() ||
      this.isMutatingMembership()
    ) {
      return;
    }

    this.isMutatingMembership.set(true);
    const requests: Observable<MembershipChangeResult>[] = participantIds.map(participantId => {
      const request = add
        ? moveParticipantIds.has(participantId)
          ? this.service.moveStudentToGroup(cohortId, participantId, group.id)
          : this.service.addStudentToGroup(cohortId, participantId, group.id)
        : this.service.removeStudentFromGroup(cohortId, participantId, group.id);
      return request.pipe(
        map<CohortParticipant, MembershipChangeResult>(participant => ({ participant })),
        catchError((error: unknown) => of<MembershipChangeResult>({ error })),
      );
    });

    // One request per student, all of them quiet: the result is one success and one error toast.
    forkJoin(requests)
      .pipe(finalize(() => this.isMutatingMembership.set(false)))
      .subscribe(results => {
        const updatedParticipants: CohortParticipant[] = [];
        const errors: unknown[] = [];
        results.forEach(result => {
          if (result.participant?.id) updatedParticipants.push(result.participant);
          if (result.error) errors.push(result.error);
        });
        if (updatedParticipants.length > 0) {
          this.participantOverrides.update(current => {
            const updated = new Map(current);
            updatedParticipants.forEach(participant => updated.set(participant.id!, participant));
            return updated;
          });
          this.toast.success(
            this.i18n.t('courses.groups.updated', {
              count: updatedParticipants.length,
              noun: this.studentNoun(updatedParticipants.length),
              group: group.name,
            }),
          );
        }
        if (errors.length > 0) {
          this.toast.error(groupErrorMessage(errors[0], 'courses.groups.updateError', this.i18n));
        }
      });
  }

  private studentNoun(count: number): string {
    return this.i18n.t(count === 1 ? 'courses.groups.student' : 'courses.groups.students');
  }
}
