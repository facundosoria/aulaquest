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
  const origin = `http://127.0.0.1:${server.address().port}/api/practical-challenge`;
  try {
    await run(origin);
  } finally {
    server.close();
  }
}

const syncBody = (extra = {}) => ({
  files: [{ path: 'README.md', content: '# x' }],
  deleted_paths: [],
  expected_refs: [{ ref: 'refs/heads/main', sha: null }],
  ...extra,
});

async function postSync(origin, { challenge = 'demo-ready', query = '', body = syncBody() } = {}) {
  return fetch(`${origin}/challenges/${challenge}/template/sync${query}`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify(body),
  });
}

test('inline demos load their answer keys and retain saved template files', async () => {
  const app = express();
  app.use(express.json());
  registerPracticalAuthoringMock(app, { requireSession: () => true });
  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  const base = `http://127.0.0.1:${server.address().port}/api/practical-challenge/challenges`;

  try {
    const origin = `http://127.0.0.1:${server.address().port}`;
    for (const path of [
      '/api/backoffice/system-settings',
      '/api/notifications/chat/channels',
      '/api/notifications/chat/conversations',
    ]) {
      assert.deepEqual(await (await fetch(`${origin}${path}`)).json(), []);
    }
    assert.deepEqual(await (await fetch(`${origin}/api/notifications/chat/unread`)).json(), {
      total: 0,
      channels: [],
    });
    assert.deepEqual(await (await fetch(`${origin}/api/notifications/unread-count`)).json(), {
      count: 0,
    });
    const languages = await (await fetch(`${origin}/api/practical-challenge/languages`)).json();
    assert.equal(languages[0].code, 'JAVA');
    for (const [id, type] of [
      ['demo-bug-hunting', 'BUG_HUNTING'],
      ['demo-code-completion', 'CODE_COMPLETION'],
    ]) {
      const detail = await (await fetch(`${base}/${id}`)).json();
      assert.equal(detail.type, type);
      assert.equal(detail.provisioning_status, 'READY');
      const files = await (await fetch(`${base}/${id}/template/files`)).json();
      const key = JSON.parse(files.find(file => file.path === 'tests/answer-key.yml').content);
      assert.equal(key.type, type);
      assert.ok(type === 'BUG_HUNTING' ? key.bugs.length : key.blanks.length);
      files.find(file => file.path === 'README.md').content = 'Updated preview';
      const saved = await fetch(`${base}/${id}/template/sync`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ files, commit_message: 'Update preview' }),
      });
      assert.equal(saved.status, 200);
      assert.deepEqual(await (await fetch(`${base}/${id}/template/files`)).json(), files);
    }
  } finally {
    server.close();
  }
});

test('bug-fix screenshots validate each save independently and never commit rejected drafts', async () => {
  const previousDelay = process.env.PRACTICAL_BUGFIX_MOCK_DELAY_MS;
  process.env.PRACTICAL_BUGFIX_MOCK_DELAY_MS = '0';
  const app = express();
  app.use(express.json());
  registerPracticalAuthoringMock(app, {
    requireSession: (req, res) => {
      if (req.headers.cookie === 'mock=1') return true;
      res.sendStatus(401);
      return false;
    },
  });
  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  const base = `http://127.0.0.1:${server.address().port}/api/practical-challenge/challenges`;
  const request = (id, path = '', body) =>
    fetch(`${base}/${id}${path}`, {
      method: body ? 'POST' : 'GET',
      headers: { cookie: 'mock=1', 'content-type': 'application/json' },
      ...(body ? { body: JSON.stringify(body) } : {}),
    });

  try {
    assert.equal((await fetch(`${base}/demo-bugfix-valid`)).status, 401);
    for (const [scenario, status, code] of [
      ['valid', 'READY', null],
      ['invalid', 'INVALID', 'PRACTICAL_BUG_FIX_PREVIEW_INVALID'],
      ['failed', 'FAILED', 'PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED'],
      ['misplaced', null, 'PRACTICAL_TEST_SOURCE_MISPLACED'],
    ]) {
      const id = `demo-bugfix-${scenario}`;
      assert.equal((await (await request(id)).json()).type, 'BUG_FIXING');
      const original = await (await request(id, '/template/files')).json();
      const files = structuredClone(original);
      files[0].content += '\n// Local screenshot edit\n';
      const previewResponse = await request(id, '/bug-fix-baseline/previews', { files });
      assert.equal((await request(id, '/template/sync', { files })).status, 400);
      const saveResponse = await request(id, '/template/sync', {
        files,
        commit_message: 'Fix the starter',
      });
      if (scenario === 'misplaced') {
        assert.equal(saveResponse.status, 400);
        assert.equal((await saveResponse.json()).code, code);
        assert.equal(previewResponse.status, 400);
      } else {
        const preview = await previewResponse.json();
        assert.equal(preview.status, status);
        assert.equal(saveResponse.status, 202);
        const operation = await saveResponse.json();
        assert.notEqual(operation.validation_id, preview.preview_id);
        const validation = await (
          await request(id, `/bug-fix-baseline/previews/${operation.validation_id}`)
        ).json();
        assert.equal(validation.status, status);
        const finish = await request(id, '/template/sync', {
          files,
          commit_message: 'Fix the starter',
          operation_id: operation.operation_id,
        });
        assert.equal(finish.status, scenario === 'valid' ? 200 : 409);
        if (code) assert.equal((await finish.json()).code, code);
        if (scenario === 'valid') {
          assert.equal(validation.private_tests.failing.length, 1);
          assert.equal(validation.visible_tests.passing.length, 1);
          assert.equal((await request(id, '/bug-fix-baseline')).status, 200);
        }
      }
      assert.deepEqual(
        await (await request(id, '/template/files')).json(),
        scenario === 'valid' ? files : original,
      );
    }
  } finally {
    server.close();
    if (previousDelay === undefined) delete process.env.PRACTICAL_BUGFIX_MOCK_DELAY_MS;
    else process.env.PRACTICAL_BUGFIX_MOCK_DELAY_MS = previousDelay;
  }
});

test('the ready demo challenge is linked to the AI-enabled rubric preview cohort', async () => {
  await withMock(async origin => {
    const response = await fetch(`${origin}/challenges/demo-ready`);
    assert.equal(response.status, 200);
    assert.equal((await response.json()).course_cohort_id, 'mock-course-cohort');
  });
});

test('the template sync requires a nonblank commit_message in the JSON body', async () => {
  await withMock(async origin => {
    for (const body of [syncBody(), syncBody({ commit_message: '   ' })]) {
      const response = await postSync(origin, { body });
      assert.equal(response.status, 400);
      const problem = await response.json();
      assert.equal(problem.code, 'VALIDATION_ERROR');
      assert.equal(problem.errors?.[0]?.field, 'commit_message');
    }
  });
});

test('a query message never satisfies the required commit_message body field', async () => {
  await withMock(async origin => {
    const response = await postSync(origin, { query: '?message=From%20the%20query' });
    assert.equal(response.status, 400);
    assert.equal((await response.json()).code, 'VALIDATION_ERROR');
  });
});

test('a body commit_message is accepted and the statement PATCH takes no message', async () => {
  await withMock(async origin => {
    const sync = await postSync(origin, { body: syncBody({ commit_message: 'Fix the starter' }) });
    assert.equal(sync.status, 200);
    assert.equal((await sync.json()).branch, 'main');

    const patch = await fetch(`${origin}/challenges/demo-ready`, {
      method: 'PATCH',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ statement: 'Edited statement' }),
    });
    assert.equal(patch.status, 200);
  });
});

test('the validating demo answers 202 and resumes with the same operation id', async () => {
  await withMock(async origin => {
    const first = await postSync(origin, {
      challenge: 'demo-validating',
      body: syncBody({ commit_message: 'Fix the starter' }),
    });
    assert.equal(first.status, 202);
    const pending = await first.json();
    assert.equal(pending.validation_id, 'mock-validation-1');

    const resumed = await postSync(origin, {
      challenge: 'demo-validating',
      body: syncBody({
        commit_message: 'Fix the starter',
        operation_id: pending.operation_id,
      }),
    });
    assert.equal(resumed.status, 200);
    assert.equal((await resumed.json()).branch, 'main');
  });
});

test('the variant pool lists the base first, then the variants in creation order', async () => {
  await withMock(async origin => {
    const rows = await (await fetch(`${origin}/challenges/demo-pool/variants`)).json();
    assert.deepEqual(
      rows.map(row => row.id),
      ['demo-pool', 'demo-pool-variant-1', 'demo-pool-variant-2'],
    );
    assert.deepEqual(
      rows.map(row => row.provisioning_status),
      ['READY', 'READY', 'FAILED'],
    );
    for (const row of rows) {
      assert.deepEqual(Object.keys(row).sort(), [
        'challenge_id',
        'creation_datetime',
        'id',
        'name',
        'provisioning_status',
      ]);
      assert.equal(row.challenge_id, 'demo-pool');
    }
    // A variant id lists the same pool as its base.
    const fromVariant = await (
      await fetch(`${origin}/challenges/demo-pool-variant-1/variants`)
    ).json();
    assert.deepEqual(fromVariant, rows);
  });
});

test('a challenge without variants lists only its base row and unknown ids answer 404', async () => {
  await withMock(async origin => {
    const rows = await (await fetch(`${origin}/challenges/demo-ready/variants`)).json();
    assert.deepEqual(
      rows.map(row => [row.id, row.challenge_id]),
      [['demo-ready', 'demo-ready']],
    );
    assert.equal((await fetch(`${origin}/challenges/unknown-id/variants`)).status, 404);
  });
});

test('a variant is created PROVISIONING with the base statement and turns READY later', async () => {
  const previousReadyMs = process.env.PRACTICAL_AUTHORING_MOCK_READY_MS;
  process.env.PRACTICAL_AUTHORING_MOCK_READY_MS = '1000';
  try {
    await withMock(async origin => {
      const base = await (await fetch(`${origin}/challenges/demo-ready`)).json();
      const created = await fetch(`${origin}/challenges/demo-ready/variants`, { method: 'POST' });
      assert.equal(created.status, 201);
      const variant = await created.json();
      assert.notEqual(variant.id, 'demo-ready');
      assert.equal(variant.provisioning_status, 'PROVISIONING');
      assert.equal(variant.statement, base.statement);

      const rows = await (await fetch(`${origin}/challenges/demo-ready/variants`)).json();
      assert.deepEqual(
        rows.map(row => [row.id, row.challenge_id]),
        [
          ['demo-ready', 'demo-ready'],
          [variant.id, 'demo-ready'],
        ],
      );

      const statusUrl = `${origin}/challenges/${variant.id}/provisioning-status`;
      assert.equal((await (await fetch(statusUrl)).json()).status, 'PROVISIONING');
      await new Promise(resolve => setTimeout(resolve, 1100));
      assert.equal((await (await fetch(statusUrl)).json()).status, 'READY');
      const detail = await (await fetch(`${origin}/challenges/${variant.id}`)).json();
      assert.equal(detail.provisioning_status, 'READY');
      const files = await fetch(`${origin}/challenges/${variant.id}/template/files`);
      assert.equal(files.status, 200);
      assert.ok(Array.isArray(await files.json()));
    });
  } finally {
    if (previousReadyMs === undefined) delete process.env.PRACTICAL_AUTHORING_MOCK_READY_MS;
    else process.env.PRACTICAL_AUTHORING_MOCK_READY_MS = previousReadyMs;
  }
});

test('a variant keeps the trimmed name it was added with, and none when the name is blank', async () => {
  await withMock(async origin => {
    const post = body =>
      fetch(`${origin}/challenges/demo-ready/variants`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body),
      });
    assert.equal((await post({ name: '  With recursion ' })).status, 201);
    assert.equal((await post({ name: '   ' })).status, 201);

    const rows = await (await fetch(`${origin}/challenges/demo-ready/variants`)).json();
    assert.deepEqual(
      rows.map(row => row.name),
      [null, 'With recursion', null],
    );
  });
});

test('adding a variant is refused with 422 for a variant or a base that is not READY', async () => {
  await withMock(async origin => {
    const addVariant = id => fetch(`${origin}/challenges/${id}/variants`, { method: 'POST' });

    const ofVariant = await addVariant('demo-pool-variant-1');
    assert.equal(ofVariant.status, 422);
    assert.equal((await ofVariant.json()).code, 'PRACTICAL_CHALLENGE_VARIANT_NOT_ALLOWED');

    // demo-failed is still PROVISIONING right after its first touch.
    const failedBase = await addVariant('demo-failed');
    assert.equal(failedBase.status, 422);
    assert.equal((await failedBase.json()).code, 'PRACTICAL_CHALLENGE_VARIANT_NOT_ALLOWED');

    const created = await fetch(`${origin}/challenges`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ challenge_id: 'new-pool-base' }),
    });
    assert.equal(created.status, 201);
    const provisioningBase = await addVariant('new-pool-base');
    assert.equal(provisioningBase.status, 422);
    assert.equal((await provisioningBase.json()).code, 'PRACTICAL_CHALLENGE_VARIANT_NOT_ALLOWED');

    assert.equal((await addVariant('unknown-id')).status, 404);
  });
});

test('the demo pool seeds a READY variant and a FAILED variant with a retryable error', async () => {
  await withMock(async origin => {
    const base = await (await fetch(`${origin}/challenges/demo-pool`)).json();
    assert.equal(base.provisioning_status, 'READY');
    const ready = await (await fetch(`${origin}/challenges/demo-pool-variant-1`)).json();
    assert.equal(ready.provisioning_status, 'READY');
    const failed = await (
      await fetch(`${origin}/challenges/demo-pool-variant-2/provisioning-status`)
    ).json();
    assert.equal(failed.status, 'FAILED');
    assert.equal(failed.error_code, 'GITHUB_RATE_LIMIT');
    assert.equal(failed.retryable, true);
  });
});

test('retrying the FAILED demo variant goes PROVISIONING and then READY', async () => {
  await withMock(async origin => {
    const retry = await fetch(`${origin}/challenges/demo-pool-variant-2/provisioning/retry`, {
      method: 'POST',
    });
    assert.equal(retry.status, 202);
    assert.equal((await retry.json()).status, 'PROVISIONING');
    await new Promise(resolve => setTimeout(resolve, 3100));
    const status = await (
      await fetch(`${origin}/challenges/demo-pool-variant-2/provisioning-status`)
    ).json();
    assert.equal(status.status, 'READY');
  });
});

test('the teacher list answers cohort bases with their pool size, variants hidden', async () => {
  await withMock(async origin => {
    const list = await (
      await fetch(`${origin}/challenges?course_cohort_id=mock-course-cohort`)
    ).json();
    const byId = new Map(list.map(row => [row.id, row]));
    // The pool count includes the base: demo-pool is the base plus two variants.
    assert.equal(byId.get('demo-pool')?.variant_count, 3);
    assert.equal(byId.get('demo-ready')?.variant_count, 1);
    assert.equal(byId.has('demo-pool-variant-1'), false);
    for (const row of list) {
      assert.deepEqual(Object.keys(row).sort(), [
        'creation_datetime',
        'difficulty',
        'id',
        'test_count',
        'title',
        'variant_count',
      ]);
    }
  });
});

test('the teacher list lists only the cohort asked for and follows a new variant', async () => {
  await withMock(async origin => {
    assert.deepEqual(
      await (await fetch(`${origin}/challenges?course_cohort_id=other-cohort`)).json(),
      [],
    );
    const added = await fetch(`${origin}/challenges/demo-ready/variants`, { method: 'POST' });
    assert.equal(added.status, 201);
    const list = await (
      await fetch(`${origin}/challenges?course_cohort_id=mock-course-cohort`)
    ).json();
    assert.equal(list.find(row => row.id === 'demo-ready')?.variant_count, 2);
  });
});
