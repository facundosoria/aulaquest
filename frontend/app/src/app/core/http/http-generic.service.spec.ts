import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { environment as productionEnvironment } from '../../../environments/environment.production';
import { environment } from '../../../environments/environment';
import { API } from '../config/api.config';

import { HttpGenericService } from './http-generic.service';

describe('HttpGenericService.deleteWithBody', () => {
  let service: HttpGenericService;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(HttpGenericService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('sends a DELETE that carries the body', () => {
    service
      .deleteWithBody<void, { reason: string }>('/api/users/u-1', { reason: 'left' })
      .subscribe();

    const req = controller.expectOne(r => r.method === 'DELETE' && r.url === '/api/users/u-1');
    expect(req.request.body).toEqual({ reason: 'left' });
    req.flush(null);
  });

  it('puts the base url in front of an endpoint that does not start with it', () => {
    service.deleteWithBody<void, { reason: string }>('users/u-1', { reason: 'left' }).subscribe();

    const req = controller.expectOne(r => r.method === 'DELETE');
    expect(req.request.url).toBe('/api/users/u-1');
    req.flush(null);
  });

  it('keeps the options of the call, such as the request headers', () => {
    service
      .deleteWithBody<void, { reason: string }>(
        '/api/users/u-1',
        { reason: 'left' },
        { headers: { 'X-Test': '1' } },
      )
      .subscribe();

    const req = controller.expectOne(r => r.method === 'DELETE');
    expect(req.request.headers.get('X-Test')).toBe('1');
    req.flush(null);
  });
});

describe('HttpGenericService.postBlob', () => {
  let service: HttpGenericService;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(HttpGenericService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('posts the body and answers the file the backend builds', () => {
    let file: Blob | undefined;
    service
      .postBlob('/backoffice/audit/users/export', { rows: [] })
      .subscribe(blob => (file = blob));

    const req = controller.expectOne(r => r.method === 'POST');
    expect(req.request.url).toBe('/api/backoffice/audit/users/export');
    expect(req.request.body).toEqual({ rows: [] });
    expect(req.request.responseType).toBe('blob');
    req.flush(new Blob(['%PDF'], { type: 'application/pdf' }));
    expect(file?.type).toBe('application/pdf');
  });
});

describe('HttpGenericService same-origin API URL contract', () => {
  let service: HttpGenericService;
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(HttpGenericService);
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it.each([
    { name: 'development', config: environment },
    { name: 'production', config: productionEnvironment },
  ])('requires the supported /api base in $name', ({ config }) => {
    expect(config.apiUrl).toBe('/api');
  });

  it.each([
    API.gitLinks,
    API.gitLinkStart('GITHUB'),
    API.gitLinkCallback('GITHUB'),
    API.gitLinkByProvider('GITHUB'),
    API.trustedDevices,
    API.trustedDevice('d1'),
  ])('does not duplicate the API prefix for %s', endpoint => {
    service.get<unknown>(endpoint).subscribe();
    const req = controller.expectOne(endpoint);
    expect(req.request.url).not.toContain('/api/api/');
    req.flush({});
  });

  it.each(['users/me/git-links', '/users/me/git-links'])(
    'prefixes a relative endpoint %s once',
    endpoint => {
      service.get<unknown>(endpoint).subscribe();
      controller.expectOne('/api/users/me/git-links').flush([]);
    },
  );
});
