import { computed, inject, Injectable, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { PAGE_SIZE, persistedPageSize, readPersistedPageSize } from '../../../core/pagination';
import { PermissionsService } from '../../../core/services/permissions.service';
import { TokenStoreService } from '../../../core/services/token-store.service';
import {
  CloneCourseCohortRequest,
  CohortProfessorRole,
  CohortRole,
  CohortStatus,
  CourseCohortItem,
  CourseCohortPageResponse,
  CourseCohortResponse,
} from './course-cohort.models';
import { CoursesService } from './courses.service';

/**
 * Facade coordinating course cohort state, pagination, filtering,
 * asynchronous loading states, and professor role-based permissions.
 */
@Injectable({ providedIn: 'root' })
export class CohortFacade {
  private readonly coursesService = inject(CoursesService);
  private readonly authService = inject(AuthService);
  private readonly permissions = inject(PermissionsService);
  private readonly tokenStore = inject(TokenStoreService);

  /** Active lifecycle status filter tab. */
  readonly selectedTab = signal<CohortStatus | 'ALL'>('ACTIVE');

  /** Free-text search resolved by the server before pagination. */
  readonly search = signal('');

  /** Short queries leave the listing unfiltered and do not trigger a search request. */
  private readonly appliedSearch = computed(() => {
    const query = this.search().trim();
    return query.length >= 3 ? query : '';
  });

  /** Zero-based pagination page index. */
  readonly page = signal<number>(0);

  /** Maximum number of cohort items per page. */
  readonly pageSize = persistedPageSize(PAGE_SIZE.cards);

  /**
   * Reactive HTTP resource querying cohorts for the authenticated professor.
   * The course list shows the load error itself, so the request skips the global toast.
   */
  readonly cohortsResource = this.coursesService.getMyCohortsResource(
    () => this.selectedTab(),
    () => this.page(),
    () => this.pageSize(),
    () => this.appliedSearch(),
    { quiet: true },
  );

  /** Overrides for invitation codes updated in the active session (e.g. regenerated). */
  private readonly codeOverrides = signal<Record<string, string>>({});

  /** List of cohort items for the current page and filter. */
  readonly cohorts = computed<CourseCohortItem[]>(() => {
    const data: CourseCohortPageResponse | undefined = this.cohortsResource.value();
    const list = data?.content ?? [];
    const overrides = this.codeOverrides();
    if (Object.keys(overrides).length === 0) {
      return list;
    }
    return list.map(item =>
      overrides[item.id] ? { ...item, invitationCode: overrides[item.id] } : item,
    );
  });

  /** Updates an invitation code locally so navigation back to Home is instantly in sync. */
  updateInvitationCode(cohortId: string, newCode: string): void {
    this.codeOverrides.update(prev => ({ ...prev, [cohortId]: newCode }));
  }

  /** Total number of elements across all pages for the current filter. */
  readonly totalElements = computed<number>(() => {
    return this.cohortsResource.value()?.totalElements ?? 0;
  });

  /** Total number of pages available. */
  readonly totalPages = computed<number>(() => {
    return this.cohortsResource.value()?.totalPages ?? 0;
  });

  /** Whether the cohort query is currently loading. */
  readonly isLoading = computed<boolean>(() => {
    return this.cohortsResource.isLoading();
  });

  /** Nothing to show yet: a background read keeps the cohorts on screen instead. */
  readonly isFirstLoad = computed<boolean>(
    () => this.cohortsResource.isLoading() && !this.cohortsResource.hasValue(),
  );

  /** Error state if the cohort request fails. */
  readonly error = computed<unknown>(() => {
    return this.cohortsResource.error();
  });

  /** Whether there are no cohorts returned and the query is not in a loading or error state. */
  readonly isEmpty = computed<boolean>(() => {
    return !this.isLoading() && !this.error() && this.cohorts().length === 0;
  });

  /** i18n key of the context-aware empty state message matching the active tab. */
  readonly emptyStateDescription = computed<string>(() => {
    switch (this.selectedTab()) {
      case 'ACTIVE':
        return 'courses.list.empty.ACTIVE';
      case 'DRAFT':
        return 'courses.list.empty.DRAFT';
      case 'ARCHIVED':
        return 'courses.list.empty.ARCHIVED';
      default:
        return 'courses.list.empty.ALL';
    }
  });

  /**
   * Whether the authenticated user is an administrator. Individual actions still use capabilities.
   */
  readonly isAdmin = computed<boolean>(() => {
    return (
      this.tokenStore.isAdmin() ||
      (this.authService.currentUser()?.role ?? '').toUpperCase() === 'ADMIN'
    );
  });

  /**
   * Whether the authenticated professor has manager privileges.
   * Evaluated via the authenticated user role claim ('gestor') or a cohort-level
   * manager assignment on any of the currently loaded cohorts.
   */
  readonly isGestor = computed<boolean>(() => {
    if (this.isAdmin()) {
      return false;
    }
    const user = this.authService.currentUser();
    if (!user) {
      return false;
    }
    const role = (user.role as string | undefined)?.toLowerCase();
    if (role === 'gestor') {
      return true;
    }
    return this.cohorts().some(cohort => cohort.professorRole === CohortRole.Manager);
  });

  /**
   * Whether the authenticated professor is allowed to manage the CSV roster
   * import. Business rule: the operation is restricted to a professor with
   * mutation access on at least one associated cohort, or to a manager.
   */
  readonly canManageRoster = computed<boolean>(() => {
    if (this.isAdmin()) {
      return this.permissions.can('manageAnyCohortParticipants');
    }
    if (this.isGestor()) {
      return true;
    }
    return this.cohorts().some(cohort => this.canMutate(cohort));
  });

  /**
   * Switches the active lifecycle filter tab and resets page index to 0.
   * If the tab is already active, forces a reload so stale cached data is refreshed.
   */
  setTab(tab: CohortStatus | 'ALL'): void {
    const isSameTab = this.selectedTab() === tab;
    this.selectedTab.set(tab);
    this.page.set(0);
    if (isSameTab) {
      this.reload();
    }
  }

  /**
   * Resets active lifecycle tab, page index and page size,
   * then reloads the underlying reactive HTTP resource to guarantee fresh data.
   */
  reset(tab: CohortStatus | 'ALL' = 'ACTIVE', pageSize = 10): void {
    this.selectedTab.set(tab);
    this.page.set(0);
    this.pageSize.set(readPersistedPageSize(pageSize));
    this.reload();
  }

  /**
   * Navigates to the next page if not on the last page.
   */
  nextPage(): void {
    if (this.page() < this.totalPages() - 1) {
      this.page.update(p => p + 1);
    }
  }

  /**
   * Navigates to the previous page if not on the first page.
   */
  prevPage(): void {
    if (this.page() > 0) {
      this.page.update(p => p - 1);
    }
  }

  /**
   * Sets an explicit page index within bounds.
   */
  goToPage(pageIndex: number): void {
    if (pageIndex >= 0 && (this.totalPages() === 0 || pageIndex < this.totalPages())) {
      this.page.set(pageIndex);
    }
  }

  /**
   * Reloads the underlying reactive HTTP resource.
   */
  reload(): void {
    this.cohortsResource.reload();
  }

  /**
   * Clones an existing Course Cohort and reloads the cohort list.
   */
  cloneCohort(
    originCohortId: string,
    payload: CloneCourseCohortRequest,
  ): Observable<CourseCohortResponse> {
    return this.coursesService
      .cloneCourseCohort(originCohortId, payload)
      .pipe(tap(() => this.reload()));
  }

  /**
   * Evaluates whether the cohort assignment grants the list-level mutation shortcut.
   * ADMIN actions are checked by their operation-specific capability instead.
   */
  canMutate(roleOrCohort: CohortProfessorRole | CourseCohortItem): boolean {
    if (this.isAdmin()) {
      return false;
    }
    const role: CohortProfessorRole =
      typeof roleOrCohort === 'string' ? roleOrCohort : roleOrCohort.professorRole;
    return role === CohortRole.Manager || role === CohortRole.Professor;
  }

  /**
   * Evaluates if the authenticated professor is authorized to create a Course Base.
   * Course Base creation is permission based for ADMIN; assigned managers retain the role rule.
   */
  canCreateCourseBase(): boolean {
    if (this.isAdmin()) {
      return this.permissions.can('createSubject');
    }
    return this.isGestor();
  }
}
