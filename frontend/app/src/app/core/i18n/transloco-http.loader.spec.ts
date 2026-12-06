import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { SKIP_CASE_CONVERSION } from '../interceptors/case-converter.interceptor';
import { TranslocoHttpLoader } from './transloco-http.loader';

describe('TranslocoHttpLoader', () => {
  let loader: TranslocoHttpLoader;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    loader = TestBed.inject(TranslocoHttpLoader);
    http = TestBed.inject(HttpTestingController);
  });

  it('requests the dictionary for the language and skips case conversion', () => {
    let result: unknown;
    loader.getTranslation('es').subscribe(value => (result = value));

    const req = http.expectOne('assets/i18n/es.json');
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_CASE_CONVERSION)).toBe(true);
    // Revalidated on every load: a deploy never pairs new code with a cached dictionary.
    expect(req.request.cache).toBe('no-cache');
    req.flush({ common: { some_key: 'valor' } });

    expect(result).toEqual({ common: { some_key: 'valor' } });
    http.verify();
  });
});
