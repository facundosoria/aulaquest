import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import {
  ActivatedRoute,
  convertToParamMap,
  ParamMap,
  provideRouter,
  Router,
} from '@angular/router';
import { Observable, of, Subject, throwError } from 'rxjs';
import { expect, it, MockInstance, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  ApiError,
  ProblemDetails,
  problemSlug,
} from '../../../../core/models/problem-details.model';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortFacade } from '../../data-access/cohort.facade';
import { CohortGitConfigResponse } from '../../data-access/cohort-git.models';
import { CourseCohortDetail } from '../../data-access/cohort-detail.models';
import {
  CloneCourseCohortResult,
  CourseCohortResponse,
} from '../../data-access/course-cohort.models';
import { UpdateCohortConfigurationRequest } from '../../data-access/cohort-settings.models';
import { EnrollmentResponse, FinalAcademicStatusItem } from '../../data-access/enrollment.models';
import type { CohortRosterPageResponse } from '../../data-access/roster.models';
import { nameConflict } from '../../data-access/http-error.testing';
import { ExternalGroupsService } from '../../../notifications/data-access/services/external-groups.service';
import { RoadmapDataPort } from '../../../roadmap/data-access/roadmap/roadmap-data.port';
import { CourseRoadmapsService } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.service';
import { TheoryBankService } from '../../../challenges/theoretical-challenges/data-access/theory-bank.service';
import { ItemCategoryService } from '../../../challenges/theoretical-challenges/data-access/item-category.service';
import { CoursesService } from '../../data-access/courses.service';
import { CourseStreaksService } from '../../data-access/course-streaks.service';
import { CohortSettingsFormComponent } from '../../ui/cohort-settings-form/cohort-settings-form.component';
import { CohortSettingsPageComponent } from './cohort-settings-page.component';
import { ToastService } from '../../../../core/services/toast.service';

class ExternalGroupsServiceStub {
  watch(): {
    isLoading: ReturnType<typeof signal<boolean>>;
    error: ReturnType<typeof signal<unknown>>;
    value: ReturnType<typeof signal<undefined>>;
    hasValue: () => boolean;
  } {
    return {
      isLoading: signal(false),
      error: signal<unknown>(null),
      value: signal(undefined),
      hasValue: (): boolean => false,
    };
  }

  save = vi.fn(() => of(undefined));
  createBindCode = vi.fn(() => of({ deepLink: '', expiresAt: '' }));
}

class CoursesServiceStub {
  getCohortById = vi.fn<(id: string) => Observable<CourseCohortDetail>>();
  getCohortByIdProgressively = this.getCohortById;
  activateCourseCohort =
    vi.fn<(id: string, aiEnabled?: boolean) => Observable<CourseCohortResponse>>();
  archiveCourseCohort = vi.fn<(id: string) => Observable<CourseCohortResponse>>();
  updateCohortConfiguration =
    vi.fn<
      (id: string, payload: UpdateCohortConfigurationRequest) => Observable<CourseCohortDetail>
    >();
  deactivateCourseCohort = vi.fn<(id: string) => Observable<void>>(() => of(undefined));
  getValidatedEnrollments = vi.fn<(id: string) => Observable<EnrollmentResponse[]>>(() => of([]));
  setFinalAcademicStatuses =
    vi.fn<(id: string, items: FinalAcademicStatusItem[]) => Observable<EnrollmentResponse[]>>();
  readonly rosterValue = signal<CohortRosterPageResponse | undefined>({
    content: [],
    page: 0,
    size: 1,
    totalElements: 1,
    totalPages: 1,
  });
  readonly rosterLoading = signal(false);
  readonly rosterError = signal<unknown>(null);
  getCohortRosterResource = vi.fn(
    (): HttpResourceRef<CohortRosterPageResponse | undefined> =>
      ({
        value: this.rosterValue,
        isLoading: this.rosterLoading,
        error: this.rosterError,
        reload: vi.fn(),
      }) as unknown as HttpResourceRef<CohortRosterPageResponse | undefined>,
  );
  cloneCourseCohort = vi.fn<(id: string, payload: unknown) => Observable<CloneCourseCohortResult>>(
    () =>
      of({
        id: 'cohort-2',
        courseBaseId: 'base-1',
        status: 'DRAFT',
        startDate: '2026-08-01',
        endDate: '2026-12-01',
        cohort: {
          id: 'cohort-2',
          courseBaseId: 'base-1',
          status: 'DRAFT',
          startDate: '2026-08-01',
          endDate: '2026-12-01',
        },
        sectionIdMap: {},
        materialIdMap: {},
      }),
  );
  getInstitutionByName = vi.fn<(name: string) => Observable<{ id: string; name: string }>>(() =>
    of({ id: 'institution-1', name: 'Universidad Tecnológica Nacional' }),
  );
  getCourseBasesByInstitution = vi.fn<
    (institutionId: string) => Observable<{ id: string; name: string }[]>
  >(() => of([{ id: 'base-1', name: 'Programación IV' }]));
  getAssignableProfessors = vi.fn<() => Observable<{ id: string; name: string }[]>>(() =>
    of([{ id: 'prof-1', name: 'Prof. Paz' }]),
  );
  readonly gitValue = signal<CohortGitConfigResponse | undefined>(undefined);
  readonly gitLoading = signal(false);
  readonly gitError = signal<unknown>(null);
  getCohortGitConfigResource = vi.fn(
    (): HttpResourceRef<CohortGitConfigResponse | undefined> =>
      ({
        value: this.gitValue,
        hasValue: () => this.gitValue() !== undefined,
        isLoading: this.gitLoading,
        error: this.gitError,
        reload: vi.fn(),
      }) as unknown as HttpResourceRef<CohortGitConfigResponse | undefined>,
  );
  startCohortGithubInstallation = vi.fn();
}

const ACTIVATION_CONFLICT =
  'El curso todavía no cumple los requisitos para activarse: tiene que estar en Borrador y, si usa IA, tener la calibración aprobada.';

/** The error the interceptor hands over for a problem, with the slug it derives from the type. */
function interceptedProblem(problem: ProblemDetails): ApiError {
  return new ApiError(problem, problemSlug(problem));
}

/** Texts of the toasts on screen. */
function toastMessages(): string[] {
  return TestBed.inject(ToastService)
    .toasts()
    .map(toast => toast.message);
}

describe('CohortSettingsPageComponent', () => {
  let fixture: ComponentFixture<CohortSettingsPageComponent>;
  let component: CohortSettingsPageComponent;
  let facade: CohortContextFacade;
  let service: CoursesServiceStub;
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
  let activationResponse: Observable<CourseCohortResponse>;
  let routeCohortId: string | null = 'cohort-1';
  const activatedRouteStub = {
    snapshot: {
      get queryParamMap(): ParamMap {
        return convertToParamMap(queryParams);
      },
    },
    get pathFromRoot(): { snapshot: { paramMap: ParamMap } }[] {
      return [
        { snapshot: { paramMap: convertToParamMap({}) } },
        {
          snapshot: {
            paramMap: convertToParamMap(routeCohortId ? { cohortId: routeCohortId } : {}),
          },
        },
        { snapshot: { paramMap: convertToParamMap({}) } },
      ];
    },
  };
  let requestedCohortId = '';
  let requestedAiEnabled: boolean | undefined;
  let queryParams: Record<string, string | string[]> = {};
  const cohortList = { reload: vi.fn<() => void>() };

  const cohort: CourseCohortDetail = {
    id: 'cohort-1',
    courseBaseId: 'base-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-04-01',
    endDate: '2026-07-31',
    professorRole: 'PROFESSOR',
    settings: { displayName: 'Comisión 1', maxStudents: 40 },
  };

  function withMembership(canWrite: boolean): void {
    facade.setMembership({
      courseCohortId: cohort.id,
      role: canWrite ? 'PROFESSOR' : 'PROFESSOR_READ_ONLY',
      canRead: true,
      canWrite,
    });
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function failWith(status: number, message?: string): void {
    service.updateCohortConfiguration.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status, error: message ? { message } : null })),
    );
    component.save({ settings: { displayName: 'Otra' } });
    fixture.detectChanges();
  }

  beforeEach(async () => {
    service = new CoursesServiceStub();
    questionBank = {
      fetchAll: vi.fn(() => of([])),
      getItem: vi.fn(),
      createItem: vi.fn(),
    };
    questionCategories = {
      listForCourse: vi.fn(() => of([])),
      createForCourse: vi.fn(),
    };
    service.getCohortById.mockReturnValue(of(cohort));
    routeCohortId = 'cohort-1';
    cohortList.reload.mockClear();
    queryParams = {};

    activationResponse = of({
      id: 'cohort-1',
      courseBaseId: 'base-1',
      courseBaseName: 'Programación IV',
      status: 'ACTIVE',
      invitationCode: 'PIV-2026',
      startDate: '2026-03-01',
      endDate: '2026-07-15',
    });
    service.activateCourseCohort.mockImplementation((cohortId: string, aiEnabled?: boolean) => {
      requestedCohortId = cohortId;
      requestedAiEnabled = aiEnabled;
      return activationResponse;
    });

    await TestBed.configureTestingModule({
      imports: [CohortSettingsPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: activatedRouteStub },
        CohortContextFacade,
        { provide: CoursesService, useValue: service },
        { provide: RoadmapDataPort, useValue: {} },
        { provide: CourseRoadmapsService, useValue: { create: vi.fn(() => of({})) } },
        { provide: TheoryBankService, useValue: questionBank },
        { provide: ItemCategoryService, useValue: questionCategories },
        { provide: CohortFacade, useValue: cohortList },
        { provide: ExternalGroupsService, useClass: ExternalGroupsServiceStub },
        {
          provide: CourseStreaksService,
          useValue: {
            settingsResource: (): object => ({
              hasValue: (): boolean => false,
              value: (): undefined => undefined,
              error: (): null => null,
              isLoading: (): boolean => false,
              reload: vi.fn(),
            }),
          },
        },
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);

    facade = TestBed.inject(CohortContextFacade);
    facade.setCohort(cohort);
    withMembership(true);

    fixture = TestBed.createComponent(CohortSettingsPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('shows the editable form prefilled with the cohort configuration', () => {
    expect(text()).toContain('Administrá las opciones generales del curso.');
    expect(component.readOnlyReason()).toBe('');
    expect(component.settings().displayName).toBe('Comisión 1');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-cohort-settings-form'),
    ).toBeTruthy();
  });

  describe('subject', () => {
    function form(): CohortSettingsFormComponent {
      return fixture.debugElement.query(By.directive(CohortSettingsFormComponent))
        .componentInstance as CohortSettingsFormComponent;
    }

    function recreate(): void {
      fixture = TestBed.createComponent(CohortSettingsPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
    }

    it('hands the active subjects and the current one to the form', async () => {
      await fixture.whenStable();
      fixture.detectChanges();

      expect(service.getInstitutionByName).toHaveBeenCalledWith(
        'Universidad Tecnológica Nacional',
        { quiet: true },
      );
      expect(service.getCourseBasesByInstitution).toHaveBeenCalledWith('institution-1', {
        quiet: true,
      });
      expect(form().initialCourseBaseId()).toBe('base-1');
      expect(form().courseBases()).toEqual([{ id: 'base-1', name: 'Programación IV' }]);
      expect(form().courseBasesUnavailable()).toBe(false);
    });

    it('does not read the subjects while the course is read only', async () => {
      service.getCourseBasesByInstitution.mockClear();
      service.getInstitutionByName.mockClear();
      withMembership(false);
      recreate();
      await fixture.whenStable();

      expect(service.getInstitutionByName).not.toHaveBeenCalled();
      expect(service.getCourseBasesByInstitution).not.toHaveBeenCalled();
      expect(component.subjects()).toEqual([]);
    });

    it('tells the form when the subjects could not be read', async () => {
      service.getCourseBasesByInstitution.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );
      recreate();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(form().courseBasesUnavailable()).toBe(true);
      expect(form().subjectOptions()).toEqual([{ value: 'base-1', label: 'Programación IV' }]);
    });

    it('reads the subjects again when the form retries', async () => {
      service.getCourseBasesByInstitution.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );
      recreate();
      await fixture.whenStable();
      fixture.detectChanges();
      expect(form().courseBasesUnavailable()).toBe(true);

      form().subjectsRetry.emit();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(form().courseBasesUnavailable()).toBe(false);
      expect(form().courseBases()).toEqual([{ id: 'base-1', name: 'Programación IV' }]);
    });

    it('tells the form while the subjects are being read', async () => {
      const pending = new Subject<{ id: string; name: string }[]>();
      service.getCourseBasesByInstitution.mockReturnValueOnce(pending.asObservable());
      recreate();
      fixture.detectChanges();

      expect(form().courseBasesLoading()).toBe(true);

      pending.next([]);
      pending.complete();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(form().courseBasesLoading()).toBe(false);
    });

    it('moves the course to the new subject and shows its name right away', () => {
      const moved = { ...cohort, courseBaseId: 'base-2', courseBaseName: 'Inglés I' };
      service.updateCohortConfiguration.mockReturnValueOnce(of(moved));
      service.getCohortById.mockReturnValueOnce(of(moved));

      component.save({ courseBaseId: 'base-2' });

      expect(service.updateCohortConfiguration).toHaveBeenCalledWith('cohort-1', {
        courseBaseId: 'base-2',
      });
      expect(facade.cohort()?.courseBaseId).toBe('base-2');
      expect(facade.cohort()?.courseBaseName).toBe('Inglés I');
      expect(facade.cohort()?.professorRole).toBe('PROFESSOR');
      expect(cohortList.reload).toHaveBeenCalled();
      expect(component.saveSuccess()).toBe(true);
    });

    it('explains that the chosen subject is no longer available', () => {
      service.updateCohortConfiguration.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 404,
              error: { status: 404, code: 'COURSE_BASE_NOT_FOUND' },
            }),
        ),
      );

      component.save({ courseBaseId: 'base-gone' });
      fixture.detectChanges();

      expect(component.saveError()).toBe(
        'La materia elegida ya no está disponible: puede que la hayan dado de baja. Elegí otra.',
      );
      expect(facade.cohort()?.courseBaseId).toBe('base-1');
    });
  });

  it('shows the activate button only while the cohort is a draft', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const activateButton = (): Element | null =>
      [...compiled.querySelectorAll('generic-button')].find(b =>
        b.textContent?.includes('Activar curso'),
      ) ?? null;

    expect(activateButton()).toBeNull();

    facade.setCohort({ ...cohort, status: 'DRAFT' });
    fixture.detectChanges();

    expect(activateButton()).toBeTruthy();
  });

  it('lists pending changes as a missing requirement only once activation is requested', () => {
    facade.setCohort({
      ...cohort,
      status: 'DRAFT',
      professorRole: 'GESTOR',
      calibrationStatus: 'APPROVED',
    });
    fixture.detectChanges();
    const form = fixture.debugElement.query(By.directive(CohortSettingsFormComponent))
      .componentInstance as CohortSettingsFormComponent;

    form.displayName.set('Edited course');
    fixture.detectChanges();

    expect(component.hasUnsavedChanges()).toBe(true);
    expect(component.activationDisabled()).toBe(false);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-course-tab-header')?.textContent,
    ).not.toContain('cambios sin guardar');

    component.openConfirmation();
    fixture.detectChanges();

    expect(component.savedRequirement()).toBe('unmet');
    expect(component.confirmActivationDisabled()).toBe(true);

    form.discard();
    fixture.detectChanges();

    expect(component.savedRequirement()).toBe('met');
    expect(component.confirmActivationDisabled()).toBe(false);
  });

  describe('activation requirements', () => {
    function openActivation(overrides: Partial<CourseCohortDetail> = {}): void {
      facade.setCohort({
        ...cohort,
        status: 'DRAFT',
        professorRole: 'GESTOR',
        calibrationStatus: 'APPROVED',
        ...overrides,
      });
      component.openConfirmation();
      fixture.detectChanges();
    }

    function states(): (string | null)[] {
      return Array.from(document.querySelectorAll('.activation-requirements .requirement')).map(
        item => item.getAttribute('data-state'),
      );
    }

    it('checks every requirement and lets the activation be confirmed', () => {
      openActivation();

      expect(states()).toEqual(['met', 'met']);
      expect(component.confirmActivationDisabled()).toBe(false);
    });

    it('marks a pending calibration as missing when the cohort uses AI', () => {
      openActivation({ calibrationStatus: 'PENDING' });

      expect(states()).toEqual(['met', 'unmet']);
      expect(component.confirmActivationDisabled()).toBe(true);
    });

    it('leaves the calibration out when the cohort does not use AI', () => {
      openActivation({ calibrationStatus: 'PENDING', aiEnabled: false });

      expect(states()).toEqual(['met']);
      expect(component.confirmActivationDisabled()).toBe(false);
    });
  });

  describe('refreshing the course on entry', () => {
    const draft: CourseCohortDetail = {
      ...cohort,
      status: 'DRAFT',
      professorRole: 'GESTOR',
      aiEnabled: true,
      calibrationStatus: 'PENDING',
    };

    function openAnotherInstance(): void {
      fixture.destroy();
      service.getCohortById.mockClear();
      fixture = TestBed.createComponent(CohortSettingsPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
    }

    it('rereads the course and reflects a calibration activated elsewhere', () => {
      facade.setCohort(draft);
      const response = new Subject<CourseCohortDetail>();
      service.getCohortById.mockReturnValueOnce(response.asObservable());

      openAnotherInstance();
      component.openConfirmation();
      fixture.detectChanges();

      expect(service.getCohortById).toHaveBeenCalledExactlyOnceWith('cohort-1', { quiet: true });
      expect(component.calibrationRequirement()).toBe('checking');
      expect(component.confirmActivationDisabled()).toBe(true);

      response.next({ ...draft, calibrationStatus: 'APPROVED' });
      response.complete();
      fixture.detectChanges();

      expect(component.calibrationRequirement()).toBe('met');
      expect(component.confirmActivationDisabled()).toBe(false);
    });

    it('leaves the initial request to the layout when the context is empty', () => {
      facade.setCohort(null);

      openAnotherInstance();

      expect(service.getCohortById).not.toHaveBeenCalled();
    });

    it('does not reread a different cached course than the one in the URL', () => {
      facade.setCohort({ ...draft, id: 'cohort-9' });

      openAnotherInstance();

      expect(service.getCohortById).not.toHaveBeenCalled();
    });

    it('does not refresh without a cohort id in the route', () => {
      routeCohortId = null;

      openAnotherInstance();

      expect(service.getCohortById).not.toHaveBeenCalled();
    });

    it('does not flash the AI warning while the course is being reread', () => {
      facade.setCohort(draft);
      const response = new Subject<CourseCohortDetail>();
      service.getCohortById.mockReturnValueOnce(response.asObservable());

      openAnotherInstance();

      expect(text()).not.toContain('Sin una calibración aprobada');

      response.next(draft);
      response.complete();
      fixture.detectChanges();
    });

    it('explains the pending check in the modal and keeps confirmation disabled', () => {
      // Even a cached approval must not allow confirmation while it is being refreshed.
      facade.setCohort({ ...draft, calibrationStatus: 'APPROVED' });
      component.openConfirmation();
      const response = new Subject<CourseCohortDetail>();
      service.getCohortById.mockReturnValueOnce(response.asObservable());
      facade.reload();
      fixture.detectChanges();

      const requirement = document.querySelector(
        '.activation-requirements .requirement[data-state="checking"]',
      );
      expect(requirement?.querySelector('.requirement-note')?.textContent).toContain('Verificando');
      expect(requirement?.querySelector('.tpi-sr-only')?.textContent).toContain('Verificando');
      const confirm = [...document.querySelectorAll<HTMLButtonElement>('button')].find(button =>
        button.textContent?.includes('Confirmar activación'),
      );
      expect(confirm?.disabled).toBe(true);
      response.complete();
    });

    it.each(['PENDING', 'REJECTED'] as const)(
      'blocks activation when the refreshed calibration is %s',
      calibrationStatus => {
        facade.setCohort({ ...draft, calibrationStatus: 'APPROVED' });
        service.getCohortById.mockReturnValueOnce(of({ ...draft, calibrationStatus }));

        openAnotherInstance();
        component.openConfirmation();
        fixture.detectChanges();

        expect(component.calibrationRequirement()).toBe('unmet');
        expect(component.confirmActivationDisabled()).toBe(true);
      },
    );
  });

  it('shows the activation requirements in the confirmation, not on the page', () => {
    facade.setCohort({ ...cohort, status: 'DRAFT', professorRole: 'GESTOR' });
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;

    expect(page.querySelector('.activation-copy')).toBeNull();
    expect(page.querySelector('.activation-requirements')).toBeNull();

    component.openConfirmation();
    fixture.detectChanges();

    expect(document.querySelector('.activation-copy')?.textContent).toContain(
      'Al activar el curso se generará el código de invitación',
    );
    const requirements = document.querySelector('.activation-requirements')?.textContent ?? '';
    expect(requirements).toContain('La configuración no tiene cambios sin guardar.');
    expect(requirements).not.toContain('padrón');
  });

  it('keeps activate in the header and clone under its "Más acciones" menu', () => {
    facade.setCohort({ ...cohort, status: 'DRAFT' });
    fixture.detectChanges();
    const header = (fixture.nativeElement as HTMLElement).querySelector('app-course-tab-header')!;

    expect(header.textContent).toContain('Activar curso');
    expect(header.textContent).toContain('Más acciones');
    expect(component.headerMenuItems().map(item => item.label)).toEqual(['Clonar curso']);
  });

  it('projects integrations and destructive actions and leaves AI in its own area', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const section = (id: string): Element =>
      compiled.querySelector(`app-cohort-settings-section[data-section="${id}"]`)!;

    // The external groups moved to the invitation centre of the notifications page.
    expect(section('integrations').querySelector('app-external-groups-panel')).toBeNull();
    // Notifications retired the course alert rules, so their card is gone.
    expect(section('integrations').querySelector('app-course-alert-rules')).toBeNull();
    expect(section('integrations').querySelector('app-cohort-git-integration')).toBeTruthy();
    expect(compiled.querySelector('app-cohort-settings-section[data-section="ai"]')).toBeNull();
    expect(section('danger').querySelector('app-cohort-archive-card')).toBeTruthy();
    expect(section('danger').textContent).toContain('Dar de baja este curso');
  });

  function withQuery(
    params: Record<string, string | string[]>,
  ): ComponentFixture<CohortSettingsPageComponent> {
    queryParams = params;
    const created = TestBed.createComponent(CohortSettingsPageComponent);
    created.detectChanges();
    return created;
  }

  it('shows the linked result from the callback and removes only the callback params', () => {
    const created = withQuery({
      git: 'linked',
      code: 'callback-code',
      utm: 'challenge',
      tag: ['a', 'b'],
    });

    expect(created.componentInstance.gitLinkResult()).toEqual({ status: 'linked' });
    const extras = vi.mocked(router.navigate).mock.calls[0]?.[1];
    expect(extras?.queryParams).toEqual({ utm: 'challenge', tag: ['a', 'b'] });
    expect(extras?.replaceUrl).toBe(true);
    expect(extras?.preserveFragment).toBe(true);
  });

  it('shows the cancelled and error results from the callback', () => {
    expect(withQuery({ git: 'cancelled' }).componentInstance.gitLinkResult()).toEqual({
      status: 'cancelled',
    });
    expect(
      withQuery({ git: 'error', code: 'github_unavailable' }).componentInstance.gitLinkResult(),
    ).toEqual({ status: 'error', code: 'github_unavailable' });
  });

  it('ignores an unknown callback status', () => {
    expect(withQuery({ git: 'something-else' }).componentInstance.gitLinkResult()).toBeNull();
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('leaves an unrelated code parameter untouched without a Git callback', () => {
    const created = withQuery({ code: 'unrelated-code', tag: ['a', 'b'] });

    expect(created.componentInstance.gitLinkResult()).toBeNull();
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('starts the GitHub App installation and redirects in the same tab', () => {
    const redirectUrl = 'https://github.com/apps/piv/installations/new';
    service.startCohortGithubInstallation.mockReturnValue(
      of({ flowId: 'flow-1', redirectUrl, expiresAt: '2026-10-22T12:00:00Z' }),
    );
    const redirect = vi.spyOn(component, 'redirect').mockImplementation(() => undefined);

    component.startGitLink('cohort-1');

    expect(service.startCohortGithubInstallation).toHaveBeenCalledWith('cohort-1');
    expect(redirect).toHaveBeenCalledWith(redirectUrl);
    expect(component.gitLinking()).toBe(true);
  });

  it('explains a forbidden installation start without leaving the screen', () => {
    service.startCohortGithubInstallation.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 403 })),
    );
    const redirect = vi.spyOn(component, 'redirect').mockImplementation(() => undefined);

    component.startGitLink('cohort-1');

    expect(redirect).not.toHaveBeenCalled();
    expect(component.gitLinking()).toBe(false);
    expect(component.gitLinkError()).toBe('courses.settingsForm.gitStartErrors.forbidden');
  });

  it('feeds the integrations summary from the canonical Git state', async () => {
    service.gitValue.set({
      provider: 'GITHUB',
      organization: 'utn-frc-piv-2026',
      configured: true,
      enabled: true,
    });
    fixture.detectChanges();
    await fixture.whenStable();
    const form = fixture.debugElement.query(By.directive(CohortSettingsFormComponent))
      .componentInstance as CohortSettingsFormComponent;

    expect(component.gitConnected()).toBe(true);
    expect(form.gitConnected()).toBe(true);
  });

  it('counts the external groups that are ready in the integrations summary', () => {
    const groups = TestBed.inject(ExternalGroupsService) as unknown as {
      watch: () => unknown;
    };
    vi.spyOn(groups, 'watch').mockReturnValue({
      isLoading: signal(false),
      error: signal<unknown>(null),
      hasValue: () => true,
      value: signal({
        telegram_ready: true,
        telegram_join_url: 'https://t.me/+abc',
        discord_ready: true,
        discord_join_url: 'https://discord.gg/abc',
      }),
      reload: vi.fn(),
    });
    const withGroups = TestBed.createComponent(CohortSettingsPageComponent);
    withGroups.detectChanges();

    expect(withGroups.componentInstance.connectedGroups()).toBe(2);
  });

  it('counts no groups, and does not break, when reading them is forbidden', () => {
    const groups = TestBed.inject(ExternalGroupsService) as unknown as {
      watch: () => unknown;
    };
    vi.spyOn(groups, 'watch').mockReturnValue({
      isLoading: signal(false),
      error: signal<unknown>({ status: 403 }),
      hasValue: () => false,
      // Like an Angular resource in error, which throws when its value is read.
      value: () => {
        throw new Error('The resource is in error');
      },
      reload: vi.fn(),
    });
    const forbidden = TestBed.createComponent(CohortSettingsPageComponent);
    forbidden.detectChanges();

    expect(forbidden.componentInstance.connectedGroups()).toBe(0);
  });

  it('shows only the settings form, with the parameters in their own nav tab', () => {
    const compiled = fixture.nativeElement as HTMLElement;

    expect(compiled.querySelector('generic-tabs')).toBeNull();
    expect(compiled.querySelector('[role="tabpanel"]')).toBeNull();
    expect(compiled.querySelector('app-cohort-parameters-editor')).toBeNull();
    expect(compiled.querySelector('app-cohort-settings-form')).toBeTruthy();
    expect(text()).not.toContain('Parámetros del curso');
  });

  it('saves the changes and reflects them in the cohort context', () => {
    const updated: CourseCohortDetail = {
      ...cohort,
      professorRole: undefined,
      endDate: '2026-08-15',
      settings: { displayName: 'Comisión 2', maxStudents: 40 },
    };
    service.updateCohortConfiguration.mockReturnValueOnce(of(updated));

    component.save({ endDate: '2026-08-15', settings: { displayName: 'Comisión 2' } });
    fixture.detectChanges();

    expect(service.updateCohortConfiguration).toHaveBeenCalledWith('cohort-1', {
      endDate: '2026-08-15',
      settings: { displayName: 'Comisión 2' },
    });
    expect(facade.cohort()?.settings).toEqual({ displayName: 'Comisión 2', maxStudents: 40 });
    expect(facade.cohort()?.endDate).toBe('2026-08-15');
    expect(facade.cohort()?.professorRole).toBe('PROFESSOR');
    expect(cohortList.reload).toHaveBeenCalled();
    expect(text()).toContain('Cambios guardados');
    expect(component.isSaving()).toBe(false);
  });

  it('explains that an archived cohort cannot be edited and does not save', () => {
    facade.setCohort({ ...cohort, status: 'ARCHIVED' });
    fixture.detectChanges();

    component.save({ settings: { displayName: 'Otra' } });

    expect(component.readOnlyReason()).toContain('El curso está archivado');
    expect(service.updateCohortConfiguration).not.toHaveBeenCalled();
  });

  it('shows the configuration read-only to a professor without write access', () => {
    withMembership(false);
    fixture.detectChanges();

    component.save({ settings: { displayName: 'Otra' } });

    expect(component.readOnlyReason()).toContain('Tenés acceso de solo lectura');
    expect(service.updateCohortConfiguration).not.toHaveBeenCalled();
  });

  it('maps each backend error to a message the user can act on', () => {
    failWith(409);
    expect(component.saveError()).toBe('El curso está archivado y ya no se puede modificar.');

    failWith(403);
    expect(component.saveError()).toBe('No tenés permiso para modificar este curso.');

    failWith(400);
    expect(component.saveError()).toBe(
      'Revisá los datos ingresados: alguno tiene un formato inválido.',
    );

    failWith(503);
    expect(component.saveError()).toBe(
      'No pudimos guardar la configuración y los cambios siguen sin guardar. Esperá unos segundos y volvé a intentar.',
    );
    expect(text()).toContain('No se guardaron los cambios');
    expect(component.saveSuccess()).toBe(false);
    expect(cohortList.reload).not.toHaveBeenCalled();
  });

  it('explains that the new display name is already used by another cohort', () => {
    service.updateCohortConfiguration.mockReturnValueOnce(
      throwError(() => nameConflict('course-cohort-name-taken')),
    );
    component.save({ settings: { displayName: 'Otra' } });
    fixture.detectChanges();

    expect(component.saveError()).toBe('Ya existe un curso con ese nombre. Elegí otro nombre.');
  });

  it('reads the status of the problem the interceptor hands over', () => {
    service.updateCohortConfiguration.mockReturnValueOnce(
      throwError(
        () => new ApiError({ ...nameConflict('access-denied').problem, status: 403 }, null),
      ),
    );
    component.save({ settings: { displayName: 'Otra' } });
    fixture.detectChanges();

    expect(component.saveError()).toBe('No tenés permiso para modificar este curso.');
  });

  it('explains the enrollment rules rejected by the backend', () => {
    failWith(409, 'maxStudents must not be below the 30 students already enrolled');
    expect(component.saveError()).toBe(
      'El cupo no puede ser menor que la cantidad de alumnos que ya están inscriptos o esperando aprobación.',
    );

    failWith(400, 'enrollmentDeadline must not be after endDate');
    expect(component.saveError()).toBe(
      'Revisá el período de inscripción: tiene que cerrar después de abrir y antes del fin de la cursada.',
    );
  });

  it('enables activation for a manager when the cohort is a draft', () => {
    facade.setCohort({
      ...cohort,
      status: 'DRAFT',
      professorRole: 'GESTOR',
      calibrationStatus: 'APPROVED',
    });
    facade.setMembership({
      courseCohortId: cohort.id,
      role: 'GESTOR',
      canRead: true,
      canWrite: true,
    });
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    const button = [...compiled.querySelectorAll<HTMLElement>('generic-button')].find(b =>
      b.textContent?.includes('Activar curso'),
    )!;

    expect(component.activationDisabled()).toBe(false);
    expect(button.textContent).toContain('Activar curso');
  });

  it('activates the current cohort and updates its state', () => {
    facade.setCohort({
      ...cohort,
      status: 'DRAFT',
      professorRole: 'GESTOR',
      calibrationStatus: 'APPROVED',
    });
    facade.setMembership({
      courseCohortId: cohort.id,
      role: 'GESTOR',
      canRead: true,
      canWrite: true,
    });

    component.openConfirmation();
    component.activateCohort();

    expect(requestedCohortId).toBe('cohort-1');
    expect(facade.cohort()?.status).toBe('ACTIVE');
    expect(facade.cohort()?.invitationCode).toBe('PIV-2026');
    expect(toastMessages().join(' ')).toContain('quedó activ');
    expect(component.isConfirmationOpen()).toBe(false);
  });

  describe('when the activation times out', () => {
    const gatewayTimeout = (): Observable<CourseCohortResponse> =>
      throwError(
        () =>
          new ApiError(
            { type: 'about:blank', status: 503, code: 'SERVICE_UNAVAILABLE' } as ProblemDetails,
            'service-unavailable',
          ),
      );

    beforeEach(() => {
      facade.setCohort({
        ...cohort,
        status: 'DRAFT',
        professorRole: 'GESTOR',
        calibrationStatus: 'APPROVED',
      });
      facade.setMembership({
        courseCohortId: cohort.id,
        role: 'GESTOR',
        canRead: true,
        canWrite: true,
      });
      activationResponse = gatewayTimeout();
      // The page reads the cohort when it opens: count only the reads the activation makes.
      service.getCohortById.mockClear();
    });

    it('reads the cohort again and shows the success when it did become active', () => {
      service.getCohortById.mockReturnValueOnce(
        of({ ...cohort, status: 'ACTIVE', invitationCode: 'PIV-2026' }),
      );

      component.openConfirmation();
      component.activateCohort();

      expect(service.activateCourseCohort).toHaveBeenCalledTimes(1);
      expect(service.getCohortById).toHaveBeenCalledWith('cohort-1', { quiet: true });
      expect(facade.cohort()?.status).toBe('ACTIVE');
      expect(facade.cohort()?.invitationCode).toBe('PIV-2026');
      expect(toastMessages().join(' ')).toContain('quedó activ');
      expect(component.errorMessage()).toBe('');
      expect(component.isActivating()).toBe(false);
    });

    it('shows the error when the cohort is still a draft', () => {
      service.getCohortById.mockReturnValueOnce(of({ ...cohort, status: 'DRAFT' }));

      component.openConfirmation();
      component.activateCohort();

      expect(service.activateCourseCohort).toHaveBeenCalledTimes(1);
      expect(facade.cohort()?.status).toBe('DRAFT');
      expect(toastMessages()).toEqual([]);
      expect(component.errorMessage()).not.toBe('');
    });

    it('shows the error when the cohort cannot be read again either', () => {
      service.getCohortById.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 503 })),
      );

      component.openConfirmation();
      component.activateCohort();

      expect(toastMessages()).toEqual([]);
      expect(component.errorMessage()).not.toBe('');
    });

    it('does not read the cohort again after a plain rejection', () => {
      activationResponse = throwError(() => new HttpErrorResponse({ status: 409, error: null }));

      component.openConfirmation();
      component.activateCohort();

      expect(service.getCohortById).not.toHaveBeenCalled();
      expect(component.errorMessage()).not.toBe('');
    });
  });

  it('explains the activation requirements when the backend refuses it', () => {
    facade.setCohort({
      ...cohort,
      status: 'DRAFT',
      professorRole: 'GESTOR',
      calibrationStatus: 'APPROVED',
    });
    facade.setMembership({
      courseCohortId: cohort.id,
      role: 'GESTOR',
      canRead: true,
      canWrite: true,
    });

    // What tpi-course answers today: the generic CONFLICT code with an English detail.
    activationResponse = throwError(() =>
      interceptedProblem({
        type: 'https://tpi.utn.frc/errors/conflict',
        title: 'Conflict',
        status: 409,
        detail: 'Course Cohort calibration must be APPROVED',
        instance: '/course/course-cohorts/cohort-1/activate',
        requestId: 'req-1',
        code: 'CONFLICT',
        params: {},
      }),
    );

    component.openConfirmation();
    component.activateCohort();

    expect(component.errorMessage()).toBe(ACTIVATION_CONFLICT);
    expect(component.errorMessage()).not.toContain('APPROVED');
  });

  it('explains a refused activation without permission', () => {
    facade.setCohort({ ...cohort, status: 'DRAFT', professorRole: 'GESTOR' });
    facade.setMembership({
      courseCohortId: cohort.id,
      role: 'GESTOR',
      canRead: true,
      canWrite: true,
    });
    activationResponse = throwError(() =>
      interceptedProblem({
        type: 'https://tpi.utn.frc/errors/access-denied',
        title: 'Forbidden',
        status: 403,
        detail: 'User is not allowed to manage Course Cohort cohort-1',
        instance: '/course/course-cohorts/cohort-1/activate',
        requestId: 'req-1',
        code: 'FORBIDDEN',
        params: {},
      }),
    );

    component.openConfirmation();
    component.activateCohort();

    expect(component.errorMessage()).toBe(
      'No tenés permisos para activar este curso. La operación está reservada al Gestor y a los profesores con permiso de edición.',
    );
  });

  it('never matches the English text of a response that is not a problem', () => {
    facade.setCohort({
      ...cohort,
      status: 'DRAFT',
      professorRole: 'GESTOR',
      calibrationStatus: 'APPROVED',
    });
    facade.setMembership({
      courseCohortId: cohort.id,
      role: 'GESTOR',
      canRead: true,
      canWrite: true,
    });

    activationResponse = throwError(
      () =>
        new HttpErrorResponse({
          status: 409,
          error: { message: 'Course Cohort requires at least one active roster entry' },
        }),
    );

    component.openConfirmation();
    component.activateCohort();

    expect(component.errorMessage()).toBe(ACTIVATION_CONFLICT);
  });

  it('enables activation for a professor with write access', () => {
    facade.setCohort({ ...cohort, status: 'DRAFT', professorRole: 'PROFESSOR' });
    facade.setMembership({
      courseCohortId: cohort.id,
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });
    fixture.detectChanges();

    expect(component.activationDisabled()).toBe(false);
  });

  it('disables activation for a read-only professor', () => {
    facade.setCohort({ ...cohort, status: 'DRAFT', professorRole: 'PROFESSOR_READ_ONLY' });
    withMembership(false);
    fixture.detectChanges();

    expect(component.activationDisabled()).toBe(true);
    expect(text()).toContain('Solo el Gestor o un profesor con permiso de edición');
  });

  it('tells in the activation confirmation whether the cohort will use AI', () => {
    const copy = (): string => document.querySelector('.activation-copy')?.textContent ?? '';
    facade.setCohort({ ...cohort, status: 'DRAFT', professorRole: 'GESTOR' });
    component.openConfirmation();
    fixture.detectChanges();

    expect(copy()).toContain('con el uso de IA habilitado');

    facade.setCohort({ ...cohort, status: 'DRAFT', professorRole: 'GESTOR', aiEnabled: false });
    fixture.detectChanges();

    expect(copy()).toContain('sin uso de IA');
  });

  it('names the cohort, not its subject, in the activation question', () => {
    facade.setCohort({ ...cohort, status: 'DRAFT', professorRole: 'GESTOR' });
    component.openConfirmation();
    fixture.detectChanges();

    const question = [...document.querySelectorAll('[role="alertdialog"] .modal-message')].find(
      node => node.textContent?.includes('querés activar'),
    );
    expect(question?.querySelector('strong')?.textContent?.trim()).toBe('Comisión 1');
  });

  it('lists the calibration as a requirement only when the cohort uses AI', () => {
    const requirements = (): string =>
      document.querySelector('.activation-requirements')?.textContent ?? '';
    facade.setCohort({ ...cohort, status: 'DRAFT', professorRole: 'GESTOR' });
    component.openConfirmation();
    fixture.detectChanges();

    expect(requirements()).toContain('La calibración de la IA debe estar aprobada.');

    facade.setCohort({ ...cohort, status: 'DRAFT', aiEnabled: false });
    fixture.detectChanges();

    expect(requirements()).toContain('La configuración no tiene cambios sin guardar.');
    expect(requirements()).not.toContain('calibración');
  });

  it('activates with AI enabled by default', () => {
    facade.setCohort({
      ...cohort,
      status: 'DRAFT',
      professorRole: 'GESTOR',
      calibrationStatus: 'APPROVED',
    });
    facade.setMembership({
      courseCohortId: cohort.id,
      role: 'GESTOR',
      canRead: true,
      canWrite: true,
    });

    component.openConfirmation();
    component.activateCohort();

    expect(requestedAiEnabled).toBe(true);
  });

  it('activates without AI when the cohort has AI turned off', () => {
    facade.setCohort({
      ...cohort,
      status: 'DRAFT',
      professorRole: 'GESTOR',
      aiEnabled: false,
    });
    facade.setMembership({
      courseCohortId: cohort.id,
      role: 'GESTOR',
      canRead: true,
      canWrite: true,
    });

    component.openConfirmation();
    component.activateCohort();

    expect(requestedCohortId).toBe('cohort-1');
    expect(requestedAiEnabled).toBe(false);
  });

  it('preserves a pending AI request when activating the cohort', () => {
    facade.setCohort({
      ...cohort,
      status: 'DRAFT',
      professorRole: 'GESTOR',
      aiEnabled: false,
      calibrationStatus: 'PENDING',
      aiRequestedAt: '2026-10-24T05:20:15Z',
    });
    requestedAiEnabled = true;
    component.openConfirmation();
    component.activateCohort();
    expect(requestedCohortId).toBe('cohort-1');
    expect(requestedAiEnabled).toBeUndefined();
  });

  it('saves the AI usage together with the rest of the configuration', () => {
    service.updateCohortConfiguration.mockReturnValueOnce(of({ ...cohort, aiEnabled: false }));

    component.save({ aiEnabled: false });
    fixture.detectChanges();

    expect(service.updateCohortConfiguration).toHaveBeenCalledWith('cohort-1', {
      aiEnabled: false,
    });
    expect(facade.cohort()?.aiEnabled).toBe(false);
  });

  it('preserves AI and authoring preferences when saving other settings', () => {
    facade.setCohort({ ...cohort, aiEnabled: false, authoringEnabled: true });
    fixture.detectChanges();
    service.updateCohortConfiguration.mockReturnValueOnce(
      of({
        ...cohort,
        aiEnabled: false,
        authoringEnabled: true,
        settings: { displayName: 'Edited course' },
      }),
    );
    component.save({ settings: { displayName: 'Edited course' } });
    fixture.detectChanges();
    expect(service.updateCohortConfiguration).toHaveBeenCalledWith('cohort-1', {
      settings: { displayName: 'Edited course' },
    });
    expect(facade.cohort()?.authoringEnabled).toBe(true);
    expect(facade.cohort()?.aiEnabled).toBe(false);
  });

  it('saves AI and authoring together when both change', () => {
    service.updateCohortConfiguration.mockReturnValueOnce(
      of({ ...cohort, aiEnabled: true, authoringEnabled: true }),
    );

    component.save({ aiEnabled: true, authoringEnabled: true });
    fixture.detectChanges();

    expect(service.updateCohortConfiguration).toHaveBeenCalledWith('cohort-1', {
      aiEnabled: true,
      authoringEnabled: true,
    });
    expect(facade.cohort()?.aiEnabled).toBe(true);
    expect(facade.cohort()?.authoringEnabled).toBe(true);
  });

  it('saves an authoring-only change without touching AI or starting calibration', () => {
    facade.setCohort({ ...cohort, aiEnabled: false, authoringEnabled: false });
    fixture.detectChanges();
    service.updateCohortConfiguration.mockReturnValueOnce(
      of({ ...cohort, aiEnabled: false, authoringEnabled: true }),
    );

    component.save({ authoringEnabled: true });
    fixture.detectChanges();

    expect(service.updateCohortConfiguration).toHaveBeenCalledWith('cohort-1', {
      authoringEnabled: true,
    });
    expect(service.activateCourseCohort).not.toHaveBeenCalled();
    expect(facade.cohort()?.aiEnabled).toBe(false);
    expect(facade.cohort()?.authoringEnabled).toBe(true);
    expect(text()).toContain('Cambios guardados');
  });

  it('does not save the authoring preference on a read-only or archived cohort', () => {
    facade.setCohort({ ...cohort, status: 'ARCHIVED', authoringEnabled: false });
    fixture.detectChanges();
    component.save({ authoringEnabled: true });

    withMembership(false);
    facade.setCohort({ ...cohort, authoringEnabled: false });
    fixture.detectChanges();
    component.save({ authoringEnabled: true });

    expect(service.updateCohortConfiguration).not.toHaveBeenCalled();
  });

  it('explains a calibration conflict returned when saving AI on', () => {
    service.updateCohortConfiguration.mockReturnValueOnce(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { message: 'Course Cohort calibration must be APPROVED to enable AI' },
          }),
      ),
    );

    component.save({ aiEnabled: true });

    expect(component.saveError()).toBe(
      'La calibración de la IA debe estar aprobada para habilitarla en un curso activo.',
    );
  });

  it('shows the archive card and form in the configuration layout', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('app-cohort-settings-form')).toBeTruthy();
    expect(compiled.querySelector('app-cohort-archive-card')).toBeTruthy();
  });

  it('archives the cohort, leaves it read-only and refreshes the list', () => {
    service.archiveCourseCohort.mockReturnValueOnce(
      of({
        id: 'cohort-1',
        courseBaseId: 'base-1',
        status: 'ARCHIVED',
        startDate: '2026-04-01',
        endDate: '2026-07-31',
      }),
    );
    component.isArchiveConfirmationOpen.set(true);

    component.archiveCohort();
    fixture.detectChanges();

    expect(service.archiveCourseCohort).toHaveBeenCalledWith('cohort-1');
    expect(facade.cohort()?.status).toBe('ARCHIVED');
    expect(facade.cohort()?.courseBaseName).toBe('Programación IV');
    expect(facade.cohort()?.professorRole).toBe('PROFESSOR');
    expect(component.isArchiveConfirmationOpen()).toBe(false);
    expect(component.isArchiving()).toBe(false);
    expect(cohortList.reload).toHaveBeenCalled();
    expect(toastMessages().join(' ')).toContain('El curso quedó archivado');
    expect(component.readOnlyReason()).toContain('El curso está archivado');
  });

  it('shows why the backend rejected the archive and keeps the cohort active', () => {
    service.archiveCourseCohort.mockReturnValueOnce(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: {
              status: 409,
              code: 'MISSING_FINAL_ACADEMIC_STATUS',
              message: '2 enrollment(s)',
            },
          }),
      ),
    );
    component.isArchiveConfirmationOpen.set(true);

    component.archiveCohort();
    fixture.detectChanges();

    expect(component.archiveError()).toContain('Hay alumnos sin situación académica final');
    expect(text()).toContain('No se pudo archivar el curso');
    expect(facade.cohort()?.status).toBe('ACTIVE');
    expect(component.isArchiveConfirmationOpen()).toBe(true);
    expect(cohortList.reload).not.toHaveBeenCalled();
  });

  describe('final academic status', () => {
    const enrollment = (
      id: string,
      extra: Partial<EnrollmentResponse> = {},
    ): EnrollmentResponse => ({
      id,
      courseCohortId: 'cohort-1',
      studentId: `student-${id}`,
      studentNumber: `4${id}`,
      status: 'VALIDATED',
      enrollmentType: 'INVITATION',
      active: true,
      createdAt: '2026-03-01T00:00:00Z',
      ...extra,
    });

    function summary(): HTMLElement | null {
      return (fixture.nativeElement as HTMLElement).querySelector('app-final-status-summary');
    }

    function rerender(rows: EnrollmentResponse[]): void {
      service.getValidatedEnrollments.mockReturnValue(of(rows));
      fixture.destroy();
      fixture = TestBed.createComponent(CohortSettingsPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
    }

    it('says how many students lack it and links to the grades page, without a form', () => {
      rerender([enrollment('a'), enrollment('b', { finalAcademicStatus: 'REGULAR' })]);

      expect(service.getValidatedEnrollments).toHaveBeenCalledWith('cohort-1');
      expect(summary()?.textContent).toContain('falta 1 de 2 alumnos');
      const link = summary()?.querySelector('a');
      expect(link?.getAttribute('href')).toBe('/courses/cohort-1/grades?finalStatus=open');
      // The status is set in Calificaciones: no selector lives in the settings page.
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-cohort-final-status-card'),
      ).toBeNull();
    });

    it('is not shown, nor read, without write access', () => {
      service.getValidatedEnrollments.mockClear();
      withMembership(false);
      fixture.detectChanges();

      expect(summary()).toBeNull();
      expect(service.getValidatedEnrollments).not.toHaveBeenCalled();
    });

    it('marks the archive refusal for missing final statuses and leads to the grades panel', () => {
      service.archiveCourseCohort.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { status: 409, code: 'MISSING_FINAL_ACADEMIC_STATUS' },
            }),
        ),
      );
      component.isArchiveConfirmationOpen.set(true);

      component.archiveCohort();
      expect(component.archiveMissingFinalStatus()).toBe(true);

      component.openFinalStatus();

      expect(component.isArchiveConfirmationOpen()).toBe(false);
      expect(router.navigate).toHaveBeenCalledWith(['/courses', 'cohort-1', 'grades'], {
        queryParams: { finalStatus: 'open' },
      });
    });

    it('does not offer that way for another refusal', () => {
      service.archiveCourseCohort.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { status: 409, code: 'PENDING_ENROLLMENTS' },
            }),
        ),
      );

      component.archiveCohort();

      expect(component.archiveMissingFinalStatus()).toBe(false);
    });
  });

  it('shows how many evaluations block the archive when the evaluator rejects it', () => {
    service.archiveCourseCohort.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: 'https://tpi.utn.frc/errors/pending-llm-evaluations',
              title: 'Conflict',
              status: 409,
              detail: '3 evaluation(s) are still waiting for a grade in llm-service',
              instance: '/api/course/course-cohorts/cohort-1/archive',
              requestId: 'req-1',
              code: 'PENDING_LLM_EVALUATIONS',
              pendingCount: 3,
              oldestPendingAt: '2026-10-08T14:30:00Z',
            } as ProblemDetails,
            null,
          ),
      ),
    );
    component.isArchiveConfirmationOpen.set(true);

    component.archiveCohort();
    fixture.detectChanges();

    expect(text()).toContain('El evaluador todavía tiene 3 intento(s) sin nota publicada');
    expect(text()).toContain('desde el 08/10/2026');
    expect(facade.cohort()?.status).toBe('ACTIVE');
    expect(cohortList.reload).not.toHaveBeenCalled();
  });

  it('does not archive when the evaluator cannot confirm', () => {
    service.archiveCourseCohort.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: 'https://tpi.utn.frc/errors/service-unavailable',
              title: 'Service Unavailable',
              status: 503,
              detail: 'Evaluador (llm-service) is not available',
              instance: '/api/course/course-cohorts/cohort-1/archive',
              requestId: 'req-2',
            },
            'service-unavailable',
          ),
      ),
    );
    component.isArchiveConfirmationOpen.set(true);

    component.archiveCohort();
    fixture.detectChanges();

    expect(text()).toContain('El Motor de Desafíos o el evaluador no están disponibles');
    expect(facade.cohort()?.status).toBe('ACTIVE');
  });

  it('uses the cohort display name in the archive confirmation', () => {
    expect(component.cohortName()).toBe('Comisión 1');
  });

  it('deactivates the cohort and navigates back to courses list', () => {
    component.isDeleteModalOpen.set(true);
    component.confirmDeactivateDraft();
    fixture.detectChanges();

    expect(service.deactivateCourseCohort).toHaveBeenCalledWith('cohort-1');
    expect(cohortList.reload).toHaveBeenCalled();
    expect(router.navigate).toHaveBeenCalledWith(['/courses']);
    expect(component.isDeleteModalOpen()).toBe(false);
  });

  it('asks with the destructive confirmation before removing the course', () => {
    component.openDeleteModal();
    fixture.detectChanges();

    const dialog = document.querySelector<HTMLElement>(
      'generic-confirm-modal [role="alertdialog"]',
    );
    expect(dialog?.textContent).toContain('¿Confirmás que querés dar de baja el curso');
    expect(dialog?.textContent).toContain('Comisión 1');

    const confirm = Array.from(dialog?.querySelectorAll('button') ?? []).find(button =>
      button.textContent?.includes('Dar de baja curso'),
    );
    confirm?.click();
    fixture.detectChanges();

    expect(service.deactivateCourseCohort).toHaveBeenCalledWith('cohort-1');
  });

  it('displays error when deactivating cohort fails', () => {
    service.deactivateCourseCohort.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 500 })),
    );
    component.isDeleteModalOpen.set(true);
    component.confirmDeactivateDraft();
    fixture.detectChanges();

    expect(component.deleteError()).toContain('No se pudo dar de baja el curso.');
    expect(component.isDeleting()).toBe(false);
  });

  it('never shows the backend message when removing the course fails', () => {
    service.deactivateCourseCohort.mockReturnValueOnce(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { message: 'Course Cohort cohort-1 has active enrollments' },
          }),
      ),
    );
    component.isDeleteModalOpen.set(true);
    component.confirmDeactivateDraft();

    expect(component.deleteError()).toBe(
      'No se puede dar de baja el curso en su estado actual: solo se dan de baja los cursos en Borrador.',
    );
  });

  it('explains a refused removal without permission', () => {
    service.deactivateCourseCohort.mockReturnValueOnce(
      throwError(() =>
        interceptedProblem({
          type: 'https://tpi.utn.frc/errors/access-denied',
          title: 'Forbidden',
          status: 403,
          detail: 'User is not the owner of Course Cohort cohort-1',
          instance: '/course/course-cohorts/cohort-1/deactivate',
          requestId: 'req-1',
          code: 'FORBIDDEN',
          params: {},
        }),
      ),
    );
    component.isDeleteModalOpen.set(true);
    component.confirmDeactivateDraft();

    expect(component.deleteError()).toBe('No tenés permisos para dar de baja este curso.');
  });

  it('explains a removal refused by the state of the course, not a concurrent edit', () => {
    service.deactivateCourseCohort.mockReturnValueOnce(
      throwError(() =>
        interceptedProblem({
          type: 'https://tpi.utn.frc/errors/conflict',
          title: 'Conflict',
          status: 409,
          detail: 'Only a DRAFT Course Cohort can be deactivated',
          instance: '/course/course-cohorts/cohort-1/deactivate',
          requestId: 'req-1',
          code: 'CONFLICT',
          params: {},
        }),
      ),
    );
    component.isDeleteModalOpen.set(true);
    component.confirmDeactivateDraft();

    expect(component.deleteError()).toBe(
      'No se puede dar de baja el curso en su estado actual: solo se dan de baja los cursos en Borrador.',
    );
  });

  it('does nothing when there is no active cohort', () => {
    facade.setCohort(null);

    component.save({ settings: { displayName: 'Otra' } });
    component.archiveCohort();
    component.confirmDeactivateDraft();

    expect(service.updateCohortConfiguration).not.toHaveBeenCalled();
    expect(service.archiveCourseCohort).not.toHaveBeenCalled();
    expect(service.deactivateCourseCohort).not.toHaveBeenCalled();
  });

  describe('header', () => {
    it('hides the status badge of an active course and shows it for a draft', () => {
      const badge = (): Element | null =>
        (fixture.nativeElement as HTMLElement).querySelector('.tab-header-title-row generic-badge');

      expect(badge()).toBeNull();

      facade.setCohort({ ...cohort, status: 'DRAFT' });
      fixture.detectChanges();

      expect(badge()?.textContent).toContain('Borrador');
    });

    it('opens the clone form from the "Más acciones" menu', () => {
      const open = vi.spyOn(component, 'openCloneModal').mockImplementation(() => undefined);

      component.onHeaderAction({ id: 'clone', label: 'Clonar curso' });

      expect(open).toHaveBeenCalled();
    });
  });

  describe('clone form options', () => {
    const NOTICE =
      'La lista de materias o de docentes no se pudo cargar. Para clonar el curso no hace falta.';

    it('opens the clone form with the subjects and professors', () => {
      component.openCloneModal();
      fixture.detectChanges();

      expect(component.isCloneModalOpen()).toBe(true);
      expect(component.availableCourseBases()).toEqual([{ id: 'base-1', name: 'Programación IV' }]);
      expect(component.availableProfessors()).toEqual([{ id: 'prof-1', name: 'Prof. Paz' }]);
      expect(text()).not.toContain(NOTICE);
    });

    it('still opens the clone form when an option list fails, and says so', () => {
      service.getAssignableProfessors.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );

      component.openCloneModal();
      fixture.detectChanges();

      expect(component.isCloneModalOpen()).toBe(true);
      expect(component.availableProfessors()).toEqual([]);
      expect(text()).toContain(NOTICE);
    });

    it('says so too when the subjects fail', () => {
      service.getCourseBasesByInstitution.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 503 })),
      );

      component.openCloneModal();

      expect(component.isCloneModalOpen()).toBe(true);
      expect(component.availableCourseBases()).toEqual([]);
      expect(component.cloneOptionsError()).not.toBe('');
    });

    it('loads the options again from the form, which stays open', () => {
      service.getAssignableProfessors.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );
      component.openCloneModal();
      fixture.detectChanges();

      component.reloadCloneOptions();
      fixture.detectChanges();

      expect(component.availableProfessors()).toEqual([{ id: 'prof-1', name: 'Prof. Paz' }]);
      expect(component.cloneOptionsError()).toBe('');
      expect(text()).not.toContain(NOTICE);
      expect(component.isCloneModalOpen()).toBe(true);
    });
  });

  describe('cohort cloning', () => {
    it('copies a selected bank question before opening the cloned cohort', () => {
      const question = {
        itemId: 7,
        itemVersionId: 17,
        versionNumber: 1,
        statement: 'Question seven',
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

      component.onCloneSubmitted({
        originCohortId: 'cohort-1',
        payload: {
          name: 'Clonada',
          startDate: '2026-08-01',
          endDate: '2026-12-01',
        },
        selection: { sectionIds: [], materialIds: [], activityIds: [], questionIds: [7] },
      });

      expect(questionBank.fetchAll).toHaveBeenCalledWith({ cohortId: 'cohort-1' });
      expect(questionBank.createItem).toHaveBeenCalledWith(
        {
          statement: 'Question seven',
          type: 'TRUE_FALSE',
          payload: {},
          criterion: { correctValue: true },
        },
        'cohort-2',
        false,
      );
      expect(router.navigate).toHaveBeenCalledWith(['/courses', 'cohort-2', 'general']);
    });

    it('opens the cloned cohort with a warning when a selected question cannot be copied', () => {
      const question = {
        itemId: 7,
        itemVersionId: 17,
        versionNumber: 1,
        statement: 'Question seven',
        type: 'TRUE_FALSE' as const,
        authorId: 'professor-1',
        totalVersions: 1,
        createdAt: '2026-11-01T00:00:00Z',
        usedInContents: 0,
      };
      questionBank.fetchAll.mockReturnValue(of([question]));
      questionBank.getItem.mockReturnValue(of({ ...question, payload: {} }));
      questionBank.createItem.mockReturnValue(throwError(() => new Error('Creation failed')));

      component.onCloneSubmitted({
        originCohortId: 'cohort-1',
        payload: { name: 'Clonada', startDate: '2026-08-01', endDate: '2026-12-01' },
        selection: { sectionIds: [], materialIds: [], activityIds: [], questionIds: [7] },
      });

      expect(toastMessages().join(' ')).toContain('preguntas');
      expect(router.navigate).toHaveBeenCalledWith(['/courses', 'cohort-2', 'general']);
      expect(component.isCloning()).toBe(false);
    });

    it('clones without roadmap inheritance and opens the new cohort', () => {
      const payload = {
        name: 'Clonada',
        startDate: '2026-08-01',
        endDate: '2026-12-01',
        inheritSections: false,
      };

      component.onCloneSubmitted({ originCohortId: 'cohort-1', payload });

      expect(service.cloneCourseCohort).toHaveBeenCalledWith('cohort-1', payload);
      expect(component.isCloneModalOpen()).toBe(false);
      expect(component.isCloning()).toBe(false);
      expect(router.navigate).toHaveBeenCalledWith(['/courses', 'cohort-2', 'general']);
      expect(cohortList.reload).toHaveBeenCalled();
      expect(toastMessages().join(' ')).toContain('Curso clonado');
    });

    it('shows the clone request failure and clears the submitting state', () => {
      component.isCloneModalOpen.set(true);
      service.cloneCourseCohort.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );

      component.onCloneSubmitted({
        originCohortId: 'cohort-1',
        payload: {
          name: 'Clonada',
          startDate: '2026-08-01',
          endDate: '2026-12-01',
          inheritSections: false,
        },
      });

      expect(component.cloneError()).not.toBe('');
      expect(component.isCloneModalOpen()).toBe(true);
      expect(component.isCloning()).toBe(false);
      expect(router.navigate).not.toHaveBeenCalled();
    });

    it('saves the origin roadmap before cloning and syncs the new cohort sections', () => {
      const roadmap = TestBed.inject(RoadmapDataPort) as unknown as {
        getRoadmap: (id: string) => Observable<{
          courseCohortId: string;
          name: string;
          sections: [];
          connections: [];
        }>;
        syncSections: (id: string) => Observable<unknown>;
      };
      const snapshot = {
        courseCohortId: 'cohort-1',
        name: 'Origin',
        sections: [] as [],
        connections: [] as [],
      };
      const getRoadmap = vi.fn(() => of(snapshot));
      const syncSections = vi.fn(() => of(snapshot));
      roadmap.getRoadmap = getRoadmap;
      roadmap.syncSections = syncSections;

      component.onCloneSubmitted({
        originCohortId: 'cohort-1',
        payload: {
          name: 'Clonada',
          startDate: '2026-08-01',
          endDate: '2026-12-01',
          inheritSections: true,
        },
      });

      expect(getRoadmap).toHaveBeenCalledWith('cohort-1');
      expect(syncSections).toHaveBeenCalledWith('cohort-2');
      expect(component.isCloning()).toBe(false);
      expect(router.navigate).toHaveBeenCalledWith(['/courses', 'cohort-2', 'general']);
    });
  });

  describe('leaving with unsaved changes', () => {
    function form(): CohortSettingsFormComponent {
      return fixture.debugElement.query(By.directive(CohortSettingsFormComponent))
        .componentInstance as CohortSettingsFormComponent;
    }

    function editForm(): void {
      form().displayName.set('Comisión editada');
      fixture.detectChanges();
    }

    let navigateByUrl: MockInstance<Router['navigateByUrl']>;

    beforeEach(() => {
      navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    });

    it('lets the page go right away when nothing changed', () => {
      expect(component.canLeave('/courses/cohort-1/general')).toBe(true);
      expect(component.isLeaveConfirmationOpen()).toBe(false);
    });

    it('holds the navigation and asks first when the form has changes', () => {
      editForm();

      expect(component.canLeave('/courses/cohort-1/general')).toBe(false);
      expect(component.isLeaveConfirmationOpen()).toBe(true);
    });

    it('shows the leave question in a destructive confirmation', () => {
      editForm();
      component.canLeave('/courses/cohort-1/general');
      fixture.detectChanges();

      const dialog = document.querySelector<HTMLElement>(
        'generic-confirm-modal.leave-confirmation [role="alertdialog"]',
      );
      expect(dialog?.textContent).toContain('Tenés cambios sin guardar en la configuración');
      expect(dialog?.textContent).toContain('Salir sin guardar');
      expect(dialog?.textContent).toContain('Seguir editando');
    });

    it('resumes the held navigation once the user accepts to leave', async () => {
      editForm();
      component.canLeave('/courses/cohort-1/grades');

      component.confirmLeave();
      await Promise.resolve();

      expect(navigateByUrl).toHaveBeenCalledWith('/courses/cohort-1/grades');
      expect(component.isLeaveConfirmationOpen()).toBe(false);
      expect(component.canLeave('/courses/cohort-1/grades')).toBe(true);
    });

    it('stays on the page with the edits when the user keeps editing', () => {
      editForm();
      component.canLeave('/courses/cohort-1/grades');

      component.cancelLeave();

      expect(navigateByUrl).not.toHaveBeenCalled();
      expect(component.isLeaveConfirmationOpen()).toBe(false);
      expect(form().displayName()).toBe('Comisión editada');
      expect(component.canLeave('/courses/cohort-1/grades')).toBe(false);
    });

    it('does not navigate when confirming without a held navigation', () => {
      component.confirmLeave();

      expect(navigateByUrl).not.toHaveBeenCalled();
    });

    it('asks again when the resumed navigation is cancelled by another guard', async () => {
      navigateByUrl.mockResolvedValue(false);
      editForm();
      component.canLeave('/courses/cohort-1/grades');

      component.confirmLeave();
      await Promise.resolve();
      await Promise.resolve();

      expect(component.canLeave('/courses/cohort-1/grades')).toBe(false);
    });

    it('lets the page go once the changes are discarded', () => {
      editForm();
      form().discard();
      fixture.detectChanges();

      expect(component.canLeave('/courses/cohort-1/general')).toBe(true);
    });

    it('never asks while the form is read-only', () => {
      editForm();
      withMembership(false);
      fixture.detectChanges();

      expect(component.canLeave('/courses/cohort-1/general')).toBe(true);
    });

    it('does not ask after removing the course, which already leaves the page', () => {
      editForm();

      component.confirmDeactivateDraft();

      expect(router.navigate).toHaveBeenCalledWith(['/courses']);
      expect(component.canLeave('/courses')).toBe(true);
    });

    it('does not ask after cloning, which opens the new course', () => {
      editForm();

      component.onCloneSubmitted({ originCohortId: 'cohort-1', payload: {} as never });

      expect(router.navigate).toHaveBeenCalledWith(['/courses', 'cohort-2', 'general']);
      expect(component.canLeave('/courses/cohort-2/general')).toBe(true);
    });

    it('keeps asking when removing the course fails', () => {
      service.deactivateCourseCohort.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );
      editForm();

      component.confirmDeactivateDraft();

      expect(component.canLeave('/courses')).toBe(false);
    });

    it('asks the browser to confirm closing the tab only with unsaved changes', () => {
      const clean = new Event('beforeunload', { cancelable: true });
      window.dispatchEvent(clean);
      expect(clean.defaultPrevented).toBe(false);

      editForm();
      const dirty = new Event('beforeunload', { cancelable: true });
      window.dispatchEvent(dirty);
      expect(dirty.defaultPrevented).toBe(true);
    });
  });
});
