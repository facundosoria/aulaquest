import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { By } from '@angular/platform-browser';

import { PostAttachment } from '../../data-access/community.models';
import { AttachmentTextPreviewComponent } from '../attachment-text-preview/attachment-text-preview.component';
import { PostAttachmentsComponent } from './post-attachments.component';

describe('PostAttachmentsComponent', () => {
  let fixture: ComponentFixture<PostAttachmentsComponent>;
  let component: PostAttachmentsComponent;

  const fakeDictionary = {
    'community.thread.attachments.title': 'Archivos adjuntos',
    'community.thread.attachments.download': 'Descargar',
    'community.thread.attachments.downloadAria': 'Descargar {{ filename }}',
    'community.thread.attachments.delete': 'Eliminar',
    'community.thread.attachments.deleteAria': 'Eliminar archivo adjunto {{ filename }}',
    'community.thread.attachments.deleteConfirmTitle': 'Eliminar archivo adjunto',
    'community.thread.attachments.deleteConfirmMessage':
      '¿Estás seguro de que deseas eliminar «{{ filename }}»?',
    'community.thread.attachments.deleteConfirm': 'Eliminar',
    'community.thread.attachments.deleteCancel': 'Cancelar',
    'community.thread.attachments.preview.open': 'Ver {{ filename }} en grande',
    'community.thread.attachments.preview.loading': 'Cargando vista previa',
    'community.thread.attachments.preview.thumbnailError': 'Sin vista previa',
    'community.thread.attachments.preview.viewPdf': 'Previsualizar',
    'community.thread.attachments.preview.viewPdfAria': 'Abrir vista previa de {{ filename }}',
    'community.thread.attachments.preview.openInNewTab': 'Abrir en pestaña nueva',
    'community.thread.attachments.preview.pdfError': 'No se pudo mostrar el PDF',
    'community.thread.attachments.preview.close': 'Cerrar',
  };

  const sampleAttachments: PostAttachment[] = [
    {
      id: 'att-1',
      postId: 'post-1',
      filename: 'diagram.png',
      fileSize: 2048,
      contentType: 'image/png',
      uploadedByUserId: 'user-1',
      previewUrl: 'https://garage.example.com/diagram.png',
    },
    {
      id: 'att-2',
      postId: 'post-1',
      filename: 'guidelines.pdf',
      fileSize: 1048576,
      contentType: 'application/pdf',
      uploadedByUserId: 'user-2',
    },
    {
      id: 'att-3',
      postId: 'post-1',
      filename: 'source.zip',
      fileSize: 500,
      contentType: 'application/zip',
      uploadedByUserId: 'user-1',
    },
    {
      id: 'att-4',
      postId: 'post-1',
      filename: 'logo.svg',
      fileSize: 300,
      contentType: 'image/svg+xml',
      uploadedByUserId: 'user-2',
    },
    {
      id: 'att-5',
      postId: 'post-1',
      filename: 'photo.jpg',
      fileSize: 4096,
      contentType: 'image/jpeg',
      uploadedByUserId: 'user-2',
      previewUrl: 'https://garage.example.com/photo.jpg',
    },
    {
      id: 'att-6',
      postId: 'post-1',
      filename: 'Main.java',
      fileSize: 120,
      contentType: 'text/html',
      uploadedByUserId: 'user-1',
      previewUrl: 'https://garage.example.com/Main.java',
    },
  ];

  afterEach(() => vi.unstubAllGlobals());

  beforeEach(async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: true,
        arrayBuffer: () => Promise.resolve(new TextEncoder().encode('class Main {}').buffer),
      }),
    );
    await TestBed.configureTestingModule({
      imports: [PostAttachmentsComponent],
      providers: [provideFakeI18n(fakeDictionary)],
    }).compileComponents();

    fixture = TestBed.createComponent(PostAttachmentsComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('attachments', sampleAttachments);
    fixture.componentRef.setInput('currentUserId', 'user-1');
    fixture.componentRef.setInput('isReadOnly', false);
    fixture.componentRef.setInput('isLocked', false);
    fixture.detectChanges();
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  it('shows signed png and jpg images complete, text files as a preview and the rest in the list', () => {
    expect(host().querySelectorAll('.image-tile').length).toBe(2);
    expect(host().querySelectorAll('.text-tile').length).toBe(1);
    const items = host().querySelectorAll('.attachment-item');
    expect(
      Array.from(items, item => item.querySelector('.item-name')?.textContent?.trim()),
    ).toEqual(['guidelines.pdf', 'source.zip', 'logo.svg']);
    expect(items[0].querySelector('.item-meta')?.textContent?.trim()).toBe('1.0 MB');
    expect(items[1].querySelector('.item-meta')?.textContent?.trim()).toBe('500 B');
  });

  it('draws each image complete from its own preview URL, named by its file', () => {
    const images = host().querySelectorAll<HTMLImageElement>('.image-tile img.full-image');
    expect(Array.from(images, img => img.getAttribute('src'))).toEqual([
      'https://garage.example.com/diagram.png',
      'https://garage.example.com/photo.jpg',
    ]);
    expect(images[0].getAttribute('alt')).toBe('diagram.png');
    expect(images[0].getAttribute('loading')).toBe('lazy');
  });

  it('keeps an image without a safe preview URL in the file list', () => {
    fixture.componentRef.setInput('attachments', [
      { ...sampleAttachments[0], previewUrl: 'javascript:alert(1)' },
      { ...sampleAttachments[4], previewUrl: null },
    ]);
    fixture.detectChanges();

    expect(host().querySelector('.image-tile')).toBeNull();
    expect(host().querySelectorAll('.attachment-item').length).toBe(2);
  });

  it('decides a text preview by extension, never by content type', () => {
    const preview = fixture.debugElement.query(By.directive(AttachmentTextPreviewComponent));
    const instance = preview.componentInstance as AttachmentTextPreviewComponent;
    expect(instance.url()).toBe('https://garage.example.com/Main.java');
    expect(instance.filename()).toBe('Main.java');

    fixture.componentRef.setInput('attachments', [
      { ...sampleAttachments[5], filename: 'page.html', contentType: 'text/plain' },
    ]);
    fixture.detectChanges();
    expect(host().querySelector('app-attachment-text-preview')).toBeNull();
  });

  it('shows an error state on an image whose bytes do not load', () => {
    const tile = host().querySelectorAll('.image-tile')[0];
    tile.querySelector('img')!.dispatchEvent(new Event('error'));
    fixture.detectChanges();

    expect(tile.querySelector('img')).toBeNull();
    expect(tile.querySelector('.thumb-state')?.textContent).toContain('Sin vista previa');
  });

  it('opens the larger preview on the clicked image', () => {
    const tiles = host().querySelectorAll('.image-tile');
    tiles[1].querySelector<HTMLButtonElement>('.thumb')!.click();
    fixture.detectChanges();

    expect(component.previewOpen()).toBe(true);
    expect(component.previewIndex()).toBe(1);
    expect(component.lightboxImages()).toEqual([
      {
        id: 'att-1',
        name: 'diagram.png',
        url: 'https://garage.example.com/diagram.png',
        failed: false,
      },
      {
        id: 'att-5',
        name: 'photo.jpg',
        url: 'https://garage.example.com/photo.jpg',
        failed: false,
      },
    ]);
  });

  it('emits downloadRequested for an attachment from the preview', () => {
    const downloadSpy = vi.fn();
    component.downloadRequested.subscribe(downloadSpy);
    component.onPreviewDownload('att-5');
    expect(downloadSpy).toHaveBeenCalledWith(sampleAttachments[4]);
  });

  it('emits downloadRequested when clicking a download button', () => {
    const downloadSpy = vi.fn();
    component.downloadRequested.subscribe(downloadSpy);

    host().querySelector<HTMLButtonElement>('.attachment-item button[genericbutton]')!.click();

    expect(downloadSpy).toHaveBeenCalledWith(sampleAttachments[1]);
  });

  it('renders download button as icon-only ghost with tooltip for non-image files', () => {
    const items = host().querySelectorAll('.attachment-item');
    const downloadButton = items[0].querySelector<HTMLButtonElement>(
      '.item-actions generic-tooltip button',
    );
    expect(downloadButton).toBeTruthy();
    expect(downloadButton?.getAttribute('variant')).toBe('ghost');
    expect(downloadButton?.hasAttribute('icononly')).toBe(true);
    expect(downloadButton?.querySelector('generic-icon[name="arrow-down"]')).toBeTruthy();
    expect(items[0].querySelector('button[variant="link"]')).toBeNull();
  });

  it('shows delete only for attachments uploaded by the current user', () => {
    const tiles = host().querySelectorAll('.image-tile');
    expect(tiles[0].querySelectorAll('.tile-actions button').length).toBe(2);
    expect(tiles[1].querySelectorAll('.tile-actions button').length).toBe(1);

    expect(host().querySelectorAll('.text-tile .tile-actions button').length).toBe(2);

    const items = host().querySelectorAll('.attachment-item');
    expect(items[0].querySelector('.item-actions generic-icon[name="trash"]')).toBeNull();
    expect(items[1].querySelector('.item-actions generic-icon[name="trash"]')).toBeTruthy();
  });

  it('hides delete buttons when community is read-only or post is locked', () => {
    fixture.componentRef.setInput('isReadOnly', true);
    fixture.detectChanges();
    expect(host().querySelectorAll('.item-actions generic-icon[name="trash"]').length).toBe(0);
    expect(host().querySelectorAll('.tile-actions button').length).toBe(3);

    fixture.componentRef.setInput('isReadOnly', false);
    fixture.componentRef.setInput('isLocked', true);
    fixture.detectChanges();
    expect(host().querySelectorAll('.item-actions generic-icon[name="trash"]').length).toBe(0);
    expect(host().querySelectorAll('.tile-actions button').length).toBe(3);
  });

  it('opens confirmation modal and emits deleteRequested when confirmed', () => {
    const deleteSpy = vi.fn();
    component.deleteRequested.subscribe(deleteSpy);

    component.onAskDelete(sampleAttachments[0]);
    expect(component.confirmingDelete()).toBe(true);
    expect(component.selectedAttachmentForDelete()).toEqual(sampleAttachments[0]);

    component.onConfirmDelete();
    expect(deleteSpy).toHaveBeenCalledWith(sampleAttachments[0]);
    expect(component.confirmingDelete()).toBe(false);
  });

  it('cancels deletion without emitting deleteRequested', () => {
    const deleteSpy = vi.fn();
    component.deleteRequested.subscribe(deleteSpy);

    component.onAskDelete(sampleAttachments[0]);
    component.onCancelDelete();

    expect(deleteSpy).not.toHaveBeenCalled();
    expect(component.confirmingDelete()).toBe(false);
  });

  it('renders nothing when attachments list is empty', () => {
    fixture.componentRef.setInput('attachments', []);
    fixture.detectChanges();
    expect(host().querySelector('.attachments-section')).toBeNull();
  });

  it('formats invalid or zero file sizes safely', () => {
    expect(component.formatFileSize(null)).toBe('—');
    expect(component.formatFileSize(undefined)).toBe('—');
    expect(component.formatFileSize(-5)).toBe('—');
    expect(component.formatFileSize(0)).toBe('0 B');
  });

  it('renders an eye icon button for pdf attachments, and and opens the pdf modal for pdf attachments with safe preview url', () => {
    const pdfAttachment: PostAttachment = {
      id: 'att-pdf-1',
      postId: 'post-1',
      filename: 'document.pdf',
      fileSize: 1024,
      contentType: 'application/pdf',
      uploadedByUserId: 'user-1',
      previewUrl: 'https://garage.example.com/document.pdf',
    };
    fixture.componentRef.setInput('attachments', [pdfAttachment]);
    fixture.detectChanges();

    const pdfBtn = host().querySelector<HTMLButtonElement>(
      'button[aria-label="Abrir vista previa de document.pdf"]',
    );
    expect(pdfBtn).not.toBeNull();
    expect(pdfBtn?.querySelector('generic-icon[name="eye"]')).not.toBeNull();
    expect(pdfBtn?.textContent?.trim()).toBe('');

    pdfBtn?.click();
    fixture.detectChanges();

    expect(component.pdfModalOpen()).toBe(true);
    expect(component.selectedPdf()).toEqual(pdfAttachment);

    const downloadSpy = vi.fn();
    component.downloadRequested.subscribe(downloadSpy);
    component.onPdfModalDownload();
    expect(downloadSpy).toHaveBeenCalledWith(pdfAttachment);
  });

  it('identifies correct icon names for file types', () => {
    expect(component.iconNameFor({ ...sampleAttachments[1], filename: 'test.pdf' })).toBe('pdf');
    expect(component.iconNameFor({ ...sampleAttachments[2], filename: 'archive.zip' })).toBe(
      'folder',
    );
    expect(
      component.iconNameFor({
        ...sampleAttachments[0],
        filename: 'code.java',
        contentType: 'text/x-java',
      }),
    ).toBe('scroll');
  });

  describe('focus after confirming the deletion of an attachment', () => {
    const deleteButton = (filename: string): HTMLButtonElement =>
      host().querySelector<HTMLButtonElement>(
        `button[aria-label="Eliminar archivo adjunto ${filename}"]`,
      )!;

    /** Acts as the host: confirms the deletion and drops the attachment from the list it passes. */
    async function confirmDeletion(id: string, filename: string): Promise<void> {
      deleteButton(filename).focus();
      deleteButton(filename).click();
      fixture.detectChanges();
      component.onConfirmDelete();
      fixture.componentRef.setInput(
        'attachments',
        component.attachments().filter(item => item.id !== id),
      );
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    }

    it('focuses the delete button that takes the place of the first one removed', async () => {
      await confirmDeletion('att-1', 'diagram.png');

      expect(document.activeElement).toBe(deleteButton('Main.java'));
    });

    it('focuses the previous delete button when the removed one was the last', async () => {
      await confirmDeletion('att-3', 'source.zip');

      expect(document.activeElement).toBe(deleteButton('Main.java'));
    });

    it('focuses the next control of the page when no deletable attachment is left', async () => {
      const next = document.createElement('button');
      host().after(next);
      fixture.componentRef.setInput('attachments', [sampleAttachments[2]]);
      fixture.detectChanges();

      await confirmDeletion('att-3', 'source.zip');

      expect(document.activeElement).toBe(next);
      next.remove();
    });

    it('still moves the focus when the host destroys the component along with the last attachment', async () => {
      const next = document.createElement('button');
      host().after(next);
      fixture.componentRef.setInput('attachments', [sampleAttachments[2]]);
      fixture.detectChanges();
      deleteButton('source.zip').focus();
      deleteButton('source.zip').click();
      fixture.detectChanges();
      component.onConfirmDelete();

      fixture.destroy();
      await new Promise(resolve => setTimeout(resolve));

      expect(document.activeElement).toBe(next);
      next.remove();
    });
  });
});
