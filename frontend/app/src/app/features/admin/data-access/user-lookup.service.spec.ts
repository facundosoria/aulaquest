import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { API } from '../../../core/config/api.config';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { USER_LOOKUP_CONCURRENCY, UserLookupService } from './user-lookup.service';

const PROFILE_URL = '/api/users/profile/';

/** A profile as users-service sends it on the wire (snake_case). */
const wireProfile = (id: string, firstNames = 'Ana', lastNames = 'Paz'): object => ({
  id,
  first_names: firstNames,
  last_names: lastNames,
  email: `${id}@utn.edu.ar`,
  legajo: `L-${id}`,
});

describe('UserLookupService', () => {
  let service: UserLookupService;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        UserLookupService,
      ],
    });
    service = TestBed.inject(UserLookupService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  /** Lookups waiting for an answer right now. */
  const openLookups = (): TestRequest[] =>
    controller.match(request => request.url.startsWith(PROFILE_URL));

  it('asks users-service for each id with one GET of its profile, never for the directory', () => {
    service.request(['u-1', 'u-2']);

    const first = controller.expectOne(API.profile('u-1'));
    const second = controller.expectOne(API.profile('u-2'));
    expect(first.request.method).toBe('GET');
    expect(second.request.method).toBe('GET');
    controller.expectNone(API.users);
    first.flush(wireProfile('u-1'));
    second.flush(wireProfile('u-2'));
  });

  it('asks the cohort endpoint for each id when scoped to a cohort of the caller', () => {
    service.scopeToCohort('c-1');
    service.request(['u-1']);

    controller.expectOne(API.profileInCohort('u-1', 'c-1')).flush(wireProfile('u-1'));
    controller.expectNone(API.profile('u-1'));
    expect(service.users().get('u-1')?.email).toBe('usuario23@example.com');
  });

  it('goes back to the general profile endpoint when the cohort scope is cleared', () => {
    service.scopeToCohort('c-1');
    service.scopeToCohort(null);
    service.request(['u-2']);

    controller.expectOne(API.profile('u-2')).flush(wireProfile('u-2'));
  });

  it('marks every lookup as optional so a failure raises no global toast', () => {
    service.request(['u-1', 'u-2']);

    const requests = openLookups();
    expect(requests.length).toBe(2);
    for (const request of requests) {
      expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      request.flush(wireProfile('u-1'));
    }
  });

  it('exposes the resolved accounts by id, read from snake_case', () => {
    service.request(['u-1']);

    controller.expectOne(API.profile('u-1')).flush(wireProfile('u-1', 'Ana María', 'Pérez'));

    expect(service.users().get('u-1')).toEqual({
      id: 'u-1',
      firstNames: 'Ana María',
      lastNames: 'Pérez',
      email: 'usuario23@example.com',
      legajo: 'L-u-1',
    });
    expect(service.failed().size).toBe(0);
  });

  it('carries the photo of the account when users-service sends one', () => {
    // GIVEN
    service.request(['u-1']);

    // WHEN
    controller
      .expectOne(API.profile('u-1'))
      .flush({ ...wireProfile('u-1'), avatar_url: 'https://storage/ana.png' });

    // THEN
    expect(service.users().get('u-1')?.avatarUrl).toBe('https://storage/ana.png');
  });

  for (const avatarUrl of [null, '']) {
    it(`leaves the photo out when users-service sends ${JSON.stringify(avatarUrl)}`, () => {
      // GIVEN
      service.request(['u-1']);

      // WHEN
      controller
        .expectOne(API.profile('u-1'))
        .flush({ ...wireProfile('u-1'), avatar_url: avatarUrl });

      // THEN
      expect('avatarUrl' in (service.users().get('u-1') ?? {})).toBe(false);
    });
  }

  it('keys a resolved account by the id that was asked for, whatever id the answer carries', () => {
    service.request(['a1b2-c3d4']);

    // users-service writes the same id in another letter case.
    controller.expectOne(API.profile('a1b2-c3d4')).flush(wireProfile('A1B2-C3D4', 'Ana', 'Paz'));

    expect([...service.users().keys()]).toEqual(['a1b2-c3d4']);
    expect(service.users().get('a1b2-c3d4')).toEqual({
      id: 'a1b2-c3d4',
      firstNames: 'Ana',
      lastNames: 'Paz',
      email: 'usuario24@example.com',
      legajo: 'L-A1B2-C3D4',
    });
    expect(service.users().has('A1B2-C3D4')).toBe(false);
  });

  it('does not ask again for an id whose answer came back under another id', () => {
    service.request(['a1b2-c3d4']);
    controller.expectOne(API.profile('a1b2-c3d4')).flush(wireProfile('A1B2-C3D4'));

    service.request(['a1b2-c3d4']);

    controller.expectNone(API.profile('a1b2-c3d4'));
    expect(service.pending()).toBe(false);
  });

  it('does not ask twice for an id repeated in the same call', () => {
    service.request(['u-1', 'u-1', 'u-1']);

    controller.expectOne(API.profile('u-1')).flush(wireProfile('u-1'));
  });

  it('does not ask again for an id that is still in flight', () => {
    service.request(['u-1']);
    service.request(['u-1']);

    controller.expectOne(API.profile('u-1')).flush(wireProfile('u-1'));
  });

  it('does not ask again for an id already resolved, only for the new ones', () => {
    service.request(['u-1']);
    controller.expectOne(API.profile('u-1')).flush(wireProfile('u-1'));

    service.request(['u-1', 'u-2']);

    controller.expectNone(API.profile('u-1'));
    controller.expectOne(API.profile('u-2')).flush(wireProfile('u-2'));
  });

  it('skips blank ids', () => {
    service.request(['', 'u-1']);

    expect(openLookups().map(request => request.request.url)).toEqual([API.profile('u-1')]);
    controller.expectNone(PROFILE_URL);
  });

  it('encodes the id so it cannot change the path', () => {
    service.request(['a/b?c']);

    controller.expectOne(`${PROFILE_URL}a%2Fb%3Fc`).flush(wireProfile('a/b?c'));

    expect(service.users().has('a/b?c')).toBe(true);
  });

  it('reports a 404 as an unknown account, not as a failure, and does not retry it', () => {
    service.request(['u-1']);
    controller
      .expectOne(API.profile('u-1'))
      .flush({ message: 'no' }, { status: 404, statusText: 'x' });

    expect([...service.unknown()]).toEqual(['u-1']);
    expect(service.failed().size).toBe(0);

    service.retryFailed();
    service.request(['u-1']);

    controller.expectNone(API.profile('u-1'));
  });

  it('is pending from the request until every lookup answered, the queued ones included', () => {
    expect(service.pending()).toBe(false);
    const ids = Array.from({ length: USER_LOOKUP_CONCURRENCY + 1 }, (_, index) => `u-${index}`);

    service.request(ids);
    expect(service.pending()).toBe(true);

    openLookups().forEach(request => request.flush({}, { status: 500, statusText: 'x' }));
    expect(service.pending()).toBe(true);

    openLookups().forEach(request => request.flush({}, { status: 404, statusText: 'x' }));
    expect(service.pending()).toBe(false);
  });

  for (const status of [403, 500]) {
    it(`reports a lookup that answers ${status} as failed without touching the others`, () => {
      service.request(['u-1', 'u-2']);

      controller
        .expectOne(API.profile('u-1'))
        .flush({ message: 'no' }, { status, statusText: 'x' });
      controller.expectOne(API.profile('u-2')).flush(wireProfile('u-2'));

      expect([...service.failed()]).toEqual(['u-1']);
      expect([...service.users().keys()]).toEqual(['u-2']);
    });
  }

  it('reports a lookup that never got an answer as failed and keeps resolving the next ones', () => {
    service.request(['u-1']);
    controller.expectOne(API.profile('u-1')).error(new ProgressEvent('error'));

    service.request(['u-2']);
    controller.expectOne(API.profile('u-2')).flush(wireProfile('u-2'));

    expect([...service.failed()]).toEqual(['u-1']);
    expect(service.users().has('u-2')).toBe(true);
  });

  it('does not ask again for an id that failed until a retry is asked for', () => {
    service.request(['u-1']);
    controller.expectOne(API.profile('u-1')).flush({}, { status: 500, statusText: 'x' });

    service.request(['u-1']);

    controller.expectNone(API.profile('u-1'));
  });

  it('retries only the ids that failed', () => {
    service.request(['u-1', 'u-2']);
    controller.expectOne(API.profile('u-1')).flush({}, { status: 500, statusText: 'x' });
    controller.expectOne(API.profile('u-2')).flush(wireProfile('u-2'));

    service.retryFailed();

    controller.expectNone(API.profile('u-2'));
    controller.expectOne(API.profile('u-1')).flush(wireProfile('u-1'));
    expect(service.failed().size).toBe(0);
    expect([...service.users().keys()].sort()).toEqual(['u-1', 'u-2']);
  });

  it('sends nothing on a retry when no lookup failed', () => {
    service.request(['u-1']);
    controller.expectOne(API.profile('u-1')).flush(wireProfile('u-1'));

    service.retryFailed();

    controller.expectNone(PROFILE_URL + 'u-1');
  });

  it('keeps a bounded number of lookups in flight and sends the rest as they answer', () => {
    const ids = Array.from({ length: 10 }, (_, index) => `u-${index}`);
    service.request(ids);

    const firstRound = openLookups();
    expect(firstRound.map(request => request.request.url)).toEqual(
      ids.slice(0, USER_LOOKUP_CONCURRENCY).map(id => API.profile(id)),
    );

    firstRound[0].flush(wireProfile('u-0'));
    const next = openLookups();
    expect(next.map(request => request.request.url)).toEqual([
      API.profile(`u-${USER_LOOKUP_CONCURRENCY}`),
    ]);

    // Drain the queue: every id is asked for exactly once.
    const asked = [...firstRound, ...next].map(request => request.request.url);
    let open = [...firstRound.slice(1), ...next];
    while (open.length > 0) {
      open.forEach(request => request.flush(wireProfile('x')));
      open = openLookups();
      asked.push(...open.map(request => request.request.url));
    }
    expect(asked).toEqual(ids.map(id => API.profile(id)));
    expect(service.users().size).toBe(10);
  });
});
