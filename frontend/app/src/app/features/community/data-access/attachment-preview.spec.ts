import { afterEach, describe, expect, it, vi } from 'vitest';

import {
  attachmentIcon,
  attachmentPreviewKind,
  fetchTextPreview,
  formatFileSize,
  TEXT_PREVIEW_MAX_BYTES,
  safePreviewUrl,
} from './attachment-preview';

describe('attachmentPreviewKind', () => {
  it.each([
    ['diagram.png', 'image'],
    ['PHOTO.JPG', 'image'],
    ['Main.java', 'text'],
    ['schema.sql', 'text'],
    ['data.json', 'text'],
    ['notes.txt', 'text'],
    ['guide.pdf', 'pdf'],
    ['source.zip', 'none'],
    ['logo.svg', 'none'],
    ['photo.jpeg', 'none'],
    ['png', 'none'],
  ] as const)('decides %s by its extension: %s', (filename, kind) => {
    expect(attachmentPreviewKind(filename)).toBe(kind);
  });
});

describe('safePreviewUrl', () => {
  it('keeps absolute http(s) URLs and drops anything else', () => {
    expect(safePreviewUrl('https://aula.test/_s3/a.png')).toBe('https://aula.test/_s3/a.png');
    expect(safePreviewUrl('http://localhost:4200/_s3/a.png')).toBe(
      'http://localhost:4200/_s3/a.png',
    );
    expect(safePreviewUrl('javascript:alert(1)')).toBeNull();
    expect(safePreviewUrl('data:image/png;base64,AAAA')).toBeNull();
    expect(safePreviewUrl('/_s3/a.png')).toBeNull();
    expect(safePreviewUrl(null)).toBeNull();
    expect(safePreviewUrl(undefined)).toBeNull();
  });
});

describe('formatFileSize', () => {
  it('formats bytes, kilobytes and megabytes, and a dash for unreadable sizes', () => {
    expect(formatFileSize(500)).toBe('500 B');
    expect(formatFileSize(2048)).toBe('2.0 KB');
    expect(formatFileSize(1048576)).toBe('1.0 MB');
    expect(formatFileSize(0)).toBe('0 B');
    expect(formatFileSize(null)).toBe('—');
    expect(formatFileSize(undefined)).toBe('—');
    expect(formatFileSize(-5)).toBe('—');
  });
});

describe('attachmentIcon', () => {
  it('picks the icon by extension', () => {
    expect(attachmentIcon('guide.pdf')).toBe('pdf');
    expect(attachmentIcon('source.zip')).toBe('folder');
    expect(attachmentIcon('diagram.png')).toBe('eye');
    expect(attachmentIcon('Main.java')).toBe('scroll');
  });
});

describe('fetchTextPreview', () => {
  const answer = (body: Uint8Array | string, ok = true): Response =>
    ({
      ok,
      status: ok ? 200 : 403,
      arrayBuffer: () =>
        Promise.resolve((typeof body === 'string' ? new TextEncoder().encode(body) : body).buffer),
    }) as Response;

  afterEach(() => vi.unstubAllGlobals());

  it('reads the file without credentials and returns it as text', async () => {
    const fetchMock = vi.fn().mockResolvedValue(answer('SELECT 1;\n  -- ñ'));
    vi.stubGlobal('fetch', fetchMock);

    await expect(fetchTextPreview('https://s3.test/a.sql')).resolves.toEqual({
      text: 'SELECT 1;\n  -- ñ',
      truncated: false,
    });
    expect(fetchMock).toHaveBeenCalledWith('https://s3.test/a.sql', {
      credentials: 'omit',
      signal: undefined,
    });
  });

  it('keeps only the first megabyte of a larger file and says it was cut', async () => {
    const bytes = new Uint8Array(TEXT_PREVIEW_MAX_BYTES + 10).fill(97);
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(answer(bytes)));

    const preview = await fetchTextPreview('https://s3.test/big.txt');

    expect(preview.truncated).toBe(true);
    expect(preview.text).toHaveLength(TEXT_PREVIEW_MAX_BYTES);
  });

  it('fails on an error status, such as an expired URL', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(answer('denied', false)));

    await expect(fetchTextPreview('https://s3.test/a.txt')).rejects.toThrow();
  });
});
