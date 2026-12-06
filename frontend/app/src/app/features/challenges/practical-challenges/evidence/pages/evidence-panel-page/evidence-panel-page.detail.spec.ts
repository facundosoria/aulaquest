import { signal } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { By } from '@angular/platform-browser';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { EvidencePanelService } from '../../evidence-panel.service';
import { TimelineItem, TimelinePage } from '../../evidence-panel.models';
import { EvidenceTimelineSnapshot } from '../../data-access/evidence-timeline-snapshot';
import { EvidenceAttemptInfoService } from '../../data-access/evidence-attempt-info.service';
import { EvidenceTimelineSnapshotStub } from '../../data-access/evidence-timeline-snapshot.testing';
import { EvidenceTimelineComponent } from '../../ui/evidence-timeline/evidence-timeline.component';
import { EvidencePanelPageComponent } from './evidence-panel-page.component';
import { EVIDENCE_TELEMETRY_CONFIG } from '../../data-access/evidence-telemetry-query';

/**
 * The detail opening of the panel (#6437): the container resolves the detail
 * state from the lazy payload read, opens the drawer on demand and closes it
 * without touching the timeline. The second block registers the real service
 * and the real HTTP stack: it is the #6440 evidence that nothing is
 * pre-downloaded on page load or paging.
 */
describe('EvidencePanelPageComponent detail wiring', () => {
  const summary = {
    attemptId: 'intento-1',
    sessions: [
      {
        sessionId: 's-1',
        state: 'ENDED',
        startedAt: '2026-01-01T00:00:00Z',
        endedAt: null,
        chainVerdict: 'OK',
      },
    ],
    chainVerdict: 'OK',
    gaps: [],
    flags: [],
    capturers: [],
    confidenceCounts: { ATTESTED: 2, CORROBORATED: 0, CLIENT_REPORTED: 1 },
    anchors: [],
  };

  /** A timeline page response, with one item per id. */
  const page = (eventIds: readonly string[], nextCursor: string | null): unknown => ({
    items: eventIds.map((eventId, index) => ({
      eventId,
      sessionId: 's-1',
      type: 'FILE_CHANGED',
      serverTs: `2026-01-01T00:0${index}:00Z`,
      clientTs: null,
      confidence: 'ATTESTED',
      confidenceExplanation: 'observed',
      confidenceReferences: [],
      source: 'SERVER',
      summary: `evento ${eventId}`,
      payloadAvailable: true,
      payloadErased: false,
      flagCodes: [],
    })),
    nextCursor,
  });

  // Signal-backed stub, as in the pagination spec: flipping a value after the
  // first detection keeps the container's computed state reactive.
  const summaryValue = signal<unknown>(undefined);
  const summaryError = signal<unknown>(undefined);
  const timelinePageValue = signal<unknown>(undefined);
  const timelinePageError = signal<unknown>(undefined);
  const payloadValue = signal<unknown>(undefined);
  const payloadError = signal<unknown>(undefined);
  const auditValue = signal<unknown>(undefined);
  const auditError = signal<unknown>(undefined);
  let snapshot: EvidenceTimelineSnapshotStub;

  const serviceStub = {
    get summaryValue(): unknown {
      return summaryValue();
    },
    set summaryValue(value: unknown) {
      summaryValue.set(value);
    },
    get summaryError(): unknown {
      return summaryError();
    },
    set summaryError(value: unknown) {
      summaryError.set(value);
    },
    get timelinePageValue(): unknown {
      return timelinePageValue();
    },
    set timelinePageValue(value: unknown) {
      timelinePageValue.set(value);
      if (value) snapshot.append(value as TimelinePage);
    },
    get timelinePageError(): unknown {
      return timelinePageError();
    },
    set timelinePageError(value: unknown) {
      timelinePageError.set(value);
    },
    get payloadValue(): unknown {
      return payloadValue();
    },
    set payloadValue(value: unknown) {
      payloadValue.set(value);
    },
    get payloadError(): unknown {
      return payloadError();
    },
    set payloadError(value: unknown) {
      payloadError.set(value);
    },
    get auditValue(): unknown {
      return auditValue();
    },
    set auditValue(value: unknown) {
      auditValue.set(value);
    },
    get auditError(): unknown {
      return auditError();
    },
    set auditError(value: unknown) {
      auditError.set(value);
    },
    select: vi.fn(),
    reload: vi.fn(),
    setTimelineQuery: vi.fn(),
    clearTimelineQuery: vi.fn(),
    selectDetailEvent: vi.fn(),
    clearDetailEvent: vi.fn(),
    reloadDetail: vi.fn(),
    readEvent: vi.fn(),
    readCommandOutput: vi.fn(),
  };

  let fixture: ComponentFixture<EvidencePanelPageComponent>;
  let component: EvidencePanelPageComponent;

  const nativeText = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  /** Emits the timeline output the detail action fires, exercising the binding. */
  const requestDetailFromTimeline = (): void => {
    // The timeline of the legacy trail only mounts while a chart selection is active.
    component.onChartSelection({ type: null });
    fixture.detectChanges();
    const debug = fixture.debugElement.query(By.directive(EvidenceTimelineComponent));
    const timeline = debug.componentInstance as EvidenceTimelineComponent;
    timeline.detailRequested.emit(component.items()[0]);
    fixture.detectChanges();
  };

  beforeEach(() => {
    vi.clearAllMocks();
    summaryValue.set(undefined);
    summaryError.set(undefined);
    timelinePageValue.set(undefined);
    timelinePageError.set(undefined);
    payloadValue.set(undefined);
    payloadError.set(undefined);
    auditValue.set(undefined);
    auditError.set(undefined);
    snapshot = new EvidenceTimelineSnapshotStub();
    TestBed.overrideComponent(EvidencePanelPageComponent, {
      set: {
        providers: [
          { provide: EvidenceTimelineSnapshot, useValue: snapshot },
          EvidenceAttemptInfoService,
        ],
      },
    });
    TestBed.configureTestingModule({
      imports: [EvidencePanelPageComponent],
      providers: [
        { provide: EvidencePanelService, useValue: serviceStub },
        provideSpanishI18n(),
        { provide: EVIDENCE_TELEMETRY_CONFIG, useValue: { enabled: false } },
      ],
    });
    fixture = TestBed.createComponent(EvidencePanelPageComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('intentoId', 'intento-1');
    serviceStub.summaryValue = summary;
  });

  it('opens the drawer and requests exactly one payload read when the detail is asked', () => {
    fixture.detectChanges();
    serviceStub.timelinePageValue = page(['evt-1'], null);
    fixture.detectChanges();

    requestDetailFromTimeline();

    expect(serviceStub.selectDetailEvent).toHaveBeenCalledTimes(1);
    expect(serviceStub.selectDetailEvent).toHaveBeenCalledWith('intento-1', 'evt-1');
    // The detail opens beside the list, naming the fact by its type.
    expect(nativeText()).toContain('Cambio de archivo capturado');

    // The payload arrives: the drawer switches to the structured view.
    payloadValue.set({ path: 'src/Main.java', op: 'MODIFY' });
    fixture.detectChanges();

    expect(nativeText()).toContain('src/Main.java');
    expect(nativeText()).toContain('Modificación');
    expect(serviceStub.selectDetailEvent).toHaveBeenCalledTimes(1);
  });

  it('closes the drawer without touching the timeline', () => {
    fixture.detectChanges();
    serviceStub.timelinePageValue = page(['evt-1', 'evt-2'], 'c1');
    fixture.detectChanges();
    requestDetailFromTimeline();
    vi.clearAllMocks();
    const items = component.items();
    const queries = serviceStub.setTimelineQuery.mock.calls.length;

    component.onDetailClosed();
    fixture.detectChanges();

    expect(serviceStub.clearDetailEvent).toHaveBeenCalledTimes(1);
    expect(component.selectedItem()).toBeNull();
    expect(component.items()).toBe(items);
    expect(serviceStub.setTimelineQuery.mock.calls.length).toBe(queries);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-evidence-event-detail'),
    ).toBeNull();
  });

  it('closes the detail when the route attempt changes', () => {
    fixture.detectChanges();
    serviceStub.timelinePageValue = page(['evt-1'], null);
    fixture.detectChanges();
    requestDetailFromTimeline();
    vi.clearAllMocks();

    fixture.componentRef.setInput('intentoId', 'intento-2');
    fixture.detectChanges();

    expect(component.selectedItem()).toBeNull();
    expect(serviceStub.clearDetailEvent).toHaveBeenCalledTimes(1);
  });

  it('clears the detail selection only when the drawer closes, never on a page append', () => {
    fixture.detectChanges();
    serviceStub.timelinePageValue = page(['evt-1'], 'c1');
    fixture.detectChanges();
    vi.clearAllMocks();

    component.loadNextPage();
    serviceStub.timelinePageValue = page(['evt-2'], null);
    fixture.detectChanges();

    expect(serviceStub.selectDetailEvent).not.toHaveBeenCalled();
    expect(serviceStub.clearDetailEvent).not.toHaveBeenCalled();
  });

  it('renders the denied state inside the drawer for a 403, without a retry', () => {
    fixture.detectChanges();
    serviceStub.timelinePageValue = page(['evt-1'], null);
    fixture.detectChanges();
    requestDetailFromTimeline();

    payloadError.set({
      slug: 'access-denied',
      problem: { status: 403, type: 'https://tpi.utn.frc/errors/access-denied' },
    });
    fixture.detectChanges();

    expect(nativeText()).toContain('Sin acceso al detalle');
    expect(nativeText()).not.toContain('Reintentar');
  });

  it('retries only the failed detail read', () => {
    fixture.detectChanges();
    serviceStub.timelinePageValue = page(['evt-1'], null);
    fixture.detectChanges();
    requestDetailFromTimeline();
    payloadError.set({ problem: { status: 500, type: 'https://tpi.utn.frc/errors/boom' } });
    fixture.detectChanges();
    const queries = serviceStub.setTimelineQuery.mock.calls.length;

    const retry = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('button'),
    ).find(button => (button.textContent ?? '').includes('Reintentar'));
    retry!.click();

    expect(serviceStub.reloadDetail).toHaveBeenCalledTimes(1);
    expect(serviceStub.setTimelineQuery.mock.calls.length).toBe(queries);
  });

  describe('a link of a detail to an event that is not loaded', () => {
    const COMMAND_ID = '123e4567-e89b-42d3-a456-426614174000';
    const event = (eventId: string, type: string): TimelineItem =>
      ({ eventId, type, serverTs: '2026-01-01T00:00:00Z' }) as TimelineItem;
    let opened: TimelineItem[];
    let searched: string[];

    beforeEach(() => {
      opened = [];
      searched = [];
      vi.spyOn(component, 'onDetailRequested').mockImplementation(item => opened.push(item));
      vi.spyOn(component, 'onTelemetryReference').mockImplementation(id => searched.push(id));
    });

    it('opens the event read from the backend beside the list', () => {
      const read = event(COMMAND_ID, 'PTY_COMMAND');
      serviceStub.readEvent.mockReturnValue(of(read));

      component.openReference({ eventId: COMMAND_ID });

      expect(serviceStub.readEvent).toHaveBeenCalledWith('intento-1', COMMAND_ID);
      expect(serviceStub.readCommandOutput).not.toHaveBeenCalled();
      expect(opened).toEqual([read]);
      expect(searched).toEqual([]);
    });

    it('opens the output of a command when it was asked for, else the command itself', () => {
      const command = event(COMMAND_ID, 'PTY_COMMAND');
      const chunk = event('chunk-1', 'PTY_OUTPUT');
      serviceStub.readEvent.mockReturnValue(of(command));
      serviceStub.readCommandOutput.mockReturnValueOnce(of(chunk));

      component.openReference({ eventId: COMMAND_ID, output: true });
      expect(serviceStub.readCommandOutput).toHaveBeenCalledWith('intento-1', command);
      expect(opened).toEqual([chunk]);

      // A command that printed nothing (or whose output cannot be read) opens itself.
      serviceStub.readCommandOutput.mockReturnValueOnce(of(undefined));
      component.openReference({ eventId: COMMAND_ID, output: true });
      serviceStub.readCommandOutput.mockReturnValueOnce(throwError(() => new Error('down')));
      component.openReference({ eventId: COMMAND_ID, output: true });
      expect(opened).toEqual([chunk, command, command]);
      expect(searched).toEqual([]);
    });

    it('falls back to finding the event in the process when it cannot be read', () => {
      serviceStub.readEvent.mockReturnValueOnce(of(undefined));
      component.openReference({ eventId: COMMAND_ID });
      serviceStub.readEvent.mockReturnValueOnce(throwError(() => new Error('down')));
      component.openReference({ eventId: COMMAND_ID });

      expect(searched).toEqual([COMMAND_ID, COMMAND_ID]);
      expect(opened).toEqual([]);
    });

    it('ignores a link whose id is not an event id', () => {
      component.openReference({ eventId: 'not-an-id' });

      expect(serviceStub.readEvent).not.toHaveBeenCalled();
      expect(opened).toEqual([]);
      expect(searched).toEqual([]);
    });
  });

  it('pages without ever selecting a detail event', () => {
    fixture.detectChanges();
    serviceStub.timelinePageValue = page(['evt-1'], 'c1');
    fixture.detectChanges();

    component.loadNextPage();
    serviceStub.timelinePageValue = page(['evt-2'], null);
    fixture.detectChanges();

    expect(serviceStub.selectDetailEvent).not.toHaveBeenCalled();
    expect(serviceStub.setTimelineQuery).not.toHaveBeenCalled();
  });
});

/**
 * Integration of the on-demand read against the real service and the real HTTP
 * stack: the #6440 proof that page load and paging issue no payload request and
 * that opening the detail issues exactly one.
 */
describe('EvidencePanelPageComponent detail reads (#6440)', () => {
  const summaryBody = {
    attempt_id: 'intento-1',
    sessions: [
      {
        session_id: 's-1',
        state: 'ENDED',
        started_at: '2026-01-01T00:00:00Z',
        ended_at: null,
        chain_verdict: 'OK',
      },
    ],
    chain_verdict: 'OK',
    gaps: [],
    flags: [],
    capturers: [],
    confidence_counts: { ATTESTED: 1 },
    anchors: [],
  };

  /** One timeline item, snake_case as the backend sends it. */
  const timelineItem = (eventId: string): Record<string, unknown> => ({
    event_id: eventId,
    session_id: 's-1',
    type: 'FILE_CHANGED',
    server_ts: '2026-01-01T00:00:00Z',
    client_ts: null,
    confidence: 'ATTESTED',
    confidence_explanation: 'observed',
    confidence_references: [],
    source: 'SERVER',
    summary: `evento ${eventId}`,
    payload_available: true,
    payload_erased: false,
    flag_codes: [],
  });

  let http: HttpTestingController;
  let fixture: ComponentFixture<EvidencePanelPageComponent>;
  let component: EvidencePanelPageComponent;

  /** Lets a resource settle after a flush, as the service spec does. */
  const settle = (): Promise<void> => new Promise(resolve => setTimeout(resolve));

  const payloadRequest = (): TestRequest =>
    http.expectOne(req => req.url.endsWith('/evidence/events/evt-1/payload'));

  /** Flushes one authorized metadata page from the route-scoped snapshot. */
  const flushMetadataPage = async (
    items: readonly Record<string, unknown>[],
    nextCursor: string | null,
  ): Promise<void> => {
    http
      .expectOne(req => req.url.endsWith('/evidence/timeline'))
      .flush({ items, next_cursor: nextCursor });
    await settle();
    fixture.detectChanges();
    TestBed.tick();
  };

  /** Loads authorized metadata; hydration continues independently of rendering. */
  const openPanel = async (secondPage = true): Promise<void> => {
    fixture.detectChanges();
    TestBed.tick();
    http.expectOne(req => req.url.endsWith('/evidence/summary')).flush(summaryBody);
    await settle();
    fixture.detectChanges();
    TestBed.tick();
    http.expectOne(req => req.url.endsWith('/review-marks')).flush([]);
    http.expectNone('/api/practical-challenge/attempts/intento-1');
    http.expectNone('/api/practical-challenge/attempts/intento-1/correction');
    http.expectNone('/api/practical-challenge/attempts/intento-1/submission');
    await flushMetadataPage([timelineItem('evt-1')], secondPage ? 'c1' : null);
    if (secondPage) await flushMetadataPage([timelineItem('evt-2')], null);
  };

  const requestDetail = (): void => {
    // The legacy chronology shows the detail of any event; the explorer needs a selected moment.
    component.onChartSelection({ type: null });
    fixture.detectChanges();
    TestBed.tick();
    component.onDetailRequested(component.items()[0]);
    fixture.detectChanges();
    TestBed.tick();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvidencePanelPageComponent],
      providers: [
        { provide: EVIDENCE_TELEMETRY_CONFIG, useValue: { enabled: false } },
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EvidencePanelPageComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('intentoId', 'intento-1');
  });

  afterEach(() => {
    try {
      http.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  it('issues no payload read on page load or while paging (#6438, #6440)', async () => {
    await openPanel();

    expect(component.items().length).toBe(2);
    http.expectNone(req => req.url.includes('/payload'));
  });

  it('issues exactly one payload read when the detail is opened, and none after closing', async () => {
    await openPanel();

    requestDetail();

    const request = payloadRequest();
    expect(request.request.method).toBe('GET');
    request.flush({ path: 'src/Main.java' });
    await settle();
    fixture.detectChanges();
    TestBed.tick();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('src/Main.java');
    // Exactly one: the single request was consumed and no other is pending.
    http.expectNone(req => req.url.includes('/payload'));

    const items = component.items();
    component.onDetailClosed();
    fixture.detectChanges();
    TestBed.tick();

    expect(component.items()).toBe(items);
    http.expectNone(req => req.url.includes('/payload'));
  });

  it('renders the denied state inside the drawer for a real 403 problem', async () => {
    await openPanel();
    requestDetail();

    payloadRequest().flush(
      { type: 'https://tpi.utn.frc/errors/access-denied', status: 403, detail: 'denied' },
      { status: 403, statusText: 'Forbidden' },
    );
    await settle();
    fixture.detectChanges();
    TestBed.tick();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Sin acceso al detalle');
  });

  it('renders the forbidden state for a real 403 summary problem instead of crashing', async () => {
    fixture.detectChanges();
    TestBed.tick();
    http
      .expectOne(req => req.url.endsWith('/evidence/summary'))
      .flush(
        { type: 'https://tpi.utn.frc/errors/access-denied', status: 403, detail: 'denied' },
        { status: 403, statusText: 'Forbidden' },
      );
    await settle();
    fixture.detectChanges();
    TestBed.tick();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('No tenés acceso');
    // A forbidden summary never starts the timeline read.
    http.expectNone(req => req.url.endsWith('/evidence/timeline'));
  });
});
