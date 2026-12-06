import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it } from 'vitest';

import { GenericCodeBlock } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { provideSwitchableI18n } from '../../../../core/i18n/i18n-testing';

import { CommunityMarkdownComponent } from './community-markdown.component';

function render(
  source: string | null | undefined,
  topHeadingLevel?: 2 | 3 | 4 | 5 | 6,
  format?: 'markdown' | 'html' | 'text',
): ComponentFixture<CommunityMarkdownComponent> {
  const fixture = TestBed.createComponent(CommunityMarkdownComponent);
  fixture.componentRef.setInput('source', source);
  if (topHeadingLevel) fixture.componentRef.setInput('topHeadingLevel', topHeadingLevel);
  if (format) fixture.componentRef.setInput('format', format);
  fixture.detectChanges();
  return fixture;
}

function codeBlocks(fixture: ComponentFixture<CommunityMarkdownComponent>): GenericCodeBlock[] {
  return fixture.debugElement
    .queryAll(By.directive(GenericCodeBlock))
    .map(debug => debug.componentInstance as GenericCodeBlock);
}

const hostOf = (fixture: ComponentFixture<CommunityMarkdownComponent>): HTMLElement =>
  fixture.nativeElement as HTMLElement;

describe('CommunityMarkdownComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CommunityMarkdownComponent],
      providers: [provideSwitchableI18n()],
    });
  });

  it('opens external links with protected navigation and an accessible warning', () => {
    const host = hostOf(render('[**guía**](https://other.example/guide "Documentación")'));
    const link = host.querySelector('a');

    expect(link?.getAttribute('href')).toBe('https://other.example/guide');
    expect(link?.getAttribute('target')).toBe('_blank');
    expect(link?.getAttribute('rel')).toContain('noopener');
    expect(link?.getAttribute('rel')).toContain('noreferrer');
    expect(link?.textContent).toBe('guía (se abre en una pestaña nueva)');
    expect(link?.getAttribute('title')).toBe('Documentación');
    expect(link?.querySelector('strong')?.textContent).toBe('guía');
  });

  it('keeps internal navigation in the current tab', () => {
    const host = hostOf(render('[foro](/community)'));

    expect(Array.from(host.querySelectorAll('a')).map(link => link.textContent)).toEqual(['foro']);
    expect(host.querySelector('[target], [rel]')).toBeNull();
  });

  it('shows a bare #fragment link as its text, since no id reaches the page', () => {
    const host = hostOf(render('[respuesta](#answer)'));

    expect(host.querySelector('a[href]')).toBeNull();
    expect(host.textContent).toContain('respuesta');
  });

  it('reacts to language changes without losing the source, headings or code block', async () => {
    const fixture = render('# Answer\n\n[guide](https://other.example)\n\n```java\nrun();\n```', 3);
    expect(hostOf(fixture).querySelector('a')?.textContent).toBe(
      'guide (se abre en una pestaña nueva)',
    );

    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    const host = hostOf(fixture);
    expect(host.querySelector('a')?.textContent).toBe('guide (opens in a new tab)');
    expect(host.querySelector('a')?.getAttribute('href')).toBe('https://other.example');
    expect(host.querySelector('h3')?.textContent).toBe('Answer');
    expect(codeBlocks(fixture)[0]?.code()).toBe('run();');
    expect(codeBlocks(fixture)[0]?.showCopyButton()).toBe(true);
  });

  it('preserves one named outer destination for a linked image after Angular sanitization', () => {
    const host = hostOf(
      render('[![CI](https://example.com/status.svg)](https://example.com/build)'),
    );

    expect(host.querySelectorAll('a')).toHaveLength(1);
    expect(host.querySelector('a')?.getAttribute('href')).toBe('https://example.com/build');
    expect(host.querySelector('a')?.textContent).toContain('CI');
    expect(host.querySelector('img')).toBeNull();
  });

  it('renders the Markdown as HTML, with a # under the page title as h2', () => {
    const host = hostOf(render('# Hola\n\nUn **texto** con [enlace](https://example.com).'));

    expect(host.querySelector('h1')).toBeNull();
    expect(host.querySelector('h2')?.textContent).toBe('Hola');
    expect(host.querySelector('strong')?.textContent).toBe('texto');
    expect(host.querySelector('a')?.getAttribute('href')).toBe('https://example.com');
  });

  it('starts the headings at the level it is given', () => {
    const host = hostOf(render('# Respuesta', 3));

    expect(host.querySelector('h3')?.textContent).toBe('Respuesta');
  });

  it('keeps a typed line break as a post, and flows it as a document', () => {
    const post = hostOf(render('uno\ndos'));
    expect(post.querySelectorAll('br')).toHaveLength(1);
    expect(post.querySelector('.is-document')).toBeNull();

    const fixture = TestBed.createComponent(CommunityMarkdownComponent);
    fixture.componentRef.setInput('source', 'uno\ndos\n\n# Título');
    fixture.componentRef.setInput('asDocument', true);
    fixture.detectChanges();
    const document = hostOf(fixture);
    expect(document.querySelectorAll('br')).toHaveLength(0);
    expect(document.querySelector('.markdown-html')?.classList.contains('is-document')).toBe(true);
    expect(document.querySelector('h2')?.textContent).toBe('Título');
  });

  it('shows a fenced block with the kit code block and its copy button, not as HTML', () => {
    const fixture = render('Mirá:\n\n```java\nint x = 1;\n```');
    const host = hostOf(fixture);
    const [block] = codeBlocks(fixture);

    expect(codeBlocks(fixture)).toHaveLength(1);
    expect(block?.code()).toBe('int x = 1;');
    expect(block?.language()).toBe('java');
    expect(block?.showCopyButton()).toBe(true);
    expect(
      Array.from(host.querySelectorAll('pre')).every(pre => pre.closest('generic-code-block')),
    ).toBe(true);
    expect(host.textContent).not.toContain('```');
  });

  it('keeps the indentation of a Java block', () => {
    const java = [
      'public class Main {',
      '    public static void main(String[] args) {',
      '        System.out.println("Hola");',
      '    }',
      '}',
    ].join('\n');
    const [block] = codeBlocks(render('```java\n' + java + '\n```'));

    expect(block?.code()).toBe(java);
  });

  it('shows <script>alert(1)</script> as text', () => {
    const host = hostOf(render('<script>alert(1)</script>'));

    expect(host.querySelector('script')).toBeNull();
    expect(host.querySelector('.markdown-html')?.textContent?.trim()).toBe(
      '<script>alert(1)</script>',
    );
  });

  it('shows pasted raw HTML as the literal text the author typed', () => {
    const host = hostOf(render('<div class="x">hi</div>'));

    expect(host.querySelector('.x')).toBeNull();
    expect(host.querySelector('.markdown-html div')).toBeNull();
    expect(host.querySelector('.markdown-html')?.textContent?.trim()).toBe(
      '<div class="x">hi</div>',
    );
  });

  it('shows a fenced html block with the kit code block, keeping its tags', () => {
    const html = '<div class="x">hi</div>';
    const fixture = render('```html\n' + html + '\n```');
    const [block] = codeBlocks(fixture);

    expect(codeBlocks(fixture)).toHaveLength(1);
    expect(block?.code()).toBe(html);
    expect(block?.language()).toBe('html');
    expect(hostOf(fixture).querySelector('.x')).toBeNull();
  });

  it('renders a GFM table as a table in a named region', () => {
    const host = hostOf(render('| n | f(n) |\n|---|---:|\n| 3 | 6 |'));
    const region = host.querySelector('.tpi-markup-table');

    expect(host.querySelectorAll('table')).toHaveLength(1);
    expect(Array.from(host.querySelectorAll('th')).map(cell => cell.textContent)).toEqual([
      'n',
      'f(n)',
    ]);
    expect(Array.from(host.querySelectorAll('td')).map(cell => cell.textContent)).toEqual([
      '3',
      '6',
    ]);
    expect(region?.getAttribute('role')).toBe('region');
    expect(region?.getAttribute('aria-label')).toBe('Tabla');
  });

  it('neutralizes event handlers and javascript: links', () => {
    const host = hostOf(
      render(
        '<img src=x onerror=alert(1)>\n\n[x](javascript:alert(1))\n\n<p onclick="alert(1)">p</p>',
      ),
    );
    const handlers = Array.from(host.querySelectorAll('*')).flatMap(element =>
      element.getAttributeNames().filter(name => name.startsWith('on')),
    );

    expect(host.querySelector('img')).toBeNull();
    expect(handlers).toEqual([]);
    expect(host.querySelector('a')).toBeNull();
    expect(host.textContent).toContain('x');
  });

  it('shows a body too deep to render as the text the author typed, line breaks included', () => {
    const source = '>'.repeat(5000) + ' hondo\n<b>segunda</b>';
    const host = hostOf(render(source));
    const plain = host.querySelector('.tpi-markup-plain');

    expect(host.querySelector('blockquote, b')).toBeNull();
    expect(plain?.textContent).toBe(source);
  });

  it.each([null, undefined, '', '   '])('shows nothing for %j', source => {
    expect(hostOf(render(source)).textContent?.trim()).toBe('');
  });

  describe('format html', () => {
    it('renders a <table> as a table in a named region', () => {
      const host = hostOf(
        render(
          '<table><thead><tr><th>n</th></tr></thead><tbody><tr><td>3</td></tr></tbody></table>',
          2,
          'html',
        ),
      );

      expect(host.querySelectorAll('table')).toHaveLength(1);
      expect(host.querySelector('th')?.textContent).toBe('n');
      expect(host.querySelector('td')?.textContent).toBe('3');
      expect(host.querySelector('.tpi-markup-table')?.getAttribute('role')).toBe('region');
    });

    it('drops <script> and style, and turns an image into nothing it can load', () => {
      const host = hostOf(
        render(
          '<p style="color:red" onclick="alert(1)">hi</p><script>alert(1)</script><style>p{display:none}</style><img src="https://example.com/a.png" onerror="alert(1)">',
          2,
          'html',
        ),
      );
      const attributes = Array.from(host.querySelectorAll('*')).flatMap(element =>
        element.getAttributeNames().filter(name => name === 'style' || name.startsWith('on')),
      );

      expect(host.querySelector('script, style, img')).toBeNull();
      expect(attributes).toEqual([]);
      expect(host.querySelector('p')?.textContent).toBe('hi');
      expect(host.textContent).not.toContain('alert(1)');
    });

    it('does not read the source as Markdown', () => {
      const host = hostOf(render('<p>un **texto**</p>', 2, 'html'));

      expect(host.querySelector('strong')).toBeNull();
      expect(host.querySelector('p')?.textContent).toBe('un **texto**');
    });
  });

  describe('format text', () => {
    it('shows the source as typed, so a * or # keeps its look', () => {
      const host = hostOf(render('# no título\n*no cursiva* <b>x</b>', 2, 'text'));

      expect(host.querySelector('h2, em, b')).toBeNull();
      expect(host.querySelector('.tpi-markup-plain')?.textContent).toBe(
        '# no título\n*no cursiva* <b>x</b>',
      );
    });
  });

  it('follows the source when it changes, as the editor preview does', () => {
    const fixture = render('```\nuno\n```');
    fixture.componentRef.setInput('source', 'solo texto');
    fixture.detectChanges();

    expect(codeBlocks(fixture)).toHaveLength(0);
    expect(hostOf(fixture).textContent?.trim()).toBe('solo texto');
  });
});
