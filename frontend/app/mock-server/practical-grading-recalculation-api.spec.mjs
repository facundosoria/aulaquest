import assert from 'node:assert/strict';
import { test } from 'node:test';
import express from 'express';

import {
  DEMO_ACTIVE_PLAN_VERSIONS,
  registerGradingPlanMock,
} from './practical-grading-plan-api.mjs';
import { registerGradingRecalculationMock } from './practical-grading-recalculation-api.mjs';

const BASE = '/api/practical-challenge';
const ACTIVE_VARIANT_PLAN = DEMO_ACTIVE_PLAN_VERSIONS['demo-pool-variant-1'];
const ACTIVE_BASE_PLAN = DEMO_ACTIVE_PLAN_VERSIONS['demo-pool'];

/**
 * Starts the recalculation mock (and the grading plan mock it reads the active versions from) on a free port.
 * @param {(origin: string) => Promise<void>} run
 * @param {{ runningMs?: number }} options
 */
async function withMock(run, { runningMs = 0 } = {}) {
  const app = express();
  app.use(express.json());
  const requireSession = () => true;
  registerGradingPlanMock(app, {
    BASE,
    requireSession,
    problem: () => {},
    criteria: [],
    styleChecks: [],
  });
  registerGradingRecalculationMock(app, { requireSession, runningMs });
  const server = app.listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  try {
    await run(`http://127.0.0.1:${server.address().port}${BASE}`);
  } finally {
    server.close();
  }
}

const json = async response => ({ status: response.status, body: await response.json() });

const preview = (origin, challenge, planVersionId) =>
  fetch(
    `${origin}/challenges/${challenge}/grading-recalculations/preview?plan_version_id=${planVersionId}`,
  ).then(json);

const start = (origin, challenge, body) =>
  fetch(`${origin}/challenges/${challenge}/grading-recalculations`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify(body),
  }).then(json);

const resolve = (origin, recalculationId, attemptId, resolution) =>
  fetch(`${origin}/grading-recalculations/${recalculationId}/items/${attemptId}/resolution`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ resolution }),
  }).then(json);

test('the demo rows have an active plan version to recalculate with', async () => {
  await withMock(async origin => {
    const variant = await json(
      await fetch(`${origin}/challenges/demo-pool-variant-1/grading-plan`),
    );
    const base = await json(await fetch(`${origin}/challenges/demo-pool/grading-plan`));

    assert.equal(variant.body.active.plan_version_id, ACTIVE_VARIANT_PLAN);
    assert.equal(base.body.active.plan_version_id, ACTIVE_BASE_PLAN);
    assert.equal(variant.body.active.document.items.length, 2);
  });
});

test('a row without a seeded plan version has no active version', async () => {
  await withMock(async origin => {
    const state = await json(await fetch(`${origin}/challenges/other-row/grading-plan`));

    assert.equal(state.body.active, null);
  });
});

test('the preview of the compatible row counts five affected attempts and changes nothing', async () => {
  await withMock(async origin => {
    const { status, body } = await preview(origin, 'demo-pool-variant-1', ACTIVE_VARIANT_PLAN);

    assert.equal(status, 200);
    assert.equal(body.affected_count, 5);
    assert.equal(body.compatible, true);
    assert.equal(body.pinned_versions[0].attempt_count, 5);
    assert.deepEqual(body.pinned_versions[0].problems, []);
  });
});

test('the preview of the incompatible row lists the problems of each pinned version', async () => {
  await withMock(async origin => {
    const { status, body } = await preview(origin, 'demo-pool', ACTIVE_BASE_PLAN);

    assert.equal(status, 200);
    assert.equal(body.compatible, false);
    assert.equal(body.affected_count, 2);
    assert.deepEqual(
      body.pinned_versions[0].problems.map(problem => problem.code),
      ['NEW_ITEM', 'MINIMUM_OR_THRESHOLD_CHANGED'],
    );
    assert.equal(body.pinned_versions[0].problems[1].item_id, null);
  });
});

test('a plan version that is not the active one is refused with an empty problems list', async () => {
  await withMock(async origin => {
    const { status, body } = await preview(
      origin,
      'demo-pool-variant-1',
      '6f1c2a10-0000-4000-8000-0000000000ff',
    );

    assert.equal(status, 422);
    assert.equal(body.code, 'PRACTICAL_GRADING_RECALCULATION_REJECTED');
    assert.deepEqual(body.params.problems, []);
  });
});

test('a row outside the demo pool answers 404 as an unknown one does', async () => {
  await withMock(async origin => {
    const { status, body } = await preview(origin, 'unknown-row', ACTIVE_VARIANT_PLAN);

    assert.equal(status, 404);
    assert.equal(body.code, 'PRACTICAL_CHALLENGE_NOT_FOUND');
  });
});

test('a preview without a valid plan version is a validation error', async () => {
  await withMock(async origin => {
    const response = await fetch(
      `${origin}/challenges/demo-pool-variant-1/grading-recalculations/preview`,
    );

    assert.equal(response.status, 400);
    assert.equal((await response.json()).code, 'VALIDATION_ERROR');
  });
});

test('a recalculation answers 201 with the applied, unchanged, skipped and conflict outcomes', async () => {
  await withMock(async origin => {
    const { status, body } = await start(origin, 'demo-pool-variant-1', {
      plan_version_id: ACTIVE_VARIANT_PLAN,
      reason: 'Style weight changed',
    });

    assert.equal(status, 201);
    assert.equal(body.status, 'COMPLETED');
    assert.equal(body.requested_by, 'mock-professor');
    assert.equal(body.applied_count, 1);
    assert.equal(body.unchanged_count, 1);
    assert.equal(body.skipped_count, 1);
    assert.equal(body.conflict_count, 2);
    assert.deepEqual(
      body.items.map(item => item.status),
      ['APPLIED', 'UNCHANGED', 'SKIPPED', 'CONFLICT', 'CONFLICT'],
    );
    assert.equal(body.items[2].skip_reason, 'NO_ORIGINAL_RUN');
    assert.equal(body.items[3].base_revision, 2);
  });
});

test('a blank reason is a validation error and a reason with "reject" is refused with problems', async () => {
  await withMock(async origin => {
    const blank = await start(origin, 'demo-pool-variant-1', {
      plan_version_id: ACTIVE_VARIANT_PLAN,
      reason: '  ',
    });
    assert.equal(blank.status, 400);

    const refused = await start(origin, 'demo-pool-variant-1', {
      plan_version_id: ACTIVE_VARIANT_PLAN,
      reason: 'please reject',
    });
    assert.equal(refused.status, 422);
    assert.equal(refused.body.code, 'PRACTICAL_GRADING_RECALCULATION_REJECTED');
    assert.equal(refused.body.params.problems[0].item_id, 'keyword-check');
    assert.equal(refused.body.params.problems[0].code, 'REFERENCE_CHANGED');
  });
});

test('the incompatible row refuses the recalculation as a whole, with its problems and a blank item id', async () => {
  await withMock(async origin => {
    const { status, body } = await start(origin, 'demo-pool', {
      plan_version_id: ACTIVE_BASE_PLAN,
      reason: 'Threshold review',
    });

    assert.equal(status, 422);
    assert.equal(body.code, 'PRACTICAL_GRADING_RECALCULATION_REJECTED');
    assert.deepEqual(
      body.params.problems.map(problem => [problem.item_id, problem.code]),
      [
        ['keyword-check', 'NEW_ITEM'],
        ['', 'MINIMUM_OR_THRESHOLD_CHANGED'],
      ],
    );
  });
});

test('taking the recalculated grade of attempt-005 answers 409 ITEM_STALE, and keeping it still works', async () => {
  await withMock(async origin => {
    const created = await start(origin, 'demo-pool-variant-1', {
      plan_version_id: ACTIVE_VARIANT_PLAN,
      reason: 'Style weight changed',
    });
    const recalculationId = created.body.id;

    const stale = await resolve(origin, recalculationId, 'attempt-005', 'TAKE_RECALCULATED');
    assert.equal(stale.status, 409);
    assert.equal(stale.body.code, 'PRACTICAL_GRADING_RECALCULATION_ITEM_STALE');

    const kept = await resolve(origin, recalculationId, 'attempt-005', 'KEEP_MANUAL');
    assert.equal(kept.status, 200);
    assert.equal(kept.body.status, 'RESOLVED');
  });
});

test('a conflict can be resolved once; a second decision on it answers 409 (the stale path)', async () => {
  await withMock(async origin => {
    const created = await start(origin, 'demo-pool-variant-1', {
      plan_version_id: ACTIVE_VARIANT_PLAN,
      reason: 'Style weight changed',
    });
    const recalculationId = created.body.id;

    const first = await resolve(origin, recalculationId, 'attempt-004', 'KEEP_MANUAL');
    assert.equal(first.status, 200);
    assert.equal(first.body.status, 'RESOLVED');
    assert.equal(first.body.resolution, 'KEEP_MANUAL');
    assert.equal(first.body.resolved_by, 'mock-professor');

    const second = await resolve(origin, recalculationId, 'attempt-004', 'TAKE_RECALCULATED');
    assert.equal(second.status, 409);
    assert.equal(second.body.code, 'PRACTICAL_GRADING_RECALCULATION_CONFLICT');
  });
});

test('deciding an outcome that was never a conflict answers 409, and an unknown attempt answers 404', async () => {
  await withMock(async origin => {
    const created = await start(origin, 'demo-pool-variant-1', {
      plan_version_id: ACTIVE_VARIANT_PLAN,
      reason: 'Style weight changed',
    });

    const applied = await resolve(origin, created.body.id, 'attempt-001', 'TAKE_RECALCULATED');
    assert.equal(applied.status, 409);

    const missing = await resolve(origin, created.body.id, 'attempt-999', 'KEEP_MANUAL');
    assert.equal(missing.status, 404);
    assert.equal(missing.body.code, 'PRACTICAL_GRADING_RECALCULATION_NOT_FOUND');
  });
});

test('an unknown recalculation answers 404 when read or decided', async () => {
  await withMock(async origin => {
    const read = await json(
      await fetch(`${origin}/grading-recalculations/00000000-0000-4000-8000-000000000000`),
    );
    assert.equal(read.status, 404);
    assert.equal(read.body.code, 'PRACTICAL_GRADING_RECALCULATION_NOT_FOUND');

    const decided = await resolve(
      origin,
      '00000000-0000-4000-8000-000000000000',
      'attempt-004',
      'KEEP_MANUAL',
    );
    assert.equal(decided.status, 404);
  });
});

test('a running recalculation answers RUNNING with no outcomes and keeps it until its run is over', async () => {
  await withMock(
    async origin => {
      const created = await start(origin, 'demo-pool-variant-1', {
        plan_version_id: ACTIVE_VARIANT_PLAN,
        reason: 'running check',
      });
      assert.equal(created.status, 201);
      assert.equal(created.body.status, 'RUNNING');
      assert.equal(created.body.finished_at, null);
      assert.deepEqual(created.body.items, []);

      const still = await json(await fetch(`${origin}/grading-recalculations/${created.body.id}`));
      assert.equal(still.body.status, 'RUNNING');
      assert.deepEqual(still.body.items, []);
    },
    { runningMs: 60_000 },
  );
});

test('a running recalculation reads as COMPLETED with its outcomes once the run is over', async () => {
  await withMock(
    async origin => {
      const created = await start(origin, 'demo-pool-variant-1', {
        plan_version_id: ACTIVE_VARIANT_PLAN,
        reason: 'running check',
      });
      await new Promise(resolve => setTimeout(resolve, 40));

      const later = await json(await fetch(`${origin}/grading-recalculations/${created.body.id}`));
      assert.equal(later.body.status, 'COMPLETED');
      assert.equal(later.body.items.length, 5);
      assert.notEqual(later.body.finished_at, null);
    },
    { runningMs: 20 },
  );
});
