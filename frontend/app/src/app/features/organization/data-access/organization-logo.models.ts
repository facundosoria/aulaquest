import { platformOrganizationErrorStatus } from './platform-organizations.errors';

/** Image types and size users-service accepts for an organization logo (checked again there). */
export const LOGO_CONTENT_TYPES: readonly string[] = ['image/jpeg', 'image/png', 'image/webp'];
/** Size users-service accepts once the image is uploaded (after `downscaleLogo`). */
export const LOGO_MAX_BYTES = 2 * 1024 * 1024;
/**
 * Cap on the file the user picks. It is larger than LOGO_MAX_BYTES because downscaling can bring a
 * big photo well under it; it only exists so an absurd file is not decoded in memory.
 */
export const LOGO_MAX_SOURCE_BYTES = 20 * 1024 * 1024;
/** Value for the `accept` attribute of the file picker. */
export const LOGO_ACCEPT = LOGO_CONTENT_TYPES.join(',');

export type LogoFileProblem = 'type' | 'size';

/** Client-side check of the picked file, before any work (UX only); the size is rechecked after shrinking. */
export function logoFileProblem(file: File): LogoFileProblem | null {
  if (!LOGO_CONTENT_TYPES.includes(file.type)) return 'type';
  if (file.size > LOGO_MAX_SOURCE_BYTES) return 'size';
  return null;
}

/** Translation key for a rejected picked file, or null when it is fine. Shared by both pages. */
export function logoFileProblemKey(file: File): string | null {
  switch (logoFileProblem(file)) {
    case 'type':
      return 'organization.platform.brand.logoErrorType';
    case 'size':
      return 'organization.platform.brand.logoErrorSourceSize';
    default:
      return null;
  }
}

/** Longest side, in pixels, of the logo that gets uploaded: it never shows larger than this. */
export const LOGO_MAX_SIDE = 512;

/**
 * Shrinks the image so its longest side fits LOGO_MAX_SIDE, keeping the proportions and the type
 * (PNG and WebP keep their transparency). Returns the original file when it is already small, the
 * browser cannot decode it, or the result would not be lighter: users-service validates it anyway.
 */
export async function downscaleLogo(file: File): Promise<File> {
  let bitmap: ImageBitmap;
  try {
    bitmap = await createImageBitmap(file);
  } catch {
    return file;
  }
  const scale = LOGO_MAX_SIDE / Math.max(bitmap.width, bitmap.height);
  if (scale >= 1) {
    bitmap.close();
    return file;
  }
  try {
    const canvas = document.createElement('canvas');
    // At least 1 px: a very elongated image (40000x10) would round its short side to 0.
    canvas.width = Math.max(1, Math.round(bitmap.width * scale));
    canvas.height = Math.max(1, Math.round(bitmap.height * scale));
    const context = canvas.getContext('2d');
    if (!context) return file;
    context.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
    const blob = await new Promise<Blob | null>(resolve => canvas.toBlob(resolve, file.type, 0.9));
    if (blob?.type !== file.type || blob.size >= file.size) return file;
    return new File([blob], file.name, { type: file.type });
  } catch {
    return file;
  } finally {
    bitmap.close();
  }
}

/** The logo is still over LOGO_MAX_BYTES after being shrunk, so the backend would reject it. */
export class LogoTooLargeError extends Error {
  constructor() {
    super('Logo exceeds the maximum size after downscaling');
  }
}

/** Translation key explaining why a logo upload or removal failed. */
export function logoUploadErrorKey(error: unknown): string {
  if (error instanceof LogoTooLargeError) return 'organization.platform.brand.logoErrorSize';
  switch (platformOrganizationErrorStatus(error)) {
    case 400:
      return 'organization.platform.brand.logoErrorInvalid';
    case 403:
      return 'organization.platform.brand.logoErrorForbidden';
    case 503:
      return 'organization.platform.brand.logoErrorUnavailable';
    default:
      return 'organization.platform.brand.logoErrorFailed';
  }
}
