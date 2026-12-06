import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../core/services/permissions.service';
import { AuthoringParametersService } from './authoring-parameters.service';

const URL = '/api/engine-challenge/challenges/authoring-parameters';

describe('AuthoringParametersService', () => {
  const canAuthor = signal(true);
  let http: HttpTestingController;

  function create(): AuthoringParametersService {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpGenericService,
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean => capability === 'authorChallenges' && canAuthor(),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    const service = TestBed.inject(AuthoringParametersService);
    TestBed.tick();
    return service;
  }

  beforeEach(() => canAuthor.set(true));

  afterEach(() => http.verify());

  it('reads the Backoffice parameters, converting the wire names', async () => {
    const service = create();

    const req = http.expectOne(URL);
    expect(req.request.method).toBe('GET');
    req.flush({
      max_retries: 5,
      xp_by_difficulty: { easy: 100, medium: 250, hard: 500 },
      xp_by_complexity: { low: 10, medium: 20, high: 30 },
      quality_variation_percent: 15,
      ai_adjustment_percent: 20,
      versions: { 'PAR-13': 3 },
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(service.parameters()?.maxRetries).toBe(5);
    expect(service.parameters()?.xpByDifficulty['hard']).toBe(500);
    expect(service.parameters()?.qualityVariationPercent).toBe(15);
    expect(service.parameters()?.aiAdjustmentPercent).toBe(20);
    expect(service.maxRetries()).toBe(5);
  });

  it('is empty until the engine answers', () => {
    const service = create();

    expect(service.parameters()).toBeNull();
    expect(service.maxRetries()).toBeNull();
    http.expectOne(URL).flush({});
  });

  it('asks quietly: a failure must not raise the global error toast', () => {
    create();

    const req = http.expectOne(URL);

    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({}, { status: 404, statusText: 'Not Found' });
  });

  it('says it failed only after the engine answered with an error, not while loading or on success', async () => {
    const service = create();
    expect(service.failed()).toBe(false);

    http.expectOne(URL).flush({}, { status: 500, statusText: 'Server Error' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(service.failed()).toBe(true);
    expect(service.parameters()).toBeNull();
  });

  it('reads the parameters again on reload and stops saying it failed once they arrive', async () => {
    const service = create();
    http.expectOne(URL).flush({}, { status: 500, statusText: 'Server Error' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(service.failed()).toBe(true);

    service.reload();
    TestBed.tick();
    http.expectOne(URL).flush({ max_retries: 5, xp_by_difficulty: { easy: 100 } });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(service.failed()).toBe(false);
    expect(service.maxRetries()).toBe(5);
  });

  it('does not say it failed when the user cannot author challenges and nothing was asked', () => {
    canAuthor.set(false);
    const service = create();

    http.expectNone(URL);
    expect(service.failed()).toBe(false);
  });

  it('stays empty when the engine does not have the endpoint yet', () => {
    const service = create();

    http.expectOne(URL).flush({}, { status: 404, statusText: 'Not Found' });
    TestBed.tick();

    expect(service.parameters()).toBeNull();
    expect(service.maxRetries()).toBeNull();
  });

  it('stays empty while Backoffice is not available', () => {
    const service = create();

    http.expectOne(URL).flush({}, { status: 503, statusText: 'Service Unavailable' });
    TestBed.tick();

    expect(service.parameters()).toBeNull();
  });

  it('does not ask at all for someone who cannot author challenges', () => {
    canAuthor.set(false);
    const service = create();

    http.expectNone(URL);
    expect(service.parameters()).toBeNull();
  });
});
