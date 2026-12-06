import { HttpResourceRef } from '@angular/common/http';
import { signal, WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { CohortRosterPageResponse, RosterStudent } from './roster.models';
import { RosterFacade } from './roster.facade';
import { CoursesService } from './courses.service';

class MockCoursesService {
  readonly mockData: WritableSignal<CohortRosterPageResponse | undefined> = signal({
    content: [
      {
        studentNumber: '11999',
        institutionalEmail: 'usuario74@example.com',
        originChannel: 'CSV_PROFESOR',
        status: 'APPROVED',
      },
      {
        studentNumber: '11998',
        institutionalEmail: 'usuario75@example.com',
        originChannel: 'CSV_PROFESOR',
        status: 'APPROVED',
      },
    ],
    page: 0,
    size: 10,
    totalElements: 2,
    totalPages: 1,
  });

  readonly mockLoading: WritableSignal<boolean> = signal(false);
  readonly mockError: WritableSignal<unknown> = signal(undefined);
  reloadCalled = false;
  lastRequest:
    { cohortId: string | null | undefined; search: string; page: number; size: number } | undefined;

  getCohortRosterResource(
    cohortId?: () => string | null | undefined,
    search?: () => string,
    page?: () => number,
    size?: () => number,
  ): HttpResourceRef<CohortRosterPageResponse | undefined> {
    this.lastRequest = {
      cohortId: cohortId?.() ?? null,
      search: search?.() ?? '',
      page: page?.() ?? 0,
      size: size?.() ?? 0,
    };
    return {
      value: this.mockData,
      isLoading: this.mockLoading,
      error: this.mockError,
      status: signal(200),
      reload: () => {
        this.reloadCalled = true;
        return true;
      },
    } as unknown as HttpResourceRef<CohortRosterPageResponse | undefined>;
  }
}

describe('RosterFacade', () => {
  let facade: RosterFacade;
  let serviceMock: MockCoursesService;

  const roster: RosterStudent[] = [
    {
      institutionalEmail: 'usuario74@example.com',
      studentNumber: '11999',
      originChannel: 'CSV_PROFESOR',
      status: 'APPROVED',
    },
    {
      institutionalEmail: 'usuario75@example.com',
      studentNumber: '11998',
      originChannel: 'CSV_PROFESOR',
      status: 'APPROVED',
    },
    {
      institutionalEmail: 'usuario76@example.com',
      studentNumber: '11997',
      originChannel: 'MANUAL_PROFESOR',
      status: 'APPROVED',
    },
  ];

  beforeEach(() => {
    serviceMock = new MockCoursesService();

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        RosterFacade,
        { provide: CoursesService, useValue: serviceMock },
      ],
    });

    facade = TestBed.inject(RosterFacade);
  });

  it('initializes with default signals', () => {
    expect(facade.cohortId()).toBe('');
    expect(facade.searchTerm()).toBe('');
    expect(facade.page()).toBe(0);
    expect(facade.pageSize()).toBe(10);
    expect(facade.students().length).toBe(2);
    expect(facade.totalElements()).toBe(2);
    expect(facade.totalPages()).toBe(1);
    expect(facade.isLoading()).toBe(false);
    expect(facade.error()).toBeUndefined();
    expect(facade.isEmpty()).toBe(false);
    expect(facade.hasActiveSearch()).toBe(false);
  });

  it('wires the default pagination and blank search into the roster resource', () => {
    expect(serviceMock.lastRequest).toEqual({
      cohortId: null,
      search: '',
      page: 0,
      size: 10,
    });
  });

  describe('Cohort Context', () => {
    it('binds the cohort id and resets the page when the cohort changes', () => {
      facade.page.set(3);
      facade.setCohortId('cohort-101');
      expect(facade.cohortId()).toBe('cohort-101');
      expect(facade.page()).toBe(0);

      facade.page.set(1);
      facade.setCohortId('cohort-101');
      expect(facade.cohortId()).toBe('cohort-101');
      expect(facade.page()).toBe(1);
    });
  });

  describe('Search Term', () => {
    it('updates the term and resets pagination on setSearch', () => {
      facade.page.set(2);
      facade.setSearch('1199');

      expect(facade.searchTerm()).toBe('1199');
      expect(facade.page()).toBe(0);
      expect(facade.hasActiveSearch()).toBe(true);
    });

    it('ignores identical terms without resetting the page', () => {
      facade.setSearch('pedro');
      facade.page.set(1);
      facade.setSearch('pedro');

      expect(facade.page()).toBe(1);
    });

    it('clears the active search flag for blank terms', () => {
      facade.setSearch('   ');
      expect(facade.hasActiveSearch()).toBe(false);
    });
  });

  describe('Pagination Controls', () => {
    beforeEach(() => {
      serviceMock.mockData.set({
        content: roster,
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

      facade.nextPage();
      expect(facade.page()).toBe(2);

      facade.prevPage();
      expect(facade.page()).toBe(1);

      facade.prevPage();
      expect(facade.page()).toBe(0);

      facade.prevPage();
      expect(facade.page()).toBe(0);
    });

    it('sets page within valid bounds via goToPage', () => {
      facade.goToPage(2);
      expect(facade.page()).toBe(2);

      facade.goToPage(5);
      expect(facade.page()).toBe(2);

      facade.goToPage(-1);
      expect(facade.page()).toBe(2);
    });
  });

  describe('Empty & Error States', () => {
    it('computes isEmpty accurately based on loading, error, and student list', () => {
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

  describe('Reload Action', () => {
    it('invokes reload on the reactive roster resource', () => {
      expect(serviceMock.reloadCalled).toBe(false);
      facade.reload();
      expect(serviceMock.reloadCalled).toBe(true);
    });
  });
});
