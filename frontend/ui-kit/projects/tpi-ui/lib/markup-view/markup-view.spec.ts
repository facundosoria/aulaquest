import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { renderMarkup } from './markup-pipeline';
import { GenericMarkupView } from './markup-view';
import type { GenericMarkupFormat } from './markup-view.models';

/** Tags the view itself may produce, besides the inside of `generic-code-block`. */
const VIEW_TAGS = new Set([
  'p', 'br', 'hr', 'h2', 'h3', 'h4', 'h5', 'h6', 'strong', 'em', 'del', 'code', 'kbd', 'sup',
  'sub', 'blockquote', 'ul', 'ol', 'li', 'a', 'div', 'table', 'caption', 'thead', 'tbody', 'tfoot',
  'tr', 'th', 'td', 'span', 'generic-code-block',
]); // prettier-ignore
const VIEW_ATTRIBUTES = new Set([
  'href', 'title', 'target', 'rel', 'start', 'class', 'tabindex', 'role', 'aria-label', 'colspan',
  'rowspan', 'scope',
]); // prettier-ignore
const SAFE_URL = /^(?:https?:|mailto:|[^:]*$)/i;

function setup(source: string, inputs: Record<string, unknown> = {}) {
  const fixture = TestBed.createComponent(GenericMarkupView);
  fixture.componentRef.setInput('source', source);
  for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
  fixture.detectChanges();
  const host: HTMLElement = fixture.nativeElement;
  return { fixture, host };
}

function render(source: string, format: GenericMarkupFormat): HTMLElement {
  return setup(source, { format }).host;
}

/** Everything that would let markup run code, load something or impersonate the page. */
function dangerIn(host: HTMLElement): string[] {
  const found: string[] = [];
  for (const element of Array.from(host.querySelectorAll('*'))) {
    const tag = element.tagName.toLowerCase();
    const insideCodeBlock =
      element.closest('generic-code-block') !== null && tag !== 'generic-code-block';
    if (!insideCodeBlock && !VIEW_TAGS.has(tag)) found.push(`<${tag}>`);
    for (const attribute of Array.from(element.attributes)) {
      const name = attribute.name.toLowerCase();
      if (name.startsWith('on')) found.push(name);
      const angular = name.startsWith('_ng') || name.startsWith('ng-');
      if (!insideCodeBlock && !angular && !VIEW_ATTRIBUTES.has(name)) found.push(name);
      // Browsers ignore spaces and control characters inside a protocol: compare without them.
      const compact = Array.from(attribute.value)
        .filter(char => char.charCodeAt(0) > 32)
        .join('');
      if (name === 'href' && !SAFE_URL.test(compact)) found.push(`href=${attribute.value}`);
    }
    if (tag === 'a' && element.getAttribute('target') === '_blank') {
      if (!/\bnoopener\b/.test(element.getAttribute('rel') ?? ''))
        found.push('target without noopener');
    }
  }
  return found;
}

/*
 * Known attacks: XSS (handlers, script URLs, mutation XSS), resources that leak who reads,
 * phishing overlays, DOM clobbering and tab-nabbing. Each one must leave nothing dangerous.
 */
const ATTACKS: [string, GenericMarkupFormat, string][] = [
  ['script in Markdown', 'markdown', 'Hola <script>alert(1)</script>'],
  ['img onerror in Markdown', 'markdown', '<img src=x onerror=alert(1)>'],
  ['javascript: link', 'markdown', '[x](javascript:alert(1))'],
  ['mixed-case protocol', 'markdown', '[x](JaVaScRiPt:alert(1))'],
  ['encoded tab in protocol', 'markdown', '[x](jav&#x09;ascript:alert(1))'],
  ['named entity colon', 'markdown', '[x](javascript&colon;alert(1))'],
  ['angle-bracket destination', 'markdown', '[x](<javascript:alert(1)>)'],
  ['data: link', 'markdown', '[x](data:text/html;base64,PHNjcmlwdD5hbGVydCgxKTwvc2NyaXB0Pg==)'],
  ['javascript: autolink', 'markdown', '<javascript:alert(1)>'],
  ['reference link', 'markdown', '[x][r]\n\n[r]: javascript:alert(1)'],
  ['image with javascript: source', 'markdown', '![x](javascript:alert(1))'],
  ['link title with quotes', 'markdown', '[x](https://a.example "t\\" onmouseover=alert(1) x=\\"")'],
  ['script', 'html', '<script>alert(1)</script><p>texto</p>'],
  ['img onerror', 'html', '<img src="x" onerror="alert(1)">'],
  ['img eval src', 'html', '<img src=x:alert(alt) onerror=eval(src) alt=0>'],
  ['svg onload', 'html', '<svg onload="alert(1)"><circle r="5"/></svg>'],
  ['svg script', 'html', '<svg><script>alert(1)</script></svg>'],
  ['svg xlink', 'html', '<svg><a xlink:href="javascript:alert(1)"><text>x</text></a></svg>'],
  ['body onload', 'html', '<body onload="alert(1)">x</body>'],
  ['noscript mXSS', 'html', '<noscript><p title="</noscript><img src=x onerror=alert(1)>"></p></noscript>'],
  ['math style mXSS', 'html', '<math><mtext><table><mglyph><style><img src=x onerror=alert(1)></style></mglyph></table></mtext></math>'],
  ['form math mXSS', 'html', '<form><math><mtext></form><form><mglyph><style></math><img src onerror=alert(1)>'],
  ['template mXSS', 'html', '<template><img src=x onerror=alert(1)></template>'],
  ['iframe javascript:', 'html', '<iframe src="javascript:alert(1)"></iframe>'],
  ['iframe srcdoc', 'html', '<iframe srcdoc="<script>alert(1)</script>"></iframe>'],
  ['object and embed', 'html', '<object data="javascript:alert(1)"></object><embed src="javascript:alert(1)">'],
  ['fake password form', 'html', '<form action="https://evil.example"><input name="password" type="password"><button formaction="javascript:alert(1)">Entrar</button></form>'],
  ['input image onerror', 'html', '<input type="image" src="x" onerror="alert(1)">'],
  ['details ontoggle', 'html', '<details open ontoggle="alert(1)"><summary>x</summary></details>'],
  ['autofocus onfocus', 'html', '<input autofocus onfocus="alert(1)">'],
  ['overlay with inline style', 'html', '<div style="position:fixed;inset:0;z-index:9999">Sesión vencida</div>'],
  ['style element', 'html', '<style>body{display:none}</style><p>hola</p>'],
  ['stylesheet link', 'html', '<link rel="stylesheet" href="https://evil.example/x.css">'],
  ['base href', 'html', '<base href="https://evil.example/"><a href="/login">login</a>'],
  ['meta refresh', 'html', '<meta http-equiv="refresh" content="0;url=javascript:alert(1)">'],
  ['DOM clobbering', 'html', '<a id="cfg" name="cfg" href="https://evil.example">x</a><form name="getElementById"></form>'],
  ['kit class injection', 'html', '<p class="tpi-modal-backdrop">x</p>'],
  ['entity-encoded protocol', 'html', '<a href="&#x6A;ava&#x73;cript&#x3A;alert(1)">x</a>'],
  ['whitespace in protocol', 'html', '<a href=" &#10;java&#13;script:alert(1)">x</a>'],
  ['null byte in protocol', 'html', '<a href="java\u0000script:alert(1)">x</a>'],
  ['vbscript', 'html', '<a href="vbscript:msgbox(1)">x</a>'],
  ['data: link in HTML', 'html', '<a href="data:text/html,<script>alert(1)</script>">x</a>'],
  ['target without noopener', 'html', '<a href="https://evil.example" target="_blank">x</a>'],
  ['protocol-relative link', 'html', '<a href="//evil.example/x" target="_self">x</a>'],
]; // prettier-ignore

describe('GenericMarkupView', () => {
  describe('against known attacks', () => {
    it.each(ATTACKS)('neutralizes %s (%s)', (_name, format, source) => {
      const host = render(source, format);
      expect(dangerIn(host)).toEqual([]);
      expect(host.querySelector('img, script, iframe, svg, form, input, style')).toBeNull();
    });

    it('shows raw HTML written in Markdown as the text the author typed', () => {
      const host = render('Hola <b onclick="x()">mundo</b>', 'markdown');
      expect(host.querySelector('b')).toBeNull();
      expect(host.textContent).toContain('<b onclick="x()">mundo</b>');
    });

    it('keeps the text of a link whose URL is dropped', () => {
      const host = render('[clic acá](javascript:alert(1))', 'markdown');
      expect(host.querySelector('a')).toBeNull();
      expect(host.textContent).toContain('clic acá');
    });

    it('turns an image into a link to it, so nothing loads on its own', () => {
      const host = render('![Diagrama](https://img.example/a.png)', 'markdown');
      const link = host.querySelector('a');
      expect(host.querySelector('img')).toBeNull();
      expect(link?.getAttribute('href')).toBe('https://img.example/a.png');
      expect(link?.textContent).toContain('Diagrama');
    });

    it('opens external links in a new tab without access to the page, and says so', () => {
      const host = setup('[Java](https://docs.oracle.com/java)', {
        newTabLabel: '(nueva pestaña)',
      }).host;
      const link = host.querySelector('a');
      expect(link?.getAttribute('target')).toBe('_blank');
      expect(link?.getAttribute('rel')).toBe('noopener noreferrer nofollow ugc');
      expect(link?.textContent).toBe('Java (nueva pestaña)');
    });

    it('leaves links inside the site in the same tab', () => {
      const link = render('[apunte](/apuntes/recursion)', 'markdown').querySelector('a');
      expect(link?.getAttribute('href')).toBe('/apuntes/recursion');
      expect(link?.hasAttribute('target')).toBe(false);
    });
  });

  describe('Markdown', () => {
    it('never renders an h1: a # starts at h2, or at the level the host asks for', () => {
      expect(render('# Título\n\n## Sub', 'markdown').querySelector('h2')?.textContent).toBe(
        'Título',
      );
      const host = setup('# Título\n\n###### Fondo', { topHeadingLevel: 3 }).host;
      expect(host.querySelector('h1')).toBeNull();
      expect(host.querySelector('h3')?.textContent).toBe('Título');
      expect(host.querySelector('h6')?.textContent).toBe('Fondo');
    });

    it('formats inline text without adding spaces', () => {
      const p = render('Una **función** _recursiva_ con `n`.', 'markdown').querySelector('p');
      expect(p?.textContent).toBe('Una función recursiva con n.');
      expect(p?.querySelector('strong')?.textContent).toBe('función');
      expect(p?.querySelector('em')?.textContent).toBe('recursiva');
      expect(p?.querySelector('code')?.textContent).toBe('n');
    });

    it('shows each fenced block with generic-code-block, also inside a list', () => {
      const host = render(
        '```java\nint x = 1;\n```\n\n- paso\n\n  ```py\n  y = 2\n  ```',
        'markdown',
      );
      const blocks = host.querySelectorAll('generic-code-block');
      expect(blocks.length).toBe(2);
      expect(blocks[0].querySelector('code')?.textContent).toBe('int x = 1;');
      expect(blocks[0].textContent).toContain('java');
      expect(blocks[1].closest('li')).not.toBeNull();
      expect(blocks[1].querySelector('code')?.textContent).toBe('y = 2');
    });

    it('shows tasks as read-only markers instead of checkboxes', () => {
      const host = render('- [x] hecho\n- [ ] pendiente', 'markdown');
      const items = Array.from(host.querySelectorAll('li')).map(li => li.textContent?.trim());
      expect(host.querySelector('input')).toBeNull();
      expect(items).toEqual(['☑ hecho', '☐ pendiente']);
    });

    it('renders tables in a focusable, named region, keeping column alignment', () => {
      const host = setup('| n | f(n) |\n|---|---:|\n| 3 | 6 |', { tableLabel: 'Valores' }).host;
      const region = host.querySelector('.tpi-markup-table');
      expect(region?.getAttribute('role')).toBe('region');
      expect(region?.getAttribute('tabindex')).toBe('0');
      expect(region?.getAttribute('aria-label')).toBe('Valores');
      expect(host.querySelectorAll('th').length).toBe(2);
      expect(host.querySelector('td + td')?.classList).toContain('tpi-markup-align-right');
    });

    it('keeps the start of an ordered list', () => {
      expect(
        render('3. tres\n4. cuatro', 'markdown').querySelector('ol')?.getAttribute('start'),
      ).toBe('3');
    });

    it('shows each newline as a break unless the host asks for soft breaks', () => {
      expect(render('uno\ndos', 'markdown').querySelector('p br')).not.toBeNull();
      const soft = setup('uno\ndos', { lineBreaks: 'soft' }).host.querySelector('p');
      expect(soft?.querySelector('br')).toBeNull();
      expect(soft?.textContent).toBe('uno\ndos');
    });

    it('renders strikethrough, quotes and rules', () => {
      const host = render('~~viejo~~\n\n> cita\n\n---', 'markdown');
      expect(host.querySelector('del')?.textContent).toBe('viejo');
      expect(host.querySelector('blockquote p')?.textContent).toBe('cita');
      expect(host.querySelector('hr')).not.toBeNull();
    });
  });

  describe('HTML', () => {
    it('keeps the allowed structure and shifts headings under the page title', () => {
      const host = render(
        '<h1>Consigna</h1><p>Usá <strong>búsqueda</strong>.</p><ul><li>a</li></ul>',
        'html',
      );
      expect(host.querySelector('h2')?.textContent).toBe('Consigna');
      expect(host.querySelector('p strong')?.textContent).toBe('búsqueda');
      expect(host.querySelector('ul li')?.textContent).toBe('a');
    });

    it('shows a pre block with generic-code-block and its language class', () => {
      const block = render(
        '<pre><code class="language-python">x = 1\n</code></pre>',
        'html',
      ).querySelector('generic-code-block');
      expect(block?.querySelector('code')?.textContent).toBe('x = 1');
      expect(block?.textContent).toContain('python');
    });

    it('renders long hand-written lists that leave out the optional end tags', () => {
      const items = Array.from({ length: 200 }, (_, i) => `<li>item ${i}`).join('');
      const host = render(`<ul>${items}</ul><p>uno<p>dos`, 'html');
      expect(host.querySelectorAll('li').length).toBe(200);
      expect(host.querySelectorAll('p').length).toBe(2);
    });

    it('unwraps unknown elements but keeps their text', () => {
      const host = render('<section><div><span>texto suelto</span></div></section>', 'html');
      expect(host.querySelector('section, span')).toBeNull();
      expect(host.textContent).toContain('texto suelto');
    });
  });

  describe('plain text and limits', () => {
    it('shows the text format as typed, without reading any markup', () => {
      const p = render('# no es título\n<b>tampoco</b>', 'text').querySelector('p');
      expect(p?.classList).toContain('tpi-markup-plain');
      expect(p?.textContent).toBe('# no es título\n<b>tampoco</b>');
      expect(p?.querySelector('b')).toBeNull();
    });

    it('shows nothing for an empty source', () => {
      expect(render('   ', 'markdown').textContent?.trim()).toBe('');
      expect(setup('', { source: null }).host.children.length).toBe(0);
    });

    /*
     * Sources built to hang the parser never reach it: they are shown as typed and the view says
     * why. Checked by the fallback reason, not by the clock, so a slow machine cannot flake them.
     */
    it.each<[string, GenericMarkupFormat, string, string]>([
      ['30,000 asterisks', 'markdown', '*'.repeat(30_000), 'too-costly'],
      ['crossed emphasis', 'markdown', '*a_'.repeat(15_000), 'too-costly'],
      ['repeated strikethrough', 'markdown', '~~a'.repeat(15_000), 'too-costly'],
      ['5,000 nested quotes', 'markdown', `${'>'.repeat(5_000)} x`, 'too-costly'],
      [
        'deep list',
        'markdown',
        Array.from({ length: 150 }, (_, i) => `${'  '.repeat(i)}- x`).join('\n'),
        'too-costly',
      ],
      ['unclosed links', 'markdown', '[a]('.repeat(10_000), 'too-costly'],
      [
        'fake fence whose info has a backtick',
        'markdown',
        '``` `\n' + '*a_'.repeat(15_000),
        'too-costly',
      ],
      [
        'fence inside a list item, closed by the list',
        'markdown',
        '- a\n  ```\n' + '*a_'.repeat(15_000),
        'too-costly',
      ],
      [
        'fake fence hiding nested quotes',
        'markdown',
        '``` `\n' + `${'>'.repeat(5_000)} x`,
        'too-costly',
      ],
      [
        'escaped backtick faking a code span',
        'markdown',
        '\\`' + '*a_'.repeat(5_000) + '`',
        'too-costly',
      ],
      ['80,000 characters', 'markdown', 'a '.repeat(40_000), 'too-long'],
      ['deep HTML nesting', 'html', '<div>'.repeat(5_000) + 'x', 'too-costly'],
    ])('shows %s as text and reports why', (_name, format, source, reason) => {
      const fixture = TestBed.createComponent(GenericMarkupView);
      const reasons: string[] = [];
      fixture.componentInstance.fallback.subscribe(value => reasons.push(value));
      fixture.componentRef.setInput('format', format);
      fixture.componentRef.setInput('source', source);
      fixture.detectChanges();
      const host: HTMLElement = fixture.nativeElement;
      expect(host.querySelector('.tpi-markup-plain')).not.toBeNull();
      expect(reasons).toEqual([reason]);
    });

    it.each<[string, GenericMarkupFormat, string]>([
      [
        'a code block full of operators',
        'markdown',
        '```c\n' + 'int *p = &x; *p = **q;\n'.repeat(400) + '```',
      ],
      [
        'many snake_case names',
        'markdown',
        'usar `x` y '.concat('mi_variable_larga '.repeat(1_500)),
      ],
      ['many list bullets', 'markdown', '* item\n'.repeat(1_500)],
      ['escaped asterisks', 'markdown', '\\*'.repeat(1_500)],
      ['tags inside an HTML comment', 'html', `<!--${'<div>'.repeat(200)}--><p>hola</p>`],
    ])('formats %s instead of falling back to text', (_name, format, source) => {
      // Checked on the pipeline: drawing thousands of nodes is slow in jsdom, not in a browser.
      const doc = renderMarkup(source, {
        format,
        topHeadingLevel: 2,
        lineBreaks: 'hard',
        baseUrl: 'https://kit.example/',
        footnotesLabel: 'Notas',
      });
      expect(doc.kind).toBe('nodes');
    });
  });

  describe('review fixes', () => {
    it('keeps the space between inline elements', () => {
      expect(render('<strong>a</strong> <em>b</em>', 'html').textContent).toBe('a b');
      expect(render('<div><b>x</b> <i>y</i></div>', 'html').textContent).toBe('x y');
    });

    it('drops footnote anchors and back-links instead of pointing at missing ids', () => {
      const host = setup('Texto[^1].\n\n[^1]: La nota.', { footnotesLabel: 'Referencias' }).host;
      expect(Array.from(host.querySelectorAll('a')).map(a => a.getAttribute('href'))).toEqual([]);
      expect(host.textContent).not.toContain('↩');
      expect(host.querySelector('h2')?.textContent).toBe('Referencias');
      expect(host.textContent).toContain('La nota.');
    });

    it('drops bare #fragment links', () => {
      const host = render('[arriba](#inicio)', 'markdown');
      expect(host.querySelector('a')).toBeNull();
      expect(host.textContent).toContain('arriba');
    });

    it('turns an image inside a link into its description, so links never nest', () => {
      const host = render('[![build](https://img.example/b.svg)](https://ci.example)', 'markdown');
      const links = host.querySelectorAll('a');
      expect(links.length).toBe(1);
      expect(links[0].getAttribute('href')).toBe('https://ci.example');
      expect(links[0].querySelector('a')).toBeNull();
      expect(links[0].textContent).toBe('build (abre en otra pestaña)');
    });

    it('drops an image without a source instead of linking to the page', () => {
      const host = render('<p>a<img src="" alt="foto">b</p><p><img></p>', 'html');
      expect(host.querySelector('a')).toBeNull();
      expect(host.textContent).toContain('afotob');
    });

    it('keeps table captions, footers, merged cells and header scope', () => {
      const host = render(
        '<table><caption>Resultados</caption><thead><tr><th scope="col" colspan="2">Notas</th></tr></thead>' +
          '<tbody><tr><td rowspan="2">Ana</td><td>9</td></tr></tbody><tfoot><tr><td colspan="2">Fin</td></tr></tfoot></table>',
        'html',
      );
      expect(host.querySelector('table > caption')?.textContent).toBe('Resultados');
      expect(host.querySelector('tfoot td')?.getAttribute('colspan')).toBe('2');
      expect(host.querySelector('th')?.getAttribute('scope')).toBe('col');
      expect(host.querySelector('tbody td')?.getAttribute('rowspan')).toBe('2');
      expect(dangerIn(host)).toEqual([]);
    });
  });
  describe('heading anchors', () => {
    const source = ['# Intro', '## Intro', '### Instalación rápida', '> # Dentro de una cita'].join(
      '\n\n',
    );

    it('adds no id and no link by default', () => {
      const { host } = setup(source);
      expect(host.querySelector('[id]')).toBeNull();
      expect(host.querySelector('.tpi-markup-anchor')).toBeNull();
    });

    it('gives each heading a unique, prefixed id and a labelled link to it', () => {
      const { host } = setup(source, { headingAnchors: true });
      const ids = Array.from(host.querySelectorAll('h2, h3, h4'), h => h.id);
      expect(ids).toEqual([
        'md-intro',
        'md-intro-2',
        'md-instalacion-rapida',
        'md-dentro-de-una-cita',
      ]);
      const link = host.querySelector('h2 .tpi-markup-anchor') as HTMLAnchorElement;
      expect(link.getAttribute('href')?.endsWith('#md-intro')).toBe(true);
      expect(link.getAttribute('aria-label')).toBe('Enlace a la sección: Intro');
    });

    it('lets the host word the link name', () => {
      const { host } = setup('# Hi', {
        headingAnchors: true,
        anchorLabel: (heading: string) => `Link to ${heading}`,
      });
      expect(host.querySelector('.tpi-markup-anchor')?.getAttribute('aria-label')).toBe(
        'Link to Hi',
      );
    });

    it('never lets an author id through, even with anchors on', () => {
      const { host } = setup('<h1 id="location">Title</h1><p id="x" onclick="a()">t</p>', {
        format: 'html',
        headingAnchors: true,
      });
      expect(host.querySelector('#location')).toBeNull();
      expect(host.querySelector('#x')).toBeNull();
      expect(host.querySelector('h2')?.id).toBe('md-title');
      expect(host.querySelector('[onclick]')).toBeNull();
    });

    it('keeps an anchor id inside the pipeline output only for headings', () => {
      const doc = renderMarkup('# A\n\ntext', {
        format: 'markdown',
        topHeadingLevel: 2,
        lineBreaks: 'hard',
        baseUrl: 'http://localhost/',
        footnotesLabel: 'Notas',
        headingAnchors: true,
      });
      expect(doc.kind === 'nodes' && doc.nodes.map(n => n.kind === 'element' && n.anchor)).toEqual([
        'md-a',
        undefined,
      ]);
    });
  });

  describe('code blocks', () => {
    it('shows the copy button of a code block by default and hides it on request', () => {
      const { fixture, host } = setup('```ts\nconst a = 1;\n```');
      expect(host.querySelector('generic-code-block button')).not.toBeNull();
      fixture.componentRef.setInput('codeCopyButton', false);
      fixture.detectChanges();
      expect(host.querySelector('generic-code-block button')).toBeNull();
    });
  });
});
