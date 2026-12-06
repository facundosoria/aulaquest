import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, Router } from '@angular/router';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { PermissionsService } from '../../../../core/services/permissions.service';
import { CohortDates } from '../../data-access/cohort-dashboard-filters';
import { CohortDashboardStudentService } from '../../data-access/cohort-dashboard-student.service';
import { CohortRosterService } from '../../data-access/cohort-roster.service';
import { createCohortDashboardFilters } from './cohort-dashboard-filters.state';

describe('createCohortDashboardFilters', () => {
  const routerMock = {
    navigate: vi.fn().mockResolvedValue(true),
    url: '/courses/cohort-1/dashboard',
    events: of(),
  };

  const activatedRouteMock = {
    queryParamMap: of(
      convertToParamMap({ from: '2026-03-01', to: '2026-07-01', student: 'u-123' }),
    ),
    snapshot: {
      queryParamMap: convertToParamMap({ from: '2026-03-01', to: '2026-07-01', student: 'u-123' }),
    },
  };

  const permissionsMock = {
    hasRole: vi.fn().mockReturnValue(true),
  };

  const rosterMock = {
    students: vi.fn().mockReturnValue(of([])),
  };

  const studentServiceMock = {
    xpTimelineResource: vi.fn().mockReturnValue({
      hasValue: () => false,
      value: () => undefined,
      isLoading: () => false,
      error: () => undefined,
      reload: vi.fn(),
    }),
    attendanceHistoryResource: vi.fn().mockReturnValue({
      hasValue: () => false,
      value: () => undefined,
      isLoading: () => false,
      error: () => undefined,
      reload: vi.fn(),
    }),
    attendanceSettingsResource: vi.fn().mockReturnValue({
      hasValue: () => false,
      value: () => undefined,
      isLoading: () => false,
      error: () => undefined,
      reload: vi.fn(),
    }),
  };

  beforeEach(() => {
    vi.clearAllMocks();
    TestBed.configureTestingModule({
      providers: [
        { provide: Router, useValue: routerMock },
        { provide: ActivatedRoute, useValue: activatedRouteMock },
        { provide: PermissionsService, useValue: permissionsMock },
        { provide: CohortRosterService, useValue: rosterMock },
        { provide: CohortDashboardStudentService, useValue: studentServiceMock },
      ],
    });
  });

  it('initializes filter state and provides query-derived values', () => {
    TestBed.runInInjectionContext(() => {
      const cohortId = signal<string | undefined>('cohort-1');
      const state = createCohortDashboardFilters(cohortId);

      expect(state).toBeDefined();
      expect(state.period().from).toBe('2026-03-01');
      expect(state.period().to).toBe('2026-07-01');
      expect(typeof state.change).toBe('function');
    });
  });

  it('upcomingStart_cohortStartingAfterToday_isItsFirstDay', () => {
    TestBed.runInInjectionContext(() => {
      // GIVEN
      const dates = signal<CohortDates | null>({ startDate: '2999-03-01', endDate: '2999-07-01' });

      // WHEN
      const state = createCohortDashboardFilters(signal('cohort-1'), dates);

      // THEN
      expect(state.upcomingStart()).toBe('2999-03-01');
    });
  });

  it('upcomingStart_cohortStartedOrWithoutDates_isNull', () => {
    TestBed.runInInjectionContext(() => {
      // GIVEN
      const dates = signal<CohortDates | null>(null);
      const state = createCohortDashboardFilters(signal('cohort-1'), dates);
      expect(state.upcomingStart()).toBeNull();

      // WHEN
      dates.set({ startDate: '2000-03-01', endDate: null });

      // THEN
      expect(state.upcomingStart()).toBeNull();
    });
  });

  it('emits router navigation when filters are changed with valid values', () => {
    TestBed.runInInjectionContext(() => {
      const cohortId = signal<string | undefined>('cohort-1');
      const state = createCohortDashboardFilters(cohortId);

      state.change({
        studentId: 'student-new',
        from: '2026-04-01',
        to: '2026-06-01',
      });
      expect(routerMock.navigate).toHaveBeenCalledWith([], {
        relativeTo: activatedRouteMock,
        queryParams: { from: '2026-04-01', to: '2026-06-01', student: 'student-new' },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      });
    });
  });

  it('drops student filter when empty string or null is given', () => {
    TestBed.runInInjectionContext(() => {
      const cohortId = signal<string | undefined>('cohort-1');
      const state = createCohortDashboardFilters(cohortId);

      state.change({
        studentId: '',
        from: '2026-04-01',
        to: '2026-06-01',
      });
      expect(routerMock.navigate).toHaveBeenCalledWith([], {
        relativeTo: activatedRouteMock,
        queryParams: { from: '2026-04-01', to: '2026-06-01', student: null },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      });
    });
  });

  it('resets invalid periods without navigating with corrupt dates', () => {
    TestBed.runInInjectionContext(() => {
      const cohortId = signal<string | undefined>('cohort-1');
      const state = createCohortDashboardFilters(cohortId);

      state.change({
        studentId: '',
        from: '2026-10-10',
        to: '2026-01-01', // Inverted
      });
      expect(routerMock.navigate).not.toHaveBeenCalledWith([], {
        queryParams: { from: '2026-10-10', to: '2026-01-01', student: null },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      });
    });
  });
});
