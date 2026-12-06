import { describe, expect, it } from 'vitest';

import { formatCodeCommentLink, splitCodeCommentLinks } from './code-comment-link';

describe('code comment links', () => {
  it('round-trips a range and a single line', () => {
    const range = formatCodeCommentLink('Ver comentario · Main.java L12', 'src/Main.java', 12, 14);
    expect(range).toBe('[Ver comentario · Main.java L12](code://src/Main.java#L12-L14)');
    expect(splitCodeCommentLinks(range)).toEqual([
      {
        kind: 'code',
        label: 'Ver comentario · Main.java L12',
        path: 'src/Main.java',
        startLine: 12,
        endLine: 14,
      },
    ]);
    const single = formatCodeCommentLink('Ver', 'A.java', 3, 3);
    expect(single).toBe('[Ver](code://A.java#L3)');
    expect(splitCodeCommentLinks(single)[0]).toMatchObject({ startLine: 3, endLine: 3 });
  });

  it('keeps text without links as one text segment', () => {
    expect(splitCodeCommentLinks('Sin enlaces\nacá')).toEqual([
      { kind: 'text', text: 'Sin enlaces\nacá' },
    ]);
    expect(splitCodeCommentLinks('')).toEqual([]);
  });

  it('finds two links with the text between and around them', () => {
    const a = formatCodeCommentLink('A', 'a.java', 1, 1);
    const b = formatCodeCommentLink('B', 'b.java', 2, 4);
    const segments = splitCodeCommentLinks(`Mirá ${a}\n y ${b}.`);
    expect(segments.map(segment => segment.kind)).toEqual(['text', 'code', 'text', 'code', 'text']);
    expect(segments[2]).toEqual({ kind: 'text', text: '\n y ' });
    expect(segments[3]).toMatchObject({ path: 'b.java', startLine: 2, endLine: 4 });
  });
});
