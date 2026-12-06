import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../../../core/http';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { ReviewMarksService } from './review-marks.service';

describe('ReviewMarksService', () => {
  let service: ReviewMarksService;
  let http: HttpTestingController;
  const base = '/api/practical-challenge';

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(ReviewMarksService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify({ ignoreCancelled: true }));

  it('uses the teacher route and snake_case write contract', () => {
    service
      .create('a1', {
        motive: 'OTHER',
        severity: 'OBSERVATION',
        rationale: 'A sufficiently detailed rationale.',
        evidenceEventIds: ['fact-1'],
        confirm: true,
      })
      .subscribe(mark => {
        expect(mark.markId).toBe('mark-1');
        expect(mark.evidenceEventIds).toEqual(['fact-1']);
        expect(mark.motive).toBe('OTHER');
        expect(mark.severity).toBe('OBSERVATION');
        expect(mark.state).toBe('CONFIRMED');
      });
    const request = http.expectOne(`${base}/assessment/attempts/a1/review-marks`);
    expect(request.request.method).toBe('POST');
    const body = request.request.body as Record<string, unknown>;
    expect(body['motive']).toBe('OTHER');
    expect(body['severity']).toBe('OBSERVATION');
    expect(body['evidence_event_ids']).toEqual(['fact-1']);
    expect(body['evidenceEventIds']).toBeUndefined();
    request.flush({
      mark_id: 'mark-1',
      evidence_event_ids: ['fact-1'],
      motive: 'OTHER',
      severity: 'OBSERVATION',
      state: 'CONFIRMED',
    });
  });

  it('sends English state codes unchanged to the state route', () => {
    service.changeState('a1', 'mark-1', 'APPEALED', 'Student contested the mark').subscribe();
    const request = http.expectOne(`${base}/assessment/attempts/a1/review-marks/mark-1/state`);
    expect(request.request.method).toBe('POST');
    // The marks section says "could not save the mark" itself.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.body).toEqual({
      state: 'APPEALED',
      note: 'Student contested the mark',
    });
    request.flush({ state: 'APPEALED' });
  });

  it('keeps the student projection on its own route and cancels on navigation', () => {
    const attempt = signal<string | undefined>('a1');
    const resource = TestBed.runInInjectionContext(() => service.myMark(attempt));
    TestBed.tick();
    const previous = http.expectOne(`${base}/attempts/a1/review-mark`);
    // The review shows "could not check the teacher review" itself: no toast.
    expect(previous.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    attempt.set('a2');
    TestBed.tick();
    expect(previous.cancelled).toBe(true);
    http
      .expectOne(`${base}/attempts/a2/review-mark`)
      .flush(null, { status: 204, statusText: 'No Content' });
    expect(resource.isLoading()).toBe(true);
  });

  it('does not read before there is an attempt', () => {
    TestBed.runInInjectionContext(() => service.marks(signal(undefined)));
    TestBed.tick();
    http.expectNone(() => true);
  });
});
