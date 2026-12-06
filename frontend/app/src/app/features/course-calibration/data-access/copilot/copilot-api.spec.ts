import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  TestRequest,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import {
  caseConverterInterceptor,
  SKIP_CASE_CONVERSION,
} from '../../../../core/interceptors/case-converter.interceptor';
import { CopilotApi, newIdempotencyKey } from './copilot-api';
import { sessionView, turnView } from './copilot.testing';

const base = '/api/llm/courses/c%201/calibration-copilot';
const session = `${base}/sessions/s%201`;

describe('calibration copilot API (wire contract)', () => {
  let http: HttpTestingController;
  let api: CopilotApi;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    api = TestBed.inject(CopilotApi);
  });

  afterEach(() => http.verify());

  /** Every request of the copilot goes without the global toast and keeps its snake_case body. */
  const expectQuiet = (request: TestRequest | HttpRequest<unknown>): void => {
    const req = 'request' in request ? request.request : request;
    expect(req.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(req.context.get(SKIP_CASE_CONVERSION)).toBe(true);
  };

  it('creates a session in the course, with the challenge or null', () => {
    api.createSession('c 1', 'ch-1').subscribe();
    const create = http.expectOne(`${base}/sessions`);
    expect(create.request.method).toBe('POST');
    expect(create.request.body).toEqual({ challenge_id: 'ch-1' });
    expectQuiet(create);
    create.flush(sessionView());

    api.createSession('c 1', null).subscribe();
    expect(http.expectOne(`${base}/sessions`).request.body).toEqual({ challenge_id: null });
  });

  it('reads the active session with the challenge param, and without it for the whole course', () => {
    api.activeSession('c 1', 'ch-1').subscribe();
    const withChallenge = http.expectOne(request => request.url === `${base}/sessions/active`);
    expect(withChallenge.request.method).toBe('GET');
    expect(withChallenge.request.params.get('challenge_id')).toBe('ch-1');
    expectQuiet(withChallenge);
    withChallenge.flush(sessionView());

    api.activeSession('c 1', null).subscribe();
    const course = http.expectOne(request => request.url === `${base}/sessions/active`);
    expect(course.request.params.keys()).toEqual([]);
    course.flush(sessionView());
  });

  it('reads one session', () => {
    api.session('c 1', 's 1').subscribe();
    const read = http.expectOne(session);
    expect(read.request.method).toBe('GET');
    expectQuiet(read);
    read.flush(sessionView());
  });

  it('sends a turn with its Idempotency-Key and the revision the teacher saw', () => {
    api.sendTurn('c 1', 's 1', { text: 'Hola', revision: 7, focus: null }, 'key-1').subscribe();
    const send = http.expectOne(`${session}/turns`);
    expect(send.request.method).toBe('POST');
    expect(send.request.body).toEqual({ text: 'Hola', revision: 7, focus: null });
    expect(send.request.headers.get('Idempotency-Key')).toBe('key-1');
    expectQuiet(send);
    send.flush(turnView({ status: 'PENDING' }), { status: 202, statusText: 'Accepted' });
  });

  it('reads one turn', () => {
    api.turn('c 1', 's 1', 't 1').subscribe();
    const read = http.expectOne(`${session}/turns/t%201`);
    expect(read.request.method).toBe('GET');
    expectQuiet(read);
    read.flush({ turn: turnView(), session: null });
  });

  it('saves a draft edit with its Idempotency-Key and no model', () => {
    const patch = [{ op: 'set_case_note', case: 1, key: 'claridad', score: 20 } as const];
    api.patchDraft('c 1', 's 1', { revision: 7, patch }, 'key-2').subscribe();
    const edit = http.expectOne(`${session}/draft`);
    expect(edit.request.method).toBe('PATCH');
    expect(edit.request.body).toEqual({ revision: 7, patch });
    expect(edit.request.headers.get('Idempotency-Key')).toBe('key-2');
    expectQuiet(edit);
    edit.flush(sessionView());
  });

  it('goes to a stage with the revision', () => {
    api.goToStage('c 1', 's 1', 'FOCUS', 7).subscribe();
    const stage = http.expectOne(`${session}/stage`);
    expect(stage.request.method).toBe('POST');
    expect(stage.request.body).toEqual({ stage: 'FOCUS', revision: 7 });
    expectQuiet(stage);
    stage.flush(sessionView({ stage: 'FOCUS' }));
  });

  it('asks for the conversations to generate, one target vector each, with its Idempotency-Key', () => {
    api
      .generateCases(
        'c 1',
        's 1',
        {
          revision: 7,
          cases: [{ targets: { claridad: 80, autonomia: 30 } }],
        },
        'key-3',
      )
      .subscribe();
    const generate = http.expectOne(`${session}/cases:generate`);
    expect(generate.request.method).toBe('POST');
    expect(generate.request.body).toEqual({
      revision: 7,
      cases: [{ targets: { claridad: 80, autonomia: 30 } }],
    });
    expect(generate.request.headers.get('Idempotency-Key')).toBe('key-3');
    expectQuiet(generate);
    generate.flush(turnView({ status: 'PENDING' }), { status: 202, statusText: 'Accepted' });
  });

  it('rehearses one conversation by index, or all of them without one, with Idempotency-Key', () => {
    api.rehearse('c 1', 's 1', 7, 2, 'key-4').subscribe();
    const one = http.expectOne(`${session}/cases/2:rehearse`);
    expect(one.request.method).toBe('POST');
    expect(one.request.body).toEqual({ revision: 7 });
    expect(one.request.headers.get('Idempotency-Key')).toBe('key-4');
    expectQuiet(one);
    one.flush(turnView(), { status: 202, statusText: 'Accepted' });

    api.rehearse('c 1', 's 1', 7, undefined, 'key-5').subscribe();
    const all = http.expectOne(`${session}/cases:rehearse`);
    expect(all.request.method).toBe('POST');
    expect(all.request.body).toEqual({ revision: 7 });
    expect(all.request.headers.get('Idempotency-Key')).toBe('key-5');
    expectQuiet(all);
    all.flush(turnView(), { status: 202, statusText: 'Accepted' });
  });

  it('asks for the handoff with the revision', () => {
    api.handoff('c 1', 's 1', 7).subscribe({ error: () => undefined });
    const handoff = http.expectOne(`${session}/handoff`);
    expect(handoff.request.method).toBe('POST');
    expect(handoff.request.body).toEqual({ revision: 7 });
    expectQuiet(handoff);
    handoff.flush({ code: 'COPILOT_REVISION_CONFLICT' }, { status: 409, statusText: 'Conflict' });
  });

  it('answers the handoff with the id of the draft to review', () => {
    let draftId: string | undefined;
    api.handoff('c 1', 's 1', 7).subscribe(view => (draftId = view.calibration_draft_id));
    http.expectOne(`${session}/handoff`).flush({ calibration_draft_id: 'draft-7' });
    expect(draftId).toBe('draft-7');
  });

  it('abandons the session with a DELETE', () => {
    api.abandon('c 1', 's 1').subscribe();
    const abandon = http.expectOne(session);
    expect(abandon.request.method).toBe('DELETE');
    expectQuiet(abandon);
    abandon.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('skips the global error toast on every one of the eleven operations', () => {
    api.createSession('c 1', null).subscribe({ error: () => undefined });
    api.activeSession('c 1', null).subscribe({ error: () => undefined });
    api.session('c 1', 's 1').subscribe({ error: () => undefined });
    api
      .sendTurn('c 1', 's 1', { text: 'x', revision: 1, focus: null }, 'k')
      .subscribe({ error: () => undefined });
    api.turn('c 1', 's 1', 't 1').subscribe({ error: () => undefined });
    api
      .patchDraft('c 1', 's 1', { revision: 1, patch: [] }, 'k')
      .subscribe({ error: () => undefined });
    api.goToStage('c 1', 's 1', 'FOCUS', 1).subscribe({ error: () => undefined });
    api
      .generateCases('c 1', 's 1', { revision: 1, cases: [] }, 'k')
      .subscribe({ error: () => undefined });
    api.rehearse('c 1', 's 1', 1, undefined, 'k').subscribe({ error: () => undefined });
    api.handoff('c 1', 's 1', 1).subscribe({ error: () => undefined });
    api.abandon('c 1', 's 1').subscribe({ error: () => undefined });

    const requests = http.match(() => true);
    expect(requests).toHaveLength(11);
    for (const request of requests) {
      expectQuiet(request);
      request.flush({});
    }
  });

  it('makes a fresh Idempotency-Key for every message or edit', () => {
    const first = newIdempotencyKey();
    const second = newIdempotencyKey();
    expect(first).not.toBe(second);
    expect(first).toMatch(/^[0-9a-f-]{36}$/);
  });
});
