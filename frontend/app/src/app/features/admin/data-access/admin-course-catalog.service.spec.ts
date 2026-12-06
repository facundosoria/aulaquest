import { DestroyRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Observable, Subject, of, throwError } from 'rxjs';

import { vi } from 'vitest';

import { HttpGenericService } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { Capability, PermissionsService } from '../../../core/services/permissions.service';
import { ToastService } from '../../../core/services/toast.service';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import type { CourseCohortPageResponse } from '../../courses/data-access/course-cohort.models';
import {
  AdminCourseCatalogService,
  COURSE_CATALOG_DETAIL_CONCURRENCY,
  COURSE_CATALOG_PAGE_SIZE,
  courseCatalogCohortEndpoint,
  courseCatalogPageEndpoint,
} from './admin-course-catalog.service';

type Cohort = CourseCohortPageResponse['content'][number];

function cohort(overrides: Partial<Cohort> & Pick<Cohort, 'id'>): Cohort {
  return {
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-03-02',
    endDate: '2026-07-10',
    professorRole: 'PROFESSOR',
    ...overrides,
  };
}

function page(content: Cohort[], pageNumber = 0, totalPages = 1): CourseCohortPageResponse {
  return {
    content,
    page: pageNumber,
    size: COURSE_CATALOG_PAGE_SIZE,
    totalElements: content.length,
    totalPages,
  };
}

describe('AdminCourseCatalogService', () => {
  let get: ReturnType<typeof vi.fn<(url: string, options?: unknown) => Observable<unknown>>>;
  const canPick = signal(true);
  const userId = signal<string | null>('user-1');
  const scopeRevision = signal(0);
  let toastError: ReturnType<typeof vi.fn<(title: string) => string>>;

  function create(): AdminCourseCatalogService {
    toastError = vi.fn<(title: string) => string>(() => 'toast-id');
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: { get } },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: Capability): boolean =>
              capability === 'pickTeacherPanelCourse' && canPick(),
          },
        },
        { provide: TokenStoreService, useValue: { userId, scopeRevision } },
        { provide: ToastService, useValue: { error: toastError } },
        provideSpanishI18n(),
      ],
    });
    return TestBed.inject(AdminCourseCatalogService);
  }

  /** Requests for pages of the list, leaving out the cohorts read by id to name them. */
  function pageCalls(): number {
    return get.mock.calls.filter(([url]) => url.startsWith('/course/course-cohorts/me?')).length;
  }

  beforeEach(() => {
    canPick.set(true);
    userId.set('user-1');
    scopeRevision.set(0);
    get = vi.fn<(url: string, options?: unknown) => Observable<unknown>>(() => of(page([])));
  });

  it('ensureLoaded_neverCalled_sendsNothing', () => {
    const service = create();
    TestBed.tick();

    expect(get).not.toHaveBeenCalled();
    expect(service.state()).toBe('idle');
  });

  it('ensureLoaded_roleThatCannotPickACourse_sendsNothingAndStaysIdle', () => {
    canPick.set(false);
    const service = create();

    service.ensureLoaded();
    TestBed.tick();

    expect(get).not.toHaveBeenCalled();
    expect(service.state()).toBe('idle');
  });

  it('ensureLoaded_asksTheFirstPageAsAnOptionalReadWithoutAToast', () => {
    const service = create();

    service.ensureLoaded();
    TestBed.tick();

    expect(get).toHaveBeenCalledTimes(1);
    const [url, options] = get.mock.calls[0] as [
      string,
      { context: { get: (token: unknown) => unknown } },
    ];
    expect(url).toBe(courseCatalogPageEndpoint(0));
    expect(url).toBe('/course/course-cohorts/me?page=0&size=100');
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('ensureLoaded_calledTwice_asksOnce', () => {
    const service = create();

    service.ensureLoaded();
    service.ensureLoaded();
    TestBed.tick();

    expect(get).toHaveBeenCalledTimes(1);
  });

  it('whileTheAnswerIsPending_isLoading', () => {
    const pending = new Subject<CourseCohortPageResponse>();
    get.mockReturnValue(pending);
    const service = create();

    service.ensureLoaded();
    TestBed.tick();

    expect(service.state()).toBe('loading');
  });

  it('answer_isReadyAndNamesEveryCourseByItsDisplayName', () => {
    get.mockReturnValue(
      of(
        page([
          cohort({ id: 'c1', courseBaseName: 'Programación IV' }),
          cohort({
            id: 'c2',
            courseBaseName: 'Bases de Datos',
            settings: { displayName: 'Bases de Datos - 2W2' },
          }),
        ]),
      ),
    );
    const service = create();

    service.ensureLoaded();
    TestBed.tick();

    expect(service.state()).toBe('ready');
    expect(service.names().get('c1')).toBe('Programación IV');
    expect(service.names().get('c2')).toBe('Bases de Datos - 2W2');
  });

  it('answer_courseWithoutAName_isListedButNotNamed', () => {
    get.mockReturnValue(
      of(page([cohort({ id: 'c1', courseBaseName: '  ' }), cohort({ id: 'c2' })])),
    );
    const service = create();

    service.ensureLoaded();
    TestBed.tick();

    expect(service.entries().map(entry => entry.id)).toContain('c1');
    expect(service.names().has('c1')).toBe(false);
    expect(service.names().get('c2')).toBe('Programación IV');
  });

  it('answer_exposesSubjectFromCourseBaseName', () => {
    get.mockReturnValue(
      of(
        page([
          cohort({
            id: 'c1',
            courseBaseName: '  Bases de Datos  ',
            settings: { displayName: 'Bases de Datos - 2W2' },
          }),
          cohort({
            id: 'c2',
            courseBaseName: 'Programación IV',
          }),
          {
            ...cohort({ id: 'c3', courseBaseName: '  ' }),
            courseBaseName: undefined as unknown as string,
          },
        ]),
      ),
    );
    const service = create();

    service.ensureLoaded();
    TestBed.tick();

    const byId = new Map(service.entries().map(entry => [entry.id, entry]));
    expect(byId.get('c1')?.name).toBe('Bases de Datos - 2W2');
    expect(byId.get('c1')?.subject).toBe('Bases de Datos');
    expect(byId.get('c2')?.name).toBe('Programación IV');
    expect(byId.get('c2')?.subject).toBe('Programación IV');
    expect(byId.get('c3')?.subject).toBe('');
  });

  it('entries_areAlphabeticalByNameIgnoringCaseAndAccents', () => {
    get.mockReturnValue(
      of(
        page([
          cohort({ id: 'z', courseBaseName: 'Redes' }),
          cohort({ id: 'a', courseBaseName: 'álgebra' }),
          cohort({ id: 'b', courseBaseName: 'Bases de Datos' }),
          cohort({ id: 'p', courseBaseName: 'programación I' }),
        ]),
      ),
    );
    const service = create();

    service.ensureLoaded();
    TestBed.tick();

    expect(service.entries().map(entry => entry.id)).toEqual(['a', 'b', 'p', 'z']);
  });

  it('entries_sameName_theMostRecentStartComesFirst', () => {
    get.mockReturnValue(
      of(
        page([
          cohort({ id: 'old', startDate: '2025-03-03' }),
          cohort({ id: 'new', startDate: '2026-03-02' }),
        ]),
      ),
    );
    const service = create();

    service.ensureLoaded();
    TestBed.tick();

    expect(service.entries().map(entry => entry.id)).toEqual(['new', 'old']);
  });

  it('answer_severalPages_asksTheRestAndMergesAllOfThem', () => {
    get.mockImplementation((url: string) =>
      of(
        url === courseCatalogPageEndpoint(0)
          ? page([cohort({ id: 'c1', courseBaseName: 'A' })], 0, 3)
          : url === courseCatalogPageEndpoint(1)
            ? page([cohort({ id: 'c2', courseBaseName: 'B' })], 1, 3)
            : page([cohort({ id: 'c3', courseBaseName: 'C' })], 2, 3),
      ),
    );
    const service = create();

    service.ensureLoaded();
    TestBed.tick();

    expect(pageCalls()).toBe(3);
    expect(service.entries().map(entry => entry.id)).toEqual(['c1', 'c2', 'c3']);
  });

  it('failure_isAnErrorWithNoCourses_andNeverBreaksTheScreen', () => {
    get.mockReturnValue(throwError(() => new Error('403')));
    const service = create();

    service.ensureLoaded();
    TestBed.tick();

    expect(service.state()).toBe('error');
    expect(service.entries()).toEqual([]);
    expect(service.names().size).toBe(0);
  });

  it('failure_saysOnceWhatHappenedAndWhatToDo_neverTheErrorItself (ERR-063)', () => {
    get.mockReturnValue(throwError(() => new Error('Http failure response for /course: 500')));
    const service = create();

    service.ensureLoaded();
    TestBed.tick();
    service.ensureLoaded();
    TestBed.tick();

    expect(toastError).toHaveBeenCalledTimes(1);
    expect(toastError).toHaveBeenCalledWith(
      'No se pudieron cargar los cursos. Revisá tu conexión y recargá la página.',
    );
  });

  it('failure_withAScreenThatExplainsIt_raisesNoToastOnTopOfIt', () => {
    get.mockReturnValue(throwError(() => new Error('Http failure response for /course: 500')));
    const service = create();
    const screen = TestBed.inject(DestroyRef);
    service.explainFailuresWhileOnDisplay(screen);

    service.ensureLoaded();
    TestBed.tick();

    expect(service.state()).toBe('error');
    expect(toastError).not.toHaveBeenCalled();
  });

  it('reload_afterAFailure_readsTheCoursesAgain', () => {
    get.mockReturnValue(throwError(() => new Error('Http failure response for /course: 500')));
    const service = create();
    service.ensureLoaded();
    TestBed.tick();
    expect(service.state()).toBe('error');

    get.mockReturnValue(of(page([cohort({ id: 'c1' })])));
    service.reload();
    TestBed.tick();

    expect(service.state()).toBe('ready');
    expect(service.entries().map(entry => entry.id)).toEqual(['c1']);
  });

  it('reload_withTheCoursesRead_keepsThemOnScreenUntilTheNewListArrives', () => {
    get.mockReturnValue(of(page([cohort({ id: 'c1' })])));
    const service = create();
    service.ensureLoaded();
    TestBed.tick();
    const answer = new Subject<CourseCohortPageResponse>();
    get.mockReturnValue(answer);

    service.reload();
    TestBed.tick();
    expect(service.state()).toBe('ready');
    expect(service.entries().map(entry => entry.id)).toEqual(['c1']);

    answer.next(page([cohort({ id: 'c1' }), cohort({ id: 'c2' })]));
    answer.complete();
    expect(service.entries().map(entry => entry.id)).toEqual(['c1', 'c2']);
  });

  it('reload_thatFails_keepsTheCoursesAlreadyRead_withoutANotice', () => {
    get.mockReturnValue(of(page([cohort({ id: 'c1' })])));
    const service = create();
    service.ensureLoaded();
    TestBed.tick();
    get.mockReturnValue(throwError(() => new Error('Http failure response for /course: 503')));

    service.reload();
    TestBed.tick();

    expect(service.state()).toBe('ready');
    expect(service.entries().map(entry => entry.id)).toEqual(['c1']);
    expect(toastError).not.toHaveBeenCalled();
  });

  it('success_raisesNoNotice', () => {
    get.mockReturnValue(of(page([cohort({ id: 'c1' })])));
    const service = create();

    service.ensureLoaded();
    TestBed.tick();

    expect(toastError).not.toHaveBeenCalled();
  });

  it('anotherUser_dropsTheCoursesOfThePreviousOneAndAsksAgain', () => {
    get.mockReturnValueOnce(of(page([cohort({ id: 'c1' })])));
    const service = create();
    service.ensureLoaded();
    TestBed.tick();
    expect(service.entries().length).toBe(1);

    get.mockReturnValueOnce(of(page([cohort({ id: 'c9', courseBaseName: 'Otro' })])));
    userId.set('user-2');
    TestBed.tick();

    expect(pageCalls()).toBe(2);
    expect(service.entries().map(entry => entry.id)).toEqual(['c9']);
  });

  it('organizationChanged_dropsPriorCoursesAndReloads', () => {
    get.mockReturnValueOnce(of(page([cohort({ id: 'c1', courseBaseName: 'Org A' })])));
    const service = create();
    service.ensureLoaded();
    TestBed.tick();
    expect(service.names().get('c1')).toBe('Org A');

    get.mockReturnValueOnce(of(page([cohort({ id: 'c2', courseBaseName: 'Org B' })])));
    scopeRevision.set(1);
    TestBed.tick();

    expect(pageCalls()).toBe(2);
    expect(service.entries().map(entry => entry.id)).toEqual(['c2']);
    expect(service.names().has('c1')).toBe(false);
    expect(service.names().get('c2')).toBe('Org B');
  });

  it('signedOut_dropsTheCourses', () => {
    get.mockReturnValue(of(page([cohort({ id: 'c1' })])));
    const service = create();
    service.ensureLoaded();
    TestBed.tick();

    userId.set(null);
    TestBed.tick();

    expect(service.entries()).toEqual([]);
    expect(service.state()).toBe('idle');
  });

  describe('cohorts listed without their settings (T02 list to an ADMIN)', () => {
    function answer(list: Cohort[], details: Record<string, Observable<unknown>>): void {
      get.mockImplementation((url: string) => {
        if (url === courseCatalogPageEndpoint(0)) return of(page(list));
        const id = Object.keys(details).find(key => url === courseCatalogCohortEndpoint(key));
        return id ? details[id] : throwError(() => new Error(`unexpected ${url}`));
      });
    }

    it('withoutSettings_readsTheCohortByIdAndNamesItAsTheTeacherSeesIt', () => {
      answer([cohort({ id: 'bd6', courseBaseName: 'Bases de Datos III', settings: undefined })], {
        bd6: of(
          cohort({ id: 'bd6', settings: { displayName: 'Bases de Datos VI - Cohorte 2027' } }),
        ),
      });
      const service = create();

      service.ensureLoaded();
      TestBed.tick();

      expect(service.state()).toBe('ready');
      expect(service.names().get('bd6')).toBe('Bases de Datos VI - Cohorte 2027');
      const [, options] = get.mock.calls.find(
        ([url]) => url === courseCatalogCohortEndpoint('bd6'),
      ) as [string, { context: { get: (token: unknown) => unknown } }];
      expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('nullSettings_alsoReadsTheCohortById', () => {
      answer(
        [
          cohort({
            id: 'c1',
            courseBaseName: 'Programación III',
            settings: null as unknown as Record<string, unknown>,
          }),
        ],
        { c1: of(cohort({ id: 'c1', settings: { displayName: 'GitHub — La Ruta del Código' } })) },
      );
      const service = create();

      service.ensureLoaded();
      TestBed.tick();

      expect(service.names().get('c1')).toBe('GitHub — La Ruta del Código');
    });

    it('withSettings_isNotReadAgain', () => {
      answer([cohort({ id: 'c1', settings: { displayName: 'Propio' } })], {});
      const service = create();

      service.ensureLoaded();
      TestBed.tick();

      expect(get).toHaveBeenCalledTimes(1);
      expect(service.names().get('c1')).toBe('Propio');
    });

    it('detailFails_keepsTheCourseNameAndTheRestOfTheCatalog', () => {
      answer(
        [
          cohort({ id: 'ok', courseBaseName: 'Redes' }),
          cohort({ id: 'ko', courseBaseName: 'Inglés' }),
        ],
        {
          ok: of(cohort({ id: 'ok', settings: { displayName: 'Redes 2026' } })),
          ko: throwError(() => new Error('403')),
        },
      );
      const service = create();

      service.ensureLoaded();
      TestBed.tick();

      expect(service.state()).toBe('ready');
      expect(service.names().get('ok')).toBe('Redes 2026');
      expect(service.names().get('ko')).toBe('Inglés');
      expect(toastError).not.toHaveBeenCalled();
    });

    it('detailWithoutSettings_keepsTheCourseName', () => {
      answer([cohort({ id: 'c1', courseBaseName: 'Inglés' })], { c1: of(cohort({ id: 'c1' })) });
      const service = create();

      service.ensureLoaded();
      TestBed.tick();

      expect(service.names().get('c1')).toBe('Inglés');
    });

    it('ownNames_areSortedByTheNameShown', () => {
      answer(
        [
          cohort({ id: 'first', courseBaseName: 'Zoología' }),
          cohort({ id: 'second', courseBaseName: 'Álgebra' }),
        ],
        {
          first: of(cohort({ id: 'first', settings: { displayName: 'Aritmética' } })),
          second: of(cohort({ id: 'second', settings: { displayName: 'Biología' } })),
        },
      );
      const service = create();

      service.ensureLoaded();
      TestBed.tick();

      expect(service.entries().map(entry => entry.id)).toEqual(['first', 'second']);
    });

    it('manyCohorts_areReadAFewAtATime', () => {
      const list = Array.from({ length: COURSE_CATALOG_DETAIL_CONCURRENCY + 3 }, (_, index) =>
        cohort({ id: `c${index}` }),
      );
      const pending = new Map(list.map(item => [item.id, new Subject<unknown>()]));
      answer(
        list,
        Object.fromEntries([...pending].map(([id, subject]) => [id, subject.asObservable()])),
      );
      const service = create();

      service.ensureLoaded();
      TestBed.tick();

      expect(get).toHaveBeenCalledTimes(1 + COURSE_CATALOG_DETAIL_CONCURRENCY);
      expect(service.state()).toBe('loading');

      for (const [id, subject] of pending) {
        subject.next(cohort({ id, settings: { displayName: `Curso ${id}` } }));
        subject.complete();
      }
      TestBed.tick();

      expect(get).toHaveBeenCalledTimes(1 + list.length);
      expect(service.state()).toBe('ready');
      expect(service.names().get('c8')).toBe('Curso c8');
    });
  });
});
