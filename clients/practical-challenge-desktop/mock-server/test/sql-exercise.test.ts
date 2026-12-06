import { fileURLToPath } from 'node:url';
import { afterEach, describe, expect, it } from 'vitest';
import {
  exchangeResponseFromWire,
  exchangeResponseSchema,
  sqlAssessmentPath,
  sqlGitAttemptViewSchema,
  sqlRunSchema,
} from '@tpi/contracts';
import { exerciseTargetOf } from '../../apps/desktop/src/main/exercise-target';
import { SQL_ATTEMPT_ID } from '../src/sql-exercise';
import {
  BASE,
  http,
  newRawDevice,
  PRIVATE_SESSIONS,
  SESSIONS,
  startMock,
  stopAllMocks,
} from './support';

afterEach(stopAllMocks);

async function pairSql() {
  const mock = await startMock({ stack: 'sql' });
  const device = newRawDevice();
  const { code } = mock.issuePairingCode(SQL_ATTEMPT_ID);
  const response = await http(mock, 'POST', SESSIONS, { body: device.exchangeBody(code) });
  return { mock, response };
}

describe('MOCK_STACK=sql', () => {
  it('answers the exchange like Practical does for an SQL attempt answered in Git', async () => {
    const { response } = await pairSql();
    expect(response.status).toBe(201);
    expect(response.json).toMatchObject({
      exercise_kind: 'SQL',
      answer_path: 'starter.sql',
      attempt_id: SQL_ATTEMPT_ID,
      stack: {
        toolchains: [],
        services: [],
        ports: [],
      },
    });
    const runner = (
      response.json?.['stack'] as
        | {
            runner_images?: { name: string; image: string }[];
          }
        | undefined
    )?.runner_images?.[0];
    expect(runner?.name).toBe('sql');
    expect(runner?.image).toMatch(/^ghcr\.io\/2026-p4-be\/sandbox-sql-h2@sha256:[0-9a-f]{64}$/);
    const parsed = exchangeResponseSchema.parse(exchangeResponseFromWire(response.json));
    expect(exerciseTargetOf(parsed)).toEqual({
      kind: 'sql',
      attemptId: SQL_ATTEMPT_ID,
      answerPath: 'starter.sql',
    });
  });

  it('serves the view, the server trial and the cancel of the attempt behind the session token', async () => {
    const { mock, response } = await pairSql();
    const token = String(response.json?.['session_token']);
    const headers = { Authorization: `Bearer ${token}` };
    const path = sqlAssessmentPath(SQL_ATTEMPT_ID);

    const view = await http(mock, 'GET', path, { headers });
    expect(view.status).toBe(200);
    const parsedView = sqlGitAttemptViewSchema.parse(view.json);
    expect(parsedView.answer_path).toBe('starter.sql');
    expect(parsedView.visible_tables[0]?.row_count).toBe(5);

    const run = await http(mock, 'POST', `${path}/run`, {
      headers,
      body: { sql: 'SELECT name, grade FROM students WHERE grade >= 7' },
    });
    expect(sqlRunSchema.parse(run.json).status).toBe('OK');
    const empty = await http(mock, 'POST', `${path}/run`, {
      headers,
      body: { sql: '--Write here' },
    });
    expect(sqlRunSchema.parse(empty.json).status).toBe('ERROR');

    expect((await http(mock, 'POST', `${path}/cancel`, { headers, body: {} })).status).toBe(204);
  });

  it('refuses the SQL routes without a session token', async () => {
    const { mock } = await pairSql();
    expect((await http(mock, 'GET', sqlAssessmentPath(SQL_ATTEMPT_ID))).status).toBe(401);
  });

  it('keeps the other modes free of SQL fields', async () => {
    const mock = await startMock();
    const { code } = mock.issuePairingCode();
    const response = await http(mock, 'POST', SESSIONS, {
      body: newRawDevice().exchangeBody(code),
    });
    expect(response.json).not.toHaveProperty('exercise_kind');
    expect(response.json).not.toHaveProperty('answer_path');
  });
});

describe('MOCK_STACK=sql with a repository fixture', () => {
  it('answers the Git challenge and serves info/refs of the seeded attempt repository', async () => {
    const mock = await startMock({
      stack: 'sql',
      repositoryFixtureDir: fileURLToPath(new URL('../fixtures/repository/sql', import.meta.url)),
    });
    const { code } = mock.issuePairingCode(SQL_ATTEMPT_ID);
    const paired = await http(mock, 'POST', SESSIONS, {
      body: newRawDevice().exchangeBody(code),
    });
    const headers = { Authorization: `Bearer ${String(paired.json?.['session_token'])}` };
    const sessionId = String(paired.json?.['session_id']);

    const challenge = await http(mock, 'POST', `${PRIVATE_SESSIONS}/${sessionId}/git/challenge`, {
      headers,
    });
    expect(challenge.status).toBe(200);
    expect(challenge.json).toHaveProperty('challenge_id');

    const refs = await http(
      mock,
      'GET',
      `${BASE}/assessment/git/${sessionId}/repo.git/info/refs?service=git-upload-pack`,
      { headers },
    );
    expect(refs.status).toBe(200);
    expect(refs.text).toContain('refs/heads/main');
  });
});
