import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { RoadmapGraphViewService } from './graph-view.service';
import { RoadmapApiError } from './http-roadmap.adapter';

const GRAPH = {
  roadmapId: 'r-1',
  courseId: 'c-1',
  nodes: [
    {
      id: 'n-1',
      sectionId: 's-1',
      type: 'CONTENT',
      name: 'Lectura',
      sortOrder: 1,
      mandatory: false,
      available: true,
      livesPolicy: null,
      iconKey: null,
      x: null,
      y: null,
    },
  ],
  edges: [
    {
      id: 'e-1',
      sourceId: 'n-1',
      targetId: 'n-2',
      relationType: 'requires',
      label: null,
      visible: true,
      affectsUnlock: true,
    },
  ],
  layout: { sections: [], hiddenTypes: [] },
};

/** The API answers the graph inside the standard envelope (`$.data`), like every single-item read. */
const ENVELOPE = { data: GRAPH, success: true, timestamp: '2026-10-23T00:00:00Z' };

describe('RoadmapGraphViewService', () => {
  let service: RoadmapGraphViewService;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideFakeI18n()],
    });
    service = TestBed.inject(RoadmapGraphViewService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it('reads the graph of a roadmap and hands the map the nodes and the typed edges', () => {
    let nodeCount = 0;
    let unlockEdge = false;

    service.readRoadmapGraph('r-1').subscribe(view => {
      nodeCount = view.nodes.length;
      unlockEdge = view.edges[0].affectsUnlock === true;
      expect(view.roadmapId).toBe('r-1');
      expect(view.nodes[0]).toMatchObject({ id: 'n-1', label: 'Lectura', type: 'theory' });
      expect(view.edges[0]).toMatchObject({
        relationType: 'REQUIRES',
        label: 'courseMap.edgeTypes.REQUIRES',
      });
    });

    const request = http.expectOne('/api/roadmap/roadmaps/r-1/graph');
    expect(request.request.method).toBe('GET');
    // The graph editor absorbs a failed read (no hidden relation types): no toast.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(ENVELOPE);

    expect(nodeCount).toBe(1);
    expect(unlockEdge).toBe(true);
  });

  it('sends the commission of the student as group_id on the course view', () => {
    service.readCourseGraph('c-1', 'g-9').subscribe();

    const request = http.expectOne(
      req => req.url === '/api/roadmap/courses/c-1/graph' && req.params.get('group_id') === 'g-9',
    );
    request.flush({ ...ENVELOPE, data: { ...GRAPH, nodes: [], edges: [] } });
  });

  it('omits group_id when the caller has a single commission', () => {
    service.readCourseGraph('c-1').subscribe();

    const request = http.expectOne('/api/roadmap/courses/c-1/graph');
    expect(request.request.params.has('group_id')).toBe(false);
    request.flush({ ...ENVELOPE, data: { ...GRAPH, nodes: [], edges: [] } });
  });

  it('turns a problem+json into RoadmapApiError, keeping the code and the traceId', () => {
    let failure: RoadmapApiError | undefined;

    service.readRoadmapGraph('r-404').subscribe({
      error: (error: unknown) => {
        if (error instanceof RoadmapApiError) failure = error;
      },
    });

    http.expectOne('/api/roadmap/roadmaps/r-404/graph').flush(
      {
        type: 'https://tpi.utn.frc/errors/roadmap-not-found',
        title: 'Roadmap not found',
        detail: 'No existe el roadmap',
        traceId: 'trace-1',
      },
      { status: 404, statusText: 'Not Found' },
    );

    expect(failure?.code).toBe('roadmap-not-found');
    expect(failure?.status).toBe(404);
    expect(failure?.traceId).toBe('trace-1');
    expect(failure?.message).toContain('readRoadmapGraph');
  });
});
