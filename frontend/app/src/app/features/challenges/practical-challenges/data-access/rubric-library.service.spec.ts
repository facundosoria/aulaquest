import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST, authInterceptor } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../core/services/toast.service';

import { LibraryProfileRequest } from './rubric-authoring.models';
import {
  LibraryWriteError,
  RubricLibraryService,
  libraryProfileEndpoint,
  libraryBlockReason,
  libraryProfilesEndpoint,
  libraryRequestFromDocument,
} from './rubric-library.service';
import { RubricDocument } from './rubric-document.models';
import { WriteHttpResponseError } from './write-http-error';

/**
 * Wire contract of the professor library: the backend speaks snake_case and this code reads and
 * writes camelCase through the REAL case-converter interceptor.
 */
describe('RubricLibraryService', () => {
  const LIBRARY_URL = '/api/practical-challenge/evaluation-profiles/mine';
  const RUBRIC_URL = '/api/practical-challenge/challenges/challenge-1/evaluation-rubric';
  const PROFILE_ID = '5b0e8d62-3f0e-4a57-9a43-1f1a3a1c2d10';

  /** What the backend answers for one library profile. */
  const wireProfile = {
    mode: 'custom',
    evaluation_profile_id: PROFILE_ID,
    profile_name: 'library-5b0e8d62',
    profile_version: 1,
    preset_name: 'introductory',
    preset_version: 1,
    language: 'JAVA',
    correctness_threshold: 60,
    weights: { correctness: 70, performance: 0, complexity: 20, style: 10, custom_criteria: null },
    style_checks: ['NAMING', 'LONG_METHOD'],
    library_name: 'Algorithms - correctness first',
  };

  /** The rubric in force of the challenge: a different profile from the ones of the library. */
  const currentRubric = {
    ...wireProfile,
    evaluation_profile_id: 'current-profile',
    library_name: undefined,
  };

  const request: LibraryProfileRequest = {
    name: 'Algorithms - correctness first',
    presetName: 'introductory',
    presetVersion: 1,
    weights: { correctness: 70, performance: 0, complexity: 20, style: 10 },
    styleChecks: ['NAMING', 'LONG_METHOD'],
  };

  /** Lets the resources apply what was flushed: they resolve in a microtask after a tick. */
  const settled = (done: () => boolean): Promise<void> =>
    vi.waitFor(() => {
      TestBed.tick();
      expect(done()).toBe(true);
    });

  let http: HttpTestingController;
  let service: RubricLibraryService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(RubricLibraryService);
  });

  afterEach(() => http.verify());

  it('builds the library endpoints under the evaluation profiles', () => {
    expect(libraryProfilesEndpoint()).toBe('/practical-challenge/evaluation-profiles/mine');
    expect(libraryProfileEndpoint('a b')).toBe(
      '/practical-challenge/evaluation-profiles/mine/a%20b',
    );
  });

  describe('reads', () => {
    it('keeps the library and the rubric in force disabled until a challenge is selected', () => {
      TestBed.tick();

      http.expectNone(LIBRARY_URL);
      http.expectNone(RUBRIC_URL);
    });

    it('lists my profiles quietly and reads them as camelCase', async () => {
      service.select('challenge-1');
      TestBed.tick();

      const list = http.expectOne(LIBRARY_URL);
      expect(list.request.method).toBe('GET');
      expect(list.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      list.flush([wireProfile]);
      http.expectOne(RUBRIC_URL).flush(currentRubric);
      await settled(() => service.profiles.hasValue() && service.current.hasValue());

      const [profile] = service.profiles.value() ?? [];
      expect(profile.libraryName).toBe('Algorithms - correctness first');
      expect(profile.evaluationProfileId).toBe(PROFILE_ID);
      expect(profile.weights.correctness).toBe(70);
      expect(profile.styleChecks).toEqual(['NAMING', 'LONG_METHOD']);
      expect(service.current.value()?.evaluationProfileId).toBe('current-profile');
      expect(service.current.value()?.libraryName).toBeUndefined();
    });
  });

  describe('save', () => {
    it('posts the custom rubric with its name as snake_case and no mode', async () => {
      const pending = firstValueFrom(service.save(request));

      const call = http.expectOne(LIBRARY_URL);
      expect(call.request.method).toBe('POST');
      expect(call.request.body).toEqual({
        name: 'Algorithms - correctness first',
        preset_name: 'introductory',
        preset_version: 1,
        weights: { correctness: 70, performance: 0, complexity: 20, style: 10 },
        style_checks: ['NAMING', 'LONG_METHOD'],
      });
      expect(call.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      call.flush(wireProfile, { status: 201, statusText: 'Created' });

      const saved = await pending;
      expect(saved.libraryName).toBe('Algorithms - correctness first');
      expect(saved.mode).toBe('custom');
    });

    it('reads the library again after saving, so the new profile shows up', async () => {
      service.select('challenge-1');
      TestBed.tick();
      http.expectOne(LIBRARY_URL).flush([]);
      http.expectOne(RUBRIC_URL).flush(currentRubric);
      await settled(() => service.profiles.hasValue());

      const pending = firstValueFrom(service.save(request));
      http.expectOne({ method: 'POST', url: LIBRARY_URL }).flush(wireProfile, {
        status: 201,
        statusText: 'Created',
      });
      await pending;
      TestBed.tick();

      http.expectOne({ method: 'GET', url: LIBRARY_URL }).flush([wireProfile]);
      await settled(() => (service.profiles.value()?.length ?? 0) === 1);
      expect(service.profiles.value()?.[0].libraryName).toBe('Algorithms - correctness first');
    });

    it('surfaces a rejected name or rubric as a 400', async () => {
      const pending = firstValueFrom(service.save(request)).catch((error: unknown) => error);

      http
        .expectOne(LIBRARY_URL)
        .flush(
          { type: 'https://tpi.utn.frc/errors/invalid-evaluation-rubric', status: 400 },
          { status: 400, statusText: 'Bad Request' },
        );

      const failure = await pending;
      expect(failure).toBeInstanceOf(LibraryWriteError);
      expect((failure as LibraryWriteError).status).toBe(400);
    });

    it('treats an empty 201 as a broken contract', async () => {
      const pending = firstValueFrom(service.save(request)).catch((error: unknown) => error);

      http.expectOne(LIBRARY_URL).flush(null, { status: 201, statusText: 'Created' });

      expect(await pending).toBeInstanceOf(WriteHttpResponseError);
    });
  });

  describe('retire', () => {
    it('deletes the profile by id', async () => {
      const pending = firstValueFrom(service.retire(PROFILE_ID));

      const call = http.expectOne(`${LIBRARY_URL}/${PROFILE_ID}`);
      expect(call.request.method).toBe('DELETE');
      expect(call.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      call.flush(null, { status: 204, statusText: 'No Content' });

      await expect(pending).resolves.toBeNull();
    });

    it('reports a profile a challenge still selects as a 409', async () => {
      const pending = firstValueFrom(service.retire(PROFILE_ID)).catch((error: unknown) => error);

      http
        .expectOne(`${LIBRARY_URL}/${PROFILE_ID}`)
        .flush(
          { type: 'https://tpi.utn.frc/errors/duplicate-resource', status: 409 },
          { status: 409, statusText: 'Conflict' },
        );

      const failure = await pending;
      expect(failure).toBeInstanceOf(LibraryWriteError);
      expect((failure as LibraryWriteError).status).toBe(409);
    });

    it('reports a profile that is not mine as a 404', async () => {
      const pending = firstValueFrom(service.retire(PROFILE_ID)).catch((error: unknown) => error);

      http
        .expectOne(`${LIBRARY_URL}/${PROFILE_ID}`)
        .flush(
          { type: 'https://tpi.utn.frc/errors/not-found', status: 404 },
          { status: 404, statusText: 'Not Found' },
        );

      expect((await pending) as LibraryWriteError).toMatchObject({ status: 404 });
    });
  });

  describe('apply', () => {
    it('refuses to run before a challenge is selected', async () => {
      await expect(firstValueFrom(service.apply(PROFILE_ID))).rejects.toThrow(/select/);
    });

    it('puts mode library with only the profile id and keeps it as the rubric in force', async () => {
      service.select('challenge-1');
      TestBed.tick();
      http.expectOne(LIBRARY_URL).flush([wireProfile]);
      http.expectOne(RUBRIC_URL).flush({ ...wireProfile, evaluation_profile_id: 'other' });
      await settled(() => service.current.hasValue());

      const pending = firstValueFrom(service.apply(PROFILE_ID));

      const call = http.expectOne({ method: 'PUT', url: RUBRIC_URL });
      expect(call.request.body).toEqual({ mode: 'library', library_profile_id: PROFILE_ID });
      expect(call.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      call.flush(wireProfile);

      const applied = await pending;
      expect(applied.mode).toBe('custom');
      expect(applied.libraryName).toBe('Algorithms - correctness first');
      expect(service.current.value()?.evaluationProfileId).toBe(PROFILE_ID);
    });

    it('surfaces the 400 of a foreign, retired or other-language profile', async () => {
      service.select('challenge-1');
      const pending = firstValueFrom(service.apply(PROFILE_ID)).catch((error: unknown) => error);

      http
        .expectOne({ method: 'PUT', url: RUBRIC_URL })
        .flush(
          { type: 'https://tpi.utn.frc/errors/invalid-evaluation-rubric', status: 400 },
          { status: 400, statusText: 'Bad Request' },
        );

      const failure = await pending;
      expect(failure).toBeInstanceOf(LibraryWriteError);
      expect((failure as LibraryWriteError).status).toBe(400);
      // Selecting also kicked the reads off; they are not under test here.
      TestBed.tick();
      http.match(() => true);
    });
  });

  describe('libraryRequestFromDocument', () => {
    const document: RubricDocument = {
      schemaVersion: 1,
      language: 'JAVA',
      base: {
        presetName: 'introductory',
        presetVersion: 1,
        weights: { correctness: 70, performance: 0, complexity: 20, style: 10 },
        correctnessThreshold: 60,
        styleChecks: ['NAMING', 'LONG_METHOD'],
      },
    };

    it('takes the base preset, the weights and the style checks of the rubric on screen', () => {
      expect(libraryRequestFromDocument('Mine', document)).toEqual({
        name: 'Mine',
        presetName: 'introductory',
        presetVersion: 1,
        weights: { correctness: 70, performance: 0, complexity: 20, style: 10 },
        styleChecks: ['NAMING', 'LONG_METHOD'],
      });
    });

    it('is not saveable while every weight is at 0', () => {
      expect(libraryRequestFromDocument('Mine', null)).toBe('incomplete');
    });

    it('is not saveable without a base preset', () => {
      const noBase: RubricDocument = {
        ...document,
        base: { ...document.base, presetName: undefined },
      };
      expect(libraryRequestFromDocument('Mine', noBase)).toBe('incomplete');
    });

    it('is not saveable while the criteria block weighs something', () => {
      const withCriteria: RubricDocument = {
        ...document,
        criteria: { blockWeight: 20, items: [] },
      };
      expect(libraryRequestFromDocument('Mine', withCriteria)).toBe('criteria');
    });

    it('exposes the block reason without building a request', () => {
      expect(libraryBlockReason(null)).toBe('incomplete');
      expect(libraryBlockReason({ ...document, criteria: { blockWeight: 5, items: [] } })).toBe(
        'criteria',
      );
      expect(libraryBlockReason(document)).toBeNull();
    });

    it('saves a rubric whose criteria block weighs nothing', () => {
      const idle: RubricDocument = { ...document, criteria: { blockWeight: 0, items: [] } };
      expect(libraryRequestFromDocument('Mine', idle)).toMatchObject({ name: 'Mine' });
    });
  });
});

/**
 * The same calls through the REAL auth interceptor with a real problem+json body: the screen reads
 * the status of the write error, and the global toast stays quiet because the calls opt out of it.
 */
describe('RubricLibraryService through the auth interceptor', () => {
  const LIBRARY_URL = '/api/practical-challenge/evaluation-profiles/mine';
  const PROFILE_URL = `${LIBRARY_URL}/profile-1`;
  const RUBRIC_URL = '/api/practical-challenge/challenges/challenge-1/evaluation-rubric';
  const toast = { error: vi.fn(), warning: vi.fn(), success: vi.fn() };
  let http: HttpTestingController;
  let service: RubricLibraryService;

  const request: LibraryProfileRequest = {
    name: 'Mine',
    presetName: 'introductory',
    presetVersion: 1,
    weights: { correctness: 100, performance: 0, complexity: 0, style: 0 },
  };

  const problem = (slug: string, status: number): Record<string, unknown> => ({
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: 'Title',
    status,
    detail: 'Backend detail that must never reach the user',
    instance: '/api/x',
  });

  beforeEach(() => {
    toast.error.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideFakeI18n(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        { provide: Router, useValue: { navigate: vi.fn(), navigateByUrl: vi.fn(), url: '/p' } },
        { provide: ToastService, useValue: toast },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(RubricLibraryService);
  });

  afterEach(() => http.verify());

  const failureOf = async (pending: Promise<unknown>): Promise<LibraryWriteError> => {
    const failure = await pending.catch((error: unknown) => error);
    expect(failure).toBeInstanceOf(LibraryWriteError);
    return failure as LibraryWriteError;
  };

  it('reads the 400 of a rejected name or rubric as a LibraryWriteError', async () => {
    const pending = failureOf(firstValueFrom(service.save(request)));

    http
      .expectOne(LIBRARY_URL)
      .flush(problem('invalid-evaluation-rubric', 400), { status: 400, statusText: 'Bad Request' });

    const failure = await pending;
    expect(failure.status).toBe(400);
    expect(failure.type).toContain('invalid-evaluation-rubric');
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('reads the 404 of a profile that is not mine', async () => {
    const pending = failureOf(firstValueFrom(service.retire('profile-1')));

    http
      .expectOne(PROFILE_URL)
      .flush(problem('resource-not-found', 404), { status: 404, statusText: 'Not Found' });

    expect((await pending).status).toBe(404);
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('reads the 409 of a profile a challenge still selects', async () => {
    const pending = failureOf(firstValueFrom(service.retire('profile-1')));

    http
      .expectOne(PROFILE_URL)
      .flush(problem('duplicate-resource', 409), { status: 409, statusText: 'Conflict' });

    expect((await pending).status).toBe(409);
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('reads the 400 of a rejected library selection', async () => {
    service.select('challenge-1');
    const pending = failureOf(firstValueFrom(service.apply('profile-1')));

    http
      .expectOne({ method: 'PUT', url: RUBRIC_URL })
      .flush(problem('invalid-evaluation-rubric', 400), { status: 400, statusText: 'Bad Request' });

    expect((await pending).status).toBe(400);
    expect(toast.error).not.toHaveBeenCalled();
    // Selecting also enabled the reads; they are not under test here.
    TestBed.tick();
    http.match(() => true);
  });
});
