import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../../../core/http';

import { EvidenceStudentService } from './evidence-student.service';

describe('EvidenceStudentService', () => {
  const identity = signal<{ attemptId: string; studentId: string; cohortId: string } | undefined>(
    undefined,
  );
  let http: HttpTestingController;
  let resource: ReturnType<EvidenceStudentService['nameResource']>;
  const url = (page: number): string =>
    `/api/course/course-cohorts/cohort-1/participants?page=${page}&size=100&role=STUDENT`;
  const settle = async (): Promise<void> => {
    TestBed.tick();
    await Promise.resolve();
    TestBed.tick();
  };

  beforeEach(() => {
    identity.set(undefined);
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    resource = TestBed.runInInjectionContext(() =>
      TestBed.inject(EvidenceStudentService).nameResource(identity),
    );
  });
  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('makes no request without authorized identity and finds the exact owner beyond page one', async () => {
    await settle();
    http.expectNone(() => true);
    identity.set({ attemptId: 'a1', cohortId: 'cohort-1', studentId: 'owner' });
    await settle();
    http
      .expectOne(url(0))
      .flush({ page: 0, totalPages: 2, content: [{ userId: 'other', fullName: 'Other Student' }] });
    http.expectOne(url(1)).flush({
      page: 1,
      totalPages: 2,
      content: [{ userId: 'owner', firstName: 'Alex', lastName: 'Example' }],
    });
    await settle();
    expect(resource.value()).toBe('Alex Example');
  });

  it('cancels the old identity read and removes its value when the attempt changes', async () => {
    identity.set({ attemptId: 'a1', cohortId: 'cohort-1', studentId: 'owner' });
    await settle();
    const pending = http.expectOne(url(0));
    // The roster depends on the teacher's role: a 403 is expected and never toasted.
    expect(pending.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    identity.set(undefined);
    await settle();
    expect(pending.cancelled).toBe(true);
    expect(resource.value()).toBeUndefined();
  });

  it('does not substitute another participant or an email when the owner has no name', async () => {
    identity.set({ attemptId: 'a1', cohortId: 'cohort-1', studentId: 'owner' });
    await settle();
    http.expectOne(url(0)).flush({
      page: 0,
      totalPages: 1,
      content: [{ userId: 'owner', email: 'private@example.test' }],
    });
    await settle();
    expect(resource.value()).toBeNull();
  });
});
