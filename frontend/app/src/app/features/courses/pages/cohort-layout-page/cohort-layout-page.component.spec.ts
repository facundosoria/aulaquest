import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { Component, signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, NavigationExtras, Router } from '@angular/router';
import { EMPTY, Observable, of, throwError } from 'rxjs';
import { beforeEach, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AuthService } from '../../../../core/auth/auth.service';
import { Role } from '../../../../core/models/auth.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { StudentTourState } from '../../../student-tour/student-tour.state';
import { AccountingService } from '../../../accounting/data-access/accounting.service';
import { AgentChat, AgentChatSources } from '../../data-access/agent-chat.models';
import { AgentChatService } from '../../data-access/agent-chat.service';
import { COURSE_LAST_ACCESS_KEY, lastAccessedCourseId } from '../../data-access/course-access.util';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortGitConfigResponse } from '../../data-access/cohort-git.models';
import { CohortParticipantsService } from '../../data-access/cohort-participants.service';
import { CourseCohortDetail } from '../../data-access/cohort-detail.models';
import { CourseCohortProfessorPageResponse } from '../../data-access/professor-assignment.models';
import { CohortProfessorHeaderComponent } from '../../ui/cohort-professor-header/cohort-professor-header.component';
import { CoursesService } from '../../data-access/courses.service';
import { CohortLayoutPageComponent } from './cohort-layout-page.component';

class CoursesServiceStub {
  /** The course page asks for its cohort when it has an id: nothing comes back here. */
  readonly getCohortByIdProgressively = (): Observable<never> => EMPTY;
  readonly getMyActiveCohortsResource = (): {
    value: () => undefined;
    isLoading: () => boolean;
  } => ({ value: () => undefined, isLoading: () => false });
  readonly rosterValue = signal<CourseCohortProfessorPageResponse | undefined>(undefined);
  readonly rosterLoading = signal(false);
  readonly rosterError = signal<unknown>(undefined);

  readonly rosterResource = {
    value: this.rosterValue,
    // Reads `value` through the resource so a test that spies on it is honored.
    hasValue: () => this.rosterResource.value() !== undefined,
    isLoading: this.rosterLoading,
    error: this.rosterError,
    reload: vi.fn<() => void>(),
  } as unknown as HttpResourceRef<CourseCohortProfessorPageResponse | undefined>;

  listCourseCohortProfessors = vi.fn<
    (
      courseCohortIdSignal: () => string | undefined,
    ) => HttpResourceRef<CourseCohortProfessorPageResponse | undefined>
  >(() => this.rosterResource);

  /** Git configuration of the cohort, read to decide whether the course runs practical challenges. */
  readonly gitValue = signal<CohortGitConfigResponse | undefined>(undefined);
  readonly gitResource = {
    value: this.gitValue,
    hasValue: () => this.gitResource.value() !== undefined,
    isLoading: signal(false),
    error: signal<unknown>(undefined),
    reload: vi.fn<() => void>(),
  } as unknown as HttpResourceRef<CohortGitConfigResponse | undefined>;
  getCohortGitConfigResource = vi.fn<
    (cohortId: () => string | undefined) => HttpResourceRef<CohortGitConfigResponse | undefined>
  >(() => this.gitResource);

  inviteProfessor = vi.fn<
    (courseCohortId: string, payload: { professorId: string; rol?: string }) => Observable<unknown>
  >(() => of({}));

  getProfessors = vi.fn<
    () => Observable<{ id: string; name: string; email?: string; role?: string }[]>
  >(() => of([]));
}

class CohortParticipantsServiceStub {
  updateProfessorStatus = vi.fn<
    (cohortId: string, professorId: string, body: { active: boolean }) => Observable<unknown>
  >(() => of({}));
}

describe('CohortLayoutPageComponent', () => {
  let fixture: ComponentFixture<CohortLayoutPageComponent>;
  let facade: CohortContextFacade;
  let router: Router;

  const mockCohort: CourseCohortDetail = {
    id: 'cohort-300',
    courseBaseId: 'base-1',
    courseBaseName: 'Base de Datos I',
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-07-15',
    invitationCode: 'BD-2026',
    professorRole: 'PROFESSOR',
  };

  const authStub = {
    currentUser: signal({
      id: 'prof-1',
      email: 'usuario20@example.com',
      firstName: 'Profesor',
      lastName: 'Prueba',
      role: 'teacher',
    }),
  };

  let balancesFailed = false;
  const balances = { userId: 'prof-1', courses: [] };
  const accountingStub = {
    refresh: vi.fn(),
    userAccounting: {
      hasValue: (): boolean => !balancesFailed,
      // Like a resource in error, `value()` throws when the balances failed.
      value: (): typeof balances => {
        if (balancesFailed) throw new Error('balances failed');
        return balances;
      },
    },
  };

  const can = vi.fn((_capability: string): boolean => true);

  const agentChatStub = {
    chat: (): HttpResourceRef<AgentChat | undefined> =>
      ({
        value: signal<AgentChat>({ available: true, remainingQuestions: 3, messages: [] }),
        hasValue: (): boolean => true,
        reload: vi.fn<() => void>(),
      }) as unknown as HttpResourceRef<AgentChat | undefined>,
    // The course material the agent answers from, already loaded.
    sources: (): HttpResourceRef<AgentChatSources | undefined> =>
      ({
        value: signal<AgentChatSources>({
          items: [{ id: 'doc-1', name: 'Apunte de la unidad 1', unit: 'Unidad 1' }],
        }),
        hasValue: (): boolean => true,
        status: signal('resolved'),
        error: signal(undefined),
        reload: vi.fn<() => void>(),
      }) as unknown as HttpResourceRef<AgentChatSources | undefined>,
    ask: vi.fn(),
  };

  beforeEach(async () => {
    balancesFailed = false;
    can.mockReset();
    can.mockReturnValue(true);
    await TestBed.configureTestingModule({
      imports: [CohortLayoutPageComponent],
      providers: [
        provideSpanishI18n(),
        CohortContextFacade,
        provideRouter([]),
        { provide: AuthService, useValue: authStub },
        { provide: AccountingService, useValue: accountingStub },
        { provide: PermissionsService, useValue: { can } },
        { provide: TokenStoreService, useValue: { roles: signal<Role[]>(['PROFESSOR']) } },
        { provide: CoursesService, useClass: CoursesServiceStub },
        { provide: CohortParticipantsService, useClass: CohortParticipantsServiceStub },
        { provide: AgentChatService, useValue: agentChatStub },
      ],
    }).compileComponents();

    facade = TestBed.inject(CohortContextFacade);
    router = TestBed.inject(Router);

    fixture = TestBed.createComponent(CohortLayoutPageComponent);
  });

  it('has no student stats, and does not throw, while the balances are in error', () => {
    balancesFailed = true;
    Object.defineProperty(facade, 'isStudent', { value: signal(true) });
    facade.cohort.set(mockCohort);

    const page = TestBed.createComponent(CohortLayoutPageComponent);

    expect(page.componentInstance.studentStats()).toBeNull();
  });

  it('hides from the nav the tabs whose permission the pack lacks and the ones the sidebar has', () => {
    can.mockImplementation(capability => capability === 'readCourseAttendance');

    // The professor's sidebar has no course sections any more: every tab stays in the course nav.
    expect(fixture.componentInstance.hiddenTabs()).toEqual(['general', 'parameters']);
    expect(can).toHaveBeenCalledWith('readCourseContent');
    expect(can).toHaveBeenCalledWith('configureCohortParameters');
  });

  it('hides the parameters tab when the user is a student of the cohort even with configureCohortParameters capability', () => {
    can.mockReturnValue(true);
    facade.membership.set({
      courseCohortId: 'cohort-300',
      role: 'STUDENT',
      canRead: true,
      canWrite: false,
    });
    expect(fixture.componentInstance.isStudent()).toBe(true);
    expect(fixture.componentInstance.hiddenTabs()).toContain('parameters');
  });

  it('shows the parameters tab to a read-only professor, who reads them without editing', () => {
    can.mockReturnValue(true);
    facade.membership.set({
      courseCohortId: 'cohort-300',
      role: 'PROFESSOR_READ_ONLY',
      canRead: true,
      canWrite: false,
    });
    expect(fixture.componentInstance.hiddenTabs()).not.toContain('parameters');
  });

  it('keeps the parameters tab visible for a TA (global STUDENT role but PROFESSOR cohort membership with can_write)', () => {
    can.mockReturnValue(true);
    facade.membership.set({
      courseCohortId: 'cohort-300',
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });
    expect(fixture.componentInstance.hiddenTabs()).not.toContain('parameters');
  });

  it('offers the teacher panel tab on the course capability, never on the Backoffice one', () => {
    // GIVEN only the Backoffice panel is allowed, as for an ADMIN visiting the course
    can.mockImplementation(capability => capability === 'viewTeacherPanel');

    // WHEN / THEN the tab stays hidden
    expect(fixture.componentInstance.canViewTeacherPanel()).toBe(false);

    // AND with the course capability, as for the staff of the course, it is offered
    can.mockImplementation(capability => capability === 'viewCourseTeacherPanel');
    const staff = TestBed.createComponent(CohortLayoutPageComponent);
    expect(staff.componentInstance.canViewTeacherPanel()).toBe(true);
    expect(can).toHaveBeenCalledWith('viewCourseTeacherPanel');
    expect(can).not.toHaveBeenCalledWith('viewTeacherPanel');
  });

  it('tells the student tour which course opened, so it goes on only there', async () => {
    const resumeIn = vi
      .spyOn(TestBed.inject(StudentTourState), 'resumeIn')
      .mockImplementation(() => undefined);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    facade.cohort.set(mockCohort);
    fixture.autoDetectChanges(true);
    await fixture.whenStable();

    expect(resumeIn).toHaveBeenCalledTimes(1);
    expect(resumeIn).toHaveBeenCalledWith('cohort-1');
  });

  it('renders the page loading state when loading and no cohort is present', () => {
    facade.isLoading.set(true);
    facade.cohort.set(null);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('generic-page-loading')).toBeTruthy();
    expect(
      compiled.querySelector('generic-page-loading [role="heading"][aria-level="1"]'),
    ).toBeTruthy();
  });

  it('keeps the page loading live region mounted after the load ends', () => {
    facade.isLoading.set(true);
    facade.cohort.set(null);
    fixture.detectChanges();
    const compiled = fixture.nativeElement as HTMLElement;
    const pageLoading = compiled.querySelector('generic-page-loading');

    facade.isLoading.set(false);
    facade.error.set('No se pudo conectar con el servidor');
    fixture.detectChanges();

    expect(compiled.querySelector('generic-page-loading')).toBe(pageLoading);
    expect(pageLoading?.querySelector('[role="status"]')).toBeTruthy();
    expect(pageLoading?.querySelector('[role="heading"]')).toBeNull();
  });

  it('renders an error state when the course cannot be loaded', () => {
    facade.isLoading.set(false);
    facade.cohort.set(null);
    facade.error.set('No se pudo conectar con el servidor');
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('app-error-state')).toBeTruthy();
    expect(compiled.textContent).toContain('No se pudo conectar con el servidor');
  });

  it('renders header, navigation and main outlet when cohort is loaded', () => {
    facade.isLoading.set(false);
    facade.error.set(null);
    facade.setCohort(mockCohort);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('app-cohort-professor-header')).toBeTruthy();
    expect(compiled.querySelector('app-cohort-professor-nav')).toBeTruthy();
    expect(compiled.querySelector('router-outlet')).toBeTruthy();
    expect(compiled.textContent).toContain('Base de Datos I');
  });

  it('tells the header whether the course works with GitHub, which gates the IDE download', () => {
    facade.isLoading.set(false);
    facade.error.set(null);
    facade.setCohort(mockCohort);
    fixture.detectChanges();
    expect(fixture.componentInstance.hasGitOrganization()).toBe(false);

    const courses = TestBed.inject(CoursesService) as unknown as CoursesServiceStub;
    courses.gitValue.set({
      provider: 'GITHUB',
      organization: 'tup-fi',
      configured: true,
      enabled: true,
    });
    fixture.detectChanges();

    expect(fixture.componentInstance.hasGitOrganization()).toBe(true);
    const header = fixture.debugElement.query(By.directive(CohortProfessorHeaderComponent));
    expect((header.componentInstance as CohortProfessorHeaderComponent).hasGitOrganization()).toBe(
      true,
    );
  });

  it('also offers the IDE download in a course with practical authoring enabled', () => {
    facade.isLoading.set(false);
    facade.error.set(null);
    // Students get 403 from the Git configuration endpoint, so the authoring flags stand in.
    facade.setCohort({ ...mockCohort, aiEnabled: true, authoringEnabled: true });
    fixture.detectChanges();

    expect(fixture.componentInstance.hasGitOrganization()).toBe(true);
  });

  it('explains in text that the access is read-only when the membership cannot write', () => {
    facade.setCohort(mockCohort);
    facade.setMembership({
      courseCohortId: mockCohort.id,
      role: 'PROFESSOR_READ_ONLY',
      canRead: true,
      canWrite: false,
    });
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('Acceso de solo lectura');
    expect(compiled.textContent).toContain('no modificarla');
  });

  it('explains that an archived cohort can no longer be changed (CA6)', () => {
    facade.setCohort({ ...mockCohort, status: 'ARCHIVED' });
    facade.setMembership({
      courseCohortId: mockCohort.id,
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('Curso archivado');
    expect(compiled.textContent).toContain('ya no se puede');
    expect(compiled.textContent).not.toContain('Acceso de solo lectura');
  });

  it('does not show the read-only notice when the membership can write', () => {
    facade.setCohort(mockCohort);
    facade.setMembership({
      courseCohortId: mockCohort.id,
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.textContent).not.toContain('Acceso de solo lectura');
  });

  it('does not show the read-only notice while a cohort the user can write reloads', () => {
    facade.setCohort(mockCohort);
    facade.setMembership({
      courseCohortId: mockCohort.id,
      role: 'GESTOR',
      canRead: true,
      canWrite: true,
    });
    facade.isLoading.set(true);
    fixture.detectChanges();

    expect(facade.canWrite()).toBe(false);
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.textContent).not.toContain('Acceso de solo lectura');
  });

  it('navigates back to /courses when goBack is called', () => {
    let lastNavigated: unknown[] = [];
    router.navigate = (commands: readonly unknown[]): Promise<boolean> => {
      lastNavigated = [...commands];
      return Promise.resolve(true);
    };

    const component = fixture.componentInstance;
    component.goBack();

    expect(lastNavigated).toEqual(['/courses']);
  });

  it.each([true, false])('passes the bank capability to the header: %s', allowed => {
    can.mockImplementation(capability => capability === 'readTheoreticalBank' && allowed);
    facade.isLoading.set(false);
    facade.error.set(null);
    facade.setCohort(mockCohort);
    fixture.detectChanges();

    const header = fixture.debugElement.query(By.directive(CohortProfessorHeaderComponent))
      .componentInstance as CohortProfessorHeaderComponent;

    expect(header.canOpenQuestionBank()).toBe(allowed);
    expect(
      Boolean((fixture.nativeElement as HTMLElement).querySelector('.question-bank-button')),
    ).toBe(allowed);
    expect(can).toHaveBeenCalledWith('readTheoreticalBank');
  });

  it('opens the question bank of the course from the header', () => {
    let lastNavigated: unknown[] = [];
    router.navigate = (commands: readonly unknown[]): Promise<boolean> => {
      lastNavigated = [...commands];
      return Promise.resolve(true);
    };
    facade.isLoading.set(false);
    facade.error.set(null);
    facade.setCohort(mockCohort);
    fixture.detectChanges();

    const header = fixture.debugElement.query(By.directive(CohortProfessorHeaderComponent))
      .componentInstance as CohortProfessorHeaderComponent;
    header.openQuestionBank.emit();

    expect(lastNavigated).toEqual(['/courses', 'cohort-300', 'question-bank']);
  });

  it('opens Adventure Mode (the 3D roadmap) of the cohort without going back to the list', () => {
    let lastNavigated: unknown[] = [];
    router.navigate = (commands: readonly unknown[]): Promise<boolean> => {
      lastNavigated = [...commands];
      return Promise.resolve(true);
    };

    fixture.componentInstance.openRoadmap('cohort-1');
    expect(lastNavigated).toEqual(['/roadmap/play', 'cohort-1']);

    lastNavigated = [];
    fixture.componentInstance.openRoadmap('');
    expect(lastNavigated).toEqual([]);
  });

  it('opens Adventure Mode carrying ?roadmap when present in the current URL (D-2)', () => {
    let lastNavigated: unknown[] = [];
    let lastExtras: NavigationExtras | undefined;
    vi.spyOn(router, 'url', 'get').mockReturnValue('/courses/cohort-1/general?roadmap=r-practice');
    router.navigate = (
      commands: readonly unknown[],
      extras?: NavigationExtras,
    ): Promise<boolean> => {
      lastNavigated = [...commands];
      lastExtras = extras;
      return Promise.resolve(true);
    };

    fixture.componentInstance.openRoadmap('cohort-1');
    expect(lastNavigated).toEqual(['/roadmap/play', 'cohort-1']);
    expect(lastExtras?.queryParams).toEqual({ roadmap: 'r-practice' });
  });

  describe('assignProfessor', () => {
    let coursesService: CoursesService;

    beforeEach(() => {
      coursesService = TestBed.inject(CoursesService);
      facade.setCohort({ ...mockCohort, professorRole: 'GESTOR' });
      fixture.detectChanges();
    });

    it('assigns multiple professors successfully, reloads roster, and closes modal', () => {
      const inviteSpy = vi.spyOn(coursesService, 'inviteProfessor').mockReturnValue(
        of({
          id: 'assign-1',
          courseCohortId: mockCohort.id,
          professorId: 'prof-1',
          rol: 'PROFESSOR',
          activo: true,
          createdAt: '2026-10-15T00:00:00Z',
        }),
      );
      const reloadSpy = vi.spyOn(fixture.componentInstance.rosterResource, 'reload');

      fixture.componentInstance.openAssignModal();
      fixture.componentInstance.assignProfessor({
        professorIds: ['prof-1', 'prof-2'],
        rol: 'PROFESSOR',
      });

      expect(inviteSpy).toHaveBeenCalledTimes(2);
      expect(reloadSpy).toHaveBeenCalled();
      expect(facade.participantsRefreshTrigger()).toBeGreaterThan(0);
      expect(fixture.componentInstance.isAssignModalOpen()).toBe(false);
      expect(fixture.componentInstance.selectedCandidateIds()).toEqual([]);
      expect(fixture.componentInstance.assignmentError()).toBe('');
    });

    it('handles partial failures safely: reloads roster for successful ones, keeps failed selected for retry and details error', () => {
      // A 409 on invite falls back to reactivating the professor: make that fail too.
      vi.spyOn(TestBed.inject(CohortParticipantsService), 'updateProfessorStatus').mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 409, error: { code: 'CONFLICT' } })),
      );
      vi.spyOn(coursesService, 'inviteProfessor').mockImplementation((_cohortId, req) => {
        if (req.professorId === 'prof-1') {
          return of({
            id: 'assign-1',
            courseCohortId: mockCohort.id,
            professorId: 'prof-1',
            rol: 'PROFESSOR',
            activo: true,
            createdAt: '2026-10-15T00:00:00Z',
          });
        }
        // A 409 now means "already assigned, reactivate" and succeeds, so fail with a server error.
        return throwError(
          () =>
            new HttpErrorResponse({
              status: 500,
              error: { code: 'INTERNAL_ERROR' },
            }),
        );
      });

      const reloadSpy = vi.spyOn(fixture.componentInstance.rosterResource, 'reload');

      fixture.componentInstance.openAssignModal();
      fixture.componentInstance.candidates.set([
        { id: 'prof-1', fullName: 'Profesor Uno', role: 'teacher' },
        { id: 'prof-2', fullName: 'Profesor Dos', role: 'teacher' },
      ]);

      fixture.componentInstance.assignProfessor({
        professorIds: ['prof-1', 'prof-2'],
        rol: 'PROFESSOR',
      });

      // Partial success must still reload roster to update assignedIds
      expect(reloadSpy).toHaveBeenCalled();
      expect(facade.participantsRefreshTrigger()).toBeGreaterThan(0);
      // Modal remains open so user can see and retry
      expect(fixture.componentInstance.isAssignModalOpen()).toBe(true);
      // Only the failed ID remains selected for retry
      expect(fixture.componentInstance.selectedCandidateIds()).toEqual(['prof-2']);
      // Detailed error message is displayed
      expect(fixture.componentInstance.assignmentError()).toContain('fallaron 1');
      expect(fixture.componentInstance.assignmentError()).toContain('Profesor Dos');
    });

    it('handles complete failure without roster reload and displays specific error', () => {
      vi.spyOn(coursesService, 'inviteProfessor').mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 403,
              error: { code: 'FORBIDDEN' },
            }),
        ),
      );

      const reloadSpy = vi.spyOn(fixture.componentInstance.rosterResource, 'reload');

      fixture.componentInstance.openAssignModal();
      fixture.componentInstance.assignProfessor({
        professorIds: ['prof-1'],
        rol: 'PROFESSOR',
      });

      expect(reloadSpy).not.toHaveBeenCalled();
      expect(facade.participantsRefreshTrigger()).toBe(0);
      expect(fixture.componentInstance.isAssignModalOpen()).toBe(true);
      expect(fixture.componentInstance.selectedCandidateIds()).toEqual(['prof-1']);
      expect(fixture.componentInstance.assignmentError()).toContain('No tenés permisos');
    });

    it('reactivates an inactive professor if previously assigned with activo=false', () => {
      const participantsService = TestBed.inject(CohortParticipantsService);
      const coursesStub = TestBed.inject(CoursesService) as unknown as CoursesServiceStub;
      const reactivateSpy = vi.spyOn(participantsService, 'updateProfessorStatus').mockReturnValue(
        of({
          id: 'part-inactive',
          userId: 'prof-inactive',
          email: 'usuario78@example.com',
          role: 'PROFESSOR',
          status: 'ACTIVE',
        }),
      );
      const inviteSpy = vi.spyOn(coursesService, 'inviteProfessor');

      coursesStub.rosterValue.set({
        content: [
          {
            id: 'assign-inactive',
            courseCohortId: mockCohort.id,
            professorId: 'prof-inactive',
            rol: 'PROFESSOR',
            activo: false,
            createdAt: '2026-10-15T00:00:00Z',
          },
        ],
        page: 0,
        size: 20,
        totalElements: 1,
        totalPages: 1,
      });

      expect(fixture.componentInstance.assignedIds()).toEqual([]);

      fixture.componentInstance.openAssignModal();
      fixture.componentInstance.assignProfessor({
        professorIds: ['prof-inactive'],
        rol: 'PROFESSOR',
      });

      expect(reactivateSpy).toHaveBeenCalledWith(mockCohort.id, 'assign-inactive', {
        active: true,
      });
      expect(inviteSpy).not.toHaveBeenCalled();
      expect(fixture.componentInstance.isAssignModalOpen()).toBe(false);
    });

    it('reactivates an inactive professor if invite returns 409 conflict', () => {
      const participantsService = TestBed.inject(CohortParticipantsService);
      const coursesStub = TestBed.inject(CoursesService) as unknown as CoursesServiceStub;
      const reactivateSpy = vi.spyOn(participantsService, 'updateProfessorStatus').mockReturnValue(
        of({
          id: 'part-conflict',
          userId: 'prof-conflict',
          email: 'usuario79@example.com',
          role: 'PROFESSOR',
          status: 'ACTIVE',
        }),
      );
      vi.spyOn(coursesService, 'inviteProfessor').mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 409, statusText: 'Conflict' })),
      );

      coursesStub.rosterValue.set({
        content: [],
        page: 0,
        size: 20,
        totalElements: 0,
        totalPages: 0,
      });

      fixture.componentInstance.openAssignModal();
      fixture.componentInstance.assignProfessor({
        professorIds: ['prof-conflict'],
        rol: 'PROFESSOR',
      });

      expect(reactivateSpy).toHaveBeenCalledWith(mockCohort.id, 'prof-conflict', {
        active: true,
      });
      expect(fixture.componentInstance.isAssignModalOpen()).toBe(false);
    });
  });

  describe('staff directory for the assignment modal', () => {
    let coursesService: CoursesService;
    const directory = [
      { id: 'p-1', name: 'Ana Uno', role: 'teacher' },
      { id: 's-1', name: 'Beto Dos', role: 'student' },
    ];

    beforeEach(() => {
      coursesService = TestBed.inject(CoursesService);
      facade.setCohort({ ...mockCohort, professorRole: 'GESTOR' });
      fixture.detectChanges();
    });

    it('does not read the directory until the modal is opened', async () => {
      await fixture.whenStable();

      expect(coursesService.getProfessors).not.toHaveBeenCalled();
      expect(fixture.componentInstance.candidates()).toEqual([]);
    });

    it('reads the directory on open and maps it into candidates', async () => {
      vi.mocked(coursesService.getProfessors).mockReturnValue(of(directory));

      fixture.componentInstance.openAssignModal();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(coursesService.getProfessors).toHaveBeenCalledTimes(1);
      expect(fixture.componentInstance.candidates()).toEqual([
        { id: 'p-1', fullName: 'Ana Uno', role: 'teacher' },
        { id: 's-1', fullName: 'Beto Dos', role: 'student' },
      ]);
      expect(fixture.componentInstance.professorsLoadError()).toBe('');
    });

    it('has no candidates and no error while the directory is loading', () => {
      vi.mocked(coursesService.getProfessors).mockReturnValue(new Observable());

      fixture.componentInstance.openAssignModal();
      fixture.detectChanges();

      expect(fixture.componentInstance.candidates()).toEqual([]);
      expect(fixture.componentInstance.professorsLoadError()).toBe('');
    });

    it('shows the load error and no candidates when the directory fails', async () => {
      vi.mocked(coursesService.getProfessors).mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );

      fixture.componentInstance.openAssignModal();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(fixture.componentInstance.candidates()).toEqual([]);
      expect(fixture.componentInstance.professorsLoadError()).not.toBe('');
    });

    it('reads the directory again every time the modal is reopened', async () => {
      vi.mocked(coursesService.getProfessors).mockReturnValue(of(directory));

      fixture.componentInstance.openAssignModal();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.componentInstance.closeAssignModal();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.componentInstance.openAssignModal();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(coursesService.getProfessors).toHaveBeenCalledTimes(2);
    });
  });

  describe('question bank button', () => {
    @Component({ template: '' })
    class BlankBankPageComponent {}

    async function bankOpenAt(url: string): Promise<boolean> {
      router.resetConfig([{ path: '**', component: BlankBankPageComponent }]);
      await router.navigateByUrl(url);
      const layout = TestBed.createComponent(CohortLayoutPageComponent);
      facade.isLoading.set(false);
      facade.cohort.set(mockCohort);
      layout.detectChanges();
      await layout.whenStable();
      const header = layout.debugElement.query(By.directive(CohortProfessorHeaderComponent))
        .componentInstance as CohortProfessorHeaderComponent;
      return header.questionBankOpen();
    }

    it('tells the header the bank is on screen, filters included', async () => {
      expect(await bankOpenAt('/courses/cohort-300/question-bank')).toBe(true);
      expect(await bankOpenAt('/courses/cohort-300/question-bank?type=TRUE_FALSE')).toBe(true);
      // Behind the organization prefix, as the app routes it.
      expect(await bankOpenAt('/o/tup/courses/cohort-300/question-bank')).toBe(true);
    });

    it('keeps the button anywhere else, the editor of a bank question included', async () => {
      expect(await bankOpenAt('/courses/cohort-300/general')).toBe(false);
      expect(await bankOpenAt('/courses/cohort-300/question-bank/items/new')).toBe(false);
    });
  });

  describe('student agent chat', () => {
    @Component({ template: '' })
    class BlankPageComponent {}

    async function renderAt(url: string, student: boolean): Promise<HTMLElement> {
      Object.defineProperty(facade, 'isStudent', { value: signal(student) });
      router.resetConfig([{ path: '**', component: BlankPageComponent }]);
      await router.navigateByUrl(url);
      const layout = TestBed.createComponent(CohortLayoutPageComponent);
      facade.isLoading.set(false);
      facade.cohort.set(mockCohort);
      layout.detectChanges();
      await layout.whenStable();
      return layout.nativeElement as HTMLElement;
    }

    it('mounts for a student on the course material without nesting a second <main> landmark', async () => {
      const page = await renderAt('/courses/cohort-300/general', true);

      expect(page.querySelector('app-course-agent-chat')).not.toBeNull();
      expect(page.querySelector('main')).toBeNull();
      expect(page.querySelector('.cohort-main-body')?.classList.contains('has-agent-chat')).toBe(
        true,
      );
    });

    it('is not mounted on a challenge intro', async () => {
      const page = await renderAt('/courses/cohort-300/challenges/ch-1/intro', true);

      expect(page.querySelector('app-course-agent-chat')).toBeNull();
      expect(page.querySelector('.cohort-main-body')?.classList.contains('has-agent-chat')).toBe(
        false,
      );
    });

    it('is never mounted for a teacher', async () => {
      const page = await renderAt('/courses/cohort-300/general', false);

      expect(page.querySelector('app-course-agent-chat')).toBeNull();
    });
  });

  describe('a course section shown outside the course', () => {
    @Component({ template: '' })
    class BlankSectionComponent {}

    async function renderSection(student: boolean): Promise<HTMLElement> {
      // The role of the session, not the membership, which may still be loading.
      (TestBed.inject(TokenStoreService).roles as unknown as WritableSignal<Role[]>).set([
        student ? 'STUDENT' : 'PROFESSOR',
      ]);
      router.resetConfig([
        {
          path: 'courses/:cohortId/market',
          data: { outsideCourse: true },
          children: [{ path: '**', component: BlankSectionComponent }],
        },
      ]);
      await router.navigateByUrl('/courses/cohort-300/market/catalog');
      const layout = TestBed.createComponent(CohortLayoutPageComponent);
      facade.isLoading.set(false);
      facade.cohort.set(mockCohort);
      layout.detectChanges();
      await layout.whenStable();
      return layout.nativeElement as HTMLElement;
    }

    it('drops the course header and tabs for a student; the section draws its own switcher', async () => {
      const page = await renderSection(true);

      expect(page.querySelector('app-cohort-professor-header')).toBeNull();
      expect(page.querySelector('app-cohort-professor-nav')).toBeNull();
      expect(page.querySelector('app-course-switcher')).toBeNull();
    });

    it('records the course on screen as the one opened last', async () => {
      localStorage.removeItem(COURSE_LAST_ACCESS_KEY);
      try {
        await renderSection(true);

        expect(lastAccessedCourseId()).toBe(mockCohort.id);
      } finally {
        localStorage.removeItem(COURSE_LAST_ACCESS_KEY);
      }
    });

    it('keeps the course header and tabs for a professor, who has the section as a tab', async () => {
      const page = await renderSection(false);

      expect(page.querySelector('app-cohort-professor-header')).not.toBeNull();
      expect(page.querySelector('app-cohort-professor-nav')).not.toBeNull();
      expect(page.querySelector('app-course-switcher')).toBeNull();
    });
  });

  describe("the professor's market", () => {
    @Component({ selector: 'app-blank-market', template: '' })
    class BlankMarketComponent {}

    it('keeps the course header and tabs with no second course switcher (the crumbs switch courses)', async () => {
      (TestBed.inject(TokenStoreService).roles as unknown as WritableSignal<Role[]>).set([
        'PROFESSOR',
      ]);
      router.resetConfig([
        {
          path: 'courses/:cohortId/market',
          children: [{ path: '**', component: BlankMarketComponent }],
        },
      ]);
      await router.navigateByUrl(`/courses/${mockCohort.id}/market/auctions`);
      const layout = TestBed.createComponent(CohortLayoutPageComponent);
      facade.isLoading.set(false);
      facade.cohort.set(mockCohort);
      layout.detectChanges();
      await layout.whenStable();
      const page = layout.nativeElement as HTMLElement;

      expect(page.querySelector('app-cohort-professor-header')).not.toBeNull();
      expect(page.querySelector('app-cohort-professor-nav')).not.toBeNull();
      expect(page.querySelector('app-course-switcher')).toBeNull();
    });
  });
});
