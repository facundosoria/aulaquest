import { describe, expect, it } from 'vitest';

import { convertDocsHtmlToMarkdown, type DocsConversionOptions } from './docs-html-to-markdown';

const BOLD = 'font-weight:700';
const NORMAL = 'font-weight:400';

/** Wraps body markup in the document skeleton Docs exports. */
function page(body: string): string {
  return `<html><head><style>p{margin:0}</style></head><body class="doc-content">${body}</body></html>`;
}

const span = (text: string, style = NORMAL): string => `<span style="${style}">${text}</span>`;
const bold = (text: string): string => span(text, BOLD);
const p = (inner: string): string => `<p>${inner}</p>`;
const img = (src: string, alt = ''): string => `<img alt="${alt}" src="${src}">`;
const li = (inner: string, margin = 18): string =>
  `<li style="margin-left:${margin}pt"><p>${inner}</p></li>`;

const IMAGES = new Set(['images/a.jpg', 'images/b.jpg', 'images/c.jpg']);
const OPTIONS: DocsConversionOptions = { availableImages: IMAGES };

function convert(body: string, options: DocsConversionOptions = OPTIONS): string {
  return convertDocsHtmlToMarkdown(page(body), options).markdown;
}

describe('convertDocsHtmlToMarkdown', () => {
  describe('C1 cover paragraphs', () => {
    it('keeps the paragraphs before the first h1, in order, the first one being the cover', () => {
      const markdown = convert(
        `${p(span('MANUAL DE AYUDA PARA ESTUDIANTES'))}${p(span('Intro'))}<h1>1. Área</h1>`,
      );
      expect(markdown).toBe('MANUAL DE AYUDA PARA ESTUDIANTES\n\nIntro\n\n# 1. Área\n');
    });
  });

  describe('C2 table of contents', () => {
    it('drops a paragraph that holds an internal link', () => {
      const markdown = convert(
        `${p('<a href="#h.abc">1. Área</a>')}${p('<a href="https://example.com">fuera</a>')}${p(span('Texto'))}`,
      );
      expect(markdown).toBe('fuera\n\nTexto\n');
    });
  });

  describe('C3 headings', () => {
    it('maps h1, h2 and h3 to #, ## and ###', () => {
      expect(convert('<h1>1. A</h1><h2>1.1 B</h2><h3>1. C</h3>')).toBe(
        '# 1. A\n\n## 1.1 B\n\n### 1. C\n',
      );
    });

    it('never puts bold marks in a heading', () => {
      expect(convert(`<h2>${bold('1.1 Título')}</h2>`)).toBe('## 1.1 Título\n');
    });

    it('skips empty headings', () => {
      expect(convert('<h2> </h2><h2>1.1 B</h2>')).toBe('## 1.1 B\n');
    });
  });

  describe('C4 bold', () => {
    it('marks a span whose style has font-weight:700', () => {
      expect(convert(p(`Hola ${bold('mundo')} y ${span('más')}`))).toBe('Hola **mundo** y más\n');
    });

    it('also accepts font-weight:bold', () => {
      expect(convert(p(span('negrita', 'font-weight:bold')))).toBe('**negrita**\n');
    });

    it('does not mark font-weight:400', () => {
      expect(convert(p(span('normal', 'color:#000;font-weight:400')))).toBe('normal\n');
    });

    it('joins contiguous bold runs', () => {
      expect(convert(p(`${bold('uno')}${bold(' dos')}${span(' fin')}`))).toBe('**uno dos** fin\n');
    });

    it('keeps the spaces outside the marks', () => {
      expect(convert(p(`${span('a')}${bold(' mid ')}${span('b')}`))).toBe('a **mid** b\n');
    });

    it('marks a bold span nested inside a normal one', () => {
      expect(convert(p(`<span style="${NORMAL}">x ${bold('y')}</span>`))).toBe('x **y**\n');
    });

    it('does not emit marks around blank bold text', () => {
      expect(convert(p(`a${bold(' ')}b`))).toBe('a b\n');
    });

    it('escapes the text inside the marks', () => {
      expect(convert(p(bold('a*b')))).toBe('**a\\*b**\n');
    });
  });

  describe('text', () => {
    it('escapes the Markdown characters', () => {
      expect(convert(p(span('\\ * _ [ ] < > `')))).toBe('\\\\ \\* \\_ \\[ \\] \\< \\> \\`\n');
    });

    it('collapses whitespace and resolves &nbsp;', () => {
      expect(convert(p(span('uno&nbsp;&nbsp;dos \n  tres')))).toBe('uno dos tres\n');
    });

    it('turns <br> into a space', () => {
      expect(convert(p(`${span('uno')}<br>${span('dos')}`))).toBe('uno dos\n');
    });

    it('skips empty paragraphs', () => {
      expect(convert(`${p('')}${p(span(' '))}${p(span('x'))}`)).toBe('x\n');
    });
  });

  describe('guard against accidental blocks', () => {
    it('escapes "1." at the start of a paragraph', () => {
      expect(convert(p(span('1. Algo')))).toBe('1\\. Algo\n');
    });

    it('escapes "1." at the start of a bullet', () => {
      expect(convert(`<ul>${li(span('1. Algo'))}</ul>`)).toBe('- 1\\. Algo\n');
    });

    it('escapes "1." at the start of a step', () => {
      expect(convert(`<ol start="1">${li(span('1. Algo'))}</ol>`)).toBe('1. 1\\. Algo\n');
    });

    it('escapes "2)" at the start of a text', () => {
      expect(convert(p(span('2) Algo')))).toBe('2\\) Algo\n');
    });

    it.each(['- guion', '+ más', '# numeral'])('escapes the leading mark of "%s"', text => {
      expect(convert(p(span(text)))).toBe(`\\${text}\n`);
    });

    it('does not escape a number that is not followed by a dot', () => {
      expect(convert(p(span('15 años')))).toBe('15 años\n');
    });

    it('leaves "1." alone inside a bold label (the text starts with the marks)', () => {
      expect(convert(`<ul>${li(`${bold('1. ¿De qué se trata?:')}${span(' Texto')}`)}</ul>`)).toBe(
        '- **1. ¿De qué se trata?:** Texto\n',
      );
    });
  });

  describe('C5 steps', () => {
    it('joins one-item lists into a single list numbered from 1', () => {
      const markdown = convert(
        `<h3>3. Procedimiento</h3><ol start="1">${li('uno')}</ol><ol start="2">${li('dos')}</ol><ol start="3">${li('tres')}</ol>`,
      );
      expect(markdown).toBe('### 3. Procedimiento\n\n1. uno\n2. dos\n3. tres\n');
    });

    it('starts again at 1 in each section', () => {
      const markdown = convert(
        `<h3>A</h3><ol start="1">${li('uno')}</ol><ol start="2">${li('dos')}</ol><h3>B</h3><ol start="7">${li('otro')}</ol>`,
      );
      expect(markdown).toBe('### A\n\n1. uno\n2. dos\n\n### B\n\n1. otro\n');
    });
  });

  describe('C6 image after a step', () => {
    it('indents the image three spaces under the step', () => {
      const markdown = convert(
        `<ol start="1">${li('Hacé clic')}</ol>${p(img('images/a.jpg', 'Botón | zona: 1 2 3 4'))}<ol start="2">${li('Seguí')}</ol>`,
      );
      expect(markdown).toBe('1. Hacé clic\n   ![Botón](img/001.webp "zona: 1 2 3 4")\n2. Seguí\n');
    });

    it('puts the image under the last bullet of a step', () => {
      const markdown = convert(
        `<ol start="1">${li('Paso')}</ol><ul>${li('viñeta', 36)}</ul>${p(img('images/a.jpg', 'x'))}`,
      );
      expect(markdown).toBe('1. Paso\n   - viñeta\n   ![x](img/001.webp)\n');
    });
  });

  describe('C7 image after a text paragraph', () => {
    it('goes on the next line of the same paragraph', () => {
      const markdown = convert(
        `${p(span('Abrí el menú.'))}${p(img('images/a.jpg', 'Menú | zona: 76.8 13.6 20.8 5.9'))}${p(span('Entrá.'))}${p(img('images/b.jpg', 'Pestañas'))}`,
      );
      expect(markdown).toBe(
        'Abrí el menú.\n![Menú](img/001.webp "zona: 76.8 13.6 20.8 5.9")\n\nEntrá.\n![Pestañas](img/002.webp)\n',
      );
    });
  });

  describe('C8 image on its own', () => {
    it('forms its own paragraph after a heading', () => {
      expect(convert(`<h3>Ubicación</h3>${p(img('images/a.jpg', 'Solo'))}`)).toBe(
        '### Ubicación\n\n![Solo](img/001.webp)\n',
      );
    });

    it('forms its own paragraph at the start of the document', () => {
      expect(convert(p(img('images/a.jpg', 'Solo')))).toBe('![Solo](img/001.webp)\n');
    });

    it('starts a new paragraph when the previous one already has an image', () => {
      const markdown = convert(
        `${p(span('Texto'))}${p(img('images/a.jpg', 'Una'))}${p(img('images/b.jpg', 'Dos'))}`,
      );
      expect(markdown).toBe('Texto\n![Una](img/001.webp)\n\n![Dos](img/002.webp)\n');
    });
  });

  describe('C9 nested lists', () => {
    it('reads the level from the position of margin-left among the margins of the document', () => {
      const markdown = convert(
        `<ul>${li('A', 18)}</ul><ul>${li('A1', 36)}</ul><ul>${li('A2', 36)}</ul><ul>${li('B', 18)}</ul>`,
      );
      expect(markdown).toBe('- A\n  - A1\n  - A2\n- B\n');
    });

    it('adds a level per distinct margin, whatever its value', () => {
      const markdown = convert(
        `<ul>${li('A', 20)}</ul><ul>${li('B', 40)}</ul><ul>${li('C', 60)}</ul>`,
      );
      expect(markdown).toBe('- A\n  - B\n    - C\n');
    });

    it('takes the margins from every list of the document, steps included', () => {
      const markdown = convert(`<ol start="1">${li('Paso', 18)}</ol><ul>${li('Sub', 36)}</ul>`);
      expect(markdown).toBe('1. Paso\n   - Sub\n');
    });

    it('treats a list item without margin as level 0', () => {
      expect(convert('<ul><li><p>sin margen</p></li></ul>')).toBe('- sin margen\n');
    });
  });

  describe('C10 bullets of a step', () => {
    it('indents them three spaces and one level less', () => {
      const markdown = convert(
        `<ol start="1">${li('Paso')}</ol><ul>${li('a', 36)}</ul><ul>${li('a1', 54)}</ul><ol start="2">${li('Otro')}</ol>`,
      );
      expect(markdown).toBe('1. Paso\n   - a\n     - a1\n2. Otro\n');
    });

    it('is a normal list again after a text paragraph', () => {
      const markdown = convert(
        `<ol start="1">${li('Paso')}</ol>${p(span('Texto'))}<ul>${li('viñeta')}</ul>`,
      );
      expect(markdown).toBe('1. Paso\n\nTexto\n\n- viñeta\n');
    });
  });

  describe('C11 images', () => {
    it('splits the alt at the pipe and moves the zones to the title', () => {
      const markdown = convert(
        p(img('images/a.jpg', 'Interruptores | zona: 76.3 50.6 12.5 6.2; 20.5 57.6 10.9 6.2')),
      );
      expect(markdown).toBe(
        '![Interruptores](img/001.webp "zona: 76.3 50.6 12.5 6.2; 20.5 57.6 10.9 6.2")\n',
      );
    });

    it('omits the title when the alt has no zone', () => {
      expect(convert(p(img('images/a.jpg', 'Sin zona')))).toBe('![Sin zona](img/001.webp)\n');
    });

    it('escapes the alt', () => {
      expect(convert(p(img('images/a.jpg', 'a [b] | zona: 1 2 3 4')))).toBe(
        '![a \\[b\\]](img/001.webp "zona: 1 2 3 4")\n',
      );
    });

    it('numbers the images by order of first appearance, with three digits', () => {
      const result = convertDocsHtmlToMarkdown(
        page(`${p(img('images/c.jpg', 'C'))}${p(img('images/a.jpg', 'A'))}`),
        OPTIONS,
      );
      expect(result.markdown).toBe('![C](img/001.webp)\n\n![A](img/002.webp)\n');
      expect(result.images).toEqual([
        { id: '001', source: 'images/c.jpg' },
        { id: '002', source: 'images/a.jpg' },
      ]);
    });

    it('gives the same id to the same source image used twice', () => {
      const result = convertDocsHtmlToMarkdown(
        page(
          `${p(img('images/a.jpg', 'A'))}${p(img('images/b.jpg', 'B'))}${p(img('images/a.jpg', 'A'))}`,
        ),
        OPTIONS,
      );
      expect(result.markdown).toBe(
        '![A](img/001.webp)\n\n![B](img/002.webp)\n\n![A](img/001.webp)\n',
      );
      expect(result.images).toHaveLength(2);
    });

    it('leaves out an image that is not in the ZIP and reports it once', () => {
      const result = convertDocsHtmlToMarkdown(
        page(
          `${p(span('Texto'))}${p(img('images/zzz.jpg', 'Falta'))}${p(img('images/zzz.jpg', 'Falta'))}${p(img('images/a.jpg', 'Está'))}`,
        ),
        OPTIONS,
      );
      expect(result.markdown).toBe('Texto\n![Está](img/001.webp)\n');
      expect(result.problems).toEqual([{ code: 'IMAGE_NOT_IN_ZIP', detail: 'images/zzz.jpg' }]);
    });

    it('leaves out the skipped images silently and does not spend their ids', () => {
      const result = convertDocsHtmlToMarkdown(
        page(`${p(img('images/a.jpg', 'A'))}${p(img('images/b.jpg', 'B'))}`),
        { availableImages: IMAGES, skippedImages: new Set(['images/a.jpg']) },
      );
      expect(result.markdown).toBe('![B](img/001.webp)\n');
      expect(result.problems).toEqual([]);
    });

    it('keeps the text of a paragraph whose only image is missing', () => {
      expect(convert(p(`${span('Texto')}${img('images/zzz.jpg', 'x')}`))).toBe('Texto\n');
    });
  });

  describe('C12 area 1 of the real Doc (sections as bullets)', () => {
    it('converts the bold labels as they are', () => {
      const markdown = convert(
        `<h2>1.1 Acceso</h2><ul>${li(`${bold('1. ¿De qué se trata?:')}${span(' Texto.')}`)}${li(`${bold('2. ¿Dónde?:')}${span(' Menú &gt; ')}${bold('Cursos')}`)}</ul>`,
      );
      expect(markdown).toBe(
        '## 1.1 Acceso\n\n- **1. ¿De qué se trata?:** Texto.\n- **2. ¿Dónde?:** Menú \\> **Cursos**\n',
      );
    });
  });

  describe('C13 discarded elements', () => {
    it('drops a table and reports it', () => {
      const result = convertDocsHtmlToMarkdown(
        page(`${p(span('Antes'))}<table><tr><td>celda</td></tr></table>${p(span('Después'))}`),
        OPTIONS,
      );
      expect(result.markdown).toBe('Antes\n\nDespués\n');
      expect(result.problems).toEqual([{ code: 'ELEMENT_DISCARDED', detail: 'table' }]);
    });

    it('drops any other element that has content and reports its tag', () => {
      const result = convertDocsHtmlToMarkdown(
        page(`<h4>Menor</h4><div>caja</div><hr>${p(span('x'))}`),
        OPTIONS,
      );
      expect(result.markdown).toBe('x\n');
      expect(result.problems).toEqual([
        { code: 'ELEMENT_DISCARDED', detail: 'h4' },
        { code: 'ELEMENT_DISCARDED', detail: 'div' },
      ]);
    });
  });

  describe('counts of the preview', () => {
    it('counts areas, features and the features without an N.M number', () => {
      const result = convertDocsHtmlToMarkdown(
        page(
          '<h1>1. A</h1><h2>1.1 Con número</h2><h2>1.2. Con punto</h2><h2>Roadmap</h2><h2>4.4.1 Subnivel</h2><h1>2. B</h1><h2>2.1 Otra</h2>',
        ),
        OPTIONS,
      );
      expect(result.areas).toBe(2);
      expect(result.features).toBe(5);
      expect(result.featuresWithoutNumber).toBe(2);
      expect(result.problems).toEqual([
        { code: 'FEATURE_NUMBER_MISSING', detail: 'Roadmap' },
        { code: 'FEATURE_NUMBER_MISSING', detail: '4.4.1 Subnivel' },
      ]);
    });
  });

  describe('output shape', () => {
    it('ends with a single LF and has no BOM or CR', () => {
      const markdown = convert(`${p(span('a'))}${p(span('b'))}`);
      expect(markdown.endsWith('b\n')).toBe(true);
      expect(markdown.endsWith('\n\n')).toBe(false);
      expect(markdown).not.toContain('\r');
      expect(markdown.charCodeAt(0)).not.toBe(0xfeff);
    });
  });
});
