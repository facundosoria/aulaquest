import assert from 'node:assert/strict';
import { test } from 'node:test';
import { createLlmFixture } from './llm-fixture.mjs';

test('contract fixture validates delivery, authentication, replay and unavailable responses without retaining references', async () => {
  const marker = 'synthetic-private-reference';
  const server = createLlmFixture(marker);
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  const headers = { 'Content-Type': 'application/json', 'X-Service-Id': 'practical-challenge-service',
    'X-Service-Scopes': 'llm.tutor.interact', 'Idempotency-Key': 'request-1' };
  const body = { attempt_id: 'attempt', challenge_id: 'challenge', course_cohort_id: 'cohort', learner_id: 'student',
    message: 'An invariant?', risk_level: 'low', expected_solution: marker };
  const send = (payload = body, extra = headers) => fetch(base + '/api/llm/tutor/interactions', {
    method: 'POST', headers: extra, body: JSON.stringify(payload) });
  try {
    assert.equal((await send(body, {})).status, 401);
    assert.equal((await send({ ...body, message: '' })).status, 422);
    const first = await (await send()).json();
    assert.ok(!JSON.stringify(first).includes(marker));
    assert.deepEqual(await (await send()).json(), first);
    assert.deepEqual(await (await send({ ...body, expected_solution: 'not fingerprinted' })).json(), first);
    assert.equal((await send({ ...body, message: 'changed' })).status, 422);
    const continued = await (await send({ ...body, conversacion_id: first.conversacion_id },
      { ...headers, 'Idempotency-Key': 'continuation' })).json();
    assert.equal(continued.conversacion_id, first.conversacion_id);
    assert.equal((await send({ ...body, message: 'optional reference case', expected_solution: null },
      { ...headers, 'Idempotency-Key': 'request-2' })).status, 200);
    await fetch(base + '/unavailable', { method: 'POST' });
    assert.equal((await (await send(body, { ...headers, 'Idempotency-Key': 'request-3' })).json()).state, 'unavailable');
    assert.equal((await (await send(body, { ...headers, 'Idempotency-Key': 'request-3' })).json()).state, 'unavailable');
    const state = await (await fetch(base + '/state')).json();
    assert.equal(state.calls, 4);
    assert.equal(state.boundCalls, 3);
    assert.equal(state.optionalCalls, 1);
    assert.equal(state.invalidReference, false);
    assert.ok(!JSON.stringify(state).includes(marker));
    await send({ ...body, expected_solution: 'wrong' }, { ...headers, 'Idempotency-Key': 'request-4' });
    assert.equal((await (await fetch(base + '/state')).json()).invalidReference, true);
  } finally {
    server.closeAllConnections();
    await new Promise(resolve => server.close(resolve));
  }
});

test('pending duplicates return conflict; quota releases the key and completed outcomes replay', async () => {
  const server = createLlmFixture('reference');
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  const headers = { 'Content-Type': 'application/json', 'X-Service-Id': 'practical-challenge-service',
    'X-Service-Scopes': 'llm.tutor.interact', 'Idempotency-Key': 'held-key' };
  const body = { attempt_id: 'attempt', challenge_id: 'challenge', course_cohort_id: 'cohort',
    learner_id: 'student', message: 'Help', risk_level: 'low', expected_solution: 'reference' };
  const send = (key = 'held-key', message = 'Help') => fetch(base + '/api/llm/tutor/interactions', {
    method: 'POST', headers: { ...headers, 'Idempotency-Key': key }, body: JSON.stringify({ ...body, message }) });
  const control = path => fetch(base + path, { method: 'POST' });
  const state = () => fetch(base + '/state').then(response => response.json());
  try {
    await control('/hold');
    const first = send();
    for (let attempt = 0; (await state()).waiting !== 1; attempt++) {
      assert.ok(attempt < 100, 'Fixture did not hold the request');
      await new Promise(resolve => setTimeout(resolve, 10));
    }
    assert.equal((await send()).status, 409);
    assert.equal((await send('held-key', 'different')).status, 422);
    assert.equal((await state()).calls, 1);
    await control('/release');
    assert.deepEqual(await (await first).json(), await (await send()).json());
    await control('/failure');
    assert.equal((await send('failure-key')).status, 503);
    await control('/recover');
    assert.equal((await send('failure-key')).status, 200);
    assert.equal((await send('new-question')).status, 200);
    await control('/quota');
    const quota = await send('quota-key');
    assert.equal(quota.status, 429); assert.equal(quota.headers.get('retry-after'), '7');
    await control('/recover');
    const replay = await send('quota-key');
    assert.equal(replay.status, 200); assert.equal(replay.headers.get('retry-after'), null);
    assert.equal((await state()).calls, 5);
  } finally {
    await control('/release');
    server.closeAllConnections();
    await new Promise(resolve => server.close(resolve));
  }
});

test('conversation opening validates delivery and replays by idempotency key without touching interactions', async () => {
  const server = createLlmFixture('reference');
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  const headers = { 'Content-Type': 'application/json', 'X-Service-Id': 'practical-challenge-service',
    'X-Service-Scopes': 'llm.tutor.interact', 'Idempotency-Key': 'chat-1' };
  const body = { course_cohort_id: 'cohort', learner_id: 'student', challenge_id: 'challenge', titulo: 'Inheritance' };
  const open = (payload = body, extra = headers) => fetch(base + '/api/llm/tutor/conversations', {
    method: 'POST', headers: extra, body: JSON.stringify(payload) });
  try {
    assert.equal((await open(body, {})).status, 401);
    const { 'Idempotency-Key': ignored, ...withoutKey } = headers;
    assert.equal((await open(body, withoutKey)).status, 400);
    assert.equal((await open({ ...body, titulo: '' })).status, 422);
    const created = await open();
    assert.equal(created.status, 201);
    const first = await created.json();
    assert.ok(first.id && first.welcome_message);
    assert.deepEqual(await (await open()).json(), first);
    assert.equal((await open({ ...body, titulo: 'Other' })).status, 422);
    const other = await (await open(body, { ...headers, 'Idempotency-Key': 'chat-2' })).json();
    assert.notEqual(other.id, first.id);
    const state = await (await fetch(base + '/state')).json();
    assert.equal(state.conversations, 2);
    assert.equal(state.calls, 0);
  } finally {
    server.closeAllConnections();
    await new Promise(resolve => server.close(resolve));
  }
});
