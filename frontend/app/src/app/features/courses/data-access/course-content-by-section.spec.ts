import { ResourceRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { HttpGenericService, RequestOptions } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { CourseContent } from './course-content.models';
import { CourseContentService } from './course-content.service';

function link(id: string, courseSectionId: string): CourseContent {
  return {
    id,
    courseCohortId: 'c1',
    courseSectionId,
    type: 'LINK',
    title: id,
    externalUrl: 'https://example.com',
    fileName: null,
    contentType: null,
    size: null,
    status: 'READY',
    createdDatetime: '2026-01-01T00:00:00Z',
  };
}

/** Answers each section read with the contents of that section. */
class SectionReadsStub {
  readonly gets: string[] = [];
  readonly options: (RequestOptions | undefined)[] = [];
  failing = false;
  contents: Record<string, CourseContent[]> = {};

  get<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.gets.push(endpoint);
    this.options.push(options);
    if (this.failing) {
      return throwError(() => new Error('down'));
    }
    const sectionId = endpoint.split('course_section_id=')[1] ?? '';
    return of((this.contents[sectionId] ?? []) as T);
  }
}

describe('CourseContentService.listContentsBySection', () => {
  let http: SectionReadsStub;
  let service: CourseContentService;

  beforeEach(() => {
    http = new SectionReadsStub();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        CourseContentService,
        { provide: HttpGenericService, useValue: http },
      ],
    });
    service = TestBed.inject(CourseContentService);
  });

  function read(
    cohortId: string | undefined,
    sectionIds: readonly string[],
  ): ResourceRef<Record<string, CourseContent[]> | undefined> {
    const resource = TestBed.runInInjectionContext(() =>
      service.listContentsBySection(
        () => cohortId,
        () => sectionIds,
      ),
    );
    TestBed.tick();
    return resource;
  }

  it('reads every section and keys the contents by section', () => {
    http.contents = {
      s1: [link('a', 's1'), link('b', 's1')],
      s2: [link('c', 's2')],
    };

    const resource = read('c1', ['s1', 's2']);

    expect(http.gets).toEqual([
      '/course/course-cohorts/c1/contents?course_section_id=s1',
      '/course/course-cohorts/c1/contents?course_section_id=s2',
    ]);
    expect(resource.value()).toEqual(http.contents);
  });

  it('reads quietly: a failed count shows no error toast', () => {
    read('c1', ['s1']);

    expect(http.options[0]?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('holds an empty record for a cohort without sections, with no read', () => {
    const resource = read('c1', []);

    expect(http.gets).toEqual([]);
    expect(resource.value()).toEqual({});
  });

  it('waits for the cohort before reading', () => {
    const resource = read(undefined, ['s1']);

    expect(http.gets).toEqual([]);
    expect(resource.value()).toBeUndefined();
  });

  it('reports a failure of any section read', () => {
    http.failing = true;

    const resource = read('c1', ['s1', 's2']);

    expect(resource.error()).toBeTruthy();
  });
});
