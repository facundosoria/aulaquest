import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { StudentAttemptService } from './student-attempt.service';
import { IntegrityTelemetryService } from './integrity-telemetry.service';

describe('IntegrityTelemetryService', () => {
  const sendTelemetry = vi.fn();
  let service: IntegrityTelemetryService;

  beforeEach(() => {
    // The 10 s batch timer starts with the service, so the fake clock has to exist before it does.
    vi.useFakeTimers();
    sendTelemetry.mockReset();
    sendTelemetry.mockReturnValue(new Subject());
    TestBed.configureTestingModule({
      providers: [
        IntegrityTelemetryService,
        { provide: StudentAttemptService, useValue: { sendTelemetry } },
      ],
    });
    service = TestBed.inject(IntegrityTelemetryService);
    service.start('attempt-1', () => 77);
  });

  afterEach(() => {
    service?.stop();
    vi.useRealTimers();
  });

  it('assigns increasing sequence numbers and sends at 200 events', () => {
    for (let index = 0; index < 200; index++) service.record('WINDOW_BLUR');
    expect(sendTelemetry).toHaveBeenCalledOnce();
    const events = sendTelemetry.mock.calls[0][1] as { seq: number; itemVersionId: number }[];
    expect(events).toHaveLength(200);
    expect(events[0].seq).toBe(0);
    expect(events[199].seq).toBe(199);
    expect(events[0].itemVersionId).toBe(77);
  });

  it('keeps a 10 second batch queued and retries the same seq after 429 Retry-After', () => {
    const first = new Subject<{ accepted: number }>();
    const second = new Subject<{ accepted: number }>();
    sendTelemetry.mockReturnValueOnce(first).mockReturnValueOnce(second);
    service.record('WINDOW_BLUR');
    vi.advanceTimersByTime(10_000);
    first.error(
      new HttpErrorResponse({ status: 429, headers: new HttpHeaders({ 'Retry-After': '3' }) }),
    );
    vi.advanceTimersByTime(2999);
    expect(sendTelemetry).toHaveBeenCalledOnce();
    vi.advanceTimersByTime(1);
    expect(sendTelemetry).toHaveBeenCalledTimes(2);
    expect(sendTelemetry.mock.calls[1][1]).toEqual(sendTelemetry.mock.calls[0][1]);
    second.next({ accepted: 1 });
    expect(service.pending()).toHaveLength(0);
  });

  it('retries the same batch after a network error', () => {
    const first = new Subject<{ accepted: number }>();
    const second = new Subject<{ accepted: number }>();
    sendTelemetry.mockReturnValueOnce(first).mockReturnValueOnce(second);
    service.record('WINDOW_BLUR');
    service.flush();
    first.error(new HttpErrorResponse({ status: 0 }));
    vi.advanceTimersByTime(1000);
    expect(sendTelemetry).toHaveBeenCalledTimes(2);
    expect(sendTelemetry.mock.calls[1][1]).toEqual(sendTelemetry.mock.calls[0][1]);
    second.next({ accepted: 1 });
  });

  it.each([500, 502, 503, 504, 401])(
    'keeps the batch on %i and retries it with a growing backoff',
    status => {
      const answers = [0, 1, 2].map(() => new Subject<{ accepted: number }>());
      answers.forEach(answer => sendTelemetry.mockReturnValueOnce(answer));
      service.record('WINDOW_BLUR');
      service.flush();
      answers[0].error(new HttpErrorResponse({ status }));
      expect(service.pending()).toHaveLength(1);

      vi.advanceTimersByTime(1000);
      expect(sendTelemetry).toHaveBeenCalledTimes(2);
      answers[1].error(new HttpErrorResponse({ status }));
      vi.advanceTimersByTime(1999);
      expect(sendTelemetry).toHaveBeenCalledTimes(2);
      vi.advanceTimersByTime(1);
      expect(sendTelemetry).toHaveBeenCalledTimes(3);
      expect(sendTelemetry.mock.calls[2][1]).toEqual(sendTelemetry.mock.calls[0][1]);
      answers[2].next({ accepted: 1 });
      expect(service.pending()).toHaveLength(0);
    },
  );

  it('caps the backoff at 30 seconds while the network stays down', () => {
    sendTelemetry.mockImplementation(() => {
      const answer = new Subject<{ accepted: number }>();
      queueMicrotask(() => answer.error(new HttpErrorResponse({ status: 0 })));
      return answer;
    });
    service.record('WINDOW_BLUR');
    service.flush();
    return Promise.resolve().then(async () => {
      // 1 + 2 + 4 + 8 + 16 s, then one try every 30 s: 10 minutes offline are ~25 requests, not 600.
      for (let elapsed = 0; elapsed < 600; elapsed++) {
        await vi.advanceTimersByTimeAsync(1000);
      }
      expect(sendTelemetry.mock.calls.length).toBeLessThan(30);
      expect(service.pending()).toHaveLength(1);
    });
  });

  it('does not send the batch again before the Retry-After has passed', () => {
    const first = new Subject<{ accepted: number }>();
    const second = new Subject<{ accepted: number }>();
    sendTelemetry.mockReturnValueOnce(first).mockReturnValueOnce(second);
    service.record('WINDOW_BLUR');
    service.flush();
    first.error(
      new HttpErrorResponse({ status: 429, headers: new HttpHeaders({ 'Retry-After': '30' }) }),
    );

    vi.advanceTimersByTime(25_000);
    expect(sendTelemetry).toHaveBeenCalledOnce();
    vi.advanceTimersByTime(5000);
    expect(sendTelemetry).toHaveBeenCalledTimes(2);
  });

  it('waits the default for a 429 that reached it as an ApiError, which has no headers', () => {
    const first = new Subject<{ accepted: number }>();
    sendTelemetry.mockReturnValueOnce(first).mockReturnValue(new Subject());
    service.record('WINDOW_BLUR');
    service.flush();
    first.error(new ApiError({ status: 429 } as ProblemDetails, null));

    vi.advanceTimersByTime(4999);
    expect(sendTelemetry).toHaveBeenCalledOnce();
    vi.advanceTimersByTime(1);
    expect(sendTelemetry).toHaveBeenCalledTimes(2);
  });

  it.each([403, 413, 422])('discards a batch the back will never accept on %i', status => {
    const response = new Subject<{ accepted: number }>();
    sendTelemetry.mockReturnValue(response);
    service.record('WINDOW_BLUR');
    service.flush();
    response.error(new HttpErrorResponse({ status }));
    expect(service.pending()).toHaveLength(0);
  });

  it.each([400, 404, 409])('discards a rejected batch on %i without retry', status => {
    const response = new Subject<{ accepted: number }>();
    sendTelemetry.mockReturnValue(response);
    service.record('WINDOW_BLUR');
    service.flush();
    response.error(new HttpErrorResponse({ status }));
    expect(service.pending()).toHaveLength(0);
  });

  it.each(['copy', 'cut'] as const)(
    'recognizes selected text from a response field after %s',
    action => {
      const field = document.createElement('textarea');
      field.value = 'texto propio para mover';
      document.body.append(field);
      field.setSelectionRange('texto propio '.length, field.value.length);
      field.dispatchEvent(new Event(action, { bubbles: true }));

      expect(service.wasCopied('para mover')).toBe(true);
      expect(service.wasCopied('texto diferente')).toBe(false);
      field.remove();
    },
  );

  it('stops listening for copied text when the attempt stops', () => {
    const field = document.createElement('textarea');
    field.value = 'texto seleccionado';
    document.body.append(field);
    field.setSelectionRange(0, field.value.length);
    service.stop();
    service.start('attempt-1', () => 77);
    service.stop();
    field.dispatchEvent(new Event('cut', { bubbles: true }));

    expect(service.wasCopied('texto seleccionado')).toBe(false);
    field.remove();
  });

  it('splits a large exit queue by size into valid snake_case bodies, keeping every event', async () => {
    const sendBeacon = vi.fn().mockReturnValue(true);
    vi.stubGlobal('navigator', { sendBeacon });
    for (let index = 0; index < 8; index++) {
      service.record('ANSWER_SNAPSHOT', { text: 'x'.repeat(9000) });
    }
    service.flushOnExit();

    const blobs = sendBeacon.mock.calls.map(([, blob]) => blob as Blob);
    expect(blobs.length).toBeGreaterThan(1);
    const seqs: number[] = [];
    for (const blob of blobs) {
      expect(blob.size).toBeLessThanOrEqual(60_000);
      const body = JSON.parse(await blob.text()) as {
        events: { seq: number; client_ts: string }[];
      };
      expect(body.events[0].client_ts).toBeTruthy();
      seqs.push(...body.events.map(event => event.seq));
    }
    // The sequence survives in sessionStorage between specs, so it is checked relative to its start.
    expect(seqs).toEqual(Array.from({ length: 8 }, (_, index) => seqs[0] + index));
    expect(service.pending()).toHaveLength(0);
    vi.unstubAllGlobals();
  });

  it('ignores the late answer of a send that belongs to the previous attempt', () => {
    const late = new Subject<{ accepted: number }>();
    sendTelemetry.mockReturnValueOnce(late).mockReturnValue(new Subject());
    service.record('WINDOW_BLUR');
    service.flush();
    service.start('attempt-2', () => 5);
    service.record('WINDOW_FOCUS');
    const queued = service.pending().map(event => event.seq);

    late.next({ accepted: 1 });
    late.error(new HttpErrorResponse({ status: 0 }));
    vi.advanceTimersByTime(5000);

    expect(late.observed).toBe(false);
    expect(service.pending().map(event => event.seq)).toEqual(queued);
    expect(sendTelemetry).toHaveBeenCalledOnce();
  });

  it('cuts a normal send by bytes so it never goes over what the back accepts', () => {
    for (let index = 0; index < 100; index++) {
      service.record('ANSWER_SNAPSHOT', { text: 'x'.repeat(10_000) });
    }
    sendTelemetry.mockReturnValue(new Subject());
    service.flush();

    const events = sendTelemetry.mock.calls[0][1] as unknown[];
    expect(events.length).toBeLessThan(100);
    expect(new Blob([JSON.stringify({ events })]).size).toBeLessThan(256 * 1024);
  });

  it('drain sends everything queued and completes once the back answers', () => {
    const answer = new Subject<{ accepted: number }>();
    sendTelemetry.mockReturnValue(answer);
    service.record('WINDOW_BLUR');
    let done = false;
    service.drain().subscribe({ complete: () => (done = true) });

    expect(done).toBe(false);
    answer.next({ accepted: 1 });
    answer.complete();
    expect(done).toBe(true);
    expect(service.pending()).toHaveLength(0);
  });

  it('drain falls back to the exit send for what the back did not confirm, before it completes', () => {
    const sendBeacon = vi.fn().mockReturnValue(true);
    vi.stubGlobal('navigator', { sendBeacon });
    const slow = new Subject<{ accepted: number }>();
    sendTelemetry.mockReturnValueOnce(slow);
    service.record('WINDOW_BLUR');
    const order: string[] = [];
    sendBeacon.mockImplementation(() => {
      order.push('beacon');
      return true;
    });
    service.drain().subscribe({ complete: () => order.push('complete') });

    vi.advanceTimersByTime(3000);
    expect(order).toEqual(['beacon', 'complete']);
    expect(service.pending()).toHaveLength(0);

    const failing = new Subject<{ accepted: number }>();
    sendTelemetry.mockReturnValueOnce(failing);
    service.record('WINDOW_FOCUS');
    order.length = 0;
    service.drain().subscribe({ complete: () => order.push('complete') });
    failing.error(new HttpErrorResponse({ status: 503 }));
    expect(order).toEqual(['beacon', 'complete']);
    vi.unstubAllGlobals();
  });

  it('drain does not hold the delivery when the back is down or slow', () => {
    sendTelemetry.mockReturnValueOnce(new Subject());
    service.record('WINDOW_BLUR');
    let done = false;
    service.drain().subscribe({ complete: () => (done = true) });
    vi.advanceTimersByTime(3000);
    expect(done).toBe(true);

    const failing = new Subject<{ accepted: number }>();
    sendTelemetry.mockReturnValueOnce(failing);
    let failedDone = false;
    service.drain().subscribe({ complete: () => (failedDone = true) });
    failing.error(new HttpErrorResponse({ status: 503 }));
    expect(failedDone).toBe(true);
    expect(service.pending()).toHaveLength(1);
  });

  it('keeps the normal flush out of the way while a delivery drains, and resumes after', () => {
    const normal = new Subject<{ accepted: number }>();
    const draining = new Subject<{ accepted: number }>();
    sendTelemetry.mockReturnValueOnce(normal).mockReturnValueOnce(draining);
    service.record('WINDOW_BLUR');
    service.flush();
    expect(sendTelemetry).toHaveBeenCalledTimes(1);

    let done = false;
    service.drain().subscribe({ complete: () => (done = true) });
    // The send in flight gave way: the drain carries the same event, and nothing else is sent.
    expect(normal.observed).toBe(false);
    expect(sendTelemetry).toHaveBeenCalledTimes(2);
    expect(sendTelemetry.mock.calls[1][1]).toEqual(sendTelemetry.mock.calls[0][1]);

    service.record('WINDOW_FOCUS');
    service.flush();
    vi.advanceTimersByTime(2000);
    expect(sendTelemetry).toHaveBeenCalledTimes(2);

    draining.next({ accepted: 1 });
    draining.complete();
    expect(done).toBe(true);
    expect(service.pending().map(event => event.type)).toEqual(['WINDOW_FOCUS']);

    sendTelemetry.mockReturnValueOnce(new Subject());
    service.flush();
    expect(sendTelemetry).toHaveBeenCalledTimes(3);
  });

  describe('exit fallback with fetch', () => {
    afterEach(() => vi.unstubAllGlobals());

    it('keeps the events until fetch confirms them', async () => {
      const answer = Promise.resolve({ ok: true, status: 202 });
      const fetchStub = vi.fn().mockReturnValue(answer);
      vi.stubGlobal('navigator', { sendBeacon: vi.fn().mockReturnValue(false) });
      vi.stubGlobal('fetch', fetchStub);
      service.record('PASTE', { length: 3, internal: false });
      service.flushOnExit();
      service.flushOnExit();

      // Still queued while the answer is awaited, and not sent a second time.
      expect(fetchStub).toHaveBeenCalledOnce();
      expect(service.pending()).toHaveLength(1);
      await vi.advanceTimersByTimeAsync(0);
      expect(service.pending()).toHaveLength(0);
    });

    it('keeps the events for the next try when fetch fails', async () => {
      const fetchStub = vi
        .fn()
        .mockRejectedValueOnce(new TypeError('offline'))
        .mockResolvedValueOnce({ ok: false, status: 503 });
      vi.stubGlobal('navigator', { sendBeacon: vi.fn().mockReturnValue(false) });
      vi.stubGlobal('fetch', fetchStub);
      service.record('PASTE', { length: 3, internal: false });

      service.flushOnExit();
      await vi.advanceTimersByTimeAsync(0);
      expect(service.pending()).toHaveLength(1);

      service.flushOnExit();
      await vi.advanceTimersByTimeAsync(0);
      expect(fetchStub).toHaveBeenCalledTimes(2);
      expect(service.pending()).toHaveLength(1);
    });
  });

  it('uses a JSON beacon for pending events on pagehide', () => {
    const sendBeacon = vi.fn().mockReturnValue(true);
    vi.stubGlobal('navigator', { sendBeacon });
    service.record('PASTE', { length: 10, internal: false });
    window.dispatchEvent(new Event('pagehide'));
    expect(sendBeacon).toHaveBeenCalledOnce();
    const body = sendBeacon.mock.calls[0][1] as Blob;
    expect(body.type).toBe('application/json');
    expect(service.pending()).toHaveLength(0);
    vi.unstubAllGlobals();
  });
});
