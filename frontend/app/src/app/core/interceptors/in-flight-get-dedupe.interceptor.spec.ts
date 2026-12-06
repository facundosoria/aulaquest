import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { inFlightGetDedupeInterceptor } from './in-flight-get-dedupe.interceptor';

describe('inFlightGetDedupeInterceptor', () => {
  let http: HttpClient;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([inFlightGetDedupeInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    controller.verify();
  });

  it('sends one request for the same read asked twice at the same time', () => {
    const answers: unknown[] = [];
    http.get('/api/me').subscribe(answer => answers.push(answer));
    http.get('/api/me').subscribe(answer => answers.push(answer));

    controller.expectOne('/api/me').flush({ id: 1 });

    expect(answers).toEqual([{ id: 1 }, { id: 1 }]);
  });

  it('keeps reads that differ in their query or their headers apart', () => {
    http.get('/api/me?page=0').subscribe();
    http.get('/api/me?page=1').subscribe();
    http.get('/api/me?page=0', { headers: { 'Accept-Language': 'en' } }).subscribe();

    const requests = controller.match(() => true);
    expect(requests).toHaveLength(3);
    for (const request of requests) request.flush({});
  });

  it('does not cache: a read after the answer goes to the backend again', () => {
    http.get('/api/me').subscribe();
    controller.expectOne('/api/me').flush({ id: 1 });

    http.get('/api/me').subscribe();
    controller.expectOne('/api/me').flush({ id: 2 });
  });

  it('shares an error with everyone who waits for the read', () => {
    const errors: number[] = [];
    for (let caller = 0; caller < 2; caller++) {
      http
        .get('/api/me')
        .subscribe({ error: (error: { status: number }) => errors.push(error.status) });
    }

    controller.expectOne('/api/me').flush('down', { status: 503, statusText: 'Unavailable' });

    expect(errors).toEqual([503, 503]);
  });

  it('keeps the read going when one of the callers leaves', () => {
    const answers: unknown[] = [];
    const leaving = http.get('/api/me').subscribe();
    http.get('/api/me').subscribe(answer => answers.push(answer));
    leaving.unsubscribe();

    const request = controller.expectOne('/api/me');
    expect(request.cancelled).toBe(false);
    request.flush({ id: 1 });

    expect(answers).toEqual([{ id: 1 }]);
  });

  it('cancels the read when every caller leaves', () => {
    const first = http.get('/api/me').subscribe();
    const second = http.get('/api/me').subscribe();
    first.unsubscribe();
    second.unsubscribe();

    expect(controller.expectOne('/api/me').cancelled).toBe(true);
  });

  it('a read asked after a write never gets the answer of a read that left before it', () => {
    const answers: unknown[] = [];
    http.get('/api/pool').subscribe(answer => answers.push(['before', answer]));
    http.put('/api/pool', {}).subscribe();
    controller.expectOne(request => request.method === 'PUT').flush({});

    // The read that left before the write is still on its way.
    http.get('/api/pool').subscribe(answer => answers.push(['after', answer]));
    const reads = controller.match(request => request.method === 'GET');
    expect(reads).toHaveLength(2);
    reads[0].flush({ total: 1 });
    reads[1].flush({ total: 2 });

    expect(answers).toEqual([
      ['before', { total: 1 }],
      ['after', { total: 2 }],
    ]);
  });

  it('a read asked while a write is on its way is not shared after the write either', () => {
    http.get('/api/pool').subscribe();
    http.post('/api/pool/allocations', {}).subscribe();
    http.get('/api/pool').subscribe();
    controller.expectOne(request => request.method === 'POST').flush({});
    http.get('/api/pool').subscribe();

    const reads = controller.match(request => request.method === 'GET');
    expect(reads).toHaveLength(3);
    for (const read of reads) read.flush({});
  });

  it('an old read that ends does not drop the newer read that took its place', () => {
    const answers: unknown[] = [];
    http.get('/api/pool').subscribe();
    http.delete('/api/pool/1').subscribe();
    controller.expectOne(request => request.method === 'DELETE').flush({});
    http.get('/api/pool').subscribe(answer => answers.push(answer));
    const [old, newer] = controller.match(request => request.method === 'GET');
    old.flush({ total: 1 });

    // Still on its way: a third caller shares it instead of sending another read.
    http.get('/api/pool').subscribe(answer => answers.push(answer));
    controller.expectNone(request => request.method === 'GET');
    newer.flush({ total: 2 });

    expect(answers).toEqual([{ total: 2 }, { total: 2 }]);
  });

  it('never shares anything but a GET', () => {
    http.post('/api/orders', {}).subscribe();
    http.post('/api/orders', {}).subscribe();

    expect(controller.match('/api/orders')).toHaveLength(2);
  });
});
