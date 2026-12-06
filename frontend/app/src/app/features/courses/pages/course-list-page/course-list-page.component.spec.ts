import { vi } from 'vitest';
import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { ResourceRef, signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';
import { Observable, Subject, of, throwError } from 'rxjs';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../core/models/problem-details.model';
import { AuthService } from '../../../../core/auth/auth.service';
import { ExternalGroupsService } from '../../../notifications/data-access/services/external-groups.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { nameConflict } from '../../data-access/http-error.testing';
import { User } from '../../../auth/data-access/auth.models';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import {
  CourseBaseResponse,
  CreateCourseBaseRequest,
  InstitutionResponse,
} from '../../data-access/course-base.models';
import {
  CohortStatus,
  CloneCourseCohortResult,
  CourseCohortItem,
  CourseCohortPageResponse,
  CourseCohortResponse,
  CreateCourseCohortRequest,
} from '../../data-access/course-cohort.models';
import { CourseCohortDetail } from '../../data-access/cohort-detail.models';
import { CohortTeachingStaff } from '../../data-access/cohort-tutors.util';
import { CoursesService } from '../../data-access/courses.service';
import {
  AnswerSubmission,
  EvaluationFormResponse,
  PendingSurvey,
} from '../../data-access/survey.models';
import { SurveysService } from '../../data-access/surveys.service';
import { RoadmapDataPort } from '../../../roadmap/data-access/roadmap/roadmap-data.port';
import type { Roadmap } from '../../../roadmap/data-access/roadmap/roadmap.models';
import { CourseRoadmapsService } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.service';
import { TheoryBankService } from '../../../challenges/theoretical-challenges/data-access/theory-bank.service';
import { ItemCategoryService } from '../../../challenges/theoretical-challenges/data-access/item-category.service';
import { CourseImportApi } from '../../data-access/course-import/course-import.api';
import { CourseImportOrchestrator } from '../../data-access/course-import/course-import.orchestrator';
import type { CourseImportSubmission } from '../../data-access/course-import/course-import-submission';
import { CourseListPageComponent } from './course-list-page.component';

const es = spanishI18n();

class AccountingServiceStub {
  readonly userAccounting = {
    hasValue: (): boolean => true,
    value: signal({
      userId: 'user-student-1',
      name: 'Ana A.',
      level: 2,
      courses: [
        {
          courseId: 'cohort-201',
          courseName: 'Legislación',
          coins: 100,
          lives: 5,
          maxLives: 5,
        },
      ],
    }),
    isLoading: signal(false),
    error: signal(undefined),
    reload: (): boolean => true,
  };
}

class AuthServiceStub {
  readonly currentUser = signal<User | null>({
    id: 'user-gestor-1',
    email: 'usuario4@example.com',
    firstName: 'Prof',
    lastName: 'Gestor',
    role: 'gestor' as unknown as 'teacher',
  });
  readonly isAuthenticated = signal(true);
}

class CoursesServiceStub {
  institutionResponse: Observable<InstitutionResponse> = of({
    id: 'institution-1',
    name: 'Universidad Tecnológica Nacional',
  });

  createResponse: Observable<CourseBaseResponse> = of({
    id: 'course-1',
    institutionId: 'institution-1',
    name: 'Programación IV',
    createdAt: '2026-09-21T00:00:00Z',
  });

  courseBasesResponse: Observable<CourseBaseResponse[]> = of([
    {
      id: 'course-1',
      institutionId: 'institution-1',
      name: 'Programación IV',
      createdAt: '2026-09-21T00:00:00Z',
    },
  ]);
  professorsResponse: Observable<{ id: string; name: string; email?: string; role?: string }[]> =
    of([
      {
        id: '2db91e4f-a408-4b4f-85ec-a68804984cad',
        name: 'Prof. Casamayor',
        email: 'usuario91@example.com',
      },
      {
        id: '3fa85f64-5717-4562-b3fc-2c963f66afa6',
        name: 'Prof. Almada',
        email: 'usuario92@example.com',
      },
    ]);

  createCohortResponse: Observable<CourseCohortResponse> = of({
    id: 'cohort-created-1',
    courseBaseId: 'course-1',
    status: 'ACTIVE',
    startDate: '2026-04-01',
    endDate: '2026-07-31',
    invitationCode: 'INV-1234',
  });

  cloneCohortResponse: Observable<CloneCourseCohortResult> = of({
    id: 'cohort-cloned-1',
    courseBaseId: 'course-1',
    status: 'DRAFT',
    startDate: '2026-08-01',
    endDate: '2026-12-01',
    cohort: {
      id: 'cohort-cloned-1',
      courseBaseId: 'course-1',
      status: 'DRAFT',
      startDate: '2026-08-01',
      endDate: '2026-12-01',
    },
    sectionIdMap: {},
    materialIdMap: {},
  });
  cloneCourseCohort = vi.fn<
    (originCohortId: string, payload: unknown) => Observable<CloneCourseCohortResult>
  >(() => this.cloneCohortResponse);
  cloneOriginsResponse: Observable<CourseCohortItem[]> = of([
    {
      id: 'cohort-active-origin',
      courseBaseName: 'Curso activo',
      status: 'ACTIVE',
      startDate: '2026-03-01',
      endDate: '2026-07-31',
      professorRole: 'PROFESSOR',
    },
    {
      id: 'cohort-archived-origin',
      courseBaseName: 'Curso archivado',
      status: 'ARCHIVED',
      startDate: '2025-03-01',
      endDate: '2025-07-31',
      professorRole: 'PROFESSOR',
    },
    {
      id: 'cohort-draft-origin',
      courseBaseName: 'Curso borrador',
      status: 'DRAFT',
      startDate: '2026-08-01',
      endDate: '2026-12-01',
      professorRole: 'PROFESSOR',
    },
  ]);
  getAllMyCohorts = vi.fn((_options?: { quiet?: boolean }) => this.cloneOriginsResponse);

  readonly mockCohortsSignal = signal<CourseCohortPageResponse | undefined>({
    content: [
      {
        id: 'cohort-101',
        courseBaseName: 'Programación IV',
        status: 'ACTIVE',
        startDate: '2026-03-01',
        endDate: '2026-07-15',
        professorRole: 'PROFESSOR',
        invitationCode: 'PROG-4-2026',
      },
      {
        id: 'cohort-102',
        courseBaseName: 'Bases de Datos',
        status: 'DRAFT',
        startDate: '2026-08-01',
        endDate: '2026-12-15',
        professorRole: 'PROFESSOR_READ_ONLY',
      },
    ],
    page: 0,
    size: 10,
    totalElements: 2,
    totalPages: 1,
  });

  readonly isLoadingSignal = signal(false);
  readonly errorSignal = signal<unknown>(undefined);

  getInstitutionByName(_name: string): Observable<InstitutionResponse> {
    return this.institutionResponse;
  }

  getCourseBasesByInstitution(_institutionId: string): Observable<CourseBaseResponse[]> {
    return this.courseBasesResponse;
  }

  createCourseBase(_payload: CreateCourseBaseRequest): Observable<CourseBaseResponse> {
    return this.createResponse;
  }

  createCourseCohort(_payload: CreateCourseCohortRequest): Observable<CourseCohortResponse> {
    return this.createCohortResponse;
  }

  getProfessors(_options?: {
    quiet?: boolean;
  }): Observable<{ id: string; name: string; email?: string; role?: string }[]> {
    return this.professorsResponse;
  }

  getAssignableProfessors(): Observable<
    { id: string; name: string; email?: string; role?: string }[]
  > {
    return this.professorsResponse;
  }

  deactivateCourseCohort(_id: string): Observable<void> {
    return of(undefined);
  }

  getCohortById(id: string): Observable<CourseCohortDetail> {
    return of({
      id,
      courseBaseId: 'course-1',
      courseBaseName: 'Programación IV',
      status: 'ACTIVE',
      startDate: '2026-03-01',
      endDate: '2026-07-15',
    });
  }

  readonly staffSignal = signal<ReadonlyMap<string, CohortTeachingStaff> | undefined>(undefined);
  staffIds: () => readonly string[] = () => [];

  getCohortsTeachingStaffResource(
    cohortIds: () => readonly string[],
  ): ResourceRef<ReadonlyMap<string, CohortTeachingStaff> | undefined> {
    this.staffIds = cohortIds;
    return { value: this.staffSignal } as unknown as ResourceRef<
      ReadonlyMap<string, CohortTeachingStaff> | undefined
    >;
  }

  getMyCohortsResource(
    _statusSignal?: () => CohortStatus | 'ALL' | null | undefined,
    _pageSignal?: () => number,
    _sizeSignal?: () => number,
  ): HttpResourceRef<CourseCohortPageResponse | undefined> {
    return {
      value: this.mockCohortsSignal,
      hasValue: () => this.mockCohortsSignal() !== undefined,
      isLoading: this.isLoadingSignal,
      error: this.errorSignal,
      status: signal(200),
      reload: (): boolean => true,
    } as unknown as HttpResourceRef<CourseCohortPageResponse | undefined>;
  }
}

describe('CourseListPageComponent', () => {
  let component: CourseListPageComponent;
  let fixture: ComponentFixture<CourseListPageComponent>;
  let compiled: HTMLElement;
  let coursesService: CoursesServiceStub;
  let authService: AuthServiceStub;
  let accountingService: AccountingServiceStub;
  let questionBank: {
    fetchAll: ReturnType<typeof vi.fn>;
    getItem: ReturnType<typeof vi.fn>;
    createItem: ReturnType<typeof vi.fn>;
  };
  let questionCategories: {
    listForCourse: ReturnType<typeof vi.fn>;
    createForCourse: ReturnType<typeof vi.fn>;
  };
  let router: Router;
  let permissions: { can: ReturnType<typeof vi.fn> };
  let roadmap: {
    getRoadmap: ReturnType<typeof vi.fn>;
    syncSections: ReturnType<typeof vi.fn>;
    addActivity: ReturnType<typeof vi.fn>;
    addConnection: ReturnType<typeof vi.fn>;
  };
  /** Whether the signed-in person holds the subjects permission, read like the real snapshot. */
  let subjectsPermission: WritableSignal<boolean>;

  const toastMessages = (): string[] =>
    TestBed.inject(ToastService)
      .toasts()
      .map(toast => toast.message);

  beforeEach(async () => {
    coursesService = new CoursesServiceStub();
    authService = new AuthServiceStub();
    accountingService = new AccountingServiceStub();
    questionBank = {
      fetchAll: vi.fn(() => of([])),
      getItem: vi.fn(),
      createItem: vi.fn(),
    };
    questionCategories = {
      listForCourse: vi.fn(() => of([])),
      createForCourse: vi.fn(),
    };
    permissions = { can: vi.fn(() => false) };
    const emptyRoadmap = {
      courseCohortId: 'cohort-origin-1',
      name: 'Origin',
      sections: [],
      connections: [],
    };
    roadmap = {
      getRoadmap: vi.fn(() => of(emptyRoadmap)),
      syncSections: vi.fn(() => of(emptyRoadmap)),
      addActivity: vi.fn(),
      addConnection: vi.fn(),
    };
    subjectsPermission = signal(true);
    permissions = {
      can: vi.fn(
        (capability: string) =>
          capability === 'createCourseCohort' ||
          (capability === 'createSubject' && subjectsPermission()),
      ),
    };
    await TestBed.configureTestingModule({
      imports: [CourseListPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CoursesService, useValue: coursesService },
        { provide: RoadmapDataPort, useValue: roadmap },
        { provide: CourseRoadmapsService, useValue: { create: vi.fn(() => of({})) } },
        { provide: TheoryBankService, useValue: questionBank },
        { provide: ItemCategoryService, useValue: questionCategories },
        { provide: AuthService, useValue: authService },
        { provide: PermissionsService, useValue: permissions },
        { provide: AccountingService, useValue: accountingService },
        { provide: ExternalGroupsService, useValue: quietGroups() },
        { provide: CourseImportApi, useValue: { get: vi.fn(() => new Subject()) } },
        {
          provide: CourseImportOrchestrator,
          useValue: { start: vi.fn(() => new Subject()), resume: vi.fn(() => new Subject()) },
        },
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    fixture = TestBed.createComponent(CourseListPageComponent);
    fixture.detectChanges();
    component = fixture.componentInstance;
    compiled = fixture.nativeElement as HTMLElement;
  });

  describe('Modal & Course Base Creation (Existing functionality)', () => {
    it('loads the fixed institution before opening the modal', () => {
      component.openCreateModal();

      expect(component.institutionId()).toBe('institution-1');
      expect(component.isCreateModalOpen()).toBe(true);
      expect(component.isLoadingInstitution()).toBe(false);
    });

    it('shows a translated message, not the backend text, when institution lookup fails', () => {
      coursesService.institutionResponse = throwError(
        () => new HttpErrorResponse({ error: { message: 'No autorizada' }, status: 401 }),
      );

      component.openCreateModal();

      expect(toastMessages()).toEqual([
        'No pudimos comunicarnos con el servicio de cursos. Esperá unos segundos y volvé a intentar.',
      ]);
      expect(component.isCreateModalOpen()).toBe(false);
    });

    it('explains a 403 on the subject lookup instead of echoing the raw denial', () => {
      coursesService.institutionResponse = throwError(
        () => new HttpErrorResponse({ error: { message: 'Access Denied' }, status: 403 }),
      );

      component.openCreateModal();

      expect(toastMessages()).toEqual([
        'Tu rol no puede crear materias. Pedile a un gestor de tu institución que lo haga.',
      ]);
    });

    it('closes the modal and shows success after creating a Course Base', () => {
      component.institutionId.set('institution-1');
      component.isCreateModalOpen.set(true);

      component.createCourseBase({ institutionId: 'institution-1', name: 'Programación IV' });

      expect(toastMessages().join(' ')).toContain('Programación IV');
      expect(component.isCreateModalOpen()).toBe(false);
      expect(component.isSubmitting()).toBe(false);
    });

    it('adds the subject created from the cohort form and preselects it there', () => {
      component.institutionId.set('institution-1');
      component.availableCourseBases.set([]);
      component.isCreateCohortModalOpen.set(true);
      component.isCreateModalOpen.set(true);

      component.createCourseBase({ institutionId: 'institution-1', name: 'Programación IV' });

      expect(component.isCreateModalOpen()).toBe(false);
      expect(component.isCreateCohortModalOpen()).toBe(true);
      expect(component.availableCourseBases().map(base => base.id)).toEqual(['course-1']);
      expect(component.newCourseBaseId()).toBe('course-1');
    });

    it('lets a professor create a subject only from inside the cohort form', () => {
      subjectsPermission.set(false);
      authService.currentUser.set({
        id: 'user-regular',
        email: 'usuario20@example.com',
        firstName: 'Prof',
        lastName: 'Regular',
        role: 'teacher',
      });
      coursesService.mockCohortsSignal.set({
        content: [],
        page: 0,
        size: 10,
        totalElements: 0,
        totalPages: 0,
      });
      fixture.detectChanges();
      expect(component.isGestor()).toBe(false);
      component.institutionId.set('institution-1');

      component.openCreateModal();
      expect(component.isCreateModalOpen()).toBe(false);

      component.isCreateCohortModalOpen.set(true);
      component.openCreateModal();
      expect(component.isCreateModalOpen()).toBe(true);

      component.createCourseBase({ institutionId: 'institution-1', name: 'Programación IV' });
      expect(component.newCourseBaseId()).toBe('course-1');
    });

    it('has no "Crear materia" button in the header: subjects are created from "Materias"', () => {
      expect(component.isGestor()).toBe(true);

      const createBtn = Array.from(compiled.querySelectorAll('.page-header generic-button')).find(
        btn => btn.textContent?.includes('Crear materia'),
      );
      expect(createBtn).toBeFalsy();
    });

    it('links whoever may write subjects to the subjects screen', () => {
      // The permission is read once when the page is built: grant it before building a new one.
      permissions.can.mockImplementation(
        (capability: string) =>
          capability === 'createSubject' || capability === 'createCourseCohort',
      );
      fixture = TestBed.createComponent(CourseListPageComponent);
      fixture.detectChanges();
      compiled = fixture.nativeElement as HTMLElement;

      const link = compiled.querySelector<HTMLAnchorElement>('.page-header a[genericButton]');
      expect(link?.textContent?.trim()).toBe('Materias');
      expect(link?.getAttribute('href')).toBe('/subjects');
    });

    it('keeps "Crear materia" and "Materias" away from a gestor without the subjects permission', () => {
      subjectsPermission.set(false);
      fixture.detectChanges();

      expect(component.isGestor()).toBe(true);
      expect(component.canCreateSubject()).toBe(false);
      expect(compiled.querySelector('.page-header a[genericButton]')).toBeNull();
      const createBtn = Array.from(compiled.querySelectorAll('.page-header generic-button')).find(
        btn => btn.textContent?.includes('Crear materia'),
      );
      expect(createBtn).toBeFalsy();
      component.openCreateModal();
      expect(component.isCreateModalOpen()).toBe(false);
    });

    it('hides "Crear materia" button and prevents openCreateModal when user is not a gestor', () => {
      subjectsPermission.set(false);
      authService.currentUser.set({
        id: 'user-regular',
        email: 'usuario20@example.com',
        firstName: 'Prof',
        lastName: 'Regular',
        role: 'teacher',
      });
      coursesService.mockCohortsSignal.set({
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
      fixture.detectChanges();

      expect(component.isGestor()).toBe(false);

      const createBtn = Array.from(compiled.querySelectorAll('.page-header generic-button')).find(
        btn => btn.textContent?.includes('Crear materia'),
      );
      expect(createBtn).toBeFalsy();

      component.openCreateModal();
      expect(component.isCreateModalOpen()).toBe(false);
    });

    it('keeps "Crear materia" out of the header even when the permission snapshot grants course base write', () => {
      authService.currentUser.set({
        id: 'user-admin',
        email: 'usuario2@example.com',
        firstName: 'Org',
        lastName: 'Admin',
        role: 'admin' as unknown as 'teacher',
      });
      permissions.can.mockImplementation((capability: string) => capability === 'createSubject');
      fixture.detectChanges();

      expect(component.canCreateSubject()).toBe(true);
      const createBtn = Array.from(compiled.querySelectorAll('.page-header generic-button')).find(
        btn => btn.textContent?.includes('Crear materia'),
      );
      expect(createBtn).toBeFalsy();
    });

    it('blocks createCourseBase if user is not a gestor', () => {
      subjectsPermission.set(false);
      authService.currentUser.set({
        id: 'user-regular',
        email: 'usuario20@example.com',
        firstName: 'Prof',
        lastName: 'Regular',
        role: 'teacher',
      });
      coursesService.mockCohortsSignal.set({
        content: [],
        page: 0,
        size: 10,
        totalElements: 0,
        totalPages: 0,
      });
      fixture.detectChanges();

      component.createCourseBase({ institutionId: 'institution-1', name: 'Unauthorized Course' });
      expect(component.isSubmitting()).toBe(false);
      expect(toastMessages().join(' ')).not.toContain('se creó correctamente');
    });
  });

  describe('Go to Backoffice action', () => {
    /** Builds a new page for the role and capabilities given, as the permissions are read on render. */
    const renderAs = (role: string, capabilities: readonly string[]): HTMLElement => {
      authService.currentUser.set({
        id: 'user-1',
        email: 'usuario21@example.com',
        firstName: 'Ana',
        lastName: 'Pérez',
        role: role as unknown as 'teacher',
      });
      permissions.can.mockImplementation((capability: string) => capabilities.includes(capability));
      fixture = TestBed.createComponent(CourseListPageComponent);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };
    const backofficeLink = (root: HTMLElement): HTMLAnchorElement | undefined =>
      Array.from(root.querySelectorAll<HTMLAnchorElement>('.back-to-home a[genericButton]')).find(
        link => link.textContent?.trim() === 'Volver al inicio',
      );

    it('does not render a duplicate back-to-home link in the page body (the shell provides it)', () => {
      expect(backofficeLink(renderAs('gestor', ['openBackoffice']))).toBeUndefined();
      expect(backofficeLink(renderAs('admin', ['openBackoffice']))).toBeUndefined();
    });

    it('hides it from an admin without Backoffice access, whose /admin would be a 404', () => {
      expect(backofficeLink(renderAs('admin', []))).toBeUndefined();
    });

    it('hides it from a professor even when the capability is granted', () => {
      expect(backofficeLink(renderAs('teacher', ['openBackoffice']))).toBeUndefined();
    });

    it('draws no back link of its own: no arrow icon', () => {
      const root = renderAs('admin', ['openBackoffice']);

      expect(root.querySelector('generic-icon[name="arrow-left"]')).toBeNull();
    });
  });

  describe('Student Mis Cursos', () => {
    let studentFixture: ComponentFixture<CourseListPageComponent>;
    let studentEl: HTMLElement;

    beforeEach(() => {
      authService.currentUser.set({
        id: 'user-student-1',
        email: 'usuario1@example.com',
        firstName: 'Ana',
        lastName: 'Alumna',
        role: 'student' as unknown as 'teacher',
      });
      coursesService.mockCohortsSignal.set({
        content: [
          {
            id: 'cohort-201',
            courseBaseName: 'Legislación',
            status: 'ACTIVE',
            startDate: '2026-03-01',
            endDate: '2026-07-15',
          },
          {
            id: 'cohort-202',
            courseBaseName: 'Curso Viejo',
            status: 'ARCHIVED',
            startDate: '2025-03-01',
            endDate: '2025-07-15',
          },
        ] as unknown as CourseCohortItem[],
        page: 0,
        size: 12,
        totalElements: 2,
        totalPages: 1,
      });
      studentFixture = TestBed.createComponent(CourseListPageComponent);
      studentFixture.detectChanges();
      studentEl = studentFixture.nativeElement as HTMLElement;
    });

    it('renders the student courses mapped from the user cohorts', () => {
      expect(studentEl.querySelector('app-student-courses')).not.toBeNull();
      expect(studentEl.querySelectorAll('generic-course-card').length).toBe(1);
      expect(studentEl.textContent).toContain('Legislación');
      expect(studentEl.textContent).not.toContain('Fabio');
    });

    it('asks the teaching staff of every student cohort', () => {
      expect(coursesService.staffIds()).toEqual(['cohort-201', 'cohort-202']);
    });

    it('loads the first active student page with a bounded page size', () => {
      const facade = studentFixture.componentInstance.facade;

      expect(facade.selectedTab()).toBe('ACTIVE');
      expect(facade.pageSize()).toBe(12);
    });

    it('can navigate beyond the first hundred courses even when a search hides the page', () => {
      const component = studentFixture.componentInstance;
      const current = coursesService.mockCohortsSignal();
      coursesService.mockCohortsSignal.set({
        ...current,
        content: current?.content ?? [],
        page: 0,
        size: 12,
        totalElements: 125,
        totalPages: 11,
      });
      component.search.set('no matching course');
      studentFixture.detectChanges();

      expect(studentEl.querySelector('generic-pagination')).not.toBeNull();
      const section = studentEl.querySelector('section')!;
      const focus = vi.spyOn(section, 'focus');
      studentFixture.debugElement
        .query(By.css('generic-pagination'))
        .triggerEventHandler('pageChange', 10);
      expect(component.facade.page()).toBe(10);
      expect(focus).toHaveBeenCalled();
      coursesService.mockCohortsSignal.set({
        content: [
          { id: 'cohort-125', courseBaseName: 'Last course', status: 'ACTIVE' } as CourseCohortItem,
        ],
        page: 10,
        size: 12,
        totalElements: 125,
        totalPages: 11,
      });
      component.search.set('');
      studentFixture.detectChanges();
      expect(studentEl.textContent).toContain('Last course');
    });

    it('requests archived courses from page zero and retains the selected tab after loading', () => {
      const component = studentFixture.componentInstance;
      component.facade.page.set(3);
      component.onStudentTabChange('history');

      expect(component.facade.selectedTab()).toBe('ARCHIVED');
      expect(component.facade.page()).toBe(0);
      coursesService.isLoadingSignal.set(true);
      studentFixture.detectChanges();
      coursesService.isLoadingSignal.set(false);
      studentFixture.detectChanges();
      expect(component.studentTab()).toBe('history');
      expect(studentEl.textContent).toContain('Curso Viejo');
    });

    it('changes student page size and resets page to 0', () => {
      const component = studentFixture.componentInstance;
      component.facade.page.set(2);
      expect(component.page()).toBe(2);

      component.onStudentPageSizeChange(16);
      expect(component.pageSize()).toBe(16);
      expect(component.page()).toBe(0);
    });

    it('opens the course cohort detail with the cohort id', () => {
      let navigated: unknown[] = [];
      router.navigate = (commands: readonly unknown[]): Promise<boolean> => {
        navigated = [...commands];
        return Promise.resolve(true);
      };

      studentEl.querySelector<HTMLElement>('generic-course-card a')!.click();

      expect(navigated).toEqual(['/courses', 'cohort-201']);
    });

    it('opens Adventure Mode with the cohort id from the student card', () => {
      let navigated: unknown[] = [];
      router.navigate = (commands: readonly unknown[]): Promise<boolean> => {
        navigated = [...commands];
        return Promise.resolve(true);
      };

      studentFixture.componentInstance.onOpenRoadmapId('cohort-201');

      expect(navigated).toEqual(['/roadmap/play', 'cohort-201']);
    });

    it('shows the spinner while the cohorts load', () => {
      coursesService.mockCohortsSignal.set(undefined);
      coursesService.isLoadingSignal.set(true);
      studentFixture.detectChanges();

      expect(studentEl.querySelector('generic-spinner')).not.toBeNull();
      expect(studentEl.querySelector('app-student-courses')).toBeNull();
    });

    it('shows the error callout instead of an empty list', () => {
      coursesService.errorSignal.set(new HttpErrorResponse({ status: 500 }));
      studentFixture.detectChanges();

      expect(studentEl.querySelector('generic-callout')).not.toBeNull();
      expect(studentEl.querySelector('app-student-courses')).toBeNull();
    });
  });

  describe('Home Mis Cursos — Tabs & Cohorts Grid (US-14 / T03)', () => {
    it('renders the page title "Mis Cursos" and filter tabs', () => {
      expect(compiled.querySelector('h1')?.textContent).toContain('Mis Cursos');

      const tabs = compiled.querySelector('generic-tabs');
      expect(tabs).toBeTruthy();
    });

    it('renders the kit course card for each cohort, without student stats', () => {
      const cards = compiled.querySelectorAll('.cohorts-grid generic-course-card');
      expect(cards.length).toBe(2);

      expect(cards[0].textContent).toContain('Programación IV');
      // A staff member has no level, progress or lives in the course.
      expect(cards[0].querySelector('[role="progressbar"]')).toBeNull();
    });

    it('updates selectedTab and resets page to 0 when onTabChange is called', () => {
      const current = coursesService.mockCohortsSignal();
      coursesService.mockCohortsSignal.set({
        content: Array.from(
          { length: 25 },
          (_, index) => ({ ...current?.content[0], id: String(index) }) as CourseCohortItem,
        ),
        page: 0,
        size: 10,
        totalElements: 25,
        totalPages: 3,
      });
      component.goToPage(2);
      expect(component.page()).toBe(2);
      component.onTabChange('DRAFT');

      expect(component.selectedTab()).toBe('DRAFT');
      expect(component.page()).toBe(0);
    });

    it('renders the toolbar with search field, sort dropdown, and view toggle', () => {
      expect(compiled.querySelector('.toolbar')).toBeTruthy();
      expect(compiled.querySelector('generic-search-field')).toBeTruthy();
      expect(compiled.querySelector('.toolbar-left generic-select')).toBeTruthy();
      expect(compiled.querySelector('generic-view-toggle')).toBeTruthy();
    });

    it('changes sort order when sort option is selected', () => {
      component.onSortChange('name');
      expect(component.sort()).toBe('name');

      component.onSortChange('recent');
      expect(component.sort()).toBe('recent');
    });

    it('changes page size and resets page to 0', () => {
      component.facade.page.set(2);
      expect(component.page()).toBe(2);

      component.onStudentPageSizeChange(16);
      expect(component.pageSize()).toBe(16);
      expect(component.page()).toBe(0);
    });

    it('shows the server search results', () => {
      expect(component.visibleCohorts().length).toBe(2);

      component.search.set('Bases');
      coursesService.mockCohortsSignal.update(
        data =>
          data && {
            ...data,
            content: data.content.filter(c => c.courseBaseName === 'Bases de Datos'),
            totalElements: 1,
          },
      );
      fixture.detectChanges();

      expect(component.visibleCohorts().length).toBe(1);
      expect(component.visibleCohorts()[0].courseBaseName).toBe('Bases de Datos');
    });

    it('toggles between cards grid and rows list view', () => {
      expect(compiled.querySelector('.cohorts-grid')).toBeTruthy();
      expect(compiled.querySelector('.cohorts-rows')).toBeFalsy();

      component.view.set('list');
      fixture.detectChanges();

      expect(compiled.querySelector('.cohorts-grid')).toBeFalsy();
      expect(compiled.querySelector('.cohorts-rows')).toBeTruthy();
    });

    it('shows loading spinner with aria-busy when cohorts are loading (CA1)', () => {
      coursesService.mockCohortsSignal.set(undefined);
      coursesService.isLoadingSignal.set(true);
      fixture.detectChanges();

      const stateContainer = compiled.querySelector('.state-container');
      expect(stateContainer?.getAttribute('aria-busy')).toBe('true');
      const spinner = compiled.querySelector('generic-spinner');
      expect(spinner).toBeTruthy();
      expect(compiled.querySelector('.cohorts-grid')).toBeFalsy();
    });

    it('shows error callout when cohort query fails and allows retry', () => {
      coursesService.errorSignal.set(new Error('Network error'));
      fixture.detectChanges();

      const errorCallout = compiled.querySelector('generic-callout[tone="danger"]');
      expect(errorCallout).toBeTruthy();
      expect(errorCallout?.textContent).toContain('Error al cargar los cursos');

      let reloadCalled = false;
      component.facade.reload = (): void => {
        reloadCalled = true;
      };
      component.reloadCohorts();
      expect(reloadCalled).toBe(true);
    });

    it('shows friendly empty state when cohorts list is empty (CA2)', () => {
      coursesService.mockCohortsSignal.set({
        content: [],
        page: 0,
        size: 10,
        totalElements: 0,
        totalPages: 0,
      });
      fixture.detectChanges();

      const emptyState = compiled.querySelector('generic-empty-state');
      expect(emptyState).toBeTruthy();
      expect(es.t(component.emptyStateDescription())).toContain('No tenés cursos activos');
    });

    it('navigates to course detail on onViewCohort', () => {
      let navigatedUrl: unknown[] = [];
      router.navigate = (commands: readonly unknown[]): Promise<boolean> => {
        navigatedUrl = [...commands];
        return Promise.resolve(true);
      };

      const mockCohort: CourseCohortItem = {
        id: 'cohort-101',
        courseBaseName: 'Programación IV',
        status: 'ACTIVE',
        startDate: '2026-03-01',
        endDate: '2026-07-15',
        professorRole: 'PROFESSOR',
      };

      component.onViewCohort(mockCohort);
      expect(navigatedUrl).toEqual(['/courses', 'cohort-101']);
    });

    it('navigates to Adventure Mode on onOpenRoadmap', () => {
      let navigatedUrl: unknown[] = [];
      router.navigate = (commands: readonly unknown[]): Promise<boolean> => {
        navigatedUrl = [...commands];
        return Promise.resolve(true);
      };

      const mockCohort: CourseCohortItem = {
        id: 'cohort-101',
        courseBaseName: 'Programación IV',
        status: 'ACTIVE',
        startDate: '2026-03-01',
        endDate: '2026-07-15',
        professorRole: 'PROFESSOR',
      };

      component.onOpenRoadmap(mockCohort);
      expect(navigatedUrl).toEqual(['/roadmap/play', 'cohort-101']);
    });

    it('uses server totals and resets the page when searching', () => {
      coursesService.mockCohortsSignal.set({
        content: Array.from(
          { length: 25 },
          (_, index) =>
            ({
              id: String(index),
              courseBaseName: index === 24 ? 'AAA target' : `Course ${index}`,
              status: 'ACTIVE',
            }) as CourseCohortItem,
        ),
        page: 0,
        size: 10,
        totalElements: 25,
        totalPages: 3,
      });
      fixture.detectChanges();
      component.goToPage(2);
      expect(component.page()).toBe(2);
      component.search.set('target');
      fixture.detectChanges();
      expect(component.page()).toBe(0);
      expect(component.totalElements()).toBe(25);
      component.search.set('');
      component.sort.set('name');
      fixture.detectChanges();
      expect(component.visibleCohorts()[0].id).toBe('24');
      expect(compiled.querySelector('generic-pagination')).not.toBeNull();
    });

    it('moves to the requested page and keeps the index within bounds', () => {
      coursesService.mockCohortsSignal.set({
        content: Array.from(
          { length: 25 },
          (_, index) =>
            ({
              id: String(index),
              courseBaseName: `Course ${index}`,
              status: 'ACTIVE',
            }) as CourseCohortItem,
        ),
        page: 0,
        size: 10,
        totalElements: 25,
        totalPages: 3,
      });
      fixture.detectChanges();

      expect(component.page()).toBe(0);
      component.goToPage(1);
      expect(component.page()).toBe(1);

      component.goToPage(2);
      expect(component.page()).toBe(2);

      // Should not exceed totalPages - 1
      component.goToPage(3);
      expect(component.page()).toBe(2);

      component.goToPage(0);
      expect(component.page()).toBe(0);

      // Should not go below 0
      component.goToPage(-1);
      expect(component.page()).toBe(0);
    });
  });

  describe('Cohort Creation Modal & Actions', () => {
    it('loads active, archived and draft cohorts from all pages as clone origins', () => {
      component.openCreateCohortModal();

      expect(coursesService.getAllMyCohorts).toHaveBeenCalledWith({ quiet: true });
      expect(component.cloneableCohorts().map(cohort => cohort.id)).toEqual([
        'cohort-active-origin',
        'cohort-archived-origin',
        'cohort-draft-origin',
      ]);
    });

    it('opens the creation modal with the course picked as the origin to clone', () => {
      component.openCreateCohortModal();
      const origin = component.cloneableCohorts()[0];

      component.openCreateCohortModal(origin);

      expect(component.selectedCohortToClone()?.id).toBe(origin.id);
      expect(component.isCreateCohortModalOpen()).toBe(true);

      component.openCreateCohortModal();
      expect(component.selectedCohortToClone()).toBeNull();
    });

    it('explains when clone origins fail to load and retries the list', () => {
      coursesService.cloneOriginsResponse = throwError(
        () => new HttpErrorResponse({ status: 500 }),
      );

      component.openCreateCohortModal();
      fixture.detectChanges();

      expect(component.isCreateCohortModalOpen()).toBe(true);
      expect(component.cloneableCohorts()).toEqual([]);
      expect(component.cohortFormOptionsLoadError()).toContain(
        'No se pudo cargar la lista de cursos para clonar',
      );

      coursesService.cloneOriginsResponse = of([
        {
          id: 'cohort-archived-origin',
          courseBaseName: 'Curso archivado',
          status: 'ARCHIVED',
          startDate: '2025-03-01',
          endDate: '2025-07-31',
          professorRole: 'PROFESSOR',
        },
      ]);
      component.reloadProfessors();

      expect(component.cloneableCohorts().map(cohort => cohort.id)).toEqual([
        'cohort-archived-origin',
      ]);
      expect(component.cloneOriginsLoadError()).toBe('');
    });

    it('fetches institution and active course bases when opening cohort modal', () => {
      component.openCreateCohortModal();

      expect(component.institutionId()).toBe('institution-1');
      expect(component.availableCourseBases().length).toBe(1);
      expect(component.availableCourseBases()[0].name).toBe('Programación IV');
      expect(component.isCreateCohortModalOpen()).toBe(true);
      expect(component.isLoadingCohortData()).toBe(false);
    });

    it('opens the cohort form without professors and says the list failed, instead of showing none', () => {
      coursesService.professorsResponse = throwError(
        () => new HttpErrorResponse({ error: {}, status: 500 }),
      );

      component.openCreateCohortModal();
      fixture.detectChanges();

      expect(component.isCreateCohortModalOpen()).toBe(true);
      expect(component.availableProfessors()).toEqual([]);
      expect(compiled.querySelector('app-course-cohort-form-modal')?.textContent).toContain(
        'La lista de docentes no se pudo cargar, así que por ahora no podés elegirlos acá.',
      );
    });

    it('loads the professors again from the form when the list failed', () => {
      coursesService.professorsResponse = throwError(
        () => new HttpErrorResponse({ error: {}, status: 500 }),
      );
      component.openCreateCohortModal();
      fixture.detectChanges();
      coursesService.professorsResponse = of([{ id: 'prof-1', name: 'Prof. Paz' }]);

      const retry = Array.from(
        compiled.querySelectorAll<HTMLButtonElement>('app-course-cohort-form-modal button'),
      ).find(button => button.textContent?.trim() === 'Reintentar');
      retry?.click();
      fixture.detectChanges();

      expect(retry).toBeDefined();
      expect(component.availableProfessors()).toEqual([{ id: 'prof-1', name: 'Prof. Paz' }]);
      expect(component.professorsLoadError()).toBe('');
      expect(component.isCreateCohortModalOpen()).toBe(true);
    });

    it('shows error when fetching course bases fails', () => {
      coursesService.courseBasesResponse = throwError(
        () =>
          new HttpErrorResponse({
            error: { message: 'Error al obtener cursos bases' },
            status: 500,
          }),
      );

      component.openCreateCohortModal();

      expect(toastMessages()).toEqual([
        'No se pudieron cargar las opciones para crear la cursada. Volvé a intentarlo.',
      ]);
      expect(component.isCreateCohortModalOpen()).toBe(false);
    });

    it('does not echo the raw denial when the course bases lookup is forbidden', () => {
      coursesService.courseBasesResponse = throwError(
        () => new HttpErrorResponse({ error: { message: 'Access Denied' }, status: 403 }),
      );

      component.openCreateCohortModal();

      expect(toastMessages()).toEqual([
        'No se pudieron cargar las opciones para crear la cursada. Volvé a intentarlo.',
      ]);
      expect(compiled.textContent).not.toContain('Access Denied');
      expect(component.isCreateCohortModalOpen()).toBe(false);
    });

    it('creates the cohort, confirms it in a toast and opens it', () => {
      component.isCreateCohortModalOpen.set(true);
      let navigated: unknown[] = [];
      router.navigate = (commands: readonly unknown[]): Promise<boolean> => {
        navigated = [...commands];
        return Promise.resolve(true);
      };
      let reloadCalled = false;
      component.facade.reload = (): void => {
        reloadCalled = true;
      };

      component.createCourseCohort({
        courseBaseId: 'course-1',
        startDate: '2027-04-01',
        endDate: '2027-07-31',
      });

      // A new course is a draft, so it opens right away instead of staying on the Active list.
      expect(navigated).toEqual(['/courses', 'cohort-created-1']);
      expect(toastMessages().join(' ')).toContain('Curso creado exitosamente');
      expect(component.isCreateCohortModalOpen()).toBe(false);
      expect(component.isSubmittingCohort()).toBe(false);
      expect(reloadCalled).toBe(true);
    });

    it('clones a cohort without inheriting roadmap sections', () => {
      const payload = {
        name: 'Cohorte clonada',
        startDate: '2026-08-01',
        endDate: '2026-12-01',
        inheritSections: false,
      };
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      component.cloneCourseCohort({ originCohortId: 'cohort-origin-1', payload });

      expect(coursesService.cloneCourseCohort).toHaveBeenCalledWith('cohort-origin-1', payload);
      expect(roadmap.getRoadmap).not.toHaveBeenCalled();
      expect(component.isCreateCohortModalOpen()).toBe(false);
      expect(component.isSubmittingCohort()).toBe(false);
      expect(navigate).toHaveBeenCalledWith(['/courses', 'cohort-cloned-1']);
      expect(toastMessages().join(' ')).toContain('Curso creado exitosamente');
    });

    it('copies only the selected source-bank questions into the cloned cohort', () => {
      vi.spyOn(router, 'navigate').mockResolvedValue(true);
      const question = {
        itemId: 4,
        itemVersionId: 14,
        versionNumber: 1,
        statement: 'What is a database?',
        type: 'TRUE_FALSE' as const,
        authorId: 'professor-1',
        totalVersions: 1,
        createdAt: '2026-11-01T00:00:00Z',
        usedInContents: 0,
      };
      questionBank.fetchAll.mockReturnValue(of([question]));
      questionBank.getItem.mockReturnValue(
        of({ ...question, payload: {}, criterion: { correctValue: true } }),
      );
      questionBank.createItem.mockReturnValue(
        of({ ...question, payload: {}, criterion: { correctValue: true } }),
      );

      component.cloneCourseCohort({
        originCohortId: 'cohort-origin-1',
        payload: {
          name: 'Cohorte clonada',
          startDate: '2026-08-01',
          endDate: '2026-12-01',
        },
        selection: { sectionIds: [], materialIds: [], activityIds: [], questionIds: [4] },
      });

      expect(questionBank.fetchAll).toHaveBeenCalledWith({ cohortId: 'cohort-origin-1' });
      expect(questionBank.getItem).toHaveBeenCalledWith(4);
      expect(questionBank.createItem).toHaveBeenCalledWith(
        {
          statement: 'What is a database?',
          type: 'TRUE_FALSE',
          payload: {},
          criterion: { correctValue: true },
        },
        'cohort-cloned-1',
        false,
      );
    });

    it('opens the cloned cohort and warns when copying one selected question fails', () => {
      vi.spyOn(router, 'navigate').mockResolvedValue(true);
      const question = {
        itemId: 4,
        itemVersionId: 14,
        versionNumber: 1,
        statement: 'What is a database?',
        type: 'TRUE_FALSE' as const,
        authorId: 'professor-1',
        totalVersions: 1,
        createdAt: '2026-11-01T00:00:00Z',
        usedInContents: 0,
      };
      questionBank.fetchAll.mockReturnValue(of([question]));
      questionBank.getItem.mockReturnValue(of({ ...question, payload: {} }));
      questionBank.createItem.mockReturnValue(throwError(() => new Error('Creation failed')));

      component.cloneCourseCohort({
        originCohortId: 'cohort-origin-1',
        payload: {
          name: 'Cohorte clonada',
          startDate: '2026-08-01',
          endDate: '2026-12-01',
        },
        selection: { sectionIds: [], materialIds: [], activityIds: [], questionIds: [4] },
      });

      expect(toastMessages().join(' ')).toContain('preguntas');
      expect(router.navigate).toHaveBeenCalledWith(['/courses', 'cohort-cloned-1']);
      expect(component.isSubmittingCohort()).toBe(false);
    });

    it('clones inherited roadmap sections using the exact maps returned by Courses', () => {
      coursesService.cloneCohortResponse = of({
        id: 'cohort-cloned-1',
        courseBaseId: 'course-1',
        status: 'DRAFT',
        startDate: '2026-08-01',
        endDate: '2026-12-01',
        cohort: {
          id: 'cohort-cloned-1',
          courseBaseId: 'course-1',
          status: 'DRAFT',
          startDate: '2026-08-01',
          endDate: '2026-12-01',
        },
        sectionIdMap: { 'section-origin': 'section-destination' },
        materialIdMap: { 'material-origin': 'material-destination' },
      });
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      component.cloneCourseCohort({
        originCohortId: 'cohort-origin-1',
        payload: {
          name: 'Cohorte clonada',
          startDate: '2026-08-01',
          endDate: '2026-12-01',
          inheritSections: true,
        },
      });

      expect(roadmap.getRoadmap).toHaveBeenCalledWith('cohort-origin-1');
      expect(roadmap.syncSections).toHaveBeenCalledWith('cohort-cloned-1');
      expect(component.isSubmittingCohort()).toBe(false);
      expect(navigate).toHaveBeenCalledWith(['/courses', 'cohort-cloned-1']);
    });

    it('opens the cloned course only after roadmap synchronization finishes', () => {
      const pendingSync = new Subject<Roadmap>();
      roadmap.syncSections.mockReturnValueOnce(pendingSync.asObservable());
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      component.cloneCourseCohort({
        originCohortId: 'cohort-origin-1',
        payload: {
          name: 'Cohorte clonada',
          startDate: '2026-08-01',
          endDate: '2026-12-01',
          inheritSections: true,
        },
      });

      expect(navigate).not.toHaveBeenCalled();
      pendingSync.next({
        courseCohortId: 'cohort-cloned-1',
        name: 'Cloned',
        sections: [],
        connections: [],
      });
      pendingSync.complete();
      expect(navigate).toHaveBeenCalledWith(['/courses', 'cohort-cloned-1']);
    });

    it('keeps the created cohort open when roadmap synchronization fails', () => {
      roadmap.syncSections.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 503 })),
      );
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      component.cloneCourseCohort({
        originCohortId: 'cohort-origin-1',
        payload: {
          name: 'Cohorte clonada',
          startDate: '2026-08-01',
          endDate: '2026-12-01',
          inheritSections: true,
        },
      });

      expect(navigate).toHaveBeenCalledWith(['/courses', 'cohort-cloned-1']);
      expect(component.isSubmittingCohort()).toBe(false);
      expect(toastMessages().join(' ')).toContain('No pudimos clonar el curso.');
    });

    it('shows a clone request error and resets submission state when Courses fails', () => {
      coursesService.cloneCohortResponse = throwError(() => new HttpErrorResponse({ status: 500 }));

      component.cloneCourseCohort({
        originCohortId: 'cohort-origin-1',
        payload: {
          name: 'Cohorte clonada',
          startDate: '2026-08-01',
          endDate: '2026-12-01',
          inheritSections: false,
        },
      });

      expect(component.cohortRequestError()).not.toBe('');
      expect(component.isCreateCohortModalOpen()).toBe(false);
      expect(component.isSubmittingCohort()).toBe(false);
    });

    it('handles error when creating cohort fails', () => {
      coursesService.createCohortResponse = throwError(
        () =>
          new HttpErrorResponse({
            error: { message: 'La fecha de fin debe ser posterior' },
            status: 400,
          }),
      );

      component.createCourseCohort({
        courseBaseId: 'course-1',
        startDate: '2027-08-01',
        endDate: '2027-04-01',
      });

      expect(component.cohortRequestError()).toBe(
        'No pudimos crear el curso. Revisá las fechas y los datos y volvé a intentar.',
      );
      expect(component.isSubmittingCohort()).toBe(false);
    });

    it('sends a taken cohort name to the modal name field instead of the callout', () => {
      coursesService.createCohortResponse = throwError(() =>
        nameConflict('course-cohort-name-taken'),
      );

      component.createCourseCohort({
        courseBaseId: 'course-1',
        startDate: '2027-04-01',
        endDate: '2027-08-01',
      });

      expect(component.cohortNameConflict()).toBe(true);
      expect(component.cohortRequestError()).toBe('');
    });
  });

  describe('Course import hand-off', () => {
    const submission = {
      document: {
        format: 'tpi.course-create/v1',
        subject: { name: 'Programación IV' },
        cohort: {
          displayName: 'Cohorte 2026',
          startDate: '2026-03-01',
          endDate: '2026-07-15',
          modality: 'VIRTUAL',
          tags: [],
          visibility: 'PRIVATE',
          aiEnabled: false,
          professors: [],
        },
        units: [],
      },
      subject: { id: 'base-1' },
      cohort: { displayName: 'Cohorte 2026' },
    } as unknown as CourseImportSubmission;

    it('closes the cohort form and opens the import run when the form hands a document over', () => {
      component.isCreateCohortModalOpen.set(true);
      fixture.detectChanges();

      fixture.debugElement
        .query(By.css('app-course-cohort-form-modal'))
        .triggerEventHandler('importSubmitted', submission);
      fixture.detectChanges();

      expect(component.isCreateCohortModalOpen()).toBe(false);
      expect(component.importSubmission()).toBe(submission);
      expect(component.importRunning()).toBe(true);
      expect(fixture.debugElement.query(By.css('app-course-import-run'))).not.toBeNull();
    });

    it('refreshes the cohort list when the run finishes', () => {
      const reload = vi.spyOn(component.facade, 'reload');
      component.startImport(submission);
      fixture.detectChanges();

      fixture.debugElement
        .query(By.css('app-course-import-run'))
        .triggerEventHandler('finished', { phase: 'completed', importId: 'imp-1', elements: [] });

      expect(reload).toHaveBeenCalled();
      expect(component.importRunning()).toBe(false);
    });

    it('asks before leaving while the import runs, and leaves once the user confirms', async () => {
      component.startImport(submission);

      const decision = component.canLeave();
      expect(component.leaveImportConfirmOpen()).toBe(true);

      component.confirmLeaveImport();
      expect(await decision).toBe(true);
    });

    it('stays on the page when the user keeps the import open', async () => {
      component.startImport(submission);

      const decision = component.canLeave();
      component.cancelLeaveImport();

      expect(await decision).toBe(false);
    });

    it('leaves without asking when no import runs', () => {
      expect(component.canLeave()).toBe(true);
    });
  });

  describe('Template event wiring & edge paths', () => {
    let navigatedUrl: unknown[];

    beforeEach(() => {
      navigatedUrl = [];
      router.navigate = (commands: readonly unknown[]): Promise<boolean> => {
        navigatedUrl = [...commands];
        return Promise.resolve(true);
      };
    });

    function clickButtonByText(text: string): void {
      const button = fixture.debugElement
        .queryAll(By.css('generic-button'))
        .find(btn => (btn.nativeElement as HTMLElement).textContent?.includes(text));
      expect(button ?? null).not.toBeNull();
      if (!button) return;
      button.triggerEventHandler('click', undefined);
      fixture.detectChanges();
    }

    it('switches the tab through the tabs component event', () => {
      fixture.debugElement
        .query(By.css('generic-tabs'))
        .triggerEventHandler('activeIdChange', 'DRAFT');
      expect(component.selectedTab()).toBe('DRAFT');
      expect(component.page()).toBe(0);
    });

    it('retries loading through the retry button click', () => {
      coursesService.errorSignal.set(new Error('Network error'));
      fixture.detectChanges();

      let reloadCalled = false;
      component.facade.reload = (): void => {
        reloadCalled = true;
      };
      clickButtonByText('Reintentar');
      expect(reloadCalled).toBe(true);
    });

    it('navigates when cohort card view and manage events fire', () => {
      fixture.componentInstance.view.set('list');
      fixture.detectChanges();
      const card = fixture.debugElement.query(By.css('app-cohort-card'));
      const mockCohort: CourseCohortItem = {
        id: 'cohort-101',
        courseBaseName: 'Programación IV',
        status: 'ACTIVE',
        startDate: '2026-03-01',
        endDate: '2026-07-15',
        professorRole: 'PROFESSOR',
      };

      card.triggerEventHandler('viewCohort', mockCohort);
      expect(navigatedUrl).toEqual(['/courses', 'cohort-101']);

      card.triggerEventHandler('manageCohort', mockCohort);
      expect(navigatedUrl).toEqual(['/courses', 'cohort-101']);
    });

    it('paginates through the shared pagination previous and next buttons', () => {
      coursesService.mockCohortsSignal.set({
        content: Array.from({ length: 25 }, (_, index) => ({
          id: `cohort-${index}`,
          courseBaseName: `Course ${index}`,
          status: 'ACTIVE',
          startDate: '2026-03-01',
          endDate: '2026-07-15',
          professorRole: 'PROFESSOR',
        })),
        page: 0,
        size: 10,
        totalElements: 25,
        totalPages: 3,
      });
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const press = (label: string): void => {
        compiled.querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`)!.click();
        fixture.detectChanges();
      };

      press('Página siguiente');
      expect(component.page()).toBe(1);

      press('Página anterior');
      expect(component.page()).toBe(0);
    });

    it('submits and cancels through the course base form modal events', () => {
      component.institutionId.set('institution-1');
      component.isCreateModalOpen.set(true);
      fixture.detectChanges();

      const modal = fixture.debugElement.query(By.css('app-course-base-form-modal'));
      modal.triggerEventHandler('submitted', {
        institutionId: 'institution-1',
        name: 'Programación V',
      });
      expect(toastMessages().join(' ')).toContain('Programación IV');
      expect(component.isCreateModalOpen()).toBe(false);

      component.isCreateModalOpen.set(true);
      fixture.detectChanges();
      modal.triggerEventHandler('cancelled', undefined);
      expect(component.isCreateModalOpen()).toBe(false);
    });

    it('shows a translated message, not the backend text, when creating a course base fails', () => {
      coursesService.createResponse = throwError(
        () => new HttpErrorResponse({ error: { message: 'No se pudo crear' }, status: 500 }),
      );
      component.institutionId.set('institution-1');
      component.isCreateModalOpen.set(true);

      component.createCourseBase({ institutionId: 'institution-1', name: 'Programación' });

      expect(component.requestError()).toBe(
        'No pudimos crear la materia. Revisá los datos y volvé a intentar; si sigue pasando, esperá unos minutos.',
      );
      expect(component.isSubmitting()).toBe(false);
    });

    it('explains in Spanish that the course base name is already taken', () => {
      coursesService.createResponse = throwError(() => nameConflict('course-base-name-taken'));
      component.institutionId.set('institution-1');
      component.isCreateModalOpen.set(true);

      component.createCourseBase({ institutionId: 'institution-1', name: 'Programación' });

      // On the name field, not as a form error.
      expect(component.requestError()).toBe('');
      expect(component.baseNameTakenError()).toBe(
        'Ya existe una materia activa con ese nombre en la institución. Elegí otro nombre.',
      );
      expect(component.isCreateModalOpen()).toBe(true);
    });

    it('explains in Spanish that the course base short name is already taken', () => {
      coursesService.createResponse = throwError(() =>
        nameConflict('course-base-short-name-taken'),
      );
      component.institutionId.set('institution-1');

      component.createCourseBase({
        institutionId: 'institution-1',
        name: 'Inglés técnico',
        shortName: 'ING-1',
      });

      expect(component.requestError()).toBe('');
      expect(component.baseShortNameTakenError()).toBe(
        'Ya existe una materia activa con esa sigla en la institución. Elegí otra sigla.',
      );
    });

    it('closes the create modal unless submitting', () => {
      component.isCreateModalOpen.set(true);
      component.closeCreateModal();
      expect(component.isCreateModalOpen()).toBe(false);

      component.isCreateModalOpen.set(true);
      component.isSubmitting.set(true);
      component.closeCreateModal();
      expect(component.isCreateModalOpen()).toBe(true);
    });
  });
});

function quietGroups(): Pick<ExternalGroupsService, 'watch'> {
  const value = signal(undefined);
  return {
    watch: () =>
      ({
        value,
        isLoading: (): boolean => false,
        error: (): undefined => undefined,
        reload: (): undefined => undefined,
      }) as unknown as ReturnType<ExternalGroupsService['watch']>,
  };
}

/** Survey requests of the student list, so the container's survey flow can be driven. */
class SurveysServiceStub {
  readonly pending: PendingSurvey = {
    surveyId: 's-1',
    cohortId: 'cohort-201',
    subjectName: 'Legislación',
    title: 'Evaluación Docente',
    description: 'Obligatoria',
    archivedAt: '2026-10-01',
  };
  pendingResponse: Observable<PendingSurvey[]> = of([this.pending]);
  submitResponse: Observable<void> = of(undefined);
  readonly submitResponses = vi.fn(
    (_cohortId: string, _payload: { answers: AnswerSubmission[] }): Observable<void> =>
      this.submitResponse,
  );
  readonly formError = signal<unknown>(undefined);
  /** The cohort the page asks the form for; undefined while the modal is closed. */
  formCohortId: () => string | undefined = () => undefined;

  refreshPendingSurveys(): Observable<PendingSurvey[]> {
    return this.pendingResponse;
  }

  surveyForm(
    cohortId: () => string | undefined,
  ): HttpResourceRef<EvaluationFormResponse | undefined> {
    this.formCohortId = cohortId;
    return {
      hasValue: () => false,
      value: signal(undefined),
      isLoading: signal(false),
      error: this.formError,
      reload: (): boolean => true,
    } as unknown as HttpResourceRef<EvaluationFormResponse | undefined>;
  }
}

describe('CourseListPageComponent pending survey', () => {
  const SERVICE_DOWN =
    'El servicio no está respondiendo bien en este momento. No es algo que hayas hecho vos; probá de nuevo en unos minutos.';
  let component: CourseListPageComponent;
  let surveys: SurveysServiceStub;
  let toast: ToastService;

  const serviceDown = (): ApiError =>
    new ApiError(
      {
        type: 'about:blank',
        title: 'Internal Server Error',
        status: 500,
        detail: 'NullPointerException in SurveyResponseService',
        instance: '/course/course-cohorts/cohort-201/survey/responses',
        requestId: 'req-1',
        code: 'COURSE_UNEXPECTED_FAILURE',
      },
      null,
    );

  beforeEach(async () => {
    const auth = new AuthServiceStub();
    auth.currentUser.set({
      id: 'user-student-1',
      email: 'usuario1@example.com',
      firstName: 'Ana',
      lastName: 'Alumna',
      role: 'student' as unknown as 'teacher',
    });
    surveys = new SurveysServiceStub();
    await TestBed.configureTestingModule({
      imports: [CourseListPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CoursesService, useValue: new CoursesServiceStub() },
        { provide: RoadmapDataPort, useValue: {} },
        { provide: CourseRoadmapsService, useValue: { create: vi.fn(() => of({})) } },
        { provide: TheoryBankService, useValue: { fetchAll: vi.fn(() => of([])) } },
        {
          provide: ItemCategoryService,
          useValue: { listForCourse: vi.fn(() => of([])), createForCourse: vi.fn() },
        },
        { provide: AuthService, useValue: auth },
        { provide: AccountingService, useValue: new AccountingServiceStub() },
        { provide: ExternalGroupsService, useValue: quietGroups() },
        { provide: SurveysService, useValue: surveys },
      ],
    }).compileComponents();

    toast = TestBed.inject(ToastService);
    const fixture = TestBed.createComponent(CourseListPageComponent);
    fixture.detectChanges();
    component = fixture.componentInstance;
  });

  it('opens the modal and asks the form of the pending survey only while it is open', () => {
    expect(component.isSurveyModalOpen()).toBe(true);
    expect(surveys.formCohortId()).toBe('cohort-201');

    component.isSurveyModalOpen.set(false);
    expect(surveys.formCohortId()).toBeUndefined();
  });

  it('makes the survey mandatory and opens it by itself once its grace period is over', () => {
    expect(component.surveyOverdue()).toBe(true);
    expect(component.surveyBannerText()).toContain('obligatoria');
  });

  it('only reminds, without opening the modal, while the survey is within its grace period', () => {
    const recent = new Date(Date.now() - 24 * 60 * 60 * 1000).toISOString();
    component.isSurveyModalOpen.set(false);
    surveys.pendingResponse = of([{ ...surveys.pending, archivedAt: recent }]);

    component.checkPendingSurveys();

    expect(component.isSurveyModalOpen()).toBe(false);
    expect(component.pendingSurvey()?.surveyId).toBe('s-1');
    expect(component.surveyOverdue()).toBe(false);
    expect(component.surveyBannerText()).toContain('te quedan 4 días');
  });

  it('puts the overdue survey first and opens it, even when a recent one is listed before', () => {
    const recent = new Date(Date.now() - 24 * 60 * 60 * 1000).toISOString();
    component.isSurveyModalOpen.set(false);
    surveys.pendingResponse = of([
      { ...surveys.pending, surveyId: 's-new', cohortId: 'cohort-new', archivedAt: recent },
      surveys.pending,
    ]);

    component.checkPendingSurveys();

    expect(component.pendingSurvey()?.surveyId).toBe('s-1');
    expect(component.isSurveyModalOpen()).toBe(true);
  });

  it('names the oldest survey while none is overdue, the same one the student home picks', () => {
    const day = 24 * 60 * 60 * 1000;
    component.isSurveyModalOpen.set(false);
    surveys.pendingResponse = of([
      {
        ...surveys.pending,
        surveyId: 's-new',
        cohortId: 'cohort-new',
        archivedAt: new Date(Date.now() - day).toISOString(),
      },
      {
        ...surveys.pending,
        surveyId: 's-old',
        cohortId: 'cohort-old',
        archivedAt: new Date(Date.now() - 3 * day).toISOString(),
      },
    ]);

    component.checkPendingSurveys();

    expect(component.pendingSurvey()?.surveyId).toBe('s-old');
    expect(component.isSurveyModalOpen()).toBe(false);
  });

  it('is neutral and does not open the modal for a survey without an archive date', () => {
    component.isSurveyModalOpen.set(false);
    surveys.pendingResponse = of([{ ...surveys.pending, archivedAt: null }]);

    component.checkPendingSurveys();

    expect(component.isSurveyModalOpen()).toBe(false);
    expect(component.surveyOverdue()).toBe(false);
    expect(component.surveyBannerText()).toContain('Es anónima.');
    expect(component.surveyBannerText()).not.toContain('obligatoria');
  });

  it('shows the shared status text, never the backend detail, when the form fails to load', () => {
    surveys.formError.set(serviceDown());

    expect(component.surveyFormError()).toBe(SERVICE_DOWN);
  });

  it('submits the answers, thanks the student and checks the pending surveys again', () => {
    const success = vi.spyOn(toast, 'success');
    const refresh = vi.spyOn(surveys, 'refreshPendingSurveys').mockReturnValue(of([]));
    const answers = [{ questionId: 'q-1', selectedOption: 'EXCELENTE' }];

    component.submitSurvey(answers);

    expect(surveys.submitResponses).toHaveBeenCalledWith('cohort-201', { answers });
    expect(success).toHaveBeenCalled();
    expect(component.isSurveyModalOpen()).toBe(false);
    expect(component.surveySubmitting()).toBe(false);
    expect(refresh).toHaveBeenCalled();
  });

  it('keeps the modal open and says the service failed when the submission fails', () => {
    const error = vi.spyOn(toast, 'error');
    surveys.submitResponse = throwError(() => serviceDown());

    component.submitSurvey([{ questionId: 'q-1', selectedOption: 'EXCELENTE' }]);

    expect(error).toHaveBeenCalledWith('No pudimos enviar tu evaluación', SERVICE_DOWN);
    expect(component.isSurveyModalOpen()).toBe(true);
    expect(component.surveySubmitting()).toBe(false);
  });
});
