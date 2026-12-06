import { TestBed } from '@angular/core/testing';

import { type Observable, of } from 'rxjs';
import { beforeEach, describe, expect, it } from 'vitest';

import { HttpGenericService } from '../../../../core/http/http-generic.service';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import type { NewActivity } from '../roadmap/roadmap.models';
import { RoadmapSelection } from '../roadmap/roadmap-selection';
import type { BackendRoadmapResponse } from './backend-roadmap.dto';
import { HttpRoadmapAdapter } from './http-roadmap.adapter';

const ROADMAP: BackendRoadmapResponse = {
  id: 'r-2',
  courseId: 'c-1',
  archived: false,
  sections: [
    {
      id: 's-1',
      name: 'Unit',
      sortOrder: 1,
      nodes: [
        { id: 'n-1', type: 'CONTENT', name: 'Intro', sortOrder: 1, mandatory: false },
        {
          id: 'n-2',
          type: 'EXAM',
          name: 'Final',
          sortOrder: 2,
          mandatory: true,
          prerequisiteMode: 'AND',
          prerequisiteNodeIds: ['n-1'],
        },
      ],
    },
    { id: 's-2', name: 'Unit 2', sortOrder: 2, nodes: [] },
  ],
};

function wrap<T>(data: T): ApiResponse<T> {
  return { data, success: true, timestamp: '2026-10-16T00:00:00Z' };
}

/** Whatever a write answers: enough of a section, a node and rules for every mapper. */
const WRITE_ANSWER = {
  id: 'x-1',
  name: 'Saved',
  sortOrder: 1,
  nodes: [],
  biome: null,
  type: 'CONTENT',
  mandatory: false,
  mode: 'AND',
  prerequisiteNodeIds: [],
};

/** Records every request, so the specs can tell which roadmap each one targeted. */
class RecordingHttp {
  readonly calls: string[] = [];

  get<T>(endpoint: string): Observable<T> {
    this.calls.push(`GET ${endpoint}`);
    return of(wrap(ROADMAP) as T);
  }

  post<T>(endpoint: string): Observable<T> {
    this.calls.push(`POST ${endpoint}`);
    return of(wrap(WRITE_ANSWER) as T);
  }

  put<T>(endpoint: string): Observable<T> {
    this.calls.push(`PUT ${endpoint}`);
    return of(wrap(WRITE_ANSWER) as T);
  }

  patch<T>(endpoint: string): Observable<T> {
    this.calls.push(`PATCH ${endpoint}`);
    return of(wrap(WRITE_ANSWER) as T);
  }

  delete<T>(endpoint: string): Observable<T> {
    this.calls.push(`DELETE ${endpoint}`);
    return of(undefined as T);
  }

  /** Paths of the GETs, the reads of the whole roadmap the mutations do first. */
  reads(): string[] {
    return this.calls.filter(call => call.startsWith('GET ')).map(call => call.slice(4));
  }
}

const ACTIVITY: NewActivity = { name: 'Quiz', type: 'boss', isMandatory: true, allowedRetries: 1 };

/** The mutations that re-read the roadmap first, plus the creation of a unit. */
const MUTATIONS: Record<string, (adapter: HttpRoadmapAdapter) => Observable<unknown>> = {
  addSection: a => a.addSection('c-1', { name: 'Unit 3', xpThreshold: 0 }),
  updateSection: a => a.updateSection('c-1', 's-1', { name: 'Unit bis', xpThreshold: 0 }),
  moveSection: a => a.moveSection('c-1', 's-1', 'down'),
  addActivity: a => a.addActivity('c-1', 's-1', ACTIVITY),
  updateActivity: a => a.updateActivity('c-1', 's-1', 'n-1', ACTIVITY),
  moveActivity: a => a.moveActivity('c-1', 's-1', 'n-1', 'down'),
  reorderActivity: a => a.reorderActivity('c-1', 's-1', 'n-2', 'n-1', true),
  addConnection: a => a.addConnection('c-1', 'n-1', 'n-2'),
  removeConnection: a => a.removeConnection('c-1', 'n-1->n-2'),
};

function run(adapter: HttpRoadmapAdapter, name: string): void {
  MUTATIONS[name](adapter).subscribe({ error: () => undefined });
}

describe('HttpRoadmapAdapter with a picked roadmap (T-57.3)', () => {
  let adapter: HttpRoadmapAdapter;
  let http: RecordingHttp;
  let selection: RoadmapSelection;

  beforeEach(() => {
    http = new RecordingHttp();
    TestBed.configureTestingModule({
      providers: [
        HttpRoadmapAdapter,
        RoadmapSelection,
        { provide: HttpGenericService, useValue: http },
      ],
    });
    adapter = TestBed.inject(HttpRoadmapAdapter);
    selection = TestBed.inject(RoadmapSelection);
  });

  describe('without a picked roadmap (regression guard)', () => {
    for (const name of Object.keys(MUTATIONS)) {
      it(`${name} reads the primary roadmap through the course, as before`, () => {
        run(adapter, name);

        expect(http.reads().length).toBeGreaterThan(0);
        expect(new Set(http.reads())).toEqual(new Set(['/roadmap/courses/c-1']));
      });
    }

    it('reads and creates units through the course', () => {
      adapter.getRoadmap('c-1').subscribe();
      run(adapter, 'addSection');

      expect(http.calls).toContain('GET /roadmap/courses/c-1');
      expect(http.calls).toContain('POST /roadmap/courses/c-1/sections');
      expect(http.calls.some(call => call.includes('/roadmaps/'))).toBe(false);
    });
  });

  describe('with a picked roadmap of the course', () => {
    beforeEach(() => selection.select('c-1', 'r-2'));

    for (const name of Object.keys(MUTATIONS)) {
      it(`${name} reads that roadmap by id`, () => {
        run(adapter, name);

        expect(http.reads().length).toBeGreaterThan(0);
        expect(new Set(http.reads())).toEqual(new Set(['/roadmap/roadmaps/r-2']));
      });
    }

    it('creates units in that roadmap', () => {
      run(adapter, 'addSection');

      expect(http.calls).toEqual([
        'GET /roadmap/roadmaps/r-2',
        'POST /roadmap/roadmaps/r-2/sections',
      ]);
    });

    it('keeps the course id on the mapped roadmap', () => {
      let courseCohortId = '';
      adapter.getRoadmap('c-1').subscribe(roadmap => (courseCohortId = roadmap.courseCohortId));

      expect(courseCohortId).toBe('c-1');
    });

    it('does not apply to another course', () => {
      adapter.getRoadmap('c-9').subscribe();

      expect(http.reads()).toEqual(['/roadmap/courses/c-9']);
    });

    it('reads the primary roadmap again once the pick is cleared', () => {
      adapter.getRoadmap('c-1').subscribe();
      selection.select('c-1', null);
      adapter.getRoadmap('c-1').subscribe();

      expect(http.reads()).toEqual(['/roadmap/roadmaps/r-2', '/roadmap/courses/c-1']);
    });
  });
});
