/**
 * Mock of the bulk grade recalculation of a challenge row (`GradingRecalculationController`, challenge-pools.md
 * section 7.3), for local development ONLY. Registered by `registerPracticalAuthoringMock` (opt-in with
 * `PRACTICAL_AUTHORING_MOCK=1`). State is in memory and resets on restart.
 *
 * Endpoints (base `/api/practical-challenge`, wire JSON snake_case like the real service):
 * - GET  challenges/:id/grading-recalculations/preview?plan_version_id=   changes nothing
 * - POST challenges/:id/grading-recalculations   { plan_version_id, reason }   201 with every outcome
 * - GET  grading-recalculations/:id
 * - POST grading-recalculations/:id/items/:attemptId/resolution   { resolution: KEEP_MANUAL | TAKE_RECALCULATED }
 *
 * Demo rows, the pool of `demo-pool` made by the authoring mock:
 * - demo-pool-variant-1  compatible. Preview: 5 affected attempts. A recalculation answers APPLIED (attempt-001),
 *                        UNCHANGED (attempt-002), SKIPPED NO_ORIGINAL_RUN (attempt-003) and two CONFLICT
 *                        (attempt-004 and attempt-005, graded by hand after the automatic grade).
 * - demo-pool            incompatible. Preview: 2 attempts graded with a version that has a new item and a changed
 *                        threshold, so `compatible` is false; the recalculation is refused with 422 and `problems`.
 *
 * Reason words on any demo row:
 * - "reject" in the reason: 422 PRACTICAL_GRADING_RECALCULATION_REJECTED with `params.problems` (the plan changed
 *   after the preview).
 * - "running" in the reason: 201 with status RUNNING and no outcomes; the same recalculation answers COMPLETED
 *   once `runningMs` have passed (default 3 s, PRACTICAL_RECALCULATION_MOCK_RUNNING_MS).
 *
 * Errors, as the backend answers them:
 * - 404 PRACTICAL_CHALLENGE_NOT_FOUND for a row outside the demo pool (the same answer as an unknown one).
 * - 422 PRACTICAL_GRADING_RECALCULATION_REJECTED with `params.problems` = [] for a plan version that is not the active one.
 * - 400 VALIDATION_ERROR for a missing plan version, a blank or too long reason, or an unknown resolution.
 * - 404 PRACTICAL_GRADING_RECALCULATION_NOT_FOUND for an unknown recalculation or an attempt outside it.
 * - 409 PRACTICAL_GRADING_RECALCULATION_CONFLICT when a decision is sent for an outcome that is not a conflict
 *   (already resolved, or no longer a conflict): this is the "recalculate again" path of the page.
 * - 409 PRACTICAL_GRADING_RECALCULATION_ITEM_STALE when `attempt-005` takes the recalculated grade (the grade
 *   changed after the recalculation): the same "recalculate again" path, with the code the backend uses.
 */
import { randomUUID } from 'node:crypto';
import { DEMO_ACTIVE_PLAN_VERSIONS } from './practical-grading-plan-api.mjs';

const BASE = '/api/practical-challenge';
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const REASON_MAX_LENGTH = 1000;
const MOCK_PROFESSOR = 'mock-professor';

/** A plan version that no longer exists as the active one: the earlier version the demo attempts were graded with. */
const PREVIOUS_PLAN_VERSION = '6f1c2a10-0000-4000-8000-00000000c001';
const PREVIOUS_BASE_PLAN_VERSION = '6f1c2a10-0000-4000-8000-00000000c002';

const iso = value => new Date(value).toISOString();

/** Per demo row: the active version, the pinned versions of the affected attempts and their outcomes. */
const DEMO_ROWS = {
  'demo-pool-variant-1': {
    activePlan: DEMO_ACTIVE_PLAN_VERSIONS['demo-pool-variant-1'],
    pinned: [{ planVersionId: PREVIOUS_PLAN_VERSION, attempts: 5, problems: [] }],
    outcomes: [
      {
        attempt_id: 'attempt-001',
        status: 'APPLIED',
        skip_reason: null,
        base_revision: 1,
        previous_quality: 62.5,
        new_quality: 71,
      },
      {
        attempt_id: 'attempt-002',
        status: 'UNCHANGED',
        skip_reason: null,
        base_revision: 1,
        previous_quality: 80,
        new_quality: 80,
      },
      {
        attempt_id: 'attempt-003',
        status: 'SKIPPED',
        skip_reason: 'NO_ORIGINAL_RUN',
        base_revision: 0,
        previous_quality: 40,
        new_quality: null,
      },
      {
        attempt_id: 'attempt-004',
        status: 'CONFLICT',
        skip_reason: null,
        base_revision: 2,
        previous_quality: 55,
        new_quality: 58.5,
      },
      {
        attempt_id: 'attempt-005',
        status: 'CONFLICT',
        skip_reason: null,
        base_revision: 3,
        previous_quality: 90,
        new_quality: 84,
      },
    ],
  },
  'demo-pool': {
    activePlan: DEMO_ACTIVE_PLAN_VERSIONS['demo-pool'],
    pinned: [
      {
        planVersionId: PREVIOUS_BASE_PLAN_VERSION,
        attempts: 2,
        problems: [
          {
            item_id: 'keyword-check',
            code: 'NEW_ITEM',
            message: 'The item keyword-check is new: its attempts would need re-evaluation.',
          },
          {
            item_id: null,
            code: 'MINIMUM_OR_THRESHOLD_CHANGED',
            message: 'The passing threshold changed.',
          },
        ],
      },
    ],
    outcomes: [],
  },
};

/**
 * @param app the Express app
 * @param options.requireSession the session guard of the mock server
 * @param options.runningMs how long a "running" recalculation stays RUNNING
 */
export function registerGradingRecalculationMock(
  app,
  {
    requireSession,
    runningMs = Number(process.env.PRACTICAL_RECALCULATION_MOCK_RUNNING_MS ?? 3000),
  },
) {
  /** recalculation id -> { header, outcomes: Map<attemptId, outcome>, runningUntil } */
  const recalculations = new Map();

  const problemBody = (res, status, slug, code, message, params = {}) =>
    res
      .status(status)
      .type('application/problem+json')
      .json({
        timestamp: new Date().toISOString(),
        type: `https://tpi.utn.frc/errors/${slug}`,
        title: slug,
        status,
        error: slug,
        message,
        detail: message,
        instance: '',
        request_id: randomUUID(),
        code,
        params,
      });

  const challengeRow = (req, res) => {
    if (!requireSession(req, res)) return null;
    const row = Object.hasOwn(DEMO_ROWS, req.params.id) ? DEMO_ROWS[req.params.id] : null;
    if (!row) {
      problemBody(
        res,
        404,
        'challenge-not-found',
        'PRACTICAL_CHALLENGE_NOT_FOUND',
        'The challenge does not exist or is not visible to the caller',
      );
    }
    return row;
  };

  const problemsOf = row => row.pinned.flatMap(version => version.problems);

  const outcomeView = outcome => ({
    attempt_id: outcome.attempt_id,
    status: outcome.status,
    skip_reason: outcome.skip_reason,
    base_revision: outcome.base_revision,
    previous_quality: outcome.previous_quality,
    new_quality: outcome.new_quality,
    resolution: outcome.resolution ?? null,
    resolved_by: outcome.resolved_by ?? null,
    resolved_at: outcome.resolved_at ?? null,
  });

  const recalculationView = recalculation => {
    const { header, outcomes, runningUntil } = recalculation;
    const running = runningUntil !== null && Date.now() < runningUntil;
    const items = running ? [] : [...outcomes.values()].map(outcomeView);
    const count = status => items.filter(item => item.status === status).length;
    return {
      id: header.id,
      challenge_id: header.challenge_id,
      plan_version_id: header.plan_version_id,
      requested_by: MOCK_PROFESSOR,
      reason: header.reason,
      status: running ? 'RUNNING' : 'COMPLETED',
      affected_count: running ? 0 : header.affected_count,
      applied_count: count('APPLIED'),
      unchanged_count: count('UNCHANGED'),
      conflict_count: count('CONFLICT'),
      skipped_count: count('SKIPPED'),
      created_at: header.created_at,
      finished_at: running ? null : header.finished_at,
      items,
    };
  };

  app.get(`${BASE}/challenges/:id/grading-recalculations/preview`, (req, res) => {
    const row = challengeRow(req, res);
    if (!row) return;
    const planVersionId = req.query.plan_version_id;
    if (typeof planVersionId !== 'string' || !UUID.test(planVersionId)) {
      problemBody(
        res,
        400,
        'validation-error',
        'VALIDATION_ERROR',
        'plan_version_id must be a UUID.',
      );
      return;
    }
    if (planVersionId !== row.activePlan) {
      problemBody(
        res,
        422,
        'grading-recalculation-rejected',
        'PRACTICAL_GRADING_RECALCULATION_REJECTED',
        'The plan version is not the active version of the challenge',
        { problems: [] },
      );
      return;
    }
    res.set('Cache-Control', 'no-store').json({
      challenge_id: req.params.id,
      plan_version_id: planVersionId,
      affected_count: row.pinned.reduce((sum, version) => sum + version.attempts, 0),
      compatible: problemsOf(row).length === 0,
      pinned_versions: row.pinned.map(version => ({
        plan_version_id: version.planVersionId,
        attempt_count: version.attempts,
        problems: version.problems,
      })),
    });
  });

  app.post(`${BASE}/challenges/:id/grading-recalculations`, (req, res) => {
    const row = challengeRow(req, res);
    if (!row) return;
    const { plan_version_id: planVersionId, reason } = req.body ?? {};
    if (typeof planVersionId !== 'string' || !UUID.test(planVersionId)) {
      problemBody(
        res,
        400,
        'validation-error',
        'VALIDATION_ERROR',
        'plan_version_id must be a UUID.',
      );
      return;
    }
    if (
      typeof reason !== 'string' ||
      reason.trim() === '' ||
      reason.trim().length > REASON_MAX_LENGTH
    ) {
      problemBody(res, 400, 'validation-error', 'VALIDATION_ERROR', 'The reason is required.');
      return;
    }
    if (planVersionId !== row.activePlan) {
      problemBody(
        res,
        422,
        'grading-recalculation-rejected',
        'PRACTICAL_GRADING_RECALCULATION_REJECTED',
        'The plan version is not the active version of the challenge',
        { problems: [] },
      );
      return;
    }
    const problems = problemsOf(row);
    const refused = reason.includes('reject')
      ? [
          {
            item_id: 'keyword-check',
            code: 'REFERENCE_CHANGED',
            message: 'The source of the item keyword-check changed after the preview.',
          },
        ]
      : problems;
    if (refused.length > 0) {
      problemBody(
        res,
        422,
        'grading-recalculation-rejected',
        'PRACTICAL_GRADING_RECALCULATION_REJECTED',
        'The plan version cannot recalculate the graded attempts',
        {
          problems: refused.map(problem => ({
            item_id: problem.item_id ?? '',
            code: problem.code,
            message: problem.message,
          })),
        },
      );
      return;
    }

    const running = reason.includes('running');
    const id = randomUUID();
    const now = Date.now();
    const outcomes = row.outcomes.map(outcome => structuredClone(outcome));
    const recalculation = {
      header: {
        id,
        challenge_id: req.params.id,
        plan_version_id: planVersionId,
        reason: reason.trim(),
        affected_count: row.pinned.reduce((sum, version) => sum + version.attempts, 0),
        created_at: iso(now),
        finished_at: running ? null : iso(now),
      },
      // A running recalculation keeps its outcomes back until it finishes, as the backend writes them during the run.
      outcomes: new Map(running ? [] : outcomes.map(outcome => [outcome.attempt_id, outcome])),
      pending: running ? outcomes : [],
      runningUntil: running ? now + runningMs : null,
    };
    recalculations.set(id, recalculation);
    res.status(201).set('Cache-Control', 'no-store').json(recalculationView(recalculation));
  });

  app.get(`${BASE}/grading-recalculations/:id`, (req, res) => {
    if (!requireSession(req, res)) return;
    const recalculation = recalculations.get(req.params.id);
    if (!recalculation) {
      problemBody(
        res,
        404,
        'grading-recalculation-not-found',
        'PRACTICAL_GRADING_RECALCULATION_NOT_FOUND',
        'The grading recalculation does not exist',
      );
      return;
    }
    if (recalculation.runningUntil !== null && Date.now() >= recalculation.runningUntil) {
      // The run is over: its outcomes become visible, and they are kept from now on.
      recalculation.runningUntil = null;
      recalculation.header.finished_at = iso(Date.now());
      for (const outcome of recalculation.pending) {
        recalculation.outcomes.set(outcome.attempt_id, outcome);
      }
      recalculation.pending = [];
    }
    res.set('Cache-Control', 'no-store').json(recalculationView(recalculation));
  });

  app.post(`${BASE}/grading-recalculations/:id/items/:attemptId/resolution`, (req, res) => {
    if (!requireSession(req, res)) return;
    const recalculation = recalculations.get(req.params.id);
    if (!recalculation) {
      problemBody(
        res,
        404,
        'grading-recalculation-not-found',
        'PRACTICAL_GRADING_RECALCULATION_NOT_FOUND',
        'The grading recalculation does not exist',
      );
      return;
    }
    const resolution = req.body?.resolution;
    if (resolution !== 'KEEP_MANUAL' && resolution !== 'TAKE_RECALCULATED') {
      problemBody(res, 400, 'validation-error', 'VALIDATION_ERROR', 'resolution is not valid.');
      return;
    }
    const outcome = recalculation.outcomes.get(req.params.attemptId);
    if (!outcome) {
      problemBody(
        res,
        404,
        'grading-recalculation-not-found',
        'PRACTICAL_GRADING_RECALCULATION_NOT_FOUND',
        'The attempt is not part of the recalculation',
      );
      return;
    }
    if (outcome.status !== 'CONFLICT') {
      problemBody(
        res,
        409,
        'grading-recalculation-conflict',
        'PRACTICAL_GRADING_RECALCULATION_CONFLICT',
        'Only a conflict can be resolved',
      );
      return;
    }
    // The grade of attempt-005 "changed after the recalculation": taking the recalculated one is stale.
    if (resolution === 'TAKE_RECALCULATED' && outcome.attempt_id === 'attempt-005') {
      problemBody(
        res,
        409,
        'grading-recalculation-item-stale',
        'PRACTICAL_GRADING_RECALCULATION_ITEM_STALE',
        'The attempt grade changed after the recalculation; recalculate again',
      );
      return;
    }
    outcome.status = 'RESOLVED';
    outcome.resolution = resolution;
    outcome.resolved_by = MOCK_PROFESSOR;
    outcome.resolved_at = iso(Date.now());
    res.set('Cache-Control', 'no-store').json(outcomeView(outcome));
  });
}
