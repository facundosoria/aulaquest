import { DOCUMENT } from '@angular/common';
import { HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';

import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import {
  CONTENT_PREVIEW_LOADER,
  type ContentPreview,
  type ContentPreviewKind,
} from '../../data-access/content-preview';
import { CourseContent, CourseContentDownload } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import { ContentPreviewPageComponent } from './content-preview-page.component';
import { ToastService } from '../../../../core/services/toast.service';

const PDF: CourseContent = {
  id: 'content-1',
  courseCohortId: 'cohort-1',
  courseSectionId: 'section-1',
  type: 'FILE',
  title: 'Guía de estudio',
  externalUrl: null,
  fileName: 'guia.pdf',
  contentType: 'application/pdf',
  size: 2048,
  status: 'READY',
  createdDatetime: '2026-10-10T12:00:00Z',
};

const DOCX: CourseContent = {
  ...PDF,
  id: 'content-2',
  title: 'Consigna',
  fileName: 'consigna.docx',
  contentType: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
};

const VIDEO: CourseContent = {
  ...PDF,
  id: 'content-3',
  type: 'VIDEO_EXTERNAL',
  title: 'Qué es Angular',
  externalUrl: 'https://www.youtube.com/watch?v=dQw4w9WgXcQ',
  fileName: null,
  contentType: null,
  size: null,
};

const LINK: CourseContent = {
  ...VIDEO,
  id: 'content-4',
  type: 'LINK',
  externalUrl: 'https://angular.dev',
};

class CourseContentServiceStub {
  readonly contentsValue = signal<CourseContent[] | undefined>([PDF, DOCX, VIDEO, LINK]);
  readonly contentsError = signal<unknown>(undefined);
  readonly cohortIdSignal: {
    fn?: () => string | undefined;
    section?: () => string | undefined;
    all?: () => boolean;
  } = {};
  readonly contentsResource = {
    value: this.contentsValue,
    isLoading: signal(false),
    error: this.contentsError,
    reload: vi.fn<() => void>(),
  } as unknown as HttpResourceRef<CourseContent[] | undefined>;

  readonly listContents = vi.fn(
    (
      cohortId: () => string | undefined,
      sectionId: () => string | undefined,
      includeSections: () => boolean,
    ) => {
      this.cohortIdSignal.fn = cohortId;
      this.cohortIdSignal.section = sectionId;
      this.cohortIdSignal.all = includeSections;
      return this.contentsResource;
    },
  );
  readonly getDownloadUrl = vi.fn<
    (_contentId: string, _inline: boolean) => Observable<CourseContentDownload>
  >(() => of({ url: 'https://storage.test/guia.pdf', expiresAt: '2026-10-10T12:30:00Z' }));
}

/** Texts of the toasts on screen. */
function toastMessages(): string[] {
  return TestBed.inject(ToastService)
    .toasts()
    .map(toast => toast.message);
}

describe('ContentPreviewPageComponent', () => {
  let fixture: ComponentFixture<ContentPreviewPageComponent>;
  let service: CourseContentServiceStub;
  let loadPreview: ReturnType<
    typeof vi.fn<(kind: ContentPreviewKind, url: string) => Promise<ContentPreview>>
  >;

  beforeEach(async () => {
    service = new CourseContentServiceStub();
    loadPreview = vi.fn(() =>
      Promise.resolve<ContentPreview>({ kind: 'pdf', objectUrl: 'blob:x' }),
    );
    await TestBed.configureTestingModule({
      imports: [ContentPreviewPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: PermissionsService, useValue: { can: () => false } },
        { provide: RoadmapStore, useValue: { sections: signal([]) } },
        { provide: CourseContentService, useValue: service },
        { provide: CONTENT_PREVIEW_LOADER, useFactory: () => loadPreview },
        { provide: CohortContextFacade, useValue: { cohort: signal({ id: 'cohort-1' }) } },
      ],
    }).compileComponents();
    vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
    fixture = TestBed.createComponent(ContentPreviewPageComponent);
  });

  afterEach(() => vi.restoreAllMocks());

  async function open(contentId: string): Promise<HTMLElement> {
    fixture.componentRef.setInput('contentId', contentId);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('looks the file up among every content of the course when the section is unknown', async () => {
    await open(PDF.id);

    expect(service.cohortIdSignal.fn?.()).toBe('cohort-1');
    expect(service.cohortIdSignal.section?.()).toBeUndefined();
    expect(service.cohortIdSignal.all?.()).toBe(true);
  });

  it('looks the file up in its own section when the link says it', async () => {
    fixture.componentRef.setInput('sectionId', 'section-1');
    await open(PDF.id);

    expect(service.cohortIdSignal.section?.()).toBe('section-1');
    expect(service.cohortIdSignal.all?.()).toBe(false);
  });

  it('shows a PDF inside the page from an inline signed URL', async () => {
    const host = await open(PDF.id);

    expect(host.querySelector('h1')?.textContent).toContain('Guía de estudio');
    expect(host.textContent).toContain('PDF · 2 KB');
    // A load shows its own error state, so it skips the global toast.
    expect(service.getDownloadUrl).toHaveBeenCalledWith(PDF.id, true, { quiet: true });
    expect(loadPreview).toHaveBeenCalledWith(
      'pdf',
      'https://storage.test/guia.pdf',
      expect.anything(),
    );
    expect(host.querySelector('app-content-preview iframe')?.getAttribute('src')).toBe('blob:x');
  });

  it('does not read a Word file and offers its download instead', async () => {
    const host = await open(DOCX.id);

    expect(service.getDownloadUrl).not.toHaveBeenCalled();
    expect(loadPreview).not.toHaveBeenCalled();
    expect(host.textContent).toContain('Este archivo no tiene vista previa');
    expect(host.textContent).toContain('Descargar');
    expect(host.textContent).toContain('Abrir en pestaña nueva');
  });

  it('plays a YouTube video in the page, with the way to open it on YouTube', async () => {
    const host = await open(VIDEO.id);

    expect(service.getDownloadUrl).not.toHaveBeenCalled();
    expect(loadPreview).not.toHaveBeenCalled();
    expect(host.querySelector('app-content-preview iframe')?.getAttribute('src')).toBe(
      'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ',
    );
    const site = host.querySelector<HTMLAnchorElement>('.page-actions a');
    expect(site?.textContent).toContain('Abrir en YouTube');
    expect(site?.getAttribute('href')).toBe(VIDEO.externalUrl);
    expect(site?.getAttribute('target')).toBe('_blank');
    expect(host.textContent).not.toContain('Descargar');
  });

  it('has no viewer for a link', async () => {
    const host = await open(LINK.id);

    expect(host.textContent).toContain('No encontramos este archivo');
  });

  it('offers a retry when the preview cannot be read', async () => {
    loadPreview.mockRejectedValue(new Error('storage down'));

    const host = await open(PDF.id);

    expect(host.querySelector('[role="alert"]')?.textContent).toContain(
      'No pudimos mostrar la vista previa',
    );
  });

  it('says the file was not found when the course does not list it', async () => {
    const host = await open('missing');

    expect(host.textContent).toContain('No encontramos este archivo');
    expect(service.getDownloadUrl).not.toHaveBeenCalled();
  });

  it('goes back to the local page the user came from, and to the course otherwise', () => {
    fixture.componentRef.setInput('returnUrl', '/courses/cohort-1/sections/section-1?tab=x');
    expect(fixture.componentInstance.backLink()).toBe('/courses/cohort-1/sections/section-1');

    fixture.componentRef.setInput('returnUrl', 'https://evil.example');
    expect(fixture.componentInstance.backLink()).toBe('/courses/cohort-1/general');
  });

  it('does not render a duplicate local back link inside the preview page', async () => {
    const host = await open('missing');

    expect(host.querySelector('app-back-link')).toBeNull();
    expect(host.querySelector('generic-back-link')).toBeNull();
  });

  it('opens the file in a new tab from an inline signed URL', () => {
    const browserWindow = TestBed.inject(DOCUMENT).defaultView ?? window;
    const replace = vi.fn();
    const popup = {
      opener: browserWindow,
      document: { title: '' },
      location: { replace },
      close: vi.fn(),
    } as unknown as Window;
    vi.spyOn(browserWindow, 'open').mockReturnValue(popup);

    fixture.componentInstance.openInNewTab(PDF);

    expect(service.getDownloadUrl).toHaveBeenCalledWith(PDF.id, true);
    expect(popup.opener).toBeNull();
    expect(replace).toHaveBeenCalledWith('https://storage.test/guia.pdf');
    expect(fixture.componentInstance.pendingAction()).toBeNull();
  });

  it('says so when the browser blocks the new tab', () => {
    const browserWindow = TestBed.inject(DOCUMENT).defaultView ?? window;
    vi.spyOn(browserWindow, 'open').mockReturnValue(null);

    fixture.componentInstance.openInNewTab(PDF);

    expect(service.getDownloadUrl).not.toHaveBeenCalled();
    expect(toastMessages().join(' ')).toContain('bloqueó');
  });

  it('asks for an attachment URL to download, and leaves a failure to the global toast', () => {
    service.getDownloadUrl.mockReturnValue(throwError(() => new Error('down')));

    fixture.componentInstance.download(DOCX);

    expect(service.getDownloadUrl).toHaveBeenCalledWith(DOCX.id, false);
    expect(fixture.componentInstance.pendingAction()).toBeNull();
    expect(toastMessages()).toEqual([]);
  });

  it('describes a file by its kind and size, keeping its name as a tooltip', async () => {
    const details = (await open(DOCX.id)).querySelector('.page-details');

    expect(details?.textContent?.trim()).toBe('Word · 2 KB');
    expect(details?.getAttribute('title')).toBe('consigna.docx');
  });

  it.each([
    [850, 'PDF · 850 B'],
    [49_152, 'PDF · 48 KB'],
    [1_048_500, 'PDF · 1023,9 KB'],
    [2_516_582, 'PDF · 2,4 MB'],
  ])('writes %i bytes as «%s»', async (size, expected) => {
    service.contentsValue.set([{ ...PDF, size }]);

    const details = (await open(PDF.id)).querySelector('.page-details');

    expect(details?.textContent?.trim()).toBe(expected);
  });

  it.each([
    ['planilla.xlsx', 'Excel'],
    ['clase.pptx', 'PowerPoint'],
    ['datos.csv', 'CSV'],
    ['notas.txt', 'Texto'],
    ['foto.jpeg', 'Imagen'],
    ['raro.bin', 'Archivo'],
  ])('names %s as «%s»', async (fileName, kind) => {
    service.contentsValue.set([{ ...PDF, fileName }]);

    const details = (await open(PDF.id)).querySelector('.page-details');

    expect(details?.textContent?.trim()).toBe(kind + ' · 2 KB');
  });
});
