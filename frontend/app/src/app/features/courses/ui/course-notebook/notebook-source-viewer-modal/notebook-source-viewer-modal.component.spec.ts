import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { NotebookSourceText } from '../../../data-access/notebook.models';
import { NotebookViewerBody } from '../../../data-access/notebook-source-viewer';
import { NotebookSourceViewerModalComponent } from './notebook-source-viewer-modal.component';

const text = {
  pages: [
    { pageNumber: 1, text: 'Primera página' },
    { pageNumber: 2, text: 'Segunda página' },
  ],
} as unknown as NotebookSourceText;

describe('NotebookSourceViewerModalComponent', () => {
  let fixture: ComponentFixture<NotebookSourceViewerModalComponent>;
  const page = (): string => (document.body.textContent ?? '').replace(/\s+/g, ' ');
  const buttonNamed = (name: string): HTMLButtonElement | undefined =>
    [...document.body.querySelectorAll<HTMLButtonElement>('button')].find(
      button => button.textContent?.trim() === name,
    );

  function render(inputs: Record<string, unknown>): void {
    fixture = TestBed.createComponent(NotebookSourceViewerModalComponent);
    const all = { open: true, name: 'apunte.pdf', ...inputs };
    for (const [key, value] of Object.entries(all)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
  }

  beforeEach(() =>
    TestBed.configureTestingModule({
      imports: [NotebookSourceViewerModalComponent],
      providers: [provideSpanishI18n()],
    }),
  );

  afterEach(() => fixture?.destroy());

  it('shows a PDF in the viewer with its name as heading, and closes from the footer', () => {
    const body: NotebookViewerBody = {
      kind: 'preview',
      preview: { kind: 'pdf', objectUrl: 'blob:http://localhost/1' },
    };
    render({ body });
    expect(page()).toContain('Vista previa · apunte.pdf');
    expect(document.body.querySelector('app-content-preview iframe')).not.toBeNull();
    buttonNamed('Cerrar')!.click();
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('shows the text read page by page, with why it is not the original', () => {
    render({ body: { kind: 'text', text, notice: 'notOriginal' } });
    expect(page()).toContain('ves el texto que leímos de él');
    expect(page()).toContain('Página 2');
    expect(page()).toContain('Segunda página');
  });

  it('offers the original address of a link as a button-styled link, never framed', () => {
    render({
      body: { kind: 'text', text, notice: 'link' },
      link: 'https://example.com/post',
    });
    const anchor = document.body.querySelector<HTMLAnchorElement>(
      'a[href="https://example.com/post"]',
    );
    expect(anchor?.textContent).toContain('Abrir enlace original');
    expect(anchor?.target).toBe('_blank');
    expect(anchor?.rel).toContain('noopener');
    expect(document.body.querySelector('iframe')).toBeNull();
  });

  it('asks for the download and the new tab, and retries a failed read', () => {
    render({ body: { kind: 'none' }, downloadable: true, canOpenInNewTab: true });
    const asked: string[] = [];
    fixture.componentInstance.download.subscribe(() => asked.push('download'));
    fixture.componentInstance.openInNewTab.subscribe(() => asked.push('tab'));
    fixture.componentInstance.retry.subscribe(() => asked.push('retry'));
    expect(page()).toContain('Este material no se puede mostrar acá.');
    buttonNamed('Descargar original')!.click();
    buttonNamed('Abrir en pestaña nueva')!.click();
    fixture.componentRef.setInput('failed', true);
    fixture.detectChanges();
    expect(page()).toContain('No pudimos abrir la vista previa.');
    buttonNamed('Reintentar')!.click();
    expect(asked).toEqual(['download', 'tab', 'retry']);
  });

  it('says it is loading', () => {
    render({ loading: true });
    expect(page()).toContain('Cargando la vista previa…');
  });
});
