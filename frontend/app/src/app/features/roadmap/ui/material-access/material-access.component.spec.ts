import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseContentService } from '../../../courses/data-access/course-content.service';
import {
  CONTENT_PREVIEW_LOADER,
  type ContentPreview,
} from '../../../courses/data-access/content-preview';
import type { CourseContent } from '../../../courses/data-access/course-content.models';
import type { NodeMaterial } from '../../data-access/roadmap/roadmap.models';
import type { StorageFileInfo } from '../../domain/material-access';
import { MaterialAccessComponent } from './material-access.component';

const NOW = Date.parse('2026-06-01T12:00:00Z');
const contents = signal<CourseContent[]>([]);
const BASE_CONTENT: CourseContent = {
  id: 'c-1',
  courseCohortId: 'cohort-1',
  courseSectionId: null,
  type: 'FILE',
  title: 'Guía de la unidad',
  externalUrl: null,
  fileName: 'guide',
  contentType: 'text/plain',
  size: 10,
  status: 'READY',
  createdDatetime: '2026-06-01T00:00:00Z',
};
const PUBLISHED: NodeMaterial = {
  contentId: 'c-1',
  status: 'published',
  title: 'Guía de la unidad',
  type: 'FILE',
  accessUrl: 'https://files.example/opaque-key?sig=abc',
  accessUrlExpiresAt: '2026-06-01T13:00:00Z',
};

function setup(
  material: NodeMaterial | undefined,
  content: CourseContent | null = BASE_CONTENT,
  storage: StorageFileInfo = { contentType: null, fileName: null },
): { fixture: ComponentFixture<MaterialAccessComponent>; root: HTMLElement } {
  contents.set(content ? [content] : []);
  const fixture = TestBed.createComponent(MaterialAccessComponent);
  fixture.componentRef.setInput('material', material);
  fixture.componentRef.setInput('courseCohortId', 'cohort-1');
  fixture.componentRef.setInput('now', () => NOW);
  fixture.componentRef.setInput('probe', () => Promise.resolve(storage));
  fixture.detectChanges();
  return { fixture, root: fixture.nativeElement as HTMLElement };
}

async function settle(fixture: ComponentFixture<MaterialAccessComponent>): Promise<void> {
  await fixture.whenStable();
  fixture.detectChanges();
}

const viewButton = (root: HTMLElement): HTMLElement | null =>
  Array.from(root.querySelectorAll<HTMLElement>('generic-button')).find(button =>
    button.textContent?.includes('Ver material'),
  ) ?? null;

const clickView = (root: HTMLElement): void => {
  (viewButton(root)?.querySelector('button') ?? viewButton(root))?.click();
};

describe('MaterialAccessComponent', () => {
  const loadPreview = vi.fn((kind: string): Promise<ContentPreview> =>
    Promise.resolve(
      kind === 'pdf'
        ? { kind: 'pdf', objectUrl: 'blob:test-pdf' }
        : kind === 'markdown'
          ? { kind: 'markdown', text: '# Hola', truncated: false }
          : { kind: 'text', text: 'Hola', truncated: false },
    ),
  );

  beforeEach(() => {
    contents.set([]);
    loadPreview.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        {
          provide: CourseContentService,
          useValue: {
            listContentsBySection: () => ({
              value: () => ({ 'section-1': contents() }),
              hasValue: () => true,
              isLoading: () => false,
            }),
          },
        },
        { provide: CONTENT_PREVIEW_LOADER, useValue: loadPreview },
      ],
    });
  });

  it('uses Courses metadata to preview HTML for an opaque storage URL', async () => {
    const { fixture, root } = setup(PUBLISHED, { ...BASE_CONTENT, contentType: 'text/html' });
    fixture.componentRef.setInput('loadHtml', () =>
      Promise.resolve('<h1>Hola</h1><script>bad()</script>'),
    );
    await settle(fixture);
    expect(viewButton(root)).not.toBeNull();
    expect(root.querySelector('a[download]')).toBeNull();
    clickView(root);
    await settle(fixture);
    const frame = document.querySelector('app-html-page-frame iframe');
    expect(frame?.getAttribute('srcdoc')).toContain('<h1>Hola</h1>');
    expect(frame?.getAttribute('srcdoc')).not.toContain('bad()');
    expect(frame?.getAttribute('sandbox')).not.toContain('allow-scripts');
    expect(root.querySelector('.viewer-fallback')).toBeNull();
  });

  it.each([
    ['text/markdown', 'guide', 'markdown'],
    ['', 'guide.md', 'markdown'],
    ['application/pdf', 'guide', 'pdf'],
  ])('previews %s / %s from an opaque URL', async (contentType, fileName, kind) => {
    const { fixture, root } = setup(PUBLISHED, { ...BASE_CONTENT, contentType, fileName });
    await settle(fixture);
    expect(viewButton(root)).not.toBeNull();
    clickView(root);
    await settle(fixture);
    expect(loadPreview).toHaveBeenCalledWith(kind, PUBLISHED.accessUrl, expect.any(AbortSignal));
    expect(root.querySelector('app-content-preview')).not.toBeNull();
    expect(root.querySelector('a[download]')).toBeNull();
    if (kind === 'pdf') expect(root.querySelector('generic-drawer iframe')).not.toBeNull();
    if (kind === 'markdown')
      expect(root.querySelector('.viewer-markdown')?.textContent).toContain('Hola');
    expect(root.querySelector('generic-drawer a')).toBeNull();
  });

  it('downloads unsupported files', async () => {
    const { fixture, root } = setup(PUBLISHED, {
      ...BASE_CONTENT,
      contentType: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
      fileName: 'guide.docx',
    });
    await settle(fixture);
    expect(root.querySelector('a[download]')?.textContent).toContain('Descargar material');
  });

  it('opens a linked external resource from Courses when the node has no signed URL', async () => {
    const linkUrl = 'https://angular.dev/overview';
    const { fixture, root } = setup(
      { contentId: 'c-1', status: 'published' },
      { ...BASE_CONTENT, type: 'LINK', title: 'Lectura QA', externalUrl: linkUrl },
    );
    await settle(fixture);
    expect(viewButton(root)).toBeNull();
    const link = root.querySelector<HTMLAnchorElement>('a[target="_blank"]');
    expect(link?.textContent).toContain('Abrir material');
    expect(link?.href).toBe(linkUrl);
    expect(root.textContent).toContain('Lectura QA');
    expect(root.textContent).toContain('Enlace');
  });

  it('labels and previews an external video in the viewer', async () => {
    const videoUrl = 'https://www.youtube.com/watch?v=dQw4w9WgXcQ';
    const video: CourseContent = {
      ...BASE_CONTENT,
      type: 'VIDEO_EXTERNAL',
      title: 'Clase de prueba',
      externalUrl: videoUrl,
      fileName: null,
      contentType: null,
    };
    const { fixture, root } = setup(
      { contentId: 'c-1', status: 'published', title: video.title, type: video.type },
      video,
    );

    await settle(fixture);
    expect(root.textContent).toContain('Video');
    expect(viewButton(root)).not.toBeNull();
    expect(root.querySelector('.material-actions a[target="_blank"]')?.getAttribute('href')).toBe(
      videoUrl,
    );

    clickView(root);
    await settle(fixture);

    const player = document.querySelector<HTMLIFrameElement>(
      'app-content-preview iframe.viewer-video',
    );
    expect(player?.getAttribute('title')).toBe('Clase de prueba');
    expect(player?.getAttribute('src')).toContain(
      'https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ',
    );
    expect(loadPreview).not.toHaveBeenCalled();
  });

  it('does not expose the external URL of a private GitHub repository as a fallback', () => {
    const privateUrl = 'https://github.com/course/private-repository';
    const { root } = setup(
      { contentId: 'c-1', status: 'published' },
      {
        ...BASE_CONTENT,
        type: 'GITHUB_REPO',
        externalUrl: privateUrl,
        repository: {
          owner: 'course',
          name: 'private-repository',
          ref: 'main',
          commitSha: 'abc123',
          description: null,
          treeTruncated: false,
          visibility: 'PRIVATE',
        },
      },
    );

    expect(root.querySelector('a')).toBeNull();
    expect(root.textContent).toContain('no disponible por ahora');
  });

  it('opens a YouTube VIDEO_EXTERNAL in the embedded player', async () => {
    const videoUrl = 'https://www.youtube.com/watch?v=dQw4w9WgXcQ';
    const { fixture, root } = setup(
      { ...PUBLISHED, type: 'VIDEO_EXTERNAL', accessUrl: videoUrl },
      { ...BASE_CONTENT, type: 'VIDEO_EXTERNAL', externalUrl: videoUrl },
    );
    await settle(fixture);
    expect(root.querySelector('generic-badge')?.textContent).toContain('Video');
    clickView(root);
    await settle(fixture);
    expect(document.querySelector('app-content-preview iframe')?.getAttribute('src')).toContain(
      'youtube-nocookie.com/embed/dQw4w9WgXcQ',
    );
    expect(root.querySelector('a[target="_blank"]')).not.toBeNull();
  });

  it('falls back to the URL extension when Courses metadata is unavailable', async () => {
    const material = { ...PUBLISHED, accessUrl: `${location.origin}/_s3/material.html?sig=1` };
    const { fixture, root } = setup(material, null);
    fixture.componentRef.setInput('loadHtml', () => Promise.resolve('<p>Fallback</p>'));
    await settle(fixture);
    expect(viewButton(root)).not.toBeNull();
    clickView(root);
    await settle(fixture);
    expect(document.querySelector('app-html-page-frame iframe')?.getAttribute('srcdoc')).toContain(
      'Fallback',
    );
  });

  it('asks the storage what a file is when Courses does not list it', async () => {
    const { fixture, root } = setup(PUBLISHED, null, {
      contentType: 'application/pdf',
      fileName: null,
    });
    await settle(fixture);
    expect(viewButton(root)).not.toBeNull();
    expect(root.querySelector('a[download]')).toBeNull();
    clickView(root);
    await settle(fixture);
    expect(loadPreview).toHaveBeenCalledWith('pdf', PUBLISHED.accessUrl, expect.any(AbortSignal));
  });

  it('requests renewal without opening the viewer for an expired URL', () => {
    const { fixture, root } = setup({
      ...PUBLISHED,
      accessUrlExpiresAt: new Date(NOW + 10_000).toISOString(),
    });
    let renewals = 0;
    fixture.componentInstance.renewalRequested.subscribe(() => renewals++);
    clickView(root);
    fixture.detectChanges();
    expect(renewals).toBe(1);
    expect(root.querySelector('generic-drawer')).toBeNull();
  });

  it('shows unavailable material and omits actions without a valid URL', () => {
    const { root } = setup({ ...PUBLISHED, accessUrl: 'javascript:alert(1)' });
    expect(root.querySelector('a')).toBeNull();
  });
});
