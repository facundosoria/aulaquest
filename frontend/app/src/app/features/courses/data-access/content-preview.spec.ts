import { afterEach, describe, expect, it, vi } from 'vitest';

import {
  contentPreviewKindOf,
  csvDelimiterOf,
  loadContentPreview,
  parseCsv,
  PREVIEW_TABLE_MAX_ROWS,
  PREVIEW_TEXT_MAX_CHARS,
  type PreviewFetch,
  videoEmbedUrlOf,
} from './content-preview';
import { CourseContent } from './course-content.models';

const FILE: CourseContent = {
  id: 'content-1',
  courseCohortId: 'cohort-1',
  courseSectionId: null,
  type: 'FILE',
  title: 'Guía',
  externalUrl: null,
  fileName: 'guia.pdf',
  contentType: 'application/pdf',
  size: 2048,
  status: 'READY',
  createdDatetime: '2026-10-10T12:00:00Z',
};

function fileOf(fileName: string, contentType: string | null): CourseContent {
  return { ...FILE, fileName, contentType };
}

function answering(body: BodyInit, ok = true): PreviewFetch {
  return vi.fn<PreviewFetch>(() => Promise.resolve(new Response(body, { status: ok ? 200 : 403 })));
}

describe('contentPreviewKindOf', () => {
  it.each([
    ['guia.pdf', 'application/pdf', 'pdf'],
    ['foto.png', 'image/png', 'image'],
    ['foto.jpg', 'image/jpeg', 'image'],
    ['foto.webp', 'image/webp', 'image'],
    ['notas.txt', 'text/plain; charset=utf-8', 'text'],
    ['apunte.md', 'text/markdown', 'markdown'],
    ['apunte.markdown', 'text/x-markdown', 'markdown'],
    ['notas.csv', 'text/csv', 'table'],
    [
      'informe.docx',
      'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
      'none',
    ],
    ['planilla.xlsx', 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet', 'none'],
    [
      'clase.pptx',
      'application/vnd.openxmlformats-officedocument.presentationml.presentation',
      'none',
    ],
  ])('shows %s (%s) as %s', (fileName, contentType, kind) => {
    expect(contentPreviewKindOf(fileOf(fileName, contentType))).toBe(kind);
  });

  it('falls back to the extension when the type is missing or generic', () => {
    expect(contentPreviewKindOf(fileOf('NOTAS.CSV', null))).toBe('table');
    expect(contentPreviewKindOf(fileOf('guia.pdf', 'application/octet-stream'))).toBe('pdf');
    expect(contentPreviewKindOf(fileOf('NOTAS.MD', null))).toBe('markdown');
    expect(contentPreviewKindOf(fileOf('guia.markdown', 'application/octet-stream'))).toBe(
      'markdown',
    );
  });

  it('never previews links or external videos', () => {
    expect(contentPreviewKindOf({ ...FILE, type: 'LINK' })).toBe('none');
    expect(contentPreviewKindOf({ ...FILE, type: 'VIDEO_EXTERNAL' })).toBe('none');
  });
});

describe('parseCsv', () => {
  it('splits rows and cells, honoring quotes, doubled quotes and line breaks inside quotes', () => {
    const csv = 'nombre,nota\r\n"Pérez, Ana",9\n"Dice ""hola""","línea 1\nlínea 2"\n';

    expect(parseCsv(csv)).toEqual([
      ['nombre', 'nota'],
      ['Pérez, Ana', '9'],
      ['Dice "hola"', 'línea 1\nlínea 2'],
    ]);
  });

  it('drops the byte order mark and empty lines', () => {
    expect(parseCsv('﻿a,b\n\n1,2')).toEqual([
      ['a', 'b'],
      ['1', '2'],
    ]);
  });

  it('reads the semicolon of spreadsheets saved in Spanish', () => {
    expect(csvDelimiterOf('nombre;nota;"a,b"\n1,5;2')).toBe(';');
    expect(parseCsv('nombre;nota\nAna;9,5')).toEqual([
      ['nombre', 'nota'],
      ['Ana', '9,5'],
    ]);
  });

  it('reads tab-separated files', () => {
    expect(parseCsv('a\tb\n1\t2')).toEqual([
      ['a', 'b'],
      ['1', '2'],
    ]);
  });
});

describe('loadContentPreview', () => {
  const signal = new AbortController().signal;

  afterEach(() => vi.restoreAllMocks());

  it('reads nothing for a file without viewer', async () => {
    const fetchFn = answering('');

    await expect(loadContentPreview('none', 'https://s/x.docx', signal, fetchFn)).resolves.toEqual({
      kind: 'none',
    });
    expect(fetchFn).not.toHaveBeenCalled();
  });

  it('shows an image straight from its signed URL', async () => {
    const fetchFn = answering('');

    await expect(
      loadContentPreview('image', 'https://s/foto.png', signal, fetchFn),
    ).resolves.toEqual({ kind: 'image', url: 'https://s/foto.png' });
    expect(fetchFn).not.toHaveBeenCalled();
  });

  it('shows a PDF from a local copy, without sending the app cookies', async () => {
    const createObjectUrl = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:local-pdf');
    // A string body: jsdom's Blob has no stream(), which Node's Response needs to read it.
    const fetchFn = answering('%PDF');

    const preview = await loadContentPreview('pdf', 'https://s/guia.pdf', signal, fetchFn);

    expect(preview).toEqual({ kind: 'pdf', objectUrl: 'blob:local-pdf' });
    expect(fetchFn).toHaveBeenCalledWith('https://s/guia.pdf', {
      method: 'GET',
      credentials: 'omit',
      signal,
    });
    expect((createObjectUrl.mock.calls[0][0] as Blob).type).toBe('application/pdf');
  });

  it('cuts a very long text and says so', async () => {
    const text = 'a'.repeat(PREVIEW_TEXT_MAX_CHARS + 10);

    const preview = await loadContentPreview('text', 'https://s/n.txt', signal, answering(text));

    expect(preview).toEqual({
      kind: 'text',
      text: 'a'.repeat(PREVIEW_TEXT_MAX_CHARS),
      truncated: true,
    });
  });

  it('reads a markdown file as text and warns when truncated', async () => {
    const md = '# Titulo\nTexto explicativo';
    const preview = await loadContentPreview(
      'markdown',
      'https://s/guia.md',
      signal,
      answering(md),
    );

    expect(preview).toEqual({
      kind: 'markdown',
      text: md,
      truncated: false,
    });
  });

  it('reads a CSV as a header and its first rows', async () => {
    const rows = Array.from({ length: PREVIEW_TABLE_MAX_ROWS + 1 }, (_, i) => `${i},x`);
    const csv = ['id,valor', ...rows].join('\n');

    const preview = await loadContentPreview('table', 'https://s/n.csv', signal, answering(csv));

    expect(preview.kind).toBe('table');
    if (preview.kind !== 'table') return;
    expect(preview.header).toEqual(['id', 'valor']);
    expect(preview.rows).toHaveLength(PREVIEW_TABLE_MAX_ROWS);
    expect(preview.truncated).toBe(true);
  });

  it('fails when the storage does not answer the file', async () => {
    await expect(
      loadContentPreview('text', 'https://s/n.txt', signal, answering('', false)),
    ).rejects.toThrow('403');
  });
});

describe('videoEmbedUrlOf', () => {
  it.each([
    [
      'https://www.youtube.com/watch?v=dQw4w9WgXcQ',
      'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ',
    ],
    [
      'https://youtu.be/dQw4w9WgXcQ?t=90',
      'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ?start=90',
    ],
    [
      'https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=1m30s',
      'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ?start=90',
    ],
    [
      'https://m.youtube.com/shorts/dQw4w9WgXcQ',
      'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ',
    ],
    [
      'https://music.youtube.com/watch?v=dQw4w9WgXcQ',
      'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ',
    ],
    [
      'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ',
      'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ',
    ],
    ['https://vimeo.com/76979871', 'https://player.vimeo.com/video/76979871'],
    ['https://vimeo.com/76979871/abc123', 'https://player.vimeo.com/video/76979871?h=abc123'],
  ])('plays %s from %s', (url, embed) => {
    expect(videoEmbedUrlOf(url)).toBe(embed);
  });

  it.each([
    'https://example.com/video.mp4',
    'https://www.youtube.com/watch?v=short',
    'https://www.youtube.com/@canal',
    'javascript:alert(1)',
    'no es una url',
    null,
  ])('has no player for %s', url => {
    expect(videoEmbedUrlOf(url)).toBeNull();
  });

  it('gives the player to YouTube and Vimeo videos only', () => {
    const video = (externalUrl: string): CourseContent => ({
      ...FILE,
      type: 'VIDEO_EXTERNAL',
      externalUrl,
      fileName: null,
      contentType: null,
    });

    expect(contentPreviewKindOf(video('https://youtu.be/dQw4w9WgXcQ'))).toBe('video');
    expect(contentPreviewKindOf(video('https://example.com/clase.mp4'))).toBe('none');
  });
});
