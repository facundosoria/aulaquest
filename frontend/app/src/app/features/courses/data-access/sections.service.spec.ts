import { HttpResourceRef, HttpResourceRequest } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Observable, of } from 'rxjs';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { HttpGenericService, RequestOptions } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { SectionsService } from './sections.service';
import {
  DEFAULT_SECTION_SETTINGS,
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  SectionPageResponse,
  SectionResponse,
} from './section.models';

interface Capture {
  endpoint: string;
  body: unknown;
  options: RequestOptions | undefined;
}

function section(id: string, orderIndex: number): SectionResponse {
  return {
    id,
    courseCohortId: 'c1',
    title: `Sección ${id}`,
    description: '',
    orderIndex,
    isVisible: true,
    isActive: true,
    activeActivityCount: 0,
    settings: DEFAULT_SECTION_SETTINGS_RESPONSE,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  };
}

class HttpGenericServiceStub {
  resourceEndpoint = '';
  resourceSkipsToast: boolean | undefined;
  getEndpoint = '';
  getResponses = new Map<string, Observable<unknown>>();
  lastPost: Capture | undefined;
  lastPut: Capture | undefined;
  lastPatch: Capture | undefined;
  deleteEndpoint = '';
  deleteOptions: RequestOptions | undefined;

  resource<T>(
    urlFn: () => string | HttpResourceRequest | undefined,
  ): HttpResourceRef<T | undefined> {
    const res = urlFn();
    this.resourceEndpoint = typeof res === 'string' ? res : (res?.url ?? '');
    this.resourceSkipsToast =
      typeof res === 'object' ? res.context?.get(SKIP_ERROR_TOAST) : undefined;
    return {} as HttpResourceRef<T | undefined>;
  }

  get<T>(endpoint: string): Observable<T> {
    this.getEndpoint = endpoint;
    return (this.getResponses.get(endpoint) ?? of({} as T)) as Observable<T>;
  }

  post<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.lastPost = { endpoint, body, options };
    return of({ id: 'created' } as T);
  }

  put<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.lastPut = { endpoint, body, options };
    return of({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 } as T);
  }

  patch<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.lastPatch = { endpoint, body, options };
    return of({ ...DEFAULT_SECTION_SETTINGS_RESPONSE, revision: 2 } as T);
  }

  delete<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.deleteEndpoint = endpoint;
    this.deleteOptions = options;
    return of(undefined as T);
  }
}

describe('SectionsService', () => {
  let service: SectionsService;
  let http: HttpGenericServiceStub;

  beforeEach(() => {
    http = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: HttpGenericService, useValue: http }],
    });
    service = TestBed.inject(SectionsService);
  });

  it('builds the sections list resource with page and size', () => {
    service.listCohortSections(
      () => 'cohort-1',
      () => 2,
      () => 50,
    );
    expect(http.resourceEndpoint).toBe('/course/course-cohorts/cohort-1/sections?page=2&size=50');
  });

  it('pauses the list request when there is no cohort id', () => {
    service.listCohortSections(
      () => undefined,
      () => 0,
      () => 50,
    );
    expect(http.resourceEndpoint).toBe('');
  });

  it('builds the detail resource by section id', () => {
    service.getSectionById(() => 'sec-9');
    expect(http.resourceEndpoint).toBe('/course/course-sections/sec-9');
    // The screens show a failed load next to what failed.
    expect(http.resourceSkipsToast).toBe(true);
  });

  it('pauses the detail request when there is no section id', () => {
    service.getSectionById(() => undefined);
    expect(http.resourceEndpoint).toBe('');
  });

  it('builds the settings resource by section id', () => {
    service.getSectionSettings(() => 'sec-9');
    expect(http.resourceEndpoint).toBe('/course/course-sections/sec-9/settings');
  });

  it('creates a section with an object body; its modal shows a failure', () => {
    service.createSection('cohort-1', { title: 'Nueva', isVisible: false }).subscribe();

    expect(http.lastPost?.endpoint).toBe('/course/course-cohorts/cohort-1/sections');
    expect(http.lastPost?.body).toEqual({ title: 'Nueva', isVisible: false });
    expect(http.lastPost?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('creates a subsection through the section endpoint with its parent identifier', () => {
    service
      .createSection('cohort-1', {
        title: 'Práctica',
        parentSectionId: 'section-parent',
        isVisible: false,
      })
      .subscribe();

    expect(http.lastPost?.endpoint).toBe('/course/course-cohorts/cohort-1/sections');
    expect(http.lastPost?.body).toEqual({
      title: 'Práctica',
      parentSectionId: 'section-parent',
      isVisible: false,
    });
  });

  it('updates a section with an object body and no case-conversion bypass', () => {
    service
      .updateSection('sec-1', { title: 'Editada', description: 'd', isVisible: true })
      .subscribe();

    expect(http.lastPut?.endpoint).toBe('/course/course-sections/sec-1');
    expect(http.lastPut?.body).toEqual({ title: 'Editada', description: 'd', isVisible: true });
    // A form shows the failure itself, so by default the global toast is skipped.
    expect(http.lastPut?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('reads one section by its id, for the visibility an import applies', () => {
    service.readSection('sec-1').subscribe();

    expect(http.getEndpoint).toBe('/course/course-sections/sec-1');
  });

  it('replaces settings with the quoted If-Match revision', () => {
    service.replaceSectionSettings('sec-1', 4, DEFAULT_SECTION_SETTINGS).subscribe();

    expect(http.lastPut?.endpoint).toBe('/course/course-sections/sec-1/settings');
    expect(http.lastPut?.options?.headers).toEqual({
      'Content-Type': 'application/json',
      'If-Match': '"4"',
    });
    expect(http.lastPut?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('patches settings without sending a complete document', () => {
    const payload = { presentation: { accentColor: '#FF8800' } } as const;

    service.patchSectionSettings('sec-1', 5, payload).subscribe();

    expect(http.lastPatch?.endpoint).toBe('/course/course-sections/sec-1/settings');
    expect(http.lastPatch?.body).toEqual(payload);
    expect(http.lastPatch?.options?.headers).toEqual({
      'Content-Type': 'application/json',
      'If-Match': '"5"',
    });
  });

  it('reorders sections sending the complete ordered id set; the page toasts a failure', () => {
    service.reorderSections('cohort-1', ['a', 'b', 'c']).subscribe();

    expect(http.lastPut?.endpoint).toBe('/course/course-cohorts/cohort-1/sections/order');
    expect(http.lastPut?.body).toEqual({ orderedSectionIds: ['a', 'b', 'c'] });
    expect(http.lastPut?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('deletes (baja) a section by id', () => {
    service.deleteSection('sec-2').subscribe();
    expect(http.deleteEndpoint).toBe('/course/course-sections/sec-2');
  });

  it('marks a section as completed for the enrolled student', () => {
    service.completeSection('sec-2').subscribe();

    expect(http.lastPut?.endpoint).toBe('/course/course-sections/sec-2/completion');
    expect(http.lastPut?.body).toBeNull();
    // A one-off action: a failure is the global toast.
    expect(http.lastPut?.options).toBeUndefined();
  });

  it('removes a section completion mark for the enrolled student', () => {
    service.uncompleteSection('sec-2').subscribe();

    expect(http.deleteEndpoint).toBe('/course/course-sections/sec-2/completion');
    expect(http.deleteOptions).toBeUndefined();
  });

  it('walks every page to collect all active sections', () => {
    const page0: SectionPageResponse = {
      content: [section('a', 0), section('b', 1)],
      page: 0,
      size: 2,
      totalElements: 3,
      totalPages: 2,
    };
    const page1: SectionPageResponse = {
      content: [section('c', 2)],
      page: 1,
      size: 2,
      totalElements: 3,
      totalPages: 2,
    };
    http.getResponses.set('/course/course-cohorts/cohort-1/sections?page=0&size=50', of(page0));
    http.getResponses.set('/course/course-cohorts/cohort-1/sections?page=1&size=50', of(page1));

    let result: SectionResponse[] = [];
    service.getAllActiveSections('cohort-1').subscribe(sections => (result = sections));

    expect(result.map(s => s.id)).toEqual(['a', 'b', 'c']);
  });
});
