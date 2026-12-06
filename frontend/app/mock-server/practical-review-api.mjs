/**
 * Local, read-only preview data for the corrected practical attempt review.
 * Enable with PRACTICAL_REVIEW_MOCK=1 and open
 * /attempts/attempt-review-demo/review after signing in to the auth mock.
 * Every route below is an existing endpoint consumed by the practical review screen.
 */

const ENGINE = '/api/engine-challenge';
const PRACTICAL = '/api/practical-challenge';
const ACCOUNTING = '/api/accounting';
const ATTEMPT_ID = 'attempt-review-demo';
const CHALLENGE_ID = 'challenge-review-demo';
const COURSE_ID = 'course-review-demo';
const STUDENT_ID = 'student-review-demo';
const CORRECTION_ID = 'correction-review-demo';
const SUBMITTED_AT = '2026-10-20T14:30:00.000Z';

// Distinct ids keep the mock challenge metadata consistent with each preview attempt.
const modalities = {
  algorithms: ['ALGORITHMS_WITH_AUTOMATIC_TESTS', 'Algoritmos con pruebas automáticas'],
  refactoring: ['REFACTORING', 'Refactorización'],
  hackathon: ['TIMED_HACKATHON', 'Hackatón con tiempo'],
  architecture: ['ARCHITECTURE_AND_MICROSERVICES_MODELING', 'Arquitectura y microservicios'],
  completion: ['CODE_COMPLETION', 'Completar código'],
  'completion-zero': ['CODE_COMPLETION', 'Completar código · sin XP'],
  bugs: ['BUG_HUNTING', 'Encontrar errores'],
  bugfix: ['BUG_FIXING', 'Corregir errores'],
  peer: ['VIRTUAL_PEER_CODE_REVIEW', 'Revisión entre pares'],
  sokoban: ['SOKOBAN_CODE_GATES', 'Sokoban con código'],
  sql: ['SQL_QUERY', 'Consulta SQL'],
};
const modalityOf = id =>
  modalities[
    String(id ?? '')
      .replace(/^attempt-review-demo-/, '')
      .replace(/^challenge-review-demo-/, '')
  ];
const challengeIdFor = attemptId =>
  modalityOf(attemptId)
    ? `challenge-review-demo-${attemptId.replace(/^attempt-review-demo-/, '')}`
    : CHALLENGE_ID;
const isInlineModality = id => ['CODE_COMPLETION', 'BUG_HUNTING'].includes(modalityOf(id)?.[0]);

const aiEvaluationFor = attemptId => ({
  attempt_id: attemptId,
  course_cohort_id: COURSE_ID,
  score: 84,
  current_score: null,
  rubric_version_id: 'mock-ai-use-rubric-v1',
  evaluated_at: '2026-10-20T14:31:05.000Z',
  dimensions: [
    {
      key: 'clarity',
      label: 'Claridad',
      weight: 25,
      score: 90,
      justification: 'Las consultas a la IA describen el problema y el resultado esperado.',
    },
    {
      key: 'autonomy',
      label: 'Autonomía',
      weight: 20,
      score: 80,
      justification:
        'La solución final integra cambios propios y no copia literalmente las respuestas.',
    },
    {
      key: 'compliance',
      label: 'Uso responsable',
      weight: 20,
      score: 90,
      justification: 'El uso de IA se mantiene dentro de las pautas de la actividad.',
    },
    {
      key: 'efficiency',
      label: 'Iteración',
      weight: 15,
      score: 70,
      justification: 'Podrías validar cada propuesta con una prueba antes de seguir iterando.',
    },
    {
      key: 'progression',
      label: 'Progresión',
      weight: 20,
      score: 85,
      justification:
        'Las preguntas avanzan desde la comprensión del problema hasta el ajuste final.',
    },
  ],
});

const criteria = [
  {
    criterion_id: 'correctness',
    label: 'Correctitud',
    description: 'Resuelve los casos principales y los casos límite.',
    source: 'DETERMINISTIC',
    weight: 50,
    effective_weight: 50,
    minimum: 60,
    minimum_met: true,
    score: 88,
    contribution: 44,
    feedback: 'Resuelve los casos esperados; falta contemplar una entrada vacía.',
  },
  {
    criterion_id: 'design',
    label: 'Diseño y legibilidad',
    description: 'Organiza la solución con nombres claros y responsabilidades acotadas.',
    source: 'NON_DETERMINISTIC',
    weight: 30,
    effective_weight: 30,
    minimum: 50,
    minimum_met: true,
    score: 82,
    contribution: 24.6,
    feedback: 'La separación en funciones facilita seguir el flujo de la solución.',
  },
  {
    criterion_id: 'efficiency',
    label: 'Eficiencia',
    description: 'Evita recorridos y operaciones innecesarias.',
    source: 'DETERMINISTIC',
    weight: 20,
    effective_weight: 20,
    minimum: 40,
    minimum_met: true,
    score: 70,
    contribution: 14,
    feedback: null,
  },
];

// A dense result to preview a long rubric together with every supported XP boost.
const extensiveCriteria = [
  ['correctness', 'Correctitud', 20, 90],
  ['edge-cases', 'Casos límite', 15, 80],
  ['design', 'Diseño y legibilidad', 15, 90],
  ['efficiency', 'Eficiencia', 10, 80],
  ['testing', 'Pruebas', 10, 90],
  ['validation', 'Validación de datos', 10, 80],
  ['documentation', 'Documentación', 10, 90],
  ['maintainability', 'Mantenibilidad', 10, 90],
].map(([criterion_id, label, weight, score]) => ({
  criterion_id,
  label,
  description: `Evaluación de ${label.toLowerCase()} de la solución.`,
  source: 'NON_DETERMINISTIC',
  weight,
  effective_weight: weight,
  minimum: 60,
  score,
  feedback: `La solución cumple el criterio de ${label.toLowerCase()}.`,
}));

const scenarios = {
  'passed-many-rubrics-boosts': {
    score: 86.5,
    verdict: 'PASSED',
    experience: 100,
    criteria: extensiveCriteria,
    baseRowExperience: [12, 9, 9, 6, 6, 6, 6, 6],
    criteriaScores: [90, 80, 90, 80, 90, 80, 90, 90],
    modifiers: [
      { type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 1.25, bonus_xp: 15 },
      { type: 'DAILY_STREAK_BOOST', bonus_xp: 10, streak_length: 12, boost_percent: 10 },
      { type: 'CHALLENGE_STREAK_BOOST', bonus_xp: 15, streak_length: 6, boost_percent: 15 },
    ],
    extraItems: [{ item_instance_id: 'demo-coins-boost', item_effect: 'BOOST_COINS' }],
  },
  'completion-zero': {
    score: 0,
    verdict: 'FAILED',
    experience: 0,
    baseRowExperience: [0, 0, 0],
    criteriaScores: [0, 0, 0],
    modifiers: [],
  },
  'passed-streak': {
    score: 83,
    verdict: 'PASSED',
    experience: 84,
    baseRowExperience: [40, 20, 10],
    criteriaScores: [88, 82, 70],
    modifiers: [
      { type: 'DAILY_STREAK_BOOST', bonus_xp: 7, streak_length: 5, boost_percent: 10 },
      { type: 'CHALLENGE_STREAK_BOOST', bonus_xp: 7, streak_length: 2, boost_percent: 10 },
    ],
  },
  'passed-multiple-items': {
    score: 90,
    verdict: 'PASSED',
    experience: 90,
    baseRowExperience: [40, 25, 15],
    criteriaScores: [90, 90, 90],
    modifiers: [{ type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 2, bonus_xp: 10 }],
    extraItems: [{ item_instance_id: 'demo-coins-boost', item_effect: 'BOOST_COINS' }],
  },
  'passed-perfect-boost': {
    score: 100,
    verdict: 'PASSED',
    experience: 100,
    baseRowExperience: [50, 30, 20],
    criteriaScores: [100, 100, 100],
    modifiers: [{ type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 2, bonus_xp: 0 }],
  },
  'passed-boost-80': {
    score: 83,
    verdict: 'PASSED',
    experience: 80,
    baseRowExperience: [40, 20, 10],
    criteriaScores: [88, 82, 70],
    modifiers: [{ type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 2, bonus_xp: 10 }],
  },
  'passed-no-item-80': {
    score: 83,
    verdict: 'PASSED',
    experience: 70,
    baseRowExperience: [40, 20, 10],
    criteriaScores: [88, 82, 70],
    modifiers: [],
  },
  'failed-life-lost': {
    score: 45,
    verdict: 'FAILED',
    experience: 20,
    baseRowExperience: [10, 6, 4],
    criteriaScores: [50, 45, 30],
    modifiers: [],
    lifeLost: true,
  },
  'high-xp': {
    score: 83,
    verdict: 'PASSED',
    experience: 10000,
    maxExperience: 10000,
    baseRowExperience: [4000, 2500, 1500],
    criteriaScores: [88, 82, 70],
    modifiers: [{ type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 2, bonus_xp: 2000 }],
  },
};

function scenarioFor(attemptId) {
  const name = attemptId.replace(/^attempt-review-demo-?/, '') || 'passed-boost-80';
  return scenarios[name] ?? scenarios['passed-boost-80'];
}

function attemptFromRequest(req) {
  return (
    /attempts\/(attempt-review-demo(?:-[a-z0-9-]+)?)\//.exec(
      String(req.headers.referer ?? ''),
    )?.[1] ?? ATTEMPT_ID
  );
}

/** A deduction of one life in the student's ledger, kept with the attempt that cost it. */
const lifeDeduction = (attemptId, livesAfter, createdAt) => ({
  id: `lives-${attemptId}`,
  quantity: -1,
  lives_after: livesAfter,
  movement_type: 'CHALLENGE_DEDUCT',
  source_reference_id: attemptId,
  description: null,
  created_datetime: createdAt,
  reversion_of_id: null,
  reversed_by_entry_id: null,
});

/**
 * The student's lives ledger: a deduction for each scenario that cost a life, and one of an older
 * attempt, so the review must find its own attempt and not just any deduction.
 */
const livesLedger = () => [
  ...Object.entries(scenarios)
    .filter(([, scenario]) => scenario.lifeLost)
    .map(([name]) => lifeDeduction(`${ATTEMPT_ID}-${name}`, 2, new Date().toISOString())),
  lifeDeduction(`${ATTEMPT_ID}-older`, 3, '2026-10-19T10:00:00.000Z'),
];

const resultFor = attemptId => {
  const scenario = scenarioFor(attemptId);
  const scenarioCriteria = (scenario.criteria ?? criteria).map((item, index) => {
    const score = scenario.criteriaScores[index];
    const weight = item.effective_weight;
    return {
      ...item,
      score,
      contribution: (score * weight) / 100,
      minimum_met: score >= item.minimum,
    };
  });
  return {
    attempt_id: attemptId,
    challenge_id: challengeIdFor(attemptId),
    course_id: COURSE_ID,
    student_id: STUDENT_ID,
    attempt_number: 2,
    status: 'COMPLETED',
    started_at: '2026-10-20T13:45:00.000Z',
    submitted_at: SUBMITTED_AT,
    completed_at: '2026-10-20T14:31:10.000Z',
    resolution_duration_seconds: 2700,
    score: scenario.score,
    counted_score: scenario.score,
    verdict: scenario.verdict,
    closure_reason: null,
    correction_id: CORRECTION_ID,
    node_id: null,
    reserved_items: [
      ...(scenario.modifiers.some(item => item.type === 'ITEM_XP_BOOST')
        ? [{ item_instance_id: 'demo-xp-boost', item_effect: 'BOOST_XP' }]
        : []),
      ...(scenario.extraItems ?? []),
    ],
    consumed_item_ids: [
      ...(scenario.modifiers.some(item => item.type === 'ITEM_XP_BOOST') ? ['demo-xp-boost'] : []),
      ...(scenario.extraItems ?? []).map(item => item.item_instance_id),
    ],
    experience: scenario.experience,
    experience_breakdown: {
      total_awarded: scenario.experience,
      rows: scenarioCriteria.map((item, index) => ({
        row_id: `criterion-${item.criterion_id}`,
        xp_awarded: scenario.baseRowExperience[index],
      })),
      modifiers: scenario.modifiers,
    },
    coins: 4,
    max_experience: scenario.maxExperience ?? 100,
    approval_threshold: 60,
    max_score: 100,
    threshold_inclusive: true,
    required_minimums_met: scenarioCriteria.every(item => item.minimum_met),
    criteria: scenarioCriteria,
  };
};

const correction = {
  status: 'COMPLETED',
  technical_verdict: 'PASSED',
  technical_quality: 83,
  score_max: 100,
  reason: null,
  feedback: [],
  feedback_items: [
    {
      source: 'SANDBOX',
      category: 'EDGE_CASE',
      severity: 'WARNING',
      dimension: 'CORRECTNESS',
      file: 'src/Main.java',
      method: 'normalizeInput',
      line: 24,
      column: 9,
      case_name: 'empty-input',
      message: 'Conviene cubrir también la entrada vacía.',
      code: 'PRACTICAL_FEEDBACK_CASE_FAILED',
      params: { caseName: 'empty-input' },
    },
  ],
  dimensions: [
    {
      dimension: 'CORRECTNESS',
      source: 'SANDBOX',
      state: 'COMPLETED',
      sub_score: 88,
      weight: 50,
      contribution: 44,
      evidence: { tests_passed: 7, tests_total: 8, failed_cases: ['empty-input'] },
    },
    {
      dimension: 'STYLE',
      source: 'STATIC',
      state: 'COMPLETED',
      sub_score: 82,
      weight: 30,
      contribution: 24.6,
      evidence: { findings: ['La separación en funciones ayuda a leer la solución.'] },
    },
  ],
  rubric: null,
  evaluated_at: '2026-10-20T14:31:00.000Z',
};

function requireMockSession(req, res, requireSession) {
  return requireSession(req, res);
}

export function registerPracticalReviewMock(app, { requireSession }) {
  app.get(`${ENGINE}/attempts/:attemptId/life-outcome`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    const lifeLost = !!scenarioFor(req.params.attemptId).lifeLost;
    res.json({
      attempt_id: req.params.attemptId,
      status: lifeLost ? 'CONFIRMED_LOSS' : 'CONFIRMED_NO_LOSS',
      life_delta: lifeLost ? -1 : 0,
      result_revision: null,
      confirmed_at: SUBMITTED_AT,
    });
  });

  app.get(`${ENGINE}/attempts/:attemptId/review`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    const attemptId = req.params.attemptId;
    const result = resultFor(attemptId);
    res.json({
      attempt_id: attemptId,
      challenge_id: challengeIdFor(attemptId),
      correction_id: CORRECTION_ID,
      feedback_state: isInlineModality(attemptId) ? 'NO_HISTORICAL_REFERENCE' : 'AVAILABLE',
      result,
      correction: isInlineModality(attemptId)
        ? null
        : { ...correction, technical_verdict: result.verdict, technical_quality: result.score },
    });
  });

  app.get(`${ENGINE}/attempts/me`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    const attemptId = req.query.attemptId ?? attemptFromRequest(req);
    const scenario = scenarioFor(attemptId);
    res.json({
      content: [
        {
          challenge_id: challengeIdFor(attemptId),
          course_id: COURSE_ID,
          title: modalityOf(attemptId)?.[1] ?? 'Desafío práctico · Colecciones',
          type: 'PRACTICAL',
          detail: {
            attempt_id: attemptId,
            attempt_number: 2,
            status: 'COMPLETED',
            score: scenario.score,
            effective_score: scenario.score,
            verdict: scenario.verdict,
            late: false,
            submitted_at: SUBMITTED_AT,
          },
        },
      ],
      page: Number(req.query.page ?? 0),
      size: Number(req.query.size ?? 48),
      total_elements: 1,
      total_pages: 1,
    });
  });

  // Accounting's ledger, not the Motor prediction, confirms which item charges were spent.
  app.get(`${ACCOUNTING}/courses/:courseId/accounts/me/items-movements`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    const content = [...Object.keys(scenarios), ...Object.keys(modalities)].flatMap(name => {
      const attemptId = `${ATTEMPT_ID}-${name}`;
      return resultFor(attemptId).reserved_items.map((item, index) => ({
        id: `${attemptId}-movement-${index}`,
        item_instance_id: item.item_instance_id,
        item_name: item.item_effect === 'BOOST_COINS' ? 'Boost de monedas' : 'Boost de XP',
        item_type: item.item_effect,
        movement_type: 'RESOLVED',
        charge_spent: true,
        remaining_uses_after: 0,
        max_charges: 1,
        challenge_id: attemptId,
        order_id: 'demo-order',
        created_datetime: SUBMITTED_AT,
      }));
    });
    res.json({
      content,
      page: 0,
      size: content.length,
      total_elements: content.length,
      total_pages: 1,
    });
  });

  // The review page looks the attempt up in the whole ledger of the course.
  app.get(`${ACCOUNTING}/courses/:courseId/accounts/me/lives-movements`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    const content = livesLedger();
    res.json({
      content,
      page: 0,
      size: content.length,
      total_elements: content.length,
      total_pages: 1,
    });
  });

  app.get(`${ENGINE}/courses/:courseId/progress`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    const attemptId = attemptFromRequest(req);
    res.json({
      content: [
        {
          challenge_id: challengeIdFor(attemptId),
          attempts_used: 2,
          attempts_left: 1,
          counted_score: 83,
        },
      ],
      page: Number(req.query.page ?? 0),
      total_pages: 1,
    });
  });

  app.get(`${PRACTICAL}/challenges/:challengeId`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    const modality = modalityOf(req.params.challengeId);
    res.json({
      id: req.params.challengeId,
      title: modality?.[1] ?? 'Desafío práctico · Colecciones',
      type: modality?.[0] ?? 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
      language: modality?.[0] === 'SQL_QUERY' ? 'SQL' : 'JAVA',
      description: 'Revisá una colección de valores y devolvé el resultado ordenado.',
    });
  });

  app.get(`${PRACTICAL}/attempts/:attemptId/inline/result`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    const type = modalityOf(req.params.attemptId)?.[0];
    res.json({
      attempt_id: req.params.attemptId,
      status: 'GRADED',
      quality: 75,
      items:
        type === 'SQL_QUERY'
          ? [
              {
                item_id: 'visible',
                correct: true,
                feedback: {
                  verdict: 'MATCH',
                  expected: {
                    columns: ['nombre'],
                    rows: [['Ana']],
                    total_rows: 1,
                    truncated: false,
                  },
                  actual: { columns: ['nombre'], rows: [['Ana']], total_rows: 1, truncated: false },
                },
              },
            ]
          : [{ item_id: type === 'BUG_HUNTING' ? 'bugs' : 'condicion', correct: true }],
    });
  });

  app.get(`${PRACTICAL}/attempts/:attemptId/inline`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    const attemptId = req.params.attemptId;
    const type = modalityOf(attemptId)?.[0] ?? 'CODE_COMPLETION';
    res.json({
      attempt_id: attemptId,
      challenge_id: challengeIdFor(attemptId),
      challenge_type: type,
      title: modalityOf(attemptId)?.[1] ?? 'Ejercicio',
      statement: 'Revisá la solución entregada.',
      source: 'if ([[1]]) { return true; }',
      line_count: 1,
      blanks: [],
      answer:
        type === 'SQL_QUERY'
          ? { sql: 'SELECT nombre FROM estudiantes;' }
          : { blanks: { condicion: 'x > 0' }, bug_ranges: [{ from: 1, to: 1 }] },
      revision: 1,
      status: 'SUBMITTED',
      submitted_at: SUBMITTED_AT,
    });
  });

  app.get(`${PRACTICAL}/attempts/:attemptId`, (req, res, next) => {
    if (!isInlineModality(req.params.attemptId)) return next();
    if (!requireMockSession(req, res, requireSession)) return;
    res.json({
      id: req.params.attemptId,
      practical_challenge_id: challengeIdFor(req.params.attemptId),
      resolution_mode: 'INLINE',
    });
  });

  app.get(`${PRACTICAL}/attempts/:attemptId/review-mark`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    res.status(204).end();
  });

  app.get(`${PRACTICAL}/attempts/:attemptId/llm-grading-rubric/criteria`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    res.json({ attempt_id: req.params.attemptId, criteria: [] });
  });

  app.get(`${PRACTICAL}/assessment/attempts/:attemptId/code-reviews/published`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    res.json({ published: [], grading_feedback: null });
  });

  app.get(`${PRACTICAL}/attempts/:attemptId/submission`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    res.json({
      attempt_id: req.params.attemptId,
      challenge_id: challengeIdFor(req.params.attemptId),
      submitted_sha: 'd'.repeat(40),
      created_at: '2026-10-20T13:45:00.000Z',
      submitted_at: SUBMITTED_AT,
      elapsed_to_submission_ms: 2700000,
      files_available: true,
    });
  });

  app.get(`${PRACTICAL}/attempts/:attemptId/submission/files`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    res.json({
      attempt_id: req.params.attemptId,
      submitted_sha: 'd'.repeat(40),
      files: [
        {
          path: 'src/Main.java',
          content:
            'import java.util.List;\n\nclass Main {\n  static List<Integer> normalizeInput(List<Integer> values) {\n    return values.stream().sorted().toList();\n  }\n}',
        },
      ],
    });
  });

  app.get(`${PRACTICAL}/attempts/:attemptId/submission/diff`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    res.json({
      attempt_id: req.params.attemptId,
      base_sha: 'c'.repeat(40),
      submitted_sha: 'd'.repeat(40),
      truncated: false,
      files: [
        {
          path: 'src/Main.java',
          previous_path: null,
          status: 'MODIFIED',
          additions: 6,
          deletions: 1,
          patch:
            '@@ -1,2 +1,7 @@\n-class Main {}\n+import java.util.List;\n+\n+class Main {\n+  static List<Integer> normalizeInput(List<Integer> values) {\n+    return values.stream().sorted().toList();\n+  }\n+}',
        },
      ],
    });
  });

  app.get(`${PRACTICAL}/attempts/:attemptId/ai-evaluation`, (req, res) => {
    if (!requireMockSession(req, res, requireSession)) return;
    res.json(aiEvaluationFor(req.params.attemptId));
  });
}
