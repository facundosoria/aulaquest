import { HelpManualImportError, type WebpImage } from './help-manual-import.models';

/** Longest side of a package image, in pixels. Larger images are scaled down, never up. */
export const MAX_IMAGE_SIDE = 2000;
/** Largest size of a package image, in bytes (the backend rejects more than 1 MiB). */
export const MAX_IMAGE_BYTES = 1_048_576;
/** WebP qualities to try, best first, until the image fits `MAX_IMAGE_BYTES`. */
export const WEBP_QUALITIES: readonly number[] = [0.8, 0.65, 0.5, 0.35, 0.2];

const WEBP_TYPE = 'image/webp';

/** Size of the converted image: the source size, scaled down so its longest side fits the limit. */
export function fitWithinMaxSide(
  width: number,
  height: number,
  maxSide = MAX_IMAGE_SIDE,
): { readonly width: number; readonly height: number } {
  const longest = Math.max(width, height);
  if (longest <= maxSide) {
    return { width, height };
  }
  const scale = maxSide / longest;
  return {
    width: Math.max(1, Math.round(width * scale)),
    height: Math.max(1, Math.round(height * scale)),
  };
}

/**
 * Encodes with each quality in turn until the result fits `maxBytes`.
 *
 * @param encode Encodes the image at a quality; resolves to `null` when the encoder fails.
 * @throws HelpManualImportError `WEBP_UNAVAILABLE` when the encoder gives a blob that is not WebP
 *   (browsers fall back to PNG when they cannot encode WebP).
 * @throws Error when the encoder fails for this image, or even the lowest quality is larger than
 *   `maxBytes`.
 */
export async function encodeWithinLimit(
  encode: (quality: number) => Promise<Blob | null>,
  maxBytes = MAX_IMAGE_BYTES,
  qualities: readonly number[] = WEBP_QUALITIES,
): Promise<Blob> {
  for (const quality of qualities) {
    const blob = await encode(quality);
    if (!blob) {
      // The encoder failed for this image only (too large for the canvas, out of memory): the
      // importer leaves it out and goes on with the others.
      throw new Error('The encoder could not encode this image');
    }
    if (blob.type !== WEBP_TYPE) {
      throw new HelpManualImportError('WEBP_UNAVAILABLE');
    }
    if (blob.size <= maxBytes) {
      return blob;
    }
  }
  throw new Error('Image is larger than the limit even at the lowest quality');
}

function drawingSurface(
  width: number,
  height: number,
): {
  readonly context: OffscreenCanvasRenderingContext2D | CanvasRenderingContext2D | null;
  readonly toBlob: (quality: number) => Promise<Blob | null>;
} {
  if (typeof OffscreenCanvas !== 'undefined') {
    const canvas = new OffscreenCanvas(width, height);
    return {
      context: canvas.getContext('2d'),
      toBlob: quality => canvas.convertToBlob({ type: WEBP_TYPE, quality }).catch(() => null),
    };
  }
  if (typeof document === 'undefined') {
    throw new HelpManualImportError('WEBP_UNAVAILABLE');
  }
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  return {
    context: canvas.getContext('2d'),
    toBlob: quality => new Promise(resolve => canvas.toBlob(resolve, WEBP_TYPE, quality)),
  };
}

/**
 * Default `WebpEncoder`: decodes the image with the browser, scales it down to at most
 * `MAX_IMAGE_SIDE` px on its longest side, and encodes it as WebP (quality 0.8, lowered until it
 * fits `MAX_IMAGE_BYTES`).
 *
 * @throws HelpManualImportError `WEBP_UNAVAILABLE` when the browser cannot decode or encode through
 *   a canvas.
 * @throws Error when this one image cannot be decoded or stays larger than the limit.
 */
export async function convertImageToWebp(source: Uint8Array, mimeType: string): Promise<WebpImage> {
  if (typeof createImageBitmap === 'undefined') {
    throw new HelpManualImportError('WEBP_UNAVAILABLE');
  }
  const bitmap = await createImageBitmap(new Blob([source.slice()], { type: mimeType }));
  try {
    const { width, height } = fitWithinMaxSide(bitmap.width, bitmap.height);
    const surface = drawingSurface(width, height);
    if (!surface.context) {
      throw new HelpManualImportError('WEBP_UNAVAILABLE');
    }
    surface.context.drawImage(bitmap, 0, 0, width, height);
    const blob = await encodeWithinLimit(surface.toBlob);
    return { bytes: new Uint8Array(await blob.arrayBuffer()), width, height };
  } finally {
    bitmap.close();
  }
}
