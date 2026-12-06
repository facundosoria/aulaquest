import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { CourseBaseCourse, CourseBasePageResponse, CourseBaseResponse } from './course-base.models';
import { CourseBasesService } from './course-bases.service';

describe('CourseBasesService', () => {
  let service: CourseBasesService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(CourseBasesService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lists every subject of the institution, the deactivated ones included', () => {
    let answer: CourseBaseResponse[] | undefined;
    service.listAll('institution-1').subscribe(value => (answer = value));

    const request = http.expectOne(
      r => r.method === 'GET' && r.url === '/api/course/course-base/institution/institution-1',
    );
    expect(request.request.params.get('include_inactive')).toBe('true');
    expect(request.request.params.get('page')).toBe('0');
    expect(request.request.params.get('size')).toBe('100');
    request.flush({
      content: [
        {
          id: 'piv',
          institutionId: 'institution-1',
          name: 'Programación IV',
          createdAt: '2026-03-01T00:00:00Z',
          active: false,
        },
      ],
      page: 0,
      size: 100,
      total_elements: 1,
      total_pages: 1,
    });

    expect(answer?.[0]).toMatchObject({ id: 'piv', active: false });
  });

  it('walks every page when an institution has more than one page of subjects', () => {
    let answer: CourseBaseResponse[] | undefined;
    service.listAll('institution-1').subscribe(value => (answer = value));

    const req0 = http.expectOne(
      r =>
        r.method === 'GET' &&
        r.url === '/api/course/course-base/institution/institution-1' &&
        r.params.get('page') === '0',
    );
    expect(req0.request.params.get('include_inactive')).toBe('true');
    expect(req0.request.params.get('size')).toBe('100');
    req0.flush({
      content: [
        {
          id: 'piv-1',
          institutionId: 'institution-1',
          name: 'Programación IV - Parte 1',
          createdAt: '2026-03-01T00:00:00Z',
          active: true,
        },
      ],
      page: 0,
      size: 100,
      totalElements: 2,
      totalPages: 2,
    });

    const req1 = http.expectOne(
      r =>
        r.method === 'GET' &&
        r.url === '/api/course/course-base/institution/institution-1' &&
        r.params.get('page') === '1',
    );
    expect(req1.request.params.get('include_inactive')).toBe('true');
    expect(req1.request.params.get('size')).toBe('100');
    req1.flush({
      content: [
        {
          id: 'piv-2',
          institutionId: 'institution-1',
          name: 'Programación IV - Parte 2',
          createdAt: '2026-03-02T00:00:00Z',
          active: true,
        },
      ],
      page: 1,
      size: 100,
      totalElements: 2,
      totalPages: 2,
    });

    expect(answer).toHaveLength(2);
    expect(answer?.[0].id).toBe('piv-1');
    expect(answer?.[1].id).toBe('piv-2');
  });

  it('lists paginated subjects of the institution', () => {
    let page: CourseBasePageResponse | undefined;
    service
      .listPage('institution-1', { page: 1, size: 10, includeInactive: false })
      .subscribe(res => (page = res));

    const request = http.expectOne(
      r => r.method === 'GET' && r.url === '/api/course/course-base/institution/institution-1',
    );
    expect(request.request.params.get('include_inactive')).toBe('false');
    expect(request.request.params.get('page')).toBe('1');
    expect(request.request.params.get('size')).toBe('10');
    request.flush({
      content: [
        {
          id: 'piv',
          institutionId: 'institution-1',
          name: 'Programación IV',
          createdAt: '2026-03-01T00:00:00Z',
          active: true,
        },
      ],
      page: 1,
      size: 10,
      totalElements: 11,
      totalPages: 2,
    });

    expect(page?.content).toHaveLength(1);
    expect(page?.totalElements).toBe(11);
  });

  it('edits a subject sending every field, so an emptied text is cleared', () => {
    service
      .update('piv', {
        shortName: 'PIV',
        name: 'Programación IV',
        shortDescription: '',
        longDescription: '',
      })
      .subscribe();

    const request = http.expectOne('/api/course/course-base/piv');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({
      shortName: 'PIV',
      name: 'Programación IV',
      shortDescription: '',
      longDescription: '',
    });
    request.flush({});
  });

  it('deactivates and reactivates through their own PATCH endpoints', () => {
    service.deactivate('piv').subscribe();
    service.activate('est').subscribe();

    const deactivate = http.expectOne('/api/course/course-base/piv/deactivate');
    const activate = http.expectOne('/api/course/course-base/est/activate');
    expect(deactivate.request.method).toBe('PATCH');
    expect(activate.request.method).toBe('PATCH');
    deactivate.flush(null, { status: 204, statusText: 'No Content' });
    activate.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('lists the courses of a subject from its own endpoint', () => {
    let answer: CourseBaseCourse[] | undefined;
    service.listCourses('piv').subscribe(value => (answer = value));

    const request = http.expectOne('/api/course/course-base/piv/course-cohorts');
    expect(request.request.method).toBe('GET');
    request.flush([
      {
        id: 'c1',
        courseBaseName: 'Programación IV',
        status: 'ACTIVE',
        startDate: '2026-03-01',
        endDate: '2026-07-31',
      },
    ]);

    expect(answer?.map(course => course.id)).toEqual(['c1']);
  });

  it('encodes the ids it puts in the URL', () => {
    service.deactivate('a/b').subscribe();

    http.expectOne('/api/course/course-base/a%2Fb/deactivate').flush(null);
  });

  it('never lets the interceptor toast a failure: the screen explains it next to the action', () => {
    service.listAll('institution-1').subscribe({ error: () => undefined });
    service
      .update('piv', { shortName: '', name: 'X', shortDescription: '', longDescription: '' })
      .subscribe({ error: () => undefined });
    service.deactivate('piv').subscribe({ error: () => undefined });
    service.activate('piv').subscribe({ error: () => undefined });
    service.listCourses('piv').subscribe({ error: () => undefined });

    const requests = http.match(() => true);
    expect(requests).toHaveLength(5);
    for (const request of requests) {
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush(null, { status: 500, statusText: 'Server Error' });
    }
  });
});
