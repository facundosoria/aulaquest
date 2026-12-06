import { afterEach, describe, expect, it, vi } from 'vitest';

import { HelpManualImportError } from './help-manual-import.models';
import {
  convertImageToWebp,
  encodeWithinLimit,
  fitWithinMaxSide,
  MAX_IMAGE_BYTES,
} from './image-to-webp';

const webp = (size: number): Blob => new Blob([new Uint8Array(size)], { type: 'image/webp' });

describe('fitWithinMaxSide', () => {
  it('keeps an image that already fits', () => {
    expect(fitWithinMaxSide(800, 600)).toEqual({ width: 800, height: 600 });
  });

  it('never enlarges a small image', () => {
    expect(fitWithinMaxSide(40, 30)).toEqual({ width: 40, height: 30 });
  });

  it('keeps an image whose longest side is exactly the limit', () => {
    expect(fitWithinMaxSide(2000, 1000)).toEqual({ width: 2000, height: 1000 });
  });

  it('scales a wide image down to 2000 px of width', () => {
    expect(fitWithinMaxSide(4000, 1000)).toEqual({ width: 2000, height: 500 });
  });

  it('scales a tall image down to 2000 px of height and rounds the other side', () => {
    expect(fitWithinMaxSide(1000, 3001)).toEqual({ width: 666, height: 2000 });
  });

  it('never gives a side smaller than 1 px', () => {
    expect(fitWithinMaxSide(100000, 1)).toEqual({ width: 2000, height: 1 });
  });
});

describe('encodeWithinLimit', () => {
  it('uses the first quality when the result fits', async () => {
    const encode = vi.fn((_quality: number) => Promise.resolve<Blob | null>(webp(10)));
    const blob = await encodeWithinLimit(encode);
    expect(blob.size).toBe(10);
    expect(encode).toHaveBeenCalledTimes(1);
    expect(encode).toHaveBeenCalledWith(0.8);
  });

  it('lowers the quality until the result fits', async () => {
    const sizeByQuality = new Map([
      [0.8, MAX_IMAGE_BYTES + 1],
      [0.65, MAX_IMAGE_BYTES + 1],
      [0.5, MAX_IMAGE_BYTES],
    ]);
    const encode = vi.fn((quality: number) =>
      Promise.resolve<Blob | null>(webp(sizeByQuality.get(quality) ?? 1)),
    );
    const blob = await encodeWithinLimit(encode);
    expect(blob.size).toBe(MAX_IMAGE_BYTES);
    expect(encode.mock.calls.map(([quality]) => quality)).toEqual([0.8, 0.65, 0.5]);
  });

  it('fails when even the lowest quality is over the limit', async () => {
    const encode = (): Promise<Blob | null> => Promise.resolve(webp(MAX_IMAGE_BYTES + 1));
    await expect(encodeWithinLimit(encode)).rejects.toThrow(/larger than the limit/);
  });

  it('reports WEBP_UNAVAILABLE when the encoder falls back to another format', async () => {
    const encode = (): Promise<Blob | null> =>
      Promise.resolve(new Blob([new Uint8Array(5)], { type: 'image/png' }));
    await expect(encodeWithinLimit(encode)).rejects.toMatchObject({ code: 'WEBP_UNAVAILABLE' });
  });

  it('fails only this image, not the import, when the encoder gives nothing', async () => {
    const result = encodeWithinLimit(() => Promise.resolve(null));
    await expect(result).rejects.toThrow(/could not encode/);
    await expect(result).rejects.not.toBeInstanceOf(HelpManualImportError);
  });
});

describe('convertImageToWebp', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('reports WEBP_UNAVAILABLE when the browser cannot decode images', async () => {
    vi.stubGlobal('createImageBitmap', undefined);
    await expect(convertImageToWebp(Uint8Array.of(1), 'image/jpeg')).rejects.toMatchObject({
      code: 'WEBP_UNAVAILABLE',
    });
  });

  it('scales, draws and encodes through the canvas', async () => {
    const drawImage = vi.fn();
    const close = vi.fn();
    vi.stubGlobal('createImageBitmap', () => Promise.resolve({ width: 4000, height: 1000, close }));
    vi.stubGlobal(
      'OffscreenCanvas',
      class {
        constructor(
          readonly width: number,
          readonly height: number,
        ) {}
        getContext(): unknown {
          return { drawImage };
        }
        convertToBlob(): Promise<Blob> {
          return Promise.resolve(webp(7));
        }
      },
    );

    const result = await convertImageToWebp(Uint8Array.of(1, 2), 'image/jpeg');

    expect(result.width).toBe(2000);
    expect(result.height).toBe(500);
    expect(result.bytes.length).toBe(7);
    expect(drawImage).toHaveBeenCalledWith(expect.anything(), 0, 0, 2000, 500);
    expect(close).toHaveBeenCalled();
  });
});
