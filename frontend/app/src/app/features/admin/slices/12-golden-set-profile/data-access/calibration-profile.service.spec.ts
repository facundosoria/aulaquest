import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth-context.tokens';
import { SKIP_CASE_CONVERSION } from '../../../../../core/interceptors/case-converter.interceptor';

import {
  CALIBRATION_PROFILE_ENDPOINT,
  CalibrationProfileService,
} from './calibration-profile.service';

const URL = '/api/llm/admin/institutional-calibration/profile';

describe('CalibrationProfileService', () => {
  let service: CalibrationProfileService;
  let httpTesting: HttpTestingController;

  /** Lets the resource send its request and, after a flush, publish the answer. */
  async function settle(): Promise<void> {
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(CalibrationProfileService);
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpTesting.verify());

  it('names the llm-service endpoint of the profile', () => {
    expect(CALIBRATION_PROFILE_ENDPOINT).toBe('/llm/admin/institutional-calibration/profile');
  });

  it('asks the facade for the profile at its resolved URL, skipping the case converter', async () => {
    const profile = TestBed.runInInjectionContext(() => service.profileResource());
    TestBed.tick();

    const req = httpTesting.expectOne(URL);
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_CASE_CONVERSION)).toBe(true);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({ golden_set_version_id: 'g-1', extra: { kept: true } });
    await settle();

    expect(profile.value()).toEqual({ golden_set_version_id: 'g-1', extra: { kept: true } });
  });

  it('reports the 409 of a missing profile as the error, for the page to show it as empty', async () => {
    const profile = TestBed.runInInjectionContext(() => service.profileResource());
    TestBed.tick();

    httpTesting
      .expectOne(URL)
      .flush(
        { detail: 'No hay perfil institucional configurado' },
        { status: 409, statusText: 'Conflict' },
      );
    await settle();

    expect((profile.error() as HttpErrorResponse).status).toBe(409);
  });

  it('reports the failure of the facade as the error of the resource', async () => {
    const profile = TestBed.runInInjectionContext(() => service.profileResource());
    TestBed.tick();

    httpTesting
      .expectOne(URL)
      .flush(
        { status: 503, message: 'T07 down' },
        { status: 503, statusText: 'Service Unavailable' },
      );
    await settle();

    expect((profile.error() as HttpErrorResponse).status).toBe(503);
  });
});
