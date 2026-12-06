import { createHash, randomUUID } from 'node:crypto';
import { Router } from 'express';

export const BUG_FIX_DEMO_IDS = [
  'demo-bugfix-valid',
  'demo-bugfix-invalid',
  'demo-bugfix-failed',
  'demo-bugfix-misplaced',
];

const BASE = '/api/practical-challenge/challenges';
const MAIN = 'src/main/java/ar/edu/utn/Main.java';
const PRIVATE_TEST = 'ar.edu.utn.hidden.MainTest#addsTwoNumbers';
const PUBLIC_TEST = 'ar.edu.utn.visible.MainTest#addsZero';

function filesFor(id) {
  const expression = id.endsWith('invalid') ? 'a + b' : 'a - b';
  const semicolon = id.endsWith('failed') ? '' : ';';
  const files = [
    {
      path: MAIN,
      content: `package ar.edu.utn;\n\npublic class Main {\n    public static int sum(int a, int b) {\n        return ${expression}${semicolon}\n    }\n}\n`,
    },
    {
      path: 'src/test/java/ar/edu/utn/visible/MainTest.java',
      content:
        'package ar.edu.utn.visible;\n\nimport ar.edu.utn.Main;\nimport org.junit.jupiter.api.Test;\nimport static org.junit.jupiter.api.Assertions.assertEquals;\n\nclass MainTest {\n    @Test\n    void addsZero() {\n        assertEquals(2, Main.sum(2, 0));\n    }\n}\n',
    },
    {
      path: 'tests/src/test/java/ar/edu/utn/hidden/MainTest.java',
      content:
        'package ar.edu.utn.hidden;\n\nimport ar.edu.utn.Main;\nimport org.junit.jupiter.api.Test;\nimport static org.junit.jupiter.api.Assertions.assertEquals;\n\nclass MainTest {\n    @Test\n    void addsTwoNumbers() {\n        assertEquals(4, Main.sum(2, 2));\n    }\n}\n',
    },
    { path: 'tests/grading.yml', content: 'version: 1\n' },
    {
      path: 'pom.xml',
      content:
        '<project xmlns="http://maven.apache.org/POM/4.0.0">\n  <modelVersion>4.0.0</modelVersion>\n  <groupId>ar.edu.utn</groupId>\n  <artifactId>fix-the-sum</artifactId>\n  <version>1.0.0</version>\n  <properties><maven.compiler.release>21</maven.compiler.release></properties>\n  <dependencies><dependency><groupId>org.junit.jupiter</groupId><artifactId>junit-jupiter</artifactId><version>5.11.0</version><scope>test</scope></dependency></dependencies>\n</project>\n',
    },
    {
      path: 'README.md',
      content: '# Fix the sum\n\nCorrect the sum method without changing its contract.\n',
    },
  ];
  if (id.endsWith('misplaced')) {
    files.push({ path: 'wrong-folder/MainTest.java', content: files[2].content });
  }
  return files;
}

/** Fixed UI fixtures only: outcomes do not execute Java or change when the draft is edited. */
export function registerBugFixAuthoringMock(app, { requireSession }) {
  const router = Router({ mergeParams: true });
  const challenges = new Map();
  const delayMs = Number(process.env.PRACTICAL_BUGFIX_MOCK_DELAY_MS ?? 1500);
  const stateOf = req => challenges.get(req.params.id);
  const problem = (res, status, code) =>
    res
      .status(status)
      .type('application/problem+json')
      .json({
        status,
        code,
        title: 'Mock authoring request rejected',
        type: `https://tpi.utn.frc/errors/${code.toLowerCase().replaceAll('_', '-')}`,
        detail: 'This is a fixed local screenshot scenario.',
        request_id: randomUUID(),
      });

  router.use((req, res, next) => {
    const id = req.params.id;
    if (!BUG_FIX_DEMO_IDS.includes(id)) return next('router');
    if (!requireSession(req, res)) return;
    if (!challenges.has(id)) {
      challenges.set(id, {
        id,
        title: 'Arreglá esta suma',
        files: filesFor(id),
        sha: 'a'.repeat(40),
        previews: new Map(),
        operations: new Map(),
        baseline: null,
      });
    }
    next();
  });

  const detail = state => ({
    id: state.id,
    title: state.title,
    statement: 'Corregí el método sum para que devuelva la suma de los dos argumentos.',
    difficulty: 'BASIC',
    type: 'BUG_FIXING',
    language: 'JAVA',
    repository_url: `https://github.com/mock-org/${state.id}`,
    version_commit_sha: state.sha,
    course_cohort_id: 'mock-course-cohort',
    provisioning_status: 'READY',
    provisioning_error_code: null,
  });
  const outcome = (state, files) => {
    const failed = state.id.endsWith('failed');
    const invalid = state.id.endsWith('invalid');
    return {
      preview_id: randomUUID(),
      status: failed ? 'FAILED' : invalid ? 'INVALID' : 'READY',
      test_source: 'draft',
      snapshot_digest: createHash('sha256').update(JSON.stringify(files)).digest('hex'),
      failing_tests: failed || invalid ? [] : [PRIVATE_TEST],
      passing_tests: failed ? [] : invalid ? [PRIVATE_TEST] : [],
      private_tests: {
        failing: failed || invalid ? [] : [PRIVATE_TEST],
        passing: invalid ? [PRIVATE_TEST] : [],
      },
      visible_tests: { failing: [], passing: failed ? [] : [PUBLIC_TEST] },
      reason: failed ? 'Compilation failed' : invalid ? 'No private test detects the bug' : null,
      error_code: failed
        ? 'PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED'
        : invalid
          ? 'PRACTICAL_BUG_FIX_PREVIEW_INVALID'
          : null,
      requested_at: new Date().toISOString(),
      completed_at: null,
    };
  };
  const readPreview = preview => {
    const complete = Date.now() - Date.parse(preview.requested_at) >= delayMs;
    return {
      ...preview,
      status: complete ? preview.status : 'PENDING',
      completed_at: complete
        ? new Date(Date.parse(preview.requested_at) + delayMs).toISOString()
        : null,
    };
  };
  const misplaced = files =>
    files.some(
      file =>
        file.path.endsWith('Test.java') &&
        !file.path.startsWith('src/test/java/') &&
        !file.path.startsWith('tests/src/test/java/'),
    );

  router.get('/', (req, res) => res.json(detail(stateOf(req))));
  router.patch('/', (req, res) => res.json(detail(stateOf(req))));
  router.get('/provisioning-status', (req, res) =>
    res.json({ challenge_id: req.params.id, status: 'READY', baseline_matches: true }),
  );
  router.get('/content/status', (_req, res) => res.json({ complete: true, missing: [] }));
  router.get('/template/files', (req, res) => {
    const state = stateOf(req);
    res.set('X-Template-Main-Sha', state.sha).set('X-Template-Tests-Sha', state.sha);
    res.json(state.files);
  });
  router.get('/bug-fix-baseline', (req, res) => {
    const baseline = stateOf(req).baseline;
    if (!baseline) return problem(res, 404, 'PRACTICAL_BUG_FIX_BASELINE_NOT_FOUND');
    res.json(baseline);
  });
  router.post('/bug-fix-baseline/previews', (req, res) => {
    const state = stateOf(req);
    const files = req.body?.files ?? [];
    if (misplaced(files)) return problem(res, 400, 'PRACTICAL_TEST_SOURCE_MISPLACED');
    const preview = outcome(state, files);
    state.previews.set(preview.preview_id, preview);
    res.status(202).json(readPreview(preview));
  });
  router.get('/bug-fix-baseline/previews/:previewId', (req, res) => {
    const preview = stateOf(req).previews.get(req.params.previewId);
    if (!preview) return problem(res, 404, 'PRACTICAL_BUG_FIX_PREVIEW_NOT_FOUND');
    res.json(readPreview(preview));
  });
  router.post('/template/sync', (req, res) => {
    const state = stateOf(req);
    const commitMessage = req.body?.commit_message;
    if (typeof commitMessage !== 'string' || !commitMessage.trim()) {
      return problem(res, 400, 'VALIDATION_ERROR');
    }
    const files = req.body?.files ?? [];
    if (misplaced(files)) return problem(res, 400, 'PRACTICAL_TEST_SOURCE_MISPLACED');
    const operationId = req.body?.operation_id;
    if (!operationId) {
      const preview = outcome(state, files);
      const id = randomUUID();
      state.previews.set(preview.preview_id, preview);
      state.operations.set(id, { preview, files: structuredClone(files) });
      return res.status(202).json({ operation_id: id, validation_id: preview.preview_id });
    }
    const operation = state.operations.get(operationId);
    if (!operation || JSON.stringify(operation.files) !== JSON.stringify(files)) {
      return problem(res, 409, 'PRACTICAL_BUG_FIX_PREVIEW_STALE');
    }
    const preview = readPreview(operation.preview);
    if (preview.status === 'PENDING') return problem(res, 409, 'PRACTICAL_BUG_FIX_PREVIEW_PENDING');
    if (preview.status !== 'READY') return problem(res, 409, preview.error_code);
    state.files = operation.files;
    state.sha = randomUUID().replaceAll('-', '').padEnd(40, '0');
    state.baseline = {
      ...preview,
      baseline_id: preview.preview_id,
      template_commit_sha: state.sha,
      tests_commit_sha: state.sha,
    };
    res.json({ commit_sha: state.sha, branch: 'main', timestamp: new Date().toISOString() });
  });

  app.use(`${BASE}/:id`, router);
}
