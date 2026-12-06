import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { PdfViewerModalComponent } from './pdf-viewer-modal.component';

describe('PdfViewerModalComponent', () => {
  let fixture: ComponentFixture<PdfViewerModalComponent>;
  let component: PdfViewerModalComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PdfViewerModalComponent],
      providers: [
        provideFakeI18n({
          'community.thread.attachments.download': 'Descargar',
          'community.thread.attachments.preview.close': 'Cerrar vista previa',
          'community.thread.attachments.preview.openInNewTab': 'Abrir en pestaña nueva',
          'community.thread.attachments.preview.pdfError':
            'No se pudo mostrar el PDF «{{ filename }}». Probá descargarlo.',
        }),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(PdfViewerModalComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('title', 'guide.pdf');
    fixture.componentRef.setInput('pdfUrl', 'https://s3.example.com/guide.pdf');
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  it('renders iframe with safe resource URL when URL is valid', () => {
    const iframe = host().querySelector<HTMLIFrameElement>('iframe.pdf-frame')!;
    expect(iframe).not.toBeNull();
    expect(iframe.src).toContain('https://s3.example.com/guide.pdf');
  });

  it('provides an open in new tab link with target="_blank" and rel="noopener noreferrer"', () => {
    const link = host().querySelector<HTMLAnchorElement>('a.pdf-action-link')!;
    expect(link).not.toBeNull();
    expect(link.href).toBe('https://s3.example.com/guide.pdf');
    expect(link.target).toBe('_blank');
    expect(link.rel).toBe('noopener noreferrer');
  });

  it('emits downloadRequested when clicking the download button', () => {
    const spy = vi.fn();
    component.downloadRequested.subscribe(spy);
    host().querySelector<HTMLButtonElement>('button.pdf-download-btn')!.click();
    expect(spy).toHaveBeenCalled();
  });

  it('shows error callout and no iframe when URL is unsafe or null', () => {
    fixture.componentRef.setInput('pdfUrl', null);
    fixture.detectChanges();

    expect(host().querySelector('iframe.pdf-frame')).toBeNull();
    const callout = host().querySelector('generic-callout');
    expect(callout).not.toBeNull();
    expect(callout?.textContent).toContain('No se pudo mostrar el PDF');
  });

  it('shows error callout when iframe fails to load', () => {
    component.onLoadError();
    fixture.detectChanges();

    expect(host().querySelector('iframe.pdf-frame')).toBeNull();
    const callout = host().querySelector('generic-callout');
    expect(callout).not.toBeNull();
  });
});
