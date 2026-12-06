import type { AddressInfo } from 'node:net';
import { afterEach, describe, expect, it } from 'vitest';
import { createHttpAiAssistant } from '../src/main/adapters/ai-assistant-http';
import { readFileSync } from 'node:fs';
import { AI_STUB_DEFAULT_PORT, createAiCompletionsStub } from './ai-completions-stub';

const servers: { close(): void }[] = [];
afterEach(() => {
  servers.splice(0).forEach((server) => {
    server.close();
  });
});

async function start() {
  const stub = createAiCompletionsStub();
  await new Promise<void>((resolve) => stub.listen(0, '127.0.0.1', resolve));
  servers.push(stub);
  const baseUrl = `http://127.0.0.1:${String((stub.address() as AddressInfo).port)}`;
  const api = createHttpAiAssistant({ baseUrl, token: () => Promise.resolve('tok') });
  return { baseUrl, api };
}

const body = (stream: boolean, extra: object[] = []) => ({
  model: 'tpi-assistant',
  stream,
  messages: [{ role: 'user' as const, content: 'hi' }, ...extra] as never,
});

describe('dev stub of /ai/completions', () => {
  it('does not default to the port of the mock server, so both can run together', () => {
    const mock = readFileSync(new URL('../../../mock-server/src/main.ts', import.meta.url), 'utf8');
    const mockPort = /MOCK_PORT'\] \?\? '(\d+)'/.exec(mock)?.[1];
    expect(mockPort).toBeDefined();
    expect(AI_STUB_DEFAULT_PORT).not.toBe(Number(mockPort));
  });

  it('answers a fixed JSON in phase 2 through the real HTTP adapter', async () => {
    const { api } = await start();
    const completion = await api.complete({ sessionId: 's1', stepId: 'step-1', body: body(false) });
    expect(completion.choices[0]?.message.content).toContain('entrySet()');
  });

  it('streams a tool_call and then a final text in phase 3', async () => {
    const { api } = await start();
    const first: string[] = [];
    await api.stream(
      { sessionId: 's1', stepId: 'step-2', turnId: 't1', body: body(true) },
      (event) => first.push(event.type),
      new AbortController().signal,
    );
    expect(first).toEqual(['text_delta', 'tool_call', 'usage', 'end']);
    const second: string[] = [];
    await api.stream(
      {
        sessionId: 's1',
        stepId: 'step-3',
        turnId: 't1',
        body: body(true, [{ role: 'tool', tool_call_id: 'call_1', content: 'file' }]),
      },
      (event) => second.push(event.type),
      new AbortController().signal,
    );
    expect(second).toEqual(['text_delta', 'usage', 'end']);
  });

  it('refuses a reused idempotency key with another body, and a missing token or contract', async () => {
    const { api, baseUrl } = await start();
    await api.complete({ sessionId: 's1', stepId: 'dup', body: body(false) });
    await expect(
      api.complete({
        sessionId: 's1',
        stepId: 'dup',
        body: { ...body(false), messages: [{ role: 'user', content: 'other' }] },
      }),
    ).rejects.toMatchObject({ code: 'conflict' });
    const url = `${baseUrl}/api/practical-challenge/assessment/sessions/s1/ai/completions`;
    expect((await fetch(url, { method: 'POST', body: '{}' })).status).toBe(400);
    expect(
      (
        await fetch(url, {
          method: 'POST',
          body: '{}',
          headers: { 'X-Assessment-Contract': '1.1' },
        })
      ).status,
    ).toBe(401);
    const cancel = await fetch(`${url}/dup/cancel`, {
      method: 'POST',
      headers: { 'X-Assessment-Contract': '1.1', Authorization: 'Bearer x' },
    });
    expect(cancel.status).toBe(202);
  });
});
