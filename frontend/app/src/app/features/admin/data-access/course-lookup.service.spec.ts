import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { AdminCourseCatalogService } from './admin-course-catalog.service';
import { CourseLookupService, courseCohortEndpoint, isCohortId } from './course-lookup.service';

const COURSE_ID = '0776184b-80eb-4727-b626-ad50de2c057b';
const OTHER_ID = 'b6c0e3b7-b776-41a0-9ea9-d12681b0cfe9';

/** What a screen shows for a course whose name nobody could read. */
const UNNAMED = 'Curso sin nombre';

/** The cohort endpoint as it goes out: the HTTP service puts the `/api` base in front. */
const wireUrl = (id: string): string => `/api${courseCohortEndpoint(id)}`;

describe('CourseLookupService', () => {
  let service: CourseLookupService;
  let controller: HttpTestingController;
  let catalogNames: ReturnType<typeof signal<ReadonlyMap<string, string>>>;
  let ensureLoaded: ReturnType<typeof vi.fn<() => void>>;

  beforeEach(() => {
    catalogNames = signal<ReadonlyMap<string, string>>(new Map());
    ensureLoaded = vi.fn<() => void>();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: AdminCourseCatalogService, useValue: { names: catalogNames, ensureLoaded } },
        CourseLookupService,
      ],
    });
    service = TestBed.inject(CourseLookupService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('asks T02 (Cursos) for one cohort per id, as an optional lookup without a toast', () => {
    service.request([COURSE_ID]);

    const request = controller.expectOne(wireUrl(COURSE_ID));
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ course_base_name: 'Programación IV' });
  });

  it('shows the course name once T02 answers, read from snake_case', () => {
    service.request([COURSE_ID]);
    controller.expectOne(wireUrl(COURSE_ID)).flush({
      course_base_name: 'Programación IV',
    });

    expect(service.label(COURSE_ID)).toBe('Programación IV');
    expect(service.names().get(COURSE_ID)).toBe('Programación IV');
  });

  it('falls back to the display name of the settings when the course base name is empty', () => {
    service.request([COURSE_ID]);
    controller.expectOne(wireUrl(COURSE_ID)).flush({
      course_base_name: '  ',
      settings: { displayName: ' Algoritmos ' },
    });

    expect(service.label(COURSE_ID)).toBe('Algoritmos');
  });

  it('says the course has no name, never a piece of its id, while the name is pending and when T02 answers without one', () => {
    service.request([COURSE_ID]);
    expect(service.label(COURSE_ID)).toBe(UNNAMED);

    controller.expectOne(wireUrl(COURSE_ID)).flush({ course_base_name: null });
    expect(service.label(COURSE_ID)).toBe(UNNAMED);
    expect(service.label(COURSE_ID)).not.toContain(COURSE_ID.slice(0, 8));
  });

  it('names a course with the catalog even when T02 refuses to read it by id', () => {
    catalogNames.set(new Map([[COURSE_ID, 'Programación IV']]));

    expect(service.label(COURSE_ID)).toBe('Programación IV');
  });

  it('does not ask T02 for a course the catalog already names', () => {
    catalogNames.set(new Map([[COURSE_ID, 'Programación IV']]));

    service.request([COURSE_ID, OTHER_ID]);

    controller.expectNone(wireUrl(COURSE_ID));
    controller.expectOne(wireUrl(OTHER_ID)).flush({ course_base_name: 'Redes' });
  });

  it('asks the catalog to load the first time a screen needs names', () => {
    service.request([COURSE_ID]);
    controller.expectOne(wireUrl(COURSE_ID)).flush({ course_base_name: 'Redes' });

    expect(ensureLoaded).toHaveBeenCalled();
  });

  it('lists the names of the catalog together with the ones it read by id', () => {
    catalogNames.set(new Map([[COURSE_ID, 'Programación IV']]));
    service.request([OTHER_ID]);
    controller.expectOne(wireUrl(OTHER_ID)).flush({ course_base_name: 'Redes' });

    expect(service.names().get(COURSE_ID)).toBe('Programación IV');
    expect(service.names().get(OTHER_ID)).toBe('Redes');
  });

  it('keeps a course T02 refuses (403) unnamed while the others keep their names', () => {
    service.request([COURSE_ID, OTHER_ID]);
    controller
      .expectOne(wireUrl(COURSE_ID))
      .flush({ title: 'Forbidden' }, { status: 403, statusText: 'Forbidden' });
    controller.expectOne(wireUrl(OTHER_ID)).flush({ course_base_name: 'Redes' });

    expect(service.label(COURSE_ID)).toBe(UNNAMED);
    expect(service.label(OTHER_ID)).toBe('Redes');
  });

  it('prefers the display name of the cohort over the course base name, as the other screens do', () => {
    service.request([COURSE_ID]);
    controller.expectOne(wireUrl(COURSE_ID)).flush({
      course_base_name: 'Programación IV',
      settings: { displayName: 'Programación IV - 2W2' },
    });

    expect(service.label(COURSE_ID)).toBe('Programación IV - 2W2');
  });

  it('asks for an id once while it is pending or resolved, even when the call is repeated', () => {
    service.request([COURSE_ID, COURSE_ID]);
    controller.expectOne(wireUrl(COURSE_ID)).flush({ course_base_name: 'Redes' });

    service.request([COURSE_ID]);
    controller.expectNone(wireUrl(COURSE_ID));
  });

  for (const status of [400, 403, 404]) {
    it(`does not ask again for a course T02 answered with ${status}`, () => {
      service.request([COURSE_ID]);
      controller.expectOne(wireUrl(COURSE_ID)).flush(null, { status, statusText: 'Final answer' });

      service.request([COURSE_ID]);
      controller.expectNone(wireUrl(COURSE_ID));
    });
  }

  for (const status of [500, 503, 401, 408, 429, 0]) {
    it(`asks again after a transient failure (${status}), so the name can arrive`, () => {
      service.request([COURSE_ID]);
      controller.expectOne(wireUrl(COURSE_ID)).flush(null, { status, statusText: 'Transient' });
      expect(service.label(COURSE_ID)).toBe(UNNAMED);

      service.request([COURSE_ID]);
      controller.expectOne(wireUrl(COURSE_ID)).flush({ course_base_name: 'Redes' });
      expect(service.label(COURSE_ID)).toBe('Redes');
    });
  }

  it('asks again after a timeout, treating it as a retryable error', () => {
    vi.useFakeTimers();
    try {
      service.request([COURSE_ID]);
      const req = controller.expectOne(wireUrl(COURSE_ID));

      vi.advanceTimersByTime(5000);
      expect(req.cancelled).toBe(true);
      expect(service.label(COURSE_ID)).toBe(UNNAMED);

      service.request([COURSE_ID]);
      controller.expectOne(wireUrl(COURSE_ID)).flush({ course_base_name: 'Redes' });
      expect(service.label(COURSE_ID)).toBe('Redes');
    } finally {
      vi.useRealTimers();
    }
  });

  it('skips requesting the ALL sentinel from T02', () => {
    service.request(['ALL', ' all ']);
    controller.expectNone(wireUrl('ALL'));
    controller.expectNone(wireUrl('all'));
  });

  it('does not ask T02 for a course code, which is not a cohort id', () => {
    service.request(['TUP-BO-FIX-2026', COURSE_ID]);

    controller.expectNone(wireUrl('TUP-BO-FIX-2026'));
    controller.expectOne(wireUrl(COURSE_ID)).flush({ course_base_name: 'Programación IV' });
    expect(service.label('TUP-BO-FIX-2026')).toBe(UNNAMED);
  });

  it('skips blank ids, spaces included', () => {
    service.request(['', '   ']);

    controller.expectNone(wireUrl(''));
    controller.expectNone(wireUrl('   '));
    expect(service.label('')).toBe('');
    expect(service.label('   ')).toBe('');
  });

  it('trims whitespace around ids when requesting and labeling', () => {
    service.request([`  ${COURSE_ID}  `]);
    controller.expectOne(wireUrl(COURSE_ID)).flush({ course_base_name: 'Programación IV' });

    expect(service.label(`  ${COURSE_ID}  `)).toBe('Programación IV');
    expect(service.label(COURSE_ID)).toBe('Programación IV');
  });
});

describe('isCohortId', () => {
  it('accepts a UUID in either case and rejects a course code', () => {
    expect(isCohortId(COURSE_ID)).toBe(true);
    expect(isCohortId(COURSE_ID.toUpperCase())).toBe(true);
    expect(isCohortId('TUP-BO-FIX-2026')).toBe(false);
  });
});
