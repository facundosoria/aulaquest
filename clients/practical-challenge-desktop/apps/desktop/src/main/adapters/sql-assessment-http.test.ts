import { describe, expect, it, vi } from 'vitest';
import { createSqlAssessmentHttp } from './sql-assessment-http';
import { SqlAttemptHttpError } from './sql-http-error';

const BASE = 'https://gateway.example';

const view = {
  attempt_id: 'a1',
  challenge_id: 'c1',
  title: 'Joins',
  statement: 'Join them',
  kind: 'QUERY',
  schema: 'CREATE TABLE t (a INT)',
  visible_dataset: { id: 'visible', seed: 'INSERT INTO t VALUES (1)' },
  visible_tables: [],
  starter: '-- starter',
  answer_path: 'solution.sql',
  answer_source: 'GIT',
  status: 'IN_PROGRESS',
  deadline: null,
  submitted_at: null,
  limits: { max_script_chars: 10000, max_run_rows: 200, run_timeout_ms: 3000, runs_per_minute: 30 },
};

function client(fetchMock: typeof fetch, token: string | null = 'assessment-token') {
  return createSqlAssessmentHttp({
    baseUrl: BASE,
    sessionToken: () => Promise.resolve(token ?? undefined),
    fetch: fetchMock,
    newRequestId: () => 'request-1',
  });
}

describe('Practical SQL assessment HTTP adapter', () => {
  it('reads the exercise under the assessment namespace with the token of the session', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(new Response(JSON.stringify(view), { status: 200 }));

    const result = await client(fetchMock).view('a 1');

    expect(result.answer_path).toBe('solution.sql');
    const [url, init] = fetchMock.mock.calls[0] ?? [];
    expect(url).toBe(`${BASE}/api/practical-challenge/assessment/attempts/a%201/sql`);
    expect(init?.method).toBe('GET');
    expect(init?.headers).toMatchObject({
      Authorization: 'Bearer assessment-token',
      'X-Assessment-Contract': '1.1',
      'X-Request-Id': 'request-1',
    });
    expect(JSON.stringify(init?.headers)).not.toContain('X-User');
    expect(init?.redirect).toBe('error');
  });

  it('drops private members a server sent by mistake', async () => {
    const leaky = {
      ...view,
      reference: 'SELECT secret',
      hidden_datasets: [{ id: 'h1' }],
      sql: 'x',
    };
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(new Response(JSON.stringify(leaky), { status: 200 }));

    const result = await client(fetchMock).view('a1');

    expect(Object.keys(result)).not.toContain('reference');
    expect(Object.keys(result)).not.toContain('hidden_datasets');
    expect(Object.keys(result)).not.toContain('sql');
  });

  it('refuses a view that is not answered in Git', async () => {
    const inline = { ...view, answer_source: 'INLINE' };
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(new Response(JSON.stringify(inline), { status: 200 }));

    await expect(client(fetchMock).view('a1')).rejects.toMatchObject({ status: 0 });
  });

  it('sends the text of the editor to run and keeps NULLs and row order', async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          status: 'OK',
          columns: ['x'],
          rows: [[null], [2], [1]],
          row_count: 3,
          truncated: false,
          duration_ms: 4,
        }),
        { status: 200 },
      ),
    );

    const result = await client(fetchMock).run('a1', 'SELECT x');

    expect(result.status === 'OK' && result.rows).toEqual([[null], [2], [1]]);
    const [url, init] = fetchMock.mock.calls[0] ?? [];
    expect(url).toBe(`${BASE}/api/practical-challenge/assessment/attempts/a1/sql/run`);
    expect(init?.method).toBe('POST');
    expect(init?.body).toBe('{"sql":"SELECT x"}');
  });

  it('cancels with a 204 and keeps going when it is repeated', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockImplementation(() => Promise.resolve(new Response(null, { status: 204 })));

    await expect(client(fetchMock).cancel('a1')).resolves.toBeUndefined();
    await expect(client(fetchMock).cancel('a1')).resolves.toBeUndefined();

    expect(fetchMock.mock.calls[0]?.[0]).toBe(
      `${BASE}/api/practical-challenge/assessment/attempts/a1/sql/cancel`,
    );
  });

  it('fails closed without a session token and never calls the network', async () => {
    const fetchMock = vi.fn<typeof fetch>();

    await expect(client(fetchMock, null).view('a1')).rejects.toBeInstanceOf(SqlAttemptHttpError);
    await expect(client(fetchMock, '').run('a1', 'SELECT 1')).rejects.toMatchObject({ status: 0 });

    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('keeps the status and the Retry-After of a refusal', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(new Response(null, { status: 429, headers: { 'Retry-After': '12' } }))
      .mockResolvedValueOnce(new Response(null, { status: 503, headers: { 'Retry-After': '5' } }))
      .mockResolvedValueOnce(new Response(null, { status: 409 }))
      .mockResolvedValueOnce(new Response(null, { status: 403 }));
    const api = client(fetchMock);

    await expect(api.run('a1', 'SELECT 1')).rejects.toMatchObject({
      status: 429,
      retryAfterSeconds: 12,
    });
    await expect(api.run('a1', 'SELECT 1')).rejects.toMatchObject({
      status: 503,
      retryAfterSeconds: 5,
    });
    await expect(api.run('a1', 'SELECT 1')).rejects.toMatchObject({ status: 409 });
    await expect(api.view('a1')).rejects.toMatchObject({ status: 403 });
  });

  it('turns a network failure and a body over 2 MB into an unavailable service', async () => {
    const failing = vi.fn<typeof fetch>().mockRejectedValue(new Error('offline'));
    await expect(client(failing).view('a1')).rejects.toMatchObject({ status: 0 });

    const huge = vi
      .fn<typeof fetch>()
      .mockResolvedValue(new Response('x'.repeat(2 * 1024 * 1024 + 1)));
    await expect(client(huge).view('a1')).rejects.toMatchObject({ status: 0 });
  });

  it('waits more than the 3 s of the engine, because the queue is synchronous', async () => {
    const timeout = vi.spyOn(AbortSignal, 'timeout');
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(new Response(JSON.stringify(view), { status: 200 }));

    await client(fetchMock).view('a1');

    expect(timeout).toHaveBeenCalledWith(65_000);
    timeout.mockRestore();
  });
});
