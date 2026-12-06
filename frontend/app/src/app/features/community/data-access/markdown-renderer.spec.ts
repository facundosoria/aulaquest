import { describe, expect, it } from 'vitest';

import { MarkdownRenderOptions, MarkdownSegment, renderMarkdown } from './markdown-renderer';

/** Parses HTML into an inert document: nothing in it runs or loads while the test reads it. */
function parse(html: string): Document {
  return new DOMParser().parseFromString(html, 'text/html');
}

/** Renders a source that must give one HTML segment, and returns it parsed. */
function renderHtml(source: string, options?: MarkdownRenderOptions): Document {
  const segments = renderMarkdown(source, options);
  expect(segments.map(segment => segment.kind)).toEqual(['html']);
  return parse(htmlOf(segments[0]));
}

function htmlOf(segment: MarkdownSegment | undefined): string {
  return segment?.kind === 'html' ? segment.html : '';
}

/** Elements and attributes that would run code or embed another page. */
function activeContent(doc: Document): string[] {
  const found: string[] = [];
  for (const element of Array.from(doc.body.querySelectorAll('*'))) {
    const tag = element.tagName.toLowerCase();
    if (['script', 'iframe', 'object', 'embed', 'style', 'form', 'input'].includes(tag)) {
      found.push(`<${tag}>`);
    }
    for (const attribute of Array.from(element.attributes)) {
      const value = attribute.value.replace(/\s/g, '').toLowerCase();
      if (attribute.name.startsWith('on')) found.push(`${tag}[${attribute.name}]`);
      if (value.startsWith('javascript:') || value.startsWith('data:text')) {
        found.push(`${tag}[${attribute.name}=${attribute.value}]`);
      }
    }
  }
  return found;
}

describe('renderMarkdown', () => {
  it.each([null, undefined, '', '  \n\t '])('renders nothing for %j', source => {
    expect(renderMarkdown(source)).toEqual([]);
  });

  it('renders headings, lists, emphasis, links and inline code', () => {
    const doc = renderHtml(
      [
        '# Título',
        '',
        'Texto con **negrita**, *cursiva*, ~~tachado~~ y `int x = 1;`.',
        '',
        '- uno',
        '- dos',
        '',
        '1. primero',
        '',
        '> una cita',
        '',
        'Ver [la guía](https://example.com/guia "Guía").',
      ].join('\n'),
    );

    expect(doc.querySelector('h2')?.textContent).toBe('Título');
    expect(doc.querySelector('strong')?.textContent).toBe('negrita');
    expect(doc.querySelector('em')?.textContent).toBe('cursiva');
    expect(doc.querySelector('del')?.textContent).toBe('tachado');
    expect(doc.querySelector('p code')?.textContent).toBe('int x = 1;');
    expect(Array.from(doc.querySelectorAll('ul > li')).map(li => li.textContent)).toEqual([
      'uno',
      'dos',
    ]);
    expect(doc.querySelector('ol > li')?.textContent).toBe('primero');
    expect(doc.querySelector('blockquote')?.textContent?.trim()).toBe('una cita');
    const link = doc.querySelector('a');
    expect(link?.getAttribute('href')).toBe('https://example.com/guia');
    expect(link?.getAttribute('title')).toBe('Guía');
    expect(link?.textContent).toBe('la guía');
  });

  it('keeps a typed line break', () => {
    const doc = renderHtml('primera línea\nsegunda línea');

    expect(doc.querySelectorAll('p br')).toHaveLength(1);
  });

  it('uses soft line breaks when a Markdown document asks for them', () => {
    const doc = renderHtml('primera línea\nsegunda línea', { hardLineBreaks: false });

    expect(doc.querySelectorAll('p br')).toHaveLength(0);
    expect(doc.querySelector('p')?.textContent).toBe('primera línea\nsegunda línea');
  });

  it('flows a hand-wrapped document: paragraphs and list items read as one line each', () => {
    const doc = renderHtml(
      [
        'Proyecto de ejemplo en Java 21 para probar el',
        'circuito completo.',
        '',
        'Otro párrafo.',
        '',
        '- un ítem',
        '  que sigue',
        '- otro',
      ].join('\n'),
      { hardLineBreaks: false },
    );

    expect(doc.querySelectorAll('br')).toHaveLength(0);
    expect(Array.from(doc.querySelectorAll('p')).map(p => p.textContent)).toEqual([
      'Proyecto de ejemplo en Java 21 para probar el\ncircuito completo.',
      'Otro párrafo.',
    ]);
    expect(doc.querySelector('li')?.textContent).toBe('un ítem\nque sigue');
  });

  it('shows a task list as a read-only visual checkbox, not as a native control', () => {
    const doc = renderHtml('- [x] hecho\n- [ ] pendiente');

    expect(doc.querySelector('input')).toBeNull();
    expect(Array.from(doc.querySelectorAll('li')).map(li => li.textContent)).toEqual([
      '☑hecho',
      '☐pendiente',
    ]);
  });

  describe('headings', () => {
    it('never renders an h1: a Markdown # starts at h2 by default', () => {
      const doc = renderHtml('# Uno\n\n## Dos\n\nTítulo\n===');

      expect(doc.querySelector('h1')).toBeNull();
      expect(Array.from(doc.querySelectorAll('h2, h3')).map(h => h.tagName)).toEqual([
        'H2',
        'H3',
        'H2',
      ]);
    });

    it('starts at the level the page asks for and stops at h6', () => {
      const doc = renderHtml('# Uno\n\n## Dos\n\n##### Cinco', { topHeadingLevel: 4 });

      expect(Array.from(doc.querySelectorAll('h4, h5, h6')).map(h => h.tagName)).toEqual([
        'H4',
        'H5',
        'H6',
      ]);
    });
  });

  describe('code blocks', () => {
    it('turns a fenced block into a code segment between the HTML around it', () => {
      const segments = renderMarkdown('Antes\n\n```java\nint x = 1;\n```\n\nDespués');

      expect(segments.map(segment => segment.kind)).toEqual(['html', 'code', 'html']);
      expect(segments[1]).toEqual({ kind: 'code', code: 'int x = 1;', language: 'java' });
      expect(parse(htmlOf(segments[0])).body.textContent).toBe('Antes');
      expect(parse(htmlOf(segments[2])).body.textContent).toBe('Después');
    });

    it('keeps the indentation of a Java block exactly', () => {
      const java = [
        'public class Main {',
        '    public static void main(String[] args) {',
        '        for (int i = 0; i < 3; i++) {',
        '            System.out.println("i = " + i);',
        '        }',
        '    }',
        '}',
      ].join('\n');

      expect(renderMarkdown('```java\n' + java + '\n```')).toEqual([
        { kind: 'code', code: java, language: 'java' },
      ]);
    });

    it('keeps leading tabs verbatim in a code block', () => {
      const [segment] = renderMarkdown(
        '```java\nclass A {\n\tvoid m() {\n\t\treturn;\n\t}\n}\n```',
      );

      expect(segment).toEqual({
        kind: 'code',
        code: 'class A {\n\tvoid m() {\n\t\treturn;\n\t}\n}',
        language: 'java',
      });
    });

    it('takes the first word of the info string as the language, or none', () => {
      expect(renderMarkdown('```python title="a.py"\nx = 1\n```')).toEqual([
        { kind: 'code', code: 'x = 1', language: 'python' },
      ]);
      expect(renderMarkdown('```\nx = 1\n```')).toEqual([
        { kind: 'code', code: 'x = 1', language: '' },
      ]);
    });

    it('treats an indented block as a code block without language', () => {
      expect(renderMarkdown('Texto\n\n    int x = 1;\n      y();')).toEqual([
        { kind: 'html', html: '<p>Texto</p>' },
        { kind: 'code', code: 'int x = 1;\n  y();', language: '' },
      ]);
    });

    it('leaves a block inside a list in the HTML, indentation included', () => {
      const doc = renderHtml('- paso:\n\n  ```java\n  if (ok) {\n      run();\n  }\n  ```');

      expect(doc.querySelector('li pre code')?.textContent).toBe('if (ok) {\n    run();\n}\n');
    });

    it('shows HTML inside a code block as code', () => {
      expect(renderMarkdown('```html\n<script>alert(1)</script>\n```')).toEqual([
        { kind: 'code', code: '<script>alert(1)</script>', language: 'html' },
      ]);
    });
  });

  describe('untrusted content', () => {
    it('shows <script>alert(1)</script> as text', () => {
      const doc = renderHtml('<script>alert(1)</script>');

      expect(doc.querySelector('script')).toBeNull();
      expect(doc.body.textContent).toBe('<script>alert(1)</script>');
    });

    it.each([
      ['an image with onerror', '<img src=x onerror=alert(1)>'],
      ['a link to javascript:', '<a href="javascript:alert(1)">y</a>'],
      ['an iframe', '<iframe src="https://example.com"></iframe>'],
      ['an allowed tag with onclick', '<p onclick="alert(1)">hola</p>'],
      ['a link with onmouseover', '<a href="https://example.com" onmouseover="alert(1)">x</a>'],
      ['a style block', '<style>body { display: none; }</style>'],
    ])('shows raw HTML as text: %s', (_name, source) => {
      const doc = renderHtml(source);

      expect(activeContent(doc)).toEqual([]);
      expect(doc.body.textContent).toBe(source);
    });

    it('does not let an unclosed tag after an inline <kbd> through', () => {
      const doc = renderHtml('texto <kbd><img src=x onerror=alert(1)// fin');

      expect(activeContent(doc)).toEqual([]);
      expect(doc.querySelector('img')).toBeNull();
      expect(doc.body.textContent).toBe('texto <kbd><img src=x onerror=alert(1)// fin');
    });

    it.each([
      '[x](javascript:alert(1))',
      '[x](JaVaScRiPt:alert(1))',
      '[x](javascript&colon;alert(1))',
      '[x](data:text/html;base64,PHNjcmlwdD5hbGVydCgxKTwvc2NyaXB0Pg==)',
      '[x][ref]\n\n[ref]: javascript:alert(1)',
    ])('keeps the text of %j but drops its URL', source => {
      const doc = renderHtml(source);

      expect(activeContent(doc)).toEqual([]);
      expect(doc.querySelector('a')?.hasAttribute('href')).toBe(false);
      expect(doc.body.textContent).toBe('x');
    });

    it('drops the URL of an image that points to javascript:', () => {
      const doc = renderHtml('![logo](javascript:alert(1))');

      expect(activeContent(doc)).toEqual([]);
      expect(doc.querySelector('img')).toBeNull();
      expect(doc.querySelector('a')?.hasAttribute('href')).toBe(false);
      expect(doc.body.textContent).toBe('logo');
    });

    it('keeps safe links', () => {
      const doc = renderHtml(
        '<https://example.com> [mail](mailto:a@example.com) [rel](/comunidad)',
      );

      expect(Array.from(doc.querySelectorAll('a')).map(a => a.getAttribute('href'))).toEqual([
        'https://example.com',
        'mailto:a@example.com',
        '/comunidad',
      ]);
    });
  });

  describe('external link policy', () => {
    const options = {
      topHeadingLevel: 2 as const,
      links: { baseUrl: 'https://app.example/community', newTabLabel: '(opens in a new tab)' },
    };

    it.each([
      ['https://other.example/guide', true],
      ['http://other.example/guide', true],
      ['//other.example/guide', true],
      ['http://app.example/guide', true],
      ['/community', false],
      ['answers/42', false],
      ['#answer', false],
      ['https://app.example/guide', false],
      ['//app.example/guide', false],
      ['mailto:a@example.com', false],
      ['tel:+5412345678', false],
    ])('applies the expected browsing policy to %s', (href, external) => {
      const doc = renderHtml(`[**guide**](${href} "Documentation")`, options);
      const link = doc.querySelector('a');

      expect(link?.getAttribute('href')).toBe(href);
      expect(link?.getAttribute('target')).toBe(external ? '_blank' : null);
      expect(link?.getAttribute('rel')).toBe(external ? 'noopener noreferrer' : null);
      expect(link?.textContent).toBe(external ? 'guide (opens in a new tab)' : 'guide');
      expect(link?.getAttribute('title')).toBe('Documentation');
      expect(link?.querySelector('strong')?.textContent).toBe('guide');
    });

    describe('relative links of a text that is not about the app', () => {
      const relative = {
        topHeadingLevel: 2 as const,
        links: {
          baseUrl: 'https://app.example/community',
          newTabLabel: '(opens in a new tab)',
          relativeBase: 'https://github.com/utn/tp/blob/0123456/docs/README.md',
        },
      };

      it.each([
        ['guide.md', 'https://github.com/utn/tp/blob/0123456/docs/guide.md'],
        ['../src/Main.java', 'https://github.com/utn/tp/blob/0123456/src/Main.java'],
        ['#setup', 'https://github.com/utn/tp/blob/0123456/docs/README.md#setup'],
        ['/utn/tp/issues', 'https://github.com/utn/tp/issues'],
      ])('resolves %s against the base and opens it in a new tab', (href, resolved) => {
        const link = renderHtml(`[guide](${href})`, relative).querySelector('a');

        expect(link?.getAttribute('href')).toBe(resolved);
        expect(link?.getAttribute('target')).toBe('_blank');
        expect(link?.getAttribute('rel')).toBe('noopener noreferrer');
      });

      it('leaves absolute links and non-web links as they are', () => {
        const doc = renderHtml(
          '[a](https://other.example/x) [b](mailto:a@example.com) [c](https://app.example/x)',
          relative,
        );
        const hrefs = Array.from(doc.querySelectorAll('a')).map(a => a.getAttribute('href'));

        expect(hrefs).toEqual([
          'https://other.example/x',
          'mailto:a@example.com',
          'https://app.example/x',
        ]);
      });
    });

    it('wraps the new-tab notice in a visually hidden span so only the link shows', () => {
      const doc = renderHtml('[guide](https://other.example)', options);
      const notice = doc.querySelector('a > span.tpi-sr-only');

      expect(notice?.textContent).toBe(' (opens in a new tab)');
      expect(doc.querySelector('a')?.textContent).toBe('guide (opens in a new tab)');
    });

    it('does not let authors inject the hidden-text span or its class', () => {
      const doc = renderHtml(
        '[guide](/community) <span class="tpi-sr-only">hidden</span> <b class="tpi-sr-only">x</b>',
        options,
      );

      expect(doc.querySelector('span')).toBeNull();
      expect(doc.querySelector('[class]')).toBeNull();
    });

    it('does not open a new context for a malformed host after Markdown URL encoding', () => {
      const doc = renderHtml('[guide](https://[invalid)', options);
      const link = doc.querySelector('a');

      expect(link?.getAttribute('href')).toBe('https://%5Binvalid');
      expect(link?.getAttribute('target')).toBeNull();
      expect(link?.getAttribute('rel')).toBeNull();
      expect(link?.textContent).toBe('guide');
    });

    it.each([
      '[x](javascript:alert(1))',
      '[x](javascript&colon;alert(1))',
      '[x](data:text/html;base64,PHNjcmlwdD4=)',
      '[![x](https://other.example/status.svg)](javascript:alert(1))',
    ])('never enables a new context for unsafe destinations: %s', source => {
      const doc = renderHtml(source, options);
      const link = doc.querySelector('a');

      expect(doc.querySelectorAll('a')).toHaveLength(1);
      expect(link?.hasAttribute('href')).toBe(false);
      expect(link?.hasAttribute('target')).toBe(false);
      expect(link?.hasAttribute('rel')).toBe(false);
      expect(link?.textContent).toBe('x');
      expect(activeContent(doc)).toEqual([]);
    });

    it.each([
      '[![CI](https://other.example/status.svg)](https://other.example/build)',
      '![CI](https://other.example/build)',
    ])('applies the external policy exactly once to image links', source => {
      const doc = renderHtml(source, options);
      const link = doc.querySelector('a');

      expect(doc.querySelectorAll('a')).toHaveLength(1);
      expect(link?.getAttribute('href')).toBe('https://other.example/build');
      expect(link?.getAttribute('target')).toBe('_blank');
      expect(link?.getAttribute('rel')).toBe('noopener noreferrer');
      expect(link?.textContent).toBe('CI (opens in a new tab)');
      expect(doc.querySelector('img')).toBeNull();
    });

    it('appends translated markup characters as text', () => {
      const translatedOptions = {
        ...options,
        links: { ...options.links, newTabLabel: '<img src=x onerror=alert(1)> & "new tab"' },
      };
      const doc = renderHtml('[&lt;guide&gt;](https://other.example)', translatedOptions);

      expect(doc.querySelector('a')?.textContent).toBe(
        '<guide> <img src=x onerror=alert(1)> & "new tab"',
      );
      expect(doc.querySelector('img')).toBeNull();
      expect(activeContent(doc)).toEqual([]);
    });

    it('keeps the costly-input fallback before external-link processing', () => {
      const source = '>'.repeat(5000) + ' [x](https://other.example)';
      const started = performance.now();

      expect(renderMarkdown(source, options)).toEqual([{ kind: 'text', text: source }]);
      expect(performance.now() - started).toBeLessThan(200);
    });
  });

  describe('images', () => {
    it.each([
      ['inline', '[![CI](https://example.com/status.svg)](https://example.com/build)', 'CI'],
      [
        'reference',
        '[![CI][badge]][build]\n\n[badge]: https://example.com/status.svg\n[build]: https://example.com/build',
        'CI',
      ],
      [
        'multiple formatted images',
        '[**![CI](https://example.com/status.svg)** and *![Docs](https://example.com/docs.svg)*](https://example.com/build)',
        'CI and Docs',
      ],
      [
        'empty alt',
        '[![](https://example.com/status.svg)](https://example.com/build)',
        'https://example.com/status.svg',
      ],
      [
        'escaped HTML and entities',
        '[![<img src=x onerror=alert(1)> &quot;CI&quot; &amp;](https://example.com/status.svg)](https://example.com/build)',
        '<img src=x onerror=alert(1)> "CI" &',
      ],
    ])('preserves the outer destination for %s linked images', (_name, source, label) => {
      const doc = renderHtml(source);

      expect(doc.querySelectorAll('a')).toHaveLength(1);
      expect(doc.querySelector('a')?.getAttribute('href')).toBe('https://example.com/build');
      expect(doc.querySelector('a')?.textContent).toBe(label);
      expect(doc.querySelector('img')).toBeNull();
      expect(activeContent(doc)).toEqual([]);
      if (_name === 'multiple formatted images') {
        expect(doc.querySelector('strong')?.textContent).toBe('CI');
        expect(doc.querySelector('em')?.textContent).toBe('Docs');
      }
    });

    it('keeps the label inert when a safe image has an unsafe outer destination', () => {
      const doc = renderHtml('[![CI](https://example.com/status.svg)](javascript&colon;alert(1))');

      expect(doc.querySelectorAll('a')).toHaveLength(1);
      expect(doc.querySelector('a')?.hasAttribute('href')).toBe(false);
      expect(doc.body.textContent).toBe('CI');
      expect(doc.querySelector('img')).toBeNull();
      expect(activeContent(doc)).toEqual([]);
    });

    it('turns an image into a link to it, so it never loads by itself', () => {
      const doc = renderHtml('![diagrama](https://example.com/a.png "Clases")');

      expect(doc.querySelector('img')).toBeNull();
      const link = doc.querySelector('a');
      expect(link?.getAttribute('href')).toBe('https://example.com/a.png');
      expect(link?.getAttribute('title')).toBe('Clases');
      expect(link?.textContent).toBe('diagrama');
    });

    it('labels the link with the URL when the image has no description', () => {
      const doc = renderHtml('![](https://example.com/a.png)');

      expect(doc.querySelector('a')?.textContent).toBe('https://example.com/a.png');
    });

    it('shows HTML in the description as text', () => {
      const doc = renderHtml('![<b>x</b>](https://example.com/a.png)');

      expect(doc.querySelector('b')).toBeNull();
      expect(doc.querySelector('a')?.textContent).toBe('<b>x</b>');
    });
  });

  describe('input that would hang or crash marked', () => {
    /** Renders and returns how long it took, so a slow parse fails the test instead of hiding. */
    function timed(source: string): { segments: MarkdownSegment[]; ms: number } {
      const started = performance.now();
      const segments = renderMarkdown(source);
      return { segments, ms: performance.now() - started };
    }

    it('shows thousands of nested quotes as plain text instead of overflowing the stack', () => {
      const source = '>'.repeat(5000) + ' hondo';

      expect(renderMarkdown(source)).toEqual([{ kind: 'text', text: source }]);
    });

    it('counts quotes and list markers opened on the same line as nesting', () => {
      const source = '> - '.repeat(2000) + 'x';

      expect(renderMarkdown(source)).toEqual([{ kind: 'text', text: source }]);
    });

    it('shows a list nested too deep as plain text', () => {
      const source = Array.from({ length: 500 }, (_, i) => ' '.repeat(i * 2) + '- x').join('\n');

      const { segments, ms } = timed(source);

      expect(segments).toEqual([{ kind: 'text', text: source }]);
      expect(ms).toBeLessThan(200);
    });

    it.each([
      ['asterisks', '*a **b '],
      ['underscores', '_a __b '],
    ])('shows a body full of unmatched %s as plain text, fast', (_name, unit) => {
      const source = unit.repeat(4285);

      const { segments, ms } = timed(source);

      expect(segments).toEqual([{ kind: 'text', text: source }]);
      expect(ms).toBeLessThan(200);
    });

    it('does not let a line that only looks like a fence hide the emphasis from the guard', () => {
      // A backtick fence cannot have a backtick in its info string, so marked reads this line as
      // text and parses everything after it.
      const source = '``` `\n' + '*a **b '.repeat(4285);

      const { segments, ms } = timed(source);

      expect(segments).toEqual([{ kind: 'text', text: source }]);
      expect(ms).toBeLessThan(200);
    });

    it('does not let a fence that a list closes hide the emphasis from the guard', () => {
      // The fence belongs to the list item; the unindented line ends the item and its code block.
      const source = '- a\n  ```\n' + '*a **b '.repeat(4285);

      const { segments, ms } = timed(source);

      expect(segments).toEqual([{ kind: 'text', text: source }]);
      expect(ms).toBeLessThan(200);
    });

    it('still renders a normal post with a few nested quotes', () => {
      const doc = renderHtml('>>> tres niveles');

      expect(doc.querySelectorAll('blockquote')).toHaveLength(3);
    });

    it('does not count the asterisks inside a code block', () => {
      const code = 'int **matrix = NULL; // ' + '*'.repeat(2000);

      expect(renderMarkdown('Mirá:\n\n```c\n' + code + '\n```')).toEqual([
        { kind: 'html', html: '<p>Mirá:</p>' },
        { kind: 'code', code, language: 'c' },
      ]);
    });
  });

  it('shows a GFM table as the text the author typed, not as a native table', () => {
    const doc = renderHtml('| A | B |\n|---|---|\n| 1 | 2 |');

    expect(doc.querySelector('table')).toBeNull();
    expect(doc.body.textContent).toContain('| A | B |');
    expect(doc.body.textContent).toContain('| 1 | 2 |');
  });
});
