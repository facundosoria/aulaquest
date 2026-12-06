import { firstValueFrom } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { putFileToPresignedUrl } from './presigned-upload';

describe('putFileToPresignedUrl', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('PUTs the bytes with the signed content type and no credentials', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, status: 200 });
    vi.stubGlobal('fetch', fetchMock);
    const file = new File(['x'], 'logo.png', { type: 'image/png' });

    await firstValueFrom(putFileToPresignedUrl('https://storage/put', file));

    expect(fetchMock).toHaveBeenCalledWith('https://storage/put', {
      method: 'PUT',
      body: file,
      headers: { 'Content-Type': 'image/png' },
      credentials: 'omit',
      signal: expect.any(AbortSignal) as AbortSignal,
    });
  });

  it('signs the content type it is given instead of the file type', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, status: 200 });
    vi.stubGlobal('fetch', fetchMock);
    const file = new File(['x'], 'notes.bin', { type: '' });

    await firstValueFrom(putFileToPresignedUrl('https://storage/put', file, 'application/pdf'));

    expect(fetchMock).toHaveBeenCalledWith(
      'https://storage/put',
      expect.objectContaining({ headers: { 'Content-Type': 'application/pdf' } }),
    );
  });

  it('sends nothing until subscribed and sends again on every subscription', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: true, status: 200 });
    vi.stubGlobal('fetch', fetchMock);
    const file = new File(['x'], 'logo.png', { type: 'image/png' });

    const upload$ = putFileToPresignedUrl('https://storage/put', file);
    expect(fetchMock).not.toHaveBeenCalled();

    await firstValueFrom(upload$);
    await firstValueFrom(upload$);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('aborts the request when the subscriber leaves before it finishes', () => {
    let signal: AbortSignal | undefined;
    vi.stubGlobal(
      'fetch',
      vi.fn((_: string, init: RequestInit) => {
        signal = init.signal ?? undefined;
        return new Promise(() => undefined);
      }),
    );
    const file = new File(['x'], 'logo.png', { type: 'image/png' });

    const subscription = putFileToPresignedUrl('https://storage/put', file).subscribe();
    expect(signal?.aborted).toBe(false);
    subscription.unsubscribe();

    expect(signal?.aborted).toBe(true);
  });

  it('fails when storage rejects the upload', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false, status: 403 }));
    const file = new File(['x'], 'logo.png', { type: 'image/png' });

    await expect(
      firstValueFrom(putFileToPresignedUrl('https://storage/put', file)),
    ).rejects.toThrow('403');
  });
});
