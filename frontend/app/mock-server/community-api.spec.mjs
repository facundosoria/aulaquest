import assert from 'node:assert/strict';
import { after, before, describe, it } from 'node:test';
import express from 'express';

import { registerCommunityMock } from './community-api.mjs';

describe('Community Mock API Integration', () => {
  let server;
  let base;

  before(async () => {
    const app = express();
    app.use(express.json());
    // The membership of a cohort is decided by the session that asks (server.mjs `requireSession`).
    registerCommunityMock(app, {
      requireSession: req => ({ id: 'u1', role: req.get('X-Role') ?? 'STUDENT' }),
    });

    server = app.listen(0, '127.0.0.1');
    await new Promise(resolve => server.once('listening', resolve));
    base = `http://127.0.0.1:${server.address().port}/api/community`;
  });

  after(() => {
    server?.close();
  });

  it('GET /cohorts/:id returns active community for standard cohorts', async () => {
    const res = await fetch(`${base}/cohorts/c-active`);
    assert.equal(res.status, 200);

    const comm = await res.json();
    assert.equal(comm.id, 'comm-c-active');
    assert.equal(comm.cohort_id, 'c-active');
    assert.equal(comm.status, 'ACTIVE');
    assert.equal(comm.archived_at, null);
  });

  it('GET /cohorts/:id returns READ_ONLY for archived cohorts', async () => {
    const res = await fetch(`${base}/cohorts/c-archived`);
    assert.equal(res.status, 200);

    const comm = await res.json();
    assert.equal(comm.id, 'comm-c-archived');
    assert.equal(comm.cohort_id, 'c-archived');
    assert.equal(comm.status, 'READ_ONLY');
    assert.ok(comm.archived_at);
  });

  it('GET /cohorts/:id/me provides student permissions for active cohorts', async () => {
    const res = await fetch(`${base}/cohorts/c-active/me`);
    assert.equal(res.status, 200);

    const me = await res.json();
    assert.equal(me.is_read_only, false);
    assert.equal(me.cohort_role, 'STUDENT');
    assert.equal(me.permissions.can_create_posts, true);
    assert.equal(me.permissions.can_reply, true);
  });

  it('GET /cohorts/:id/me strips writing permissions for archived cohorts', async () => {
    const res = await fetch(`${base}/cohorts/c-archived/me`);
    assert.equal(res.status, 200);

    const me = await res.json();
    assert.equal(me.is_read_only, true);
    assert.equal(me.permissions.can_create_posts, false);
    assert.equal(me.permissions.can_reply, false);
  });

  it('GET /cohorts/:id/me forces read-only mode when ?readonly=true query param is passed', async () => {
    const res = await fetch(`${base}/cohorts/c-active/me?readonly=true`);
    assert.equal(res.status, 200);

    const me = await res.json();
    assert.equal(me.is_read_only, true);
    assert.equal(me.permissions.can_create_posts, false);
  });

  it('GET /cohorts/c-409/me returns 409 Conflict with RFC 7807 ProblemDetails', async () => {
    const res = await fetch(`${base}/cohorts/c-409/me`);
    assert.equal(res.status, 409);

    const problem = await res.json();
    assert.equal(problem.status, 409);
    assert.equal(problem.title, 'community-read-only');
    assert.ok(problem.type.endsWith('community-read-only'));
    assert.ok(problem.detail.includes('solo lectura'));
  });

  it('GET /cohorts/:id/forums lists official forums', async () => {
    const res = await fetch(`${base}/cohorts/c-active/forums`);
    assert.equal(res.status, 200);

    const forums = await res.json();
    assert.ok(Array.isArray(forums));
    assert.equal(forums.length, 3);
    assert.equal(forums[0].title, 'General');
    assert.equal(forums[0].is_official, true);
  });

  describe('forum order', () => {
    const put = (cohort, body) =>
      fetch(`${base}/cohorts/${cohort}/forums/order`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      });
    const listIds = async () =>
      (await (await fetch(`${base}/cohorts/c-active/forums`)).json()).map(f => f.id);

    it('PUT /cohorts/:id/forums/order saves the order and returns the list with display_order 0..n-1', async () => {
      const original = await listIds();
      const reversed = [...original].reverse();

      const res = await put('c-active', { forum_ids: reversed });
      assert.equal(res.status, 200);
      const saved = await res.json();
      assert.deepEqual(
        saved.map(f => f.id),
        reversed,
      );
      assert.deepEqual(
        saved.map(f => f.display_order),
        reversed.map((_, index) => index),
      );
      assert.equal(saved[0].cohort_id, 'c-active');

      // The new order persists for the next read.
      assert.deepEqual(await listIds(), reversed);

      const restore = await put('c-active', { forum_ids: original });
      assert.equal(restore.status, 200);
      assert.deepEqual(await listIds(), original);
    });

    it('PUT /cohorts/:id/forums/order answers 422 when the ids are not exactly the forums', async () => {
      const original = await listIds();
      const invalid = [
        { forum_ids: original.slice(1) },
        { forum_ids: [...original, 'f-unknown'] },
        { forum_ids: [original[0], original[0], original[1]] },
        { forum_ids: [] },
        {},
      ];

      for (const body of invalid) {
        const res = await put('c-active', body);
        assert.equal(res.status, 422, JSON.stringify(body));
        const problem = await res.json();
        assert.equal(problem.title, 'validation-failed');
        assert.ok(problem.type.endsWith('validation-failed'));
        assert.equal(problem.errors, undefined);
      }
      assert.deepEqual(await listIds(), original);
    });

    it('PUT /cohorts/:id/forums/order answers 409 community-read-only in an archived cohort', async () => {
      const original = await listIds();

      const res = await put('c-archived', { forum_ids: [...original].reverse() });
      assert.equal(res.status, 409);
      const problem = await res.json();
      assert.equal(problem.title, 'community-read-only');
      assert.deepEqual(await listIds(), original);
    });

    it('POST /cohorts/:id/forums without display_order appends the forum at the end', async () => {
      const before = await (await fetch(`${base}/cohorts/c-active/forums`)).json();
      const max = Math.max(...before.map(f => f.display_order));

      const res = await fetch(`${base}/cohorts/c-active/forums`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ title: 'Nuevo al final' }),
      });
      assert.equal(res.status, 201);
      const created = await res.json();
      assert.equal(created.display_order, max + 1);

      const ids = await listIds();
      assert.equal(ids.at(-1), created.id);
    });
  });

  it('GET /cohorts/:id/posts returns paginated feed of posts', async () => {
    const res = await fetch(`${base}/cohorts/c-active/posts?tab=recent&page=0&size=10`);
    assert.equal(res.status, 200);

    const feed = await res.json();
    assert.ok(Array.isArray(feed.items));
    assert.equal(feed.page, 0);
    assert.equal(feed.size, 10);
    assert.ok(feed.total > 0);
    assert.ok(feed.items[0].title);
  });

  it('GET /posts/:postId returns full thread detail', async () => {
    const res = await fetch(`${base}/posts/post-1`);
    assert.equal(res.status, 200);

    const thread = await res.json();
    assert.equal(thread.id, 'post-1');
    assert.ok(thread.content_markdown);
    assert.ok(Array.isArray(thread.answers));
  });

  describe('content format', () => {
    const json = body => ({
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify(body),
    });

    it('serves a seeded post and its answers as MARKDOWN', async () => {
      const thread = await (await fetch(`${base}/posts/post-1`)).json();

      assert.equal(thread.content_format, 'MARKDOWN');
      assert.ok(thread.answers.length > 0);
      assert.ok(thread.answers.every(answer => answer.content_format === 'MARKDOWN'));
    });

    it('stores the HTML a post is created with and serves it back as HTML', async () => {
      const created = await fetch(
        `${base}/forums/f-general/posts`,
        json({
          title: 'Una tabla en HTML',
          contentMarkdown: '<table><tr><td>1</td></tr></table>',
          contentFormat: 'HTML',
        }),
      );
      assert.equal(created.status, 201);
      const { id } = await created.json();

      const thread = await (await fetch(`${base}/posts/${id}`)).json();
      assert.equal(thread.content_format, 'HTML');
      assert.equal(thread.content_markdown, '<table><tr><td>1</td></tr></table>');
    });

    it('defaults a post to MARKDOWN and refuses a format outside the list with 422', async () => {
      const created = await fetch(
        `${base}/forums/f-general/posts`,
        json({ title: 'Sin formato', contentMarkdown: 'texto' }),
      );
      const { id } = await created.json();
      assert.equal((await (await fetch(`${base}/posts/${id}`)).json()).content_format, 'MARKDOWN');

      const refused = await fetch(
        `${base}/forums/f-general/posts`,
        json({ title: 'Formato raro', contentMarkdown: 'texto', contentFormat: 'TEXT' }),
      );
      assert.equal(refused.status, 422);
    });

    it('keeps the format of an answer, and an edit can change it', async () => {
      const created = await fetch(
        `${base}/posts/post-1/answers`,
        json({ contentMarkdown: '<p>hola</p>', contentFormat: 'HTML' }),
      );
      assert.equal(created.status, 201);
      const answer = await created.json();
      assert.equal(answer.content_format, 'HTML');

      const edited = await fetch(`${base}/answers/${answer.id}`, {
        method: 'PATCH',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ contentMarkdown: 'hola **de nuevo**', contentFormat: 'MARKDOWN' }),
      });
      assert.equal(edited.status, 200);
      assert.equal((await edited.json()).content_format, 'MARKDOWN');
    });

    it('stores a comment as MARKDOWN and refuses TEXT or HTML for a new one', async () => {
      const created = await fetch(
        `${base}/posts/post-1/comments`,
        json({ contentText: 'un **comentario**', contentFormat: 'MARKDOWN' }),
      );
      assert.equal(created.status, 201);
      const comment = await created.json();
      assert.equal(comment.content_format, 'MARKDOWN');

      const thread = await (await fetch(`${base}/posts/post-1`)).json();
      assert.ok(thread.comments.some(item => item.id === comment.id));

      for (const contentFormat of ['TEXT', 'HTML']) {
        const refused = await fetch(
          `${base}/posts/post-1/comments`,
          json({ contentText: 'x', contentFormat }),
        );
        assert.equal(refused.status, 422);
      }
    });
  });

  it('PUT /posts/:postId/vote updates vote and returns new score', async () => {
    const res = await fetch(`${base}/posts/post-1/vote`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ value: 'UP' }),
    });
    assert.equal(res.status, 200);

    const result = await res.json();
    assert.equal(result.target_id, 'post-1');
    assert.equal(result.user_vote, 'UP');
  });

  it('POST /cohorts/:id/questions succeeds with 201 Created in active community', async () => {
    const res = await fetch(`${base}/cohorts/c-active/questions`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        title: '¿Cómo funciona el guard?',
        content: 'Tengo dudas sobre la resolución del 409',
        forum_id: 'f-general',
      }),
    });
    assert.equal(res.status, 201);

    const created = await res.json();
    assert.equal(created.title, '¿Cómo funciona el guard?');
    assert.ok(created.id);
  });

  it('POST /cohorts/:id/questions fails with 409 ProblemDetails in archived community', async () => {
    const res = await fetch(`${base}/cohorts/c-archived/questions`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        title: 'Intento de posteo en cohorte archivada',
      }),
    });
    assert.equal(res.status, 409);

    const problem = await res.json();
    assert.equal(problem.status, 409);
    assert.equal(problem.title, 'community-read-only');
  });

  it('POST /mock/toggle switches global mock read-only state', async () => {
    const toggle1 = await (await fetch(`${base}/mock/toggle`, { method: 'POST' })).json();
    assert.equal(toggle1.isReadOnly, true);

    const meRes = await fetch(`${base}/cohorts/c-regular/me`);
    const me = await meRes.json();
    assert.equal(me.is_read_only, true);

    const toggle2 = await (await fetch(`${base}/mock/toggle`, { method: 'POST' })).json();
    assert.equal(toggle2.isReadOnly, false);
  });
  it('GET /api/course/course-cohorts/:id/membership returns student membership', async () => {
    const origin = base.replace('/api/community', '');
    const res = await fetch(`${origin}/api/course/course-cohorts/c1/membership`);
    assert.equal(res.status, 200);
    const membership = await res.json();
    assert.equal(membership.course_cohort_id, 'c1');
    assert.equal(membership.role, 'STUDENT');
    assert.equal(membership.can_read, true);
  });

  it('GET /api/course/course-cohorts/:id/membership gives a professor session a teaching role', async () => {
    const origin = base.replace('/api/community', '');
    const res = await fetch(`${origin}/api/course/course-cohorts/c1/membership`, {
      headers: { 'X-Role': 'PROFESSOR' },
    });
    assert.equal(res.status, 200);
    assert.equal((await res.json()).role, 'PROFESSOR');
  });

  it('GET /api/course/students/me/pending-surveys returns empty array', async () => {
    const origin = base.replace('/api/community', '');
    const res = await fetch(`${origin}/api/course/students/me/pending-surveys`);
    assert.equal(res.status, 200);
    const surveys = await res.json();
    assert.ok(Array.isArray(surveys));
    assert.equal(surveys.length, 0);
  });

  describe('forum limits', () => {
    const post = body =>
      fetch(`${base}/cohorts/c-active/forums`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      });

    it('POST /cohorts/:id/forums answers 422 on the description field past 400 characters', async () => {
      const before = (await (await fetch(`${base}/cohorts/c-active/forums`)).json()).length;

      const res = await post({ title: 'Largo', description: 'x'.repeat(401) });

      assert.equal(res.status, 422);
      const problem = await res.json();
      assert.equal(problem.title, 'validation-failed');
      assert.equal(problem.errors[0].field, 'description');
      const after = (await (await fetch(`${base}/cohorts/c-active/forums`)).json()).length;
      assert.equal(after, before);
    });

    it('POST /cohorts/:id/forums accepts a description of exactly 400 characters', async () => {
      const res = await post({ title: 'Justo', description: 'x'.repeat(400) });

      assert.equal(res.status, 201);
    });

    it('POST /cohorts/:id/forums answers 409 forum-limit-reached once the cohort has 50 forums', async () => {
      let count = (await (await fetch(`${base}/cohorts/c-active/forums`)).json()).length;
      while (count < 50) {
        const created = await post({ title: `Foro ${count}` });
        assert.equal(created.status, 201);
        count += 1;
      }

      const res = await post({ title: 'Uno de más' });

      assert.equal(res.status, 409);
      const problem = await res.json();
      assert.equal(problem.title, 'forum-limit-reached');
      assert.ok(problem.type.endsWith('forum-limit-reached'));
      assert.equal(problem.params.max, 50);
      const forums = await (await fetch(`${base}/cohorts/c-active/forums`)).json();
      assert.equal(forums.length, 50);
    });
  });
});
