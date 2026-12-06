/**
 * Mock of the evaluation-rubric side of the professor authoring API, for local development ONLY.
 * It lets the rubric tab (evaluation plan) be previewed with `npm run mock:auth` + `npm run dev:sql`.
 * Always registered; it adds routes only and keeps its state in memory (resets on restart).
 *
 * Routes (wire JSON is snake_case, like the real services; the front converts it):
 * - GET  /api/course/course-cohorts/:id                              course read behind `aiEnabled`
 * - GET  /api/practical-challenge/criteria-catalog                    closed catalog of criteria
 * - GET  /api/practical-challenge/criteria-presets                    ready-made levels of the language
 * - POST /api/practical-challenge/evaluation-rubric/validate          dry run of a document
 * - GET|PUT /api/practical-challenge/challenges/:id/evaluation-rubric/document
 * - GET|PUT /api/practical-challenge/challenges/:id/llm-grading-evaluator
 * - GET|PUT /api/practical-challenge/challenges/:id/llm-grading-rubric   (204 while none is stored)
 * - GET  /api/practical-challenge/llm-grading-rubric-template
 * - the hybrid grading plan (see practical-grading-plan-api.mjs)
 *
 * `PRACTICAL_RUBRIC_AI=off` makes the course answer `ai_enabled: false` (no evaluator switch).
 */
import { randomUUID } from 'node:crypto';

import { registerGradingPlanMock } from './practical-grading-plan-api.mjs';

const BASE = '/api/practical-challenge';
const LANGUAGES = ['JAVA', 'JAVASCRIPT'];
const IMPORTANCE_POINTS = { LOW: 1, MEDIUM: 2, HIGH: 3 };
const STYLE_CHECKS = [
  'NAMING',
  'LONG_METHOD',
  'DUPLICATE_LITERAL',
  'UNUSED_CODE',
  'EMPTY_OR_BROAD_CATCH',
  'SYSTEM_OUT_OUTSIDE_MAIN',
  'LARGE_CLASS',
];
const COMMON_STYLE_CHECKS = STYLE_CHECKS.slice(0, 3);

const support = (javascript = 'APPLICABLE', reason) => [
  { language: 'JAVA', applicability: 'APPLICABLE' },
  {
    language: 'JAVASCRIPT',
    applicability: javascript,
    ...(reason ? { reason } : {}),
  },
];

const CATALOG = {
  categories: [
    {
      id: 'functions',
      name: 'Funciones',
      criteria: [
        {
          id: 'short_functions',
          name: 'Funciones cortas y simples',
          description: 'Cada función tiene que ser corta. Se mide la cantidad de sentencias.',
          default_importance: 'HIGH',
          params: [
            {
              id: 'max_statements',
              type: 'INTEGER',
              name: 'Máximo de sentencias por función',
              help: 'Sentencias sin contar comentarios',
              example: '25',
              min: 5,
              max: 200,
              default: 25,
            },
          ],
          support: support(),
        },
        {
          id: 'few_parameters',
          name: 'Pocos parámetros',
          description: 'Un método con demasiados parámetros cuesta entender y probar.',
          default_importance: 'MEDIUM',
          params: [
            {
              id: 'max_parameters',
              type: 'INTEGER',
              name: 'Máximo de parámetros',
              help: 'Parámetros que puede recibir un método',
              min: 1,
              max: 10,
              default: 4,
            },
          ],
          support: support(),
        },
      ],
    },
    {
      id: 'object-orientation',
      name: 'Orientación a objetos',
      criteria: [
        {
          id: 'inheritance_polymorphism',
          name: 'Herencia y polimorfismo',
          description: 'Se cuentan las clases que heredan o implementan una interfaz.',
          default_importance: 'LOW',
          params: [],
          support: support('NOT_APPLICABLE', 'Las interfaces no existen en JavaScript'),
        },
        {
          id: 'encapsulation',
          name: 'Encapsulamiento',
          description: 'Los atributos son privados y se accede a ellos con métodos.',
          default_importance: 'MEDIUM',
          params: [],
          support: support('PARTIAL', 'Solo se revisan los campos privados con #'),
        },
      ],
    },
    {
      id: 'project',
      name: 'Estructura del proyecto',
      criteria: [
        {
          id: 'project_structure',
          name: 'Estructura del proyecto',
          description: 'Revisa los archivos que tiene que tener el proyecto.',
          default_importance: 'LOW',
          params: [
            {
              id: 'required_files',
              type: 'TEXT_LIST',
              name: 'Archivos requeridos',
              help: 'Patrones de archivos que tienen que existir',
              example: 'README.md',
              min: 0,
              max: 30,
              default: [],
            },
          ],
          support: support(),
        },
      ],
    },
  ],
};

const CRITERIA = new Map(
  CATALOG.categories.flatMap(category => category.criteria).map(item => [item.id, item]),
);

const item = (criterionId, importance, params = {}) => ({
  criterion_id: criterionId,
  enabled: true,
  importance,
  params,
});

const documentOf = (language, weights, block, extra = {}) => ({
  schema_version: 1,
  language,
  base: {
    weights,
    correctness_threshold: 50,
    style_checks: weights.style > 0 ? COMMON_STYLE_CHECKS : [],
    ...extra.base,
  },
  ...(block ? { criteria: block } : {}),
});

const PRESET_DEFINITIONS = [
  {
    id: 'introductory',
    name: 'Introductorio',
    description: 'Prioriza que funcione y los hábitos básicos.',
    weights: { correctness: 70, performance: 0, complexity: 0, style: 10 },
    block: {
      block_weight: 20,
      pending_policy: 'HOLD',
      items: [item('short_functions', 'HIGH', { max_statements: 25 })],
    },
  },
  {
    id: 'intermediate',
    name: 'Intermedio',
    description: 'Suma rendimiento y más criterios de diseño.',
    weights: { correctness: 50, performance: 10, complexity: 10, style: 10 },
    block: {
      block_weight: 20,
      pending_policy: 'HOLD',
      items: [
        item('short_functions', 'HIGH', { max_statements: 20 }),
        item('encapsulation', 'MEDIUM'),
        item('few_parameters', 'MEDIUM', { max_parameters: 4 }),
        item('project_structure', 'LOW', { required_files: ['README.md', 'src/main/java'] }),
      ],
    },
  },
  {
    id: 'advanced',
    name: 'Avanzado',
    description: 'Exige diseño cuidado y código limpio.',
    weights: { correctness: 40, performance: 15, complexity: 15, style: 10 },
    block: {
      block_weight: 20,
      pending_policy: 'EXCLUDE',
      items: [
        item('short_functions', 'HIGH', { max_statements: 15 }),
        item('few_parameters', 'MEDIUM', { max_parameters: 3 }),
        item('inheritance_polymorphism', 'LOW'),
      ],
    },
  },
];

const defaultDocument = () =>
  documentOf('JAVA', { correctness: 80, performance: 0, complexity: 0, style: 20 }, undefined);

/** Problems of a document, located by the path of the field, like the backend's `errors[]`. */
function issuesOf(document) {
  const issues = [];
  const weights = document?.base?.weights ?? {};
  const block = document?.criteria?.block_weight ?? 0;
  const total =
    ['correctness', 'performance', 'complexity', 'style'].reduce(
      (sum, key) => sum + Number(weights[key] ?? 0),
      0,
    ) + Number(block);
  if (total !== 100) {
    issues.push({
      field: 'base.weights',
      code: 'RUBRIC_WEIGHTS_SUM',
      message: 'Weights must add up to 100.',
    });
  }
  if (Number(weights.style ?? 0) > 0 && (document.base.style_checks ?? []).length === 0) {
    issues.push({
      field: 'base.style_checks',
      code: 'RUBRIC_STYLE_CHECKS_REQUIRED',
      message: 'Style weighs something but has no criterion.',
    });
  }
  for (const check of document?.base?.style_checks ?? []) {
    if (!STYLE_CHECKS.includes(check)) {
      issues.push({
        field: 'base.style_checks',
        code: 'RUBRIC_UNKNOWN_STYLE_CHECK',
        message: check,
      });
    }
  }
  (document?.criteria?.items ?? []).forEach((entry, index) => {
    const criterion = CRITERIA.get(entry.criterion_id);
    if (!criterion) {
      issues.push({
        field: `criteria.items[${index}]`,
        code: 'RUBRIC_UNKNOWN_CRITERION',
        message: entry.criterion_id,
      });
      return;
    }
    for (const param of criterion.params) {
      const value = entry.params?.[param.id];
      if (typeof value === 'number' && (value < param.min || value > param.max)) {
        issues.push({
          field: `criteria.items[${index}].params.${param.id}`,
          code: 'RUBRIC_OUT_OF_RANGE',
          message: `${param.id} must be between ${param.min} and ${param.max}.`,
        });
      }
    }
  });
  return issues;
}

/** Real share of the grade of each area and criterion, as the backend would compute it. */
function effectiveWeights(document) {
  const block = Number(document.criteria?.block_weight ?? 0);
  const items = (document.criteria?.items ?? []).map(entry => ({
    ...entry,
    enabled: entry.enabled ?? true,
    points: entry.exact_weight ?? IMPORTANCE_POINTS[entry.importance] ?? 2,
  }));
  const totalPoints = items.filter(entry => entry.enabled).reduce((sum, e) => sum + e.points, 0);
  const round = value => Math.round(value * 100) / 100;
  return {
    dimensions: { ...document.base.weights, custom_criteria: block },
    items: items.map(entry => {
      const inBlock = entry.enabled && totalPoints > 0 ? (entry.points / totalPoints) * 100 : 0;
      return {
        criterion_id: entry.criterion_id,
        enabled: entry.enabled,
        applicability: 'APPLICABLE',
        weight_in_block: round(inBlock),
        weight_of_total: round((inBlock * block) / 100),
      };
    }),
  };
}

const validationBody = document => ({
  valid: true,
  rubric: document,
  effective_weights: effectiveWeights(document),
  warnings: [],
});

const LLM_TEMPLATE = {
  criteria: [
    {
      criterion_id: 'functional_correctness',
      label: 'Corrección funcional',
      description: 'La solución cumple los requisitos del enunciado.',
      weight: 70,
    },
    {
      criterion_id: 'code_quality',
      label: 'Calidad del código',
      description: 'Nombres claros y una estructura mantenible.',
      weight: 30,
    },
  ],
  instruction_sections: [
    {
      section_id: 'course_guidance',
      title: 'Criterio de la cátedra',
      content: 'Explicá cada puntaje con evidencia observada en el código.',
    },
  ],
};

export function registerPracticalRubricMock(app, { requireSession }) {
  const documents = new Map();
  const llmRubrics = new Map();
  const evaluators = new Map();
  let documentVersion = 0;

  const problem = (res, status, slug, detail, errors, code) =>
    res
      .status(status)
      .type('application/problem+json')
      .json({
        type: `https://tpi.utn.frc/errors/${slug}`,
        title: slug,
        status,
        detail,
        instance: '',
        request_id: randomUUID(),
        ...(code ? { code } : {}),
        ...(errors ? { errors } : {}),
      });

  registerGradingPlanMock(app, {
    BASE,
    requireSession,
    problem,
    criteria: CRITERIA,
    styleChecks: STYLE_CHECKS,
  });

  // A writable teaching assignment lets the local professor account reach the
  // challenge creation flow while previewing the rubric UI.
  app.get('/api/course/course-cohorts/me', (req, res) => {
    if (!requireSession(req, res)) return;
    res.json({
      content: [
        {
          id: 'mock-course-cohort',
          course_base_name: 'Programación IV',
          status: 'ACTIVE',
          start_date: '2026-03-01',
          end_date: '2026-12-15',
          professor_role: 'PROFESSOR',
        },
      ],
      page: Number(req.query.page ?? 0),
      size: Number(req.query.size ?? 100),
      total_elements: 1,
      total_pages: 1,
    });
  });

  app.get('/api/course/course-cohorts/:id', (req, res) => {
    if (!requireSession(req, res)) return;
    res.json({
      id: req.params.id,
      course_base_id: 'mock-course-base',
      course_base_name: 'Programación IV',
      status: 'ACTIVE',
      start_date: '2026-03-01',
      end_date: '2026-12-15',
      professor_role: 'PROFESSOR',
      is_active: true,
      ai_enabled: process.env.PRACTICAL_RUBRIC_AI !== 'off',
      settings: { display_name: 'Programación IV · Mock' },
    });
  });

  app.get(`${BASE}/criteria-catalog`, (req, res) => {
    if (!requireSession(req, res)) return;
    const language = req.query.language;
    // Asked WITH a language, the backend leaves out the criteria that language cannot grade.
    res.json(
      language
        ? {
            language,
            categories: CATALOG.categories
              .map(category => ({
                ...category,
                criteria: category.criteria.filter(
                  item =>
                    item.support.find(entry => entry.language === language)?.applicability !==
                    'NOT_APPLICABLE',
                ),
              }))
              .filter(category => category.criteria.length > 0),
          }
        : CATALOG,
    );
  });

  app.get(`${BASE}/criteria-presets`, (req, res) => {
    if (!requireSession(req, res)) return;
    const language = LANGUAGES.includes(req.query.language) ? req.query.language : 'JAVA';
    res.json({
      language,
      presets: PRESET_DEFINITIONS.map(preset => ({
        id: preset.id,
        name: preset.name,
        description: preset.description,
        rubric: validationBody(documentOf(language, preset.weights, preset.block)),
      })),
    });
  });

  app.post(`${BASE}/evaluation-rubric/validate`, (req, res) => {
    if (!requireSession(req, res)) return;
    const issues = issuesOf(req.body);
    if (issues.length > 0) {
      problem(res, 422, 'validation-error', 'The rubric has problems.', issues);
      return;
    }
    res.json(validationBody(req.body));
  });

  app.get(`${BASE}/challenges/:id/evaluation-rubric/document`, (req, res) => {
    if (requireSession(req, res)) res.json(documents.get(req.params.id) ?? defaultDocument());
  });

  app.put(`${BASE}/challenges/:id/evaluation-rubric/document`, (req, res) => {
    if (!requireSession(req, res)) return;
    const issues = issuesOf(req.body);
    if (issues.length > 0) {
      problem(res, 422, 'validation-error', 'The rubric has problems.', issues);
      return;
    }
    documents.set(req.params.id, req.body);
    documentVersion += 1;
    res.json({
      mode: 'CUSTOM',
      evaluation_profile_id: randomUUID(),
      profile_name: 'Rúbrica del desafío',
      profile_version: documentVersion,
      preset_name: req.body.base?.preset_name ?? 'custom',
      preset_version: req.body.base?.preset_version ?? 1,
      language: req.body.language,
      correctness_threshold: req.body.base?.correctness_threshold ?? 50,
      weights: req.body.base.weights,
      style_checks: req.body.base.style_checks ?? [],
      applicable_dimensions: ['correctness', 'performance', 'complexity', 'style'],
      available_style_checks: STYLE_CHECKS,
      default_style_checks: COMMON_STYLE_CHECKS,
    });
  });

  app.get(`${BASE}/llm-grading-rubric-template`, (req, res) => {
    if (requireSession(req, res)) res.json(LLM_TEMPLATE);
  });

  app.get(`${BASE}/challenges/:id/llm-grading-rubric`, (req, res) => {
    if (!requireSession(req, res)) return;
    const stored = llmRubrics.get(req.params.id);
    if (stored) res.json(stored);
    else res.status(204).end();
  });

  app.put(`${BASE}/challenges/:id/llm-grading-rubric`, (req, res) => {
    if (!requireSession(req, res)) return;
    const criteria = req.body?.criteria ?? [];
    const total = Math.round(criteria.reduce((sum, c) => sum + Number(c.weight), 0) * 100) / 100;
    if (criteria.length === 0 || total !== 100) {
      problem(res, 400, 'validation-error', 'Criteria weights must add up to 100.');
      return;
    }
    const previous = llmRubrics.get(req.params.id);
    const stored = {
      rubric_version_id: randomUUID(),
      challenge_id: req.params.id,
      rubric_version: (previous?.rubric_version ?? 0) + 1,
      prompt_template_version: 'practical-grading-v2',
      criteria,
      instruction_sections: req.body?.instruction_sections ?? [],
    };
    llmRubrics.set(req.params.id, stored);
    res.json(stored);
  });

  app.get(`${BASE}/challenges/:id/llm-grading-evaluator`, (req, res) => {
    if (!requireSession(req, res)) return;
    res.json({
      challenge_id: req.params.id,
      evaluator: evaluators.get(req.params.id) ?? 'INTERNAL',
    });
  });

  app.put(`${BASE}/challenges/:id/llm-grading-evaluator`, (req, res) => {
    if (!requireSession(req, res)) return;
    const evaluator = req.body?.evaluator;
    if (evaluator !== 'INTERNAL' && evaluator !== 'LLM') {
      problem(res, 400, 'validation-error', 'evaluator must be INTERNAL or LLM.');
      return;
    }
    if (evaluator === 'LLM' && !llmRubrics.has(req.params.id)) {
      problem(res, 400, 'validation-error', 'Save an LLM rubric first.');
      return;
    }
    evaluators.set(req.params.id, evaluator);
    res.json({ challenge_id: req.params.id, evaluator });
  });
}
