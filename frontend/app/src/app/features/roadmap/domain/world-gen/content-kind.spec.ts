import { describe, expect, it } from 'vitest';

import { contentKindOf, defaultContentKindOf } from './content-kind';

describe('contentKindOf', () => {
  it.each([
    [
      'an external video',
      { type: 'VIDEO_EXTERNAL', fileName: null, contentType: null, externalUrl: null },
      'video',
    ],
    ['a link', { type: 'LINK', fileName: null, contentType: null, externalUrl: null }, 'link'],
    [
      'a GitHub repository',
      { type: 'GITHUB_REPO', fileName: null, contentType: null, externalUrl: null },
      'link',
    ],
    [
      'an interactive page',
      { type: 'HTML_INTERACTIVE', fileName: null, contentType: null, externalUrl: null },
      'html',
    ],
    [
      'an uploaded html page by its type',
      {
        type: 'FILE',
        fileName: 'x.bin',
        contentType: 'text/html; charset=utf-8',
        externalUrl: null,
      },
      'html',
    ],
    [
      'an uploaded html page by its name',
      { type: 'FILE', fileName: 'Guide.HTM', contentType: null, externalUrl: null },
      'html',
    ],
    [
      'an uploaded video file',
      { type: 'FILE', fileName: 'clip.mp4', contentType: 'video/mp4', externalUrl: null },
      'video',
    ],
    [
      'a markdown page by its type',
      { type: 'FILE', fileName: 'notes', contentType: 'text/markdown', externalUrl: null },
      'html',
    ],
    [
      'a markdown page by its extension',
      { type: 'FILE', fileName: 'Notes.MD', contentType: null, externalUrl: null },
      'html',
    ],
    [
      'a plain text file',
      { type: 'FILE', fileName: 'a.txt', contentType: 'text/plain', externalUrl: null },
      'file',
    ],
    [
      'a pdf',
      { type: 'FILE', fileName: 'a.pdf', contentType: 'application/pdf', externalUrl: null },
      'file',
    ],
    [
      'a file with no facts',
      { type: 'FILE', fileName: null, contentType: null, externalUrl: null },
      'file',
    ],
  ] as const)('reads %s as %s', (_label, content, kind) => {
    expect(contentKindOf(content)).toBe(kind);
  });
});

describe('defaultContentKindOf', () => {
  it('keeps what a chest says about itself until the real content is known', () => {
    expect(defaultContentKindOf('video')).toBe('video');
    expect(defaultContentKindOf('link')).toBe('link');
    expect(defaultContentKindOf('document')).toBe('file');
    expect(defaultContentKindOf('image')).toBe('file');
    expect(defaultContentKindOf('exercise')).toBe('file');
  });
});
