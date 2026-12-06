import {
  HttpContext,
  HttpErrorResponse,
  HttpResourceRef,
  HttpResourceRequest,
} from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom, Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { HttpGenericService, RequestOptions } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { CourseCohortDetail } from './cohort-detail.models';
import { CohortTeachingStaff } from './cohort-tutors.util';
import { CourseCohortPageResponse } from './course-cohort.models';
import { EnrollmentResponse } from './enrollment.models';
import { CourseCohortProfessorItem } from './professor-assignment.models';
import { CoursesService } from './courses.service';

class HttpGenericServiceStub {
  getEndpoint = '';
  getOptions: RequestOptions | undefined;
  postEndpoint = '';
  postBody: unknown;
  postOptions: RequestOptions | undefined;
  resourceEndpoint = '';
  resourceContext: HttpContext | undefined;

  getResponses = new Map<string, Observable<unknown>>();

  resource<T>(
    urlOrRequestFn: () => string | HttpResourceRequest | undefined,
  ): HttpResourceRef<T | undefined> {
    const res = urlOrRequestFn();
    this.resourceEndpoint = typeof res === 'string' ? res : (res?.url ?? '');
    this.resourceContext = typeof res === 'object' && res !== null ? res.context : undefined;
    return {} as HttpResourceRef<T | undefined>;
  }

  get<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.getEndpoint = endpoint;
    this.getOptions = options;

    if (this.getResponses.has(endpoint)) {
      return this.getResponses.get(endpoint) as Observable<T>;
    }
    if (endpoint.includes('/course-base/institution')) {
      return of({
        content: [],
        page: 0,
        size: 100,
        totalElements: 0,
        totalPages: 0,
      } as T);
    }
    if (endpoint.includes('/users')) {
      return of({
        totalPages: 1,
        items: [
          {
            id: '2db91e4f-a408-4b4f-85ec-a68804984cad',
            firstNames: 'Carlos',
            lastNames: 'Casamayor',
            email: 'usuario67@example.com',
            role: 'PROFESSOR',
            accountStatus: 'ACTIVE',
          },
          {
            id: '3fa85f64-5717-4562-b3fc-2c963f66afa6',
            firstNames: 'Joaquín',
            lastNames: 'Almada',
            email: 'usuario68@example.com',
            role: 'PROFESSOR',
            accountStatus: 'ACTIVE',
          },
        ],
      } as T);
    }
    return of({ id: 'institution-1', name: 'Universidad Tecnológica Nacional' } as T);
  }

  getBlobResponse: Observable<Blob> = of(new Blob([]));

  getBlob(endpoint: string, options?: RequestOptions): Observable<Blob> {
    this.getEndpoint = endpoint;
    this.getOptions = options;
    return this.getBlobResponse;
  }

  post<T, B = unknown>(endpoint: string, body: B, options?: RequestOptions): Observable<T> {
    this.postEndpoint = endpoint;
    this.postBody = body;
    this.postOptions = options;
    return of({ id: 'course-1', name: 'Programación IV' } as T);
  }

  patchEndpoint = '';
  patchBody: unknown;
  patchOptions: RequestOptions | undefined;

  patch<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.patchEndpoint = endpoint;
    this.patchBody = body;
    this.patchOptions = options;
    return of({ id: 'cohort-1', settings: { displayName: 'Comisión 1' } } as T);
  }

  putEndpoint = '';
  putBody: unknown;
  putOptions: RequestOptions | undefined;
  putResponse: unknown = { id: 'cohort-1', invitationCode: 'MI-CODIGO' };

  put<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.putEndpoint = endpoint;
    this.putBody = body;
    this.putOptions = options;
    return of(this.putResponse as T);
  }
}

describe('CoursesService', () => {
  let service: CoursesService;
  let httpService: HttpGenericServiceStub;

  beforeEach(() => {
    httpService = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: HttpGenericService, useValue: httpService }],
    });
    service = TestBed.inject(CoursesService);
  });

  it('sends trimmed server search with pagination and omits undefined status', () => {
    service.getMyCohortsResource(
      () => undefined,
      () => 2,
      () => 10,
      () => '  PIV & SQL  ',
      { quiet: true },
    );
    expect(httpService.resourceEndpoint).toBe(
      '/course/course-cohorts/me?page=2&size=10&search=PIV+%26+SQL',
    );
    expect(httpService.resourceContext?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('omits searches shorter than three trimmed characters', () => {
    for (const query of ['', 'a', 'al', ' al ', '   ']) {
      service.getMyCohortsResource(
        () => 'ALL',
        () => 0,
        () => 10,
        () => query,
      );
      expect(httpService.resourceEndpoint).toBe('/course/course-cohorts/me?page=0&size=10');
    }
  });

  it('sends a search with exactly three trimmed characters', () => {
    service.getMyCohortsResource(
      () => 'ALL',
      () => 0,
      () => 10,
      () => ' alg ',
    );
    expect(httpService.resourceEndpoint).toBe(
      '/course/course-cohorts/me?page=0&size=10&search=alg',
    );
  });

  it('queries an institution by name', () => {
    service.getInstitutionByName('Universidad Tecnológica Nacional').subscribe();

    expect(httpService.getEndpoint).toBe('/course/institution');
    expect(httpService.getOptions).toEqual({
      params: { name: 'Universidad Tecnológica Nacional' },
    });
  });

  it('sends the Course Base payload as an object for the interceptor to convert', () => {
    service
      .createCourseBase({
        institutionId: 'inst-1',
        name: 'Programación IV',
        shortDescription: 'Materia avanzada',
        longDescription: 'Materia avanzada de desarrollo',
      })
      .subscribe();

    expect(httpService.postEndpoint).toBe('/course/course-base');
    expect(httpService.postBody).toEqual({
      institutionId: 'inst-1',
      name: 'Programación IV',
      shortDescription: 'Materia avanzada',
      longDescription: 'Materia avanzada de desarrollo',
    });
    // The drawer shows the failure next to the form, so the interceptor must not toast it too.
    expect(httpService.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('queries active course bases by institution', () => {
    service.getCourseBasesByInstitution('inst-1').subscribe();

    expect(httpService.getEndpoint).toBe('/course/course-base/institution/inst-1');
  });

  it('walks all pages when institution has multiple pages of course bases', async () => {
    const base1 = {
      id: 'cb-1',
      institutionId: 'inst-1',
      name: 'Base 1',
      createdAt: '2026-01-01T00:00:00Z',
    };
    const base2 = {
      id: 'cb-2',
      institutionId: 'inst-1',
      name: 'Base 2',
      createdAt: '2026-01-01T00:00:00Z',
    };

    let callCount = 0;
    httpService.get = vi.fn().mockImplementation((endpoint: string, options?: RequestOptions) => {
      httpService.getEndpoint = endpoint;
      httpService.getOptions = options;
      callCount++;
      return of({
        content: callCount === 1 ? [base1] : [base2],
        page: callCount - 1,
        size: 100,
        totalElements: 2,
        totalPages: 2,
      });
    });

    const result = await firstValueFrom(service.getCourseBasesByInstitution('inst-1'));
    expect(result).toEqual([base1, base2]);
  });

  it('sends the Course Cohort payload as an object for the interceptor to convert', () => {
    service
      .createCourseCohort({
        courseBaseId: 'course-1',
        startDate: '2026-04-01',
        endDate: '2026-07-31',
        professorId: 'prof-1',
      })
      .subscribe();

    expect(httpService.postEndpoint).toBe('/course/course-cohorts');
    expect(httpService.postBody).toEqual({
      courseBaseId: 'course-1',
      startDate: '2026-04-01',
      endDate: '2026-07-31',
      professorId: 'prof-1',
    });
    expect(httpService.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('sends the AI choice when creating a Course Cohort', () => {
    service
      .createCourseCohort({
        courseBaseId: 'course-1',
        startDate: '2026-04-01',
        endDate: '2026-07-31',
        aiEnabled: false,
      })
      .subscribe();

    expect(httpService.postBody).toEqual({
      courseBaseId: 'course-1',
      startDate: '2026-04-01',
      endDate: '2026-07-31',
      aiEnabled: false,
    });
  });

  it('posts to regenerate invitation code endpoint', () => {
    service.regenerateInvitationCode('cohort-uuid-123').subscribe();

    expect(httpService.postEndpoint).toBe('/course/course-cohorts/cohort-uuid-123/invitation-code');
  });

  it('puts the custom invitation code to the invitation code endpoint', () => {
    let invitationCode: string | null | undefined;
    service
      .setInvitationCode('cohort-uuid-123', 'MI-CODIGO')
      .subscribe(cohort => (invitationCode = cohort.invitationCode));

    expect(httpService.putEndpoint).toBe('/course/course-cohorts/cohort-uuid-123/invitation-code');
    // camelCase here: caseConverterInterceptor sends it as { invitation_code }.
    expect(httpService.putBody).toEqual({ invitationCode: 'MI-CODIGO' });
    expect(invitationCode).toBe('MI-CODIGO');
  });

  it('sends patch request to activateCourseCohort endpoint', () => {
    service.activateCourseCohort('cohort-uuid-123').subscribe();

    expect(httpService.patchEndpoint).toBe('/course/course-cohorts/cohort-uuid-123/activate');
    expect(httpService.patchBody).toEqual({});
    // The settings page shows the refusal itself, so no global toast.
    expect(httpService.patchOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('sends the AI choice when activating a cohort', () => {
    service.activateCourseCohort('cohort-uuid-123', false).subscribe();

    expect(httpService.patchEndpoint).toBe('/course/course-cohorts/cohort-uuid-123/activate');
    expect(httpService.patchBody).toEqual({ aiEnabled: false });
  });

  it('posts to the archive endpoint of the cohort', () => {
    service.archiveCourseCohort('cohort-uuid-123').subscribe();

    expect(httpService.postEndpoint).toBe('/course/course-cohorts/cohort-uuid-123/archive');
    expect(httpService.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('sends patch request to deactivateCourseCohort endpoint', () => {
    service.deactivateCourseCohort('cohort-uuid-123').subscribe();

    expect(httpService.patchEndpoint).toBe('/course/course-cohorts/cohort-uuid-123/deactivate');
    // Both screens that remove a course show the failure themselves, so no global toast.
    expect(httpService.patchOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('queries available professors', () => {
    let professors: { id: string; name: string }[] | undefined;
    service.getProfessors().subscribe(list => (professors = list));

    expect(professors).toBeDefined();
    expect(professors?.length).toBeGreaterThanOrEqual(2);
    // Every caller shows the failure next to its form.
    expect(httpService.getOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('gives an empty professor list to a role the users directory refuses by design', () => {
    httpService.getResponses.set(
      '/users',
      throwError(() => new HttpErrorResponse({ status: 403 })),
    );
    let professors: { id: string; name: string }[] | undefined;

    service.getAssignableProfessors().subscribe(list => (professors = list));

    expect(professors).toEqual([]);
  });

  it('lets any other professor list failure reach the caller', () => {
    const failure = new HttpErrorResponse({ status: 500 });
    httpService.getResponses.set(
      '/users',
      throwError(() => failure),
    );
    let error: unknown;

    service.getAssignableProfessors().subscribe({ error: (e: unknown) => (error = e) });

    expect(error).toBe(failure);
  });

  it('can suppress global error toasts for lookup failures handled by the screen', () => {
    service.getInstitutionByName('UTN', { quiet: true }).subscribe();
    expect(httpService.getOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);

    service.getCourseBasesByInstitution('inst-1', { quiet: true }).subscribe();
    expect(httpService.getOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);

    service.getProfessors({ quiet: true }).subscribe();
    expect(httpService.getOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('sends the professor invitation payload as an object for the interceptor to convert', () => {
    let response: CourseCohortProfessorItem | undefined;
    service
      .inviteProfessor('cohort-1', {
        professorId: 'prof-001',
        rol: 'PROFESSOR_READ_ONLY',
      })
      .subscribe(value => (response = value));

    expect(httpService.postEndpoint).toBe('/course/course-cohorts/cohort-1/professors');
    expect(httpService.postBody).toEqual({ professorId: 'prof-001', rol: 'PROFESSOR_READ_ONLY' });
    // The assignment modal sums up the failures of every professor: no global toast per request.
    expect(httpService.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(response?.id).toBe('course-1');
  });

  it('builds the reactive roster query resource with pagination and sort params', () => {
    service.listCourseCohortProfessors(() => 'cohort-1');

    expect(httpService.resourceEndpoint).toBe(
      '/course/course-cohorts/cohort-1/professors?page=0&size=20&sort=professorId,asc',
    );
  });

  it('skips the roster request when the cohort id is not available yet', () => {
    service.listCourseCohortProfessors(() => undefined);

    expect(httpService.resourceEndpoint).toBe('');
  });

  it('builds the reactive query resource with correct parameters via getMyCohortsResource', () => {
    service.getMyCohortsResource(
      () => 'DRAFT',
      () => 2,
      () => 15,
    );

    expect(httpService.resourceEndpoint).toBe(
      '/course/course-cohorts/me?page=2&size=15&status=DRAFT',
    );
  });

  it('omits status filter in getMyCohortsResource when status is ALL', () => {
    service.getMyCohortsResource(
      () => 'ALL',
      () => 0,
      () => 10,
    );

    expect(httpService.resourceEndpoint).toBe('/course/course-cohorts/me?page=0&size=10');
  });

  it('skips the global error toast in getMyCohortsResource only when asked to be quiet', () => {
    service.getMyCohortsResource(() => 'ALL');
    expect(httpService.resourceContext).toBeUndefined();

    service.getMyCohortsResource(
      () => 'ALL',
      () => 0,
      () => 10,
      { quiet: true },
    );
    expect(httpService.resourceEndpoint).toBe('/course/course-cohorts/me?page=0&size=10');
    expect(httpService.resourceContext?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('loads every page of my cohorts without a status filter', async () => {
    const pageZero: CourseCohortPageResponse = {
      content: [
        {
          id: 'cohort-active',
          courseBaseName: 'Programación',
          status: 'ACTIVE',
          startDate: '2026-03-01',
          endDate: '2026-07-31',
          professorRole: 'PROFESSOR',
        },
      ],
      page: 0,
      size: 1,
      totalElements: 2,
      totalPages: 2,
    };
    const pageOne: CourseCohortPageResponse = {
      ...pageZero,
      content: [
        {
          id: 'cohort-archived',
          courseBaseName: 'Programación anterior',
          status: 'ARCHIVED',
          startDate: '2025-03-01',
          endDate: '2025-07-31',
          professorRole: 'PROFESSOR',
        },
      ],
      page: 1,
    };
    httpService.getResponses.set('/course/course-cohorts/me?page=0&size=1', of(pageZero));
    httpService.getResponses.set('/course/course-cohorts/me?page=1&size=1', of(pageOne));

    const cohorts = await firstValueFrom(service.getAllMyCohorts({ quiet: true }, 1));

    expect(cohorts.map(cohort => cohort.id)).toEqual(['cohort-active', 'cohort-archived']);
    expect(httpService.getEndpoint).toBe('/course/course-cohorts/me?page=1&size=1');
    expect(httpService.getOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('builds the roster resource with pagination and search parameters', () => {
    service.getCohortRosterResource(
      () => 'cohort-101',
      () => ' 11999 ',
      () => 2,
      () => 25,
    );

    expect(httpService.resourceEndpoint).toBe(
      '/course/course-cohorts/cohort-101/students?page=2&size=25&search=11999',
    );
  });

  it('omits the search param when the query is blank and encodes the cohort id', () => {
    service.getCohortRosterResource(
      () => 'archivos/curso',
      () => '   ',
      () => 0,
      () => 10,
    );

    expect(httpService.resourceEndpoint).toBe(
      '/course/course-cohorts/archivos%2Fcurso/students?page=0&size=10',
    );
  });

  it('returns no request when the cohort id is not available yet', () => {
    service.getCohortRosterResource(
      () => null,
      () => '',
      () => 0,
      () => 10,
    );

    expect(httpService.resourceEndpoint).toBe('');
  });

  it('downloads the full roster CSV as a Blob from the export endpoint', () => {
    const blob = new Blob(['legajo,nombre,apellido,email\r\n'], { type: 'text/csv' });
    httpService.getBlobResponse = of(blob);

    let result: Blob | undefined;
    service.exportCohortRosterCsv('cohort-101').subscribe(value => (result = value));

    expect(httpService.getEndpoint).toBe('/course/course-cohorts/cohort-101/student-roster');
    // The roster page shows its own callout, so the interceptor skips the global toast.
    expect(httpService.getOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(result).toBe(blob);
  });

  it('rejects the export when the cohort id is missing without requesting', () => {
    service.exportCohortRosterCsv('').subscribe({
      error: (error: Error) => expect(error.message).toBe('Falta el identificador del curso.'),
    });

    expect(httpService.getEndpoint).toBe('');
  });

  it('queries cohort detail by ID directly when available', () => {
    const mockDetail: CourseCohortDetail = {
      id: 'cohort-99',
      courseBaseId: 'base-1',
      courseBaseName: 'Algoritmos',
      status: 'ACTIVE',
      startDate: '2026-03-01',
      endDate: '2026-07-01',
      professorRole: 'PROFESSOR',
    };
    httpService.getResponses.set('/course/course-cohorts/cohort-99', of(mockDetail));

    let result: CourseCohortDetail | undefined;
    service.getCohortById('cohort-99').subscribe(c => (result = c));

    expect(result).toEqual(mockDetail);
  });

  it('skips the global error toast of the cohort detail only when asked to be quiet', () => {
    const detailUrl = '/course/course-cohorts/cohort-99';
    httpService.getResponses.set(
      detailUrl,
      of({ id: 'cohort-99', courseBaseName: 'Algoritmos', settings: { displayName: 'K1' } }),
    );
    const get = vi.spyOn(httpService, 'get');
    const detailContext = (): HttpContext | undefined =>
      get.mock.calls.filter(([url]) => url === detailUrl).at(-1)?.[1]?.context;

    service.getCohortById('cohort-99').subscribe();
    expect(detailContext()?.get(SKIP_ERROR_TOAST)).toBeFalsy();

    service.getCohortById('cohort-99', { quiet: true }).subscribe();
    expect(detailContext()?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  describe('teaching staff', () => {
    const professorsUrl = (cohortId: string, role: string): string =>
      '/course/course-cohorts/' + cohortId + '/participants?role=' + role + '&size=50';
    const page = (content: unknown[]): Observable<unknown> =>
      of({ content, page: 0, size: 50, totalElements: content.length, totalPages: 1 });
    const professor = (userId: string, fullName: string, extra: object = {}): unknown => ({
      id: 'part-' + userId,
      userId,
      fullName,
      email: userId + '@frc.utn.edu.ar',
      role: 'PROFESSOR',
      status: 'ACTIVE',
      ...extra,
    });
    const savedCohort: CourseCohortDetail = {
      id: 'cohort-7',
      courseBaseId: 'base-1',
      courseBaseName: 'Algoritmos',
      status: 'ACTIVE',
      startDate: '2026-03-01',
      endDate: '2026-07-01',
      settings: { professors: [{ id: 'prof-1', name: 'Prof. Original', role: 'Profesor' }] },
    };

    it('splits the titular and read-only professors into active and withdrawn', () => {
      httpService.getResponses.set(
        professorsUrl('cohort-7', 'PROFESSOR'),
        page([
          professor('prof-1', 'Prof. Original'),
          professor('prof-4', 'Prof. Baja', { status: 'WITHDRAWN' }),
        ]),
      );
      httpService.getResponses.set(
        professorsUrl('cohort-7', 'PROFESSOR_READ_ONLY'),
        page([professor('prof-2', 'Prof. Lectora', { role: 'PROFESSOR_READ_ONLY' })]),
      );

      let staff: CohortTeachingStaff | undefined;
      service.getCohortTeachingStaff('cohort-7').subscribe(result => (staff = result));

      expect(staff?.active.map(tutor => tutor.id)).toEqual(['prof-1', 'prof-2']);
      expect(staff?.withdrawn.map(tutor => tutor.id)).toEqual(['prof-4']);
      expect(httpService.getOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('lists the professors assigned after the creation next to the saved ones', () => {
      httpService.getResponses.set('/course/course-cohorts/cohort-7', of(savedCohort));
      httpService.getResponses.set(
        professorsUrl('cohort-7', 'PROFESSOR'),
        page([professor('prof-1', 'Prof. Original'), professor('prof-2', 'Prof. Nueva')]),
      );

      let result: CourseCohortDetail | undefined;
      service.getCohortById('cohort-7').subscribe(cohort => (result = cohort));

      const professors = result?.settings?.['professors'] as { id: string; name: string }[];
      expect(professors.map(tutor => tutor.name)).toEqual(['Prof. Original', 'Prof. Nueva']);
    });

    it('keeps the saved professors when the staff cannot be read', () => {
      httpService.getResponses.set('/course/course-cohorts/cohort-7', of(savedCohort));
      httpService.getResponses.set(
        professorsUrl('cohort-7', 'PROFESSOR'),
        throwError(() => new Error('403')),
      );
      httpService.getResponses.set(
        professorsUrl('cohort-7', 'PROFESSOR_READ_ONLY'),
        throwError(() => new Error('403')),
      );

      let result: CourseCohortDetail | undefined;
      service.getCohortById('cohort-7').subscribe(cohort => (result = cohort));

      expect(result).toEqual(savedCohort);
    });

    it('fills the professors from the staff when the settings have none', () => {
      httpService.getResponses.set(
        '/course/course-cohorts/cohort-7',
        of({ ...savedCohort, settings: undefined }),
      );
      httpService.getResponses.set(
        professorsUrl('cohort-7', 'PROFESSOR'),
        page([professor('prof-2', 'Prof. Nueva')]),
      );

      let result: CourseCohortDetail | undefined;
      service.getCohortById('cohort-7').subscribe(cohort => (result = cohort));

      expect(result?.settings?.['professors']).toEqual([
        { id: 'prof-2', name: 'Prof. Nueva', email: 'usuario69@example.com', role: 'PROFESSOR' },
      ]);
    });

    it('drops a saved professor who was withdrawn', () => {
      httpService.getResponses.set('/course/course-cohorts/cohort-7', of(savedCohort));
      httpService.getResponses.set(
        professorsUrl('cohort-7', 'PROFESSOR'),
        page([professor('prof-1', 'Prof. Original', { status: 'WITHDRAWN' })]),
      );

      let result: CourseCohortDetail | undefined;
      service.getCohortById('cohort-7').subscribe(cohort => (result = cohort));

      expect(result?.settings?.['professors']).toEqual([]);
    });
  });

  it('falls back to /course-cohorts/me when getCohortById returns 404', () => {
    httpService.getResponses.set(
      '/course/course-cohorts/cohort-fallback',
      throwError(() => new Error('404 Not Found')),
    );

    const mockPage: CourseCohortPageResponse = {
      content: [
        {
          id: 'cohort-fallback',
          courseBaseName: 'Sistemas Operativos',
          status: 'ACTIVE',
          startDate: '2026-08-01',
          endDate: '2026-11-30',
          professorRole: 'PROFESSOR',
          invitationCode: 'SO-2026',
          settings: { displayName: 'Comisión Noche' },
        },
      ],
      page: 0,
      size: 100,
      totalElements: 1,
      totalPages: 1,
    };
    httpService.getResponses.set('/course/course-cohorts/me?size=100', of(mockPage));

    let result: CourseCohortDetail | undefined;
    service.getCohortById('cohort-fallback').subscribe(c => (result = c));

    expect(result?.id).toBe('cohort-fallback');
    expect(result?.courseBaseName).toBe('Sistemas Operativos');
    expect(result?.professorRole).toBe('PROFESSOR');
    expect(result?.settings).toEqual({ displayName: 'Comisión Noche' });
    // The /me summary does not invent flags the backend did not send.
    expect(result?.aiEnabled).toBeUndefined();
    expect(result?.authoringEnabled).toBeUndefined();
  });

  it('keeps the real authorship and AI flags in the /me fallback', () => {
    httpService.getResponses.set(
      '/course/course-cohorts/cohort-fallback',
      throwError(() => new Error('404 Not Found')),
    );

    const mockPage: CourseCohortPageResponse = {
      content: [
        {
          id: 'cohort-fallback',
          courseBaseName: 'Sistemas Operativos',
          status: 'ACTIVE',
          startDate: '2026-08-01',
          endDate: '2026-11-30',
          professorRole: 'PROFESSOR',
          aiEnabled: false,
          authoringEnabled: true,
          calibrationStatus: 'PENDING',
        },
      ],
      page: 0,
      size: 100,
      totalElements: 1,
      totalPages: 1,
    };
    httpService.getResponses.set('/course/course-cohorts/me?size=100', of(mockPage));

    let result: CourseCohortDetail | undefined;
    service.getCohortById('cohort-fallback').subscribe(c => (result = c));

    expect(result?.aiEnabled).toBe(false);
    expect(result?.authoringEnabled).toBe(true);
    expect(result?.calibrationStatus).toBe('PENDING');
  });

  it('sends only the authoring preference when only that preference changes', () => {
    service.updateCohortConfiguration('cohort-1', { authoringEnabled: true }).subscribe();

    expect(httpService.patchEndpoint).toBe('/course/course-cohorts/cohort-1');
    expect(httpService.patchBody).toEqual({ authoringEnabled: true });
  });

  it('sends only the changed configuration fields as an object in a PATCH', () => {
    let result: CourseCohortDetail | undefined;
    service
      .updateCohortConfiguration('cohort-1', {
        endDate: '2026-08-15',
        settings: { displayName: 'Comisión 1', color: '', maxStudents: null },
      })
      .subscribe(c => (result = c));

    expect(httpService.patchEndpoint).toBe('/course/course-cohorts/cohort-1');
    expect(httpService.patchBody).toEqual({
      endDate: '2026-08-15',
      settings: { displayName: 'Comisión 1', color: '', maxStudents: null },
    });
    expect(httpService.patchOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(result?.settings).toEqual({ displayName: 'Comisión 1' });
  });

  it('posts the mandatory reason when approving an enrollment by exception', () => {
    service.approveEnrollmentException('enroll-1', 'Documentación válida').subscribe();

    expect(httpService.postEndpoint).toBe('/course/enrollments/enroll-1/approve-exception');
    expect(httpService.postBody).toEqual({ reason: 'Documentación válida' });
    // The modal shows the failure next to the reason, so the interceptor must not toast it too.
    expect(httpService.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('posts the mandatory reason when rejecting an enrollment', () => {
    service.rejectEnrollment('enroll-2', 'Fuera de padrón').subscribe();

    expect(httpService.postEndpoint).toBe('/course/enrollments/enroll-2/reject');
    expect(httpService.postBody).toEqual({ reason: 'Fuera de padrón' });
    // The modal shows the failure next to the reason, so the interceptor must not toast it too.
    expect(httpService.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('builds the invitation roster resource with search and status filter', () => {
    service.getCohortInvitationRosterResource(
      () => 'cohort-101',
      () => ' ana ',
      () => 1,
      () => 20,
      () => 'FAILED',
    );

    expect(httpService.resourceEndpoint).toBe(
      '/course/course-cohorts/cohort-101/students?page=1&size=20&search=ana&invitationStatus=FAILED',
    );
  });

  it('excludes enrolled entries when the invitation filter is ALL', () => {
    service.getCohortInvitationRosterResource(
      () => 'cohort-101',
      () => '',
      () => 0,
      () => 20,
      () => 'ALL',
    );

    expect(httpService.resourceEndpoint).toBe(
      '/course/course-cohorts/cohort-101/students?page=0&size=20',
    );
  });

  it('skips the invitation roster request without a cohort id', () => {
    service.getCohortInvitationRosterResource(
      () => null,
      () => '',
      () => 0,
      () => 20,
      () => 'ALL',
    );

    expect(httpService.resourceEndpoint).toBe('');
  });

  it('builds the invitation summary resource', () => {
    service.getInvitationSummaryResource(() => 'cohort-101');

    expect(httpService.resourceEndpoint).toBe(
      '/course/course-cohorts/cohort-101/invitations/summary',
    );
  });

  it('posts the resend invitation ids for the interceptor to convert', () => {
    service.resendInvitations('cohort-1', ['entry-1']).subscribe();

    expect(httpService.postEndpoint).toBe('/course/course-cohorts/cohort-1/invitations/resend');
    expect(httpService.postBody).toEqual({ rosterEntryIds: ['entry-1'] });
    // A one-off action: a failed request is the global toast.
    expect(httpService.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBeUndefined();
  });

  it('posts the bulk send of the entries nobody invited yet', () => {
    service.sendPendingInvitations('cohort-1').subscribe();

    expect(httpService.postEndpoint).toBe('/course/course-cohorts/cohort-1/invitations/send');
    expect(httpService.postBody).toEqual({});
    expect(httpService.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBeUndefined();
  });

  it('downloads the not-delivered report with the default status filter', () => {
    service.exportInvitationReportCsv('cohort-1').subscribe();

    expect(httpService.getEndpoint).toBe(
      '/course/course-cohorts/cohort-1/invitations/report/csv?status=FAILED%2CBOUNCED',
    );
  });

  it('rejects the report export when the cohort id is missing', () => {
    service.exportInvitationReportCsv('').subscribe({
      error: (error: Error) => expect(error.message).toBe('Falta el identificador del curso.'),
    });

    expect(httpService.getEndpoint).toBe('');
  });

  it('posts the mandatory reason when withdrawing an enrollment', () => {
    service.withdrawEnrollment('enroll-3', 'Abandono de la cursada').subscribe();

    expect(httpService.postEndpoint).toBe('/course/enrollments/enroll-3/withdraw');
    expect(httpService.postBody).toEqual({ reason: 'Abandono de la cursada' });
    // The modal shows the failure next to the reason, so the interceptor must not toast it too.
    expect(httpService.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  describe('final academic status', () => {
    const enrollment = (
      id: string,
      extra: Partial<EnrollmentResponse> = {},
    ): EnrollmentResponse => ({
      id,
      courseCohortId: 'cohort 1',
      studentId: `student-${id}`,
      status: 'VALIDATED',
      enrollmentType: 'INVITATION',
      active: true,
      createdAt: '2026-03-01T00:00:00Z',
      ...extra,
    });

    it('reads every page of the validated enrollments, quietly', async () => {
      const calls: { endpoint: string; options?: RequestOptions }[] = [];
      vi.spyOn(httpService, 'get').mockImplementation(
        <T>(endpoint: string, options?: RequestOptions): Observable<T> => {
          calls.push({ endpoint, options });
          const page = Number((options?.params as Record<string, unknown> | undefined)?.['page']);
          const content = page === 0 ? [enrollment('e1'), enrollment('e2')] : [enrollment('e3')];
          return of({ content, page, size: 100, totalElements: 3, totalPages: 2 } as T);
        },
      );

      const rows = await firstValueFrom(service.getValidatedEnrollments('cohort 1'));

      expect(rows.map(row => row.id)).toEqual(['e1', 'e2', 'e3']);
      expect(calls.map(call => call.endpoint)).toEqual([
        '/course/course-cohorts/cohort%201/enrollments',
        '/course/course-cohorts/cohort%201/enrollments',
      ]);
      expect(calls.map(call => call.options?.params)).toEqual([
        { status: 'VALIDATED', page: 0, size: 100 },
        { status: 'VALIDATED', page: 1, size: 100 },
      ]);
      // The card shows the load failure itself.
      expect(calls[0].options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('keeps only the active validated enrollments the backend returns', async () => {
      vi.spyOn(httpService, 'get').mockReturnValue(
        of({
          content: [
            enrollment('e1'),
            enrollment('e2', { active: false }),
            enrollment('e3', { status: 'PENDING' }),
          ],
          page: 0,
          size: 100,
          totalElements: 3,
          totalPages: 1,
        }),
      );

      const rows = await firstValueFrom(service.getValidatedEnrollments('cohort-1'));

      expect(rows.map(row => row.id)).toEqual(['e1']);
    });

    it('puts the batch of final statuses and returns the updated enrollments', async () => {
      httpService.putResponse = {
        items: [enrollment('e1', { finalAcademicStatus: 'REGULAR' })],
      };

      const rows = await firstValueFrom(
        service.setFinalAcademicStatuses('cohort 1', [
          { enrollmentId: 'e1', finalAcademicStatus: 'REGULAR' },
        ]),
      );

      expect(httpService.putEndpoint).toBe(
        '/course/course-cohorts/cohort%201/final-academic-statuses',
      );
      expect(httpService.putBody).toEqual({
        items: [{ enrollmentId: 'e1', finalAcademicStatus: 'REGULAR' }],
      });
      expect(rows[0].finalAcademicStatus).toBe('REGULAR');
      // The card shows the refusal next to the list.
      expect(httpService.putOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });
  });

  it('posts to reactivate an enrollment or roster entry', () => {
    service.reactivateEnrollment('enroll-3').subscribe();

    expect(httpService.postEndpoint).toBe('/course/enrollments/enroll-3/reactivate');
    expect(httpService.postBody).toEqual({});
    // The participants page toasts the failure itself.
    expect(httpService.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('queries the safe Git configuration of a cohort', () => {
    service.getCohortGitConfig('cohort-git-1').subscribe();

    expect(httpService.getEndpoint).toBe('/course/course-cohorts/cohort-git-1/git');
  });

  it('builds the reactive Git configuration resource with inline errors for the 409 state', () => {
    service.getCohortGitConfigResource(() => 'cohort-git-1');

    expect(httpService.resourceEndpoint).toBe('/course/course-cohorts/cohort-git-1/git');
    expect(httpService.resourceContext?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('skips the Git configuration request when the cohort id is not available yet', () => {
    service.getCohortGitConfigResource(() => undefined);

    expect(httpService.resourceEndpoint).toBe('');
  });

  it('posts the empty body that starts the GitHub installation flow with inline errors', () => {
    service.startCohortGithubInstallation('cohort-git-1').subscribe();

    expect(httpService.postEndpoint).toBe(
      '/course/course-cohorts/cohort-git-1/git/installations/github/start',
    );
    expect(httpService.postBody).toEqual({});
    expect(httpService.postOptions?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});
