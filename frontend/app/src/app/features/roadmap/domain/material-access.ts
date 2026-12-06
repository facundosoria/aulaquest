import type { NodeMaterial } from '../data-access/roadmap/roadmap.models';

/** An access URL that expires in less than this is renewed before opening it (T-42.3). */
export const MATERIAL_URL_EXPIRY_MARGIN_MS = 30_000;

/**
 * Whether the signed URL of a material is expired, or about to be (within the margin), at `nowMs`.
 * The clock is a parameter so the rule is testable. A missing or unparsable expiry is not treated
 * as expired: the backend only omits it when the URL does not expire.
 */
export function isMaterialUrlExpired(
  expiresAt: string | undefined,
  nowMs: number,
  marginMs: number = MATERIAL_URL_EXPIRY_MARGIN_MS,
): boolean {
  if (!expiresAt) return false;
  const expiresAtMs = Date.parse(expiresAt);
  return Number.isNaN(expiresAtMs) ? false : expiresAtMs - nowMs < marginMs;
}

/**
 * Schemes a material URL may use. `http:` is allowed on purpose: the platform's object storage
 * (Garage, reached over the tailnet) signs plain `http://` URLs (`S3_PUBLIC_ENDPOINT`), and so does
 * the `/_s3` rewrite of a front served from `http://localhost`. Anything else (`javascript:`,
 * `data:`, `ftp:`, a relative path) is discarded.
 */
const OPENABLE_MATERIAL_SCHEMES: readonly string[] = ['https:', 'http:'];

/** Only absolute `https://` or `http://` URLs are opened; any other scheme is discarded. */
export function isOpenableMaterialUrl(url: string | undefined): url is string {
  if (!url) return false;
  try {
    return OPENABLE_MATERIAL_SCHEMES.includes(new URL(url).protocol);
  } catch {
    return false;
  }
}

/**
 * How a material is shown inside the page (T-33.4, CA3 of HU-46). `html` is a page written by the
 * professor: always shown sanitized in a sandboxed frame, never opened as a file.
 */
export type EmbeddedViewer = 'pdf' | 'video' | 'image' | 'html';

/** File extensions the browser renders on its own, by viewer. Anything else opens in a new tab. */
const EMBEDDED_VIEWER_BY_EXTENSION: Readonly<Record<string, EmbeddedViewer>> = {
  pdf: 'pdf',
  mp4: 'video',
  webm: 'video',
  ogv: 'video',
  png: 'image',
  jpg: 'image',
  jpeg: 'image',
  gif: 'image',
  webp: 'image',
  html: 'html',
  htm: 'html',
};

/**
 * The viewer that shows this URL inside the page, or `undefined` to keep the new tab. Only a URL
 * on the app's own origin is embedded: the front edge rewrites the storage URLs to `/_s3` on that
 * origin, and a third-party URL may refuse to be framed. The extension of the last path segment
 * picks the viewer; an HTML page gets the `html` viewer, which frames its sanitized text in a
 * sandbox and never the file itself, so it never runs with the app's session.
 */
export function embeddedViewerOf(
  url: string | undefined,
  appOrigin: string,
): EmbeddedViewer | undefined {
  if (!isOpenableMaterialUrl(url)) return undefined;
  const parsed = new URL(url);
  if (parsed.origin !== appOrigin) return undefined;
  const fileName = parsed.pathname.split('/').pop() ?? '';
  const dot = fileName.lastIndexOf('.');
  if (dot < 0) return undefined;
  return EMBEDDED_VIEWER_BY_EXTENSION[fileName.slice(dot + 1).toLowerCase()];
}

/** Whether the URL is served from the app's own origin (the front edge's storage rewrite). */
export function isSameOriginUrl(url: string | undefined, appOrigin: string): boolean {
  if (!isOpenableMaterialUrl(url)) return false;
  return new URL(url).origin === appOrigin;
}

/** The part of `fetch` the material readers need, so tests can pass a fake. */
export type FetchLike = (url: string, init: RequestInit) => Promise<Response>;

/** What the storage tells about a file when Courses metadata is missing. */
export interface StorageFileInfo {
  contentType: string | null;
  fileName: string | null;
}

/**
 * Asks the storage what a file is, for a material whose Courses metadata could not be read and
 * whose signed URL has no extension. It reads the first bytes only (`Range`; a presigned URL is
 * signed for GET) and takes the MIME type, the name in `Content-Disposition`, or the `%PDF-`
 * signature when the storage serves it as a generic binary. Never throws: unknown reads as nulls.
 */
export async function probeStorageFile(
  url: string,
  signal?: AbortSignal,
  fetchFn: FetchLike = (u, init) => fetch(u, init),
): Promise<StorageFileInfo> {
  try {
    const response = await fetchFn(url, {
      method: 'GET',
      headers: { Range: 'bytes=0-4' },
      credentials: 'omit',
      signal,
    });
    if (!response.ok) return { contentType: null, fileName: null };
    const disposition = response.headers.get('content-disposition') ?? '';
    const name = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(disposition)?.[1];
    const head = (await response.text()).slice(0, 5);
    const type = (response.headers.get('content-type') ?? '').split(';')[0].trim().toLowerCase();
    return {
      contentType: head === '%PDF-' ? 'application/pdf' : type || null,
      fileName: name ? decodeURIComponent(name) : null,
    };
  } catch {
    return { contentType: null, fileName: null };
  }
}

/**
 * Reads the text of an HTML page material for its sandboxed viewer, without the app's cookies.
 * @throws when the storage does not answer the page
 */
export async function loadMaterialHtml(
  url: string,
  signal: AbortSignal,
  fetchFn: FetchLike = (u, init) => fetch(u, init),
): Promise<string> {
  const response = await fetchFn(url, { method: 'GET', credentials: 'omit', signal });
  if (!response.ok) throw new Error(`material ${response.status}`);
  return response.text();
}

/** The URL of a published material that is safe to open, if it has one. */
export function openableUrlOf(material: NodeMaterial | undefined): string | undefined {
  return material?.status === 'published' && isOpenableMaterialUrl(material.accessUrl)
    ? material.accessUrl
    : undefined;
}
