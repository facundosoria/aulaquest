import { InjectionToken } from '@angular/core';

import { CourseContent, extensionOf } from './course-content.models';
import { parseYouTubeUrl } from './youtube-url';

/**
 * How a course content is shown inside the page: `pdf` in the browser's PDF viewer, `image` as an
 * image, `text` as plain text, `table` as a table (CSV), `video` in the player of YouTube or Vimeo,
 * and `none` when the browser cannot render it (Word, Excel and PowerPoint, or a video from any
 * other site), so the page offers the download or the link instead.
 */
export type ContentPreviewKind = 'pdf' | 'image' | 'text' | 'markdown' | 'table' | 'video' | 'none';

/** Largest text shown in the viewer; the rest is left to the download. */
export const PREVIEW_TEXT_MAX_CHARS = 200_000;

/** Largest number of CSV data rows shown in the viewer. */
export const PREVIEW_TABLE_MAX_ROWS = 500;

/** What the viewer shows for one file, already read and parsed. */
export type ContentPreview =
  | { kind: 'pdf'; objectUrl: string }
  | { kind: 'image'; url: string }
  | { kind: 'text'; text: string; truncated: boolean }
  | { kind: 'markdown'; text: string; truncated: boolean }
  | { kind: 'table'; header: string[]; rows: string[][]; truncated: boolean }
  | { kind: 'video'; embedUrl: string }
  | { kind: 'none' };

const KIND_BY_MIME: Readonly<Record<string, ContentPreviewKind>> = {
  'application/pdf': 'pdf',
  'image/png': 'image',
  'image/jpeg': 'image',
  'image/webp': 'image',
  'text/plain': 'text',
  'text/markdown': 'markdown',
  'text/x-markdown': 'markdown',
  'text/csv': 'table',
};

const KIND_BY_EXTENSION: Readonly<Record<string, ContentPreviewKind>> = {
  pdf: 'pdf',
  png: 'image',
  jpg: 'image',
  jpeg: 'image',
  webp: 'image',
  txt: 'text',
  md: 'markdown',
  markdown: 'markdown',
  csv: 'table',
};

/**
 * The viewer for a content. A file's comes from its declared MIME type and, when the type is
 * missing or generic, from the extension of its name. An external video has the player when it is
 * on YouTube or Vimeo. Links never reach the viewer.
 */
export function contentPreviewKindOf(
  content: Pick<CourseContent, 'type' | 'contentType' | 'fileName' | 'externalUrl'>,
): ContentPreviewKind {
  if (content.type === 'VIDEO_EXTERNAL') {
    return videoEmbedUrlOf(content.externalUrl) ? 'video' : 'none';
  }
  if (content.type !== 'FILE') return 'none';
  const mime = (content.contentType ?? '').split(';')[0].trim().toLowerCase();
  return KIND_BY_MIME[mime] ?? KIND_BY_EXTENSION[extensionOf(content.fileName ?? '')] ?? 'none';
}

/** Embedded players the viewer frames: the only addresses a video frame may point at. */
export const VIDEO_EMBED_ORIGINS: readonly string[] = [
  'https://www.youtube-nocookie.com/embed/',
  'https://player.vimeo.com/video/',
];

/**
 * Player address of a YouTube or Vimeo video, or null for any other address. YouTube plays from
 * its no-cookie domain, so it sets no tracking cookie until the student plays the video; a start
 * time in the link (`t=90`, `t=1m30s`) is kept.
 */
export function videoEmbedUrlOf(url: string | null | undefined): string | null {
  let parsed: URL;
  try {
    parsed = new URL(url ?? '');
  } catch {
    return null;
  }
  if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') return null;
  const youtube = parseYouTubeUrl(parsed.href);
  if (youtube.kind === 'video') {
    const start = youtube.startSeconds ? `?start=${youtube.startSeconds}` : '';
    return `${VIDEO_EMBED_ORIGINS[0]}${youtube.videoId}${start}`;
  }
  if (youtube.kind === 'youtube-not-a-video') return null;
  const host = parsed.hostname.toLowerCase();
  if (host === 'vimeo.com' || host === 'www.vimeo.com' || host === 'player.vimeo.com') {
    const [first, second, third] = parsed.pathname.split('/').filter(Boolean);
    const [id, hash] = first === 'video' ? [second, third] : [first, second];
    if (!id || !/^\d+$/.test(id)) return null;
    const privateHash =
      parsed.searchParams.get('h') ?? (hash && /^[a-f0-9]+$/i.test(hash) ? hash : null);
    return `${VIDEO_EMBED_ORIGINS[1]}${id}${privateHash ? `?h=${privateHash}` : ''}`;
  }
  return null;
}

/** The part of `fetch` the loader needs, so tests can pass a fake. */
export type PreviewFetch = (url: string, init: RequestInit) => Promise<Response>;

/**
 * Reads a file for the viewer from its signed URL. The app's cookies never go to the storage: the
 * signature in the URL authorizes the read. A PDF is shown from a local copy typed
 * `application/pdf`, so the browser renders it even when the storage would answer the frame's own
 * request as a download; the caller releases `objectUrl` with `URL.revokeObjectURL`. An image is
 * shown straight from the signed URL, and a video from its player address.
 * @throws when the storage does not answer the file
 */
export async function loadContentPreview(
  kind: ContentPreviewKind,
  url: string,
  signal: AbortSignal,
  fetchFn: PreviewFetch = (u, init) => fetch(u, init),
): Promise<ContentPreview> {
  if (kind === 'none') return { kind };
  if (kind === 'image') return { kind, url };
  if (kind === 'video') return { kind, embedUrl: url };
  const response = await fetchFn(url, { method: 'GET', credentials: 'omit', signal });
  if (!response.ok) throw new Error(`course content ${response.status}`);
  if (kind === 'pdf') {
    const bytes = await response.blob();
    return {
      kind,
      objectUrl: URL.createObjectURL(new Blob([bytes], { type: 'application/pdf' })),
    };
  }
  return previewOfText(kind, await response.text());
}

/**
 * Builds the viewer of bytes already in the browser, e.g. a file the teacher just picked and has
 * not uploaded yet. A PDF and an image are shown from a local copy: the caller releases the
 * `blob:` URL (`objectUrl` of a PDF, `url` of an image) with `URL.revokeObjectURL`.
 */
export async function previewOfBlob(kind: ContentPreviewKind, blob: Blob): Promise<ContentPreview> {
  if (kind === 'none' || kind === 'video') return { kind: 'none' };
  if (kind === 'pdf') {
    return {
      kind,
      objectUrl: URL.createObjectURL(new Blob([blob], { type: 'application/pdf' })),
    };
  }
  if (kind === 'image') return { kind, url: URL.createObjectURL(blob) };
  return previewOfText(kind, await blob.text());
}

/** Plain text, Markdown or a CSV table, cut at the viewer's limits. */
function previewOfText(kind: 'text' | 'markdown' | 'table', text: string): ContentPreview {
  if (kind === 'text' || kind === 'markdown') {
    return {
      kind,
      text: text.slice(0, PREVIEW_TEXT_MAX_CHARS),
      truncated: text.length > PREVIEW_TEXT_MAX_CHARS,
    };
  }
  const [header = [], ...rows] = parseCsv(text);
  return {
    kind,
    header,
    rows: rows.slice(0, PREVIEW_TABLE_MAX_ROWS),
    truncated: rows.length > PREVIEW_TABLE_MAX_ROWS,
  };
}

/** Reads a content for its viewer. */
export type ContentPreviewLoader = (
  kind: ContentPreviewKind,
  url: string,
  signal: AbortSignal,
) => Promise<ContentPreview>;

/** The viewer's reader; a token so tests can swap the storage read. */
export const CONTENT_PREVIEW_LOADER = new InjectionToken<ContentPreviewLoader>(
  'ContentPreviewLoader',
  {
    factory: (): ContentPreviewLoader => (kind, url, signal) =>
      loadContentPreview(kind, url, signal),
  },
);

/**
 * Delimiter of a CSV, guessed from its first line: spreadsheets set to Spanish save with `;`, the
 * rest with `,`, and some exports use tabs. Delimiters inside quotes do not count.
 */
export function csvDelimiterOf(text: string): string {
  const counts = new Map<string, number>([
    [',', 0],
    [';', 0],
    ['\t', 0],
  ]);
  let quoted = false;
  for (const char of text) {
    if (char === '"') quoted = !quoted;
    else if (!quoted && (char === '\n' || char === '\r')) break;
    else if (!quoted && counts.has(char)) counts.set(char, (counts.get(char) ?? 0) + 1);
  }
  let best = ',';
  for (const [delimiter, count] of counts) {
    if (count > (counts.get(best) ?? 0)) best = delimiter;
  }
  return best;
}

/**
 * Splits a CSV into rows of cells (RFC 4180): quoted cells may hold the delimiter, line breaks and
 * doubled quotes. A byte order mark and empty lines are dropped.
 */
export function parseCsv(text: string, delimiter: string = csvDelimiterOf(text)): string[][] {
  const source = text.startsWith('﻿') ? text.slice(1) : text;
  const rows: string[][] = [];
  let row: string[] = [];
  let cell = '';
  let quoted = false;
  const endRow = (): void => {
    row.push(cell);
    if (row.length > 1 || row[0] !== '') rows.push(row);
    row = [];
    cell = '';
  };
  for (let i = 0; i < source.length; i++) {
    const char = source[i];
    if (quoted) {
      if (char === '"' && source[i + 1] === '"') {
        cell += '"';
        i++;
      } else if (char === '"') {
        quoted = false;
      } else {
        cell += char;
      }
    } else if (char === '"') {
      quoted = true;
    } else if (char === delimiter) {
      row.push(cell);
      cell = '';
    } else if (char === '\n' || char === '\r') {
      if (char === '\r' && source[i + 1] === '\n') i++;
      endRow();
    } else {
      cell += char;
    }
  }
  if (cell !== '' || row.length > 0) endRow();
  return rows;
}
