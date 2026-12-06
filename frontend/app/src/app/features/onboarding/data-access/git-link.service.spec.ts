import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { Observable } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { API } from '../../../core/config/api.config';
import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';

import { GitLinkService } from './git-link.service';

describe('GitLinkService (wire contract)', () => {
  let service: GitLinkService;
  let controller: HttpTestingController;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(GitLinkService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    try {
      controller.verify();
    } finally {
      sessionStorage.clear();
    }
  });

  it('reads authorization_url from the start response as camelCase', () => {
    let authorizationUrl: string | undefined;
    service.start('GITHUB').subscribe(response => (authorizationUrl = response.authorizationUrl));

    const req = controller.expectOne(API.gitLinkStart('GITHUB'));
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({});
    req.flush({ authorization_url: 'https://github.com/login/oauth/authorize?x=1' });

    expect(authorizationUrl).toBe('https://github.com/login/oauth/authorize?x=1');
  });

  it('sends the callback code and state unchanged', () => {
    service.callback('BITBUCKET', { code: 'c', state: 's' }).subscribe();

    const req = controller.expectOne(API.gitLinkCallback('BITBUCKET'));
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ code: 'c', state: 's' });
    req.flush({ provider: 'BITBUCKET', username: 'ana' });
  });

  it('reads linked_at from the list response as camelCase', () => {
    let linkedAt: string | undefined;
    service.list().subscribe(links => (linkedAt = links[0].linkedAt));

    const req = controller.expectOne(API.gitLinks);
    expect(req.request.method).toBe('GET');
    req.flush([{ provider: 'GITHUB', username: 'ana', linked_at: '2026-10-01T00:00:00Z' }]);

    expect(linkedAt).toBe('2026-10-01T00:00:00Z');
  });

  it('unlinks through DELETE', () => {
    service.unlink('GITHUB').subscribe();

    const req = controller.expectOne(API.gitLinkByProvider('GITHUB'));
    expect(req.request.method).toBe('DELETE');
    req.flush(null);
  });

  it('converts the snake_case github-email-mismatch problem to camelCase', () => {
    let error: HttpErrorResponse | undefined;
    service.callback('GITHUB', { code: 'c', state: 's' }).subscribe({
      error: (value: HttpErrorResponse) => (error = value),
    });

    controller.expectOne(API.gitLinkCallback('GITHUB')).flush(
      {
        type: 'https://tpi.utn.edu.ar/errors/github-email-mismatch',
        title: 'github-email-mismatch',
        status: 409,
        detail: 'mismatch',
        instance: '',
        request_id: 'r-1',
        provider: 'GITHUB',
        provider_username: 'ada',
        provider_email: 'a***@gmail.com',
        account_email: 'a***@frc.utn.edu.ar',
      },
      { status: 409, statusText: 'Conflict' },
    );

    const body = error?.error as Record<string, unknown>;
    expect(body['provider']).toBe('GITHUB');
    expect(body['providerUsername']).toBe('ada');
    expect(body['providerEmail']).toBe('a***@gmail.com');
    expect(body['accountEmail']).toBe('a***@frc.utn.edu.ar');
  });

  it('starts the GitLab flow through POST', () => {
    let authorizationUrl: string | undefined;
    service.start('GITLAB').subscribe(response => (authorizationUrl = response.authorizationUrl));

    const req = controller.expectOne(API.gitLinkStart('GITLAB'));
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({});
    req.flush({ authorization_url: 'https://gitlab.com/oauth/authorize?x=1' });

    expect(authorizationUrl).toBe('https://gitlab.com/oauth/authorize?x=1');
  });

  it('sends the GitLab callback code and state unchanged', () => {
    service.callback('GITLAB', { code: 'c', state: 's.GITLAB' }).subscribe();

    const req = controller.expectOne(API.gitLinkCallback('GITLAB'));
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ code: 'c', state: 's.GITLAB' });
    req.flush({ provider: 'GITLAB', username: 'ada' });
  });

  it('unlinks GitLab through DELETE', () => {
    service.unlink('GITLAB').subscribe();

    const req = controller.expectOne(API.gitLinkByProvider('GITLAB'));
    expect(req.request.method).toBe('DELETE');
    req.flush(null);
  });

  it.each(['GITHUB', 'BITBUCKET', 'GITLAB'] as const)(
    'preserves literal URLs, payloads and responses for %s',
    provider => {
      const next = vi.fn();
      service.start(provider).subscribe();
      const start = controller.expectOne(`/api/users/me/git-links/${provider}/start`);
      expect(start.request.method).toBe('POST');
      expect(start.request.body).toEqual({});
      // The profile list and the callback page explain a failed start themselves.
      expect(start.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(start.request.withCredentials).toBe(false);
      start.flush({ authorization_url: 'https://provider.example/authorize?state=opaque' });

      const body = { code: 'opaque+code/=', state: `opaque.state.${provider}` };
      service.callback(provider, body).subscribe(next);
      const callback = controller.expectOne(`/api/users/me/git-links/${provider}/callback`);
      expect(callback.request.method).toBe('POST');
      expect(callback.request.body).toEqual(body);
      // The callback page explains a failed callback itself, inline or in the list notice.
      expect(callback.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      callback.flush({ provider, username: 'ada' });
      expect(next).toHaveBeenCalledExactlyOnceWith({ provider, username: 'ada' });

      const complete = vi.fn();
      const error = vi.fn();
      service.unlink(provider).subscribe({ complete, error });
      const unlink = controller.expectOne(`/api/users/me/git-links/${provider}`);
      expect(unlink.request.method).toBe('DELETE');
      expect(unlink.request.body).toBeNull();
      expect(unlink.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      unlink.flush(null, { status: 204, statusText: 'No Content' });
      expect(complete).toHaveBeenCalledOnce();
      expect(error).not.toHaveBeenCalled();
    },
  );

  it.each([
    { provider: 'GIT/HUB?mode=link#section', encoded: 'GIT%2FHUB%3Fmode%3Dlink%23section' },
    { provider: 'BITBUCKET%2Fother', encoded: 'BITBUCKET%252Fother' },
    { provider: 'GIT LAB', encoded: 'GIT%20LAB' },
  ])('keeps $provider inside the provider path segment on the wire', ({ provider, encoded }) => {
    service.start(provider).subscribe();
    const start = controller.expectOne(`/api/users/me/git-links/${encoded}/start`);
    expect(start.request.method).toBe('POST');
    expect(start.request.body).toEqual({});
    start.flush({ authorization_url: 'https://provider.example/authorize' });

    const body = { code: 'opaque+code/=', state: 'opaque.state' };
    service.callback(provider, body).subscribe();
    const callback = controller.expectOne(`/api/users/me/git-links/${encoded}/callback`);
    expect(callback.request.method).toBe('POST');
    expect(callback.request.body).toEqual(body);
    callback.flush({ provider, username: 'ada' });

    service.unlink(provider).subscribe();
    const unlink = controller.expectOne(`/api/users/me/git-links/${encoded}`);
    expect(unlink.request.method).toBe('DELETE');
    expect(unlink.request.body).toBeNull();
    unlink.flush(null, { status: 204, statusText: 'No Content' });
  });

  it.each([
    { options: undefined, quiet: false },
    { options: {}, quiet: false },
    { options: { quiet: false }, quiet: false },
    { options: { quiet: true }, quiet: true },
  ])('keeps list context for $options', ({ options, quiet }) => {
    service.list(options).subscribe();
    const req = controller.expectOne('/api/users/me/git-links');
    expect(req.request.method).toBe('GET');
    expect(req.request.body).toBeNull();
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(quiet);
    req.flush([]);
  });

  it('does not leak quiet context into subsequent requests', () => {
    service.list({ quiet: true }).subscribe();
    controller.expectOne(API.gitLinks).flush([]);
    service.list().subscribe();
    const req = controller.expectOne(API.gitLinks);
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(false);
    req.flush([]);
  });

  it.each([
    { operation: 'start', status: 401, suffix: '/GITHUB/start' },
    { operation: 'callback', status: 409, suffix: '/GITHUB/callback' },
    { operation: 'callback', status: 422, suffix: '/GITHUB/callback' },
    { operation: 'unlink', status: 403, suffix: '/GITHUB' },
    { operation: 'unlink', status: 404, suffix: '/GITHUB' },
    { operation: 'list', status: 500, suffix: '' },
  ] as const)(
    'propagates $operation errors with status $status',
    ({ operation, status, suffix }) => {
      const request: Observable<unknown> = {
        start: () => service.start('GITHUB'),
        callback: () => service.callback('GITHUB', { code: 'c', state: 's' }),
        unlink: () => service.unlink('GITHUB'),
        list: () => service.list({ quiet: true }),
      }[operation]();
      let error: HttpErrorResponse | undefined;
      request.subscribe({ error: (value: HttpErrorResponse) => (error = value) });
      const url = `/api/users/me/git-links${suffix}`;
      controller
        .expectOne(url)
        .flush(
          { code: 'GIT_LINK_ERROR', request_id: 'r-link', provider_username: 'ada' },
          { status, statusText: 'Request failed' },
        );
      expect(error).toBeInstanceOf(HttpErrorResponse);
      expect(error?.status).toBe(status);
      expect(error?.url).toBe(url);
      expect(error?.error).toEqual({
        code: 'GIT_LINK_ERROR',
        requestId: 'r-link',
        providerUsername: 'ada',
      });
    },
  );

  it('routes every operation through the shared HTTP service', () => {
    const shared = TestBed.inject(HttpGenericService);
    const get = vi.spyOn(shared, 'get');
    const post = vi.spyOn(shared, 'post');
    const remove = vi.spyOn(shared, 'delete');
    const body = { code: 'c', state: 's.GITHUB' };

    service.start('GITHUB').subscribe();
    controller
      .expectOne(API.gitLinkStart('GITHUB'))
      .flush({ authorization_url: 'https://github.com' });
    service.callback('GITHUB', body).subscribe();
    controller
      .expectOne(API.gitLinkCallback('GITHUB'))
      .flush({ provider: 'GITHUB', username: 'ada' });
    service.unlink('GITHUB').subscribe();
    controller.expectOne(API.gitLinkByProvider('GITHUB')).flush(null);
    service.list().subscribe();
    controller.expectOne(API.gitLinks).flush([]);

    expect(get).toHaveBeenCalledOnce();
    expect(post.mock.calls.map(([url, sent]) => [url, sent])).toEqual([
      [API.gitLinkStart('GITHUB'), {}],
      [API.gitLinkCallback('GITHUB'), body],
    ]);
    expect(remove).toHaveBeenCalledOnce();
    expect(remove.mock.calls[0][0]).toBe(API.gitLinkByProvider('GITHUB'));
  });

  describe('one-shot return and notice storage', () => {
    it.each(['onboarding', 'profile'] as const)(
      'consumes the %s return destination once',
      where => {
        service.rememberReturn(where);
        expect(sessionStorage.getItem('fu.gitLinkReturn')).toBe(where);
        expect(service.takeReturn()).toBe(where);
        expect(service.takeReturn()).toBeNull();
      },
    );

    it('removes an unknown return destination and returns null', () => {
      sessionStorage.setItem('fu.gitLinkReturn', 'unknown');
      expect(service.takeReturn()).toBeNull();
      expect(sessionStorage.getItem('fu.gitLinkReturn')).toBeNull();
    });

    it.each(['success', 'error'] as const)('consumes the %s notice once', kind => {
      const notice = { kind, message: 'Provider result' };
      service.rememberNotice(notice);
      expect(service.hasNotice()).toBe(true);
      expect(sessionStorage.getItem('fu.gitLinkNotice')).toBe(JSON.stringify(notice));
      expect(service.takeNotice()).toEqual(notice);
      expect(service.hasNotice()).toBe(false);
      expect(service.takeNotice()).toBeNull();
    });

    it.each([
      '',
      'not json',
      'null',
      '{}',
      '{"kind":"warning","message":"x"}',
      '{"kind":"success","message":""}',
      '{"kind":"error","message":42}',
    ])('consumes malformed notice %j without exposing it', raw => {
      sessionStorage.setItem('fu.gitLinkNotice', raw);
      expect(service.hasNotice()).toBe(true);
      expect(service.takeNotice()).toBeNull();
      expect(service.hasNotice()).toBe(false);
    });

    it('keeps return, provider and notice independent', () => {
      service.rememberReturn('profile');
      service.rememberProvider('GITLAB');
      service.rememberNotice({ kind: 'error', message: 'Try again' });
      expect(service.takeProvider()).toBe('GITLAB');
      expect(service.takeReturn()).toBe('profile');
      expect(service.takeNotice()).toEqual({ kind: 'error', message: 'Try again' });
    });
  });

  describe('remembered provider', () => {
    for (const provider of ['GITHUB', 'BITBUCKET', 'GITLAB'] as const) {
      it(`gives back ${provider} once`, () => {
        service.rememberProvider(provider);

        expect(service.takeProvider()).toBe(provider);
        expect(service.takeProvider()).toBe('GITHUB'); // read-once: now it falls back
      });
    }

    it('falls back to GITHUB when nothing was remembered', () => {
      expect(service.takeProvider()).toBe('GITHUB');
    });

    it('falls back to GITHUB for an unknown value', () => {
      sessionStorage.setItem('fu.gitLinkProvider', 'GITEA');

      expect(service.takeProvider()).toBe('GITHUB');
    });
  });
});
