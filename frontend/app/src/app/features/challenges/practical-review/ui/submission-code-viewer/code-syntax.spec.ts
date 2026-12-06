import { describe, expect, it } from 'vitest';

import {
  CodeTokenizer,
  codeLanguageId,
  highlightRows,
  plainSpans,
  spansOf,
  syntaxKindOf,
} from './code-syntax';

const noTokens = (): Promise<CodeTokenizer> => Promise.resolve((): never[][] => []);

describe('code-syntax', () => {
  it.each([
    ['JAVA', 'src/Main.java', 'java'],
    ['JAVA', 'notes.txt', 'plaintext'],
    ['JAVASCRIPT', 'src/index.mjs', 'javascript'],
    ['UNKNOWN', 'src/index.js', 'plaintext'],
    [undefined, 'config.json', 'json'],
  ])('resolves the language of %s %s', (code, path, expected) => {
    expect(codeLanguageId(path, code)).toBe(expected);
  });

  it.each([
    ['frontend/src/main.ts', 'typescript'],
    ['frontend/src/styles.scss', 'scss'],
    ['frontend/src/index.html', 'html'],
    ['frontend/src/styles.css', 'css'],
    ['frontend/package.json', 'json'],
    ['frontend/README.md', 'markdown'],
    ['frontend/config.yml', 'yaml'],
    ['frontend/notes.xyz', 'plaintext'],
  ])('resolves Java frontend file %s as %s', (path, expected) => {
    expect(codeLanguageId(path, 'JAVA')).toBe(expected);
  });

  it.each([
    ['keyword.java', 'keyword'],
    ['string.escape.java', 'string'],
    ['comment.block.java', 'comment'],
    ['number.hex', 'number'],
    ['type.identifier', 'type'],
    ['annotation.java', 'meta'],
    ['tag.xml', 'keyword'],
    ['attribute.name.xml', 'type'],
    ['attribute.value.xml', 'string'],
    ['metatag.xml', 'meta'],
    ['string.key.json', 'string'],
    ['delimiter.bracket', 'plain'],
    ['identifier', 'plain'],
  ])('maps the Monaco token %s to %s', (tokenType, kind) => {
    expect(syntaxKindOf(tokenType)).toBe(kind);
  });

  it('cuts a line into spans at the token offsets and keeps the text whole', () => {
    const spans = spansOf('int total = 0;', [
      { offset: 0, type: 'keyword.java' },
      { offset: 3, type: 'identifier.java' },
      { offset: 9, type: 'delimiter.java' },
      { offset: 12, type: 'number.java' },
      { offset: 13, type: 'delimiter.java' },
    ]);

    expect(spans.map(span => span.text).join('')).toBe('int total = 0;');
    expect(spans[0]).toEqual({ text: 'int', kind: 'keyword' });
    expect(spans[3]).toEqual({ text: '0', kind: 'number' });
  });

  it('keeps text before the first token and text without tokens as plain', () => {
    expect(spansOf('  x', [{ offset: 2, type: 'identifier' }])).toEqual([
      { text: '  ', kind: 'plain' },
      { text: 'x', kind: 'plain' },
    ]);
    expect(spansOf('abc', [])).toEqual([{ text: 'abc', kind: 'plain' }]);
    expect(spansOf('', [])).toEqual([]);
    expect(plainSpans('')).toEqual([]);
  });

  it('keeps the text of every row, hunk bands included, whatever the highlighter returns', async () => {
    const spans = await highlightRows(
      {
        path: 'Main.java',
        languageId: 'java',
        rows: [
          { kind: 'hunk', oldLine: null, newLine: null, text: '@@ -1 +1 @@' },
          { kind: 'add', oldLine: null, newLine: 1, text: 'class A {}' },
          { kind: 'context', oldLine: 2, newLine: 2, text: '' },
        ],
      },
      noTokens,
    );

    expect(spans).toHaveLength(3);
    expect(spans[0]).toEqual([{ text: '@@ -1 +1 @@', kind: 'plain' }]);
    expect(spans[1].map(span => span.text).join('')).toBe('class A {}');
    expect(spans[2]).toEqual([]);
  });

  it('colours JSON with the JavaScript grammar, which the bare tokenizer has loaded', async () => {
    const asked: string[] = [];
    const tokenizer = (): Promise<CodeTokenizer> =>
      Promise.resolve((_text: string, languageId: string) => {
        asked.push(languageId);
        return [[{ offset: 0, type: 'string.js' }]];
      });

    const spans = await highlightRows(
      {
        path: 'package.json',
        languageId: 'json',
        rows: [{ kind: 'context', oldLine: null, newLine: 1, text: '"name"' }],
      },
      tokenizer,
    );

    expect(asked.every(id => id === 'javascript')).toBe(true);
    expect(spans).toEqual([[{ text: '"name"', kind: 'string' }]]);
  });

  it('highlights plain text without loading Monaco', async () => {
    const spans = await highlightRows({
      path: 'notes.txt',
      languageId: 'plaintext',
      rows: [{ kind: 'context', oldLine: null, newLine: 1, text: 'hola' }],
    });

    expect(spans).toEqual([[{ text: 'hola', kind: 'plain' }]]);
  });
});
