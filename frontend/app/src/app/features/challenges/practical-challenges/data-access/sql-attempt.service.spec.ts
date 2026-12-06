import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpContext, HttpResourceRef } from '@angular/common/http';

import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { SKIP_CASE_CONVERSION } from '../../../../core/interceptors/case-converter.interceptor';

import { SqlAttemptService } from './sql-attempt.service';

interface CapturedRequest {
  readonly url: string;
  readonly context?: HttpContext;
}

class HttpGenericServiceStub {
  readonly callbacks: (() => CapturedRequest | undefined)[] = [];
  readonly post = vi.fn(() =>
    of({ status: 'OK', columns: ['a'], rows: [[1]], row_count: 1, duration_ms: 3 }),
  );

  resource<T>(request: () => CapturedRequest | undefined): HttpResourceRef<T | undefined> {
    this.callbacks.push(request);
    return {} as HttpResourceRef<T | undefined>;
  }
}

describe('SqlAttemptService', () => {
  const setup = (): { http: HttpGenericServiceStub; service: SqlAttemptService } => {
    const http = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: http }],
    });
    return { http, service: TestBed.inject(SqlAttemptService) };
  };

  it('keeps the read idle until an id is given, then reads /sql in wire form', () => {
    const { http, service } = setup();
    const id = signal<string | undefined>(undefined);

    TestBed.runInInjectionContext(() => service.viewResource(() => id()));
    expect(http.callbacks[0]()).toBeUndefined();

    id.set('attempt-1');
    const request = http.callbacks[0]();
    expect(request?.url).toBe('/practical-challenge/attempts/attempt-1/sql');
    expect(request?.context?.get(SKIP_CASE_CONVERSION)).toBe(true);
    expect(request?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('runs a script with a POST of its text and maps the outcome', () => {
    const { http, service } = setup();
    let outcome: unknown;

    service.run('attempt-1', 'SELECT 1').subscribe(value => (outcome = value));

    const [url, body, options] = http.post.mock.calls[0] as unknown as [
      string,
      unknown,
      { context: HttpContext },
    ];
    expect(url).toBe('/practical-challenge/attempts/attempt-1/sql/run');
    expect(body).toEqual({ sql: 'SELECT 1' });
    expect(options.context.get(SKIP_CASE_CONVERSION)).toBe(true);
    expect(outcome).toMatchObject({ status: 'OK', rowCount: 1, durationMs: 3 });
  });
});
