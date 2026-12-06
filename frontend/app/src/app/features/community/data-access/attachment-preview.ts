import type { GenericIconName } from '@2026-p4-fe/ui';

/** How an attachment is previewed: complete image, plain-text block, or only a download chip. */
export type AttachmentPreviewKind = 'image' | 'text' | 'pdf' | 'none';

/**
 * Extensions the backend signs a preview URL for. The kind comes from the extension, never from
 * `content_type`: the client chooses that one and the backend does not check it.
 */
const PREVIEW_KIND_BY_EXTENSION: Readonly<Record<string, AttachmentPreviewKind>> = {
  png: 'image',
  jpg: 'image',
  java: 'text',
  sql: 'text',
  json: 'text',
  txt: 'text',
  pdf: 'pdf',
};

/** Schemes a preview URL may use: the `/_s3` proxy signs `https://`, or `http://` on localhost. */
const PREVIEW_URL_SCHEMES: readonly string[] = ['https:', 'http:'];

/**
 * Lower-case extension of a file name, without the dot.
 * @param filename the file name
 * @returns the extension, or empty when the name has none
 */
export function fileExtension(filename: string): string {
  const dot = filename.lastIndexOf('.');
  return dot > 0 ? filename.slice(dot + 1).toLowerCase() : '';
}

/**
 * How an attachment is previewed, decided by its extension (backend allowlist).
 * @param filename the file name of the attachment
 * @returns the preview kind
 */
export function attachmentPreviewKind(filename: string): AttachmentPreviewKind {
  return PREVIEW_KIND_BY_EXTENSION[fileExtension(filename)] ?? 'none';
}

/**
 * Keeps a preview URL only when it is an absolute `http(s)` URL, so a `javascript:` or `data:`
 * value never reaches an `src` or a `fetch`.
 * @param url the preview URL the backend sent
 * @returns the URL, or null when it is missing or unsafe
 */
export function safePreviewUrl(url: string | null | undefined): string | null {
  if (!url) return null;
  try {
    return PREVIEW_URL_SCHEMES.includes(new URL(url).protocol) ? url : null;
  } catch {
    return null;
  }
}

/**
 * Formats a byte count as B, KB or MB.
 * @param bytes the size in bytes
 * @returns the size for people, or a dash when it is unreadable
 */
export function formatFileSize(bytes: number | null | undefined): string {
  if (bytes == null || isNaN(bytes) || bytes < 0) return '—';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

/**
 * Kit icon of an attachment, by extension.
 * @param filename the file name of the attachment
 * @returns the icon name
 */
export function attachmentIcon(filename: string): GenericIconName {
  const extension = fileExtension(filename);
  if (extension === 'pdf') return 'pdf';
  if (['zip', 'tar', 'gz', '7z', 'rar'].includes(extension)) return 'folder';
  if (attachmentPreviewKind(filename) === 'image') return 'eye';
  return 'scroll';
}

/** Bytes of a text file the preview shows; the rest is left to the download. */
export const TEXT_PREVIEW_MAX_BYTES = 1024 * 1024;

/** The text of an attachment as the preview shows it. */
export interface TextPreview {
  text: string;
  /** The file is larger than {@link TEXT_PREVIEW_MAX_BYTES} and only its start is shown. */
  truncated: boolean;
}

/**
 * Reads a text attachment from its preview URL, without cookies (the URL carries its own
 * signature). The whole file is read and cut here rather than asked for with a `Range` header:
 * uploads are capped at 5 MB, and a plain GET needs no CORS preflight nor proxy support for ranges.
 * A character split by the cut decodes as a replacement mark, which is fine for a preview.
 * @param url the presigned preview URL
 * @param signal aborts the request when the preview goes away
 * @returns the text, cut at {@link TEXT_PREVIEW_MAX_BYTES}
 */
export async function fetchTextPreview(url: string, signal?: AbortSignal): Promise<TextPreview> {
  const response = await fetch(url, { credentials: 'omit', signal });
  if (!response.ok) {
    throw new Error(`Text preview failed with status ${response.status}`);
  }
  const bytes = new Uint8Array(await response.arrayBuffer());
  const truncated = bytes.byteLength > TEXT_PREVIEW_MAX_BYTES;
  const shown = truncated ? bytes.subarray(0, TEXT_PREVIEW_MAX_BYTES) : bytes;
  return { text: new TextDecoder().decode(shown), truncated };
}
