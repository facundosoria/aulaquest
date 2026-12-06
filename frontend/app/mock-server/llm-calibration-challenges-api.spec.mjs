import assert from 'node:assert/strict';
import { test } from 'node:test';
import express from 'express';

const { registerCalibrationChallengesMock, COURSE_CHALLENGES } =
  await import('./llm-calibration-challenges-api.mjs');
const { registerCalibrationCopilotMock } = await import('./llm-calibration-copilot-api.mjs');

/** Starts the challenges mock next to the copilot mock; `X-Actor` and `X-Role` pick the caller. */
async function start() {
  const app = express();
  app.use(express.json({ limit: '1mb' }));
  const requireSession = req => ({
    id: req.get('X-Actor') ?? 'teacher-1',
    role: req.get('X-Role') ?? 'PROFESSOR',
  });
  const problem = (res, status, code) => res.status(status).json({ status, code });
  const copilot = registerCalibrationCopilotMock(app, { requireSession });
  registerCalibrationChallengesMock(app, {
    requireSession,
    problem,
    hasActiveSession: copilot.hasActiveSession,
  });
  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  const origin = `http://127.0.0.1:${server.address().port}`;
  const call = async (method, path, { body, actor, role } = {}) => {
    const response = await fetch(`${origin}${path}`, {
      method,
      headers: {
        'content-type': 'application/json',
        'X-Actor': actor ?? 'teacher-1',
        ...(role ? { 'X-Role': role } : {}),
        ...(method === 'POST' ? { 'Idempotency-Key': crypto.randomUUID() } : {}),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    const text = await response.text();
    return { status: response.status, body: text ? JSON.parse(text) : null };
  };
  return { server, call };
}

const CHALLENGES = '/api/llm/courses/c1/calibration/challenges';

test('lists the four ways a challenge is graded, without a title (Roadmap names them)', async () => {
  const { server, call } = await start();
  try {
    const answer = await call('GET', CHALLENGES);
    assert.equal(answer.status, 200);
    const byId = Object.fromEntries(answer.body.challenges.map(item => [item.challenge_id, item]));
    assert.equal(byId['reto-hereda'].governing, 'INHERITS');
    assert.equal(byId['reto-propio'].governing, 'OWN');
    assert.equal(byId['reto-congelado'].governing, 'FROZEN');
    assert.ok(byId['reto-congelado'].frozen_at);
    assert.equal(byId['reto-curso-mas-nuevo'].course_calibration_newer, true);
    assert.equal(byId['reto-propio'].course_calibration_newer, false);
    for (const item of answer.body.challenges) {
      assert.equal('title' in item, false);
      assert.equal(item.copilot_session_active, false);
    }
    assert.equal(answer.body.challenges.length, COURSE_CHALLENGES.length);
  } finally {
    server.close();
  }
});

test('marks the challenge whose copilot session is open, only for the teacher who opened it', async () => {
  const { server, call } = await start();
  try {
    const created = await call('POST', '/api/llm/courses/c1/calibration-copilot/sessions', {
      body: { challenge_id: 'reto-propio' },
    });
    assert.equal(created.status, 201);

    const mine = await call('GET', CHALLENGES);
    const active = mine.body.challenges.filter(item => item.copilot_session_active);
    assert.deepEqual(
      active.map(item => item.challenge_id),
      ['reto-propio'],
    );

    const other = await call('GET', CHALLENGES, { actor: 'teacher-2' });
    assert.equal(
      other.body.challenges.some(item => item.copilot_session_active),
      false,
    );
    const otherCourse = await call('GET', '/api/llm/courses/c2/calibration/challenges');
    assert.equal(
      otherCourse.body.challenges.some(item => item.copilot_session_active),
      false,
    );
  } finally {
    server.close();
  }
});

test('answers 403 to whoever is not a teacher of the course', async () => {
  const { server, call } = await start();
  try {
    const answer = await call('GET', CHALLENGES, { role: 'STUDENT' });
    assert.equal(answer.status, 403);
    assert.equal(answer.body.code, 'forbidden');
  } finally {
    server.close();
  }
});

test('Roadmap names the challenges it knows and leaves one unnamed', async () => {
  const { server, call } = await start();
  try {
    const answer = await call('GET', '/api/roadmap/courses/c1/challenges');
    assert.equal(answer.status, 200);
    const ids = answer.body.data.map(item => item.challenge_id);
    assert.ok(ids.includes('reto-propio'));
    assert.equal(ids.includes('reto-sin-titulo'), false);
    assert.ok(answer.body.data.every(item => item.title));
  } finally {
    server.close();
  }
});
