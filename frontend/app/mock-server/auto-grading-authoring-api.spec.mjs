import assert from 'node:assert/strict';
import { test } from 'node:test';
import express from 'express';

import { registerPracticalAuthoringMock } from './practical-authoring-api.mjs';

async function withMock(run) {
  const app = express();
  app.use(express.json());
  registerPracticalAuthoringMock(app, { requireSession: () => true });
  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  try {
    await run(`http://127.0.0.1:${server.address().port}/api`);
  } finally {
    server.close();
  }
}

const json = (method, body) => ({
  method,
  headers: { 'content-type': 'application/json' },
  body: JSON.stringify(body),
});

test('demo-auto-grading is READY with private test classes and a grading.yml', () =>
  withMock(async api => {
    const base = `${api}/practical-challenge/challenges/demo-auto-grading`;
    assert.equal((await (await fetch(base)).json()).provisioning_status, 'READY');
    const files = await (await fetch(`${base}/template/files`)).json();
    const paths = files.map(file => file.path);
    assert.ok(paths.includes('tests/grading.yml'));
    assert.ok(paths.includes('tests/src/test/java/ar/edu/utn/graph/CyclesTest.java'));
  }));

test('the target assignment defaults, is assigned and is cleared', () =>
  withMock(async api => {
    const scope = {
      tests_repo: 'mock-org/challenge-demo-auto-grading-template',
      tests_path: 'tests',
    };
    const url = `${api}/sandbox/grading/targets/assignment`;
    const query = `?tests_repo=${scope.tests_repo}&tests_path=${scope.tests_path}`;

    const initial = await (await fetch(url + query)).json();
    assert.equal(initial.assigned_target_id, null);
    assert.equal(initial.effective_target_id, 1);
    assert.equal(initial.available_targets.length, 2);

    const assigned = await (await fetch(url, json('PUT', { ...scope, target_id: 2 }))).json();
    assert.equal(assigned.assigned_target_id, 2);
    assert.equal(assigned.effective_target_id, 2);

    const cleared = await (await fetch(url, json('PUT', { ...scope, target_id: null }))).json();
    assert.equal(cleared.assigned_target_id, null);

    assert.equal((await fetch(url, json('PUT', { ...scope, target_id: 99 }))).status, 400);
    assert.equal((await fetch(url)).status, 400);
  }));

test('grading config validation accepts a text and rejects an empty body', () =>
  withMock(async api => {
    const url = `${api}/sandbox/grading/config/validate`;
    assert.equal(
      (await fetch(url, json('POST', { grading_config: 'schemaVersion: 1' }))).status,
      200,
    );
    assert.equal((await fetch(url, json('POST', {}))).status, 400);
  }));

test('the profiles list carries card types and execution limits', () =>
  withMock(async api => {
    const { profiles } = await (await fetch(`${api}/sandbox/grading/profiles`)).json();
    assert.equal(profiles[0].id, 'java21-junit');
    assert.deepEqual(
      profiles[0].card_types.map(type => type.id),
      ['class', 'methods'],
    );
    assert.equal(profiles[0].limits.default_timeout_sec, 20);
  }));
