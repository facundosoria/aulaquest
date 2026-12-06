import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { SecondaryEmailApi } from './secondary-email.api';

describe('SecondaryEmailApi', () => {
  let api: SecondaryEmailApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(SecondaryEmailApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('leaves every failure to the panel, which explains it itself', () => {
    api.request('backup@example.com').subscribe({ error: () => undefined });
    api.confirm('backup@example.com', '123456').subscribe({ error: () => undefined });
    api.resend().subscribe({ error: () => undefined });
    api.remove().subscribe({ error: () => undefined });

    const requests = http.match(req => req.url.startsWith('/api/users/me/secondary-email'));
    expect(requests.map(req => `${req.request.method} ${req.request.url}`)).toEqual([
      'POST /api/users/me/secondary-email',
      'POST /api/users/me/secondary-email/confirm',
      'POST /api/users/me/secondary-email/resend',
      'DELETE /api/users/me/secondary-email',
    ]);
    for (const req of requests) {
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      req.flush(null, { status: 500, statusText: 'Server Error' });
    }
  });
});
