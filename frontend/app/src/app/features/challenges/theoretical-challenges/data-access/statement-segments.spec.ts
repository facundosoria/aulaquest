import { describe, expect, it } from 'vitest';

import { parseStatementSegments } from './statement-segments';

describe('parseStatementSegments', () => {
  it('keeps the indentation of a code block line by line (O-3)', () => {
    const source = 'if (a) {\n    if (b) {\n\treturn c;\n    }\n}';
    expect(parseStatementSegments(`Qué hace?\n\n\`\`\`java\n${source}\n\`\`\``)).toEqual([
      { kind: 'text', value: 'Qué hace?' },
      { kind: 'code', lang: 'java', value: source },
    ]);
  });

  it('keeps quotes and backslashes in the code as they are written', () => {
    const source = 'System.out.println("hola \'mundo\'\\n");\nString s = "\\"x\\"";';
    const segments = parseStatementSegments(`Leé\n\`\`\`java\n${source}\n\`\`\``);
    expect(segments[1]).toEqual({ kind: 'code', lang: 'java', value: source });
  });

  it('keeps tabs inside the code and in the prose', () => {
    const segments = parseStatementSegments('\tTexto con tab\n```\n\tx\t=\t1;\n```');
    expect(segments).toEqual([
      { kind: 'text', value: '\tTexto con tab' },
      { kind: 'code', value: '\tx\t=\t1;' },
    ]);
  });

  it('reads two blocks in order, with the prose between them', () => {
    const statement = 'Primero\n```python\nprint(1)\n```\nDespués\n```\nls -la\n```\nFin';
    expect(parseStatementSegments(statement)).toEqual([
      { kind: 'text', value: 'Primero' },
      { kind: 'code', lang: 'python', value: 'print(1)' },
      { kind: 'text', value: 'Después' },
      { kind: 'code', value: 'ls -la' },
      { kind: 'text', value: 'Fin' },
    ]);
  });

  it('leaves a block that is never closed as prose', () => {
    const statement = 'Mirá esto\n```python\nprint(1)';
    expect(parseStatementSegments(statement)).toEqual([{ kind: 'text', value: statement }]);
  });

  it('returns the text alone when the statement has no block', () => {
    expect(parseStatementSegments('¿Qué es HTTP?\n\nEs un protocolo.')).toEqual([
      { kind: 'text', value: '¿Qué es HTTP?\n\nEs un protocolo.' },
    ]);
  });

  it('does not take backticks in the middle of a line as a block', () => {
    const statement = 'Usá ``` para marcar código.';
    expect(parseStatementSegments(statement)).toEqual([{ kind: 'text', value: statement }]);
  });

  it('reads a block with Windows line endings the same way', () => {
    expect(parseStatementSegments('Leé\r\n```js\r\nlet a = 1;\r\n```\r\n')).toEqual([
      { kind: 'text', value: 'Leé' },
      { kind: 'code', lang: 'js', value: 'let a = 1;' },
    ]);
  });

  it('gives an empty block as an empty code segment', () => {
    expect(parseStatementSegments('Vacío\n```\n```')).toEqual([
      { kind: 'text', value: 'Vacío' },
      { kind: 'code', value: '' },
    ]);
  });

  it('gives no segments for an empty statement', () => {
    expect(parseStatementSegments('')).toEqual([]);
    expect(parseStatementSegments('\n\n')).toEqual([]);
  });
});
