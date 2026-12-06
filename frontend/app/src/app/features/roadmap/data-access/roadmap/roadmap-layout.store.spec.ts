import { vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';

import type { RoadmapLayoutDocument } from '../../domain/roadmap-layout.models';
import { RoadmapDataPort } from './roadmap-data.port';
import { RoadmapLayoutStore } from './roadmap-layout.store';

describe('RoadmapLayoutStore fallback', () => {
  const key = 'roadmap.layout.store.spec';
  afterEach(() => {
    localStorage.removeItem(key);
    localStorage.removeItem(`${key}.routes`);
    localStorage.removeItem(`${key}.synced`);
    TestBed.resetTestingModule();
  });

  it('keeps local data and persists edits when the endpoint is unavailable', async () => {
    localStorage.setItem(key, JSON.stringify([['section', { x: 3, y: 4 }]]));
    const port = { loadLayout: () => throwError(() => ({ status: 501 })) };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await Promise.resolve();
    expect(store.regionOffsets().get('section')).toEqual({ x: 3, y: 4 });
    store.setOffsets(new Map([['section', { x: 5, y: 6 }]]));
    expect(JSON.parse(localStorage.getItem(key) ?? '[]')).toEqual([['section', { x: 5, y: 6 }]]);
  });

  it('migrates local data on 404 with a wildcard and clears it only on success', async () => {
    localStorage.setItem(key, JSON.stringify([['section', { x: 3, y: 4 }]]));
    let match = '';
    const port = {
      loadLayout: () => of(null),
      saveLayout: (_id: string, document: RoadmapLayoutDocument, etag: string) => {
        match = etag;
        return of({ document, etag: '"1"' });
      },
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await Promise.resolve();
    await Promise.resolve();
    await Promise.resolve();
    expect(match).toBe('*');
    expect(localStorage.getItem(key)).toBeNull();
  });

  it('migrates legacy data from an empty server document with its ETag', async () => {
    localStorage.setItem(key, JSON.stringify([['section', { x: 3, y: 4 }]]));
    const saveLayout = vi.fn((_id: string, document: RoadmapLayoutDocument, _etag: string) =>
      of({ document, etag: '"1"' }),
    );
    const port = {
      loadLayout: () => of({ document: { regions: [], edges: [] }, etag: '"0"' }),
      saveLayout,
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await Promise.resolve();
    await Promise.resolve();
    await Promise.resolve();
    expect(saveLayout).toHaveBeenCalledTimes(1);
    expect(saveLayout).toHaveBeenCalledWith(
      'roadmap',
      { regions: [{ regionId: 'section', offsetX: 3, offsetY: 4 }], edges: [] },
      '"0"',
    );
    expect(localStorage.getItem(key)).toBeNull();
  });

  it('adopts an empty server document instead of migrating a previously synced local copy', async () => {
    localStorage.setItem(key, JSON.stringify([['section', { x: 3, y: 4 }]]));
    localStorage.setItem(`${key}.synced`, '1');
    const saveLayout = vi.fn();
    const port = {
      loadLayout: () => of({ document: { regions: [], edges: [] }, etag: 'opaque-tag' }),
      saveLayout,
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await Promise.resolve();
    expect(saveLayout).not.toHaveBeenCalled();
    expect(store.regionOffsets().size).toBe(0);
    expect(store.edgeRoutes().size).toBe(0);
    expect(localStorage.getItem(key)).toBeNull();
  });

  it('does not migrate an empty server document without local data', async () => {
    const saveLayout = vi.fn();
    const port = {
      loadLayout: () => of({ document: { regions: [], edges: [] }, etag: '"0"' }),
      saveLayout,
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await Promise.resolve();
    expect(saveLayout).not.toHaveBeenCalled();
    expect(store.regionOffsets().size).toBe(0);
    expect(store.edgeRoutes().size).toBe(0);
  });

  it('adopts a non-empty server document without migrating local data', async () => {
    localStorage.setItem(key, JSON.stringify([['section', { x: 3, y: 4 }]]));
    const saveLayout = vi.fn();
    const port = {
      loadLayout: () =>
        of({
          document: { regions: [{ regionId: 'server', offsetX: 8, offsetY: 9 }], edges: [] },
          etag: '"1"',
        }),
      saveLayout,
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await Promise.resolve();
    expect(saveLayout).not.toHaveBeenCalled();
    expect(store.regionOffsets().get('server')).toEqual({ x: 8, y: 9 });
    expect(localStorage.getItem(`${key}.synced`)).toBe('1');
  });

  it('never migrates for read-only users and retains data on failed migration', async () => {
    localStorage.setItem(key, JSON.stringify([['section', { x: 3, y: 4 }]]));
    let saves = 0;
    const port = {
      loadLayout: () => of(null),
      saveLayout: () => {
        saves++;
        return throwError(() => ({ status: 501 }));
      },
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, false, new Map());
    await Promise.resolve();
    await Promise.resolve();
    expect(saves).toBe(0);
    store.configure('roadmap', key, true, new Map());
    await Promise.resolve();
    await Promise.resolve();
    expect(saves).toBe(1);
    expect(localStorage.getItem(key)).not.toBeNull();
  });

  it('converts legacy route format with start, end, basis, and sourceSide/targetSide to sourceAnchor/targetAnchor', () => {
    const legacy = [
      [
        'rel-1',
        {
          sourceSide: 'right',
          targetSide: 'left',
          waypoints: [{ x: 100, y: 50 }],
          start: { x: 40, y: 50 },
          end: { x: 160, y: 50 },
          basis: { source: { x: 0, y: 0, width: 40, height: 40 } },
        },
      ],
    ];
    localStorage.setItem(`${key}.routes`, JSON.stringify(legacy));
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    const route = store.edgeRoutes().get('rel-1');
    expect(route).toBeDefined();
    expect(route!.sourceAnchor).toEqual({ side: 'right', t: 0.5 });
    expect(route!.targetAnchor).toEqual({ side: 'left', t: 0.5 });
    expect(route!.waypoints).toEqual([{ x: 100, y: 50 }]);
    const routeObj = route as unknown as Record<string, unknown>;
    expect(routeObj['start']).toBeUndefined();
    expect(routeObj['end']).toBeUndefined();
    expect(routeObj['basis']).toBeUndefined();
  });

  it('clears both regionOffsets and edgeRoutes on reset', async () => {
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    store.setOffsets(new Map([['section-1', { x: 20, y: 30 }]]));
    store.setRoutes(
      new Map([
        [
          'rel-1',
          {
            sourceAnchor: { side: 'right', t: 0.5 },
            targetAnchor: { side: 'left', t: 0.5 },
            waypoints: [{ x: 100, y: 50 }],
          },
        ],
      ]),
    );
    expect(store.regionOffsets().size).toBe(1);
    expect(store.edgeRoutes().size).toBe(1);
    await store.reset();
    expect(store.regionOffsets().size).toBe(0);
    expect(store.edgeRoutes().size).toBe(0);
  });
});

describe('RoadmapLayoutStore remote saves', () => {
  const key = 'roadmap.layout.store.remote.spec';
  const region = (offsetX: number): RoadmapLayoutDocument => ({
    regions: [{ regionId: 'A', offsetX, offsetY: 0 }],
    edges: [],
  });
  const offsetOf = (document: RoadmapLayoutDocument): number | undefined =>
    document.regions.find(r => r.regionId === 'A')?.offsetX;

  beforeEach(() => vi.useFakeTimers());
  afterEach(() => {
    vi.useRealTimers();
    for (const suffix of ['', '.routes', '.pending', '.synced'])
      localStorage.removeItem(key + suffix);
    TestBed.resetTestingModule();
  });

  it('does not resolve a late conflict against the newly configured roadmap', async () => {
    const firstSave = new Subject<{ document: RoadmapLayoutDocument; etag: string }>();
    const port = {
      loadLayout: vi.fn(() => of({ document: region(0), etag: 'e1' })),
      saveLayout: vi.fn(() => firstSave),
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('old-roadmap', key, true, new Map());
    await vi.advanceTimersByTimeAsync(0);
    store.setOffsets(new Map([['A', { x: 10, y: 0 }]]));
    await vi.advanceTimersByTimeAsync(600);
    expect(port.saveLayout).toHaveBeenCalledTimes(1);

    const nextKey = `${key}.next`;
    store.configure('new-roadmap', nextKey, true, new Map());
    await vi.advanceTimersByTimeAsync(0);
    const loadsBeforeConflict = port.loadLayout.mock.calls.length;
    firstSave.error({ status: 412 });
    await vi.advanceTimersByTimeAsync(0);

    expect(port.loadLayout).toHaveBeenCalledTimes(loadsBeforeConflict);
    expect(port.saveLayout).toHaveBeenCalledTimes(1);
    TestBed.resetTestingModule();
    for (const suffix of ['', '.routes', '.pending', '.synced'])
      localStorage.removeItem(nextKey + suffix);
  });

  it('does not start conflict recovery after the editor is destroyed', async () => {
    const firstSave = new Subject<{ document: RoadmapLayoutDocument; etag: string }>();
    const port = {
      loadLayout: vi.fn(() => of({ document: region(0), etag: 'e1' })),
      saveLayout: vi.fn(() => firstSave),
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await vi.advanceTimersByTimeAsync(0);
    store.setOffsets(new Map([['A', { x: 10, y: 0 }]]));
    await vi.advanceTimersByTimeAsync(600);
    TestBed.resetTestingModule();
    const loadsBeforeConflict = port.loadLayout.mock.calls.length;
    firstSave.error({ status: 412 });
    await vi.advanceTimersByTimeAsync(0);

    expect(port.loadLayout).toHaveBeenCalledTimes(loadsBeforeConflict);
    expect(port.saveLayout).toHaveBeenCalledTimes(1);
  });

  it('backs up remote edits immediately, before the debounce or page destruction', async () => {
    const port = { loadLayout: () => of({ document: region(0), etag: 'e1' }) };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await vi.advanceTimersByTimeAsync(0);

    store.setOffsets(new Map([['A', { x: 10, y: 0 }]]));
    expect(JSON.parse(localStorage.getItem(key) ?? '[]')).toEqual([['A', { x: 10, y: 0 }]]);
    expect(JSON.parse(localStorage.getItem(`${key}.pending`) ?? 'null')).toEqual(region(0));
    store.setOffsets(new Map([['A', { x: 20, y: 0 }]]));
    expect(JSON.parse(localStorage.getItem(`${key}.pending`) ?? 'null')).toEqual(region(0));
  });

  it('marks a successful save as synced', async () => {
    const port = {
      loadLayout: () => of({ document: region(0), etag: 'e1' }),
      saveLayout: (_id: string, document: RoadmapLayoutDocument) => of({ document, etag: 'e2' }),
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await vi.advanceTimersByTimeAsync(0);
    localStorage.removeItem(`${key}.synced`);
    store.setOffsets(new Map([['A', { x: 10, y: 0 }]]));
    await vi.advanceTimersByTimeAsync(600);
    expect(localStorage.getItem(`${key}.synced`)).toBe('1');
  });

  it('keeps an edit made while a 412 is being resolved', async () => {
    const latest = new Subject<{ document: RoadmapLayoutDocument; etag: string }>();
    const saved: number[] = [];
    let loads = 0;
    const port = {
      loadLayout: () => {
        loads++;
        return loads === 1 ? of({ document: region(0), etag: 'e1' }) : latest;
      },
      saveLayout: (_id: string, document: RoadmapLayoutDocument, etag: string) => {
        saved.push(offsetOf(document) ?? NaN);
        return etag === 'e1' ? throwError(() => ({ status: 412 })) : of({ document, etag: 'e3' });
      },
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await vi.advanceTimersByTimeAsync(0);

    store.setOffsets(new Map([['A', { x: 10, y: 0 }]]));
    await vi.advanceTimersByTimeAsync(600);
    // The 412 is being resolved (the GET has not answered): the teacher moves A again.
    store.setOffsets(new Map([['A', { x: 20, y: 0 }]]));
    latest.next({ document: region(0), etag: 'e2' });
    await vi.advanceTimersByTimeAsync(0);

    expect(store.regionOffsets().get('A')).toEqual({ x: 20, y: 0 });
    await vi.advanceTimersByTimeAsync(600);
    expect(saved).toEqual([10, 10, 20]);
  });

  it('keeps an edit made while the merged save after a 412 is in flight', async () => {
    const second = new Subject<{ document: RoadmapLayoutDocument; etag: string }>();
    const saved: number[] = [];
    let saves = 0;
    const port = {
      loadLayout: () => of({ document: region(0), etag: saves ? 'e2' : 'e1' }),
      saveLayout: (_id: string, document: RoadmapLayoutDocument) => {
        saves++;
        saved.push(offsetOf(document) ?? NaN);
        if (saves === 1) return throwError(() => ({ status: 412 }));
        return saves === 2 ? second : of({ document, etag: 'e4' });
      },
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await vi.advanceTimersByTimeAsync(0);

    store.setOffsets(new Map([['A', { x: 10, y: 0 }]]));
    await vi.advanceTimersByTimeAsync(600);
    // The merged save is pending: the teacher moves A again before it answers with x=10.
    store.setOffsets(new Map([['A', { x: 20, y: 0 }]]));
    second.next({ document: region(10), etag: 'e3' });
    second.complete();
    await vi.advanceTimersByTimeAsync(0);

    expect(store.regionOffsets().get('A')).toEqual({ x: 20, y: 0 });
    await vi.advanceTimersByTimeAsync(600);
    expect(saved).toEqual([10, 10, 20]);
  });

  it('keeps the backup of an edit the confirmed save did not carry', async () => {
    const first = new Subject<{ document: RoadmapLayoutDocument; etag: string }>();
    const port = {
      loadLayout: () => of({ document: region(0), etag: 'e1' }),
      saveLayout: () => first,
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await vi.advanceTimersByTimeAsync(0);

    store.setOffsets(new Map([['A', { x: 10, y: 0 }]]));
    await vi.advanceTimersByTimeAsync(600);
    // The PUT with x=10 is pending: the teacher moves A to 20 and leaves.
    store.setOffsets(new Map([['A', { x: 20, y: 0 }]]));
    TestBed.resetTestingModule();
    expect(JSON.parse(localStorage.getItem(key) ?? '[]')).toEqual([['A', { x: 20, y: 0 }]]);
    expect(localStorage.getItem(`${key}.pending`)).not.toBeNull();

    // The first PUT answers late: it confirms x=10 only.
    first.next({ document: region(10), etag: 'e2' });
    first.complete();
    await vi.advanceTimersByTimeAsync(0);

    expect(JSON.parse(localStorage.getItem(key) ?? '[]')).toEqual([['A', { x: 20, y: 0 }]]);
    expect(localStorage.getItem(`${key}.pending`)).not.toBeNull();
  });

  it('keeps the previous map backup when the new map reaches the same revision', async () => {
    const previousSave = new Subject<{ document: RoadmapLayoutDocument; etag: string }>();
    const nextKey = `${key}.next`;
    const port = {
      loadLayout: () => of({ document: region(0), etag: 'e1' }),
      saveLayout: (id: string, document: RoadmapLayoutDocument) =>
        id === 'previous' ? previousSave : of({ document, etag: 'e2' }),
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    try {
      store.configure('previous', key, true, new Map());
      await vi.advanceTimersByTimeAsync(0);
      store.setOffsets(new Map([['A', { x: 10, y: 0 }]]));
      await vi.advanceTimersByTimeAsync(600);
      // The first save only carries x=10. The later edit is backed up before switching maps.
      store.setOffsets(new Map([['A', { x: 20, y: 0 }]]));

      store.configure('next', nextKey, true, new Map());
      await vi.advanceTimersByTimeAsync(0);
      store.setOffsets(new Map([['A', { x: 30, y: 0 }]]));
      previousSave.next({ document: region(10), etag: 'e2' });
      await vi.advanceTimersByTimeAsync(0);

      expect(JSON.parse(localStorage.getItem(key) ?? '[]')).toEqual([['A', { x: 20, y: 0 }]]);
      expect(JSON.parse(localStorage.getItem(`${key}.pending`) ?? 'null')).toEqual(region(0));
      expect(store.regionOffsets().get('A')).toEqual({ x: 30, y: 0 });
      await vi.advanceTimersByTimeAsync(600);
      expect(localStorage.getItem(`${nextKey}.pending`)).toBeNull();
    } finally {
      for (const suffix of ['', '.routes', '.pending', '.synced'])
        localStorage.removeItem(nextKey + suffix);
    }
  });

  it('resends the backup left by a save on leaving instead of replacing it with the server copy', async () => {
    localStorage.setItem(key, JSON.stringify([['A', { x: 5, y: 0 }]]));
    localStorage.setItem(`${key}.pending`, JSON.stringify(region(0)));
    const saved: number[] = [];
    const port = {
      loadLayout: () => of({ document: region(0), etag: 'e1' }),
      saveLayout: (_id: string, document: RoadmapLayoutDocument) => {
        saved.push(offsetOf(document) ?? NaN);
        return of({ document, etag: 'e2' });
      },
    };
    TestBed.configureTestingModule({
      providers: [RoadmapLayoutStore, { provide: RoadmapDataPort, useValue: port }],
    });
    const store = TestBed.inject(RoadmapLayoutStore);
    store.configure('roadmap', key, true, new Map());
    await vi.advanceTimersByTimeAsync(0);

    expect(store.regionOffsets().get('A')).toEqual({ x: 5, y: 0 });
    await vi.advanceTimersByTimeAsync(600);
    expect(saved).toEqual([5]);
    expect(localStorage.getItem(`${key}.pending`)).toBeNull();
  });
});
