import { describe, expect, it } from 'vitest';

import { CodeToken, CodeTokenKind, HighlightState, highlightLine } from './code-highlight';

describe('code highlight', () => {
  /** Texts of the pieces of one kind. */
  const textsOf = (tokens: readonly CodeToken[], kind: CodeTokenKind): string[] =>
    tokens.filter(token => token.kind === kind).map(token => token.text);

  it('colors the keywords, types and function names of Java and keeps the text exact', () => {
    const line = '    public static int suma(int a, int b) {';
    const tokens = highlightLine(line, 'java');

    expect(tokens.map(token => token.text).join('')).toBe(line);
    expect(textsOf(tokens, 'keyword')).toEqual(['public', 'static']);
    expect(textsOf(tokens, 'type')).toEqual(['int', 'int', 'int']);
    expect(textsOf(tokens, 'function')).toEqual(['suma']);
  });

  it('takes PascalCase names as types and names before a parenthesis as calls', () => {
    const java = highlightLine('String s = Integer.parseInt(MAX_VALUE);', 'java');
    expect(textsOf(java, 'type')).toEqual(['String', 'Integer']);
    expect(textsOf(java, 'function')).toEqual(['parseInt']);
    expect(textsOf(java, 'text').join('')).toContain('MAX_VALUE');

    const csharp = highlightLine('Console.WriteLine (total);', 'csharp');
    expect(textsOf(csharp, 'type')).toEqual(['Console']);
    expect(textsOf(csharp, 'function')).toEqual(['WriteLine']);

    const sql = highlightLine(
      'SELECT upper(nombre), count(*) FROM t WHERE id = CAST(x AS INT)',
      'sql',
    );
    expect(textsOf(sql, 'function')).toEqual(['upper', 'CAST']);
    expect(textsOf(sql, 'type')).toEqual(['INT']);
    expect(textsOf(sql, 'keyword')).toContain('count');
  });

  it('reads strings, numbers and line comments', () => {
    const tokens = highlightLine('x = "a\\"b" + 42; // fin', 'java');

    expect(tokens).toEqual([
      { text: 'x = ', kind: 'text' },
      { text: '"a\\"b"', kind: 'string' },
      { text: ' + ', kind: 'text' },
      { text: '42', kind: 'number' },
      { text: '; ', kind: 'text' },
      { text: '// fin', kind: 'comment' },
    ]);
  });

  it('does not take the digits of an identifier as a number', () => {
    expect(highlightLine('var2', 'javascript')).toEqual([{ text: 'var2', kind: 'text' }]);
  });

  it('carries a block comment over to the next lines', () => {
    const state: HighlightState = { inBlockComment: false };

    expect(highlightLine('int a; /* empieza', 'java', state).at(-1)).toEqual({
      text: '/* empieza',
      kind: 'comment',
    });
    expect(state.inBlockComment).toBe(true);
    expect(highlightLine(' * sigue', 'java', state)).toEqual([
      { text: ' * sigue', kind: 'comment' },
    ]);
    expect(highlightLine(' */ return;', 'java', state)).toEqual([
      { text: ' */', kind: 'comment' },
      { text: ' ', kind: 'text' },
      { text: 'return', kind: 'keyword' },
      { text: ';', kind: 'text' },
    ]);
    expect(state.inBlockComment).toBe(false);
  });

  it('reads SQL keywords in any case and its own line comments', () => {
    const tokens = highlightLine('select nombre FROM alumno -- todos', 'sql');

    expect(tokens.filter(token => token.kind === 'keyword').map(token => token.text)).toEqual([
      'select',
      'FROM',
    ]);
    expect(tokens.at(-1)).toEqual({ text: '-- todos', kind: 'comment' });
  });

  it('leaves an unknown language as plain text', () => {
    expect(highlightLine('public int x', 'plaintext')).toEqual([
      { text: 'public int x', kind: 'text' },
    ]);
    expect(highlightLine('', 'plaintext')).toEqual([]);
  });
});
