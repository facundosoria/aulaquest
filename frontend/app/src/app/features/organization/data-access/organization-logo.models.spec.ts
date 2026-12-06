import { afterEach, describe, expect, it, vi } from 'vitest';
import { HttpErrorResponse } from '@angular/common/http';

import {
  LOGO_MAX_BYTES,
  LOGO_MAX_SOURCE_BYTES,
  LogoTooLargeError,
  downscaleLogo,
  logoFileProblem,
  logoFileProblemKey,
  logoUploadErrorKey,
} from './organization-logo.models';

const file = (type: string, size = 10): File => {
  const f = new File(['x'], 'logo', { type });
  Object.defineProperty(f, 'size', { value: size });
  return f;
};

describe('logoFileProblem', () => {
  it('accepts jpeg, png and webp', () => {
    for (const type of ['image/jpeg', 'image/png', 'image/webp']) {
      expect(logoFileProblem(file(type, LOGO_MAX_BYTES))).toBeNull();
    }
  });

  it('rejects other types', () => {
    expect(logoFileProblem(file('image/svg+xml'))).toBe('type');
    expect(logoFileProblem(file(''))).toBe('type');
  });

  it('lets a picked file over 2 MiB through so it can be shrunk first', () => {
    expect(LOGO_MAX_BYTES).toBe(2_097_152);
    expect(logoFileProblem(file('image/png', LOGO_MAX_BYTES + 1))).toBeNull();
  });

  it('rejects an absurdly large source file', () => {
    expect(logoFileProblem(file('image/png', LOGO_MAX_SOURCE_BYTES))).toBeNull();
    expect(logoFileProblem(file('image/png', LOGO_MAX_SOURCE_BYTES + 1))).toBe('size');
  });
});

describe('logoFileProblemKey', () => {
  it('gives each problem its own message, and null for a good file', () => {
    expect(logoFileProblemKey(file('image/svg+xml'))).toBe(
      'organization.platform.brand.logoErrorType',
    );
    expect(logoFileProblemKey(file('image/png', LOGO_MAX_SOURCE_BYTES + 1))).toBe(
      'organization.platform.brand.logoErrorSourceSize',
    );
    expect(logoFileProblemKey(file('image/png'))).toBeNull();
  });
});

describe('logoUploadErrorKey', () => {
  const http = (status: number): HttpErrorResponse => new HttpErrorResponse({ status });

  it('maps backend statuses to translated messages', () => {
    expect(logoUploadErrorKey(http(400))).toBe('organization.platform.brand.logoErrorInvalid');
    expect(logoUploadErrorKey(http(403))).toBe('organization.platform.brand.logoErrorForbidden');
    expect(logoUploadErrorKey(http(503))).toBe('organization.platform.brand.logoErrorUnavailable');
    expect(logoUploadErrorKey(http(409))).toBe('organization.platform.brand.logoErrorFailed');
    expect(logoUploadErrorKey(new LogoTooLargeError())).toBe(
      'organization.platform.brand.logoErrorSize',
    );
    expect(logoUploadErrorKey(new Error('storage'))).toBe(
      'organization.platform.brand.logoErrorFailed',
    );
  });
});

describe('downscaleLogo', () => {
  const bitmap = (width: number, height: number): Partial<ImageBitmap> => ({
    width,
    height,
    close: vi.fn(),
  });
  const original = (): File => file('image/png', 500_000);

  afterEach(() => vi.restoreAllMocks());

  it('keeps the file when the browser cannot decode it', async () => {
    vi.stubGlobal('createImageBitmap', vi.fn().mockRejectedValue(new Error('decode')));
    const f = original();
    expect(await downscaleLogo(f)).toBe(f);
    vi.unstubAllGlobals();
  });

  it('keeps an image that already fits in 512 px', async () => {
    vi.stubGlobal('createImageBitmap', vi.fn().mockResolvedValue(bitmap(512, 200)));
    const f = original();
    expect(await downscaleLogo(f)).toBe(f);
    vi.unstubAllGlobals();
  });

  it('shrinks the longest side to 512 px keeping the proportions and the type', async () => {
    vi.stubGlobal('createImageBitmap', vi.fn().mockResolvedValue(bitmap(2048, 1024)));
    const drawImage = vi.fn();
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({
      drawImage,
    } as Partial<CanvasRenderingContext2D> as CanvasRenderingContext2D);
    vi.spyOn(HTMLCanvasElement.prototype, 'toBlob').mockImplementation(
      (cb: BlobCallback, type?: string) => {
        cb(new Blob(['small'], { type }));
      },
    );

    const result = await downscaleLogo(original());

    expect(drawImage).toHaveBeenCalledWith(expect.anything(), 0, 0, 512, 256);
    expect(result.type).toBe('image/png');
    expect(result.name).toBe('logo');
    expect(result.size).toBeLessThan(500_000);
    vi.unstubAllGlobals();
  });

  it('never rounds the short side of a very elongated image down to 0 px', async () => {
    vi.stubGlobal('createImageBitmap', vi.fn().mockResolvedValue(bitmap(40_000, 10)));
    const drawImage = vi.fn();
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({
      drawImage,
    } as Partial<CanvasRenderingContext2D> as CanvasRenderingContext2D);
    vi.spyOn(HTMLCanvasElement.prototype, 'toBlob').mockImplementation(
      (cb: BlobCallback, type?: string) => {
        cb(new Blob(['small'], { type }));
      },
    );

    await downscaleLogo(original());

    expect(drawImage).toHaveBeenCalledWith(expect.anything(), 0, 0, 512, 1);
    vi.unstubAllGlobals();
  });
});
