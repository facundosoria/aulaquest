import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ContentRelinkService } from './content-relink.service';

const envelope = (data: unknown): object => ({ data, success: true });
const reading = (id: string, contentId: string): object => ({
  id,
  type: 'CONTENT',
  name: id,
  sort_order: 1,
  mandatory: false,
  content_id: contentId,
});
const section = (id: string, nodes: object[], subsections: object[] = []): object => ({
  id,
  name: id,
  sort_order: 1,
  nodes,
  subsections,
});
const roadmap = (sections: object[]): object => ({
  id: 'roadmap',
  course_id: 'course',
  archived: false,
  sections,
});

describe('ContentRelinkService', () => {
  let service: ContentRelinkService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(ContentRelinkService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it.each([403, 404, 503])(
    'preserves the existing primary-route fallback when listing fails with HTTP %s',
    status => {
      const next = vi.fn();
      const error = vi.fn();
      service.nodesLinking('course', 'old').subscribe({ next, error });

      http
        .expectOne('/api/roadmap/courses/course/roadmaps')
        .flush({}, { status, statusText: 'Failed' });

      http.expectOne('/api/roadmap/courses/course').flush(envelope(roadmap([])));
      expect(error).not.toHaveBeenCalled();
      expect(next).toHaveBeenCalledWith([]);
    },
  );

  it('preserves the primary-route fallback when listing fails in transport', () => {
    const next = vi.fn();
    const error = vi.fn();
    service.nodesLinking('course', 'old').subscribe({ next, error });
    http.expectOne('/api/roadmap/courses/course/roadmaps').error(new ProgressEvent('error'));
    http.expectOne('/api/roadmap/courses/course').flush(envelope(roadmap([])));
    expect(error).not.toHaveBeenCalled();
    expect(next).toHaveBeenCalledWith([]);
  });

  it('keeps the existing error path when reading the primary fallback also fails', () => {
    const next = vi.fn();
    const error = vi.fn();
    service.nodesLinking('course', 'old').subscribe({ next, error });
    http
      .expectOne('/api/roadmap/courses/course/roadmaps')
      .flush({}, { status: 503, statusText: 'Unavailable' });
    http
      .expectOne('/api/roadmap/courses/course')
      .flush({}, { status: 503, statusText: 'Unavailable' });
    expect(error).toHaveBeenCalledTimes(1);
    expect(next).not.toHaveBeenCalled();
  });

  it('waits for every listed roadmap and includes nodes in nested subsections', () => {
    const next = vi.fn();
    service.nodesLinking('course', 'old').subscribe(next);
    http
      .expectOne('/api/roadmap/courses/course/roadmaps')
      .flush(envelope([{ roadmap_id: 'first' }, { roadmap_id: 'second' }]));
    http
      .expectOne('/api/roadmap/roadmaps/first')
      .flush(
        envelope(
          roadmap([
            section(
              'parent',
              [reading('parent-node', 'old')],
              [
                section(
                  'child',
                  [reading('unrelated', 'other')],
                  [section('grandchild', [reading('nested-node', 'old')])],
                ),
              ],
            ),
          ]),
        ),
      );
    expect(next).not.toHaveBeenCalled();
    http
      .expectOne('/api/roadmap/roadmaps/second')
      .flush(envelope(roadmap([section('second-unit', [reading('other-roadmap-node', 'old')])])));
    expect(next).toHaveBeenCalledWith([
      { nodeId: 'parent-node', name: 'parent-node' },
      { nodeId: 'nested-node', name: 'nested-node' },
      { nodeId: 'other-roadmap-node', name: 'other-roadmap-node' },
    ]);
  });

  it('does not emit a partial discovery when reading one listed roadmap fails', () => {
    const next = vi.fn();
    const error = vi.fn();
    service.nodesLinking('course', 'old').subscribe({ next, error });
    http
      .expectOne('/api/roadmap/courses/course/roadmaps')
      .flush(envelope([{ roadmap_id: 'first' }, { roadmap_id: 'second' }]));
    http.expectOne('/api/roadmap/roadmaps/first').flush(envelope(roadmap([])));
    http
      .expectOne('/api/roadmap/roadmaps/second')
      .flush({}, { status: 503, statusText: 'Unavailable' });
    expect(next).not.toHaveBeenCalled();
    expect(error).toHaveBeenCalledTimes(1);
  });

  it('keeps relinks sequential and writes content_id on the wire', () => {
    const nodes = [
      { nodeId: 'one', name: 'One' },
      { nodeId: 'two', name: 'Two' },
    ];
    const next = vi.fn();
    service.link(nodes, 'new').subscribe(next);
    const first = http.expectOne('/api/roadmap/nodes/one/content');
    expect(first.request.method).toBe('PATCH');
    expect(first.request.body).toEqual({ content_id: 'new' });
    http.expectNone('/api/roadmap/nodes/two/content');
    first.flush({});
    http.expectOne('/api/roadmap/nodes/two/content').flush({});
    expect(next).toHaveBeenCalledWith(nodes);
  });

  it('does not send a write when there are no linked nodes', () => {
    const next = vi.fn();
    service.link([], 'new').subscribe(next);
    expect(next).toHaveBeenCalledWith([]);
    http.expectNone(request => request.method === 'PATCH');
  });
});
