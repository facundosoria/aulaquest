import { describe, expect, it } from 'vitest';

import {
  joinStatement,
  splitStatement,
  splitStatementBlocks,
  statementSummary,
  statementText,
} from './statement-code';

describe('statement code block', () => {
  const withCode =
    '¿Qué imprime este programa?\n\n```java\nint x = 3;\nSystem.out.println(x * 2);\n```';

  it('splits the text from the code block that closes the statement', () => {
    expect(splitStatement(withCode)).toEqual({
      text: '¿Qué imprime este programa?',
      code: { language: 'java', source: 'int x = 3;\nSystem.out.println(x * 2);' },
    });
  });

  it('leaves a statement without code as plain text', () => {
    expect(splitStatement('¿Qué es HTTP?')).toEqual({ text: '¿Qué es HTTP?', code: null });
  });

  it('reads a block without a language', () => {
    expect(splitStatement('Mirá esto\n\n```\nls -la\n```').code).toEqual({
      language: '',
      source: 'ls -la',
    });
  });

  it('keeps the indentation of the code', () => {
    const source = 'if (a) {\n    return b;\n}';
    expect(splitStatement(joinStatement('Leé', { language: 'java', source })).code?.source).toBe(
      source,
    );
  });

  it('joins the text and the code as the statement that travels to the backend', () => {
    expect(
      joinStatement('¿Qué imprime este programa?', {
        language: 'java',
        source: 'int x = 3;\nSystem.out.println(x * 2);',
      }),
    ).toBe(withCode);
  });

  it('sends only the text when there is no code, or the code is blank', () => {
    expect(joinStatement('  ¿Qué es HTTP?  ', null)).toBe('¿Qué es HTTP?');
    expect(joinStatement('¿Qué es HTTP?', { language: 'java', source: '  \n ' })).toBe(
      '¿Qué es HTTP?',
    );
  });

  it('gives the text alone for one-line summaries', () => {
    expect(statementText(withCode)).toBe('¿Qué imprime este programa?');
    expect(statementText('¿Qué es HTTP?')).toBe('¿Qué es HTTP?');
  });

  it('does not take a code fence in the middle of the text as the code block', () => {
    const statement = 'Usá ``` para marcar código y explicá por qué.';
    expect(splitStatement(statement)).toEqual({ text: statement, code: null });
  });
});

describe('reading blocks', () => {
  const statement =
    'Leé el texto.\n\n```reading en\nFirst paragraph.\n\nSecond one.\n```\n\n¿De qué trata?';

  it('splits a text to read, with its language, between the texts around it', () => {
    expect(splitStatementBlocks(statement)).toEqual([
      { kind: 'text', text: 'Leé el texto.' },
      { kind: 'reading', text: 'First paragraph.\n\nSecond one.', lang: 'en' },
      { kind: 'text', text: '¿De qué trata?' },
    ]);
  });

  it('takes a reading fence without a language as a passage with no lang', () => {
    const [block] = splitStatementBlocks('```reading\nHola.\n```');

    expect(block).toEqual({ kind: 'reading', text: 'Hola.', lang: '' });
  });

  it('keeps a code fence as code even next to a passage', () => {
    const blocks = splitStatementBlocks('```reading es\nTexto\n```\n\n```java\nint x;\n```');

    expect(blocks.map(block => block.kind)).toEqual(['reading', 'code']);
  });

  it('leaves the passage out of the summary, which is only what the professor asks', () => {
    expect(statementSummary(statement)).toBe('Leé el texto.\n\n¿De qué trata?');
  });
});
