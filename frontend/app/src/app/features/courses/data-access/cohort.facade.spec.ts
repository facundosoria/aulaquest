import { HttpResourceRef } from '@angular/common/http';
import { signal, WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import { AuthService } from '../../../core/auth/auth.service';
import { PAGE_SIZE } from '../../../core/pagination';
import { Capability, PermissionsService } from '../../../core/services/permissions.service';
import { User } from '../../auth/data-access/auth.models';
import { CohortFacade } from './cohort.facade';
import { CohortStatus, CourseCohortItem, CourseCohortPageResponse } from './course-cohort.models';
import { CoursesService } from './courses.service';

const es = spanishI18n();

class MockCoursesService {
  readonly mockData: WritableSignal<CourseCohortPageResponse | undefined> = signal({
    content: [
      {
        id: 'cohort-1',
        courseBaseName: 'Programación IV',
        status: 'ACTIVE',
        startDate: '2026-03-01',
        endDate: '2026-07-15',
        professorRole: 'PROFESSOR',
        invitationCode: 'INV-123',
      },
    ],
    page: 0,
    size: 10,
    totalElements: 1,
    totalPages: 1,
  });

  readonly mockLoading: WritableSignal<boolean> = signal(false);
  readonly mockError: WritableSignal<unknown> = signal(undefined);
  reloadCalled = false;
  searchSignal?: () => string;

  getMyCohortsResource(
    _statusSignal?: () => CohortStatus | 'ALL' | null | undefined,
    _pageSignal?: () => number,
    _sizeSignal?: () => number,
    searchSignal?: () => string,
  ): HttpResourceRef<CourseCohortPageResponse | undefined> {
    this.searchSignal = searchSignal;
    return {
      value: this.mockData,
      isLoading: this.mockLoading,
      error: this.mockError,
      status: signal(200),
      reload: () => {
        this.reloadCalled = true;
        return true;
      },
    } as unknown as HttpResourceRef<CourseCohortPageResponse | undefined>;
  }
}

class MockAuthService {
  readonly currentUser = signal<User | null>(null);
}

describe('CohortFacade', () => {
  let facade: CohortFacade;
  let serviceMock: MockCoursesService;
  let authMock: MockAuthService;
  let grantedCapabilities: WritableSignal<ReadonlySet<Capability>>;
  /** Grants a capability through a signal, so computed permissions read it again. */
  const grant = (capability: Capability): void =>
    grantedCapabilities.update(granted => new Set([...granted, capability]));

  beforeEach(() => {
    serviceMock = new MockCoursesService();
    authMock = new MockAuthService();
    grantedCapabilities = signal<ReadonlySet<Capability>>(new Set<Capability>());

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        CohortFacade,
        { provide: CoursesService, useValue: serviceMock },
        { provide: AuthService, useValue: authMock },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: Capability): boolean => grantedCapabilities().has(capability),
          },
        },
      ],
    });

    facade = TestBed.inject(CohortFacade);
  });

  it('initializes with default signals', () => {
    expect(facade.selectedTab()).toBe('ACTIVE');
    expect(facade.page()).toBe(0);
    // The course list shows the cohorts as cards, so it starts with the cards page size.
    expect(facade.pageSize()).toBe(PAGE_SIZE.cards);
    expect(facade.cohorts().length).toBe(1);
    expect(facade.totalElements()).toBe(1);
    expect(facade.totalPages()).toBe(1);
    expect(facade.isLoading()).toBe(false);
    expect(facade.error()).toBeUndefined();
    expect(facade.isEmpty()).toBe(false);
  });

  it('applies server search only from three trimmed characters and clears shorter queries', () => {
    for (const query of ['', 'a', 'al', ' al ', ' alg ', 'al', '']) {
      facade.search.set(query);
      expect(serviceMock.searchSignal?.()).toBe(query.trim().length >= 3 ? query.trim() : '');
    }
  });

  describe('Tab Selection & Empty State Descriptions', () => {
    it('updates selectedTab and resets page to 0 on setTab', () => {
      facade.page.set(2);
      facade.setTab('DRAFT');

      expect(facade.selectedTab()).toBe('DRAFT');
      expect(facade.page()).toBe(0);
      expect(es.t(facade.emptyStateDescription())).toBe('No tenés cursos en estado borrador.');
    });

    it('returns appropriate descriptions for ARCHIVED and ALL', () => {
      facade.setTab('ARCHIVED');
      expect(es.t(facade.emptyStateDescription())).toBe('No tenés cursos archivados.');

      facade.setTab('ALL');
      expect(es.t(facade.emptyStateDescription())).toBe(
        'No tenés ningún curso asociado a tu cuenta docente.',
      );
    });

    it('computes isEmpty accurately based on loading, error, and cohort list', () => {
      serviceMock.mockData.set({
        content: [],
        page: 0,
        size: 10,
        totalElements: 0,
        totalPages: 0,
      });

      expect(facade.isEmpty()).toBe(true);

      serviceMock.mockLoading.set(true);
      expect(facade.isEmpty()).toBe(false);

      serviceMock.mockLoading.set(false);
      serviceMock.mockError.set(new Error('Backend offline'));
      expect(facade.isEmpty()).toBe(false);
    });
  });

  describe('Pagination Controls', () => {
    beforeEach(() => {
      serviceMock.mockData.set({
        content: [],
        page: 0,
        size: 10,
        totalElements: 30,
        totalPages: 3,
      });
    });

    it('navigates through pages using nextPage and prevPage', () => {
      expect(facade.page()).toBe(0);

      facade.nextPage();
      expect(facade.page()).toBe(1);

      facade.nextPage();
      expect(facade.page()).toBe(2);

      // Boundary check: cannot exceed totalPages - 1
      facade.nextPage();
      expect(facade.page()).toBe(2);

      facade.prevPage();
      expect(facade.page()).toBe(1);

      facade.prevPage();
      expect(facade.page()).toBe(0);

      // Boundary check: cannot go below 0
      facade.prevPage();
      expect(facade.page()).toBe(0);
    });

    it('sets page within valid bounds via goToPage', () => {
      facade.goToPage(2);
      expect(facade.page()).toBe(2);

      // Out of bounds page ignored
      facade.goToPage(5);
      expect(facade.page()).toBe(2);

      facade.goToPage(-1);
      expect(facade.page()).toBe(2);
    });
  });

  describe('Reload Action', () => {
    it('invokes reload on the reactive cohorts resource', () => {
      expect(serviceMock.reloadCalled).toBe(false);
      facade.reload();
      expect(serviceMock.reloadCalled).toBe(true);
    });

    it('forces reload when setting the same active tab', () => {
      expect(facade.selectedTab()).toBe('ACTIVE');
      serviceMock.reloadCalled = false;
      facade.setTab('ACTIVE');
      expect(serviceMock.reloadCalled).toBe(true);
    });

    it('resets tab, page and pageSize and reloads on reset()', () => {
      facade.setTab('ARCHIVED');
      facade.page.set(3);
      facade.pageSize.set(50);
      serviceMock.reloadCalled = false;

      facade.reset('ACTIVE', 10);

      expect(facade.selectedTab()).toBe('ACTIVE');
      expect(facade.page()).toBe(0);
      expect(facade.pageSize()).toBe(10);
      expect(serviceMock.reloadCalled).toBe(true);
    });
  });

  describe('Permission Logic (canMutate)', () => {
    it('returns true for PROFESSOR role', () => {
      expect(facade.canMutate('PROFESSOR')).toBe(true);
    });

    it('returns true for GESTOR role', () => {
      expect(facade.canMutate('GESTOR')).toBe(true);
    });

    it('returns false for PROFESSOR_READ_ONLY role', () => {
      expect(facade.canMutate('PROFESSOR_READ_ONLY')).toBe(false);
    });

    it('accepts a CourseCohortItem object to verify mutation permissions', () => {
      const cohortWrite: CourseCohortItem = {
        id: 'c-1',
        courseBaseName: 'Base',
        status: 'ACTIVE',
        startDate: '2026-01-01',
        endDate: '2026-06-01',
        professorRole: 'PROFESSOR',
      };
      const cohortReadOnly: CourseCohortItem = {
        ...cohortWrite,
        professorRole: 'PROFESSOR_READ_ONLY',
      };

      expect(facade.canMutate(cohortWrite)).toBe(true);
      expect(facade.canMutate(cohortReadOnly)).toBe(false);
    });
  });

  describe('Roster Management Permission (canManageRoster)', () => {
    it('returns true for a gestor session regardless of cohorts', () => {
      authMock.currentUser.set({
        id: 'u-1',
        email: 'usuario4@example.com',
        firstName: 'Gestor',
        lastName: 'User',
        role: 'gestor' as unknown as 'teacher',
      });

      serviceMock.mockData.set({
        content: [],
        page: 0,
        size: 10,
        totalElements: 0,
        totalPages: 0,
      });

      expect(facade.canManageRoster()).toBe(true);
    });

    it('returns true for a professor with WRITE access on at least one cohort', () => {
      authMock.currentUser.set({
        id: 'u-2',
        email: 'usuario66@example.com',
        firstName: 'Teacher',
        lastName: 'User',
        role: 'teacher',
      });

      serviceMock.mockData.set({
        content: [
          {
            id: 'cohort-write',
            courseBaseName: 'Programación',
            status: 'ACTIVE',
            startDate: '2026-03-01',
            endDate: '2026-07-15',
            professorRole: 'PROFESSOR',
          },
        ],
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1,
      });

      expect(facade.canManageRoster()).toBe(true);
    });

    it('returns false for a professor with only read-only cohorts', () => {
      authMock.currentUser.set({
        id: 'u-3',
        email: 'usuario66@example.com',
        firstName: 'Teacher',
        lastName: 'User',
        role: 'teacher',
      });

      serviceMock.mockData.set({
        content: [
          {
            id: 'cohort-readonly',
            courseBaseName: 'Programación',
            status: 'ACTIVE',
            startDate: '2026-03-01',
            endDate: '2026-07-15',
            professorRole: 'PROFESSOR_READ_ONLY',
          },
        ],
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1,
      });

      expect(facade.canManageRoster()).toBe(false);
    });

    it('returns false when no user is logged in', () => {
      authMock.currentUser.set(null);
      serviceMock.mockData.set({
        content: [],
        page: 0,
        size: 10,
        totalElements: 0,
        totalPages: 0,
      });
      expect(facade.canManageRoster()).toBe(false);
    });
  });

  describe('Course Base Creation Permission (isGestor / canCreateCourseBase)', () => {
    it('returns true when professor has gestor role in AuthService', () => {
      authMock.currentUser.set({
        id: 'u-1',
        email: 'usuario4@example.com',
        firstName: 'Profesor',
        lastName: 'Gestor',
        role: 'gestor' as unknown as 'teacher',
      });

      expect(facade.isGestor()).toBe(true);
      expect(facade.canCreateCourseBase()).toBe(true);
    });

    it('returns true when user has GESTOR professorRole in any assigned cohort', () => {
      authMock.currentUser.set({
        id: 'u-3',
        email: 'usuario66@example.com',
        firstName: 'Teacher',
        lastName: 'User',
        role: 'teacher',
      });

      serviceMock.mockData.set({
        content: [
          {
            id: 'cohort-gestor',
            courseBaseName: 'Arquitectura',
            status: 'ACTIVE',
            startDate: '2026-03-01',
            endDate: '2026-07-15',
            professorRole: 'GESTOR',
          },
        ],
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1,
      });

      expect(facade.isGestor()).toBe(true);
      expect(facade.canCreateCourseBase()).toBe(true);
    });

    it('returns false for ADMIN even if cohort has GESTOR professorRole', () => {
      authMock.currentUser.set({
        id: 'u-admin',
        email: 'usuario2@example.com',
        firstName: 'Admin',
        lastName: 'User',
        role: 'ADMIN' as unknown as 'teacher',
      });

      serviceMock.mockData.set({
        content: [
          {
            id: 'cohort-gestor',
            courseBaseName: 'Arquitectura',
            status: 'ACTIVE',
            startDate: '2026-03-01',
            endDate: '2026-07-15',
            professorRole: 'GESTOR',
          },
        ],
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1,
      });

      expect(facade.isAdmin()).toBe(true);
      expect(facade.isGestor()).toBe(false);
      expect(facade.canCreateCourseBase()).toBe(false);
      expect(facade.canMutate('GESTOR')).toBe(false);
      expect(facade.canManageRoster()).toBe(false);
    });

    it('allows ADMIN cohort creation and roster actions only with the matching capabilities', () => {
      authMock.currentUser.set({
        id: 'u-admin',
        email: 'usuario2@example.com',
        firstName: 'Admin',
        lastName: 'User',
        role: 'ADMIN' as unknown as 'teacher',
      });
      expect(facade.canManageRoster()).toBe(false);
      expect(facade.canCreateCourseBase()).toBe(false);

      grant('createSubject');
      expect(facade.canCreateCourseBase()).toBe(true);
      grant('manageAnyCohortParticipants');
      expect(facade.canManageRoster()).toBe(true);
    });

    it('returns false when user is a teacher without GESTOR assignment', () => {
      authMock.currentUser.set({
        id: 'u-4',
        email: 'usuario66@example.com',
        firstName: 'Teacher',
        lastName: 'User',
        role: 'teacher',
      });

      serviceMock.mockData.set({
        content: [
          {
            id: 'cohort-write',
            courseBaseName: 'Programación',
            status: 'ACTIVE',
            startDate: '2026-03-01',
            endDate: '2026-07-15',
            professorRole: 'PROFESSOR',
          },
        ],
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1,
      });

      expect(facade.isGestor()).toBe(false);
      expect(facade.canCreateCourseBase()).toBe(false);
    });
  });
});
