import assert from 'node:assert/strict';
import { once } from 'node:events';
import { test } from 'node:test';
import express from 'express';

import {
  createAiConsumptionApi,
  loadDataset,
  registerAiConsumptionMock,
} from './ai-consumption-api.mjs';

test('serves the courses tab with one aggregate row per cohort and a global total', async t => {
  t.mock.method(console, 'log', () => {});
  const app = express();
  registerAiConsumptionMock(app, { requireSession: () => ({ role: 'ADMIN' }) });
  const server = app.listen(0, '127.0.0.1');
  t.after(() => new Promise(resolve => server.close(resolve)));
  await once(server, 'listening');

  const url = 'http://127.0.0.1:' + server.address().port + '/api/llm/admin/consumption/courses';
  const result = await fetch(url + '?size=1&sort=course,asc');
  assert.equal(result.status, 200);
  const first = await result.json();
  assert.deepEqual(first.page, { number: 0, size: 1, total_items: 2, total_pages: 2 });
  assert.equal(first.items.length, 1);
  assert.equal(first.items[0].consumed_usd, '3.8000');
  assert.equal(first.items[0].remaining_usd, '1.7000');
  assert.equal('user_id' in first.items[0], false);

  const reply = await fetch(url + '?page=1&size=1&sort=course,asc');
  assert.equal(reply.status, 200);
  const second = await reply.json();
  assert.equal(second.page.total_items, 2);
  assert.notEqual(second.items[0].course_cohort_id, first.items[0].course_cohort_id);
});

test('filters professors by user and orders all matching rows before paginating', () => {
  const dataset = loadDataset();
  const original = dataset.users.find(row => row.role === 'PROFESSOR');
  const otherId = '00000000-0000-4000-8000-000000000003';
  dataset.users.push({ ...original, user_id: otherId });
  const names = new Map([
    [original.user_id, 'Zoe'],
    [otherId, 'Álvaro'],
  ]);
  const api = createAiConsumptionApi(dataset, { userName: id => names.get(id) });
  const filter = { role: 'PROFESSOR', size: '1' };
  assert.equal(api.users({ ...filter, sort: 'user,asc' }).items[0].user_id, otherId);
  assert.equal(api.users({ ...filter, sort: 'user,desc' }).items[0].user_id, original.user_id);

  const own = api.users({ ...filter, user_id: original.user_id, sort: 'consumed,asc' });
  assert.equal(own.page.total_items, 2);
  assert.equal(own.items[0].user_id, original.user_id);
  assert.equal(own.items[0].consumed_usd, '0.4600');
  assert.throws(() => api.users({ ...filter, sort: 'user,wrong' }), { status: 422 });
});
