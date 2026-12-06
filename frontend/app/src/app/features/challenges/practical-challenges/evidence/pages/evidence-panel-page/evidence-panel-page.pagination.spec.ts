import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../../../../core/http';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { TimelineItem } from '../../evidence-panel.models';
import { EVIDENCE_MAX_LIMIT } from '../../evidence-panel.service';
import { EVIDENCE_TELEMETRY_CONFIG } from '../../data-access/evidence-telemetry-query';
import { EvidencePanelPageComponent } from './evidence-panel-page.component';

/** Real HTTP wiring: hydrate all metadata once, filter locally, read payloads lazily. */
describe('EvidencePanelPageComponent metadata hydration', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<EvidencePanelPageComponent>;
  let component: EvidencePanelPageComponent;
  let stubbedScrollTo = false;
  let stubbedScrollIntoView = false;

  const summary = (attemptId = 'attempt-1'): object => ({
    attemptId,
    sessions: [
      {
        sessionId: 's-1',
        state: 'ENDED',
        startedAt: '2026-01-01T00:00:00Z',
        endedAt: '2026-01-01T01:00:00Z',
        chainVerdict: 'OK',
      },
    ],
    chainVerdict: 'OK',
    gaps: [],
    flags: [],
    capturers: [],
    anchors: [],
    confidenceCounts: { ATTESTED: 1, CORROBORATED: 0, CLIENT_REPORTED: 0 },
  });
  const item = (
    eventId: string,
    type = 'FILE_CHANGED',
    serverTs = '2026-01-01T00:10:00Z',
  ): TimelineItem => ({
    eventId,
    sessionId: 's-1',
    type,
    serverTs,
    clientTs: null,
    confidence: 'ATTESTED',
    confidenceExplanation: '',
    confidenceReferences: [],
    source: 'AGENT',
    summary: '',
    payloadAvailable: true,
    payloadErased: false,
    flagCodes: [],
  });
  const snapshotCount = (): number => component.snapshotItems().length;
  const ids = (): string[] => component.items().map(row => row.eventId);
  const settle = async (): Promise<void> => {
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();
    TestBed.tick();
    http
      .match(req => req.url.endsWith('/review-marks'))
      .forEach(request => {
        expect(request.request.method).toBe('GET');
        request.flush([]);
      });
    // Summary context has independent authorized reads; metadata/payload assertions stay exact.
    http
      .match(req => /\/attempts\/[^/]+(?:\/correction|\/submission)?$/.test(req.url))
      .forEach(request => {
        expect(request.request.method).toBe('GET');
        const id = request.request.url.split('/attempts/')[1].split('/')[0];
        if (request.request.url.endsWith('/correction'))
          request.flush({ attemptId: id, status: 'PARTIAL_PENDING', quality: null });
        else if (request.request.url.endsWith('/submission'))
          request.flush({ attemptId: id, filesAvailable: false });
        else request.flush({ id, challengeTitle: 'Challenge', statement: 'Current statement' });
      });
  };
  const timelineRequest = (): TestRequest =>
    http.expectOne(req => req.url.endsWith('/evidence/timeline'));
  const flushPage = async (
    items: readonly TimelineItem[],
    nextCursor: string | null = null,
  ): Promise<void> => {
    timelineRequest().flush({ items, nextCursor });
    await settle();
  };
  const open = async (): Promise<void> => {
    fixture.detectChanges();
    TestBed.tick();
    http.expectOne(req => req.url.endsWith('/evidence/summary')).flush(summary());
    await settle();
  };
  /** The heading of the legacy chronology, which only exists while a chart selection is active. */
  const heading = (): HTMLElement | null =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('#evidence-timeline-title');
  /** jsdom has no `scrollIntoView`: the legacy heading calls it when it takes the focus. */
  const focusHeading = (): void => {
    if ('scrollIntoView' in Element.prototype) return;
    Object.defineProperty(Element.prototype, 'scrollIntoView', {
      value: vi.fn(),
      configurable: true,
      writable: true,
    });
    stubbedScrollIntoView = true;
  };

  beforeEach(() => {
    // jsdom does not implement Element.prototype.scrollTo, which the CDK
    // virtual-scroll viewport calls when the container reveals a row.
    if (!('scrollTo' in Element.prototype)) {
      Object.defineProperty(Element.prototype, 'scrollTo', {
        value: () => undefined,
        configurable: true,
        writable: true,
      });
      stubbedScrollTo = true;
    }
    TestBed.configureTestingModule({
      imports: [EvidencePanelPageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: EVIDENCE_TELEMETRY_CONFIG, useValue: { enabled: false } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EvidencePanelPageComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('intentoId', 'attempt-1');
  });
  afterEach(() => {
    try {
      fixture.destroy();
      http.verify();
    } finally {
      if (stubbedScrollTo) Reflect.deleteProperty(Element.prototype, 'scrollTo');
      if (stubbedScrollIntoView) Reflect.deleteProperty(Element.prototype, 'scrollIntoView');
      stubbedScrollIntoView = false;
      TestBed.resetTestingModule();
    }
  });

  it('loads each metadata page once and deduplicates overlapping pages without eager payloads', async () => {
    await open();
    // Two local reveals while the first metadata page is in flight must leave
    // exactly one cursor request, capped at the backend's maximum page size.
    component.loadNextPage();
    component.loadNextPage();
    const first = http.match(req => req.url.endsWith('/evidence/timeline'));
    expect(first.length).toBe(1);
    expect(first[0].request.params.get('limit')).toBe(String(EVIDENCE_MAX_LIMIT));
    expect(first[0].request.params.get('include_registrations')).toBe('true');
    // A failed page is told by the timeline callout with Retry, not by a toast.
    expect(first[0].request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    first[0].flush({ items: [item('a')], nextCursor: 'c1' });
    await settle();
    expect(ids()).toEqual(['a']);
    expect(component.loading()).toBe(true);
    const second = timelineRequest();
    expect(second.request.params.get('cursor')).toBe('c1');
    second.flush({ items: [item('a'), item('b', 'HEARTBEAT')], nextCursor: null });
    await settle();
    expect(ids()).toEqual(['a', 'b']);
    expect(component.loading()).toBe(false);
    expect(component.hasMore()).toBe(false);
    component.loadNextPage();
    await settle();
    http.expectNone(req => req.url.includes('/evidence/'));
  });

  it('filters across every hydrated page and restores the cached history without HTTP', async () => {
    await open();
    await flushPage([item('file'), item('heartbeat', 'HEARTBEAT')], 'c1');
    // Filtering while hydration runs must neither cancel nor replace its next request.
    component.onFiltersChanged({
      type: null,
      groups: ['connection', 'workspace'],
      confidence: null,
    });
    await flushPage([item('request', 'AI_REQUEST'), item('pty', 'PTY_COMMAND')]);
    expect(ids()).toEqual(['file', 'heartbeat', 'pty']);
    component.onFiltersChanged({
      type: null,
      groups: ['connection', 'workspace'],
      types: ['HEARTBEAT', 'PTY_COMMAND'],
      confidence: null,
    });
    await settle();
    expect(ids()).toEqual(['heartbeat', 'pty']);
    component.onFiltersChanged({ type: null, groups: [], types: [], confidence: null });
    await settle();
    expect(ids()).toEqual(['file', 'heartbeat', 'request', 'pty']);
    http.expectNone(req => req.url.includes('/evidence/'));
  });

  it('uses half-open local UTC bounds', async () => {
    await open();
    await flushPage([
      item('before', 'HEARTBEAT', '2026-01-01T00:09:59Z'),
      item('from', 'FILE_CHANGED', '2026-01-01T00:10:00Z'),
      item('to', 'HEARTBEAT', '2026-01-01T00:20:00Z'),
    ]);
    component.onRangeChanged({ fromTs: '2026-01-01T00:10:00Z', toTs: '2026-01-01T00:20:00Z' });
    await settle();
    // The start is included and the end is not.
    expect(ids()).toEqual(['from']);
    http.expectNone(req => req.url.includes('/evidence/'));
  });

  it('retains metadata after a failed page and retries only that cursor', async () => {
    await open();
    await flushPage([item('a')], 'c1');
    timelineRequest().flush({}, { status: 503, statusText: 'Unavailable' });
    await settle();
    expect(ids()).toEqual(['a']);
    expect(component.pageFailed()).toBe(true);
    component.onFiltersChanged({ type: 'FILE_CHANGED', groups: ['workspace'], confidence: null });
    await settle();
    http.expectNone(req => req.url.endsWith('/evidence/timeline'));
    component.loadNextPage(true);
    await settle();
    const retry = timelineRequest();
    expect(retry.request.params.get('cursor')).toBe('c1');
    retry.flush({ items: [item('b')], nextCursor: null });
    await settle();
    expect(ids()).toEqual(['a', 'b']);
    expect(component.pageFailed()).toBe(false);
  });

  it('cancels hydration and discards old metadata when the route changes', async () => {
    await open();
    await flushPage([item('old')], 'c1');
    expect(http.match(req => req.url.endsWith('/evidence/timeline')).length).toBe(1);
    fixture.componentRef.setInput('intentoId', 'attempt-2');
    await settle();
    // The in-flight cursor read is aborted and no new metadata is retained.
    expect(http.match(req => req.url.endsWith('/evidence/timeline')).length).toBe(0);
    expect(ids()).toEqual([]);
    http
      .expectOne(req => req.url.endsWith('/attempt-2/evidence/summary'))
      .flush(summary('attempt-2'));
    await settle();
    await flushPage([item('new')]);
    expect(ids()).toEqual(['new']);
  });

  it('renders additional cached rows without HTTP and reveals event targets beyond the slice', async () => {
    await open();
    await flushPage(Array.from({ length: 120 }, (_, index) => item(`e-${index}`)));
    expect(ids().length).toBe(100);
    // The explorer holds the whole snapshot, not the slice of the legacy list.
    expect(snapshotCount()).toBe(120);
    component.loadNextPage();
    await settle();
    expect(ids().length).toBe(120);
    component.onFiltersChanged({ type: 'HEARTBEAT', groups: ['connection'], confidence: null });
    await settle();
    expect(ids()).toEqual([]);
    // A selection of the legacy chronology reaches an event wherever it lies.
    component.onChartSelection({ type: null, eventId: 'e-119' });
    await settle();
    expect(ids()).toEqual(['e-119']);
    expect(component.highlightEventId()).toBe('e-119');
    component.clearChartSelection();
    await settle();
    expect(component.highlightEventId()).toBeNull();
    http.expectNone(req => req.url.includes('/evidence/'));
  });

  it('keeps exact chart provenance server-side, then returns to cached group filtering', async () => {
    await open();
    await flushPage([item('cached')]);
    focusHeading();
    const selection = {
      type: 'FILE_CHANGED',
      stream: 'CLIENT',
      origin: 'AGENT',
      fromTs: '2026-01-01T00:10:00Z',
      toTs: '2026-01-01T00:11:00Z',
    };
    component.onRangeChanged({ fromTs: '2026-01-01T00:00:00Z', toTs: '2026-01-01T01:00:00Z' });
    component.onChartSelection(selection);
    await settle();
    const request = timelineRequest();
    expect(request.request.params.get('from_ts')).toBe(selection.fromTs);
    expect(request.request.params.get('to_ts')).toBe(selection.toTs);
    expect(request.request.params.get('stream')).toBe('CLIENT');
    expect(request.request.params.get('origin')).toBe('AGENT');
    expect(component.selectionLabel()).toBe(
      'Filtros del gráfico: Cambio de archivo capturado · Informado por el agente de captura',
    );
    expect(document.activeElement).toBe(heading());
    request.flush({ items: [item('exact')], nextCursor: 'selected-cursor' });
    await settle();
    component.loadNextPage();
    await settle();
    const next = timelineRequest();
    expect(next.request.params.get('cursor')).toBe('selected-cursor');
    component.onFiltersChanged({ type: 'FILE_CHANGED', groups: ['workspace'], confidence: null });
    await settle();
    expect(ids()).toEqual(['cached']);
    // Back to the cached history: no remote query and no further cursor read.
    component.loadNextPage();
    await settle();
    http.expectNone(req => req.url.endsWith('/evidence/timeline'));
    component.clearChartSelection();
    await settle();
    expect(ids()).toEqual(['cached']);
    expect(component.chartSelection()).toBeNull();
    http.expectNone(req => req.url.includes('/evidence/'));
  });

  it('filters pie/bar type selections locally and keeps carry-in source events outside the visible range', async () => {
    await open();
    await flushPage([
      item('carry-in', 'SESSION_STARTED', '2026-01-01T00:00:00Z'),
      item('heartbeat', 'HEARTBEAT'),
      item('file'),
    ]);
    focusHeading();
    const range = { fromTs: '2026-01-01T00:10:00Z', toTs: '2026-01-01T00:20:00Z' };
    component.onRangeChanged(range);
    component.onChartSelection({ type: 'HEARTBEAT', ...range });
    await settle();
    expect(ids()).toEqual(['heartbeat']);
    component.onChartSelection({ type: null, sessionId: 's-1', eventId: 'carry-in' });
    await settle();
    expect(ids()).toEqual(['carry-in']);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Sesión iniciada por el servidor',
    );
    component.chartSelection.set({ type: null, ...range });
    expect(component.selectionLabel()).toBe('Filtros del gráfico: Todos los eventos del período');
    http.expectNone(req => req.url.includes('/evidence/'));
  });

  it('explicitly reloads metadata once after renewed summary authorization', async () => {
    await open();
    await flushPage([item('old')]);
    component.reload();
    await settle();
    expect(ids()).toEqual([]);
    http.expectOne(req => req.url.endsWith('/evidence/summary')).flush(summary());
    await settle();
    await flushPage([item('new')]);
    expect(ids()).toEqual(['new']);
    await settle();
    http.expectNone(req => req.url.includes('/evidence/'));
  });

  it('keeps tutor metadata and literal content on their separate authorized endpoints', async () => {
    await open();
    await flushPage([item('signed-ai', 'AI_REQUEST')]);
    focusHeading();
    component.onChartSelection({ type: 'TUTOR_INTERACTION', outcome: 'completed' });
    await settle();
    const tutor = http.expectOne(req => req.url.endsWith('/evidence/tutor-interactions'));
    expect(tutor.request.params.get('metadata_only')).toBe('true');
    tutor.flush({
      items: [{ id: 'tutor-1', createdAt: '2026-01-01T00:10:00Z', outcome: 'completed' }],
      nextCursor: null,
    });
    await settle();
    expect(ids()).toEqual(['tutor-1']);
    expect(component.items()[0].confidence).toBeNull();
    http.expectNone(
      req => req.url.includes('/payload') || req.url.endsWith('/tutor-interactions/tutor-1'),
    );
    component.onDetailRequested(component.items()[0]);
    await settle();
    http
      .expectOne(req => req.url.endsWith('/tutor-interactions/tutor-1'))
      .flush({ message: 'Authorized content' });
    await settle();
    component.clearChartSelection();
    await settle();
    expect(ids()).toEqual(['signed-ai']);
    http.expectNone(req => req.url.includes('/evidence/'));
  });

  it('terminates an empty history and a missing reference without repeated requests', async () => {
    await open();
    await flushPage([]);
    component.onFlagClicked({
      code: 'CLOCK_SKEW',
      severity: 'REVIEW',
      evidenceEventIds: ['absent'],
      detail: {},
    });
    component.loadNextPage();
    await settle();
    expect(ids()).toEqual([]);
    expect(component.hasMore()).toBe(false);
    expect(component.loading()).toBe(false);
    http.expectNone(req => req.url.includes('/evidence/'));
  });

  it('stops on a repeated cursor instead of silently claiming the metadata is complete', async () => {
    await open();
    await flushPage([item('a')], 'c1');
    await flushPage([item('b')], 'c1');
    expect(ids()).toEqual(['a', 'b']);
    expect(component.loading()).toBe(false);
    expect(component.pageFailed()).toBe(true);
    http.expectNone(req => req.url.endsWith('/evidence/timeline'));
    component.loadNextPage(true);
    await settle();
    const restarted = timelineRequest();
    expect(restarted.request.params.has('cursor')).toBe(false);
    restarted.flush({ items: [item('a'), item('b')], nextCursor: null });
    await settle();
    expect(component.pageFailed()).toBe(false);
    expect(ids()).toEqual(['a', 'b']);
  });
});
