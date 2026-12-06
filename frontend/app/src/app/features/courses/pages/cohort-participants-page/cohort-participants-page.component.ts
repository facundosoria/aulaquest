import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  linkedSignal,
  ResourceRef,
  signal,
  untracked,
} from '@angular/core';
import { toSignal, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';

import { Observable, catchError, forkJoin, map, of } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericIcon,
  GenericConfirmModal,
  GenericDropdown,
  type GenericMenuItem,
  GenericModal,
  GenericPopover,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  type GenericTabItem,
  GenericTabs,
  GenericTextarea,
} from '@2026-p4-fe/ui';
import { CourseTabHeaderComponent } from '../../../../shared/ui/course-tab-header/course-tab-header.component';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, persistedPageSize } from '../../../../core/pagination';
import { pollEvery } from '../../../../core/utils/poll-every';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ExportService } from '../../../../core/services/export.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { COURSES_POLL_FAST_MS } from '../../data-access/courses-poll';
import { CohortGroup } from '../../data-access/cohort-groups.models';
import { CohortGroupsService } from '../../data-access/cohort-groups.service';
import {
  canManageParticipantHierarchically,
  CohortParticipant,
  CohortParticipantPageResponse,
  CohortParticipantRole,
  CohortParticipantsQuery,
  cohortSearchTerm,
  getParticipantRoleBadge,
  getParticipantStatusBadge,
  isParticipantInactive,
  participantStatusesForFilter,
  ParticipantsSort,
} from '../../data-access/cohort-participant.models';
import {
  PARTICIPANT_CSV_COLUMNS,
  ParticipantCsvColumn,
  participantsCsv,
} from '../../data-access/participants-csv';
import { studentProgressLink } from '../../data-access/student-progress-link';
import { ParticipantsExportModalComponent } from '../../ui/participants-export-modal/participants-export-modal.component';
import {
  CohortParticipantsService,
  IncompleteParticipantsReadError,
} from '../../data-access/cohort-participants.service';
import { cohortDisplayName } from '../../data-access/cohort-settings.models';
import { CoursesService } from '../../data-access/courses.service';
import { actionErrorMessage, userErrorMessage } from '../../data-access/http-error.utils';
import { RosterUploadFacade } from '../../data-access/roster-upload.facade';
import { RosterUploadOutcome } from '../../data-access/roster-upload.models';
import { CohortInvitationsPageComponent } from '../cohort-invitations-page/cohort-invitations-page.component';
import { InvitationCodeChipComponent } from '../../ui/invitation-code-chip/invitation-code-chip.component';
import { InvitationCodeModalComponent } from '../../ui/invitation-code-modal/invitation-code-modal.component';
import { CohortParticipantsTableComponent } from '../../ui/cohort-participants-table/cohort-participants-table.component';
import { ParticipantSummaryComponent } from '../../ui/participant-summary/participant-summary.component';
import { COURSES_HELP_TOPICS } from '../../help-topics';
import { RosterUploadModalComponent } from '../../ui/roster-upload-modal/roster-upload-modal.component';

/** Sorting options for cohort participants. */
export type SortOption = 'DEFAULT' | 'NEWEST_CONNECTION' | 'OLDEST_CONNECTION';

/** Order Courses applies for each option of «Ordenar por»; the default one is by name. */
const SORT_PARAMS: Readonly<Record<SortOption, ParticipantsSort>> = {
  DEFAULT: 'NAME',
  NEWEST_CONNECTION: 'NEWEST_CONNECTION',
  OLDEST_CONNECTION: 'OLDEST_CONNECTION',
};

/** Pause in typing after which the search reaches Courses. */
const SEARCH_DEBOUNCE_MS = 300;

/** Segmented view tabs for participants and invitations. */
export type ParticipantsViewTab = 'participants' | 'invitations';

/** Safely extracts content array from a resource without throwing on error status. */
function safeResourceContent<T>(
  resource: ResourceRef<{ content?: T[]; data?: T[] | { content?: T[] } } | T[] | undefined>,
): T[] {
  try {
    const val = resource.value();
    if (val) {
      if (Array.isArray(val)) {
        return val;
      }
      if ('content' in val && Array.isArray(val.content)) {
        return val.content;
      }
      const raw = val as unknown as Record<string, unknown>;
      if (Array.isArray(raw['data'])) {
        return raw['data'] as T[];
      }
      if (
        raw['data'] &&
        typeof raw['data'] === 'object' &&
        Array.isArray((raw['data'] as Record<string, unknown>)['content'])
      ) {
        return (raw['data'] as Record<string, unknown>)['content'] as T[];
      }
    }
    if (resource.status?.() === 'error') {
      return [];
    }
    return [];
  } catch {
    return [];
  }
}

/** Result of one mutation of a bulk action. */
interface BulkMutationResult {
  id: string;
  userKey?: string;
  success: boolean;
  error?: unknown;
}

@Component({
  selector: 'app-cohort-participants-page',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericIcon,
    GenericTabs,
    ErrorStateComponent,
    CourseTabHeaderComponent,
    GenericConfirmModal,
    GenericDropdown,
    GenericModal,
    GenericPopover,
    GenericSearchField,
    GenericSelect,
    GenericSkeleton,

    GenericTextarea,
    OverlayFocusDirective,
    CohortParticipantsTableComponent,
    ParticipantSummaryComponent,
    CohortInvitationsPageComponent,
    InvitationCodeChipComponent,
    InvitationCodeModalComponent,
    RosterUploadModalComponent,
    ParticipantsExportModalComponent,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './cohort-participants-page.component.html',
  styleUrl: './cohort-participants-page.component.css',
  providers: [RosterUploadFacade],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
/**
 * Smart container page for cohort participants management. The search, the filters, the order
 * and the pagination are applied by Courses (GET /participants): the page reads one page at a
 * time and coordinates the role/group assignments, the withdrawals and the export.
 */
export class CohortParticipantsPageComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly contextFacade = inject(CohortContextFacade);
  private readonly participantsService = inject(CohortParticipantsService);
  private readonly coursesService = inject(CoursesService);
  private readonly cohortGroupsService = inject(CohortGroupsService);
  /** Saves the generated files: the shared download of core (audit #1314, B-02). */
  private readonly exportService = inject(ExportService);
  private readonly toast = inject(ToastService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly i18n = inject(I18nPort);
  /** State and mutations of the shared manual/CSV upload modal. */
  readonly upload = inject(RosterUploadFacade);

  private readonly selfParamMap = toSignal(this.route.paramMap);
  private readonly parentParamMap = toSignal(
    this.route.parent ? this.route.parent.paramMap : of(convertToParamMap({})),
  );

  /** Authenticated user's ID. */
  readonly currentUserId = computed<string | null>(() => this.tokenStore.userId());

  /** Authenticated user's effective role. */
  readonly currentUserRole = computed<string>(() => {
    if (this.tokenStore.isAdmin()) {
      return 'ADMIN';
    }
    const cohortMemRole = this.contextFacade.membership()?.role;
    if (cohortMemRole) {
      return cohortMemRole;
    }
    const cohortProfRole = this.contextFacade.cohort()?.professorRole;
    if (cohortProfRole) {
      return cohortProfRole;
    }
    const roles = this.tokenStore.roles();
    return roles.length > 0 ? roles[0] : 'PROFESSOR';
  });

  /** Route parameter input if bound by the router. */
  readonly cohortId = input<string>();

  /** Effective cohort ID resolved from input, facade or route param hierarchy. */
  readonly effectiveCohortId = computed<string>(() => {
    const fromInput = this.cohortId();
    if (fromInput?.trim()) {
      return fromInput.trim();
    }
    const fromFacade = this.contextFacade.cohort()?.id;
    if (fromFacade?.trim()) {
      return fromFacade.trim();
    }
    const fromSelf = this.selfParamMap()?.get('cohortId');
    if (fromSelf?.trim()) {
      return fromSelf.trim();
    }
    const fromParent = this.parentParamMap()?.get('cohortId');
    if (fromParent?.trim()) {
      return fromParent.trim();
    }
    return (
      this.route.snapshot.paramMap.get('cohortId') ??
      this.route.parent?.snapshot.paramMap.get('cohortId') ??
      ''
    ).trim();
  });

  /** Live search query term (matches name, email or student number). */
  readonly searchTerm = signal<string>('');

  /** `searchTerm` once typing paused; only this one reaches Courses. */
  private readonly appliedSearch = signal<string>('');
  private searchTimer: ReturnType<typeof setTimeout> | undefined;

  /** Participant role filter ('', 'STUDENT', 'PROFESSOR', etc.). */
  readonly roleFilter = signal<string>('');

  /** Participant group filter ('', 'UNASSIGNED', or a group identifier). */
  readonly groupFilter = signal<string>('');

  /** Participant status filter ('' for active and pending, 'ACTIVE', 'PENDING', 'INACTIVE'). */
  readonly statusFilter = signal<string>('');

  /** Active sort criterion (Default, Newest connection, Oldest connection). */
  readonly sortBy = signal<SortOption>('DEFAULT');

  /** Options for sorting by last connection; labels are i18n keys. */
  readonly sortOptions: GenericSelectOption[] = (
    ['DEFAULT', 'NEWEST_CONNECTION', 'OLDEST_CONNECTION'] as const
  ).map(value => ({ value, label: `courses.participants.sort.${value}` }));

  /** Options of the sort select, translated. */
  readonly sortSelectOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return this.sortOptions.map(option => ({ ...option, label: this.i18n.t(option.label) }));
  });

  /** Options of the role filter; `''` lists every role. */
  readonly roleFilterOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('courses.participants.allRoles') },
      { value: 'STUDENT', label: this.i18n.t('courses.participants.students') },
      { value: 'PROFESSOR', label: this.i18n.t('courses.participants.professors') },
      { value: 'PROFESSOR_READ_ONLY', label: this.i18n.t('courses.participants.observers') },
      { value: 'GESTOR', label: this.i18n.t('courses.participants.managers') },
    ];
  });

  /** Options of the status filter; `''` lists the active and pending participants. */
  readonly statusFilterOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('courses.participants.activeAndPendingFilter') },
      { value: 'ACTIVE', label: this.i18n.t('courses.participants.activeFilter') },
      { value: 'PENDING', label: this.i18n.t('courses.participants.pendingFilter') },
      { value: 'INACTIVE', label: this.i18n.t('courses.participants.inactiveFilter') },
    ];
  });

  /** Active zero-based page index. */
  readonly page = signal<number>(0);

  /** Items per page. */
  readonly pageSize = persistedPageSize(PAGE_SIZE.dense);

  /** Active participant being confirmed for status change (deactivate). */
  readonly statusModalParticipant = signal<CohortParticipant | null>(null);

  /** Reason justification for withdrawal (mandatory). */
  readonly statusWithdrawReason = signal<string>('');

  /** Whether the user touched or attempted to submit the withdrawal reason. */
  readonly statusReasonTouched = signal<boolean>(false);

  /** Specific error text for status modal. */
  readonly statusModalError = signal<string>('');

  /** In-flight indicator for status change mutation. */
  readonly isSubmittingStatus = signal<boolean>(false);

  /** Active participant being confirmed for reactivation. */
  readonly reactivateModalParticipant = signal<CohortParticipant | null>(null);

  /** In-flight indicator for reactivation mutation. */
  readonly isSubmittingReactivation = signal<boolean>(false);
  /** The student and group of a removal that waits for its confirmation, or null. */
  readonly pendingGroupRemoval = signal<{
    participant: CohortParticipant;
    group: CohortGroup;
  } | null>(null);

  /** Whether the user has write/edit permissions. */
  readonly canWrite = this.contextFacade.canManageParticipants;

  /** Whether the current user is a student (hides the invitation code panel). */
  readonly isStudent = this.contextFacade.isStudent;

  /** Help of the participants (roles and statuses) and of the invitation code. */
  protected readonly help = COURSES_HELP_TOPICS;

  /** Current invitation code of the cohort. */
  readonly invitationCode = computed<string>(
    () => this.contextFacade.cohort()?.invitationCode ?? '',
  );

  /** In-flight indicator while the invitation code is being regenerated. */
  readonly isRegeneratingCode = this.contextFacade.isRegeneratingCode;

  /** In-flight indicator while a custom invitation code is being saved. */
  readonly isSavingCode = this.contextFacade.isSavingCode;

  /** Error text when saving a custom invitation code fails. */
  readonly saveCodeError = this.contextFacade.saveCodeError;

  /** Whether the custom invitation code modal is open. */
  readonly isCodeModalOpen = signal<boolean>(false);

  /** Active segmented view tab ('participants' | 'requests'). */
  readonly activeViewTab = signal<ParticipantsViewTab>('participants');

  /** Whether the dialog that picks the columns of the CSV is open. */
  readonly isExportModalOpen = signal<boolean>(false);

  /** Whether the CSV import modal is open. */
  readonly isImportModalOpen = signal<boolean>(false);

  /** In-flight indicator while the whole filtered list is read for the export. */
  readonly isExporting = signal<boolean>(false);

  constructor() {
    const tab = this.route.snapshot?.queryParamMap?.get('tab');
    if (tab === 'invitations') {
      this.activeViewTab.set('invitations');
    }
    this.destroyRef.onDestroy(() => clearTimeout(this.searchTimer));
    // A change that empties the last page (a withdrawal, a filter on another tab) would leave the
    // table past the end: move back to the last page that has rows.
    effect(() => {
      const answer = this.participantsResource.hasValue()
        ? this.participantsResource.value()
        : undefined;
      if (!answer || (answer.content?.length ?? 0) > 0) return;
      const lastPage = Math.max(0, (answer.totalPages ?? 0) - 1);
      if (untracked(this.page) > lastPage) this.page.set(lastPage);
    });
  }

  /** Local overrides to ensure immediate UI reactivity upon role, group, or status updates. */
  readonly localRoleOverrides = signal<Map<string, CohortParticipantRole>>(new Map());
  readonly localGroupOverrides = signal<Map<string, CohortGroup[]>>(new Map());
  readonly localStatusOverrides = signal<Map<string, string>>(new Map());

  /**
   * Declarative query resource using Angular 22 httpResource for cohort groups.
   * Loads groups directly from GET /course/course-cohorts/{cohortId}/groups.
   */
  readonly cohortGroupsResource = this.cohortGroupsService.listGroups(
    () => this.effectiveCohortId(),
    { quiet: true },
  );

  /**
   * Available groups in the cohort, loaded from the cohort groups endpoint. A failed load leaves
   * the group filter without groups: `value()` throws while the resource is in error.
   */
  readonly availableGroups = computed<CohortGroup[]>(() =>
    this.cohortGroupsResource.hasValue() ? (this.cohortGroupsResource.value() ?? []) : [],
  );

  /** Options of the group filter: every group, the unassigned students, or all of them. */
  readonly groupFilterOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('courses.participants.allGroups') },
      { value: 'UNASSIGNED', label: this.i18n.t('courses.participants.unassigned') },
      ...this.availableGroups().map(group => ({ value: group.id, label: group.name })),
    ];
  });

  /** Search, filters and order as Courses applies them; undefined while there is no cohort. */
  readonly participantsQuery = computed<CohortParticipantsQuery | undefined>(() => {
    const cohortId = this.effectiveCohortId();
    if (!cohortId) return undefined;
    const group = this.groupFilter().trim();
    return {
      cohortId,
      search: this.appliedSearch(),
      role: this.roleFilter().trim(),
      statuses: participantStatusesForFilter(this.statusFilter().trim()),
      groupId: group && group !== 'UNASSIGNED' ? group : null,
      withoutGroup: group === 'UNASSIGNED',
      sort: SORT_PARAMS[this.sortBy()],
    };
  });

  /**
   * The page of participants on screen (GET /course/course-cohorts/{cohortId}/participants): the
   * search, filters, order and pagination are applied by Courses, so the totals are the filtered ones.
   */
  readonly participantsResource = this.participantsService.getCohortParticipantsPageResource(
    () => this.participantsQuery(),
    () => this.page(),
    () => this.pageSize(),
    // Bumped by the cohort layout (professors assigned from its modal) and by this page.
    () => this.contextFacade.participantsRefreshTrigger(),
  );

  /**
   * Other professors and students joining change the list while it is open: it is read again in
   * the background, keeping the rows on screen. Skipped on the invitations tab and while a modal
   * or a change is open, so a read never moves the row being acted on.
   */
  private readonly keepFresh = pollEvery(() => this.participantsResource.reload(), {
    intervalMs: COURSES_POLL_FAST_MS,
    isBusy: () =>
      this.participantsResource.isLoading() ||
      this.activeViewTab() !== 'participants' ||
      this.statusModalParticipant() !== null ||
      this.reactivateModalParticipant() !== null ||
      this.pendingGroupRemoval() !== null ||
      this.isSubmittingStatus() ||
      this.isSubmittingReactivation() ||
      this.isImportModalOpen() ||
      this.isExportModalOpen() ||
      this.isCodeModalOpen() ||
      this.regenerateConfirmOpen(),
  });

  /**
   * Participants of the page from the official participants endpoint, with optimistic local
   * overrides applied.
   */
  readonly combinedParticipants = computed<CohortParticipant[]>(() => {
    const raw = safeResourceContent(this.participantsResource);
    const roleOverrides = this.localRoleOverrides();
    const groupOverrides = this.localGroupOverrides();
    const statusOverrides = this.localStatusOverrides();

    // Deduplicate by unique user identity (userId || email || id) to prevent duplicate rows
    const dedupMap = new Map<string, CohortParticipant>();
    for (const p of raw) {
      const key = (p.userId || p.email || p.id || '').trim().toLowerCase();
      if (!key) {
        dedupMap.set(p.id, p);
        continue;
      }
      const existing = dedupMap.get(key);
      if (!existing) {
        dedupMap.set(key, p);
      } else {
        const existingInactive = isParticipantInactive(existing.status);
        const pInactive = isParticipantInactive(p.status);
        if (pInactive && !existingInactive) {
          dedupMap.set(key, p);
        } else if (!pInactive && existingInactive) {
          // Keep existing inactive record
        } else {
          dedupMap.set(key, {
            ...existing,
            ...p,
            groups: p.groups?.length ? p.groups : existing.groups,
          });
        }
      }
    }
    const dedupedList = Array.from(dedupMap.values());

    return dedupedList.map(p => {
      const overrideRole =
        roleOverrides.get(p.id) ?? (p.userId ? roleOverrides.get(p.userId) : undefined);
      const effectiveRole = overrideRole ?? p.role;
      const overrideGroups =
        groupOverrides.get(p.id) ?? (p.userId ? groupOverrides.get(p.userId) : undefined);
      const overrideStatus =
        statusOverrides.get(p.id) ?? (p.userId ? statusOverrides.get(p.userId) : undefined);

      let groups = p.groups;
      if (overrideGroups !== undefined) {
        groups = overrideGroups;
      } else if (!groups && p.groupName) {
        groups = [
          {
            id: p.groupId ?? p.groupName,
            name: p.groupName,
            courseCohortId: '',
          },
        ];
      }

      // Only students can have groups
      if (effectiveRole !== 'STUDENT') {
        groups = [];
      }

      return {
        ...p,
        role: effectiveRole,
        groups: groups ?? [],
        groupName: groups && groups.length > 0 ? groups[0].name : null,
        groupId: groups && groups.length > 0 ? groups[0].id : null,
        status: overrideStatus ?? p.status,
      };
    });
  });

  /** Whether any filter (role, group, status, or search) is active. */
  readonly hasActiveFilters = computed<boolean>(() => {
    return (
      cohortSearchTerm(this.searchTerm()).trim().length > 0 ||
      this.roleFilter().trim().length > 0 ||
      this.groupFilter().trim().length > 0 ||
      this.statusFilter().trim().length > 0
    );
  });

  /** Number of active filters applied in the filter menu. */
  readonly activeFiltersCount = computed<number>(() => {
    let count = 0;
    if (this.roleFilter().trim().length > 0) {
      count++;
    }
    if (this.groupFilter().trim().length > 0) {
      count++;
    }
    if (this.statusFilter().trim().length > 0) {
      count++;
    }
    return count;
  });

  /**
   * Totals of the last answer: they describe the filtered set. Kept while the next page loads, so
   * the counters and the pager do not jump to zero between pages.
   */
  private readonly lastTotals = linkedSignal<
    CohortParticipantPageResponse | undefined,
    { elements: number; pages: number }
  >({
    source: () =>
      this.participantsResource.hasValue() ? this.participantsResource.value() : undefined,
    computation: (answer, previous) =>
      answer
        ? {
            elements: answer.totalElements ?? answer.total ?? 0,
            pages: answer.totalPages ?? 0,
          }
        : (previous?.value ?? { elements: 0, pages: 0 }),
  });

  /** Total matching items across all active filters. */
  readonly totalElements = computed<number>(() => this.lastTotals().elements);

  /** Total page count. */
  readonly totalPages = computed<number>(() => Math.max(1, this.lastTotals().pages));

  /** Participants displayed in the table: the page Courses answered. */
  readonly paginatedParticipants = computed<CohortParticipant[]>(() => this.combinedParticipants());

  readonly isLoading = computed<boolean>(() => this.participantsResource.isLoading());

  /** Error state flag (only if query failed and no participants are present). */
  /** Error state flag when reloading failed while previously cached participants exist. */
  readonly hasReloadError = computed<boolean>(() => {
    const status = this.participantsResource.status?.();
    const error = this.participantsResource.error?.();
    return (status === 'error' || !!error) && this.combinedParticipants().length > 0;
  });

  /** Retries reloading the participants resource. */
  reloadParticipants(): void {
    this.participantsResource.reload();
  }

  readonly hasError = computed<boolean>(() => {
    const status = this.participantsResource.status?.();
    const error = this.participantsResource.error?.();
    return (status === 'error' || !!error) && this.combinedParticipants().length === 0;
  });

  /** HTTP status of the failed participants load; the interceptor rethrows it as an `ApiError`. */
  private readonly loadErrorStatus = computed(() =>
    httpStatusOf(this.participantsResource.error()),
  );

  /** Differentiated user-facing error title. */
  readonly errorTitle = computed<string>(() => {
    this.i18n.lang();
    const status = this.loadErrorStatus();
    if (status === 401 || status === 403) {
      return this.i18n.t('courses.participants.errors.unauthorizedTitle');
    }
    if (status === 404) {
      return this.i18n.t('courses.participants.errors.notFoundTitle');
    }
    return this.i18n.t('courses.participants.errors.loadTitle');
  });

  /** Differentiated user-facing error message. */
  readonly errorMessage = computed<string>(() => {
    this.i18n.lang();
    switch (this.loadErrorStatus()) {
      case 401:
        return this.i18n.t('courses.participants.errors.sessionExpired');
      case 403:
        return this.i18n.t('courses.participants.errors.forbidden');
      case 404:
        return this.i18n.t('courses.participants.errors.notFound');
      default:
        return userErrorMessage(
          this.participantsResource.error(),
          this.i18n,
          this.i18n.t('courses.participants.errors.generic'),
        );
    }
  });

  /** Retrying only helps when the failure was not a refusal or a missing cohort. */
  readonly canRetryLoad = computed(() => {
    const status = this.loadErrorStatus();
    return status !== 401 && status !== 403 && status !== 404;
  });

  onSearchChange(term: string): void {
    this.searchTerm.set(term);
    clearTimeout(this.searchTimer);
    // Below the minimum the list is not searched; leaving the term unchanged keeps the page.
    const applied = cohortSearchTerm(term);
    if (applied === this.appliedSearch()) return;
    this.searchTimer = setTimeout(() => {
      this.appliedSearch.set(applied);
      this.page.set(0);
    }, SEARCH_DEBOUNCE_MS);
  }

  selectSort(option: string): void {
    this.sortBy.set(
      option === 'NEWEST_CONNECTION' || option === 'OLDEST_CONNECTION' ? option : 'DEFAULT',
    );
    this.page.set(0);
  }

  selectRole(role: string): void {
    this.roleFilter.set(role);
    this.page.set(0);
  }

  selectGroup(group: string): void {
    this.groupFilter.set(group);
    this.page.set(0);
  }

  selectStatus(status: string): void {
    this.statusFilter.set(status);
    this.page.set(0);
  }

  clearAllFilters(): void {
    this.roleFilter.set('');
    this.groupFilter.set('');
    this.statusFilter.set('');
    this.sortBy.set('DEFAULT');
    this.page.set(0);
  }

  /** Opens the progress of a student; the route is addressed by the user id, not the membership. */
  openProgress(participant: CohortParticipant): void {
    const cohortId = this.effectiveCohortId();
    if (!cohortId || !participant.userId) {
      return;
    }
    const link = studentProgressLink(cohortId, participant.userId);
    void this.router.navigate([...link.commands], { queryParams: link.queryParams });
  }

  /** Students are withdrawn through their enrollment; everyone else is teaching staff. */
  isStudentParticipant(participant: CohortParticipant): boolean {
    return participant.role === 'STUDENT';
  }

  isSelf(participant: CohortParticipant): boolean {
    const myId = this.currentUserId();
    return Boolean(myId && (participant.userId === myId || participant.id === myId));
  }

  openStatusModal(participant: CohortParticipant): void {
    if (this.isSelf(participant)) {
      return;
    }
    this.statusModalParticipant.set(participant);
    this.statusWithdrawReason.set('');
    this.statusReasonTouched.set(false);
    this.statusModalError.set('');
  }

  closeStatusModal(): void {
    if (this.isSubmittingStatus()) {
      return;
    }
    this.statusModalParticipant.set(null);
    this.statusWithdrawReason.set('');
    this.statusReasonTouched.set(false);
    this.statusModalError.set('');
  }

  onWithdrawReasonChange(value: string): void {
    this.statusWithdrawReason.set(value);
  }

  confirmStatusChange(): void {
    const participant = this.statusModalParticipant();
    const cohortId = this.effectiveCohortId();

    if (!participant || !cohortId) {
      return;
    }

    this.statusReasonTouched.set(true);
    const reason = this.statusWithdrawReason().trim();
    if (!reason) {
      // The textarea shows the missing reason; the callout is kept for failed requests.
      return;
    }

    const targetKey = participant.id;
    const userKey = participant.userId;

    this.isSubmittingStatus.set(true);
    this.statusModalError.set('');

    // Apply optimistic override to INACTIVE
    this.localStatusOverrides.update(map => {
      const next = new Map(map);
      next.set(targetKey, 'INACTIVE');
      if (userKey) {
        next.set(userKey, 'INACTIVE');
      }
      return next;
    });

    // A student leaves through the enrollment; the teaching staff through its assignment.
    const withdraw$: Observable<unknown> = this.isStudentParticipant(participant)
      ? this.coursesService.withdrawEnrollment(participant.id, reason)
      : this.participantsService.updateProfessorStatus(cohortId, participant.id, {
          active: false,
          reason,
        });

    withdraw$.subscribe({
      next: () => {
        this.isSubmittingStatus.set(false);
        this.closeStatusModal();
        // Clear optimistic override so the real status from the backend takes effect upon reload
        this.localStatusOverrides.update(map => {
          const next = new Map(map);
          next.delete(targetKey);
          if (userKey) {
            next.delete(userKey);
          }
          return next;
        });
        this.participantsResource.reload();
        this.contextFacade.notifyParticipantsChanged();
        this.toast.success(this.i18n.t('courses.participants.toasts.withdrawn'));
      },
      error: (err: unknown) => {
        this.isSubmittingStatus.set(false);
        // Revert optimistic override
        this.localStatusOverrides.update(map => {
          const next = new Map(map);
          next.delete(targetKey);
          if (userKey) {
            next.delete(userKey);
          }
          return next;
        });
        // A form with a reason: the modal explains the failure; both requests skip the toast.
        this.statusModalError.set(
          userErrorMessage(err, this.i18n, this.i18n.t('courses.participants.errors.withdraw')),
        );
      },
    });
  }

  openReactivateModal(participant: CohortParticipant): void {
    if (this.isSelf(participant)) {
      return;
    }
    this.reactivateModalParticipant.set(participant);
  }

  closeReactivateModal(): void {
    if (this.isSubmittingReactivation()) {
      return;
    }
    this.reactivateModalParticipant.set(null);
  }

  confirmReactivation(): void {
    const participant = this.reactivateModalParticipant();
    const cohortId = this.effectiveCohortId();
    if (!participant || !cohortId) {
      return;
    }

    const targetKey = participant.id;
    const userKey = participant.userId;

    this.isSubmittingReactivation.set(true);

    // Apply optimistic override to ACTIVE
    this.localStatusOverrides.update(map => {
      const next = new Map(map);
      next.set(targetKey, 'ACTIVE');
      if (userKey) {
        next.set(userKey, 'ACTIVE');
      }
      return next;
    });

    const reactivate$: Observable<unknown> = this.isStudentParticipant(participant)
      ? this.coursesService.reactivateEnrollment(participant.id)
      : this.participantsService.updateProfessorStatus(cohortId, participant.id, { active: true });

    reactivate$.subscribe({
      next: () => {
        this.isSubmittingReactivation.set(false);
        this.closeReactivateModal();
        this.localStatusOverrides.update(map => {
          const next = new Map(map);
          next.delete(targetKey);
          if (userKey) {
            next.delete(userKey);
          }
          return next;
        });
        this.participantsResource.reload();
        this.contextFacade.notifyParticipantsChanged();
        this.toast.success(this.i18n.t('courses.participants.toasts.reactivated'));
      },
      error: (error: unknown) => {
        this.isSubmittingReactivation.set(false);
        this.localStatusOverrides.update(map => {
          const next = new Map(map);
          next.delete(targetKey);
          if (userKey) {
            next.delete(userKey);
          }
          return next;
        });
        // A one-off action: one toast of the page.
        this.toast.error(actionErrorMessage(error, this.i18n));
      },
    });
  }

  onPageChange(newPage: number): void {
    this.page.set(newPage);
  }

  onDirectRoleChange(event: {
    participant: CohortParticipant;
    newRole: CohortParticipantRole;
  }): void {
    const { participant, newRole } = event;
    const cohortId = this.effectiveCohortId();
    if (!participant || !cohortId) {
      return;
    }

    const canManage = (p: CohortParticipant): boolean =>
      !this.isSelf(p) &&
      canManageParticipantHierarchically(this.currentUserRole(), this.currentUserId(), p);

    const targets: CohortParticipant[] = canManage(participant) ? [participant] : [];

    if (targets.length === 0) {
      return;
    }

    this.localRoleOverrides.update(map => {
      const next = new Map(map);
      for (const t of targets) {
        next.set(t.id, newRole);
        if (t.userId) {
          next.set(t.userId, newRole);
        }
      }
      return next;
    });

    if (newRole !== 'STUDENT') {
      this.localGroupOverrides.update(map => {
        const next = new Map(map);
        for (const t of targets) {
          next.delete(t.id);
          if (t.userId) {
            next.delete(t.userId);
          }
        }
        return next;
      });
    }

    const requests: Observable<BulkMutationResult>[] = targets.map(t =>
      this.participantsService.changeParticipantRole(cohortId, t.id, { newRole }).pipe(
        map((): BulkMutationResult => ({ id: t.id, userKey: t.userId, success: true })),
        catchError((err: unknown) =>
          of<BulkMutationResult>({ id: t.id, userKey: t.userId, success: false, error: err }),
        ),
      ),
    );

    forkJoin(requests).subscribe({
      next: (results: BulkMutationResult[]) => {
        const failed = results.filter(r => !r.success);
        if (failed.length > 0) {
          this.localRoleOverrides.update(map => {
            const next = new Map(map);
            for (const f of failed) {
              next.delete(f.id);
              if (f.userKey) {
                next.delete(f.userKey);
              }
            }
            return next;
          });
        }
        this.participantsResource.reload();
        if (failed.length === 0) {
          this.toast.success(this.i18n.t('courses.participants.toasts.roleUpdated'));
        } else {
          const fallback = this.i18n.t('courses.participants.errors.role');
          const message = failed[0]?.error
            ? userErrorMessage(failed[0].error, this.i18n, fallback)
            : fallback;
          this.toast.error(message);
        }
      },
    });
  }

  /** Adding to a group goes straight; taking someone out of one waits for a confirmation. */
  requestParticipantGroupChange(event: {
    participant: CohortParticipant;
    group: CohortGroup;
    selected: boolean;
  }): void {
    if (event.selected) {
      this.onToggleParticipantGroup(event);
      return;
    }
    this.pendingGroupRemoval.set({ participant: event.participant, group: event.group });
  }

  confirmGroupRemoval(): void {
    const pending = this.pendingGroupRemoval();
    this.pendingGroupRemoval.set(null);
    if (pending) this.onToggleParticipantGroup({ ...pending, selected: false });
  }

  cancelGroupRemoval(): void {
    this.pendingGroupRemoval.set(null);
  }

  onToggleParticipantGroup(event: {
    participant: CohortParticipant;
    group: CohortGroup;
    selected: boolean;
  }): void {
    const { participant, group, selected } = event;
    const cohortId = this.effectiveCohortId();
    if (!participant || !cohortId || participant.role !== 'STUDENT') {
      return;
    }

    const isInGroup = (participant.groups ?? []).some(g => g.id === group.id);
    const targets = selected !== isInGroup ? [participant] : [];

    if (targets.length === 0) {
      return;
    }

    const previousGroupsMap = new Map<string, CohortGroup[]>();
    for (const t of targets) {
      previousGroupsMap.set(t.id, t.groups ?? []);
    }

    this.localGroupOverrides.update(map => {
      const next = new Map(map);
      for (const t of targets) {
        const currentGroups = t.groups ?? [];
        const nextGroups = selected
          ? [...currentGroups.filter(g => g.id !== group.id), group]
          : currentGroups.filter(g => g.id !== group.id);
        next.set(t.id, nextGroups);
        if (t.userId) {
          next.set(t.userId, nextGroups);
        }
      }
      return next;
    });

    const requests: Observable<BulkMutationResult>[] = targets.map(t =>
      (selected
        ? this.cohortGroupsService.addStudentToGroup(cohortId, t.id, group.id)
        : this.cohortGroupsService.removeStudentFromGroup(cohortId, t.id, group.id)
      ).pipe(
        map((): BulkMutationResult => ({ id: t.id, userKey: t.userId, success: true })),
        catchError((err: unknown) =>
          of<BulkMutationResult>({ id: t.id, userKey: t.userId, success: false, error: err }),
        ),
      ),
    );

    forkJoin(requests).subscribe({
      next: (results: BulkMutationResult[]) => {
        const failed = results.filter(r => !r.success);
        if (failed.length > 0) {
          this.localGroupOverrides.update(map => {
            const next = new Map(map);
            for (const f of failed) {
              const prev = previousGroupsMap.get(f.id) ?? [];
              next.set(f.id, prev);
              if (f.userKey) {
                next.set(f.userKey, prev);
              }
            }
            return next;
          });
        }
        this.participantsResource.reload();
        if (failed.length === 0) {
          this.toast.success(
            this.i18n.t(
              selected
                ? 'courses.participants.toasts.groupAdded'
                : 'courses.participants.toasts.groupRemoved',
              { group: group.name },
            ),
          );
        } else {
          const fallback = this.i18n.t('courses.participants.errors.group');
          const message = failed[0]?.error
            ? userErrorMessage(failed[0].error, this.i18n, fallback)
            : fallback;
          this.toast.error(message);
        }
      },
    });
  }

  getDisplayName(participant: CohortParticipant): string {
    if (participant.fullName?.trim()) {
      return participant.fullName.trim();
    }
    const parts = [participant.firstName, participant.lastName].filter(Boolean);
    return parts.length > 0 ? parts.join(' ').trim() : participant.email;
  }

  getParticipantSubtitle(participant: CohortParticipant): string {
    return participant.email;
  }

  selectViewTab(tab: ParticipantsViewTab): void {
    this.activeViewTab.set(tab);
  }

  /** The two views of the tab, switched by the tabs under the header. */
  readonly viewTabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      {
        id: 'participants',
        label: this.i18n.t('courses.participants.participantsTab'),
        count: this.totalElements(),
      },
      { id: 'invitations', label: this.i18n.t('courses.participants.invitationsTab') },
    ];
  });

  onViewTabChange(id: string): void {
    if (id === 'participants' || id === 'invitations') this.selectViewTab(id);
  }

  /** Whether the confirmation to regenerate the invitation code is open. */
  readonly regenerateConfirmOpen = signal(false);
  /** Whether the filters panel is open. */
  readonly filtersOpen = signal(false);

  /** "Administrar" menu of the invitation code: rare actions, regenerating marked as risky. */
  readonly codeMenuItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    const busy = this.isRegeneratingCode() || this.isSavingCode();
    return [
      { id: 'customize', label: this.i18n.t('courses.participants.customizeCode'), disabled: busy },
      {
        id: 'regenerate',
        label: this.i18n.t(
          this.isRegeneratingCode()
            ? 'courses.header.regenerating'
            : 'courses.participants.regenerateCode',
        ),
        disabled: busy,
        danger: true,
      },
    ];
  });

  /** Accessible name of the filters button, with how many filters are on. */
  readonly filtersButtonLabel = computed(() => {
    this.i18n.lang();
    const count = this.activeFiltersCount();
    return count > 0
      ? this.i18n.t('courses.participants.filtersButtonActive', { count })
      : this.i18n.t('courses.participants.filtersButton');
  });

  onCodeAction(item: GenericMenuItem): void {
    if (item.id === 'customize') this.openCodeModal();
    if (item.id === 'regenerate') this.regenerateConfirmOpen.set(true);
  }

  confirmRegenerateCode(): void {
    this.regenerateConfirmOpen.set(false);
    this.regenerateInvitationCode();
  }

  regenerateInvitationCode(): void {
    this.contextFacade.regenerateInvitationCode();
  }

  /** The browser could not copy the invitation code: a one-off action, one toast. */
  onCodeCopyFailed(): void {
    this.toast.error(this.i18n.t('courses.card.copyFailed'));
  }

  openCodeModal(): void {
    this.contextFacade.clearSaveCodeError();
    this.isCodeModalOpen.set(true);
  }

  closeCodeModal(): void {
    if (this.isSavingCode()) {
      return;
    }
    this.isCodeModalOpen.set(false);
  }

  saveInvitationCode(code: string): void {
    this.contextFacade.setInvitationCode(code, () => this.isCodeModalOpen.set(false));
  }

  /** CSV name built from the cohort name: the file must not expose the cohort id. */
  private exportFileName(): string {
    const cohort = this.contextFacade.cohort();
    const slug = (cohort ? cohortDisplayName(cohort) : '')
      .normalize('NFD')
      .replace(/[̀-ͯ]/g, '')
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-+|-+$/g, '');
    return slug ? `participantes-${slug}.csv` : 'participantes-curso.csv';
  }

  /** Opens the dialog where the professor picks the columns of the CSV. */
  exportCsv(): void {
    if (!this.effectiveCohortId()) {
      return;
    }
    this.isExportModalOpen.set(true);
  }

  closeExportModal(): void {
    this.isExportModalOpen.set(false);
  }

  /**
   * Downloads what the professor is looking at (current filters and order, every page) with the
   * chosen columns. The table holds one page only, so the whole filtered list is read from Courses
   * when the professor exports. The roster CSV only had the emails; this file carries the data of
   * the table.
   */
  exportParticipants(columns: readonly ParticipantCsvColumn[]): void {
    const query = this.participantsQuery();
    if (!query || columns.length === 0 || this.isExporting()) {
      return;
    }
    this.isExportModalOpen.set(false);
    this.isExporting.set(true);
    this.participantsService
      .readCohortParticipants(query)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: participants => {
          this.isExporting.set(false);
          this.saveParticipantsCsv(participants, columns);
        },
        error: (error: unknown) => {
          this.isExporting.set(false);
          // A one-off action: one toast of the page; the read skips the global toast. A list that
          // changed while it was read is not saved cut: the professor exports again.
          this.toast.error(
            error instanceof IncompleteParticipantsReadError
              ? this.i18n.t('courses.participants.toasts.exportIncomplete')
              : actionErrorMessage(error, this.i18n),
          );
        },
      });
  }

  private saveParticipantsCsv(
    participants: readonly CohortParticipant[],
    columns: readonly ParticipantCsvColumn[],
  ): void {
    const header = Object.fromEntries(
      PARTICIPANT_CSV_COLUMNS.map(column => [
        column,
        this.i18n.t('courses.participants.exportModal.column.' + column),
      ]),
    ) as Record<ParticipantCsvColumn, string>;
    const csv = participantsCsv(
      participants,
      columns,
      {
        header,
        role: role => this.i18n.t(getParticipantRoleBadge(role).label),
        status: status => this.i18n.t(getParticipantStatusBadge(status).label),
      },
      this.i18n.locale(),
    );
    this.exportService.saveBlob(
      new Blob([csv], { type: 'text/csv;charset=utf-8' }),
      this.exportFileName(),
    );
    this.toast.success(this.i18n.t('courses.participants.toasts.exported'));
  }

  openImportModal(): void {
    // A previous attempt must not colour a fresh one.
    this.upload.reset();
    this.isImportModalOpen.set(true);
  }

  /** Enrolls one student through the manual channel of the upload modal. */
  submitManual(email: string): void {
    this.upload
      .enrollManually(this.effectiveCohortId(), email)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(outcome => {
        if (outcome) this.onUploadCompleted(outcome);
      });
  }

  /** Imports a roster file through the CSV channel of the upload modal. */
  submitCsv(file: File): void {
    this.upload
      .importCsv(this.effectiveCohortId(), file)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(outcome => {
        if (outcome) this.onUploadCompleted(outcome);
      });
  }

  /** Closes the import modal, resetting the upload state first. */
  closeImportModal(): void {
    this.upload.reset();
    this.isImportModalOpen.set(false);
  }

  /**
   * The modal stays open and shows the result itself (the CSV summary or the added email), so the
   * page only refreshes the list: a toast on top would repeat it.
   */
  onUploadCompleted(outcome: RosterUploadOutcome): void {
    if (outcome.channel === 'CSV' || outcome.result.addedCount > 0) {
      this.participantsResource.reload();
    }
  }
}
