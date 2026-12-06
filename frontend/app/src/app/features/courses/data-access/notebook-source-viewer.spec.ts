import { HttpErrorResponse } from '@angular/common/http';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../core/i18n/i18n-testing';
import { ToastService } from '../../../core/services/toast.service';
import { CONTENT_PREVIEW_LOADER, type ContentPreviewLoader } from './content-preview';
import { CourseContent } from './course-content.models';
import { CourseContentService } from './course-content.service';
import { NotebookSource, NotebookSourceText } from './notebook.models';
import { NotebookService } from './notebook.service';
import { NotebookSourceViewer, isPdfOriginal } from './notebook-source-viewer';

const text: NotebookSourceText = {
  id: 's1',
  name: 'apunte.pdf',
  pages: [{ pageNumber: 1, text: 'Recursividad' }],
} as unknown as NotebookSourceText;

const own = (patch: Partial<NotebookSource> = {}): NotebookSource => ({
  id: 's1',
  name: 'apunte.pdf',
  origin: 'own',
  kind: 'file',
  unit: null,
  state: 'ready',
  labels: [],
  failure: null,
  ...patch,
});

const pdfContent: CourseContent = {
  id: 'c-9',
  courseCohortId: 'co-1',
  courseSectionId: 'sec-1',
  type: 'FILE',
  title: 'Unidad 1',
  externalUrl: null,
  fileName: 'unidad1.pdf',
  contentType: 'application/pdf',
  size: 1000,
  status: 'READY',
  createdDatetime: '2026-11-01T00:00:00Z',
};

describe('isPdfOriginal', () => {
  it('takes the type, or the name when the type is generic', () => {
    expect(isPdfOriginal(new Blob([], { type: 'application/pdf' }), 'x.bin')).toBe(true);
    expect(isPdfOriginal(new Blob([], { type: 'application/octet-stream' }), 'a.PDF')).toBe(true);
    expect(isPdfOriginal(new Blob([], { type: 'text/plain' }), 'a.pdf')).toBe(false);
  });
});

describe('NotebookSourceViewer', () => {
  let notebook: { sourceText: ReturnType<typeof vi.fn>; sourceFile: ReturnType<typeof vi.fn> };
  let contents: {
    listContents: ReturnType<typeof vi.fn>;
    getDownloadUrl: ReturnType<typeof vi.fn>;
  };
  let loader: ReturnType<typeof vi.fn>;
  let listed: ReturnType<typeof signal<CourseContent[] | undefined>>;
  let created: string[];
  let revoked: string[];

  function setup(): NotebookSourceViewer {
    TestBed.configureTestingModule({
      providers: [
        NotebookSourceViewer,
        provideFakeI18n(),
        { provide: NotebookService, useValue: notebook },
        { provide: CourseContentService, useValue: contents },
        { provide: CONTENT_PREVIEW_LOADER, useValue: loader as unknown as ContentPreviewLoader },
        { provide: ToastService, useValue: { error: vi.fn() } },
      ],
    });
    return TestBed.inject(NotebookSourceViewer);
  }

  async function settle(): Promise<void> {
    for (let round = 0; round < 3; round++) {
      TestBed.tick();
      await TestBed.inject(ApplicationRef).whenStable();
    }
  }

  beforeEach(() => {
    created = [];
    revoked = [];
    let next = 0;
    URL.createObjectURL = vi.fn(() => {
      const url = `blob:test-${++next}`;
      created.push(url);
      return url;
    });
    URL.revokeObjectURL = vi.fn((url: string) => revoked.push(url));
    listed = signal<CourseContent[] | undefined>([pdfContent]);
    notebook = {
      sourceText: vi.fn(() => of(text)),
      sourceFile: vi.fn(() => of(new Blob(['%PDF'], { type: 'application/pdf' }))),
    };
    contents = {
      listContents: vi.fn(() => ({
        value: listed,
        isLoading: signal(false),
        error: signal(undefined),
      })),
      getDownloadUrl: vi.fn(() => of({ url: 'https://storage/unidad1.pdf' })),
    };
    loader = vi.fn(() =>
      Promise.resolve({ kind: 'pdf', objectUrl: URL.createObjectURL(new Blob()) }),
    );
  });

  afterEach(() => TestBed.resetTestingModule());

  it('shows the original PDF of an own file and releases it on close', async () => {
    const viewer = setup();
    viewer.showOwn('co-1', own({ hasOriginal: true }));
    await settle();
    expect(notebook.sourceFile).toHaveBeenCalledWith('co-1', 's1');
    expect(viewer.body()).toEqual({
      kind: 'preview',
      preview: { kind: 'pdf', objectUrl: 'blob:test-1' },
    });
    expect(viewer.title()).toBe('apunte.pdf');
    viewer.close();
    expect(revoked).toEqual(['blob:test-1']);
    expect(viewer.open()).toBe(false);
  });

  it('shows a PDF made from a summary from its file, without needing hasOriginal', async () => {
    const viewer = setup();
    viewer.showOwn('co-1', own({ kind: 'pdf', name: 'Resumen', generated: true }));
    await settle();
    expect(notebook.sourceFile).toHaveBeenCalledWith('co-1', 's1');
    expect(viewer.body()).toEqual({
      kind: 'preview',
      preview: { kind: 'pdf', objectUrl: 'blob:test-1' },
    });
  });

  it('shows the text read, saying so, when the original was not kept', async () => {
    const viewer = setup();
    viewer.showOwn('co-1', own());
    await settle();
    expect(notebook.sourceFile).not.toHaveBeenCalled();
    expect(viewer.body()).toEqual({ kind: 'text', text, notice: 'notOriginal' });
    expect(viewer.downloadable()).toBe(false);
  });

  it('falls back to the text when the backend no longer has the original', async () => {
    notebook.sourceFile.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
    const viewer = setup();
    viewer.showOwn('co-1', own({ hasOriginal: true }));
    await settle();
    expect(viewer.body()).toEqual({ kind: 'text', text, notice: 'notOriginal' });
  });

  it('offers to download an original the browser does not show, with its text', async () => {
    notebook.sourceFile.mockReturnValue(of(new Blob(['x'], { type: 'application/msword' })));
    const viewer = setup();
    viewer.showOwn('co-1', own({ name: 'apunte.doc', hasOriginal: true }));
    await settle();
    expect(viewer.body()).toEqual({ kind: 'text', text, notice: 'otherFormat' });
    expect(viewer.downloadable()).toBe(true);
    const click = vi
      .spyOn(HTMLAnchorElement.prototype, 'click')
      .mockImplementation(() => undefined);
    viewer.downloadOriginal();
    expect(click).toHaveBeenCalledTimes(1);
    click.mockRestore();
  });

  it('never frames a link: its text and its original address', async () => {
    const viewer = setup();
    viewer.showOwn('co-1', own({ kind: 'link', url: 'https://example.com/post' }));
    await settle();
    expect(viewer.body()).toEqual({ kind: 'text', text, notice: 'link' });
    expect(viewer.link()).toBe('https://example.com/post');
  });

  it('plays a YouTube video in its player and keeps its original address', async () => {
    const viewer = setup();
    viewer.showOwn('co-1', own({ kind: 'video', url: 'https://youtu.be/dQw4w9WgXcQ' }));
    await settle();
    expect(notebook.sourceText).not.toHaveBeenCalled();
    expect(viewer.body()).toEqual({
      kind: 'preview',
      preview: { kind: 'video', embedUrl: 'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ' },
    });
    expect(viewer.link()).toBe('https://youtu.be/dQw4w9WgXcQ');
  });

  it('reads a course file as the course viewer does, without leaving the notebook', async () => {
    const viewer = setup();
    viewer.showCourse('co-1', 'c-9', 'sec-1', 'Unidad 1');
    await settle();
    expect(contents.getDownloadUrl).toHaveBeenCalledWith('c-9', true, { quiet: true });
    expect(loader).toHaveBeenCalledWith('pdf', 'https://storage/unidad1.pdf', expect.anything());
    expect(viewer.body()?.kind).toBe('preview');
    expect(viewer.courseFileId()).toBe('c-9');
    expect(viewer.title()).toBe('Unidad 1');
  });

  it('says the course material cannot be shown when the list does not have it', async () => {
    listed.set([]);
    const viewer = setup();
    viewer.showCourse('co-1', 'c-9', null, 'Unidad 1');
    await settle();
    expect(viewer.body()).toEqual({ kind: 'none' });
    expect(viewer.courseFileId()).toBeNull();
  });

  it('releases the PDF on screen when another source is shown', async () => {
    const viewer = setup();
    viewer.showOwn('co-1', own({ hasOriginal: true }));
    await settle();
    viewer.showOwn('co-1', own({ id: 's2', hasOriginal: false }));
    expect(revoked).toEqual(['blob:test-1']);
    await settle();
    expect(viewer.body()).toEqual({ kind: 'text', text, notice: 'notOriginal' });
  });
});
