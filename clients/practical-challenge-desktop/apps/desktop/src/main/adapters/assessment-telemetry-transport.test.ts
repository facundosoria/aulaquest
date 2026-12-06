import { describe, expect, it, vi } from 'vitest';

import type { TelemetryBatch } from '@tpi/core';
import { AssessmentTelemetryTransport } from './assessment-telemetry-transport';

const bodyOf = (init: RequestInit | undefined): string =>
  typeof init?.body === 'string' ? init.body : '';

/** A well formed receipt, as the backend answers an accepted batch. */
const receipt = (): Record<string, unknown> => ({
  batch_id: 'b2f65174-4a0a-4ce6-9f46-97a9b7f25101',
  accepted_first_seq: 1,
  accepted_last_seq: 1,
  next_expected_seq: 2,
  server_ts: '2026-10-03T12:31:01.000Z',
  server_hash: '2'.repeat(64),
  session_state: 'ACTIVE',
  heartbeat_interval_sec: 20,
  skew_ms: 0,
  verdicts: [],
});

const batch: TelemetryBatch = {
  body: {
    batchId: 'b2f65174-4a0a-4ce6-9f46-97a9b7f25101',
    sessionId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a102',
    stream: 'CLIENT',
    firstSeq: 1,
    lastSeq: 1,
    events: [],
    prevReceiptHash: '0'.repeat(64),
    clientSentAt: '2026-10-03T12:31:00.000Z',
    keyId: 'key-1',
    batchHash: '1'.repeat(64),
    signature: 'signature',
  },
};

describe('AssessmentTelemetryTransport', () => {
  it('sends the signed batch to the private route with the session token in headers', async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      Response.json({
        batch_id: batch.body.batchId,
        accepted_first_seq: 1,
        accepted_last_seq: 1,
        next_expected_seq: 2,
        server_ts: '2026-10-03T12:31:01.000Z',
        server_hash: '2'.repeat(64),
        session_state: 'ACTIVE',
        heartbeat_interval_sec: 20,
        skew_ms: 0,
        verdicts: [],
      }),
    );
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example/',
      getSessionToken: () => Promise.resolve('secret-token'),
      contractVersion: '1.1',
      fetch: fetchMock,
      requestId: () => 'request-1',
    });

    const receipt = await transport.sendBatch(batch);
    const call = fetchMock.mock.calls.at(0);
    if (call === undefined) throw new Error('Expected an HTTP request');
    const [url, init] = call;
    if (typeof url !== 'string') throw new Error('Expected a string URL');

    expect(url).toBe(
      'https://gateway.example/api/practical-challenge/assessment/sessions/' +
        'd9428888-122b-4a3b-8b5a-55b1e3f6a102/batches',
    );
    expect(init?.method).toBe('POST');
    expect(new Headers(init?.headers).get('Authorization')).toBe('Bearer secret-token');
    expect(new Headers(init?.headers).get('X-Assessment-Contract')).toBe('1.1');
    expect(url).not.toContain('secret-token');
    expect(JSON.parse(bodyOf(init))).toEqual({
      batch_id: batch.body.batchId,
      session_id: batch.body.sessionId,
      stream: 'CLIENT',
      first_seq: 1,
      last_seq: 1,
      events: [],
      prev_receipt_hash: '0'.repeat(64),
      client_sent_at: batch.body.clientSentAt,
      key_id: batch.body.keyId,
      batch_hash: batch.body.batchHash,
      signature: batch.body.signature,
    });
    expect(receipt).toMatchObject({
      accepted: true,
      nextExpectedSeq: 2,
      serverHash: '2'.repeat(64),
    });
  });

  it('sends the session token verbatim as a Bearer authorization token', async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      Response.json({
        batch_id: batch.body.batchId,
        accepted_first_seq: 1,
        accepted_last_seq: 1,
        next_expected_seq: 2,
        server_ts: '2026-10-03T12:31:01.000Z',
        server_hash: '2'.repeat(64),
        session_state: 'ACTIVE',
        heartbeat_interval_sec: 20,
        skew_ms: 0,
        verdicts: [],
      }),
    );
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve('a.b.c'),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    await transport.sendBatch(batch);

    const init = fetchMock.mock.calls[0]?.[1];
    expect(new Headers(init?.headers).get('Authorization')).toBe('Bearer a.b.c');
  });

  it('snake-cases envelope fields but leaves signed payload data unchanged', async () => {
    const eventBatch: TelemetryBatch = {
      body: {
        ...batch.body,
        events: [
          {
            eventId: '0204e27b-27bc-4d8d-281d-fd0183c12d51',
            sessionId: batch.body.sessionId,
            stream: 'CLIENT',
            seq: 1,
            clientTs: '2026-10-03T12:30:45.123Z',
            type: 'PTY_COMMAND',
            typeVersion: 1,
            payload: { commandText: 'npm test' },
            payloadHash: 'a'.repeat(64),
            prevHash: '0'.repeat(64),
            hash: 'b'.repeat(64),
            source: 'AGENT',
          },
        ],
      },
    };
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      Response.json({
        batch_id: batch.body.batchId,
        accepted_first_seq: 1,
        accepted_last_seq: 1,
        next_expected_seq: 2,
        server_ts: '2026-10-03T12:31:01.000Z',
        server_hash: '2'.repeat(64),
        session_state: 'ACTIVE',
        heartbeat_interval_sec: 20,
        skew_ms: 0,
        verdicts: [],
      }),
    );
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve('secret-token'),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    await transport.sendBatch(eventBatch);
    const request = fetchMock.mock.calls[0]?.[1];
    if (request === undefined || typeof request.body !== 'string')
      throw new Error('Expected a body');
    const body = JSON.parse(request.body) as Record<string, unknown>;
    const events = body['events'] as Record<string, unknown>[];

    expect(events[0]).toMatchObject({
      event_id: '0204e27b-27bc-4d8d-281d-fd0183c12d51',
      session_id: batch.body.sessionId,
      client_ts: '2026-10-03T12:30:45.123Z',
      type_version: 1,
      payload_hash: 'a'.repeat(64),
      prev_hash: '0'.repeat(64),
      payload: { commandText: 'npm test' },
    });
    expect(events[0]).not.toHaveProperty('eventId');
  });

  it('returns contract errors and Retry-After without losing problem type', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(
        Response.json(
          { type: 'https://tpi.utn.frc/errors/rate-limited' },
          { status: 429, headers: { 'Retry-After': '15' } },
        ),
      );
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve('secret-token'),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    await expect(transport.sendBatch(batch)).resolves.toEqual({
      accepted: false,
      problemType: 'https://tpi.utn.frc/errors/rate-limited',
      status: 429,
      retryAfterSec: 15,
    });
  });

  it('preserves the server chain position required for an explicit resync', async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      Response.json(
        {
          type: 'https://tpi.utn.frc/errors/chain-break',
          last_accepted_seq: 1,
          last_accepted_hash: 'a'.repeat(64),
          last_receipt_hash: 'b'.repeat(64),
        },
        { status: 409 },
      ),
    );
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve('secret-token'),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    await expect(transport.sendBatch(batch)).resolves.toEqual({
      accepted: false,
      problemType: 'https://tpi.utn.frc/errors/chain-break',
      status: 409,
      lastAcceptedSeq: 1,
      lastAcceptedHash: 'a'.repeat(64),
      lastReceiptHash: 'b'.repeat(64),
    });
  });

  it('carries the HTTP status of a body-less rejection so a 4xx can be bounded', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(new Response('<html>payload too large</html>', { status: 413 }));
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve('secret-token'),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    await expect(transport.sendBatch(batch)).resolves.toEqual({
      accepted: false,
      problemType: 'about:blank',
      status: 413,
    });
  });

  it('does not make a request without a session token', async () => {
    const fetchMock = vi.fn<typeof fetch>();
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve(undefined),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    await expect(transport.sendBatch(batch)).resolves.toMatchObject({
      accepted: false,
      problemType: 'https://tpi.utn.frc/errors/session-revoked',
    });
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('uses the backend ping for its reachability probe', async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(new Response(null, { status: 204 }));
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve(undefined),
      contractVersion: '1.1',
      fetch: fetchMock,
      requestId: () => 'request-2',
    });

    await expect(transport.isReachable()).resolves.toBe(true);
    expect(fetchMock).toHaveBeenCalledWith(
      'https://gateway.example/api/practical-challenge/public/ping',
      expect.objectContaining({ headers: { 'X-Request-Id': 'request-2' } }),
    );
  });

  it('reports the backend as unreachable when the network is down', async () => {
    const fetchMock = vi.fn<typeof fetch>().mockRejectedValue(new Error('offline'));
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve('secret-token'),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    await expect(transport.isReachable()).resolves.toBe(false);
  });

  it('refuses a contract version that is not MAJOR.MINOR', () => {
    expect(
      () =>
        new AssessmentTelemetryTransport({
          apiGatewayUrl: 'https://gateway.example',
          getSessionToken: () => Promise.resolve('secret-token'),
          contractVersion: '1.2.3',
        }),
    ).toThrow(TypeError);
  });

  it('refuses a 2xx answer that is not a receipt', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(Response.json({ batch_id: batch.body.batchId }));
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve('secret-token'),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    await expect(transport.sendBatch(batch)).resolves.toEqual({
      accepted: false,
      problemType: 'https://tpi.utn.frc/errors/invalid-response',
      status: 200,
    });
  });

  it.each([
    ['a verdict that is not an object', ['nope']],
    ['a verdict without a code', [{ from_seq: 1, to_seq: 2 }]],
    ['a verdict with a fractional range', [{ code: 'OK', from_seq: 1.5, to_seq: 2 }]],
  ])('refuses a receipt with %s', async (_name, verdicts) => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(Response.json({ ...receipt(), verdicts }));
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve('secret-token'),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    await expect(transport.sendBatch(batch)).resolves.toMatchObject({
      accepted: false,
      problemType: 'https://tpi.utn.frc/errors/invalid-response',
    });
  });

  it('sends the workspace tree hash when the batch carries one, and omits it otherwise', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockImplementation(() => Promise.resolve(Response.json(receipt())));
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve('secret-token'),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    await transport.sendBatch({ body: { ...batch.body, treeHash: 'c'.repeat(64) } });
    const withTree = JSON.parse(bodyOf(fetchMock.mock.calls[0]?.[1])) as Record<string, unknown>;
    expect(withTree['tree_hash']).toBe('c'.repeat(64));

    await transport.sendBatch(batch);
    const withoutTree = JSON.parse(bodyOf(fetchMock.mock.calls[1]?.[1])) as Record<string, unknown>;
    expect(withoutTree).not.toHaveProperty('tree_hash');
  });

  it('does not make a request with an empty session token', async () => {
    const fetchMock = vi.fn<typeof fetch>();
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve(''),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    await expect(transport.sendBatch(batch)).resolves.toMatchObject({
      accepted: false,
      problemType: 'https://tpi.utn.frc/errors/session-revoked',
    });
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it.each([
    ['an array body', [1, 2, 3]],
    ['a body without a type', { detail: 'nope' }],
    ['a body whose type is not a string', { type: 42 }],
  ])('ignores a problem body with %s', async (_name, body) => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(Response.json(body, { status: 409 }));
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve('secret-token'),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    await expect(transport.sendBatch(batch)).resolves.toEqual({
      accepted: false,
      problemType: 'about:blank',
      status: 409,
    });
  });

  it.each([
    ['a negative sequence', { last_accepted_seq: -1 }],
    ['a fractional sequence', { last_accepted_seq: 1.5 }],
    ['an uppercase hash', { last_accepted_hash: 'A'.repeat(64) }],
    ['a short receipt hash', { last_receipt_hash: 'abc' }],
  ])('drops the resync field with %s', async (_name, extra) => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(
        Response.json(
          { type: 'https://tpi.utn.frc/errors/chain-break', ...extra },
          { status: 409 },
        ),
      );
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: 'https://gateway.example',
      getSessionToken: () => Promise.resolve('secret-token'),
      contractVersion: '1.1',
      fetch: fetchMock,
    });

    const answer = await transport.sendBatch(batch);

    expect(answer).toMatchObject({
      accepted: false,
      problemType: 'https://tpi.utn.frc/errors/chain-break',
    });
    expect(answer).not.toHaveProperty('lastAcceptedSeq');
    expect(answer).not.toHaveProperty('lastAcceptedHash');
    expect(answer).not.toHaveProperty('lastReceiptHash');
  });

  it('uses the global fetch when no implementation is injected', async () => {
    const globalFetch = vi.fn<typeof fetch>().mockResolvedValue(Response.json(receipt()));
    vi.stubGlobal('fetch', globalFetch);
    try {
      const transport = new AssessmentTelemetryTransport({
        apiGatewayUrl: 'https://gateway.example',
        getSessionToken: () => Promise.resolve('secret-token'),
        contractVersion: '1.1',
      });

      await transport.sendBatch(batch);

      expect(globalFetch).toHaveBeenCalledOnce();
    } finally {
      vi.unstubAllGlobals();
    }
  });
});
