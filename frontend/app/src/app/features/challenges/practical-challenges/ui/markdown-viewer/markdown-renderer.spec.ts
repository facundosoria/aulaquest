import { renderMarkdown } from './markdown-renderer';

describe('renderMarkdown', () => {
  it('renders basic markdown', () => {
    const { html, diagrams } = renderMarkdown('# Title\n\n**bold** text');

    expect(html).toContain('<h1>Title</h1>');
    expect(html).toContain('<strong>bold</strong>');
    expect(diagrams).toEqual([]);
  });

  it('preserves single line breaks of plain-text statements', () => {
    const { html } = renderMarkdown('first line\nsecond line');

    expect(html).toContain('first line<br>second line');
  });

  it('strips script tags, inline handlers and javascript links', () => {
    const { html } = renderMarkdown(
      [
        '<script>alert(1)</script>',
        '<img src="x" onerror="alert(1)">',
        '[click](javascript:alert(1))',
        '<a href="javascript:alert(2)">raw</a>',
      ].join('\n\n'),
    );

    expect(html).not.toContain('<script');
    expect(html).not.toContain('onerror');
    expect(html.toLowerCase()).not.toContain('javascript:');
  });

  it('keeps images', () => {
    const { html } = renderMarkdown('![layers](https://example.com/layers.png)');

    expect(html).toContain('<img');
    expect(html).toContain('src="https://example.com/layers.png"');
    expect(html).toContain('alt="layers"');
  });

  it('opens external links safely and does not leak the hook', () => {
    const { html } = renderMarkdown('[docs](https://example.com)');

    expect(html).toContain('target="_blank"');
    expect(html).toContain('rel="noopener noreferrer"');
  });

  it('replaces mermaid fences with placeholders, in document order', () => {
    const { html, diagrams } = renderMarkdown(
      [
        '```mermaid',
        'graph TD; A-->B',
        '```',
        '',
        'text',
        '',
        '```mermaid',
        'graph TD; C-->D',
        '```',
      ].join('\n'),
    );

    expect(html.match(/<figure class="md-diagram"><\/figure>/g)?.length).toBe(2);
    expect(html).not.toContain('A--&gt;B');
    expect(diagrams).toEqual(['graph TD; A-->B', 'graph TD; C-->D']);
  });

  it('keeps non-mermaid code fences as code', () => {
    const { html, diagrams } = renderMarkdown('```java\nclass A {}\n```');

    expect(html).toContain('<pre><code');
    expect(html).toContain('class A {}');
    expect(diagrams).toEqual([]);
  });

  it('returns an empty result for an empty statement', () => {
    expect(renderMarkdown('')).toEqual({ html: '', diagrams: [] });
  });
});
