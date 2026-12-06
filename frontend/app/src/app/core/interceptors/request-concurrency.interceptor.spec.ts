import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { requestConcurrencyInterceptor } from './request-concurrency.interceptor';

const CONTENTS = '/course/course-cohorts/cohort-1/contents?course_section_id=';
const RESTRICTIONS = '/course/course-sections/section-';

describe('requestConcurrencyInterceptor', () => {
  let http: HttpClient;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([requestConcurrencyInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('keeps at most six contents reads in flight and starts the next one as a slot frees', () => {
    for (let index = 0; index < 12; index++) {
      http.get(`${CONTENTS}${index}`).subscribe();
    }

    let remaining = 12;
    while (remaining > 0) {
      const batch = controller.match(request => request.url.includes(CONTENTS));
      expect(batch.length).toBeGreaterThan(0);
      expect(batch.length).toBeLessThanOrEqual(6);
      batch.forEach(request => request.flush([]));
      remaining -= batch.length;
    }
  });

  it('gives contents and restrictions their own budget instead of one shared queue', () => {
    for (let index = 0; index < 6; index++) {
      http.get(`${CONTENTS}${index}`).subscribe();
      http.get(`${RESTRICTIONS}${index}/restrictions`).subscribe();
    }

    const contents = controller.match(request => request.url.includes(CONTENTS));
    const restrictions = controller.match(request => request.url.includes('/restrictions'));
    expect(contents).toHaveLength(6);
    expect(restrictions).toHaveLength(6);
    contents.forEach(request => request.flush([]));
    restrictions.forEach(request => request.flush({ conditions: [], on_unmet: 'LOCKED' }));
  });

  it('releases the slot when a limited read fails', () => {
    for (let index = 0; index < 7; index++) {
      http.get(`${CONTENTS}${index}`).subscribe({ error: () => undefined });
    }

    const inFlight = controller.match(request => request.url.includes(CONTENTS));
    expect(inFlight).toHaveLength(6);

    inFlight.forEach(request => request.flush(null, { status: 503, statusText: 'Unavailable' }));

    const retried = controller.match(request => request.url.includes(CONTENTS));
    expect(retried).toHaveLength(1);
    retried[0].flush([]);
  });

  it('does not hold a place for a queued read that is cancelled', () => {
    const subscriptions = Array.from({ length: 7 }, (_, index) =>
      http.get(`${CONTENTS}${index}`).subscribe(),
    );
    subscriptions[6].unsubscribe();

    const inFlight = controller.match(request => request.url.includes(CONTENTS));
    expect(inFlight).toHaveLength(6);
    inFlight.forEach(request => request.flush([]));

    expect(controller.match(request => request.url.includes(CONTENTS))).toHaveLength(0);
  });

  it('leaves requests outside the per-section collections untouched', () => {
    http.get('/users/me').subscribe();
    http.get('/course/course-cohorts/cohort-1').subscribe();
    http.post(`${CONTENTS}section-1`, {}).subscribe();

    controller.match('/users/me').forEach(request => request.flush({}));
    controller
      .match('/course/course-cohorts/cohort-1')
      .forEach(request => request.flush({ id: 'cohort-1' }));
    controller.match(request => request.method === 'POST').forEach(request => request.flush({}));
  });
});
