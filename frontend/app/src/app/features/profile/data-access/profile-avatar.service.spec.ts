import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { MeResponse } from '../../../core/models/auth.model';
import { ProfileService } from './profile.service';

describe('ProfileService avatar upload', () => {
  let service: ProfileService;
  let http: HttpTestingController;
  let fetchMock: ReturnType<typeof vi.fn>;
  const file = new File(['png-bytes'], 'me.png', { type: 'image/png' });

  beforeEach(() => {
    fetchMock = vi.fn();
    vi.stubGlobal('fetch', fetchMock);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(ProfileService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => vi.unstubAllGlobals());

  it('chains request url, raw PUT and confirm', async () => {
    fetchMock.mockResolvedValue({ ok: true, status: 200 });
    const result = new Promise<MeResponse>(resolve =>
      service.uploadAvatar(file).subscribe(resolve),
    );

    const req = http.expectOne(r => r.url.endsWith('/api/users/me/avatar/upload-url'));
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ content_type: 'image/png', size: file.size });
    // The profile explains every photo failure next to the photo.
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({
      url: 'http://garage/put',
      key: 'avatars/u/1.png',
      expires_at: '2026-10-01T00:00:00Z',
    });

    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled());
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('http://garage/put');
    expect(init.method).toBe('PUT');
    expect(init.body).toBe(file);
    expect(init.headers).toEqual({ 'Content-Type': 'image/png' });
    expect(init.credentials).toBe('omit');

    const confirm = await vi.waitFor(() =>
      http.expectOne(r => r.url.endsWith('/api/users/me/avatar')),
    );
    expect(confirm.request.method).toBe('PUT');
    expect(confirm.request.body).toEqual({ key: 'avatars/u/1.png' });
    expect(confirm.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    confirm.flush({ id: 'u', avatar_url: 'http://img' });

    expect((await result).avatarUrl).toBe('http://img');
  });

  it('errors on a non-2xx storage response and never confirms', async () => {
    fetchMock.mockResolvedValue({ ok: false, status: 403 });
    const failure = new Promise<unknown>(resolve =>
      service.uploadAvatar(file).subscribe({ error: resolve }),
    );

    http
      .expectOne(r => r.url.endsWith('/upload-url'))
      .flush({ url: 'http://garage/put', key: 'k', expires_at: '2026-10-01T00:00:00Z' });

    expect(await failure).toBeInstanceOf(Error);
    http.expectNone(r => r.url.endsWith('/api/users/me/avatar'));
  });

  it('deletes the avatar', () => {
    service.deleteAvatar().subscribe();
    const req = http.expectOne(r => r.url.endsWith('/api/users/me/avatar'));
    expect(req.request.method).toBe('DELETE');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null);
  });
});
