import { TestBed } from '@angular/core/testing';
import { Observable, firstValueFrom, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import {
  CourseContent,
  CourseContentCreated,
  CreateCourseContentRequest,
} from './course-content.models';
import {
  ContentRelinkService,
  LinkedNode,
} from '../../roadmap/data-access/content-relink/content-relink.service';
import { CourseContentService } from './course-content.service';
import { CourseHtmlPageService, HtmlPageReplaceError } from './course-html-page.service';

const content = (overrides: Partial<CourseContent> = {}): CourseContent => ({
  id: 'k1',
  courseCohortId: 'c1',
  courseSectionId: 's1',
  type: 'FILE',
  title: 'Clase 1',
  externalUrl: null,
  fileName: 'clase-1.html',
  contentType: 'text/html',
  size: 10,
  status: 'PENDING',
  createdDatetime: '2026-01-01T00:00:00Z',
  ...overrides,
});

describe('CourseHtmlPageService', () => {
  let service: CourseHtmlPageService;
  const created: CreateCourseContentRequest[] = [];
  const uploaded: { url: string; file: File; type: string }[] = [];
  const deleted: string[] = [];
  const downloads: { id: string; inline: boolean }[] = [];
  let upload: () => Observable<void>;
  let remove: () => Observable<void>;
  let linkTo: (contentId: string) => Observable<LinkedNode[]>;
  let findNodes: () => Observable<LinkedNode[]>;
  const links: { nodes: string[]; contentId: string }[] = [];
  const NODES: LinkedNode[] = [
    { nodeId: 'n1', name: 'Lectura 1' },
    { nodeId: 'n2', name: 'Lectura 2' },
  ];

  beforeEach(() => {
    created.length = 0;
    uploaded.length = 0;
    deleted.length = 0;
    downloads.length = 0;
    upload = () => of(undefined);
    remove = () => of(undefined);
    links.length = 0;
    linkTo = () => of(NODES);
    findNodes = () => of(NODES);
    TestBed.configureTestingModule({
      providers: [
        {
          provide: ContentRelinkService,
          useValue: {
            nodesLinking: () => findNodes(),
            link: (nodes: LinkedNode[], contentId: string) => {
              links.push({ nodes: nodes.map(node => node.nodeId), contentId });
              return linkTo(contentId);
            },
          },
        },
        {
          provide: CourseContentService,
          useValue: {
            create: (_cohort: string, payload: CreateCourseContentRequest) => {
              created.push(payload);
              return of<CourseContentCreated>({
                content: content(),
                upload: { uploadUrl: 'https://s3/put', contentType: 'text/html', expiresAt: '' },
              });
            },
            uploadBytes: (url: string, file: File, type: string) => {
              uploaded.push({ url, file, type });
              return upload();
            },
            confirm: () => of(content({ status: 'READY' })),
            deleteContent: (id: string) => {
              deleted.push(id);
              return remove();
            },
            getDownloadUrl: (id: string, inline: boolean) => {
              downloads.push({ id, inline });
              return of({ url: 'https://s3/get', expiresAt: '' });
            },
          },
        },
      ],
    });
    service = TestBed.inject(CourseHtmlPageService);
  });

  it('uploads the page as an .html file, sanitized and wrapped in a script-blocking document', async () => {
    const saved = await firstValueFrom(
      service.publish('c1', 's1', 'Clase 1', '<p onclick="x()">Hola</p><script>1</script>'),
    );

    expect(saved.status).toBe('READY');
    expect(created[0]).toMatchObject({
      type: 'FILE',
      title: 'Clase 1',
      courseSectionId: 's1',
      fileName: 'clase-1.html',
      contentType: 'text/html',
    });
    const text = await uploaded[0].file.text();
    expect(created[0].size).toBe(uploaded[0].file.size);
    expect(uploaded[0].type).toBe('text/html');
    expect(text).toContain('<p>Hola</p>');
    expect(text).not.toContain('<script>');
    expect(text).toContain('Content-Security-Policy');
  });

  it('deletes the pending record when the upload fails, and keeps the error', async () => {
    upload = () => throwError(() => new Error('storage down'));
    await expect(firstValueFrom(service.publish('c1', 's1', 'x', '<p>a</p>'))).rejects.toThrow(
      'storage down',
    );
    expect(deleted).toEqual(['k1']);
  });

  it('reads the page through an attachment URL without cookies and sanitizes it again', async () => {
    const fetchFn = vi.fn(() =>
      Promise.resolve(new Response('<html><body><p>ok</p><script>1</script></body></html>')),
    );
    service.fetchFn = fetchFn;

    const shown = await firstValueFrom(service.render('k1', 'Clase'));

    expect(downloads).toEqual([{ id: 'k1', inline: false }]);
    expect(fetchFn).toHaveBeenCalledWith('https://s3/get', { credentials: 'omit' });
    expect(shown).toContain('<p>ok</p>');
    expect(shown).not.toContain('<script>1');
  });

  it('fails when the storage does not answer the page', async () => {
    service.fetchFn = (): Promise<Response> => Promise.resolve(new Response('', { status: 403 }));
    await expect(firstValueFrom(service.render('k1', 'x'))).rejects.toThrow('403');
  });

  it('replaces a page: the new version, then its nodes, then the old one is deleted', async () => {
    const result = await firstValueFrom(service.replace('c1', 's1', 'old', 'Clase 1', '<p>v2</p>'));

    expect(created).toHaveLength(1);
    expect(await uploaded[0].file.text()).toContain('<p>v2</p>');
    expect(links).toEqual([{ nodes: ['n1', 'n2'], contentId: 'k1' }]);
    expect(deleted).toEqual(['old']);
    expect(result).toEqual({
      content: content({ status: 'READY' }),
      relinkedNodes: 2,
      previousRemoved: true,
    });
  });

  /** The error `replace` fails with. */
  const replaceFailure = async (): Promise<HtmlPageReplaceError> => {
    try {
      await firstValueFrom(service.replace('c1', 's1', 'old', 'x', '<p>v2</p>'));
    } catch (error: unknown) {
      if (error instanceof HtmlPageReplaceError) return error;
      throw error;
    }
    throw new Error('replace did not fail');
  };

  it('leaves the course as it was when the nodes cannot be moved', async () => {
    const roadmapDown = new Error('roadmap down');
    linkTo = contentId => (contentId === 'k1' ? throwError(() => roadmapDown) : of(NODES));

    const error = await replaceFailure();

    expect(error.failure).toBe(roadmapDown);
    expect(error.nodesRestored).toBe(true);
    expect(error.newVersionRemoved).toBe(true);
    expect(links.map(link => link.contentId)).toEqual(['k1', 'old']);
    expect(deleted).toEqual(['k1']);
  });

  it('keeps the new version when the nodes cannot go back to the old one, and says so', async () => {
    linkTo = () => throwError(() => new Error('roadmap down'));

    const error = await replaceFailure();

    expect(error.nodesRestored).toBe(false);
    expect(error.newVersionRemoved).toBe(false);
    // A node still on the new version would show a deleted page.
    expect(deleted).toEqual([]);
  });

  it('says so when the nodes went back but the new version cannot be deleted', async () => {
    linkTo = contentId =>
      contentId === 'k1' ? throwError(() => new Error('roadmap down')) : of(NODES);
    remove = () => throwError(() => new Error('busy'));

    const error = await replaceFailure();

    expect(error.nodesRestored).toBe(true);
    expect(error.newVersionRemoved).toBe(false);
    expect(deleted).toEqual(['k1']);
  });

  it('keeps the old page when the new one cannot be uploaded', async () => {
    upload = () => throwError(() => new Error('storage down'));
    await expect(
      firstValueFrom(service.replace('c1', 's1', 'old', 'x', '<p>v2</p>')),
    ).rejects.toThrow('storage down');
    expect(deleted).toEqual(['k1']);
  });

  it('saves the new version even when the old one cannot be deleted, and says so', async () => {
    remove = () => throwError(() => new Error('busy'));
    const result = await firstValueFrom(service.replace('c1', 's1', 'old', 'x', '<p>v2</p>'));
    expect(result.previousRemoved).toBe(false);
  });

  it('does not publish or leave duplicate content when discovering linked nodes fails', async () => {
    findNodes = () => throwError(() => new Error('discovery failed'));

    await expect(
      firstValueFrom(service.replace('c1', 's1', 'old', 'x', '<p>v2</p>')),
    ).rejects.toThrow('discovery failed');

    expect(created).toHaveLength(0);
    expect(uploaded).toHaveLength(0);
    expect(deleted).toHaveLength(0);
  });

  it('gives back the saved code without the wrapper the platform adds', async () => {
    service.fetchFn = (): Promise<Response> =>
      Promise.resolve(
        new Response(
          '<html><head><style data-tpi-base>body{}</style><style>h1{color:red}</style></head>' +
            '<body><h1>Hola</h1></body></html>',
        ),
      );

    const code = await firstValueFrom(service.source('k1'));

    expect(code).toBe('<style>h1{color:red}</style>\n<h1>Hola</h1>');
  });
});
