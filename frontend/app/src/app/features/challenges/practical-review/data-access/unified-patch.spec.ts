import { describe, expect, it } from 'vitest';

import { parseHunkHeader, parseUnifiedPatch } from './unified-patch';

describe('parseUnifiedPatch', () => {
  it('numbers context, added and deleted lines on their own side', () => {
    const rows = parseUnifiedPatch(
      ['@@ -1,3 +1,3 @@ class A {', ' keep', '-old', '+new', ' tail', ''].join('\n'),
    );

    expect(rows).toEqual([
      { kind: 'hunk', oldLine: null, newLine: null, text: '@@ -1,3 +1,3 @@ class A {' },
      { kind: 'context', oldLine: 1, newLine: 1, text: 'keep' },
      { kind: 'del', oldLine: 2, newLine: null, text: 'old' },
      { kind: 'add', oldLine: null, newLine: 2, text: 'new' },
      { kind: 'context', oldLine: 3, newLine: 3, text: 'tail' },
    ]);
  });

  it('starts each hunk at the numbers of its own header', () => {
    const rows = parseUnifiedPatch(
      [
        '@@ -3,13 +3,16 @@ public class Calculator {',
        ' a',
        '+b',
        '@@ -40,2 +43,2 @@',
        '-c',
        '+d',
      ].join('\n'),
    );

    expect(rows.filter(row => row.kind === 'hunk').map(row => row.text)).toEqual([
      '@@ -3,13 +3,16 @@ public class Calculator {',
      '@@ -40,2 +43,2 @@',
    ]);
    expect(rows[1]).toMatchObject({ kind: 'context', oldLine: 3, newLine: 3 });
    expect(rows[2]).toMatchObject({ kind: 'add', newLine: 4 });
    expect(rows[4]).toMatchObject({ kind: 'del', oldLine: 40, newLine: null });
    expect(rows[5]).toMatchObject({ kind: 'add', oldLine: null, newLine: 43 });
  });

  it('reads hunk headers without counts as one line per side', () => {
    const rows = parseUnifiedPatch('@@ -7 +7 @@\n-x\n+y');

    expect(rows[0]).toMatchObject({ kind: 'hunk', text: '@@ -7 +7 @@' });
    expect(rows[1]).toMatchObject({ kind: 'del', oldLine: 7, newLine: null, text: 'x' });
    expect(rows[2]).toMatchObject({ kind: 'add', oldLine: null, newLine: 7, text: 'y' });
  });

  it('skips the no-newline marker without moving the numbers', () => {
    const rows = parseUnifiedPatch(
      '@@ -1,1 +1,1 @@\n-last\n\\ No newline at end of file\n+last\n\\ No newline at end of file',
    );

    expect(rows.map(row => row.kind)).toEqual(['hunk', 'del', 'add']);
    expect(rows[2]).toMatchObject({ oldLine: null, newLine: 1, text: 'last' });
  });

  it('ignores lines before the first hunk and a final empty line', () => {
    const rows = parseUnifiedPatch('garbage\n@@ -1 +1 @@\n+one\n');

    expect(rows).toHaveLength(2);
    expect(rows[1]).toMatchObject({ kind: 'add', text: 'one' });
  });

  it('keeps an empty line inside a hunk as an empty context line', () => {
    const rows = parseUnifiedPatch('@@ -1,3 +1,3 @@\n a\n\n c');

    expect(rows.slice(1)).toEqual([
      { kind: 'context', oldLine: 1, newLine: 1, text: 'a' },
      { kind: 'context', oldLine: 2, newLine: 2, text: '' },
      { kind: 'context', oldLine: 3, newLine: 3, text: 'c' },
    ]);
  });

  it('returns no rows for an empty patch', () => {
    expect(parseUnifiedPatch('')).toEqual([]);
  });
});

describe('parseHunkHeader', () => {
  it('reads both ranges and defaults the counts to one', () => {
    expect(parseHunkHeader('@@ -3,13 +3,16 @@ public class Calculator {')).toEqual({
      oldStart: 3,
      oldCount: 13,
      newStart: 3,
      newCount: 16,
    });
    expect(parseHunkHeader('@@ -7 +9 @@')).toEqual({
      oldStart: 7,
      oldCount: 1,
      newStart: 9,
      newCount: 1,
    });
    expect(parseHunkHeader('not a header')).toBeNull();
  });
});
