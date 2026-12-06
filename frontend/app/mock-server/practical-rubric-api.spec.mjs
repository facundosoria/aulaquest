import assert from 'node:assert/strict';
import { test } from 'node:test';
import express from 'express';

import { registerPracticalRubricMock } from './practical-rubric-api.mjs';

async function withMock(run) {
  const app = express();
  app.use(express.json());
  registerPracticalRubricMock(app, {
    requireSession: (req, res) => {
      if (req.headers.cookie === 'preview=1') return true;
      res.sendStatus(401);
      return false;
    },
  });
  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  const origin = `http://127.0.0.1:${server.address().port}`;
  const call = (path, method = 'GET', body) =>
    fetch(`${origin}${path}`, {
      method,
      headers: { cookie: 'preview=1', 'content-type': 'application/json' },
      body: body ? JSON.stringify(body) : undefined,
    });
  try {
    await run({ origin, call });
  } finally {
    server.close();
  }
}

const BASE = '/api/practical-challenge';

test('rubric routes need a session and serve the catalog and the presets', async () => {
  await withMock(async ({ origin, call }) => {
    assert.equal((await fetch(`${origin}${BASE}/criteria-catalog`)).status, 401);
    const catalog = await (await call(`${BASE}/criteria-catalog`)).json();
    assert.ok(catalog.categories.length >= 3);
    assert.equal(catalog.categories[0].criteria[0].default_importance, 'HIGH');
    const presets = await (await call(`${BASE}/criteria-presets?language=JAVA`)).json();
    assert.equal(presets.language, 'JAVA');
    assert.ok(presets.presets.length >= 2);
    assert.equal(presets.presets[0].rubric.valid, true);
  });
});

test('the intermediate preset includes two extra rubric criteria for simulation demos', async () => {
  await withMock(async ({ call }) => {
    const presets = await (await call(`${BASE}/criteria-presets?language=JAVA`)).json();
    const intermediate = presets.presets.find(preset => preset.id === 'intermediate');
    const criterionIds = intermediate.rubric.rubric.criteria.items.map(item => item.criterion_id);

    assert.equal(criterionIds.length, 4);
    assert.ok(criterionIds.includes('few_parameters'));
    assert.ok(criterionIds.includes('project_structure'));
  });
});

test('the rubric document is read, validated and replaced in memory', async () => {
  await withMock(async ({ call }) => {
    const path = `${BASE}/challenges/c1/evaluation-rubric/document`;
    const stored = await (await call(path)).json();
    assert.equal(stored.language, 'JAVA');

    const invalid = {
      ...stored,
      base: { ...stored.base, weights: { ...stored.base.weights, style: 50 } },
    };
    const rejected = await call(path, 'PUT', invalid);
    assert.equal(rejected.status, 422);
    assert.equal((await rejected.json()).errors[0].field, 'base.weights');

    const valid = {
      ...stored,
      criteria: {
        block_weight: 10,
        pending_policy: 'HOLD',
        items: [{ criterion_id: 'short_functions', enabled: true, params: { max_statements: 20 } }],
      },
      base: {
        ...stored.base,
        weights: { correctness: 70, performance: 0, complexity: 0, style: 20 },
      },
    };
    assert.equal((await call(path, 'PUT', valid)).status, 200);
    assert.equal((await (await call(path)).json()).criteria.block_weight, 10);

    const outOfRange = structuredClone(valid);
    outOfRange.criteria.items[0].params.max_statements = 999;
    const dryRun = await call(`${BASE}/evaluation-rubric/validate`, 'POST', outOfRange);
    assert.equal(dryRun.status, 422);
    assert.equal((await dryRun.json()).errors[0].field, 'criteria.items[0].params.max_statements');
  });
});

test('the LLM rubric answers 204 until stored and the evaluator needs it', async () => {
  await withMock(async ({ call }) => {
    const rubric = `${BASE}/challenges/c2/llm-grading-rubric`;
    const evaluator = `${BASE}/challenges/c2/llm-grading-evaluator`;
    assert.equal((await call(rubric)).status, 204);
    assert.equal((await (await call(evaluator)).json()).evaluator, 'INTERNAL');
    assert.equal((await call(evaluator, 'PUT', { evaluator: 'LLM' })).status, 400);

    const template = await (await call(`${BASE}/llm-grading-rubric-template`)).json();
    assert.equal((await call(rubric, 'PUT', { ...template, criteria: [] })).status, 400);
    const saved = await (await call(rubric, 'PUT', template)).json();
    assert.equal(saved.rubric_version, 1);
    assert.equal((await call(rubric)).status, 200);
    assert.equal(
      (await (await call(evaluator, 'PUT', { evaluator: 'LLM' })).json()).evaluator,
      'LLM',
    );
  });
});

test('the course reads ai_enabled true unless PRACTICAL_RUBRIC_AI is off', async () => {
  await withMock(async ({ call }) => {
    const page = await (await call('/api/course/course-cohorts/me?page=0&size=100')).json();
    assert.equal(page.total_elements, 1);
    assert.equal(page.content[0].id, 'mock-course-cohort');
    assert.equal(page.content[0].professor_role, 'PROFESSOR');
    assert.equal((await (await call('/api/course/course-cohorts/k1')).json()).ai_enabled, true);
    process.env.PRACTICAL_RUBRIC_AI = 'off';
    try {
      assert.equal((await (await call('/api/course/course-cohorts/k1')).json()).ai_enabled, false);
    } finally {
      delete process.env.PRACTICAL_RUBRIC_AI;
    }
  });
});

const PLAN = `${BASE}/challenges/p1/grading-plan`;

const planItem = (itemId, weight, extra = {}) => ({
  item_id: itemId,
  source: 'DETERMINISTIC',
  ref_type: 'DIMENSION',
  ref_id: itemId.toUpperCase(),
  weight,
  priority: 1,
  minimum: null,
  configuration: { label: '', description: '', params: {} },
  ...extra,
});

const llmItem = (itemId, weight) =>
  planItem(itemId, weight, {
    source: 'NON_DETERMINISTIC',
    ref_type: 'LLM_CRITERION',
    ref_id: itemId,
    configuration: { label: 'Names', description: 'Clear names', params: {} },
  });

const planOf = (items, extra = {}) => ({
  schema_version: 1,
  language: 'JAVA',
  passing_threshold: 60,
  items,
  instruction_sections: [],
  ...extra,
});

test('the grading plan is empty until saved and a plan without AI items activates at once', async () => {
  await withMock(async ({ call }) => {
    assert.deepEqual(await (await call(PLAN)).json(), {
      candidate: null,
      active: null,
      pending_prompt_item_ids: [],
    });
    const saved = await call(PLAN, 'PUT', {
      expected_candidate_version_id: null,
      document: planOf([planItem('correctness', 100)]),
    });
    assert.equal(saved.status, 200);
    const body = await saved.json();
    assert.equal(body.candidate.version, 1);
    assert.equal(body.active.plan_version_id, body.candidate.plan_version_id);
    assert.deepEqual(body.pending_prompt_item_ids, []);
    assert.ok(body.candidate.document.items[0].configuration.label);
  });
});

test('the grading plan answers 409 for a stale candidate id', async () => {
  await withMock(async ({ call }) => {
    const document = planOf([planItem('correctness', 100)]);
    await call(PLAN, 'PUT', { expected_candidate_version_id: null, document });
    const stale = await call(PLAN, 'PUT', { expected_candidate_version_id: null, document });
    assert.equal(stale.status, 409);
    assert.equal((await stale.json()).code, 'CONFLICT');
  });
});

test('the grading plan rejects a weight out of range per field and a wrong total as a whole', async () => {
  await withMock(async ({ call }) => {
    const range = await call(PLAN, 'PUT', {
      expected_candidate_version_id: null,
      document: planOf([planItem('correctness', 50), planItem('style', 150)]),
    });
    assert.equal(range.status, 400);
    const problem = await range.json();
    assert.equal(problem.code, 'VALIDATION_ERROR');
    assert.deepEqual(problem.errors[0].field, 'document.items[1].weight');
    assert.equal(problem.errors[0].code, 'VALIDATION_OUT_OF_RANGE');

    const total = await call(PLAN, 'PUT', {
      expected_candidate_version_id: null,
      document: planOf([planItem('correctness', 50), planItem('style', 40)]),
    });
    assert.equal(total.status, 400);
    const generic = await total.json();
    assert.equal(generic.code, 'PRACTICAL_EVALUATION_RUBRIC_INVALID');
    assert.equal(generic.errors, undefined);
  });
});

test('the grading-plan simulation previews an unsaved plan and does not save it', async () => {
  await withMock(async ({ call }) => {
    const document = planOf([planItem('correctness', 70, { minimum: 60 }), planItem('style', 30)]);
    const path = `${PLAN}/simulations`;
    const response = await call(path, 'POST', {
      document,
      cases: [
        {
          case_id: 'strong',
          label: 'Buen resultado',
          items: [
            { item_id: 'correctness', state: 'EVALUATED', score: 80 },
            { item_id: 'style', state: 'NOT_APPLICABLE' },
          ],
        },
      ],
    });

    assert.equal(response.status, 200);
    const result = await response.json();
    assert.equal(result.passing_threshold, 60);
    assert.equal(result.cases[0].automatic_grade, 80);
    assert.equal(result.cases[0].suggested_pass, true);
    assert.equal(result.cases[0].reason, 'PASSED');
    assert.equal(result.cases[0].items[1].effective_weight, 0);
    assert.equal(result.cases[0].items[1].state, 'NOT_APPLICABLE');
    assert.equal(response.headers.get('cache-control'), 'no-store');

    const stored = await (await call(PLAN)).json();
    assert.equal(stored.candidate, null);
    assert.equal(stored.active, null);
  });
});

test('the grading-plan simulation validates case count, ids and AI integer scores', async () => {
  await withMock(async ({ call }) => {
    const document = planOf([planItem('correctness', 60), llmItem('names', 40)]);
    const badAiScore = await call(`${PLAN}/simulations`, 'POST', {
      document,
      cases: [
        {
          case_id: 'fractional-ai',
          items: [
            { item_id: 'correctness', state: 'EVALUATED', score: 50 },
            { item_id: 'names', state: 'EVALUATED', score: 80.5 },
          ],
        },
      ],
    });
    assert.equal(badAiScore.status, 400);
    assert.equal((await badAiScore.json()).code, 'VALIDATION_ERROR');

    const tooMany = await call(`${PLAN}/simulations`, 'POST', {
      document,
      cases: Array.from({ length: 21 }, (_, index) => ({ case_id: `case-${index}`, items: [] })),
    });
    assert.equal(tooMany.status, 400);
  });
});

test('an AI item keeps the plan as candidate until its prompt is approved', async () => {
  await withMock(async ({ call }) => {
    const saved = await (
      await call(PLAN, 'PUT', {
        expected_candidate_version_id: null,
        document: planOf([planItem('correctness', 60), llmItem('names', 40)]),
      })
    ).json();
    assert.equal(saved.active, null);
    assert.deepEqual(saved.pending_prompt_item_ids, ['names']);

    const version = saved.candidate.plan_version_id;
    const [entry] = await (await call(`${PLAN}/versions/${version}/prompts`)).json();
    assert.equal(entry.item_id, 'names');
    assert.equal(entry.prompt.approval_status, 'PENDING');
    assert.ok(entry.prompt.system_instructions);

    const wrong = await call(`${PLAN}/versions/${version}/items/names/prompt/approval`, 'PUT', {
      rubric_version_id: entry.prompt.rubric_version_id,
      preview_sha256: 'stale',
    });
    assert.equal(wrong.status, 400);

    const approval = {
      rubric_version_id: entry.prompt.rubric_version_id,
      preview_sha256: entry.prompt.preview_sha256,
    };
    const approved = await call(
      `${PLAN}/versions/${version}/items/names/prompt/approval`,
      'PUT',
      approval,
    );
    assert.equal(approved.status, 200);
    assert.equal((await approved.json()).prompt.approval_status, 'APPROVED');
    assert.equal(
      (await call(`${PLAN}/versions/${version}/items/names/prompt/approval`, 'PUT', approval))
        .status,
      200,
    );

    const after = await (await call(PLAN)).json();
    assert.deepEqual(after.pending_prompt_item_ids, []);
    assert.equal(after.active.plan_version_id, version);
  });
});

test('the catalog leaves out the criteria a language cannot grade when asked with one', async () => {
  await withMock(async ({ call }) => {
    const ids = body => body.categories.flatMap(c => c.criteria.map(item => item.id));
    const all = ids(await (await call(`${BASE}/criteria-catalog`)).json());
    const js = ids(await (await call(`${BASE}/criteria-catalog?language=JAVASCRIPT`)).json());
    assert.ok(all.includes('inheritance_polymorphism'));
    assert.ok(!js.includes('inheritance_polymorphism'));
  });
});

const GENERIC = 'PRACTICAL_EVALUATION_RUBRIC_INVALID';
const putPlan = (call, document) =>
  call(PLAN, 'PUT', { expected_candidate_version_id: null, document });
const styleItem = (weight, params) =>
  planItem('style', weight, { configuration: { label: '', description: '', params } });
const catalogItem = (weight, params, refId = 'short_functions') =>
  planItem(refId, weight, {
    ref_type: 'CATALOG_CRITERION',
    ref_id: refId,
    configuration: { label: '', description: '', params },
  });

test('the grading plan rejects unsupported or empty style checks and extra dimension params', async () => {
  await withMock(async ({ call }) => {
    for (const params of [{ style_checks: ['NOPE'] }, { style_checks: [] }, { other: 1 }]) {
      const rejected = await putPlan(
        call,
        planOf([planItem('correctness', 50), styleItem(50, params)]),
      );
      assert.equal(rejected.status, 400);
      assert.equal((await rejected.json()).code, GENERIC);
    }
    const defaults = await putPlan(call, planOf([planItem('correctness', 50), styleItem(50, {})]));
    assert.equal(defaults.status, 200);
    const body = await defaults.json();
    assert.ok(body.candidate.document.items[1].configuration.params.style_checks.length > 0);
    const withParams = await call(PLAN, 'PUT', {
      expected_candidate_version_id: body.candidate.plan_version_id,
      document: planOf([
        {
          ...planItem('correctness', 100),
          configuration: { label: '', description: '', params: { x: 1 } },
        },
      ]),
    });
    assert.equal(withParams.status, 400);
  });
});

test('the grading plan rejects the same source, type and reference twice', async () => {
  await withMock(async ({ call }) => {
    const twice = await putPlan(
      call,
      planOf([planItem('correctness', 50), planItem('again', 50, { ref_id: 'CORRECTNESS' })]),
    );
    assert.equal(twice.status, 400);
    assert.equal((await twice.json()).code, GENERIC);
  });
});

test('the grading plan validates catalog params, fills defaults and refuses what the language cannot grade', async () => {
  await withMock(async ({ call }) => {
    const filledIn = await putPlan(
      call,
      planOf([planItem('correctness', 70), catalogItem(30, {})]),
    );
    assert.equal(filledIn.status, 200);
    const stored = await filledIn.json();
    assert.equal(stored.candidate.document.items[1].configuration.params.max_statements, 25);
  });
  await withMock(async ({ call }) => {
    const outOfRange = await putPlan(
      call,
      planOf([planItem('correctness', 70), catalogItem(30, { max_statements: 999 })]),
    );
    assert.equal(outOfRange.status, 400);
    assert.equal((await outOfRange.json()).code, GENERIC);
    const unknown = await putPlan(
      call,
      planOf([planItem('correctness', 70), catalogItem(30, { nope: 1 })]),
    );
    assert.equal(unknown.status, 400);
    const missing = await putPlan(
      call,
      planOf([planItem('correctness', 70), catalogItem(30, {}, 'missing')]),
    );
    assert.equal(missing.status, 400);
    const notForJs = await putPlan(
      call,
      planOf([planItem('correctness', 70), catalogItem(30, {}, 'inheritance_polymorphism')], {
        language: 'JAVASCRIPT',
      }),
    );
    assert.equal(notForJs.status, 400);
  });
});

test('the grading plan reports fields with the Java property paths of the backend', async () => {
  await withMock(async ({ call }) => {
    const threshold = await putPlan(
      call,
      planOf([planItem('correctness', 100)], { passing_threshold: 150 }),
    );
    assert.equal((await threshold.json()).errors[0].field, 'document.passingThreshold');
    const blank = llmItem('names', 40);
    blank.configuration.label = '';
    const label = await putPlan(call, planOf([planItem('correctness', 60), blank]));
    assert.equal((await label.json()).errors[0].field, 'document.items[1].configuration.label');
  });
});

test('saving the same content again reuses the candidate version', async () => {
  await withMock(async ({ call }) => {
    const document = planOf([planItem('correctness', 100)]);
    const first = await (await putPlan(call, document)).json();
    const again = await (
      await call(PLAN, 'PUT', {
        expected_candidate_version_id: first.candidate.plan_version_id,
        document,
      })
    ).json();
    assert.equal(again.candidate.plan_version_id, first.candidate.plan_version_id);
    assert.equal(again.candidate.version, 1);
    const changed = await (
      await call(PLAN, 'PUT', {
        expected_candidate_version_id: first.candidate.plan_version_id,
        document: planOf([planItem('correctness', 100)], { passing_threshold: 70 }),
      })
    ).json();
    assert.equal(changed.candidate.version, 2);
  });
});
