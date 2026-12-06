import { describe, expect, it } from 'vitest';

import { codeLanguageId, highlightRows, CodeTokenizer, loadMonacoTokenizer } from './code-syntax';

describe('highlightRows with a grammar that loads in the background', () => {
  it('waits for typed tokens instead of keeping the first file plain', async () => {
    let calls = 0;
    const grammarLoadingTokenizer: CodeTokenizer = (text: string) => {
      calls += 1;
      return text
        .split('\n')
        .map(() =>
          calls <= 2 ? [{ offset: 0, type: '' }] : [{ offset: 0, type: 'keyword.java' }],
        );
    };

    const spans = await highlightRows(
      {
        path: 'Main.java',
        languageId: 'java',
        rows: [{ kind: 'context', oldLine: 1, newLine: 1, text: 'return total' }],
      },
      () => Promise.resolve(grammarLoadingTokenizer),
    );

    expect(spans[0]).toEqual([{ text: 'return total', kind: 'keyword' }]);
    expect(calls).toBeGreaterThan(2);
  });

  it('gives up after a bounded wait and still returns the text', async () => {
    const neverTyped: CodeTokenizer = text => text.split('\n').map(() => [{ offset: 0, type: '' }]);

    const spans = await highlightRows(
      {
        path: 'Main.java',
        languageId: 'java',
        rows: [{ kind: 'add', oldLine: null, newLine: 1, text: 'class A {}' }],
      },
      () => Promise.resolve(neverTyped),
    );

    expect(spans[0].map(span => span.text).join('')).toBe('class A {}');
  });

  it('tokenizes Java frontend TypeScript and SCSS instead of treating them as plain text', async () => {
    const originalMatchMedia = Object.getOwnPropertyDescriptor(window, 'matchMedia');
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      writable: true,
      value: () => ({
        matches: false,
        addEventListener: (): undefined => undefined,
        removeEventListener: (): undefined => undefined,
        addListener: (): undefined => undefined,
        removeListener: (): undefined => undefined,
      }),
    });

    try {
      // Load the grammar modules before polling so the lazy Monaco contribution resolves from
      // cache instead of racing the full-suite bundle load.
      const { default: monaco } =
        await import('../../../practical-challenges/ui/monaco/monaco-setup');
      await Promise.all(
        ['typescript', 'scss'].map(async languageId => {
          const language = monaco.languages.getLanguages().find(item => item.id === languageId) as
            { loader?: () => Promise<unknown> } | undefined;
          await language?.loader?.();
        }),
      );
      const tokenize = await loadMonacoTokenizer();
      const sources = [
        {
          path: 'frontend/src/main.ts',
          text: 'const total: number = 1;',
          expectedLanguage: 'typescript',
        },
        {
          path: 'frontend/src/styles.scss',
          text: '// primary colour',
          expectedLanguage: 'scss',
        },
      ] as const;

      for (const source of sources) {
        const languageId = codeLanguageId(source.path, 'JAVA');
        const spans = await highlightRows(
          {
            path: source.path,
            languageId,
            rows: [{ kind: 'context', oldLine: 1, newLine: 1, text: source.text }],
          },
          () => Promise.resolve(tokenize),
        );

        expect(languageId).toBe(source.expectedLanguage);
        expect(spans[0]?.some(span => span.kind !== 'plain')).toBe(true);
      }
    } finally {
      if (originalMatchMedia) {
        Object.defineProperty(window, 'matchMedia', originalMatchMedia);
      } else {
        Reflect.deleteProperty(window, 'matchMedia');
      }
    }
    // Monaco loads on demand and is slow to import while the whole suite runs in parallel.
  }, 60_000);
});
