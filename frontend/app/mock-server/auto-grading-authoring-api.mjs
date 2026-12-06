/**
 * Auto-grading (Sandbox) mock for the authoring preview: the execution target assignment and the
 * `grading.yml` validation that the "Execution" tab of the template editor calls. Registered by
 * practical-authoring-api.mjs, so it only exists when PRACTICAL_AUTHORING_MOCK=1. State is in
 * memory and resets when the mock restarts.
 */

const BASE = '/api/sandbox/grading';

const TARGETS = [
  { id: 1, name: 'Jenkins UTN', kind: 'JENKINS', is_default: true, active: true },
  { id: 2, name: 'GitHub Actions', kind: 'GITHUB_ACTIONS', is_default: false, active: true },
];
const DEFAULT_TARGET_ID = 1;

const PROFILES = [
  {
    id: 'java21-junit',
    display_name: 'Java 21 + JUnit 5',
    image: 'sandbox/java21-junit',
    desktop_toolchain_image: null,
    card_types: [
      {
        id: 'class',
        label: 'Whole test class',
        selectors: [
          { field: 'classes', label: 'Test class', format: 'java-binary-name', min: 1, max: 1 },
        ],
      },
      {
        id: 'methods',
        label: 'Specific methods of a class',
        selectors: [
          { field: 'classes', label: 'Test class', format: 'java-binary-name', min: 1, max: 1 },
        ],
      },
    ],
    limits: {
      default_timeout_sec: 20,
      max_timeout_sec: 120,
      min_timeout_sec: 5,
      timeout_options_sec: [10, 20, 30, 60],
      default_memory_mb: 512,
      max_memory_mb: 2048,
      min_memory_mb: 256,
      memory_options_mb: [256, 512, 1024],
    },
  },
];

/** Private test classes of the `demo-auto-grading` challenge: the tree the cards are built from. */
export const AUTO_GRADING_FILES = [
  {
    path: 'tests/src/test/java/ar/edu/utn/graph/BasicGraphTest.java',
    content:
      'package ar.edu.utn.graph;\n\nimport org.junit.jupiter.api.Test;\n\nclass BasicGraphTest {\n    @Test\n    void directPath() {}\n\n    @Test\n    void linearGraph() {}\n}\n',
  },
  {
    path: 'tests/src/test/java/ar/edu/utn/graph/CyclesTest.java',
    content:
      'package ar.edu.utn.graph;\n\nimport org.junit.jupiter.api.Test;\n\nclass CyclesTest {\n    @Test\n    void weightedCycles() {}\n\n    @Test\n    void disconnectedGraph() {}\n}\n',
  },
  {
    path: 'tests/grading.yml',
    content: `schemaVersion: 1
profile: java21-junit
limits:
  timeoutSec: 20
  memoryMb: 512
suites:
  - id: base-tests
    name: "Base cases"
    points: 40
    scoring: proportional
    select:
      classes:
        - ar.edu.utn.graph.BasicGraphTest
      methods:
        - directPath
        - linearGraph

  - id: cycles
    name: "Cycles and disconnected graphs"
    points: 60
    scoring: all_or_nothing
    visibility: score
    select:
      classes:
        - ar.edu.utn.graph.CyclesTest
`,
  },
];

export function registerAutoGradingAuthoringMock(app, { requireSession }) {
  /** tests scope (`repo|path`) -> assigned target id */
  const assignments = new Map();

  const keyOf = (repo, path) => `${repo}|${path}`;
  const assignmentBody = (repo, path) => {
    const assigned = assignments.get(keyOf(repo, path)) ?? null;
    return {
      tests_repo: repo,
      tests_path: path,
      available_targets: TARGETS,
      assigned_target_id: assigned,
      effective_target_id: assigned ?? DEFAULT_TARGET_ID,
      locked: false,
      lock_reason: null,
    };
  };

  app.get(`${BASE}/profiles`, (req, res) => {
    if (requireSession(req, res)) res.json({ profiles: PROFILES });
  });

  app.get(`${BASE}/targets/assignment`, (req, res) => {
    if (!requireSession(req, res)) return;
    const { tests_repo: repo, tests_path: path } = req.query;
    if (!repo || !path) {
      res.status(400).type('application/problem+json').json({ status: 400, title: 'bad-request' });
      return;
    }
    res.json(assignmentBody(String(repo), String(path)));
  });

  app.put(`${BASE}/targets/assignment`, (req, res) => {
    if (!requireSession(req, res)) return;
    const { tests_repo: repo, tests_path: path, target_id: targetId } = req.body ?? {};
    if (!repo || !path || (targetId !== null && !TARGETS.some(target => target.id === targetId))) {
      res.status(400).type('application/problem+json').json({ status: 400, title: 'bad-request' });
      return;
    }
    if (targetId === null) assignments.delete(keyOf(repo, path));
    else assignments.set(keyOf(repo, path), targetId);
    res.json(assignmentBody(repo, path));
  });

  app.post(`${BASE}/config/validate`, (req, res) => {
    if (!requireSession(req, res)) return;
    if (typeof req.body?.grading_config !== 'string' || req.body.grading_config.trim() === '') {
      res.status(400).type('application/problem+json').json({ status: 400, title: 'bad-request' });
      return;
    }
    res.json({ valid: true, warnings: [] });
  });
}
