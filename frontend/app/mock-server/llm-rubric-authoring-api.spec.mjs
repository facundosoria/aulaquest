import assert from 'node:assert/strict';
import { test } from 'node:test';
import express from 'express';

// Fast clock for the specs: no answer delay, jobs finish in 60 ms.
process.env.AI_MOCK_DELAY_MS = '0';
process.env.LLM_AUTHORING_MOCK_JOB_MS = '60';
const { registerLlmCalibrationMock } = await import('./llm-calibration-api.mjs');

const wait = ms => new Promise(resolve => setTimeout(resolve, ms));

async function start() {
  const app = express();
  app.use(express.json({ limit: '1mb' }));
  registerLlmCalibrationMock(app, {
    requireSession: req => ({ role: 'PROFESSOR', id: req.get('X-Actor') ?? 'teacher-1' }),
  });
  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  const root = `http://127.0.0.1:${server.address().port}/api/llm`;
  const base = `${root}/courses/c1`;
  // The AI jobs (preflights, proposals, lock) only exist under /admin: the course routes were retired.
  const call = async (path, body, key, actor = 'teacher-1') => {
    const response = await fetch(path.startsWith('/admin/') ? `${root}${path}` : `${base}${path}`, {
      method: body === undefined ? 'GET' : 'POST',
      headers: {
        'content-type': 'application/json',
        'X-Actor': actor,
        ...(key ? { 'Idempotency-Key': key } : {}),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    return { status: response.status, body: await response.json().catch(() => null) };
  };
  return { server, call };
}

const dimensions = [
  {
    key: 'claridad',
    name: 'Claridad',
    weight: 60,
    description: 'Explica con sus palabras qué hace cada operación y por qué la hace así.',
  },
  {
    key: 'correccion',
    name: 'Corrección',
    weight: 40,
    description: 'Inserta, borra y recorre sin errores, incluidos los bordes de la lista.',
  },
];

test('another AI: template, validation by path and a confirmation that Lanzar can use', async () => {
  const { server, call } = await start();
  try {
    const preview = await call('/rubric-authoring/prompt-previews', { dimensions, case_count: 3 });
    assert.equal(preview.status, 200);
    assert.match(preview.body.user_prompt, /Claridad/);

    const template = await call('/rubric-authoring/external-templates', {
      dimensions,
      user_prompt: preview.body.user_prompt,
      case_count: 3,
    });
    assert.equal(template.status, 200);
    assert.equal(template.body.json_template.golden_cases.length, 3);
    assert.match(template.body.instructions_text, /claridad, correccion/);

    const broken = await call('/rubric-authoring/external-validations', {
      dimensions,
      pasted_text: 'Acá va: {"dimensions": [], "golden_cases": []}',
    });
    assert.equal(broken.status, 200);
    assert.equal(broken.body.valid, false);
    assert.ok(broken.body.errors.some(error => error.path === 'dimensions[0]'));
    assert.equal(
      (await call('/rubric-authoring/external-validations', { dimensions, pasted_text: 'nada' }))
        .body.errors[0].code,
      'NOT_JSON',
    );

    // The proposal of the AI flow is a complete bundle: reuse it as the pasted answer.
    const filled = await platformProposal(call);
    const pasted = '¡Claro!\n```json\n' + JSON.stringify(filled) + '\n```';
    const valid = await call('/rubric-authoring/external-validations', {
      dimensions,
      pasted_text: pasted,
    });
    assert.equal(valid.body.valid, true, JSON.stringify(valid.body.errors));

    const confirm = body => call('/rubric-authoring/confirmations', body, 'key-1');
    const input = {
      origin: 'EXTERNAL_AI',
      rubric_name: 'Entrega TP2',
      user_prompt: preview.body.user_prompt,
      bundle: valid.body.bundle,
    };
    const created = await confirm(input);
    assert.equal(created.status, 201);
    const again = await confirm(input);
    assert.deepEqual(again.body, created.body, 'the same key replays the first answer');

    const sets = await call('/golden-sets');
    const set = sets.body.items.find(item => item.id === created.body.golden_set_version_id);
    assert.equal(set.prepared_for_rubric_version_id, created.body.rubric_version_id);
    const packs = await call('/rubric-packs');
    assert.equal(packs.body.items[0].state, 'PUBLISHED');
    const launched = await call(
      '/calibrations',
      {
        rubric_version_id: created.body.rubric_version_id,
        golden_set_version_id: set.id,
      },
      'key-2',
    );
    assert.equal(launched.status, 202);

    const invalid = await call(
      '/rubric-authoring/confirmations',
      { ...input, bundle: { ...input.bundle, golden_cases: [] } },
      'key-3',
    );
    assert.equal(invalid.status, 422);
    assert.equal(invalid.body.code, 'RUBRIC_BUNDLE_INVALID');
    assert.ok(invalid.body.errors.some(error => error.path === 'golden_cases'));
  } finally {
    server.close();
  }
});

async function platformProposal(call) {
  const prompt = (await call('/rubric-authoring/prompt-previews', { dimensions, case_count: 3 }))
    .body.user_prompt;
  const body = { user_prompt: prompt, dimensions, case_count: 3 };
  const preflight = await call('/admin/rubric-authoring/preflights', body, crypto.randomUUID());
  assert.equal(preflight.status, 202);
  await wait(90);
  const checked = await call(`/admin/rubric-authoring/preflights/${preflight.body.id}`);
  assert.equal(checked.body.status, 'COMPLETED');
  assert.equal(checked.body.result.sufficient, true);
  const proposal = await call(
    '/admin/rubric-authoring/proposals',
    { ...body, preflight_id: preflight.body.id },
    crypto.randomUUID(),
  );
  assert.equal(proposal.status, 202);
  await wait(90);
  const done = await call(`/admin/rubric-authoring/proposals/${proposal.body.id}`);
  assert.equal(done.body.status, 'COMPLETED');
  return done.body.result;
}

test('platform AI: insufficient three times blocks the person, with the lock to show it', async () => {
  const { server, call } = await start();
  try {
    const thin = dimensions.map(item => ({ ...item, description: 'Explica bien.' }));
    const body = { user_prompt: 'Claridad y Corrección', dimensions: thin, case_count: 3 };
    for (let attempt = 1; attempt <= 3; attempt++) {
      const job = await call('/admin/rubric-authoring/preflights', body, crypto.randomUUID());
      assert.equal(job.status, 202);
      await wait(90);
      const result = await call(`/admin/rubric-authoring/preflights/${job.body.id}`);
      assert.equal(result.body.result.sufficient, false);
      assert.equal(result.body.result.missing[0].dimension_key, 'claridad');
      assert.equal((await call('/admin/rubric-authoring/lock')).body.attempts_used, attempt);
    }
    const lock = await call('/admin/rubric-authoring/lock');
    assert.equal(lock.body.blocked, true);
    assert.ok(Date.parse(lock.body.blocked_until) > Date.now());
    const blocked = await call('/admin/rubric-authoring/preflights', body, crypto.randomUUID());
    assert.equal(blocked.status, 429);
    assert.equal(blocked.body.code, 'EVALUATION_AUTHORING_BLOCKED');
    assert.ok(blocked.body.retry_after > 0);
    const proposal = await call(
      '/admin/rubric-authoring/proposals',
      { ...body, preflight_id: 'missing' },
      crypto.randomUUID(),
    );
    assert.equal(proposal.body.code, 'AUTHORING_PREFLIGHT_REQUIRED');
  } finally {
    server.close();
  }
});

test('platform AI: one request at a time per person', async () => {
  const { server, call } = await start();
  try {
    const body = { user_prompt: 'Claridad y Corrección', dimensions, case_count: 3 };
    assert.equal((await call('/admin/rubric-authoring/preflights', body, 'a')).status, 202);
    const second = await call('/admin/rubric-authoring/preflights', body, 'b');
    assert.equal(second.status, 409);
    assert.equal(second.body.code, 'AUTHORING_JOB_ACTIVE');
  } finally {
    server.close();
  }
});

test('authoring jobs and blocks are isolated by teacher', async () => {
  const { server, call } = await start();
  try {
    const body = { user_prompt: 'short', dimensions, case_count: 3 };
    const first = await call('/admin/rubric-authoring/preflights', body, 'same-key', 'teacher-1');
    const second = await call('/admin/rubric-authoring/preflights', body, 'same-key', 'teacher-2');
    assert.equal(first.status, 202);
    assert.equal(second.status, 202);
    assert.notEqual(first.body.id, second.body.id);
    assert.equal(
      (
        await call(
          `/admin/rubric-authoring/preflights/${first.body.id}`,
          undefined,
          undefined,
          'teacher-2',
        )
      ).status,
      404,
    );
    await wait(90);
    await call(`/admin/rubric-authoring/preflights/${first.body.id}`);
    for (let i = 0; i < 2; i++) {
      const next = await call('/admin/rubric-authoring/preflights', body, `a-${i}`);
      await wait(90);
      await call(`/admin/rubric-authoring/preflights/${next.body.id}`);
    }
    assert.equal((await call('/admin/rubric-authoring/lock')).body.blocked, true);
    assert.equal(
      (await call('/admin/rubric-authoring/lock', undefined, undefined, 'teacher-2')).body.blocked,
      false,
    );
    assert.equal(
      (await call('/admin/rubric-authoring/preflights', body, 'next', 'teacher-2')).status,
      202,
    );
  } finally {
    server.close();
  }
});
