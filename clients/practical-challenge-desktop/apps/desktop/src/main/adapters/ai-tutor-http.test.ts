import { describe, expect, it, vi } from 'vitest';
import { TutorError } from '@tpi/core';
import { createHttpAiTutor } from './ai-tutor-http';

const request = {
  sessionId: 'session-1',
  clientRequestId: 'request-1',
  message: 'How do I start?',
};
const response = {
  message: 'What have you tried?',
  state: 'completed',
  conversation_id: 'conversation-1',
};

describe('HTTP assessment tutor', () => {
  it('distinguishes a recoverable result from a closed session without exposing remote details', async () => {
    const transport = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          type: 'https://tpi.utn.frc/errors/tutor-result-uncertain',
          detail: 'private provider details',
        }),
        { status: 409 },
      ),
    );
    const tutor = createHttpAiTutor({
      baseUrl: 'https://gateway.test',
      token: () => Promise.resolve('token'),
      fetch: transport,
    });
    await expect(tutor.ask(request)).rejects.toMatchObject({ code: 'result-uncertain' });
    expect(transport).toHaveBeenCalledTimes(1);
  });
  it('sends the session token verbatim as a Bearer authorization token', async () => {
    const transport = vi
      .fn<typeof fetch>()
      .mockImplementation(() => Promise.resolve(new Response(JSON.stringify(response))));
    const tutor = createHttpAiTutor({
      baseUrl: 'https://gateway.test',
      token: () => Promise.resolve('a.b.c'),
      fetch: transport,
    });

    await tutor.ask(request);

    const init = transport.mock.calls[0]?.[1];
    expect(new Headers(init?.headers).get('Authorization')).toBe('Bearer a.b.c');
  });

  it('reads the current token for each send and preserves the client request id', async () => {
    const transport = vi
      .fn<typeof fetch>()
      .mockImplementation(() => Promise.resolve(new Response(JSON.stringify(response))));
    const token = vi.fn().mockResolvedValueOnce('old-token').mockResolvedValueOnce('renewed-token');
    const tutor = createHttpAiTutor({ baseUrl: 'https://gateway.test', token, fetch: transport });
    expect(await tutor.ask(request)).toEqual({
      message: response.message,
      state: response.state,
      conversationId: 'conversation-1',
    });
    await tutor.ask(request);
    expect(transport.mock.calls[0]?.[0]).toBe(
      'https://gateway.test/api/practical-challenge/assessment/sessions/session-1/ai/messages',
    );
    expect(transport.mock.calls[0]?.[1]).toMatchObject({
      redirect: 'error',
      headers: { Authorization: 'Bearer old-token', 'X-Assessment-Contract': '1.1' },
      body: JSON.stringify({
        content: request.message,
        client_request_id: request.clientRequestId,
      }),
    });
    expect(transport.mock.calls[1]?.[1]?.headers).toMatchObject({
      Authorization: 'Bearer renewed-token',
    });
  });

  it.each([
    [401, 'session-ended'],
    [403, 'denied'],
    [409, 'session-ended'],
    [429, 'rate-limited'],
    [502, 'unavailable'],
    [504, 'timeout'],
  ])('maps status %s safely without exposing the response', async (status, code) => {
    const transport = vi
      .fn<typeof fetch>()
      .mockResolvedValue(
        new Response('private error', { status: status, headers: { 'Retry-After': '30' } }),
      );
    const tutor = createHttpAiTutor({
      baseUrl: 'https://gateway.test',
      token: () => Promise.resolve('token'),
      fetch: transport,
    });
    await expect(tutor.ask(request)).rejects.toMatchObject({ code, retryAfterSec: 30 });
    expect(transport).toHaveBeenCalledTimes(1);
  });

  it('maps 403 TUTOR_DISABLED problem detail to disabled TutorError', async () => {
    const transport = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          status: 403,
          code: 'TUTOR_DISABLED',
          message: 'The AI tutor is not enabled for this attempt',
        }),
        { status: 403, headers: { 'Content-Type': 'application/json' } },
      ),
    );
    const tutor = createHttpAiTutor({
      baseUrl: 'https://gateway.test',
      token: () => Promise.resolve('token'),
      fetch: transport,
    });

    await expect(tutor.ask(request)).rejects.toMatchObject({
      code: 'disabled',
      message: 'Este desafío no tiene tutor habilitado.',
    });
  });

  it('maps 403 with errorCode TUTOR_DISABLED to disabled TutorError', async () => {
    const transport = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          status: 403,
          errorCode: 'TUTOR_DISABLED',
        }),
        { status: 403, headers: { 'Content-Type': 'application/json' } },
      ),
    );
    const tutor = createHttpAiTutor({
      baseUrl: 'https://gateway.test',
      token: () => Promise.resolve('token'),
      fetch: transport,
    });

    await expect(tutor.ask(request)).rejects.toMatchObject({
      code: 'disabled',
      message: 'Este desafío no tiene tutor habilitado.',
    });
  });

  it('maps 403 with another error code to denied TutorError', async () => {
    const transport = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          status: 403,
          code: 'FORBIDDEN',
        }),
        { status: 403, headers: { 'Content-Type': 'application/json' } },
      ),
    );
    const tutor = createHttpAiTutor({
      baseUrl: 'https://gateway.test',
      token: () => Promise.resolve('token'),
      fetch: transport,
    });

    await expect(tutor.ask(request)).rejects.toMatchObject({
      code: 'denied',
    });
  });

  it('does not send a question without a session token', async () => {
    const transport = vi.fn<typeof fetch>();
    const tutor = createHttpAiTutor({
      baseUrl: 'https://gateway.test',
      token: () => Promise.resolve(undefined),
      fetch: transport,
    });
    await expect(tutor.ask(request)).rejects.toEqual(new TutorError('session-ended'));
    expect(transport).not.toHaveBeenCalled();
  });

  it('rejects an invalid response and maps network timeouts', async () => {
    const transport = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(new Response('{}'))
      .mockRejectedValueOnce(new DOMException('private', 'TimeoutError'))
      .mockRejectedValueOnce(new Error('private'));
    const tutor = createHttpAiTutor({
      baseUrl: 'https://gateway.test',
      token: () => Promise.resolve('token'),
      fetch: transport,
    });
    await expect(tutor.ask(request)).rejects.toMatchObject({ code: 'invalid-response' });
    await expect(tutor.ask(request)).rejects.toMatchObject({ code: 'timeout' });
    await expect(tutor.ask(request)).rejects.toMatchObject({ code: 'unavailable' });
  });
});

describe('HTTP tutor conversation opening', () => {
  const open = (transport: typeof fetch) =>
    createHttpAiTutor({
      baseUrl: 'https://gateway.test',
      token: () => Promise.resolve('a.b.c'),
      fetch: transport,
    }).openConversation('session/1');

  it('posts an empty body to the conversation endpoint with the session token', async () => {
    const transport = vi
      .fn<typeof fetch>()
      .mockImplementation(() =>
        Promise.resolve(
          new Response(JSON.stringify({ conversation_id: 'c-1', welcome_message: 'Hi\nthere' })),
        ),
      );
    await expect(open(transport)).resolves.toEqual({
      conversationId: 'c-1',
      welcomeMessage: 'Hi\nthere',
    });
    const [url, init] = transport.mock.calls[0] ?? [];
    expect(url).toBe(
      'https://gateway.test/api/practical-challenge/assessment/sessions/session%2F1/ai/conversation',
    );
    expect(init?.method).toBe('POST');
    expect(init?.body).toBeUndefined();
    expect(init?.redirect).toBe('error');
    expect(new Headers(init?.headers).get('Authorization')).toBe('Bearer a.b.c');
  });

  it('accepts a response with both fields absent', async () => {
    const transport = vi
      .fn<typeof fetch>()
      .mockImplementation(() => Promise.resolve(new Response('{}')));
    await expect(open(transport)).resolves.toEqual({
      conversationId: undefined,
      welcomeMessage: undefined,
    });
  });

  it.each([404, 500, 403])('rejects with a typed error on HTTP %i', async (status) => {
    const transport = vi
      .fn<typeof fetch>()
      .mockImplementation(() => Promise.resolve(new Response('{}', { status })));
    await expect(open(transport)).rejects.toBeInstanceOf(TutorError);
  });

  it('rejects an invalid payload and a transport failure', async () => {
    await expect(
      open(
        vi
          .fn<typeof fetch>()
          .mockImplementation(() =>
            Promise.resolve(new Response(JSON.stringify({ welcome_message: 5 }))),
          ),
      ),
    ).rejects.toMatchObject({ code: 'invalid-response' });
    await expect(
      open(vi.fn<typeof fetch>().mockRejectedValue(new TypeError('network'))),
    ).rejects.toMatchObject({ code: 'unavailable' });
  });

  it('rejects when the session token is gone', async () => {
    const tutor = createHttpAiTutor({
      baseUrl: 'https://gateway.test',
      token: () => Promise.resolve(undefined),
      fetch: vi.fn<typeof fetch>(),
    });
    await expect(tutor.openConversation('s')).rejects.toMatchObject({ code: 'session-ended' });
  });
});

describe('HTTP tutor material', () => {
  const tutorWith = (transport: typeof fetch) =>
    createHttpAiTutor({
      baseUrl: 'https://gateway.test',
      token: () => Promise.resolve('a.b.c'),
      fetch: transport,
    });

  it('lists the material of the session with a GET and the session token', async () => {
    const transport = vi.fn<typeof fetch>().mockImplementation(() =>
      Promise.resolve(
        new Response(
          JSON.stringify({
            items: [
              { id: 'doc-1', name: 'Unit 1 slides' },
              { id: 'doc-2', name: 'Lab guide' },
            ],
          }),
        ),
      ),
    );
    await expect(tutorWith(transport).listMaterials('session/1')).resolves.toEqual([
      { id: 'doc-1', name: 'Unit 1 slides' },
      { id: 'doc-2', name: 'Lab guide' },
    ]);
    const [url, init] = transport.mock.calls[0] ?? [];
    expect(url).toBe(
      'https://gateway.test/api/practical-challenge/assessment/sessions/session%2F1/ai/materials',
    );
    expect(init?.method).toBe('GET');
    expect(init?.body).toBeUndefined();
    expect(init?.redirect).toBe('error');
    expect(new Headers(init?.headers).get('Authorization')).toBe('Bearer a.b.c');
  });

  it('accepts an empty list', async () => {
    const transport = vi
      .fn<typeof fetch>()
      .mockImplementation(() => Promise.resolve(new Response('{"items":[]}')));
    await expect(tutorWith(transport).listMaterials('s')).resolves.toEqual([]);
  });

  it.each([403, 404, 502, 503])('rejects with a typed error on HTTP %i', async (status) => {
    const transport = vi
      .fn<typeof fetch>()
      .mockImplementation(() => Promise.resolve(new Response('{}', { status })));
    await expect(tutorWith(transport).listMaterials('s')).rejects.toBeInstanceOf(TutorError);
  });

  it('rejects an invalid payload, an oversized id and a transport failure', async () => {
    for (const body of [
      { items: 'x' },
      { items: [{ id: '', name: 'x' }] },
      { items: [{ id: 'a'.repeat(129), name: 'x' }] },
    ]) {
      await expect(
        tutorWith(
          vi
            .fn<typeof fetch>()
            .mockImplementation(() => Promise.resolve(new Response(JSON.stringify(body)))),
        ).listMaterials('s'),
      ).rejects.toMatchObject({ code: 'invalid-response' });
    }
    await expect(
      tutorWith(vi.fn<typeof fetch>().mockRejectedValue(new TypeError('network'))).listMaterials(
        's',
      ),
    ).rejects.toMatchObject({ code: 'unavailable' });
  });

  it('rejects when the session token is gone', async () => {
    const tutor = createHttpAiTutor({
      baseUrl: 'https://gateway.test',
      token: () => Promise.resolve(undefined),
      fetch: vi.fn<typeof fetch>(),
    });
    await expect(tutor.listMaterials('s')).rejects.toMatchObject({ code: 'session-ended' });
  });

  it('sends the chosen material as document_ids and omits the field otherwise', async () => {
    const transport = vi
      .fn<typeof fetch>()
      .mockImplementation(() => Promise.resolve(new Response(JSON.stringify(response))));
    const tutor = tutorWith(transport);
    await tutor.ask({ ...request, documentIds: ['doc-1', 'doc-2'] });
    await tutor.ask({ ...request, documentIds: [] });
    await tutor.ask(request);
    const bodies = transport.mock.calls.map(
      (call) => JSON.parse(call[1]?.body as string) as Record<string, unknown>,
    );
    expect(bodies[0]).toEqual({
      content: request.message,
      client_request_id: request.clientRequestId,
      document_ids: ['doc-1', 'doc-2'],
    });
    expect(bodies[1]).not.toHaveProperty('document_ids');
    expect(bodies[2]).not.toHaveProperty('document_ids');
  });

  it('tells an invalid selection (422) from an invalid message (400)', async () => {
    const answer = (status: number) =>
      tutorWith(
        vi
          .fn<typeof fetch>()
          .mockImplementation(() => Promise.resolve(new Response('{}', { status }))),
      ).ask(request);
    await expect(answer(422)).rejects.toMatchObject({ code: 'invalid-selection' });
    await expect(answer(400)).rejects.toMatchObject({ code: 'invalid-message' });
  });
});
