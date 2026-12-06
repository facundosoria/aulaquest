import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ChallengeImportAssetsService } from './challenge-import-assets.service';

describe('ChallengeImportAssetsService', () => {
  let http: HttpTestingController;
  let service: ChallengeImportAssetsService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(ChallengeImportAssetsService);
  });

  afterEach(() => http.verify());

  it.each([
    ['template', '/assets/challenge-create/plantilla-desafio-practico.json'],
    ['prompt', '/assets/challenge-create/prompt-desafio-practico.md'],
  ] as const)(
    'reads the %s as text, without the global error toast since the drawer shows the failure',
    (method, url) => {
      service[method]().subscribe();

      const request = http.expectOne(url);

      expect(request.request.responseType).toBe('text');
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush('contenido');
    },
  );
});
