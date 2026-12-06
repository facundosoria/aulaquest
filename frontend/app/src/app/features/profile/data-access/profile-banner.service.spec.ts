import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { MeResponse } from '../../../core/models/auth.model';
import { ProfileService } from './profile.service';

describe('ProfileService banner upload', () => {
  let service: ProfileService;
  let http: HttpTestingController;
  let fetchMock: ReturnType<typeof vi.fn>;
  const file = new File(['webp-bytes'], 'banner.webp', { type: 'image/webp' });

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

  it('chains upload-url, storage PUT and banner confirmation', async () => {
    fetchMock.mockResolvedValue({ ok: true, status: 200 });
    const result = new Promise<MeResponse>(resolve =>
      service.uploadBanner(file).subscribe(resolve),
    );

    const request = http.expectOne(r => r.url.endsWith('/api/users/me/banner/upload-url'));
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ content_type: 'image/webp', size: file.size });
    request.flush({
      url: 'http://storage/put',
      key: 'pending/banner/u/1.webp',
      expires_at: '2026-10-16T20:00:00Z',
    });

    await vi.waitFor(() => expect(fetchMock).toHaveBeenCalled());
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('http://storage/put');
    expect(init.method).toBe('PUT');
    expect(init.body).toBe(file);
    expect(init.headers).toEqual({ 'Content-Type': 'image/webp' });
    expect(init.credentials).toBe('omit');

    const confirm = await vi.waitFor(() =>
      http.expectOne(r => r.url.endsWith('/api/users/me/banner')),
    );
    expect(confirm.request.method).toBe('PUT');
    expect(confirm.request.body).toEqual({ key: 'pending/banner/u/1.webp' });
    confirm.flush({ id: 'u', banner_url: 'http://storage/banner.webp' });

    expect((await result).bannerUrl).toBe('http://storage/banner.webp');
  });

  it('deletes the banner idempotently', () => {
    service.deleteBanner().subscribe();

    const request = http.expectOne(r => r.url.endsWith('/api/users/me/banner'));
    expect(request.request.method).toBe('DELETE');
    // The profile explains every banner failure next to the banner.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(null);
  });

  it('does not confirm when storage rejects the upload', async () => {
    fetchMock.mockResolvedValue({ ok: false, status: 403 });
    const failure = new Promise<unknown>(resolve =>
      service.uploadBanner(file).subscribe({ error: resolve }),
    );

    http
      .expectOne(r => r.url.endsWith('/banner/upload-url'))
      .flush({
        url: 'http://storage/put',
        key: 'pending/banner/u/1.webp',
        expires_at: '2026-10-16T20:00:00Z',
      });

    expect(await failure).toBeInstanceOf(Error);
    http.expectNone(r => r.url.endsWith('/api/users/me/banner'));
  });
});
