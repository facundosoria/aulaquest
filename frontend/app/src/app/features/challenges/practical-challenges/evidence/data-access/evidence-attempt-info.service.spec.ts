import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../../../core/http';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';

import { EvidenceAttemptInfoService } from './evidence-attempt-info.service';

const ATTEMPT = 'attempt-1';
const CONTEXT_URL = `/api/practical-challenge/attempts/${ATTEMPT}`;
const CORRECTION_URL = `${CONTEXT_URL}/correction`;
const SUBMISSION_URL = `${CONTEXT_URL}/submission`;

describe('EvidenceAttemptInfoService', () => {
  let http: HttpTestingController;
  let service: EvidenceAttemptInfoService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        EvidenceAttemptInfoService,
        provideHttpClient(),
        provideHttpClientTesting(),
        provideFakeI18n(),
      ],
    });

    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(EvidenceAttemptInfoService);
  });

  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('stays idle until an attempt is selected', () => {
    TestBed.tick();

    expect(service.context.value()).toBeUndefined();
    expect(service.correction.value()).toBeUndefined();
    expect(service.submission.value()).toBeUndefined();
    http.verify();
  });

  it('reads the context, the localised correction and the submission of the selected attempt', async () => {
    service.select(ATTEMPT);
    TestBed.tick();

    const context = http.expectOne(CONTEXT_URL);
    const correction = http.expectOne(CORRECTION_URL);
    const submission = http.expectOne(SUBMISSION_URL);

    expect(correction.request.headers.get('Accept-Language')).toBe('es-AR');
    // Each section shows its own failure with Retry: none of the reads toasts.
    for (const request of [context, correction, submission]) {
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    }

    context.flush({ id: ATTEMPT, title: 'Challenge' });
    correction.flush({ attemptId: ATTEMPT, score: 80 });
    submission.flush({ attemptId: ATTEMPT, submittedAt: '2026-10-21T10:00:00Z' });

    await TestBed.inject(ApplicationRef).whenStable();

    expect(service.context.value()?.id).toBe(ATTEMPT);
    expect(service.correction.value()?.attemptId).toBe(ATTEMPT);
    expect(service.submission.value()?.attemptId).toBe(ATTEMPT);
    expect(service.submission.value()?.submittedAt).toBe('2026-10-21T10:00:00Z');
  });

  it('cancels the requests of the previous attempt when the selection changes', () => {
    service.select(ATTEMPT);
    TestBed.tick();

    const previous = [
      http.expectOne(CONTEXT_URL),
      http.expectOne(CORRECTION_URL),
      http.expectOne(SUBMISSION_URL),
    ];

    service.select('attempt-2');
    TestBed.tick();

    expect(previous.every(request => request.cancelled)).toBe(true);

    const next = [
      http.expectOne('/api/practical-challenge/attempts/attempt-2'),
      http.expectOne('/api/practical-challenge/attempts/attempt-2/correction'),
      http.expectOne('/api/practical-challenge/attempts/attempt-2/submission'),
    ];
    for (const request of next) request.flush({ attemptId: 'attempt-2' });
  });

  it('surfaces a forbidden correction without disabling the other reads', async () => {
    service.select(ATTEMPT);
    TestBed.tick();

    const context = http.expectOne(CONTEXT_URL);
    const correction = http.expectOne(CORRECTION_URL);
    const submission = http.expectOne(SUBMISSION_URL);

    context.flush({ id: ATTEMPT });
    submission.flush({ attemptId: ATTEMPT });
    correction.flush({}, { status: 403, statusText: 'Forbidden' });

    await TestBed.inject(ApplicationRef).whenStable();

    expect((service.correction.error() as HttpErrorResponse).status).toBe(403);
    expect(service.context.value()?.id).toBe(ATTEMPT);
    expect(service.submission.value()?.attemptId).toBe(ATTEMPT);
  });
});
