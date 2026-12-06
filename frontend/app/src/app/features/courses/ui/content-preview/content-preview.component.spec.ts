import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import type { ContentPreview } from '../../data-access/content-preview';
import { ContentPreviewComponent } from './content-preview.component';

describe('ContentPreviewComponent', () => {
  let fixture: ComponentFixture<ContentPreviewComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ContentPreviewComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ContentPreviewComponent);
    fixture.componentRef.setInput('title', 'Guía');
  });

  function render(preview: ContentPreview): HTMLElement {
    fixture.componentRef.setInput('preview', preview);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows a PDF from its local copy in a titled frame', () => {
    const frame = render({ kind: 'pdf', objectUrl: 'blob:local-pdf' }).querySelector('iframe');

    expect(frame?.getAttribute('src')).toBe('blob:local-pdf');
    expect(frame?.getAttribute('title')).toBe('Guía');
  });

  it('never frames a PDF address that is not a local copy', () => {
    expect(
      render({ kind: 'pdf', objectUrl: 'https://elsewhere.test/x.pdf' }).querySelector('iframe'),
    ).toBeNull();
  });

  it('shows an image with the content title as its text alternative', () => {
    const image = render({ kind: 'image', url: 'https://s/foto.png' }).querySelector('img');

    expect(image?.getAttribute('src')).toBe('https://s/foto.png');
    expect(image?.getAttribute('alt')).toBe('Guía');
  });

  it('shows plain text and warns when it was cut', () => {
    const host = render({ kind: 'text', text: 'hola mundo', truncated: true });

    expect(host.querySelector('generic-code-block')?.textContent).toContain('hola mundo');
    expect(host.textContent).toContain('Vista previa parcial');
  });

  it('shows a CSV as a table, naming the columns without a header', () => {
    const host = render({
      kind: 'table',
      header: ['nombre', ''],
      rows: [
        ['Ana', '9'],
        ['Juan', '7', 'extra'],
      ],
      truncated: false,
    });

    expect(host.querySelector('generic-table')).not.toBeNull();
    expect(host.textContent).toContain('nombre');
    expect(host.textContent).toContain('Columna 2');
    expect(host.textContent).toContain('Columna 3');
    expect(host.textContent).toContain('Ana');
    expect(host.textContent).not.toContain('Vista previa parcial');
  });

  it('plays a YouTube video in its no-cookie player', () => {
    const frame = render({
      kind: 'video',
      embedUrl: 'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ',
    }).querySelector('iframe');

    expect(frame?.getAttribute('src')).toBe('https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ');
    expect(frame?.getAttribute('title')).toBe('Guía');
    expect(frame?.hasAttribute('allowfullscreen')).toBe(true);
  });

  it('never frames a video address that is not a known player', () => {
    expect(
      render({ kind: 'video', embedUrl: 'https://elsewhere.test/embed/x' }).querySelector('iframe'),
    ).toBeNull();
  });

  it('explains that Office files have no preview', () => {
    expect(render({ kind: 'none' }).textContent).toContain('Este archivo no tiene vista previa');
  });

  it('shows rendered markdown and warns when it was cut', () => {
    const host = render({
      kind: 'markdown',
      text: '# Hola mundo\nUn párrafo con **negrita**',
      truncated: true,
    });

    expect(host.querySelector('.viewer-markdown')).not.toBeNull();
    expect(host.textContent).toContain('Hola mundo');
    expect(host.textContent).toContain('Un párrafo con negrita');
    expect(host.querySelector('strong')?.textContent).toBe('negrita');
    expect(host.textContent).toContain('Vista previa parcial');
  });

  it('renders markdown without executing or creating executable script tags', () => {
    const host = render({
      kind: 'markdown',
      text: '# Guía con script\n<script>window.xssExecuted = true;</script>\nTexto seguro',
      truncated: false,
    });

    expect(host.querySelector('.viewer-markdown')).not.toBeNull();
    expect(host.querySelector('script')).toBeNull();
    expect(host.textContent).toContain('Guía con script');
    expect(host.textContent).toContain('Texto seguro');
  });

  it('offers to copy the text only when asked to', () => {
    const text: ContentPreview = { kind: 'text', text: 'hola', truncated: false };
    expect(render(text).textContent).not.toContain('Copiar');

    fixture.componentRef.setInput('showCopy', true);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Copiar');
  });

  it('names the plain text by its file, without a language tag', () => {
    fixture.componentRef.setInput('fileName', 'notas.txt');
    const head = render({ kind: 'text', text: 'hola', truncated: false }).querySelector(
      '.tpi-code-head',
    );

    expect(head?.textContent).toContain('notas.txt');
    expect(head?.querySelector('.tpi-code-lang')).toBeNull();
  });

  it('keeps a name for the plain text of a file that has none', () => {
    const host = render({ kind: 'text', text: 'hola', truncated: false });

    expect(host.querySelector('.tpi-code-lang')?.textContent).toBe('text');
    expect(host.querySelector('pre')?.getAttribute('aria-label')).toBeTruthy();
  });

  it('draws a shell snippet of a markdown file as a terminal and any other as code', () => {
    const host = render({
      kind: 'markdown',
      text: ['```bash', 'git init', '```', '', '```java', 'class A {}', '```'].join('\n'),
      truncated: false,
    });
    const blocks = Array.from(host.querySelectorAll('.tpi-code-block'));

    expect(blocks).toHaveLength(2);
    expect(blocks[0].classList.contains('tpi-code-terminal')).toBe(true);
    expect(blocks[0].querySelector('.tpi-code-lang')?.textContent).toBe('Terminal');
    expect(blocks[1].classList.contains('tpi-code-terminal')).toBe(false);
    expect(blocks[1].querySelector('.tpi-code-lang')?.textContent).toBe('java');
  });

  it('shows a download icon in the notice of a file without preview', () => {
    const host = render({ kind: 'none' });

    expect(host.querySelector('.viewer-empty generic-icon[name="download"]')).not.toBeNull();
  });

  it('opens a relative link of a markdown file on the page it comes from, in a new tab', () => {
    fixture.componentRef.setInput('linkBase', 'https://github.com/utn/tp/blob/0123456/README.md');
    const links = Array.from(
      render({
        kind: 'markdown',
        text: '[guia](docs/guia.md) y [setup](#setup)',
        truncated: false,
      }).querySelectorAll('a'),
    );

    expect(links.map(link => link.getAttribute('href'))).toEqual([
      'https://github.com/utn/tp/blob/0123456/docs/guia.md',
      'https://github.com/utn/tp/blob/0123456/README.md#setup',
    ]);
    // Each one points at GitHub, not at the app, so it opens outside the course page.
    expect(links.every(link => link.getAttribute('target') === '_blank')).toBe(true);
  });

  it('leaves a relative link of a markdown file inside the app when no base is given', () => {
    const link = render({
      kind: 'markdown',
      text: '[guia](docs/guia.md)',
      truncated: false,
    }).querySelector('a');

    expect(link?.getAttribute('target')).toBeNull();
  });
});
