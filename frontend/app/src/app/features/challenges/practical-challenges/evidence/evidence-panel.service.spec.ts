import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../../core/http';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';

import {
  EVIDENCE_DEFAULT_LIMIT,
  EVIDENCE_MAX_LIMIT,
  EvidencePanelService,
  evidencePayloadEndpoint,
  evidenceSummaryEndpoint,
  evidenceTimelineEndpoint,
} from './evidence-panel.service';
import type { TimelineItem } from './evidence-panel.models';

/** A minimal summary body, snake_case as the backend sends it. */
const summaryBody = {
  attempt_id: 'intento-1',
  sessions: [],
  chain_verdict: 'OK',
  gaps: [],
  flags: [],
  capturers: [],
  confidence_counts: { ATTESTED: 1 },
  anchors: [],
};

/**
 * Contract of the evidence read service: the two endpoints of CON-200, the
 * snake_case wire (the backend travels snake_case, the code keeps camelCase),
 * the limit clamping and the disabled-until-selected behaviour.
 *
 * Registers the REAL case-converter interceptor, so it fails if the conversion
 * is dropped from the TestBed: it proves the conversion, not a camelCase mock.
 */
describe('EvidencePanelService', () => {
  let http: HttpTestingController;
  let service: EvidencePanelService;

  /** Lets the httpResource settle after a flush, as the repo does. */
  const settle = (): Promise<void> => new Promise(resolve => setTimeout(resolve));

  /**
   * Selects an attempt and flushes the summary read it triggers, so the
   * timeline assertions below are not disturbed by an open summary request.
   */
  const selectAttempt = (): void => {
    service.select('intento-1');
    TestBed.tick();
    http.expectOne(req => req.url.endsWith('/evidence/summary')).flush(summaryBody);
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(EvidencePanelService);
  });

  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
  });

  it('builds the summary endpoint from the attempt id', () => {
    expect(evidenceSummaryEndpoint('intento-1')).toBe(
      '/practical-challenge/assessment/attempts/intento-1/evidence/summary',
    );
  });

  it('builds the timeline endpoint from the attempt id', () => {
    expect(evidenceTimelineEndpoint('intento-1')).toBe(
      '/practical-challenge/assessment/attempts/intento-1/evidence/timeline',
    );
  });

  it('does not read the summary until an attempt is selected', () => {
    expect(service.summaryValue).toBeUndefined();
    http.expectNone(req => req.url.includes('/evidence/summary'));
  });

  it('reads the summary in camelCase from a snake_case body', async () => {
    service.select('intento-1');
    TestBed.tick();

    const request = http.expectOne(
      '/api/practical-challenge/assessment/attempts/intento-1/evidence/summary',
    );
    expect(request.request.method).toBe('GET');
    // The page shows the failure in its own state: no toast.
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(summaryBody);

    await settle();

    expect(service.summaryValue?.chainVerdict).toBe('OK');
    expect(service.summaryValue?.attemptId).toBe('intento-1');
  });

  it('reads the timeline page in camelCase from a snake_case body', async () => {
    selectAttempt();
    service.setTimelineQuery({ limit: 10 });
    TestBed.tick();

    const request = http.expectOne(req =>
      req.url.endsWith('/assessment/attempts/intento-1/evidence/timeline'),
    );
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      items: [
        {
          event_id: 'evt-1',
          session_id: 's-1',
          type: 'FILE_CHANGED',
          server_ts: '2026-01-01T00:00:00Z',
          client_ts: null,
          confidence: 'ATTESTED',
          confidence_explanation: 'observed',
          confidence_references: [],
          source: 'SERVER',
          summary: 'changed',
          payload_available: true,
          payload_erased: false,
          flag_codes: [],
        },
      ],
      next_cursor: 'cursor-1',
    });

    await settle();

    expect(service.timelinePageValue?.items[0]?.eventId).toBe('evt-1');
    expect(service.timelinePageValue?.items[0]?.payloadAvailable).toBe(true);
    expect(service.timelinePageValue?.nextCursor).toBe('cursor-1');
  });

  it('clamps the requested limit to the backend maximum', () => {
    selectAttempt();
    service.setTimelineQuery({ limit: 9999 });
    TestBed.tick();

    const request = http.expectOne(req =>
      req.url.endsWith('/assessment/attempts/intento-1/evidence/timeline'),
    );

    expect(request.request.params.get('limit')).toBe(String(EVIDENCE_MAX_LIMIT));
    request.flush({ items: [], next_cursor: null });
  });

  it('sends exact server-side chart bounds and provenance before any page limit', () => {
    selectAttempt();
    service.setTimelineQuery({
      type: 'FILE_CHANGED',
      fromTs: '2026-10-01T10:00:00Z',
      toTs: '2026-10-01T10:01:00Z',
      stream: 'CLIENT',
      origin: 'AGENT',
      eventId: 'event-1',
      sessionId: 'session-1',
    });
    TestBed.tick();
    const request = http.expectOne(req => req.url.endsWith('/evidence/timeline'));
    expect(
      Object.fromEntries(
        request.request.params.keys().map(key => [key, request.request.params.get(key)]),
      ),
    ).toEqual({
      include_registrations: 'true',
      type: 'FILE_CHANGED',
      from_ts: '2026-10-01T10:00:00Z',
      to_ts: '2026-10-01T10:01:00Z',
      stream: 'CLIENT',
      origin: 'AGENT',
      event_id: 'event-1',
      session_id: 'session-1',
      limit: '100',
    });
    request.flush({ items: [], next_cursor: null });
  });

  it('reads tutor metadata separately and retrieves literal text only on explicit detail selection', async () => {
    selectAttempt();
    service.setTimelineQuery({
      type: 'TUTOR_INTERACTION',
      fromTs: '2026-10-01T10:00:00Z',
      toTs: '2026-10-01T10:01:00Z',
      origin: 'TUTOR',
      stream: 'STORE',
      outcome: 'COMPLETED',
    });
    TestBed.tick();
    const request = http.expectOne(req => req.url.endsWith('/evidence/tutor-interactions'));
    expect(request.request.params.get('metadata_only')).toBe('true');
    expect(request.request.params.get('outcome')).toBe('COMPLETED');
    expect(request.request.params.has('type')).toBe(false);
    expect(request.request.params.has('origin')).toBe(false);
    request.flush({
      items: [{ id: 'tutor-1', created_at: '2026-10-01T10:00:30Z', outcome: 'COMPLETED' }],
      next_cursor: null,
    });
    await settle();
    const item = service.timelinePageValue?.items[0];
    expect(item?.eventId).toBe('tutor-1');
    expect(item?.recordKind).toBe('TUTOR_INTERACTION');
    expect(item?.confidence).toBeNull();
    expect(item?.source).toBe('TUTOR');
    http.expectNone(req => req.url.endsWith('/tutor-interactions/tutor-1'));
    service.selectDetailEvent('intento-1', 'tutor-1', true);
    TestBed.tick();
    http
      .expectOne(req => req.url.endsWith('/tutor-interactions/tutor-1'))
      .flush({ question: 'Original question\nline 2', response: 'Original answer' });
    await settle();
    expect(service.payloadValue).toEqual({
      question: 'Original question\nline 2',
      response: 'Original answer',
    });
  });

  it('applies the default limit when none is asked', () => {
    selectAttempt();
    service.setTimelineQuery({});
    TestBed.tick();

    const request = http.expectOne(req =>
      req.url.endsWith('/assessment/attempts/intento-1/evidence/timeline'),
    );

    expect(request.request.params.get('limit')).toBe(String(EVIDENCE_DEFAULT_LIMIT));
    request.flush({ items: [], next_cursor: null });
  });

  it('drops the cursor and filters when they are absent', () => {
    selectAttempt();
    service.setTimelineQuery({ limit: 10, type: null, confidence: null, cursor: null });
    TestBed.tick();

    const request = http.expectOne(req =>
      req.url.endsWith('/assessment/attempts/intento-1/evidence/timeline'),
    );

    expect(request.request.params.has('cursor')).toBe(false);
    expect(request.request.params.has('type')).toBe(false);
    expect(request.request.params.has('confidence')).toBe(false);
    request.flush({ items: [], next_cursor: null });
  });

  it('sends the cursor and both filters when present', () => {
    selectAttempt();
    service.setTimelineQuery({
      limit: 10,
      cursor: 'cursor-1',
      type: 'FILE_CHANGED',
      confidence: 'ATTESTED',
    });
    TestBed.tick();

    const request = http.expectOne(req =>
      req.url.endsWith('/assessment/attempts/intento-1/evidence/timeline'),
    );

    expect(request.request.params.get('cursor')).toBe('cursor-1');
    expect(request.request.params.get('type')).toBe('FILE_CHANGED');
    expect(request.request.params.get('confidence')).toBe('ATTESTED');
    request.flush({ items: [], next_cursor: null });
  });

  it('stops reading the timeline once the query is cleared', () => {
    selectAttempt();
    service.setTimelineQuery({ limit: 10 });
    TestBed.tick();
    http
      .expectOne(req => req.url.endsWith('/evidence/timeline'))
      .flush({
        items: [],
        next_cursor: null,
      });

    service.clearTimelineQuery();
    TestBed.tick();

    http.expectNone(req => req.url.endsWith('/evidence/timeline'));
  });

  it('exposes the summary error and a safe undefined value when the read fails', async () => {
    service.select('intento-1');
    TestBed.tick();

    const request = http.expectOne(req => req.url.endsWith('/evidence/summary'));
    request.flush(
      { type: 'https://tpi.utn.frc/errors/attempt-not-found', status: 404, detail: 'gone' },
      { status: 404, statusText: 'Not Found' },
    );

    await settle();

    expect(service.summaryError).toBeDefined();
    // `value()` throws while the resource is in an error state; the getter must
    // return undefined so the panel renders the error states instead of crashing.
    expect(service.summaryValue).toBeUndefined();
  });

  it('exposes a failed timeline page and a safe undefined value', async () => {
    selectAttempt();
    service.setTimelineQuery({ limit: 10 });
    TestBed.tick();

    const request = http.expectOne(req =>
      req.url.endsWith('/assessment/attempts/intento-1/evidence/timeline'),
    );
    request.flush(
      { type: 'https://tpi.utn.frc/errors/service-unavailable', status: 503, detail: 'down' },
      { status: 503, statusText: 'Service Unavailable' },
    );

    await settle();

    expect(service.timelinePageError).toBeDefined();
    expect(service.timelinePageValue).toBeUndefined();
  });

  it('builds the payload endpoint from the attempt and event ids', () => {
    expect(evidencePayloadEndpoint('intento-1', 'evt-1')).toBe(
      '/practical-challenge/assessment/attempts/intento-1/evidence/events/evt-1/payload',
    );
  });

  it('does not read any payload until an event is selected (#6438, #6440)', () => {
    selectAttempt();

    expect(service.payloadValue).toBeUndefined();
    expect(service.auditValue).toBeUndefined();
    http.expectNone(req => req.url.includes('/payload'));
  });

  it('reads the selected payload once, converting the wire keys as usual', async () => {
    selectAttempt();
    service.selectDetailEvent('intento-1', 'evt-1');
    TestBed.tick();

    const request = http.expectOne(req =>
      req.url.endsWith('/assessment/attempts/intento-1/evidence/events/evt-1/payload'),
    );
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ file_path: 'src/Main.java', lines_added: 4 });

    await settle();

    expect(service.payloadValue).toEqual({ filePath: 'src/Main.java', linesAdded: 4 });
    http.expectNone(req => req.url.includes('/payload'));
  });

  it('replaces the previous payload request when another event is selected', () => {
    selectAttempt();
    service.selectDetailEvent('intento-1', 'evt-1');
    TestBed.tick();
    const first = http.expectOne(req => req.url.endsWith('/events/evt-1/payload'));

    service.selectDetailEvent('intento-1', 'evt-2');
    TestBed.tick();

    const second = http.expectOne(req => req.url.endsWith('/events/evt-2/payload'));
    expect(first.cancelled).toBe(true);
    second.flush({ path: 'B.java' });

    http.expectNone(req => req.url.endsWith('/events/evt-1/payload'));
  });

  it('stops reading the payload once the detail is closed, dropping the in-flight result', async () => {
    selectAttempt();
    service.selectDetailEvent('intento-1', 'evt-1');
    TestBed.tick();
    const request = http.expectOne(req => req.url.endsWith('/events/evt-1/payload'));

    service.clearDetailEvent();
    TestBed.tick();

    expect(service.payloadValue).toBeUndefined();
    http.expectNone(req => req.url.includes('/payload'));

    // The stale response resolves after the close: its value must be discarded.
    request.flush({ path: 'Main.java' });
    await settle();

    expect(service.payloadValue).toBeUndefined();
  });

  it('reads the erasure audit once, at the payload route of the erasure event', async () => {
    selectAttempt();
    service.selectDetailEvent('intento-1', 'evt-1');
    TestBed.tick();
    http
      .expectOne(req => req.url.endsWith('/events/evt-1/payload'))
      .flush({ erased: true, erasureEventId: 'erase-1' });
    await settle();
    TestBed.tick();

    const audit = http.expectOne(req => req.url.endsWith('/events/erase-1/payload'));
    expect(audit.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    audit.flush({
      targetEventIds: ['evt-1'],
      targets: [{ eventId: 'evt-1', payloadHash: 'sha256:abc' }],
      actorId: 'prof-1',
      reason: 'CREDENTIAL_EXPOSURE',
      erasedAt: '2026-01-01T00:00:00Z',
    });
    await settle();

    expect(service.auditValue?.actorId).toBe('prof-1');
    expect(service.auditValue?.reason).toBe('CREDENTIAL_EXPOSURE');
    http.expectNone(req => req.url.includes('/payload'));
  });

  it('never reads the audit for a normal payload', async () => {
    selectAttempt();
    service.selectDetailEvent('intento-1', 'evt-1');
    TestBed.tick();
    http.expectOne(req => req.url.endsWith('/events/evt-1/payload')).flush({ path: 'Main.java' });
    await settle();
    TestBed.tick();

    expect(service.auditValue).toBeUndefined();
    http.expectNone(req => req.url.includes('/payload'));
  });

  it('does not read the audit for a marker whose erasure event id is unusable', async () => {
    selectAttempt();
    service.selectDetailEvent('intento-1', 'evt-1');
    TestBed.tick();
    http
      .expectOne(req => req.url.endsWith('/events/evt-1/payload'))
      .flush({ erased: true, erasureEventId: 42 });
    await settle();
    TestBed.tick();

    expect(service.auditValue).toBeUndefined();
    http.expectNone(req => req.url.includes('/payload'));
  });

  it('re-issues the payload read on reloadDetail, with no audit without a marker', async () => {
    selectAttempt();
    service.selectDetailEvent('intento-1', 'evt-1');
    TestBed.tick();
    http.expectOne(req => req.url.endsWith('/events/evt-1/payload')).flush({ path: 'Main.java' });
    await settle();

    service.reloadDetail();
    TestBed.tick();

    http.expectOne(req => req.url.endsWith('/events/evt-1/payload')).flush({ path: 'Main.java' });
    await settle();

    http.expectNone(req => req.url.includes('/payload'));
  });

  it('reloads the payload and the audit of an erased event', async () => {
    selectAttempt();
    service.selectDetailEvent('intento-1', 'evt-1');
    TestBed.tick();
    http
      .expectOne(req => req.url.endsWith('/events/evt-1/payload'))
      .flush({ erased: true, erasureEventId: 'erase-1' });
    await settle();
    TestBed.tick();
    http.expectOne(req => req.url.endsWith('/events/erase-1/payload')).flush({ actorId: 'prof-1' });
    await settle();

    service.reloadDetail();
    TestBed.tick();

    http
      .expectOne(req => req.url.endsWith('/events/evt-1/payload'))
      .flush({ erased: true, erasureEventId: 'erase-1' });
    await settle();
    TestBed.tick();

    const audits = http.match(req => req.url.endsWith('/events/erase-1/payload'));
    expect(audits.length).toBe(1);
    audits.forEach(request => request.flush({ actorId: 'prof-1' }));
    await settle();
  });
  it('reads one event by id, and the output of a command inside a UTC range of one day', () => {
    const events: (string | undefined)[] = [];
    service.readEvent('a1', 'e-cmd').subscribe(item => events.push(item?.eventId));
    const one = http.expectOne(request => request.url.endsWith('/attempts/a1/evidence/timeline'));
    expect(one.request.params.get('event_id')).toBe('e-cmd');
    expect(one.request.params.get('limit')).toBe('1');
    one.flush({ items: [{ event_id: 'e-cmd', type: 'PTY_COMMAND' }], next_cursor: null });

    service
      .readCommandOutput('a1', {
        eventId: 'e-cmd',
        type: 'PTY_COMMAND',
        serverTs: '2026-11-19T20:43:00Z',
      } as TimelineItem)
      .subscribe(item => events.push(item?.eventId));
    const output = http.expectOne(request =>
      request.url.endsWith('/attempts/a1/evidence/timeline'),
    );
    expect(output.request.params.get('type')).toBe('PTY_OUTPUT');
    expect(output.request.params.get('from_ts')).toBe('2026-11-19T20:43:00.000Z');
    expect(output.request.params.get('to_ts')).toBe('2026-11-20T20:43:00.000Z');
    output.flush({ items: [{ event_id: 'e-out', type: 'PTY_OUTPUT' }], next_cursor: null });
    http
      .expectOne(request => request.url.endsWith('/attempts/a1/evidence/events/e-out/payload'))
      .flush({ commandEventId: 'e-cmd', chunk: 'ok' });

    expect(events).toEqual(['e-cmd', 'e-out']);
  });

  it('does not take the output of the next command for a command that printed nothing', () => {
    const results: (string | undefined)[] = [];
    service
      .readCommandOutput('a1', {
        eventId: 'e-quiet',
        type: 'PTY_COMMAND',
        serverTs: '2026-11-19T20:43:00Z',
      } as TimelineItem)
      .subscribe(item => results.push(item?.eventId));
    http
      .expectOne(request => request.url.endsWith('/attempts/a1/evidence/timeline'))
      .flush({ items: [{ event_id: 'e-next-out', type: 'PTY_OUTPUT' }], next_cursor: null });
    http
      .expectOne(request => request.url.endsWith('/attempts/a1/evidence/events/e-next-out/payload'))
      .flush({ commandEventId: 'e-next-cmd', chunk: 'not mine' });

    expect(results).toEqual([undefined]);
  });
});
