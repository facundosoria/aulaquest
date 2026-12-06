import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { StudentOrdersService } from './student-orders.service';

/** Verify the raw Spring contract rather than an invented API envelope. */
describe('StudentOrdersService', () => {
  let service: StudentOrdersService;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(StudentOrdersService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());
  it('uses zero-based wire pages and no client identity headers', () => {
    const page = signal(1);
    TestBed.runInInjectionContext(() => service.history(signal('course 1'), page));
    TestBed.tick();
    const request = http.expectOne(r => r.url === '/api/market/orders');
    expect(request.request.params.get('courseId')).toBe('course 1');
    expect(request.request.params.get('page')).toBe('0');
    expect(request.request.params.get('size')).toBe('10');
    expect(request.request.headers.has('X-User-Id')).toBe(false);
    // The page shows its own error state.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ content: [], page: { number: 0, size: 10, totalElements: 0, totalPages: 0 } });
    page.set(2);
    TestBed.tick();
    const second = http.expectOne(r => r.url === '/api/market/orders');
    expect(second.request.params.get('page')).toBe('1');
    second.flush({ content: [], page: { totalPages: 2 } });
  });
  it('follows a reactive page size', () => {
    const size = signal(7);
    TestBed.runInInjectionContext(() => service.history(signal('course 1'), signal(1), size));
    TestBed.tick();
    http
      .expectOne(r => r.url === '/api/market/orders' && r.params.get('size') === '7')
      .flush({ content: [], page: { number: 0, size: 7, totalElements: 0, totalPages: 0 } });
    size.set(4);
    TestBed.tick();
    http
      .expectOne(r => r.url === '/api/market/orders' && r.params.get('size') === '4')
      .flush({ content: [], page: { number: 0, size: 4, totalElements: 0, totalPages: 0 } });
  });
  it('does not request a history without course context', () => {
    TestBed.runInInjectionContext(() => service.history(signal(undefined), signal(1)));
    TestBed.tick();
    http.expectNone(() => true);
  });
  it('encodes the detail id and remains idle after tracking stops', () => {
    const id = signal<string | undefined>('order /1');
    TestBed.runInInjectionContext(() => service.detail(id));
    TestBed.tick();
    const request = http.expectOne('/api/market/orders/order%20%2F1');
    // Polled in the background: a failed read must not toast on every tick.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ orderId: 'order /1' });
    id.set(undefined);
    TestBed.tick();
    http.expectNone(() => true);
  });
});
