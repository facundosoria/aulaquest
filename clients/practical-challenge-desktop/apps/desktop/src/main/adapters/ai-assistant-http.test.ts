import { describe, expect, it, vi } from 'vitest';
import type { AssistantCompletionRequest, AssistantStreamEvent } from '@tpi/core';
import { DEFAULT_TIMEOUT_MS, STREAM_TIMEOUT_MS, createHttpAiAssistant } from './ai-assistant-http';
import { AI_MAX_RESPONSE_BYTES } from './runner-protocol';

const request: AssistantCompletionRequest = {
  sessionId: 's 1',
  stepId: 'step-1',
  turnId: 'turn-1',
  body: { model: 'tpi-assistant', stream: false, messages: [{ role: 'user', content: 'hi' }] },
};

const completion = {
  id: 'step_7c9e',
  object: 'chat.completion',
  created: 1762650000,
  model: 'tpi-assistant',
  choices: [
    { index: 0, message: { role: 'assistant', content: 'Use entrySet()' }, finish_reason: 'stop' },
  ],
  usage: { prompt_tokens: 1, completion_tokens: 2, total_tokens: 3 },
};

const json = (status: number, body: unknown, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  });

function sse(parts: string[]): Response {
  const encoder = new TextEncoder();
  return new Response(
    new ReadableStream({
      start(controller) {
        for (const part of parts) controller.enqueue(encoder.encode(part));
        controller.close();
      },
    }),
    { status: 200, headers: { 'Content-Type': 'text/event-stream' } },
  );
}

function adapter(
  fetchImpl: typeof fetch,
  token: string | null = 'tok',
  extra: { endGraceMs?: number; timeoutMs?: number } = {},
) {
  return createHttpAiAssistant({
    baseUrl: 'https://gw.example',
    token: () => Promise.resolve(token ?? undefined),
    fetch: fetchImpl,
    newRequestId: () => 'req-1',
    ...extra,
  });
}

describe('HTTP AI assistant (contract 3.6)', () => {
  it('posts the body with the token, contract 1.1, request id and idempotency key', async () => {
    const fetchMock = vi.fn(() => Promise.resolve(json(200, completion)));
    await expect(
      adapter(fetchMock as unknown as typeof fetch).complete(request),
    ).resolves.toMatchObject({
      id: 'step_7c9e',
    });
    const [url, init] = fetchMock.mock.calls[0] as unknown as [string, RequestInit];
    expect(url).toBe(
      'https://gw.example/api/practical-challenge/assessment/sessions/s%201/ai/completions',
    );
    expect(init.method).toBe('POST');
    expect(init.redirect).toBe('error');
    expect(init.headers).toMatchObject({
      Authorization: 'Bearer tok',
      'X-Assessment-Contract': '1.1',
      'X-Request-Id': 'req-1',
      'Idempotency-Key': 'step-1',
      'X-AI-Turn-Id': 'turn-1',
    });
    expect(JSON.parse(init.body as string)).toEqual(request.body);
  });

  it('refuses without a token and never calls the network', async () => {
    const fetchMock = vi.fn();
    await expect(
      adapter(fetchMock as unknown as typeof fetch, null).complete(request),
    ).rejects.toMatchObject({
      code: 'session-ended',
    });
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it.each([
    [400, 'ai-stream-not-available', 'stream-not-available'],
    [403, 'ai-policy-denied', 'policy-denied'],
    [409, 'ai-idempotency-conflict', 'conflict'],
    [502, 'ai-upstream-error', 'upstream'],
    [500, undefined, 'unavailable'],
    // A missing session or step is not a passing failure: asking again cannot help.
    [404, undefined, 'session-ended'],
  ])('maps %i %s to %s', async (status, code, expected) => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(json(status, code === undefined ? {} : { code })),
    );
    await expect(
      adapter(fetchMock as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({
      code: expected,
    });
  });

  it('maps a policy denial for a turn at its cap to turn-limit', async () => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(json(403, { code: 'ai-policy-denied', params: { reason: 'TURN_CAP' } })),
    );
    await expect(
      adapter(fetchMock as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({ code: 'turn-limit' });
  });

  it.each([
    [
      'new too many messages',
      422,
      { code: 'VALIDATION_TOO_LONG', field: 'messages', params: { max: 200, count: 201 } },
    ],
    [
      'new too many characters',
      422,
      {
        code: 'VALIDATION_INVALID_VALUE',
        detail: 'supera el tamaño máximo',
        params: { max_chars: 200000, chars: 250000 },
      },
    ],
    [
      'deployed too many messages',
      422,
      {
        code: 'VALIDATION_INVALID_VALUE',
        detail: 'messages debe terminar en un mensaje del usuario o un resultado de tool',
        params: { max: 60 },
      },
    ],
    [
      'too many messages seen through a 502',
      502,
      { code: 'ai-upstream-error', detail: 'too many messages' },
    ],
  ])('maps %s to conversation-too-long', async (_name, status, body) => {
    const fetchMock = vi.fn(() => Promise.resolve(json(status, body)));
    await expect(
      adapter(fetchMock as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({ code: 'conversation-too-long' });
  });

  it('maps another 422 to request-rejected and keeps a plain 502 as upstream', async () => {
    const other = vi.fn(() =>
      Promise.resolve(json(422, { code: 'VALIDATION_INVALID_VALUE', detail: 'role no es válido' })),
    );
    await expect(adapter(other as unknown as typeof fetch).complete(request)).rejects.toMatchObject(
      { code: 'request-rejected' },
    );
    const upstream = vi.fn(() => Promise.resolve(json(502, { code: 'ai-upstream-error' })));
    await expect(
      adapter(upstream as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({ code: 'upstream' });
  });

  it('carries Retry-After on a quota rejection', async () => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(json(429, { code: 'ai-quota-exceeded' }, { 'Retry-After': '30' })),
    );
    await expect(
      adapter(fetchMock as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({
      code: 'quota-exceeded',
      retryAfterSec: 30,
    });
  });

  const abort = (): AbortSignal => new AbortController().signal;

  it('maps a 424 ai-student-key problem and carries next_turn_source', async () => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(
        json(424, {
          code: 'ai-student-key',
          params: { reason: 'STUDENT_KEY_QUOTA', next_turn_source: 'STUDENT_BACKUP' },
        }),
      ),
    );
    await expect(
      adapter(fetchMock as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({
      code: 'student-key-quota',
      detail: { nextTurnSource: 'STUDENT_BACKUP' },
    });
  });

  it('maps the token cap with used, cap and assistance, never as conflict', async () => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(
        json(409, {
          code: 'ai-token-cap-reached',
          params: { used_tokens: 1200, cap_tokens: 1000, assistance: 'ASSISTED' },
        }),
      ),
    );
    await expect(
      adapter(fetchMock as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({
      code: 'token-cap-reached',
      detail: { usedTokens: 1200, capTokens: 1000, assistance: 'ASSISTED' },
    });
  });

  it('discards params out of type', async () => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(
        json(409, {
          code: 'ai-token-cap-reached',
          params: {
            used_tokens: -1,
            cap_tokens: 1.5,
            assistance: 'OTHER',
            next_turn_source: 'WHATEVER',
          },
        }),
      ),
    );
    await expect(
      adapter(fetchMock as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({ code: 'token-cap-reached', detail: undefined });
  });

  it.each([
    ['FUNCTION_DISABLED', 'function-disabled'],
    ['FUNCTION_TEACHER_KEY_ONLY', 'function-teacher-key-only'],
    ['MODERATOR_UNAVAILABLE', 'function-moderator-unavailable'],
    ['ASSISTANT_CLASSIFIER_UNAVAILABLE', 'classifier-unavailable'],
    ['UNKNOWN', 'function-disabled'],
  ])('maps ai-function-unavailable %s to %s in JSON and SSE', async (reason, code) => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(json(409, { code: 'ai-function-unavailable', params: { reason } })),
    );
    await expect(
      adapter(fetchMock as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({ code });
    const streamed = vi.fn(() =>
      Promise.resolve(
        sse([
          `event: error\ndata: {"step_id":"a","status":409,"code":"ai-function-unavailable","params":{"reason":"${reason}"}}\n\n`,
        ]),
      ),
    );
    await expect(
      adapter(streamed as unknown as typeof fetch).stream(request, vi.fn(), abort()),
    ).rejects.toMatchObject({ code });
  });

  it('maps SSE error events with next_turn_source and cap data', async () => {
    const failed = vi.fn(() =>
      Promise.resolve(
        sse([
          'event: error\ndata: {"step_id":"a","status":424,"code":"ai-student-key","params":{"reason":"STUDENT_KEY_FAILED","next_turn_source":"SYSTEM"}}\n\n',
        ]),
      ),
    );
    await expect(
      adapter(failed as unknown as typeof fetch).stream(request, vi.fn(), abort()),
    ).rejects.toMatchObject({ code: 'student-key-failed', detail: { nextTurnSource: 'SYSTEM' } });
    const cap = vi.fn(() =>
      Promise.resolve(
        sse([
          'event: error\ndata: {"step_id":"a","status":409,"code":"ai-token-cap-reached","params":{"used_tokens":5,"cap_tokens":4,"assistance":"AGENT","next_turn_source":"NONE"}}\n\n',
        ]),
      ),
    );
    await expect(
      adapter(cap as unknown as typeof fetch).stream(request, vi.fn(), abort()),
    ).rejects.toMatchObject({
      code: 'token-cap-reached',
      detail: { nextTurnSource: 'NONE', usedTokens: 5, capTokens: 4, assistance: 'AGENT' },
    });
  });

  it('maps an unknown 424 to upstream and a 429 to the platform quota', async () => {
    const unknown = vi.fn(() => Promise.resolve(json(424, { code: 'algo-nuevo' })));
    await expect(
      adapter(unknown as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({ code: 'upstream' });
    const quota = vi.fn(() => Promise.resolve(json(429, {})));
    await expect(adapter(quota as unknown as typeof fetch).complete(request)).rejects.toMatchObject(
      { code: 'quota-exceeded' },
    );
  });

  it('turns an unknown SSE error into a typed error and delivers no end', async () => {
    const onEvent = vi.fn();
    const unknown = vi.fn(() =>
      Promise.resolve(
        sse([
          'event: error\ndata: {"step_id":"a","status":500,"code":"algo-raro"}\n\n',
          'event: end\ndata: {"step_id":"a","finish_reason":"stop"}\n\n',
        ]),
      ),
    );
    await expect(
      adapter(unknown as unknown as typeof fetch).stream(request, onEvent, abort()),
    ).rejects.toMatchObject({ name: 'AssistantError' });
    expect(onEvent).not.toHaveBeenCalled();
  });

  it('fails a stream that disconnects before its end event', async () => {
    const cut = vi.fn(() =>
      Promise.resolve(sse(['event: text_delta\ndata: {"step_id":"a","text":"hi"}\n\n'])),
    );
    await expect(
      adapter(cut as unknown as typeof fetch).stream(request, vi.fn(), abort()),
    ).rejects.toMatchObject({ code: 'unavailable' });
  });

  it('keeps an SSE error without a readable code as upstream', async () => {
    const plain = vi.fn(() => Promise.resolve(sse(['event: error\ndata: nope\n\n'])));
    await expect(
      adapter(plain as unknown as typeof fetch).stream(request, vi.fn(), abort()),
    ).rejects.toMatchObject({ code: 'upstream' });
    const noCode = vi.fn(() =>
      Promise.resolve(sse(['event: error\ndata: {"step_id":"a","params":{}}\n\n'])),
    );
    await expect(
      adapter(noCode as unknown as typeof fetch).stream(request, vi.fn(), abort()),
    ).rejects.toMatchObject({ code: 'upstream', detail: undefined });
  });

  it('waits 300 s for a phase 2 step, the same bound as the gateway SSE route', async () => {
    expect(DEFAULT_TIMEOUT_MS).toBe(300_000);
    expect(STREAM_TIMEOUT_MS).toBe(300_000);
    const timeout = vi.spyOn(AbortSignal, 'timeout');
    try {
      await adapter(vi.fn(() => Promise.resolve(json(200, completion)))).complete(request);
      expect(timeout).toHaveBeenLastCalledWith(DEFAULT_TIMEOUT_MS);
      await adapter(
        vi.fn(() =>
          Promise.resolve(sse(['event: end\ndata: {"step_id":"a","finish_reason":"stop"}\n\n'])),
        ),
      ).stream(request, () => {}, new AbortController().signal);
      expect(timeout).toHaveBeenLastCalledWith(STREAM_TIMEOUT_MS);
      // An explicit timeout still wins on both paths.
      await adapter(
        vi.fn(() => Promise.resolve(json(200, completion))),
        'tok',
        {
          timeoutMs: 1234,
        },
      ).complete(request);
      expect(timeout).toHaveBeenLastCalledWith(1234);
    } finally {
      timeout.mockRestore();
    }
  });

  it('maps network failures and invalid bodies', async () => {
    const down = vi.fn(() => Promise.reject(new TypeError('fetch failed')));
    await expect(adapter(down as unknown as typeof fetch).complete(request)).rejects.toMatchObject({
      code: 'unavailable',
    });
    const timeout = vi.fn(() =>
      Promise.reject(Object.assign(new Error('t'), { name: 'TimeoutError' })),
    );
    await expect(
      adapter(timeout as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({
      code: 'timeout',
    });
    const bad = vi.fn(() => Promise.resolve(json(200, { choices: [] })));
    await expect(adapter(bad as unknown as typeof fetch).complete(request)).rejects.toMatchObject({
      code: 'invalid-response',
    });
  });

  it('reads a phase 2 answer far above 64 KiB, up to the size the bridge can deliver', async () => {
    // An apply_patch answer: 300 KiB of arguments, well above the 64 KiB cap of the session API reader.
    const patch = 'x'.repeat(300 * 1024);
    const large = {
      ...completion,
      choices: [
        {
          index: 0,
          message: {
            role: 'assistant',
            content: null,
            tool_calls: [
              {
                id: 'call_1',
                type: 'function',
                function: { name: 'apply_patch', arguments: JSON.stringify({ patch }) },
              },
            ],
          },
          finish_reason: 'tool_calls',
        },
      ],
    };
    const fetchMock = vi.fn(() => Promise.resolve(json(200, large)));
    const answer = await adapter(fetchMock).complete(request);
    expect(answer.choices[0]?.message.tool_calls?.[0]?.function.arguments).toHaveLength(
      JSON.stringify({ patch }).length,
    );
  });

  it('fails a phase 2 answer above the limit as too large, declared or not', async () => {
    const huge = JSON.stringify({ ...completion, padding: 'x'.repeat(AI_MAX_RESPONSE_BYTES) });
    const streamed = vi.fn(() =>
      Promise.resolve(
        new Response(
          new ReadableStream({
            start(controller) {
              controller.enqueue(new TextEncoder().encode(huge));
              controller.close();
            },
          }),
          { status: 200 },
        ),
      ),
    );
    await expect(
      adapter(streamed as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({ code: 'too-large' });
    const declared = vi.fn(() =>
      Promise.resolve(
        new Response('{}', {
          status: 200,
          headers: { 'Content-Length': String(AI_MAX_RESPONSE_BYTES + 1) },
        }),
      ),
    );
    await expect(
      adapter(declared as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({ code: 'too-large' });
    const notJson = vi.fn(() => Promise.resolve(new Response('<html>', { status: 200 })));
    await expect(
      adapter(notJson as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({ code: 'invalid-response' });
  });

  it('aborts the HTTP call of a phase 2 step when its signal is aborted', async () => {
    let seen: AbortSignal | undefined;
    const fetchMock = vi.fn((_url: string, init: RequestInit) => {
      seen = init.signal ?? undefined;
      return new Promise<Response>((_resolve, reject) => {
        init.signal?.addEventListener('abort', () => {
          reject(Object.assign(new Error('aborted'), { name: 'AbortError' }));
        });
      });
    });
    const abort = new AbortController();
    const pending = adapter(fetchMock as unknown as typeof fetch).complete(request, abort.signal);
    await vi.waitFor(() => {
      expect(fetchMock).toHaveBeenCalled();
    });
    expect(seen?.aborted).toBe(false);
    abort.abort();
    await expect(pending).rejects.toMatchObject({ code: 'cancelled' });
    expect(seen?.aborted).toBe(true);
  });

  it('treats end as terminal: a peer that keeps the connection open is closed after a short grace', async () => {
    let cancelled = false;
    const encoder = new TextEncoder();
    const fetchMock = vi.fn(() =>
      Promise.resolve(
        new Response(
          new ReadableStream({
            start(controller) {
              controller.enqueue(
                encoder.encode(
                  'event: text_delta\ndata: {"step_id":"a","text":"done"}\n\n' +
                    'event: end\ndata: {"step_id":"a","finish_reason":"stop"}\n\n',
                ),
              );
              // Never closed: without the grace period this would wait for the 5 minute timeout.
            },
            cancel() {
              cancelled = true;
            },
          }),
          { status: 200, headers: { 'Content-Type': 'text/event-stream' } },
        ),
      ),
    );
    const events: AssistantStreamEvent[] = [];
    const started = Date.now();
    await adapter(fetchMock, 'tok', { endGraceMs: 30 }).stream(
      { ...request, body: { ...request.body, stream: true } },
      (event) => events.push(event),
      new AbortController().signal,
    );
    expect(Date.now() - started).toBeLessThan(2_000);
    expect(events.map((event) => event.type)).toEqual(['text_delta', 'end']);
    expect(cancelled).toBe(true);
  });

  it.each([
    ['ai-conversation-too-long', 'conversation-too-long'],
    ['ai-request-rejected', 'request-rejected'],
    ['something-else', 'upstream'],
    [undefined, 'upstream'],
  ])('classifies an SSE error event with code %s as %s', async (code, expected) => {
    const data = JSON.stringify({
      status: 422,
      code,
      message: 'x',
      params: { max: 200, count: 201 },
    });
    const fetchMock = vi.fn(() =>
      Promise.resolve(
        sse([
          `event: error\ndata: ${data}\n\n`,
          'event: end\ndata: {"step_id":"a","finish_reason":"error"}\n\n',
        ]),
      ),
    );
    await expect(
      adapter(fetchMock).stream(request, () => undefined, new AbortController().signal),
    ).rejects.toMatchObject({ code: expected });
  });

  it('maps the practical problem codes on a JSON step, even with a numeric max', async () => {
    for (const [code, expected] of [
      ['ai-conversation-too-long', 'conversation-too-long'],
      ['ai-request-rejected', 'request-rejected'],
    ] as const) {
      const fetchMock = vi.fn(() =>
        Promise.resolve(json(422, { code, type: code, params: { max: 200, count: 201 } })),
      );
      await expect(
        adapter(fetchMock as unknown as typeof fetch).complete(request),
      ).rejects.toMatchObject({ code: expected });
    }
  });

  it('ignores whatever follows the end event, even an error', async () => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(
        sse([
          'event: end\ndata: {"step_id":"a","finish_reason":"stop"}\n\n',
          'event: text_delta\ndata: {"step_id":"a","text":"late"}\n\n',
          'event: error\ndata: {}\n\n',
        ]),
      ),
    );
    const events: AssistantStreamEvent[] = [];
    await adapter(fetchMock).stream(
      request,
      (event) => events.push(event),
      new AbortController().signal,
    );
    expect(events).toEqual([{ type: 'end', stepId: 'a', finishReason: 'stop' }]);
  });

  it('reads a final end event terminated by a lone carriage return', async () => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(sse(['event: end\rdata: {"step_id":"a","finish_reason":"stop"}\r\r'])),
    );
    const events: AssistantStreamEvent[] = [];
    await adapter(fetchMock).stream(
      request,
      (event) => events.push(event),
      new AbortController().signal,
    );
    expect(events).toEqual([{ type: 'end', stepId: 'a', finishReason: 'stop' }]);
  });

  it('fails a stream above its total byte budget as too large', async () => {
    const delta = `event: text_delta\ndata: {"step_id":"a","text":"${'y'.repeat(200 * 1024)}"}\n\n`;
    const fetchMock = vi.fn(() => Promise.resolve(sse(Array.from({ length: 30 }, () => delta))));
    await expect(
      adapter(fetchMock as unknown as typeof fetch).stream(
        request,
        vi.fn(),
        new AbortController().signal,
      ),
    ).rejects.toMatchObject({ code: 'too-large' });
  });

  it('parses the SSE of phase 3 into ordered events and requires the end event', async () => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(
        sse([
          'event: text_delta\ndata: {"step_id":"a","text":"You can "}\n\nevent: tool_',
          'call\ndata: {"step_id":"a","tool_call":{"id":"c1","name":"apply_patch","arguments":"{}"},"allowed":true}\n\n',
          'event: mystery\ndata: {}\n\n',
          'event: usage\ndata: {"step_id":"a","prompt_tokens":8,"completion_tokens":9}\n\n',
          'event: end\ndata: {"step_id":"a","finish_reason":"tool_calls"}\n\n',
        ]),
      ),
    );
    const events: AssistantStreamEvent[] = [];
    await adapter(fetchMock).stream(
      { ...request, body: { ...request.body, stream: true } },
      (event) => events.push(event),
      new AbortController().signal,
    );
    expect(events).toEqual([
      { type: 'text_delta', stepId: 'a', text: 'You can ' },
      {
        type: 'tool_call',
        stepId: 'a',
        toolCall: { id: 'c1', name: 'apply_patch', arguments: '{}' },
        allowed: true,
      },
      { type: 'usage', stepId: 'a', promptTokens: 8, completionTokens: 9 },
      { type: 'end', stepId: 'a', finishReason: 'tool_calls' },
    ]);
    const init = (fetchMock.mock.calls[0] as unknown as [string, RequestInit])[1];
    expect(init.headers).toMatchObject({ Accept: 'text/event-stream' });
  });

  it('maps the turn budget denial of the attempt to its own failure', async () => {
    const fetchMock = vi.fn(() =>
      Promise.resolve(json(403, { code: 'ai-policy-denied', params: { reason: 'TURN_BUDGET' } })),
    );
    await expect(
      adapter(fetchMock as unknown as typeof fetch).complete(request),
    ).rejects.toMatchObject({ code: 'turn-budget' });
    // Any other reason (an old STEP_BUDGET included) keeps the generic denial.
    for (const reason of ['NEW_REASON', 'STEP_BUDGET']) {
      const unknown = vi.fn(() =>
        Promise.resolve(json(403, { code: 'ai-policy-denied', params: { reason } })),
      );
      await expect(
        adapter(unknown as unknown as typeof fetch).complete(request),
      ).rejects.toMatchObject({ code: 'policy-denied' });
    }
  });

  it('attaches the budget of the headers to a phase 2 answer, and nothing without them', async () => {
    const budgeted = vi.fn(() =>
      Promise.resolve(
        json(200, completion, {
          'X-AI-Budget-Turns-Used': '2',
          'X-AI-Budget-Turns-Max': '5',
          'X-AI-Budget-Steps-Used': '120',
        }),
      ),
    );
    await expect(
      adapter(budgeted as unknown as typeof fetch).complete(request),
    ).resolves.toMatchObject({
      budget: { turnsUsed: 2, turnsMax: 5, stepsUsed: 120 },
    });
    const plain = vi.fn(() => Promise.resolve(json(200, completion)));
    const answer = await adapter(plain).complete(request);
    expect(answer).not.toHaveProperty('budget');
  });

  it('emits the budget of the headers before the events of a stream', async () => {
    const fetchMock = vi.fn(() => {
      const response = sse(['event: end\ndata: {"step_id":"a","finish_reason":"stop"}\n\n']);
      response.headers.set('X-AI-Budget-Turns-Used', '1');
      response.headers.set('X-AI-Budget-Steps-Used', '3');
      return Promise.resolve(response);
    });
    const events: AssistantStreamEvent[] = [];
    await adapter(fetchMock).stream(
      { ...request, body: { ...request.body, stream: true } },
      (event) => events.push(event),
      new AbortController().signal,
    );
    expect(events).toEqual([
      { type: 'budget', budget: { turnsUsed: 1, turnsMax: null, stepsUsed: 3 } },
      { type: 'end', stepId: 'a', finishReason: 'stop' },
    ]);
  });

  it('treats a stream that closes without end as interrupted, and an error event as upstream', async () => {
    const cut = vi.fn(() =>
      Promise.resolve(sse(['event: text_delta\ndata: {"step_id":"a","text":"x"}\n\n'])),
    );
    await expect(
      adapter(cut as unknown as typeof fetch).stream(
        request,
        vi.fn(),
        new AbortController().signal,
      ),
    ).rejects.toMatchObject({ code: 'unavailable' });
    const failed = vi.fn(() => Promise.resolve(sse(['event: error\ndata: {}\n\n'])));
    await expect(
      adapter(failed as unknown as typeof fetch).stream(
        request,
        vi.fn(),
        new AbortController().signal,
      ),
    ).rejects.toMatchObject({ code: 'upstream' });
    const garbage = vi.fn(() => Promise.resolve(sse(['event: end\ndata: nope\n\n'])));
    await expect(
      adapter(garbage as unknown as typeof fetch).stream(
        request,
        vi.fn(),
        new AbortController().signal,
      ),
    ).rejects.toMatchObject({ code: 'invalid-response' });
  });

  it('posts the cancel to the step and never throws', async () => {
    const fetchMock = vi.fn(() => Promise.resolve(new Response(null, { status: 202 })));
    await adapter(fetchMock).cancel('s1', 'step-1');
    expect((fetchMock.mock.calls[0] as unknown as [string])[0]).toBe(
      'https://gw.example/api/practical-challenge/assessment/sessions/s1/ai/completions/step-1/cancel',
    );
    const down = vi.fn(() => Promise.reject(new Error('x')));
    await expect(
      adapter(down as unknown as typeof fetch).cancel('s1', 'step-1'),
    ).resolves.toBeUndefined();
    await expect(
      adapter(down as unknown as typeof fetch, null).cancel('s1', 'x'),
    ).resolves.toBeUndefined();
  });
});
