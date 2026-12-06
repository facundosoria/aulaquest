/**
 * Opt-in mock of the professor authoring API of tpi-practical-challenge with asynchronous
 * repository provisioning (contract C2 of the instant-workspace feature), for local
 * development ONLY. See `practical-authoring-api.md` for how to run it.
 *
 * Enabled with `PRACTICAL_AUTHORING_MOCK=1`. Wire JSON is snake_case, like the real service.
 * State is in memory and resets on restart.
 *
 * Scenarios, picked by challenge id (any other id behaves as `default`):
 * - default           create -> PROVISIONING -> READY after ~4 s (PRACTICAL_AUTHORING_MOCK_READY_MS)
 * - demo-failed       PROVISIONING for 2 s, then FAILED; "Reintentar" -> PROVISIONING -> READY
 * - demo-mismatch     READY with `baseline_matches=false`: the repository changed Util.java
 * - demo-conflict     READY with `baseline_matches=false`: the repository changed Main.java
 * - demo-ready        already READY, nothing to wait for; a variant can be added from the "Variantes" tab
 * - demo-pool         READY base with two variants: variant 1 READY, variant 2 FAILED (retry -> READY after 3 s)
 *
 * Rules the mock reproduces:
 * - `template/files` answers a bare array; while PROVISIONING it adds `X-Template-Source: SNAPSHOT`
 *   and `X-Template-Snapshot-Id`;
 * - `template/sync` answers 409 `challenge-provisioning` + `Retry-After` unless READY;
 * - `template/sync` requires a nonblank JSON `commit_message`; a `?message=` query never substitutes it;
 * - `template/sync` of `demo-validating` answers 202 once, then commits when the same operation id resumes;
 * - the statement `PATCH` works in every state;
 * - `GET /challenges/:id` of an id that was never created answers 404, except the demo ids, which
 *   are created on first touch so they can be opened directly in the editor.
 */
import { randomUUID } from 'node:crypto';
import {
  registerAutoGradingAuthoringMock,
  AUTO_GRADING_FILES,
} from './auto-grading-authoring-api.mjs';
import { registerBugFixAuthoringMock } from './bug-fix-authoring-api.mjs';
import { registerGradingRecalculationMock } from './practical-grading-recalculation-api.mjs';

const BASE = '/api/practical-challenge';
const SNAPSHOT_ID = 'mock-base-commit-0001';
const DEMO_IDS = [
  'demo-failed',
  'demo-mismatch',
  'demo-conflict',
  'demo-ready',
  'demo-bug-hunting',
  'demo-code-completion',
  'demo-validating',
  'demo-pool',
  'demo-auto-grading',
];

const MAIN_PATH = 'src/main/java/ar/edu/utn/Main.java';
const UTIL_PATH = 'src/main/java/ar/edu/utn/Util.java';
const TEST_PATH = 'src/test/java/ar/edu/utn/visible/MainTest.java';
const HIDDEN_PATH = 'tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java';

const snapshotFiles = () => [
  {
    path: MAIN_PATH,
    content:
      'package ar.edu.utn;\n\npublic class Main {\n    public static void main(String[] args) {\n        System.out.println("Hello");\n    }\n}\n',
  },
  { path: UTIL_PATH, content: 'package ar.edu.utn;\n\npublic class Util {\n}\n' },
  {
    path: TEST_PATH,
    content: 'package ar.edu.utn.visible;\n\nclass MainTest {\n}\n',
  },
  {
    path: HIDDEN_PATH,
    content: 'package ar.edu.utn.hidden;\n\nclass HiddenTest {\n}\n',
  },
];

/** Files the generated repository ends up with, which may differ from the snapshot. */
const repositoryFiles = scenario => {
  const files = snapshotFiles();
  const edit = (path, suffix) => {
    const file = files.find(item => item.path === path);
    if (file) file.content += suffix;
  };
  if (scenario === 'demo-mismatch') edit(UTIL_PATH, '// updated in the base template\n');
  if (scenario === 'demo-conflict') edit(MAIN_PATH, '// updated in the base template\n');
  return files;
};

export function registerPracticalAuthoringMock(app, { requireSession }) {
  registerBugFixAuthoringMock(app, { requireSession });
  registerGradingRecalculationMock(app, { requireSession });
  registerAutoGradingAuthoringMock(app, { requireSession });
  // Keep the authenticated shell quiet while previewing authoring without other services.
  for (const endpoint of [
    '/api/backoffice/system-settings',
    '/api/notifications/chat/channels',
    '/api/notifications/chat/conversations',
  ]) {
    app.get(endpoint, (req, res) => {
      if (requireSession(req, res)) res.json([]);
    });
  }
  app.get('/api/notifications/unread-count', (req, res) => {
    if (requireSession(req, res)) res.json({ count: 0 });
  });
  app.get('/api/notifications/chat/unread', (req, res) => {
    if (requireSession(req, res)) res.json({ total: 0, channels: [] });
  });
  app.get('/api/notifications/stream', (req, res) => {
    if (!requireSession(req, res)) return;
    res.set('Content-Type', 'text/event-stream').set('Cache-Control', 'no-cache');
    res.write(': authoring preview\n\n');
  });
  app.get(`${BASE}/languages`, (req, res) => {
    if (!requireSession(req, res)) return;
    res.json([
      {
        code: 'JAVA',
        name: 'Java',
        extensions: ['java'],
        default_file: 'Main.java',
        applicable_dimensions: [],
        available_style_checks: [],
        default_style_checks: [],
      },
    ]);
  });
  const readyAfterMs = Number(process.env.PRACTICAL_AUTHORING_MOCK_READY_MS ?? 4000);
  const failAfterMs = 2000;
  const retryReadyMs = 3000;
  /** id -> challenge state */
  const challenges = new Map();

  const create = (id, extra = {}) => {
    const state = {
      id,
      title: `Challenge ${id}`,
      statement: 'Write a program that prints the sum of two numbers.',
      scenario: DEMO_IDS.includes(id) ? id : 'default',
      createdAt: Date.now(),
      retriedAt: null,
      committed: null,
      type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
      courseCohortId: DEMO_IDS.includes(id) ? 'mock-course-cohort' : null,
      /** Base challenge of a variant, or null for a challenge that is not a variant. */
      variantOf: null,
      /** Variant ids of a base, in creation order. */
      variantIds: [],
      ...extra,
    };
    if (id === 'demo-auto-grading') {
      state.committed = [...snapshotFiles(), ...AUTO_GRADING_FILES];
    }
    if (
      ['demo-ready', 'demo-validating', 'demo-pool', 'demo-auto-grading'].includes(state.scenario)
    ) {
      state.createdAt -= readyAfterMs;
    }
    if (id === 'demo-bug-hunting' || id === 'demo-code-completion') {
      const bugHunting = id === 'demo-bug-hunting';
      state.type = bugHunting ? 'BUG_HUNTING' : 'CODE_COMPLETION';
      state.title = bugHunting
        ? 'Encuentra el bug: suma de enteros'
        : 'Completa la suma de enteros';
      state.statement = bugHunting
        ? 'Identifica la línea que impide calcular correctamente la suma de dos enteros.'
        : 'Completa el código para devolver la suma de dos enteros.';
      state.createdAt -= readyAfterMs;
      state.committed = [
        {
          path: MAIN_PATH,
          content: `package ar.edu.utn;\n\npublic class Main {\n    public static int sum(int a, int b) {\n        return ${bugHunting ? 'a - b' : '/*@blank id=blank-1@*/'};\n    }\n}\n`,
        },
        { path: 'README.md', content: state.statement },
        {
          path: 'tests/answer-key.yml',
          content: JSON.stringify({
            schema_version: 1,
            type: state.type,
            source: MAIN_PATH,
            ...(bugHunting
              ? { bugs: [{ id: 'bug-1', lines: { from: 5, to: 5 } }] }
              : {
                  scoring_mode: 'ALL_OR_NOTHING',
                  blanks: [
                    { id: 'blank-1', options: ['a + b', 'a - b', 'a * b'], correct: 'a + b' },
                  ],
                }),
          }),
        },
      ];
    }
    challenges.set(id, state);
    if (id === 'demo-pool') {
      addVariant(state, { createdAt: Date.now() - readyAfterMs });
      addVariant(state, { scenario: 'demo-failed', createdAt: Date.now() - failAfterMs });
    }
    return state;
  };

  /**
   * Adds a variant to a READY base. The variant copies the base's title, statement, type, cohort and
   * saved files; it gets the next free `<base>-variant-<n>` id.
   */
  const addVariant = (base, extra = {}) => {
    let number = base.variantIds.length + 1;
    while (challenges.has(`${base.id}-variant-${number}`)) number += 1;
    const variant = create(`${base.id}-variant-${number}`, {
      title: base.title,
      statement: base.statement,
      type: base.type,
      courseCohortId: base.courseCohortId,
      committed: base.committed ? structuredClone(base.committed) : null,
      variantOf: base.id,
      ...extra,
    });
    base.variantIds.push(variant.id);
    return variant;
  };

  /** Pool rows of a challenge: the base first, then its variants in creation order. */
  const poolRows = state => {
    const base = state.variantOf ? challenges.get(state.variantOf) : state;
    return [base, ...base.variantIds.map(id => challenges.get(id))].map(row => ({
      id: row.id,
      challenge_id: base.id,
      provisioning_status: statusOf(row),
      name: row.name ?? null,
      creation_datetime: new Date(row.createdAt).toISOString(),
    }));
  };

  /** PROVISIONING | READY | FAILED, derived from the clock so no timers are needed. */
  const statusOf = state => {
    const now = Date.now();
    if (state.retriedAt !== null) {
      return now - state.retriedAt >= retryReadyMs ? 'READY' : 'PROVISIONING';
    }
    if (state.scenario === 'demo-failed') {
      return now - state.createdAt >= failAfterMs ? 'FAILED' : 'PROVISIONING';
    }
    return now - state.createdAt >= readyAfterMs ? 'READY' : 'PROVISIONING';
  };

  const detail = state => {
    const status = statusOf(state);
    return {
      id: state.id,
      title: state.title,
      statement: state.statement,
      difficulty: 'BASIC',
      type: state.type,
      language: 'JAVA',
      repository_url: `https://github.com/mock-org/challenge-${state.id}-template`,
      version_commit_sha: status === 'READY' ? 'mock-version-sha' : null,
      course_cohort_id: state.courseCohortId,
      provisioning_status: status,
      provisioning_error_code: status === 'FAILED' ? 'GITHUB_RATE_LIMIT' : null,
    };
  };

  const statusBody = state => {
    const status = statusOf(state);
    const mismatch = state.scenario === 'demo-mismatch' || state.scenario === 'demo-conflict';
    return {
      challenge_id: state.id,
      status,
      retryable: true,
      error_code: status === 'FAILED' ? 'GITHUB_RATE_LIMIT' : null,
      baseline_matches: status === 'READY' ? !mismatch : null,
      updated_at: new Date().toISOString(),
    };
  };

  const problem = (res, status, slug, detailText, headers = {}, extra = {}) => {
    for (const [name, value] of Object.entries(headers)) res.set(name, String(value));
    res
      .status(status)
      .type('application/problem+json')
      .json({
        type: `https://tpi.utn.frc/errors/${slug}`,
        title: slug,
        status,
        detail: detailText,
        instance: '',
        request_id: randomUUID(),
        ...extra,
      });
  };

  /** Resolves the challenge of the request, creating demo ids on first touch. */
  const find = (req, res) => {
    if (!requireSession(req, res)) return null;
    const { id } = req.params;
    // The seeded variants of demo-pool can be opened directly, before the base was touched.
    if (id.startsWith('demo-pool-variant-') && !challenges.has('demo-pool')) create('demo-pool');
    const state = challenges.get(id) ?? (DEMO_IDS.includes(id) ? create(id) : null);
    if (!state) {
      problem(res, 404, 'challenge-not-found', 'The challenge has not been prepared.');
      return null;
    }
    return state;
  };

  app.post(`${BASE}/challenges`, (req, res) => {
    if (!requireSession(req, res)) return;
    const id = req.body?.challenge_id;
    if (!id) {
      problem(res, 400, 'validation-error', 'challenge_id is required.');
      return;
    }
    const state =
      challenges.get(id) ?? create(id, { courseCohortId: req.body?.course_cohort_id ?? null });
    res.status(201).json(detail(state));
  });

  /**
   * Base challenges for the teacher catalog pool badge. Variants are not listed; `variant_count`
   * counts every pool row, the base included (1 for a challenge without variants). With
   * `course_cohort_id` only that cohort's bases are listed; without it, every base is.
   */
  app.get(`${BASE}/challenges`, (req, res) => {
    if (!requireSession(req, res)) return;
    for (const id of DEMO_IDS) {
      if (!challenges.has(id)) create(id);
    }
    const cohort =
      typeof req.query.course_cohort_id === 'string' ? req.query.course_cohort_id : null;
    res.json(
      [...challenges.values()]
        .filter(
          state => state.variantOf === null && (cohort === null || state.courseCohortId === cohort),
        )
        .map(state => ({
          id: state.id,
          title: state.title,
          difficulty: 'BASIC',
          creation_datetime: new Date(state.createdAt).toISOString(),
          test_count: null,
          variant_count: poolRows(state).length,
        })),
    );
  });

  app.get(`${BASE}/challenges/:id`, (req, res) => {
    const state = find(req, res);
    if (state) res.json(detail(state));
  });

  app.patch(`${BASE}/challenges/:id`, (req, res) => {
    const state = find(req, res);
    if (!state) return;
    if (typeof req.body?.statement === 'string') state.statement = req.body.statement;
    res.json(detail(state));
  });

  app.get(`${BASE}/challenges/:id/variants`, (req, res) => {
    const state = find(req, res);
    if (state) res.json(poolRows(state));
  });

  app.post(`${BASE}/challenges/:id/variants`, (req, res) => {
    const state = find(req, res);
    if (!state) return;
    if (state.variantOf) {
      problem(
        res,
        422,
        'PRACTICAL_CHALLENGE_VARIANT_NOT_ALLOWED',
        'A variant cannot have variants of its own.',
        {},
        { code: 'PRACTICAL_CHALLENGE_VARIANT_NOT_ALLOWED' },
      );
      return;
    }
    if (statusOf(state) !== 'READY') {
      problem(
        res,
        422,
        'PRACTICAL_CHALLENGE_VARIANT_NOT_ALLOWED',
        'The base challenge must be READY before a variant can be added.',
        {},
        { code: 'PRACTICAL_CHALLENGE_VARIANT_NOT_ALLOWED' },
      );
      return;
    }
    const name = typeof req.body?.name === 'string' ? req.body.name.trim() : '';
    res.status(201).json(detail(addVariant(state, name ? { name } : {})));
  });

  app.get(`${BASE}/challenges/:id/provisioning-status`, (req, res) => {
    const state = find(req, res);
    if (state) res.json(statusBody(state));
  });

  app.post(`${BASE}/challenges/:id/provisioning/retry`, (req, res) => {
    const state = find(req, res);
    if (!state) return;
    if (statusOf(state) !== 'FAILED') {
      problem(res, 409, 'challenge-not-failed', 'The challenge is not in FAILED state.');
      return;
    }
    state.retriedAt = Date.now();
    res.status(202).json(statusBody(state));
  });

  app.get(`${BASE}/challenges/:id/template/files`, (req, res) => {
    const state = find(req, res);
    if (!state) return;
    if (statusOf(state) === 'READY') {
      res.json(state.committed ?? repositoryFiles(state.scenario));
      return;
    }
    res.set('X-Template-Source', 'SNAPSHOT').set('X-Template-Snapshot-Id', SNAPSHOT_ID);
    res.json(state.committed ?? snapshotFiles());
  });

  app.post(`${BASE}/challenges/:id/template/sync`, (req, res) => {
    const state = find(req, res);
    if (!state) return;
    if (statusOf(state) !== 'READY') {
      problem(res, 409, 'challenge-provisioning', 'The repository is still being created.', {
        'Retry-After': 2,
      });
      return;
    }
    if (typeof req.body?.commit_message !== 'string' || req.body.commit_message.trim() === '') {
      problem(
        res,
        400,
        'validation-error',
        'The commit message is required.',
        {},
        {
          code: 'VALIDATION_ERROR',
          params: {},
          errors: [{ field: 'commit_message', code: 'VALIDATION_REQUIRED', params: {} }],
        },
      );
      return;
    }
    if (state.scenario === 'demo-validating' && !req.body?.operation_id) {
      res.status(202).json({
        operation_id: 'mock-save-1',
        validation_id: 'mock-validation-1',
      });
      return;
    }
    state.committed = Array.isArray(req.body?.files) ? req.body.files : snapshotFiles();
    res.json({
      commit_sha: randomUUID().replaceAll('-', ''),
      branch: 'main',
      timestamp: new Date().toISOString(),
    });
  });

  app.get(`${BASE}/challenges/:id/content/status`, (req, res) => {
    const state = find(req, res);
    if (state) res.json({ complete: statusOf(state) === 'READY', missing: [] });
  });
}
