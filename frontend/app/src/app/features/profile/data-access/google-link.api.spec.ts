import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { GoogleLinkApi } from './google-link.api';

describe('GoogleLinkApi', () => {
  let api: GoogleLinkApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(GoogleLinkApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('leaves every failure to the panel, which explains it itself', () => {
    api.request('google-credential', false).subscribe({ error: () => undefined });
    api.confirm('123456').subscribe({ error: () => undefined });
    api.unlink().subscribe({ error: () => undefined });

    const requests = http.match(req => req.url.startsWith('/api/users/me/google-link'));
    expect(requests.map(req => `${req.request.method} ${req.request.url}`)).toEqual([
      'POST /api/users/me/google-link',
      'POST /api/users/me/google-link/confirm',
      'DELETE /api/users/me/google-link',
    ]);
    for (const req of requests) {
      expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      req.flush(null, { status: 500, statusText: 'Server Error' });
    }
  });
});
