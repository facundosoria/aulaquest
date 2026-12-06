import assert from 'node:assert/strict';
import { test } from 'node:test';
import express from 'express';

import { registerCsatKpiMock } from './csat-kpi-api.mjs';

const STATUSES = ['AVAILABLE', 'INSUFFICIENT_SAMPLE', 'AVAILABLE_AFTER_COURSE_CLOSE', 'NO_DATA'];

async function withMock(run) {
  const app = express();
  registerCsatKpiMock(app, {
    requireSession: (req, res) => {
      if (req.headers.cookie === 'session=1') return { id: 'admin' };
      res.sendStatus(401);
      return null;
    },
  });
  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  try {
    await run(`${base}/api/backoffice/reports/platform`, base);
  } finally {
    server.close();
  }
}

const getKpis = async url => (await fetch(url, { headers: { cookie: 'session=1' } })).json();

test('the platform KPIs need a session', async () => {
  await withMock(async url => {
    assert.equal((await fetch(url)).status, 401);
  });
});

test('answers the consolidated entry first and then one entry per course, in snake_case', async () => {
  await withMock(async url => {
    const kpis = await getKpis(url);
    assert.ok(Array.isArray(kpis));
    assert.equal(kpis[0].course_id, 'ALL');
    assert.ok(kpis.length > 1);
    for (const kpi of kpis) {
      assert.ok(STATUSES.includes(kpi.status), `unknown status ${kpi.status}`);
      for (const key of ['distribution', 'responses', 'satisfied_pct', 'insufficient_sample']) {
        assert.ok(key in kpi, `${key} is missing`);
      }
    }
  });
});

test('shows every state the screen knows, so none needs a real backend to be seen', async () => {
  await withMock(async url => {
    const [, ...courses] = await getKpis(url);
    const seen = new Set(courses.map(course => course.status));
    for (const status of ['AVAILABLE', 'INSUFFICIENT_SAMPLE', 'AVAILABLE_AFTER_COURSE_CLOSE']) {
      assert.ok(seen.has(status), `no course in ${status}`);
    }
  });
});

test('hides the values of a course under the minimum sample or before the close', async () => {
  await withMock(async url => {
    const [, ...courses] = await getKpis(url);
    const hidden = courses.filter(course => course.status !== 'AVAILABLE');
    assert.ok(hidden.length > 0);
    for (const course of hidden) {
      assert.deepEqual(course.distribution, {});
      assert.equal(course.satisfied_pct, null);
      assert.equal(course.detractor_pct, null);
      if (course.nps) assert.equal(course.nps.score, null);
    }
  });
});

test('counts of a visible course add up, and the consolidated leaves hidden courses out', async () => {
  await withMock(async url => {
    const [consolidated, ...courses] = await getKpis(url);
    const visible = courses.filter(course => course.status === 'AVAILABLE');
    for (const course of visible) {
      const total = Object.values(course.distribution).reduce((sum, count) => sum + count, 0);
      assert.equal(total, course.responses);
      assert.ok(course.nps, 'a visible course carries its NPS');
      const shares = course.nps.promoters_pct + course.nps.passives_pct + course.nps.detractors_pct;
      assert.ok(Math.abs(shares - 100) < 0.2, `NPS shares add up to ${shares}`);
    }
    const visibleResponses = visible.reduce((sum, course) => sum + course.responses, 0);
    assert.equal(consolidated.responses, visibleResponses);
  });
});

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const commentsUrl = (base, id, query = '') =>
  `${base}/api/course/course-cohorts/${id}/survey/analytics/comments${query}`;
const getJson = async url => (await fetch(url, { headers: { cookie: 'session=1' } })).json();

test('the course ids are cohort ids, which T02 reads by UUID only', async () => {
  await withMock(async url => {
    const [, ...courses] = await getKpis(url);
    for (const course of courses) assert.match(course.course_id, UUID);
  });
});

test('the comments need a session', async () => {
  await withMock(async (url, base) => {
    const [, first] = await getKpis(url);
    assert.equal((await fetch(commentsUrl(base, first.course_id))).status, 401);
  });
});

test('answers a page of 20 comments as T02 does: an array of the question, the text and the answer id', async () => {
  await withMock(async (url, base) => {
    const [, ...courses] = await getKpis(url);
    const visible = courses.find(course => course.status === 'AVAILABLE');
    const first = await getJson(commentsUrl(base, visible.course_id));
    const second = await getJson(commentsUrl(base, visible.course_id, '?page=1&size=20'));

    assert.ok(Array.isArray(first));
    assert.equal(first.length, 20);
    assert.ok(second.length > 0 && second.length < 20, 'the last page is not full');
    for (const item of first) {
      assert.deepEqual(Object.keys(item).sort(), ['answer_id', 'question_text', 'text_value']);
      assert.ok(item.text_value.length > 0);
    }
    const texts = new Set([...first, ...second].map(item => item.text_value));
    assert.equal(texts.size, first.length + second.length, 'a comment is not sent twice');
  });
});

test('answers an empty page while the values of the course are hidden, as T02 does', async () => {
  await withMock(async (url, base) => {
    const [, ...courses] = await getKpis(url);
    const hidden = courses.filter(course => course.status !== 'AVAILABLE');
    assert.ok(hidden.length > 0);
    for (const course of hidden) {
      assert.deepEqual(await getJson(commentsUrl(base, course.course_id)), []);
    }
  });
});

test('answers 404 for a cohort that is not one of the demo courses', async () => {
  await withMock(async (url, base) => {
    const response = await fetch(commentsUrl(base, '00000000-0000-4000-8000-000000000000'), {
      headers: { cookie: 'session=1' },
    });
    assert.equal(response.status, 404);
  });
});

async function withPageMock(run) {
  const app = express();
  app.use(express.json());
  registerCsatKpiMock(app, {
    requireSession: (req, res) => {
      if (req.headers.cookie === 'session=1') return { id: 'admin' };
      res.sendStatus(401);
      return null;
    },
  });
  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  const url = `http://127.0.0.1:${server.address().port}/api/backoffice/reports/platform/courses/query`;
  const post = (body, cookie = 'session=1') =>
    fetch(url, {
      method: 'POST',
      headers: { cookie, 'content-type': 'application/json' },
      body: JSON.stringify(body),
    });
  try {
    await run(post);
  } finally {
    server.close();
  }
}

test('the page by course needs a session', async () => {
  await withPageMock(async post => {
    assert.equal((await post({}, '')).status, 401);
  });
});

test('pages the courses without the consolidated, in the envelope of the Backoffice', async () => {
  await withPageMock(async post => {
    const page = await (await post({ page: 0, size: 2 })).json();
    assert.equal(page.content.length, 2);
    assert.ok(page.total_elements > 2);
    assert.ok(page.content.every(entry => entry.course_id !== 'ALL'));
    const ids = page.content.map(entry => entry.course_id);
    assert.deepEqual(ids, [...ids].sort());
  });
});

test('keeps only the ids asked for, in their order, and sorts the hidden values last', async () => {
  await withPageMock(async post => {
    const all = (await (await post({ size: 100 })).json()).content;
    const ids = all.map(entry => entry.course_id).reverse();
    const asked = await (await post({ course_ids: ids.slice(0, 2), size: 100 })).json();
    assert.deepEqual(
      asked.content.map(entry => entry.course_id),
      ids.slice(0, 2),
    );
    const sorted = (await (await post({ sort: 'satisfied_pct,desc', size: 100 })).json()).content;
    const values = sorted.map(entry => entry.satisfied_pct);
    const shown = values.filter(value => value !== null);
    assert.deepEqual(
      shown,
      [...shown].sort((a, b) => b - a),
    );
    assert.deepEqual(
      values.slice(shown.length),
      values.slice(shown.length).map(() => null),
    );
  });
});
