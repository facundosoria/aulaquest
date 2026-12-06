import { Component, input } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { Role } from '../../../../core/models/auth.model';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import {
  CourseCohortItem,
  CourseCohortPageResponse,
} from '../../../courses/data-access/course-cohort.models';
import { fakeHttpResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import {
  DashboardService,
  PROFESSOR_COURSES_SIZE,
  RECENT_COURSES_SIZE,
} from '../../data-access/dashboard.service';
import { ProfessorHomeComponent } from '../../ui/professor-home/professor-home.component';
import { StudentHomeComponent } from '../../ui/student-home/student-home.component';
import { DashboardPageComponent } from './dashboard-page.component';

@Component({ selector: 'app-student-home', template: 'Resumen del alumno' })
class StudentHomeStub {
  readonly cohorts = input.required<readonly CourseCohortItem[]>();
}

@Component({ selector: 'app-professor-home', template: 'Resumen del profesor' })
class ProfessorHomeStub {
  readonly cohorts = input.required<readonly CourseCohortItem[]>();
  readonly totalCourses = input.required<number>();
}

const PAGE: CourseCohortPageResponse = {
  content: [
    {
      id: 'course-1',
      courseBaseName: 'Programación IV',
      status: 'ACTIVE',
      startDate: '2026-03-02',
      endDate: '2026-07-31',
      professorRole: 'PROFESSOR',
    },
  ],
  page: 0,
  size: 10,
  totalElements: 1,
  totalPages: 1,
};

describe('DashboardPageComponent', () => {
  let fixture: ComponentFixture<DashboardPageComponent>;
  let enabled: () => boolean;
  let pageSize: () => number;
  // Throws on value() while in error, like the real httpResource.
  const cohorts = fakeHttpResource<CourseCohortPageResponse | undefined>(PAGE);
  const value = cohorts.value;
  const isLoading = cohorts.isLoading;
  const error = cohorts.error;

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function create(roles: Role[]): void {
    TestBed.configureTestingModule({
      imports: [DashboardPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: TokenStoreService, useValue: { roles: (): Role[] => roles } },
        {
          provide: AuthService,
          useValue: {
            currentUser: (): { firstName: string; lastName: string } => ({
              firstName: 'Ada',
              lastName: 'Lovelace',
            }),
          },
        },
        {
          provide: DashboardService,
          useValue: {
            activeCohorts: (isEnabled: () => boolean, size: () => number): unknown => {
              enabled = isEnabled;
              pageSize = size;
              return cohorts;
            },
          },
        },
      ],
    });
    TestBed.overrideComponent(DashboardPageComponent, {
      remove: { imports: [StudentHomeComponent, ProfessorHomeComponent] },
      add: { imports: [StudentHomeStub, ProfessorHomeStub] },
    });
    fixture = TestBed.createComponent(DashboardPageComponent);
    fixture.detectChanges();
  }

  beforeEach(() => {
    value.set(PAGE);
    isLoading.set(false);
    error.set(undefined);
  });

  it('shows the student summary only for a student', () => {
    create(['STUDENT']);
    expect(enabled()).toBe(true);
    expect(element().querySelector('app-student-home')).not.toBeNull();
    expect(element().querySelector('app-professor-home')).toBeNull();
  });

  it('shows the professor summary only for a professor', () => {
    create(['PROFESSOR']);
    expect(enabled()).toBe(true);
    expect(element().querySelector('app-professor-home')).not.toBeNull();
    expect(element().querySelector('app-student-home')).toBeNull();
  });

  it('asks a professor for more courses than a student, as the professor home reads them all', () => {
    create(['PROFESSOR']);
    expect(pageSize()).toBe(PROFESSOR_COURSES_SIZE);

    TestBed.resetTestingModule();
    create(['STUDENT']);
    expect(pageSize()).toBe(RECENT_COURSES_SIZE);
  });

  it('does not load cohorts for an admin or gestor', () => {
    create(['GESTOR']);
    expect(enabled()).toBe(false);
    expect(element().querySelector('app-student-home')).toBeNull();
    expect(element().querySelector('app-professor-home')).toBeNull();
  });

  it('shows a skeleton and then a local error state', () => {
    create(['STUDENT']);
    isLoading.set(true);
    fixture.detectChanges();
    expect(element().querySelector('generic-skeleton')).not.toBeNull();
    isLoading.set(false);
    error.set(new Error('boom'));
    fixture.detectChanges();
    const state = element().querySelector('app-error-state');
    expect(state?.querySelector('[role="alert"]')).not.toBeNull();
    expect(element().querySelector('app-student-home')).toBeNull();

    state?.querySelector<HTMLButtonElement>('button')?.click();
    expect(cohorts.reload).toHaveBeenCalledTimes(1);
  });
});
