import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CourseContentService } from './course-content.service';

/** An answer of tpi-course for a file content, exactly as it travels. */
const FILE_CONTENT_ON_THE_WIRE = {
  id: 'k1',
  course_cohort_id: 'c1',
  course_section_id: null,
  type: 'FILE',
  title: 'Informe',
  external_url: null,
  file_name: 'informe.pdf',
  content_type: 'application/pdf',
  size: 1000,
  status: 'READY',
  created_datetime: '2026-01-01T00:00:00Z',
};

/**
 * Pins the content wire contract with the real caseConverterInterceptor: the
 * models and the service speak camelCase, and the interceptor translates every
 * request to the snake_case names of tpi-course and every answer back.
 */
describe('course content wire contract (interceptor conversion)', () => {
  let controller: HttpTestingController;
  let service: CourseContentService;
  let fetchedWith: RequestInit | undefined;
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    fetchedWith = undefined;
    const stubbedFetch = (_url: string, init?: RequestInit): Promise<Response> => {
      fetchedWith = init;
      return Promise.resolve({ ok: true, status: 200 } as Response);
    };
    globalThis.fetch = stubbedFetch as typeof fetch;
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    controller = TestBed.inject(HttpTestingController);
    service = TestBed.inject(CourseContentService);
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
    controller.verify();
  });

  it('sends a link in snake_case and reads the answer as camelCase', async () => {
    const result = firstValueFrom(
      service.publish('c1', { type: 'LINK', title: 'Guía', url: 'https://example.com/guia' }),
    );

    const request = controller.expectOne('/api/course/course-cohorts/c1/contents');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      type: 'LINK',
      title: 'Guía',
      external_url: 'https://example.com/guia',
    });
    request.flush({
      content: {
        ...FILE_CONTENT_ON_THE_WIRE,
        type: 'LINK',
        external_url: 'https://example.com/guia',
        file_name: null,
        content_type: null,
        size: null,
      },
    });

    const content = await result;
    expect(content.externalUrl).toBe('https://example.com/guia');
    expect(content.courseCohortId).toBe('c1');
    expect('external_url' in content).toBe(false);
  });

  it('publishes a GitHub repository and reads its pinned commit as camelCase', async () => {
    const result = firstValueFrom(
      service.publish('c1', {
        type: 'GITHUB_REPO',
        title: 'TP final',
        url: 'https://github.com/utn/tp-final',
      }),
    );

    const request = controller.expectOne('/api/course/course-cohorts/c1/contents');
    expect(request.request.body).toEqual({
      type: 'GITHUB_REPO',
      title: 'TP final',
      external_url: 'https://github.com/utn/tp-final',
    });
    request.flush({
      content: {
        ...FILE_CONTENT_ON_THE_WIRE,
        type: 'GITHUB_REPO',
        external_url: 'https://github.com/utn/tp-final/tree/0123abc',
        file_name: null,
        content_type: null,
        size: null,
        repository: {
          owner: 'utn',
          name: 'tp-final',
          ref: 'main',
          commit_sha: '0123abc',
          description: 'Trabajo final',
          tree_truncated: false,
        },
      },
    });

    const content = await result;
    expect(content.repository).toEqual({
      owner: 'utn',
      name: 'tp-final',
      ref: 'main',
      commitSha: '0123abc',
      description: 'Trabajo final',
      treeTruncated: false,
    });
  });

  it('sends an external video in a section with course_section_id', async () => {
    const result = firstValueFrom(
      service.publish(
        'c1',
        { type: 'VIDEO_EXTERNAL', title: 'Clase 1', url: 'https://youtu.be/abc123' },
        's1',
      ),
    );

    const request = controller.expectOne('/api/course/course-cohorts/c1/contents');
    expect(request.request.body).toEqual({
      type: 'VIDEO_EXTERNAL',
      title: 'Clase 1',
      external_url: 'https://youtu.be/abc123',
      course_section_id: 's1',
    });
    request.flush({
      content: { ...FILE_CONTENT_ON_THE_WIRE, type: 'VIDEO_EXTERNAL', course_section_id: 's1' },
    });

    expect((await result).courseSectionId).toBe('s1');
  });

  it('publishes a file: snake_case request, camelCase upload data and camelCase confirmation', async () => {
    const file = new File(['hola'], 'informe.pdf');
    const result = firstValueFrom(service.publish('c1', { type: 'FILE', title: 'Informe', file }));

    const create = controller.expectOne('/api/course/course-cohorts/c1/contents');
    expect(create.request.body).toEqual({
      type: 'FILE',
      title: 'Informe',
      file_name: 'informe.pdf',
      content_type: 'application/pdf',
      size: file.size,
    });
    create.flush({
      content: { ...FILE_CONTENT_ON_THE_WIRE, status: 'PENDING' },
      upload: {
        upload_url: 'https://s3.example.com/signed',
        content_type: 'application/pdf',
        expires_at: '2026-01-01T00:05:00Z',
      },
    });

    // The bytes go straight to the storage with fetch: the interceptor never sees them.
    await new Promise(resolve => setTimeout(resolve));
    expect(fetchedWith?.method).toBe('PUT');
    expect(fetchedWith?.body).toBe(file);

    const confirm = controller.expectOne('/api/course/course-contents/k1/confirm');
    expect(confirm.request.body).toBeNull();
    confirm.flush(FILE_CONTENT_ON_THE_WIRE);

    const confirmed = await result;
    expect(confirmed.fileName).toBe('informe.pdf');
    expect(confirmed.createdDatetime).toBe('2026-01-01T00:00:00Z');
    expect('file_name' in confirmed).toBe(false);
  });

  it('reads the download URL as camelCase', async () => {
    const result = firstValueFrom(service.getDownloadUrl('k1', true));

    const request = controller.expectOne(
      '/api/course/course-contents/k1/download-url?disposition=inline',
    );
    expect(request.request.method).toBe('GET');
    request.flush({ url: 'https://s3.example.com/read', expires_at: '2026-01-01T00:30:00Z' });

    const link = await result;
    expect(link.url).toBe('https://s3.example.com/read');
    expect(link.expiresAt).toBe('2026-01-01T00:30:00Z');
    expect('expires_at' in link).toBe(false);
  });

  it('deletes content by id', async () => {
    const result = firstValueFrom(service.deleteContent('k1'));

    const request = controller.expectOne('/api/course/course-contents/k1');
    expect(request.request.method).toBe('DELETE');
    request.flush(null);

    expect(await result).toBeNull();
  });

  it('reads the description and the revision of a content', async () => {
    const result = firstValueFrom(service.getContent('k1'));

    const request = controller.expectOne('/api/course/course-contents/k1');
    expect(request.request.method).toBe('GET');
    request.flush({ ...FILE_CONTENT_ON_THE_WIRE, description: 'Leer antes', row_version: 4 });

    const content = await result;
    expect(content.description).toBe('Leer antes');
    expect(content.rowVersion).toBe(4);
  });

  it('edits the title and description with the revision as a quoted If-Match', async () => {
    const result = firstValueFrom(
      service.updateContent('k1', { title: 'Informe final', description: 'Nueva nota' }, 4),
    );

    const request = controller.expectOne('/api/course/course-contents/k1');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.headers.get('If-Match')).toBe('"4"');
    expect(request.request.body).toEqual({ title: 'Informe final', description: 'Nueva nota' });
    request.flush({ ...FILE_CONTENT_ON_THE_WIRE, title: 'Informe final', row_version: 5 });

    const content = await result;
    expect(content.title).toBe('Informe final');
    expect(content.rowVersion).toBe(5);
  });
});
