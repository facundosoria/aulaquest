import { HttpResourceRef, HttpResourceRequest } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';

import { Observable, of } from 'rxjs';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { HttpGenericService, RequestOptions } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/http/http-context-tokens';

import { CohortGroupsService } from './cohort-groups.service';

interface MutationCapture {
  endpoint: string;
  body?: unknown;
  options?: RequestOptions;
}

class HttpGenericServiceStub {
  readonly getEndpoints: string[] = [];
  getPages: Record<string, unknown> = {};
  readonly resourceEndpoints: string[] = [];
  postCapture: MutationCapture | undefined;
  putCapture: MutationCapture | undefined;
  patchCapture: MutationCapture | undefined;
  deleteCapture: MutationCapture | undefined;

  resource<T>(
    urlFn: () => string | HttpResourceRequest | undefined,
  ): HttpResourceRef<T | undefined> {
    const res = urlFn();
    this.resourceEndpoints.push(typeof res === 'string' ? res : (res?.url ?? ''));
    return {} as HttpResourceRef<T | undefined>;
  }

  get<T>(endpoint: string): Observable<T> {
    this.getEndpoints.push(endpoint);
    return of(this.getPages[endpoint] as T);
  }

  post<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.postCapture = { endpoint, body, options };
    return of({} as T);
  }

  put<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.putCapture = { endpoint, body, options };
    return of({} as T);
  }

  patch<T>(endpoint: string, body: unknown, options?: RequestOptions): Observable<T> {
    this.patchCapture = { endpoint, body, options };
    return of({} as T);
  }

  delete<T>(endpoint: string, options?: RequestOptions): Observable<T> {
    this.deleteCapture = { endpoint, options };
    return of({} as T);
  }
}

describe('CohortGroupsService', () => {
  let service: CohortGroupsService;
  let http: HttpGenericServiceStub;

  beforeEach(() => {
    http = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: HttpGenericService, useValue: http }],
    });
    service = TestBed.inject(CohortGroupsService);
  });

  it('builds resources for groups and paginated student participants', () => {
    service.listGroups(() => 'cohort-1');
    service.listStudents(
      () => 'cohort-1',
      () => 2,
      () => 'Ana Pérez',
    );

    expect(http.resourceEndpoints).toEqual([
      '/course/course-cohorts/cohort-1/groups',
      '/course/course-cohorts/cohort-1/participants?role=STUDENT&page=2&size=100&search=Ana+P%C3%A9rez',
    ]);
  });

  it('reads the groups and the student participants of the cohort by its id', () => {
    service.listGroups(() => 'cohort-1');
    service.listStudents(
      () => 'cohort-1',
      () => 0,
      () => '',
    );
    service.listByRole(
      () => 'cohort-1',
      () => 'STUDENT',
      () => '',
    );

    expect(http.resourceEndpoints).toEqual([
      '/course/course-cohorts/cohort-1/groups',
      '/course/course-cohorts/cohort-1/participants?role=STUDENT&page=0&size=100',
      '/course/course-cohorts/cohort-1/participants?role=STUDENT&page=0&size=100',
    ]);
  });

  it('reads no URL for a missing cohort', () => {
    service.listGroups(() => '');
    service.listStudents(
      () => undefined,
      () => 0,
      () => '',
    );

    expect(http.resourceEndpoints.filter(endpoint => endpoint !== '')).toEqual([]);
  });

  it('reads every page of the students until the last one', () => {
    http.getPages = {
      ['/course/course-cohorts/cohort-1/participants?role=STUDENT&page=0&size=100']: {
        content: [{ userId: 'u-1' }],
        totalPages: 2,
      },
      ['/course/course-cohorts/cohort-1/participants?role=STUDENT&page=1&size=100']: {
        content: [{ userId: 'u-2' }],
        totalPages: 2,
      },
    };
    const read = TestBed.runInInjectionContext(() =>
      service.listAllStudents(() => 'cohort-1', { quiet: true }),
    );
    TestBed.tick();

    expect(http.getEndpoints.length).toBe(2);
    expect(read.students().map(student => student.userId)).toEqual(['u-1', 'u-2']);
    expect(read.loading()).toBe(false);
    expect(read.error()).toBeNull();
  });

  const skipsToast = (capture: MutationCapture | undefined): unknown =>
    capture?.options?.context?.get(SKIP_ERROR_TOAST);

  it('creates a group without the global toast: the modal shows the failure', () => {
    service.createGroup('cohort-1', { name: 'Grupo A' }).subscribe();

    expect(http.postCapture?.endpoint).toBe('/course/course-cohorts/cohort-1/groups');
    expect(http.postCapture?.body).toEqual({ name: 'Grupo A' });
    expect(skipsToast(http.postCapture)).toBe(true);
  });

  it('uses the enrollment participant id when adding and removing a membership', () => {
    service.addStudentToGroup('cohort-1', 'enrollment-1', 'group-1').subscribe();
    expect(http.putCapture?.endpoint).toContain('/participants/enrollment-1/group');
    expect(http.putCapture?.body).toEqual({ cohortGroupId: 'group-1' });
    // The groups page summarizes a bulk change itself.
    expect(skipsToast(http.putCapture)).toBe(true);

    service.removeStudentFromGroup('cohort-1', 'enrollment-1', 'group-1').subscribe();
    expect(http.deleteCapture?.endpoint).toBe(
      '/course/course-cohorts/cohort-1/participants/enrollment-1/groups/group-1',
    );
    expect(skipsToast(http.deleteCapture)).toBe(true);
  });

  it('skips the global toast for a single membership change: the page toasts it', () => {
    service.addStudentToGroup('cohort-1', 'enrollment-1', 'group-1').subscribe();
    expect(skipsToast(http.putCapture)).toBe(true);
  });

  it('moves a student to a group without the global toast', () => {
    service.moveStudentToGroup('cohort-1', 'enrollment-1', 'group-2').subscribe();

    expect(http.patchCapture?.endpoint).toBe(
      '/course/course-cohorts/cohort-1/participants/enrollment-1/group',
    );
    expect(http.patchCapture?.body).toEqual({ cohortGroupId: 'group-2' });
    expect(skipsToast(http.patchCapture)).toBe(true);
  });

  it('updates a group without the global toast: the modal shows the failure', () => {
    service.updateGroup('cohort-1', 'group-1', { name: 'Grupo Modificado' }).subscribe();

    expect(http.putCapture?.endpoint).toBe('/course/course-cohorts/cohort-1/groups/group-1');
    expect(http.putCapture?.body).toEqual({ name: 'Grupo Modificado' });
    expect(skipsToast(http.putCapture)).toBe(true);
  });

  it('deletes a group through delete endpoint', () => {
    service.deleteGroup('cohort-1', 'group-1').subscribe();

    expect(http.deleteCapture?.endpoint).toBe('/course/course-cohorts/cohort-1/groups/group-1');
    expect(skipsToast(http.deleteCapture)).toBe(true);
  });
});
