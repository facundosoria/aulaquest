/**
 * Mock of the teacher calibration endpoints of llm-service (OpenAPI 3.21.0), for
 * `npm run mock:auth` + `npm run dev:ai-mock`: course rubrics and Golden Sets, the course
 * calibration (stability group of 3 runs, metrics, two-step activation) and a challenge's own
 * calibration. In memory, one state per course; snake_case like the real service, except the
 * challenge draft (ChallengeOverlay), which the real service also answers in camelCase.
 *
 * Runs advance with the clock: queued for 1 s, then running until RUN_MS, then finished.
 *
 * Scenarios (`LLM_CALIBRATION_MOCK_SCENARIO`):
 * - `ok` (default): every run passes PAR-14.
 * - `fail`: the third run of every group ends out of tolerance, so the group fails.
 * - `no-model`: starting a calibration answers 409 CALIBRATION_MODEL_NOT_SELECTED.
 * - `estimate-fail`: the context estimate answers 503 (see `llm-calibration-catalog-api.mjs`).
 */
import { randomUUID } from 'node:crypto';

import { registerLlmCalibrationCatalogMock } from './llm-calibration-catalog-api.mjs';
import { registerRubricAuthoringMock } from './llm-rubric-authoring-api.mjs';
import { registerCalibrationCopilotMock } from './llm-calibration-copilot-api.mjs';
import { registerCalibrationChallengesMock } from './llm-calibration-challenges-api.mjs';

const DIMENSIONS = ['AUTONOMY', 'CLARITY', 'PROGRESSION', 'COMPLIANCE', 'EFFICIENCY'];
const LABELS = {
  AUTONOMY: 'Autonomía',
  CLARITY: 'Claridad',
  PROGRESSION: 'Progresión',
  COMPLIANCE: 'Cumplimiento',
  EFFICIENCY: 'Eficiencia',
};
const RUN_MS = Number(process.env.LLM_CALIBRATION_MOCK_RUN_MS ?? 10_000);
const QUEUED_MS = Math.min(1_000, RUN_MS / 4);
const PREVIEW_TTL_MS = 10 * 60_000;
const MODEL = 'mock-evaluator-deployment';

const now = () => new Date().toISOString();

const anchor = (behavior, score) => ({ behavior, reference_score: score, example: null });

function templateDimensions() {
  return DIMENSIONS.map(key => ({
    key,
    label: LABELS[key],
    criterion: `Cómo se evalúa ${LABELS[key].toLowerCase()} en el intento.`,
    anchors: {
      low: anchor('Necesita ayuda constante.', 30),
      medium: anchor('Avanza con alguna pista.', 60),
      high: anchor('Resuelve por su cuenta.', 90),
    },
    weight: 20,
  }));
}

const TEMPLATE = {
  id: '10000000-0000-4000-8000-0000000000aa',
  family_id: '10000000-0000-4000-8000-0000000000ab',
  version: 1,
  name: 'Rúbrica institucional de uso de IA',
  state: 'PUBLISHED',
  revision: 1,
  dimensions: templateDimensions(),
};

function baseCase(order, statement, scores) {
  return {
    id: randomUUID(),
    order,
    transcript: [
      { role: 'STUDENT', content: `No entiendo cómo empezar: ${statement}`, position: 0 },
      { role: 'TUTOR', content: '¿Qué datos te da el enunciado?', position: 1 },
      { role: 'STUDENT', content: 'Ya probé un caso chico y funciona.', position: 2 },
    ],
    reference_scores: Object.fromEntries(DIMENSIONS.map((key, i) => [key, scores[i]])),
    challengeContext: { externalChallengeId: `base-${order}`, statement },
    metadata: {},
    author: 'plataforma',
    review_state: 'REVIEWED',
    score_justifications: {},
  };
}

/**
 * A published template saved before prompt approval existed: its detailed prompt answers
 * `USER_PROMPT`. The seeded `TEMPLATE` answers `APPROVED`; any other id (a draft made here)
 * answers 404, like a template with no prompt.
 */
const LEGACY_TEMPLATE = {
  ...TEMPLATE,
  id: '10000000-0000-4000-8000-0000000000ac',
  family_id: '10000000-0000-4000-8000-0000000000ad',
  name: 'Rúbrica institucional anterior a la aprobación',
};

const BASE = {
  id: '20000000-0000-4000-8000-0000000000aa',
  family_id: '20000000-0000-4000-8000-0000000000ab',
  name: 'Golden Set base de la plataforma',
  version: 1,
  state: 'PUBLISHED',
  cases: [
    baseCase(0, 'sumar los números de una lista', [80, 75, 70, 85, 72]),
    baseCase(1, 'invertir una cadena', [55, 60, 50, 65, 58]),
    baseCase(2, 'buscar el máximo de un arreglo', [90, 88, 85, 92, 80]),
  ],
};

/**
 * The draft the copilot mock hands over (`POST .../handoff`): the review by cards opens it, and the
 * mock makes it the first time it is read. The id is fixed so both mocks agree without sharing state.
 */
export const COPILOT_HANDOFF_DRAFT_ID = '30000000-0000-4000-8000-0000000000c1';

export function registerLlmCalibrationMock(app, { requireSession }) {
  const scenario = process.env.LLM_CALIBRATION_MOCK_SCENARIO ?? 'ok';
  const delayMs = Number(process.env.AI_MOCK_DELAY_MS ?? 400);
  const courses = new Map();
  /** The model each Idempotency-Key was first used with. */
  const keyModels = new Map();
  const replies = new Map();

  const send = (res, status, body) =>
    setTimeout(
      () => (body === undefined ? res.status(status).end() : res.status(status).json(body)),
      delayMs,
    );
  /** RFC 7807 like the real service: a stable `code` the screens decide on. */
  const problem = (res, status, code, detail, extra = {}) =>
    send(res, status, {
      type: `urn:tpi:llm:problem:${code.toLowerCase().replaceAll('_', '-')}`,
      title: code,
      status,
      detail,
      code,
      request_id: randomUUID(),
      ...extra,
    });

  const course = id => {
    if (!courses.has(id)) {
      courses.set(id, {
        id,
        rubrics: [],
        goldenSets: [],
        groups: [],
        runs: [],
        previews: new Map(),
        retiredRubrics: new Set(),
        active: null,
        assignments: [],
        challenges: new Map(),
        imports: new Map(),
      });
    }
    return courses.get(id);
  };

  const route = handler => (req, res) => {
    const user = requireSession(req, res);
    if (!user) return;
    if (user.role !== 'ADMIN' && user.role !== 'PROFESSOR') {
      problem(res, 403, 'forbidden', 'No tenés permiso para la calibración de este curso.');
      return;
    }
    req.calibrationActor = user.id;
    handler(req, res, req.params.courseId ? course(req.params.courseId) : null, user);
  };

  /**
   * Same Idempotency-Key, same answer (the real service keeps the first one); the same key with
   * another body is refused with 422 (`IDEMPOTENCY_KEY_REUSED`), never answered as if it matched.
   */
  const replay = (req, res) => {
    const supplied = req.get('Idempotency-Key');
    const key = supplied && JSON.stringify([req.calibrationActor, req.params.courseId, supplied]);
    if (!key || !replies.has(key)) return false;
    const [status, body, fingerprint] = replies.get(key);
    if (fingerprint !== undefined && fingerprint !== JSON.stringify(req.body ?? null)) {
      problem(res, 422, 'IDEMPOTENCY_KEY_REUSED', 'Esa clave ya se usó para otro pedido.');
      return true;
    }
    send(res, status, body);
    return true;
  };
  const remember = (req, status, body) => {
    const supplied = req.get('Idempotency-Key');
    const key = supplied && JSON.stringify([req.calibrationActor, req.params.courseId, supplied]);
    if (key) replies.set(key, [status, body, JSON.stringify(req.body ?? null)]);
  };

  // ---- Runs: state derived from the clock ------------------------------------------------
  function runView(run) {
    const elapsed = Date.now() - run.startedAt;
    const view = {
      id: run.id,
      course_id: run.courseId,
      stage: 'COURSE',
      rubric_version_id: run.rubricId,
      golden_set_version_id: run.goldenSetId,
      // Like llm-service, a run always records the model it used: the first candidate by default.
      model_deployment_id: run.deploymentId ?? candidateIds()?.[0] ?? MODEL,
      reason: 'MANUAL',
      created_at: run.createdAt,
    };
    if (elapsed < QUEUED_MS) return { ...view, state: 'QUEUED', progress: 0 };
    if (elapsed < RUN_MS) {
      return {
        ...view,
        state: 'RUNNING',
        progress: Math.min(99, Math.round(((elapsed - QUEUED_MS) / (RUN_MS - QUEUED_MS)) * 100)),
      };
    }
    const passed = !run.outOfTolerance;
    return {
      ...view,
      state: passed ? 'PASSED' : 'FAILED',
      progress: 100,
      mae_final: passed ? 2.4 + run.seed * 0.3 : 7.8,
      max_individual_error: passed ? 6 + run.seed : 14,
      finished_at: new Date(run.startedAt + RUN_MS).toISOString(),
    };
  }

  function groupView(group, state) {
    const runs = group.runIds.map(id => runView(state.runs.find(run => run.id === id)));
    const finals = runs.filter(run => run.state === 'PASSED' || run.state === 'FAILED');
    const anyFailed = runs.some(run => run.state === 'FAILED');
    const maes = runs.filter(run => run.mae_final !== undefined).map(run => run.mae_final);
    const spread = maes.length ? Math.max(...maes) - Math.min(...maes) : undefined;
    let groupState = 'RUNNING';
    if (anyFailed) groupState = 'FAILED';
    else if (finals.length === runs.length) groupState = spread <= 1 ? 'STABLE_PASSED' : 'FAILED';
    return {
      id: group.id,
      state: groupState,
      ...(spread !== undefined ? { mae_spread: Math.round(spread * 100) / 100 } : {}),
      created_at: group.createdAt,
      ...(groupState !== 'RUNNING' ? { finished_at: runs.at(-1).finished_at } : {}),
      runs,
    };
  }

  const findRun = (state, id) => state.runs.find(run => run.id === id);
  const groupOf = (state, runId) => state.groups.find(group => group.runIds.includes(runId));
  const published = (list, id) => list.find(item => item.id === id && item.state === 'PUBLISHED');

  /** The evaluator candidates a calibration may run with (the keys mock publishes them). */
  const candidateIds = () => app.locals.evaluatorCandidateIds?.() ?? null;
  /**
   * Like llm-service (OpenAPI 4.55): a `deployment_id` that is not a candidate answers 422 on the
   * field, and a key that comes back with another model answers 409.
   *
   * @returns true when it answered
   */
  const refuseModel = (req, res, deploymentId) => {
    const supplied = req.get('Idempotency-Key');
    const scopeKey = JSON.stringify([
      req.calibrationActor,
      req.params.courseId ?? 'platform',
      supplied,
    ]);
    if (supplied && keyModels.has(scopeKey) && keyModels.get(scopeKey) !== (deploymentId ?? null)) {
      problem(
        res,
        409,
        'LLM_IDEMPOTENCY_KEY_REUSED',
        'La Idempotency-Key ya se usó con otro modelo.',
      );
      return true;
    }
    // A course accepts any model of its own list (B1); the platform, the evaluator candidates.
    const ids =
      (req.params.courseId && app.locals.calibrationModelIds?.(req.params.courseId)) ||
      candidateIds();
    if (deploymentId != null && ids && !ids.includes(deploymentId)) {
      problem(res, 422, 'VALIDATION_ERROR', 'Hay campos inválidos.', {
        errors: [{ field: 'deployment_id', code: 'VALIDATION_INVALID_VALUE' }],
      });
      return true;
    }
    if (supplied) keyModels.set(scopeKey, deploymentId ?? null);
    return false;
  };

  function newRun(
    state,
    { rubricId, goldenSetId, seed, outOfTolerance, challengeId = null, deploymentId = null },
  ) {
    const run = {
      deploymentId,
      id: randomUUID(),
      courseId: state.id,
      rubricId,
      goldenSetId,
      seed,
      outOfTolerance,
      challengeId,
      startedAt: Date.now(),
      createdAt: now(),
    };
    state.runs.push(run);
    return run;
  }

  // ---- Rubrics ---------------------------------------------------------------------------
  const rubricBody = rubric => structuredClone(rubric);

  // ---- Institutional rubric templates (ADMIN, `/admin/rubric-templates`) -------------------
  // Shared by every course. Like the real service: create and save need the name and the five
  // dimensions (422), saving needs If-Match with the current revision (409), only a draft is
  // saved or published (409) and only a published one starts the next version (409). No DELETE.
  const templates = [TEMPLATE, LEGACY_TEMPLATE];
  // A retired template (DELETE) is logically gone: it leaves every list and every lookup.
  const findTemplate = id => templates.find(item => item.id === id && !item.retired);
  const templateAdminRoute = handler => (req, res) => {
    const user = requireSession(req, res);
    if (!user) return;
    if (user.role !== 'ADMIN') {
      problem(res, 403, 'forbidden', 'Solo un administrador gestiona las plantillas.');
      return;
    }
    handler(req, res);
  };
  const templateInputError = body => {
    const dimensions = body?.dimensions ?? [];
    const keys = new Set(dimensions.map(dimension => dimension.key));
    // Like llm-service's table: label is NOT NULL and weight must be greater than 0, even in a
    // draft. Sending nulls failed the insert and answered 422 whatever the name was.
    const invalidDimension = dimensions.some(
      dimension =>
        dimension.label == null ||
        dimension.criterion == null ||
        !dimension.anchors ||
        !(Number(dimension.weight) > 0 && Number(dimension.weight) <= 100),
    );
    return !body?.name?.trim() || keys.size !== DIMENSIONS.length || invalidDimension
      ? 'La plantilla debe incluir nombre y las cinco dimensiones completas'
      : null;
  };

  app.get(
    '/api/llm/admin/rubric-templates',
    templateAdminRoute((req, res) =>
      send(res, 200, { items: templates.filter(item => !item.retired).map(rubricBody) }),
    ),
  );
  // Prompt of a template (OpenAPI 4.59.0). APPROVED carries origin and approval; USER_PROMPT only
  // the text. 404: the template has none, does not exist, or the flag is off.
  app.get(
    '/api/llm/admin/rubric-templates/:id/detailed-prompt',
    templateAdminRoute((req, res) => {
      const id = req.params.id;
      const missing = () =>
        problem(res, 404, 'LLM_RESOURCE_NOT_FOUND', 'La plantilla no tiene un prompt guardado.');
      if (scenario === 'authoring-off' || !findTemplate(id)) return missing();
      if (id === TEMPLATE.id)
        return send(res, 200, {
          rubric_version_id: id,
          detailed_prompt:
            'Quiero evaluar cuánto resuelve el estudiante por su cuenta.\nPuntuá cada criterio de 0 a 100.',
          source: 'APPROVED',
          origin: 'EDITED',
          approved_by_user_id: '30000000-0000-4000-8000-000000000001',
          approved_at: '2026-10-20T14:30:00Z',
        });
      if (id === LEGACY_TEMPLATE.id)
        return send(res, 200, {
          rubric_version_id: id,
          detailed_prompt: 'Evaluá la autonomía del estudiante con ayuda del tutor.',
          source: 'USER_PROMPT',
        });
      return missing();
    }),
  );
  app.get(
    '/api/llm/admin/rubric-templates/:id',
    templateAdminRoute((req, res) => {
      const template = findTemplate(req.params.id);
      return template
        ? send(res, 200, rubricBody(template))
        : problem(res, 404, 'not_found', 'La plantilla no existe.');
    }),
  );
  app.post(
    '/api/llm/admin/rubric-templates',
    templateAdminRoute((req, res) => {
      const invalid = templateInputError(req.body);
      if (invalid) return problem(res, 422, 'validation_error', invalid);
      const template = {
        id: randomUUID(),
        family_id: randomUUID(),
        version: 1,
        name: req.body.name.trim(),
        state: 'DRAFT',
        revision: 1,
        dimensions: structuredClone(req.body.dimensions),
      };
      templates.push(template);
      res.location(`/api/llm/admin/rubric-templates/${template.id}`);
      return send(res, 201, rubricBody(template));
    }),
  );
  app.patch(
    '/api/llm/admin/rubric-templates/:id',
    templateAdminRoute((req, res) => {
      const template = findTemplate(req.params.id);
      if (!template) return problem(res, 404, 'not_found', 'La plantilla no existe.');
      const ifMatch = req.get('If-Match');
      if (!ifMatch) return problem(res, 400, 'validation_error', 'Falta If-Match.');
      const invalid = templateInputError(req.body);
      if (invalid) return problem(res, 422, 'validation_error', invalid);
      if (template.state !== 'DRAFT' || Number(ifMatch) !== template.revision)
        return problem(res, 409, 'conflict', 'El borrador cambió; recargá antes de guardar');
      Object.assign(template, {
        name: req.body.name.trim(),
        dimensions: structuredClone(req.body.dimensions),
        revision: template.revision + 1,
      });
      return send(res, 200, rubricBody(template));
    }),
  );
  app.post(
    '/api/llm/admin/rubric-templates/:id/publish',
    templateAdminRoute((req, res) => {
      const template = findTemplate(req.params.id);
      if (!template) return problem(res, 404, 'not_found', 'La plantilla no existe.');
      if (template.state !== 'DRAFT')
        return problem(res, 409, 'conflict', 'Sólo se publica un borrador');
      const weights = template.dimensions.map(dimension => Number(dimension.weight ?? 0));
      const total = weights.reduce((sum, weight) => sum + weight, 0);
      if (weights.some(weight => weight <= 0 || weight > 100) || Math.abs(total - 100) > 1e-9)
        return problem(res, 422, 'validation_error', 'Rubric weights must total 100');
      templates
        .filter(item => item.family_id === template.family_id && item.state === 'PUBLISHED')
        .forEach(item => (item.state = 'SUPERSEDED'));
      template.state = 'PUBLISHED';
      return send(res, 200);
    }),
  );
  app.post(
    '/api/llm/admin/rubric-templates/:id/next-version',
    templateAdminRoute((req, res) => {
      const template = findTemplate(req.params.id);
      if (template?.state !== 'PUBLISHED')
        return problem(res, 409, 'conflict', 'Sólo una plantilla publicada puede versionarse');
      const next = {
        ...rubricBody(template),
        id: randomUUID(),
        version:
          Math.max(
            ...templates.filter(item => item.family_id === template.family_id).map(i => i.version),
          ) + 1,
        state: 'DRAFT',
        revision: 1,
      };
      templates.push(next);
      res.location(`/api/llm/admin/rubric-templates/${next.id}`);
      return send(res, 201, rubricBody(next));
    }),
  );

  app.delete(
    '/api/llm/admin/rubric-templates/:id',
    templateAdminRoute((req, res) => {
      const template = findTemplate(req.params.id);
      if (!template) return problem(res, 404, 'LLM_RESOURCE_NOT_FOUND', 'La plantilla no existe.');
      if (template.state === 'DRAFT')
        return problem(res, 409, 'conflict', 'Solo se da de baja una plantilla publicada.');
      const calibrating = institutional.runs.some(
        run => run.rubricId === template.id && ['QUEUED', 'RUNNING'].includes(runView(run).state),
      );
      if (institutional.profile?.rubric_version_id === template.id || calibrating)
        return problem(
          res,
          409,
          'LLM_RESOURCE_IN_USE',
          'La rúbrica está en uso: calibrándose, activa en el curso o asignada a un desafío',
          { params: { resourceType: 'RUBRIC_TEMPLATE' } },
        );
      template.retired = true;
      return send(res, 204);
    }),
  );
  app.get(
    '/api/llm/rubric-templates',
    route((req, res) =>
      send(res, 200, {
        items: templates
          .filter(item => item.state === 'PUBLISHED' && !item.retired)
          .map(rubricBody),
      }),
    ),
  );
  app.get(
    '/api/llm/courses/:courseId/rubrics',
    route((req, res, state) => send(res, 200, { items: state.rubrics.map(rubricBody) })),
  );
  app.get(
    '/api/llm/courses/:courseId/rubrics/:versionId',
    route((req, res, state) => {
      // The rubrics made by the authoring flow are kept as packs: they are rubrics of the course too.
      const rubric =
        state.rubrics.find(item => item.id === req.params.versionId) ??
        (state.packs ?? []).find(item => item.id === req.params.versionId && !item.retired);
      return rubric
        ? send(res, 200, rubricBody(rubric))
        : problem(res, 404, 'not_found', 'La rúbrica no existe en el curso.');
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/rubrics',
    route((req, res, state) => {
      const { template_version_id: templateId, name } = req.body ?? {};
      const template = published(templates, templateId);
      if (!template || !name?.trim())
        return problem(res, 400, 'validation_error', 'Elegí una plantilla y un nombre.');
      const rubric = {
        id: randomUUID(),
        family_id: randomUUID(),
        version: 1,
        name: name.trim(),
        state: 'DRAFT',
        revision: 1,
        template_origin_version_id: template.id,
        dimensions: structuredClone(template.dimensions),
      };
      state.rubrics.push(rubric);
      res.location(`/api/llm/courses/${req.params.courseId}/rubrics/${rubric.id}`);
      return send(res, 201, rubricBody(rubric));
    }),
  );
  app.patch(
    '/api/llm/courses/:courseId/rubrics/:versionId',
    route((req, res, state) => {
      const rubric = state.rubrics.find(item => item.id === req.params.versionId);
      if (!rubric) return problem(res, 404, 'not_found', 'La rúbrica no existe en el curso.');
      const ifMatch = req.get('If-Match');
      if (!ifMatch) return problem(res, 400, 'validation_error', 'Falta If-Match.');
      if (rubric.state !== 'DRAFT')
        return problem(res, 409, 'conflict', 'Solo se edita un borrador.');
      if (Number(ifMatch) !== rubric.revision)
        return problem(
          res,
          409,
          'conflict',
          'El borrador fue actualizado en otro dispositivo; recargá antes de guardar',
        );
      const { name, dimensions } = req.body ?? {};
      const keys = new Set((dimensions ?? []).map(dimension => dimension.key));
      if (!name?.trim() || keys.size !== DIMENSIONS.length)
        return problem(
          res,
          422,
          'validation_error',
          'El borrador debe incluir nombre y exactamente las cinco dimensiones',
        );
      Object.assign(rubric, { name: name.trim(), dimensions, revision: rubric.revision + 1 });
      return send(res, 200, rubricBody(rubric));
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/rubrics/:versionId/publish',
    route((req, res, state) => {
      const rubric = state.rubrics.find(item => item.id === req.params.versionId);
      if (!rubric) return problem(res, 404, 'not_found', 'La rúbrica no existe en el curso.');
      if (rubric.state !== 'DRAFT')
        return problem(res, 409, 'conflict', 'Solo se publica un borrador.');
      const weights = rubric.dimensions.map(dimension => Number(dimension.weight ?? 0));
      const total = weights.reduce((sum, weight) => sum + weight, 0);
      if (weights.some(weight => weight <= 0) || Math.abs(total - 100) > 1e-9)
        return problem(res, 422, 'validation_error', 'Weights must be positive and sum to 100');
      const anchorsOk = rubric.dimensions.every(dimension => {
        const levels = ['low', 'medium', 'high'].map(level => dimension.anchors?.[level]);
        return (
          levels.every(
            level => level?.behavior?.trim() && Number.isInteger(level.reference_score),
          ) &&
          levels[0].reference_score < levels[1].reference_score &&
          levels[1].reference_score < levels[2].reference_score
        );
      });
      if (!anchorsOk)
        return problem(res, 422, 'validation_error', 'Anchors must be complete and increasing');
      state.rubrics
        .filter(item => item.family_id === rubric.family_id && item.state === 'PUBLISHED')
        .forEach(item => (item.state = 'SUPERSEDED'));
      rubric.state = 'PUBLISHED';
      suspendActive(state, 'NEW_RUBRIC_VERSION', run => run.rubricId !== rubric.id);
      return send(res, 204);
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/rubrics/:versionId/next-version',
    route((req, res, state) => {
      const rubric = state.rubrics.find(item => item.id === req.params.versionId);
      if (rubric?.state !== 'PUBLISHED')
        return problem(
          res,
          409,
          'conflict',
          'Solo una versión publicada del curso puede originar una nueva versión',
        );
      const next = {
        ...rubricBody(rubric),
        id: randomUUID(),
        version:
          Math.max(
            ...state.rubrics.filter(r => r.family_id === rubric.family_id).map(r => r.version),
          ) + 1,
        state: 'DRAFT',
        revision: 1,
      };
      state.rubrics.push(next);
      return send(res, 201, rubricBody(next));
    }),
  );

  // ---- Golden Sets -----------------------------------------------------------------------
  const summary = version => ({
    id: version.id,
    family_id: version.family_id,
    name: version.name,
    version: version.version,
    state: version.state,
    based_on_version_id: version.based_on_version_id ?? null,
    cases: version.cases.map(item => ({
      id: item.id,
      order: item.order,
      author: item.author,
      review_state: item.review_state,
    })),
    created_at: version.created_at,
    // Test cases made for a rubric pack (rubric authoring) say which one, as in the contract.
    prepared_for_rubric_version_id: version.prepared_for_rubric_version_id ?? null,
    prepared_dimension_keys: version.prepared_dimension_keys ?? null,
  });
  const detail = version => ({
    ...summary(version),
    cases: structuredClone(version.cases),
    prepared_for_rubric_version_id: version.prepared_for_rubric_version_id ?? null,
    prepared_dimension_keys: version.prepared_dimension_keys ?? null,
  });
  const findSet = (state, id) => state.goldenSets.find(item => item.id === id);

  const inRange = value => Number.isInteger(value) && value >= 0 && value <= 100;
  function validScores(scores, keys = DIMENSIONS) {
    return keys.every(key => inRange(scores?.[key])) && Object.values(scores ?? {}).every(inRange);
  }
  // A Golden Set derived for a rubric pack is scored on the pack's keys, like llm-service.
  const caseKeys = version =>
    version?.prepared_dimension_keys?.length ? version.prepared_dimension_keys : DIMENSIONS;

  // ---- Institutional golden set (OpenAPI 4.19.0): platform scope, no course owner ------------
  // The published base every course copies starts here; the admin versions it from the Backoffice.
  const platform = { goldenSets: [{ ...structuredClone(BASE), created_at: now() }] };
  const findPlatformSet = id => platform.goldenSets.find(item => item.id === id);
  const institutionalScores = scores =>
    validScores(scores) && Object.keys(scores ?? {}).every(key => DIMENSIONS.includes(key));
  app.get(
    '/api/llm/admin/golden-sets',
    route((req, res) =>
      send(res, 200, {
        items: platform.goldenSets
          .filter(set => !templates.find(t => t.id === set.prepared_for_rubric_version_id)?.retired)
          .map(summary),
      }),
    ),
  );
  app.post(
    '/api/llm/admin/golden-sets',
    route((req, res) => {
      const name = String(req.body?.name ?? '').trim();
      if (!name || name.length > 160)
        return problem(res, 422, 'validation', 'El nombre es obligatorio, de hasta 160 caracteres');
      // Like llm-service: unique among the live institutional golden sets, ignoring case.
      if (
        platform.goldenSets.some(
          item => item.state !== 'SUPERSEDED' && item.name.toLowerCase() === name.toLowerCase(),
        )
      )
        return problem(
          res,
          409,
          'conflict',
          'Ya existe un Golden Set institucional con ese nombre',
        );
      const version = {
        id: randomUUID(),
        family_id: randomUUID(),
        name,
        version: 1,
        state: 'DRAFT',
        based_on_version_id: null,
        cases: [],
        created_at: now(),
      };
      platform.goldenSets.push(version);
      return send(res, 201, summary(version));
    }),
  );
  app.get(
    '/api/llm/admin/golden-sets/:versionId',
    route((req, res) => {
      const version = findPlatformSet(req.params.versionId);
      return version
        ? send(res, 200, detail(version))
        : problem(res, 404, 'not_found', 'El Golden Set institucional no existe');
    }),
  );
  app.delete(
    '/api/llm/admin/golden-sets/:versionId',
    route((req, res) => {
      const version = findPlatformSet(req.params.versionId);
      if (!version) return problem(res, 404, 'not_found', 'El Golden Set institucional no existe');
      if (version.state !== 'DRAFT')
        return problem(res, 409, 'conflict', 'No se puede eliminar: el Golden Set fue publicado');
      platform.goldenSets = platform.goldenSets.filter(item => item !== version);
      return send(res, 204);
    }),
  );
  app.post(
    '/api/llm/admin/golden-sets/:versionId/cases',
    route((req, res) => {
      const version = findPlatformSet(req.params.versionId);
      if (!version) return problem(res, 404, 'not_found', 'El Golden Set institucional no existe');
      if (version.state !== 'DRAFT')
        return problem(
          res,
          409,
          'conflict',
          'El caso sólo puede crearse en un borrador institucional',
        );
      if (version.cases.length >= 5)
        return problem(res, 409, 'conflict', 'Un Golden Set admite como máximo cinco casos');
      if (!institutionalScores(req.body?.reference_scores))
        return problem(
          res,
          400,
          'validation',
          'Los puntajes son las cinco dimensiones, de 0 a 100',
        );
      const item = {
        id: randomUUID(),
        order: version.cases.length,
        transcript: req.body.transcript ?? [],
        reference_scores: req.body.reference_scores,
        challengeContext: req.body.challengeContext ?? null,
        metadata: req.body.metadata ?? {},
        author: 'mock-admin',
        review_state: 'DRAFT',
        score_justifications: req.body.score_justifications ?? {},
      };
      version.cases.push(item);
      return send(res, 201, {
        id: item.id,
        order: item.order,
        author: item.author,
        review_state: item.review_state,
      });
    }),
  );
  app.patch(
    '/api/llm/admin/golden-sets/:versionId/cases/:caseId',
    route((req, res) => {
      const version = findPlatformSet(req.params.versionId);
      if (!version) return problem(res, 404, 'not_found', 'El Golden Set institucional no existe');
      const item = version.cases.find(entry => entry.id === req.params.caseId);
      if (!item) return problem(res, 404, 'not_found', 'El caso no existe');
      if (version.state !== 'DRAFT')
        return problem(
          res,
          409,
          'conflict',
          'El caso sólo puede editarse en un borrador institucional',
        );
      if (!institutionalScores(req.body?.reference_scores))
        return problem(
          res,
          400,
          'validation',
          'Los puntajes son las cinco dimensiones, de 0 a 100',
        );
      Object.assign(item, {
        transcript: req.body.transcript ?? [],
        reference_scores: req.body.reference_scores,
        challengeContext: req.body.challengeContext ?? null,
        metadata: req.body.metadata ?? {},
        score_justifications: req.body.score_justifications ?? {},
      });
      return send(res, 200, {
        id: item.id,
        order: item.order,
        author: item.author,
        review_state: item.review_state,
      });
    }),
  );
  app.delete(
    '/api/llm/admin/golden-sets/:versionId/cases/:caseId',
    route((req, res) => {
      const version = findPlatformSet(req.params.versionId);
      if (!version) return problem(res, 404, 'not_found', 'El Golden Set institucional no existe');
      const index = version.cases.findIndex(entry => entry.id === req.params.caseId);
      if (index < 0) return problem(res, 404, 'not_found', 'El caso no existe');
      if (version.state !== 'DRAFT')
        return problem(
          res,
          409,
          'conflict',
          'El caso sólo puede quitarse de un borrador institucional',
        );
      version.cases.splice(index, 1);
      version.cases.forEach((entry, order) => (entry.order = order));
      return send(res, 204);
    }),
  );
  app.post(
    '/api/llm/admin/golden-sets/:versionId/publish',
    route((req, res) => {
      const version = findPlatformSet(req.params.versionId);
      if (!version) return problem(res, 404, 'not_found', 'El Golden Set institucional no existe');
      if (version.cases.length < 3 || version.cases.length > 5)
        return problem(
          res,
          409,
          'conflict',
          'Para publicar el Golden Set necesitás entre tres y cinco casos',
        );
      if (version.state !== 'DRAFT')
        return problem(res, 409, 'conflict', 'El Golden Set institucional ya no es un borrador');
      // Like a course version: the family keeps one published version, the older one is replaced.
      platform.goldenSets
        .filter(item => item.family_id === version.family_id && item.state === 'PUBLISHED')
        .forEach(item => (item.state = 'SUPERSEDED'));
      version.state = 'PUBLISHED';
      return send(res, 200);
    }),
  );
  app.post(
    '/api/llm/admin/golden-sets/:versionId/next-version',
    route((req, res) => {
      const source = findPlatformSet(req.params.versionId);
      if (!source) return problem(res, 404, 'not_found', 'El Golden Set institucional no existe');
      if (source.state !== 'PUBLISHED')
        return problem(
          res,
          409,
          'conflict',
          'Solo una versión institucional publicada puede originar otra',
        );
      const next = {
        ...structuredClone(source),
        id: randomUUID(),
        version:
          Math.max(
            ...platform.goldenSets
              .filter(v => v.family_id === source.family_id)
              .map(v => v.version),
          ) + 1,
        state: 'DRAFT',
        based_on_version_id: source.id,
        created_at: now(),
      };
      next.cases.forEach(entry => (entry.id = randomUUID()));
      platform.goldenSets.push(next);
      return send(res, 201, summary(next));
    }),
  );

  // ---- Institutional calibration (ADMIN): the profile and the runs of the evaluator model ----
  // The profile pairs a published template with a published institutional golden set; a run
  // calibrates the selected candidate with that pair (no body), like llm-service.
  const institutional = { profile: null, runs: [] };
  const institutionalRun = run => {
    const view = runView(run);
    delete view.course_id;
    return { ...view, stage: 'INSTITUTIONAL' };
  };
  app.get(
    '/api/llm/admin/institutional-calibration/profile',
    templateAdminRoute((req, res) =>
      institutional.profile
        ? send(res, 200, institutional.profile)
        : problem(
            res,
            409,
            'LLM_INSTITUTIONAL_PROFILE_NOT_CONFIGURED',
            'Todavía no hay un perfil de calibración institucional',
          ),
    ),
  );
  app.post(
    '/api/llm/admin/institutional-calibration/profile',
    templateAdminRoute((req, res) => {
      const goldenSetId = req.body?.golden_set_version_id;
      const rubricId = req.body?.rubric_version_id;
      if (
        findPlatformSet(goldenSetId)?.state !== 'PUBLISHED' ||
        findTemplate(rubricId)?.state !== 'PUBLISHED'
      )
        return problem(
          res,
          422,
          'CALIBRATION_VERSIONS_NOT_PUBLISHED',
          'La plantilla y los casos de prueba tienen que estar publicados',
        );
      institutional.profile = {
        golden_set_version_id: goldenSetId,
        rubric_version_id: rubricId,
        configured_at: now(),
      };
      return res.status(204).end();
    }),
  );
  app.get(
    '/api/llm/admin/institutional-calibration/runs',
    templateAdminRoute((req, res) => {
      const readInteger = value =>
        value === undefined ? null : /^-?\d+$/.test(String(value)) ? Number(value) : NaN;
      const limit = readInteger(req.query.limit);
      const offset = readInteger(req.query.offset);
      if (
        (limit !== null && (!Number.isInteger(limit) || limit < 1 || limit > 100)) ||
        (offset !== null && (!Number.isSafeInteger(offset) || offset < 0))
      ) {
        return problem(res, 400, 'validation_error', 'Paginación inválida.');
      }
      const runs = [...institutional.runs].reverse();
      const start = offset ?? 0;
      const end = limit === null ? undefined : start + limit;
      return send(res, 200, {
        items: runs.slice(start, end).map(institutionalRun),
        total: runs.length,
        limit,
        offset,
      });
    }),
  );
  app.post(
    '/api/llm/admin/institutional-calibration/runs',
    templateAdminRoute((req, res) => {
      if (replay(req, res)) return;
      const deploymentId = req.body?.deployment_id ?? null;
      if (refuseModel(req, res, deploymentId)) return;
      const profile = institutional.profile;
      if (!profile)
        return problem(res, 409, 'CALIBRATION_PROFILE_MISSING', 'Falta el perfil institucional');
      const run = {
        deploymentId,
        id: randomUUID(),
        courseId: null,
        rubricId: profile.rubric_version_id,
        goldenSetId: profile.golden_set_version_id,
        createdAt: now(),
        startedAt: Date.now(),
        seed: institutional.runs.length % 3,
        outOfTolerance: false,
      };
      institutional.runs.push(run);
      const body = institutionalRun(run);
      remember(req, 202, body);
      return send(res, 202, body);
    }),
  );
  app.get(
    '/api/llm/admin/institutional-calibration/runs/:runId',
    templateAdminRoute((req, res) => {
      const run = institutional.runs.find(item => item.id === req.params.runId);
      if (!run) return problem(res, 404, 'not-found', 'La corrida no existe');
      const view = institutionalRun(run);
      const done = view.state === 'PASSED' || view.state === 'FAILED';
      return send(res, 200, {
        run: view,
        dimension_errors: done
          ? Object.fromEntries(
              (findTemplate(run.rubricId)?.dimensions.map(item => item.key) ?? DIMENSIONS).map(
                (key, index) => [key, 1.5 + index * 0.6 + run.seed * 0.2],
              ),
            )
          : {},
        evaluator_promotion:
          view.state === 'PASSED'
            ? { state: 'PROMOTED', reason_code: null, at: view.finished_at }
            : null,
      });
    }),
  );

  // The case by case numbers of an institutional run (llm-service B1), same schema as a course's.
  // `MOCK_NO_INSTITUTIONAL_METRICS=1` leaves it out, like a back that does not have it yet (404).
  app.get(
    '/api/llm/admin/institutional-calibration/runs/:runId/metrics',
    templateAdminRoute((req, res) => {
      const run = institutional.runs.find(item => item.id === req.params.runId);
      if (!run || process.env.MOCK_NO_INSTITUTIONAL_METRICS === '1')
        return problem(res, 404, 'not-found', 'La corrida no existe');
      const view = institutionalRun(run);
      return send(res, 200, {
        run_id: run.id,
        metrics:
          view.state === 'RUNNING' || view.state === 'QUEUED'
            ? []
            : metricsOf(run, findPlatformSet(run.goldenSetId)),
      });
    }),
  );

  // ---- Platform authoring (ADMIN, llm-service P8) -----------------------------------------
  // The same confirmation as a course's, over the institutional pieces: it publishes the template
  // and its golden set, points the profile at them and starts an institutional run. The steps
  // before it (prompt, external AI, platform AI) answer as the course "platform".
  const institutionalCases = cases =>
    cases.map((item, order) => ({
      id: randomUUID(),
      order,
      transcript: item.transcript.map((message, position) => ({ ...message, position })),
      reference_scores: item.reference_scores,
      score_justifications: item.score_justifications,
      metadata: { level_hint: item.level_hint },
      author: 'admin',
      review_state: 'REVIEWED',
    }));
  const startInstitutional = (rubricId, goldenSetId) => {
    institutional.profile = {
      golden_set_version_id: goldenSetId,
      rubric_version_id: rubricId,
      configured_at: now(),
    };
    const run = {
      id: randomUUID(),
      courseId: null,
      rubricId,
      goldenSetId,
      createdAt: now(),
      startedAt: Date.now(),
      seed: institutional.runs.length % 3,
      outOfTolerance: false,
    };
    institutional.runs.push(run);
    return run;
  };
  const publishGoldenSet = (name, rubric, cases) => {
    const set = {
      id: randomUUID(),
      family_id: randomUUID(),
      name,
      version: 1,
      state: 'PUBLISHED',
      based_on_version_id: null,
      prepared_for_rubric_version_id: rubric.id,
      prepared_dimension_keys: rubric.dimensions.map(item => item.key),
      cases: institutionalCases(cases),
      created_at: now(),
    };
    platform.goldenSets.push(set);
    return set;
  };
  app.post(
    '/api/llm/admin/rubric-authoring/confirmations',
    templateAdminRoute((req, res) => {
      if (replay(req, res)) return;
      if (!req.get('Idempotency-Key'))
        return problem(res, 400, 'validation_error', 'Falta Idempotency-Key.');
      const {
        origin,
        rubric_name: asked,
        user_prompt: prompt,
        bundle,
        base_rubric_version_id: baseId,
      } = req.body ?? {};
      if (!['AI_ASSISTED', 'EXTERNAL_AI', 'MANUAL'].includes(origin))
        return problem(res, 422, 'validation_error', 'origin');
      const base = baseId ? findTemplate(baseId) : null;
      if (baseId && !base) return problem(res, 404, 'LLM_RESOURCE_NOT_FOUND', 'No existe.');
      const name = base ? base.name : String(asked ?? '').trim();
      if (!name) return problem(res, 422, 'validation_error', 'rubric_name');
      if (origin !== 'MANUAL' && !String(prompt ?? '').trim())
        return problem(res, 422, 'validation_error', 'user_prompt');
      if (!base && templates.some(item => item.name.toLowerCase() === name.toLowerCase()))
        return problem(res, 409, 'LLM_RUBRIC_NAME_TAKEN', 'Ya hay una plantilla con ese nombre.');
      const dimensions = bundle?.dimensions ?? [];
      const cases = bundle?.golden_cases ?? [];
      if (!dimensions.length || cases.length < 3)
        return problem(res, 422, 'RUBRIC_BUNDLE_INVALID', 'El bundle no es válido.', {
          errors: [{ path: 'golden_cases', code: 'CASE_COUNT', message: 'Entre 3 y 5 casos.' }],
        });
      const family = base?.family_id ?? randomUUID();
      const template = {
        id: randomUUID(),
        family_id: family,
        version: base
          ? Math.max(...templates.filter(item => item.family_id === family).map(i => i.version)) + 1
          : 1,
        name,
        state: 'PUBLISHED',
        revision: 1,
        dimensions: dimensions.map(item => ({
          key: item.key,
          label: item.name,
          criterion: item.description,
          weight: item.weight,
          anchors: Object.fromEntries(
            ['low', 'medium', 'high'].map(level => [
              level,
              {
                behavior: item.levels?.[level]?.behavior ?? '',
                example: item.levels?.[level]?.example ?? '',
                reference_score: item.levels?.[level]?.reference_score ?? 0,
              },
            ]),
          ),
        })),
      };
      templates.push(template);
      const set = publishGoldenSet(`${name} · v${template.version}`, template, cases);
      const run = startInstitutional(template.id, set.id);
      const body = {
        rubric_version_id: template.id,
        golden_set_version_id: set.id,
        calibration_run_id: run.id,
        state: 'QUEUED',
      };
      remember(req, 201, body);
      return send(res, 201, body);
    }),
  );

  app.get(
    '/api/llm/courses/:courseId/golden-sets',
    route((req, res, state) =>
      send(res, 200, {
        items: state.goldenSets
          .filter(set => !state.retiredRubrics.has(set.prepared_for_rubric_version_id))
          .map(summary),
      }),
    ),
  );
  app.get(
    '/api/llm/courses/:courseId/golden-sets/base-versions',
    route((req, res) =>
      send(res, 200, {
        items: [
          {
            id: BASE.id,
            family_id: BASE.family_id,
            name: BASE.name,
            version: BASE.version,
            case_count: BASE.cases.length,
          },
        ],
      }),
    ),
  );
  app.post(
    '/api/llm/courses/:courseId/golden-sets',
    route((req, res, state) => {
      if (replay(req, res)) return;
      const name = req.body?.name?.trim();
      if (!name) return problem(res, 422, 'validation_error', 'El Golden Set necesita un nombre.');
      if (
        state.goldenSets.some(
          item => item.name === name && item.state !== 'SUPERSEDED' && item.version === 1,
        )
      )
        return problem(res, 409, 'conflict', 'Ya hay un Golden Set con ese nombre en el curso.');
      const version = {
        id: randomUUID(),
        family_id: randomUUID(),
        name,
        version: 1,
        state: 'DRAFT',
        cases: [],
        created_at: now(),
      };
      state.goldenSets.push(version);
      remember(req, 201, summary(version));
      return send(res, 201, summary(version));
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/golden-sets/copy-from-base/:baseVersionId',
    route((req, res, state) => {
      if (replay(req, res)) return;
      if (req.params.baseVersionId !== BASE.id)
        return problem(res, 409, 'conflict', 'La versión base no existe o no está publicada');
      if (state.goldenSets.some(item => item.based_on_version_id === BASE.id))
        return problem(res, 409, 'conflict', 'El curso ya posee un Golden Set');
      const version = {
        id: randomUUID(),
        family_id: randomUUID(),
        name: BASE.name,
        version: 1,
        state: 'DRAFT',
        based_on_version_id: BASE.id,
        cases: BASE.cases.map(item => ({ ...structuredClone(item), id: randomUUID() })),
        created_at: now(),
      };
      state.goldenSets.push(version);
      remember(req, 201, summary(version));
      return send(res, 201, summary(version));
    }),
  );
  app.get(
    '/api/llm/courses/:courseId/golden-sets/:versionId',
    route((req, res, state) => {
      const version = findSet(state, req.params.versionId);
      return version
        ? send(res, 200, detail(version))
        : problem(res, 404, 'not_found', 'El Golden Set no existe en el curso');
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/golden-sets/:versionId/cases',
    route((req, res, state) => {
      if (replay(req, res)) return;
      const version = findSet(state, req.params.versionId);
      if (version?.state !== 'DRAFT')
        return problem(
          res,
          409,
          'conflict',
          'El caso sólo puede agregarse a un Golden Set borrador del curso',
        );
      if (version.cases.length >= 5)
        return problem(res, 409, 'conflict', 'Un Golden Set admite como máximo cinco casos');
      if (!validScores(req.body?.reference_scores, caseKeys(version)))
        return problem(
          res,
          400,
          'validation',
          'El puntaje de referencia es obligatorio y debe estar entre 0 y 100',
        );
      const item = {
        id: randomUUID(),
        order: version.cases.length,
        transcript: req.body.transcript ?? [],
        reference_scores: req.body.reference_scores,
        challengeContext: req.body.challengeContext ?? null,
        metadata: req.body.metadata ?? {},
        author: 'mock-teacher',
        review_state: 'DRAFT',
        score_justifications: req.body.score_justifications ?? {},
      };
      version.cases.push(item);
      const body = {
        id: item.id,
        order: item.order,
        author: item.author,
        review_state: item.review_state,
      };
      remember(req, 201, body);
      return send(res, 201, body);
    }),
  );
  app.patch(
    '/api/llm/courses/:courseId/golden-sets/:versionId/cases/:caseId',
    route((req, res, state) => {
      const version = findSet(state, req.params.versionId);
      const item = version?.cases.find(c => c.id === req.params.caseId);
      if (version?.state !== 'DRAFT' || !item)
        return problem(
          res,
          409,
          'conflict',
          'El caso sólo puede editarse en un Golden Set borrador del curso',
        );
      if (!validScores(req.body?.reference_scores, caseKeys(version)))
        return problem(
          res,
          400,
          'validation',
          'El puntaje de referencia es obligatorio y debe estar entre 0 y 100',
        );
      Object.assign(item, {
        transcript: req.body.transcript ?? [],
        reference_scores: req.body.reference_scores,
        challengeContext: req.body.challengeContext ?? null,
        metadata: req.body.metadata ?? {},
        score_justifications: req.body.score_justifications ?? {},
      });
      return send(res, 200, {
        id: item.id,
        order: item.order,
        author: item.author,
        review_state: item.review_state,
      });
    }),
  );
  app.delete(
    '/api/llm/courses/:courseId/golden-sets/:versionId/cases/:caseId',
    route((req, res, state) => {
      const version = findSet(state, req.params.versionId);
      const index = version?.cases.findIndex(c => c.id === req.params.caseId) ?? -1;
      if (version?.state !== 'DRAFT' || index < 0)
        return problem(
          res,
          409,
          'conflict',
          'El caso sólo puede quitarse de un Golden Set borrador del curso',
        );
      version.cases.splice(index, 1);
      return send(res, 204);
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/golden-sets/:versionId/publish',
    route((req, res, state) => {
      if (replay(req, res)) return;
      const version = findSet(state, req.params.versionId);
      if (version?.state !== 'DRAFT')
        return problem(res, 409, 'conflict', 'Solo se publica un borrador.');
      if (version.cases.length < 3 || version.cases.length > 5)
        return problem(
          res,
          409,
          'conflict',
          'Para publicar el Golden Set necesitás entre tres y cinco casos',
        );
      state.goldenSets
        .filter(item => item.family_id === version.family_id && item.state === 'PUBLISHED')
        .forEach(item => (item.state = 'SUPERSEDED'));
      version.state = 'PUBLISHED';
      suspendActive(state, 'NEW_GOLDEN_SET_VERSION', run => run.goldenSetId !== version.id);
      remember(req, 200, undefined);
      return send(res, 200);
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/golden-sets/:versionId/next-version',
    route((req, res, state) => {
      const version = findSet(state, req.params.versionId);
      if (version?.state !== 'PUBLISHED')
        return problem(
          res,
          409,
          'conflict',
          'Solo una versión publicada del curso puede originar una nueva versión',
        );
      const next = {
        ...structuredClone(version),
        id: randomUUID(),
        version:
          Math.max(
            ...state.goldenSets.filter(g => g.family_id === version.family_id).map(g => g.version),
          ) + 1,
        state: 'DRAFT',
        based_on_version_id: version.id,
        created_at: now(),
      };
      next.cases = next.cases.map(item => ({ ...item, id: randomUUID() }));
      state.goldenSets.push(next);
      return send(res, 201, summary(next));
    }),
  );
  app.delete(
    '/api/llm/courses/:courseId/golden-sets/:versionId',
    route((req, res, state) => {
      const version = findSet(state, req.params.versionId);
      const used = state.runs.some(run => run.goldenSetId === version?.id);
      if (version?.state !== 'DRAFT' || used)
        return problem(
          res,
          409,
          'conflict',
          'No se puede eliminar: el Golden Set fue publicado, calibrado o está vinculado a un desafío, examen o intento.',
        );
      state.goldenSets.splice(state.goldenSets.indexOf(version), 1);
      return send(res, 204);
    }),
  );

  /** Publishing a new rubric or Golden Set suspends the active calibration that used another one. */
  function suspendActive(state, reason, isAffected) {
    const active = state.active && findRun(state, state.active.calibration_run_id);
    if (active && isAffected(active)) {
      state.active = null;
      state.suspendedReason = reason;
    }
  }

  // ---- Course calibration ----------------------------------------------------------------

  app.get(
    '/api/llm/courses/:courseId/calibrations',
    route((req, res, state) => send(res, 200, { items: state.runs.map(runView) })),
  );
  app.get(
    '/api/llm/courses/:courseId/calibration-history',
    route((req, res, state) => {
      // An empty value is invalid, as in llm-service: only a missing one takes the default.
      const number = (value, fallback) =>
        value === undefined ? fallback : value === '' ? Number.NaN : Number(value);
      const page = number(req.query.page, 0);
      const size = number(req.query.size, 20);
      if (!Number.isInteger(page) || !Number.isInteger(size) || page < 0 || size < 1 || size > 100)
        return problem(res, 400, 'validation_error', 'Paginación inválida.');
      // Newest first, without the course id, as llm-service answers it.
      const runs = [...state.runs]
        .reverse()
        .map(runView)
        .map(({ course_id: _course, ...run }) => run);
      return send(res, 200, {
        items: runs.slice(page * size, page * size + size),
        page,
        size,
        total_elements: runs.length,
      });
    }),
  );
  app.get(
    '/api/llm/courses/:courseId/calibrations/stability-groups',
    route((req, res, state) =>
      send(res, 200, { items: state.groups.map(group => groupView(group, state)) }),
    ),
  );
  app.post(
    '/api/llm/courses/:courseId/calibrations',
    route((req, res, state) => {
      if (replay(req, res)) return;
      if (!req.get('Idempotency-Key'))
        return problem(res, 400, 'validation_error', 'Falta Idempotency-Key.');
      if (scenario === 'no-model')
        return problem(
          res,
          409,
          'CALIBRATION_MODEL_NOT_SELECTED',
          'El administrador debe seleccionar un modelo candidato para calibrar',
        );
      const {
        rubric_version_id: rubricId,
        golden_set_version_id: goldenSetId,
        deployment_id: deploymentId,
      } = req.body ?? {};
      if (refuseModel(req, res, deploymentId)) return;
      const goldenSet = published(state.goldenSets, goldenSetId);
      const rubric = published(state.rubrics, rubricId) ?? published(state.packs ?? [], rubricId);
      if (!rubric || !goldenSet)
        return problem(
          res,
          409,
          'CALIBRATION_VERSIONS_NOT_PUBLISHED',
          'Las versiones publicadas no pertenecen al curso',
        );
      if (goldenSet.cases.length < 3)
        return problem(
          res,
          400,
          'CALIBRATION_GOLDEN_SET_INCOMPLETE',
          'El Golden Set necesita al menos tres casos.',
        );
      const group = { id: randomUUID(), createdAt: now(), runIds: [] };
      for (let seed = 0; seed < 3; seed++) {
        const run = newRun(state, {
          rubricId,
          goldenSetId,
          seed,
          outOfTolerance: scenario === 'fail' && seed === 2,
          deploymentId: deploymentId ?? null,
        });
        group.runIds.push(run.id);
      }
      state.groups.unshift(group);
      const first = runView(findRun(state, group.runIds[0]));
      remember(req, 202, first);
      return send(res, 202, first);
    }),
  );
  app.get(
    '/api/llm/courses/:courseId/calibrations/:runId',
    route((req, res, state) => {
      const run = findRun(state, req.params.runId);
      return run
        ? send(res, 200, runView(run))
        : problem(res, 404, 'not_found', 'La corrida no existe.');
    }),
  );
  /** The case by case numbers of a run: the reference score, the model's and the gap. */
  const metricsOf = (run, goldenSet) => {
    const keys = goldenSet?.prepared_dimension_keys ?? DIMENSIONS;
    return (goldenSet?.cases ?? []).flatMap((item, caseIndex) =>
      keys.map((dimension, i) => {
        const human = item.reference_scores[dimension] ?? 0;
        const error = run.outOfTolerance
          ? caseIndex === 0 && i === 0
            ? 14
            : 7
          : (caseIndex + i + run.seed) % 6;
        return {
          run_id: run.id,
          case_id: item.id,
          subcriterion_id: null,
          dimension,
          human_score: human,
          model_score: Math.min(100, human + error),
          absolute_error: error,
          threshold: 10,
        };
      }),
    );
  };
  app.get(
    '/api/llm/courses/:courseId/calibrations/:runId/metrics',
    route((req, res, state) => {
      const run = findRun(state, req.params.runId);
      if (!run) return problem(res, 404, 'not_found', 'La corrida no existe.');
      const view = runView(run);
      return send(res, 200, {
        run_id: run.id,
        metrics:
          view.state === 'RUNNING' || view.state === 'QUEUED'
            ? []
            : metricsOf(run, findSet(state, run.goldenSetId)),
      });
    }),
  );
  // ---- Corrections of a finished run (G): each one creates a derived run, the original stays ----
  // Instant ones (reference scores, accept the model's, re-verdict) answer 201 with a run that is
  // already finished; a retry answers 202 with a run that goes through the clock. A change over 20
  // points asks to confirm (409 `confirmation_required`).
  const modelMedian = (run, set, item) => {
    const scores = {};
    for (const row of metricsOf(run, set))
      if (row.case_id === item.id) scores[row.dimension] = row.model_score;
    return scores;
  };
  const finishedRun = (state, parent, set, instant) => {
    const run = newRun(state, {
      rubricId: parent.rubricId,
      goldenSetId: set.id,
      seed: parent.seed,
      outOfTolerance: parent.outOfTolerance,
      deploymentId: parent.deploymentId,
    });
    run.parentRunId = parent.id;
    if (instant) run.startedAt = Date.now() - RUN_MS - 1;
    return run;
  };
  const correctionBody = (run, parent, set, reevaluating, noHuman) => ({
    run_id: run.id,
    parent_run_id: parent.id,
    state: runView(run).state,
    golden_set_version_id: set.id,
    cases_to_reevaluate: reevaluating,
    sin_referencia_humana_independiente: noHuman,
  });
  /** A copy of the set of the run with the given reference scores, published for the new run. */
  const derivedSet = (state, parent, change) => {
    const base = findSet(state, parent.goldenSetId);
    const set = structuredClone(base);
    set.id = randomUUID();
    set.state = 'PUBLISHED';
    set.version = (base.version ?? 1) + 1;
    set.cases = set.cases.map(item => ({ ...item, reference_scores: change(item) }));
    state.goldenSets.push(set);
    return set;
  };
  /** Express 5 reads `:` as a parameter, so the verbs `:accept-model-scores` use a regex. */
  const correctionRoute = (method, pattern, handler) =>
    app[method](pattern, (req, res) => {
      const user = requireSession(req, res);
      if (!user) return;
      if (user.role !== 'ADMIN' && user.role !== 'PROFESSOR')
        return problem(
          res,
          403,
          'forbidden',
          'No tenés permiso para la calibración de este curso.',
        );
      req.calibrationActor = user.id;
      req.params.courseId = req.params[0] ?? req.params.courseId;
      const state = course(req.params.courseId);
      if (replay(req, res)) return;
      const parent = findRun(state, req.params[1] ?? req.params.runId);
      if (!parent) return problem(res, 404, 'not_found', 'La corrida no existe.');
      if (!['PASSED', 'FAILED'].includes(runView(parent).state))
        return problem(res, 409, 'CALIBRATION_RUN_NOT_FINISHED', 'La corrida no terminó.');
      handler(req, res, state, parent);
    });
  const differencesOf = (set, parent, state, change) =>
    set.cases.flatMap((item, caseOrder) => {
      const next = change(item);
      return Object.keys(next)
        .filter(key => Math.abs((item.reference_scores[key] ?? 0) - next[key]) > 20)
        .map(dimension => ({
          caseOrder,
          dimension,
          original: item.reference_scores[dimension] ?? 0,
          proposed: next[dimension],
          difference: Math.abs((item.reference_scores[dimension] ?? 0) - next[dimension]),
        }));
    });
  const applyScores = (req, res, state, parent, change, noHuman) => {
    const set = findSet(state, parent.goldenSetId);
    const differences = differencesOf(set, parent, state, change);
    if (differences.length && !req.body?.confirm)
      return problem(res, 409, 'validation_error', 'Hay cambios grandes.', {
        error: 'confirmation_required',
        differences,
      });
    const derived = derivedSet(state, parent, change);
    const run = finishedRun(state, parent, derived, true);
    const body = correctionBody(run, parent, derived, 0, noHuman);
    remember(req, 201, body);
    return send(res, 201, body);
  };
  // The batch the teacher applies at once: every case with every criterion, all or nothing.
  correctionRoute(
    'post',
    /^\/api\/llm\/courses\/([^/]+)\/calibrations\/([^/]+):correct-reference-scores$/,
    (req, res, state, parent) => {
      const cases = req.body?.cases;
      if (!Array.isArray(cases) || cases.length === 0)
        return problem(res, 422, 'validation_error', 'Hace falta al menos un caso.');
      const ids = cases.map(item => item?.case_id);
      if (new Set(ids).size !== ids.length)
        return problem(res, 422, 'validation_error', 'Hay casos repetidos.');
      const set = findSet(state, parent.goldenSetId);
      const keys = set.prepared_dimension_keys ?? DIMENSIONS;
      for (const item of cases) {
        if (!set.cases.some(known => known.id === item?.case_id))
          return problem(res, 404, 'not_found', 'El caso no existe.');
        const scores = item.reference_scores ?? {};
        const complete = keys.every(
          key => Number.isInteger(scores[key]) && scores[key] >= 0 && scores[key] <= 100,
        );
        if (!complete) return problem(res, 422, 'validation_error', 'Notas inválidas.');
      }
      const byId = new Map(cases.map(item => [item.case_id, item.reference_scores]));
      return applyScores(
        req,
        res,
        state,
        parent,
        item =>
          byId.has(item.id)
            ? { ...item.reference_scores, ...byId.get(item.id) }
            : item.reference_scores,
        false,
      );
    },
  );
  correctionRoute(
    'patch',
    /^\/api\/llm\/courses\/([^/]+)\/calibrations\/([^/]+)\/cases\/([^/]+)\/reference-scores$/,
    (req, res, state, parent) => {
      const caseId = req.params[2];
      const set = findSet(state, parent.goldenSetId);
      if (!set.cases.some(item => item.id === caseId))
        return problem(res, 404, 'not_found', 'El caso no existe.');
      const scores = req.body?.reference_scores;
      if (!scores || Object.values(scores).some(value => !Number.isInteger(value)))
        return problem(res, 422, 'validation_error', 'Notas inválidas.');
      return applyScores(
        req,
        res,
        state,
        parent,
        item =>
          item.id === caseId ? { ...item.reference_scores, ...scores } : item.reference_scores,
        false,
      );
    },
  );
  correctionRoute(
    'post',
    /^\/api\/llm\/courses\/([^/]+)\/calibrations\/([^/]+)\/cases\/([^/]+):accept-model-scores$/,
    (req, res, state, parent) => {
      const caseId = req.params[2];
      const set = findSet(state, parent.goldenSetId);
      const target = set.cases.find(item => item.id === caseId);
      if (!target) return problem(res, 404, 'not_found', 'El caso no existe.');
      return applyScores(
        req,
        res,
        state,
        parent,
        item => (item.id === caseId ? modelMedian(parent, set, item) : item.reference_scores),
        true,
      );
    },
  );
  correctionRoute(
    'post',
    /^\/api\/llm\/courses\/([^/]+)\/calibrations\/([^/]+):accept-model-scores$/,
    (req, res, state, parent) => {
      const set = findSet(state, parent.goldenSetId);
      return applyScores(req, res, state, parent, item => modelMedian(parent, set, item), true);
    },
  );
  correctionRoute(
    'post',
    /^\/api\/llm\/courses\/([^/]+)\/calibrations\/([^/]+)\/cases\/([^/]+):retry$/,
    (req, res, state, parent) => {
      const set = findSet(state, parent.goldenSetId);
      if (!set.cases.some(item => item.id === req.params[2]))
        return problem(res, 404, 'not_found', 'El caso no existe.');
      const derived = derivedSet(state, parent, item => item.reference_scores);
      const run = finishedRun(state, parent, derived, false);
      const body = correctionBody(run, parent, derived, 1, false);
      remember(req, 202, body);
      return send(res, 202, body);
    },
  );
  correctionRoute(
    'post',
    /^\/api\/llm\/courses\/([^/]+)\/calibrations\/([^/]+):re-verdict$/,
    (req, res, state, parent) => {
      const derived = derivedSet(state, parent, item => item.reference_scores);
      const run = finishedRun(state, parent, derived, true);
      const body = correctionBody(run, parent, derived, 0, false);
      remember(req, 201, body);
      return send(res, 201, body);
    },
  );
  app.post(
    '/api/llm/courses/:courseId/calibrations/:runId/activate-preview',
    route((req, res, state) => {
      const run = findRun(state, req.params.runId);
      if (!run) return problem(res, 404, 'not_found', 'La corrida no existe.');
      const token = randomUUID();
      const migrable = [
        '30000000-0000-4000-8000-000000000001',
        '30000000-0000-4000-8000-000000000002',
      ];
      const locked = ['30000000-0000-4000-8000-000000000003'];
      state.previews.set(token, {
        runId: run.id,
        migrable,
        expiresAt: Date.now() + PREVIEW_TTL_MS,
      });
      return send(res, 200, {
        preview_token: token,
        migrable_challenge_ids: migrable,
        locked_challenge_ids: locked,
      });
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/calibrations/:runId/activate',
    route((req, res, state) => {
      const run = findRun(state, req.params.runId);
      if (!run) return problem(res, 404, 'not_found', 'La corrida no existe.');
      const { preview_token: token, challenge_ids: challengeIds } = req.body ?? {};
      const preview = state.previews.get(token);
      if (
        !preview ||
        preview.runId !== run.id ||
        preview.expiresAt < Date.now() ||
        !Array.isArray(challengeIds) ||
        challengeIds.some(id => !preview.migrable.includes(id))
      )
        return problem(
          res,
          409,
          'CALIBRATION_PREVIEW_INVALID',
          'Confirmación de migración inválida',
        );
      const group = groupOf(state, run.id);
      if (
        runView(run).state !== 'PASSED' ||
        !group ||
        groupView(group, state).state !== 'STABLE_PASSED'
      )
        return problem(
          res,
          409,
          'CALIBRATION_RUN_NOT_PASSED',
          'Only a passed calibration can be activated',
        );
      state.previews.delete(token);
      state.active = { course_id: state.id, calibration_run_id: run.id, activated_at: now() };
      state.assignments = challengeIds.map(id => ({
        challenge_id: id,
        calibration_run_id: run.id,
      }));
      return send(res, 200, state.active);
    }),
  );
  app.get(
    '/api/llm/courses/:courseId/active-calibration',
    route((req, res, state) => (state.active ? send(res, 200, state.active) : send(res, 404))),
  );
  app.get(
    '/api/llm/courses/:courseId/challenge-calibration-assignments',
    route((req, res, state) => send(res, 200, { items: state.assignments })),
  );
  // Attempts waiting for a calibration: two until the course activates one.
  app.get(
    '/api/llm/courses/:courseId/pending-evaluations',
    route((req, res, state) => {
      if (state.active) return send(res, 200, { items: [] });
      const queuedAt = minutesAgo => new Date(Date.now() - minutesAgo * 60_000).toISOString();
      return send(res, 200, {
        items: [
          {
            id: 'pending-1',
            attempt_id: 'attempt-7f3a91c2',
            state: 'WAITING_CALIBRATION',
            reason: 'NO_ACTIVE_CALIBRATION',
            queued_at: queuedAt(95),
          },
          {
            id: 'pending-2',
            attempt_id: 'attempt-b21d0e44',
            state: 'WAITING_CALIBRATION',
            reason: 'NO_ACTIVE_CALIBRATION',
            queued_at: queuedAt(8),
          },
        ],
      });
    }),
  );

  // ---- Golden Set import in batches (the service's own row rules) ----------------------------

  const importRowValid = row =>
    Array.isArray(row?.transcript) &&
    row.transcript.length > 0 &&
    row.transcript.every(
      message =>
        (message?.role === 'STUDENT' || message?.role === 'TUTOR') &&
        typeof message.content === 'string' &&
        message.content.trim() !== '',
    ) &&
    typeof row.challengeContext?.statement === 'string' &&
    row.challengeContext.statement.trim() !== '' &&
    typeof row.author === 'string' &&
    row.author.trim() !== '' &&
    validScores(row.reference_scores);

  app.post(
    '/api/llm/courses/:courseId/golden-set-imports',
    route((req, res, state) => {
      if (replay(req, res)) return;
      if (!req.get('Idempotency-Key'))
        return problem(res, 400, 'validation_error', 'Falta Idempotency-Key.');
      const { golden_set_version_id: versionId, format, rows } = req.body ?? {};
      if (format !== 'CSV' && format !== 'JSON')
        return problem(res, 400, 'validation_error', 'Formato de importación inválido');
      if (!Array.isArray(rows) || rows.length === 0)
        return problem(res, 400, 'validation_error', 'El lote debe tener filas');
      if (findSet(state, versionId)?.state !== 'DRAFT')
        return problem(res, 409, 'conflict', 'El Golden Set no es un borrador del curso');
      const batch = { id: randomUUID(), versionId, format, rows, state: 'PENDING' };
      state.imports.set(batch.id, batch);
      const body = {
        id: batch.id,
        golden_set_version_id: versionId,
        format,
        state: batch.state,
        rows: rows.length,
      };
      remember(req, 201, body);
      return send(res, 201, body);
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/golden-set-imports/:batchId/validate',
    route((req, res, state) => {
      const batch = state.imports.get(req.params.batchId);
      if (!batch || batch.state === 'COMMITTED')
        return problem(res, 409, 'conflict', 'El lote no puede validarse');
      batch.state = batch.rows.every(importRowValid) ? 'READY' : 'FAILED';
      return send(res, 200, { id: batch.id, state: batch.state, rows: 0 });
    }),
  );
  app.patch(
    '/api/llm/courses/:courseId/golden-set-imports/:batchId/rows/:rowNumber',
    route((req, res, state) => {
      const batch = state.imports.get(req.params.batchId);
      const index = Number(req.params.rowNumber) - 1;
      if (!batch || batch.state === 'COMMITTED' || !batch.rows[index])
        return problem(res, 409, 'conflict', 'La fila no puede modificarse');
      batch.rows[index] = req.body;
      batch.state = 'PENDING';
      return send(res, 204);
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/golden-set-imports/:batchId/commit',
    route((req, res, state) => {
      const batch = state.imports.get(req.params.batchId);
      const version = batch && findSet(state, batch.versionId);
      if (batch?.state !== 'READY' || version?.state !== 'DRAFT')
        return problem(
          res,
          409,
          'conflict',
          'El lote debe estar READY y todas sus filas deben ser válidas',
        );
      if (version.cases.length + batch.rows.length > 5)
        return problem(res, 409, 'conflict', 'Un Golden Set admite como máximo cinco casos');
      for (const row of batch.rows) {
        version.cases.push({
          id: randomUUID(),
          order: version.cases.length,
          transcript: row.transcript,
          reference_scores: row.reference_scores,
          challengeContext: row.challengeContext,
          metadata: {},
          author: row.author,
          review_state: 'DRAFT',
          score_justifications: row.score_justifications ?? {},
        });
      }
      batch.state = 'COMMITTED';
      return send(res, 201);
    }),
  );

  // ---- A challenge's own calibration ------------------------------------------------------
  const overlayView = (state, challengeId) => {
    const overlay = state.challenges.get(challengeId)?.overlay;
    return overlay ? { ...overlay } : null;
  };
  const challenge = (state, id) => {
    if (!state.challenges.has(id)) state.challenges.set(id, { overlay: null, ownRunId: null });
    return state.challenges.get(id);
  };
  const activeRunId = state => state.active?.calibration_run_id ?? null;

  app.get(
    '/api/llm/courses/:courseId/challenge-calibrations/:challengeId/governing',
    route((req, res, state) => {
      const own = challenge(state, req.params.challengeId).ownRunId;
      if (own) return send(res, 200, { source: 'CHALLENGE', calibration_run_id: own });
      const assigned = state.assignments.find(item => item.challenge_id === req.params.challengeId);
      const inherited = assigned?.calibration_run_id ?? activeRunId(state);
      return send(
        res,
        200,
        inherited ? { source: 'COURSE', calibration_run_id: inherited } : { source: 'NONE' },
      );
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/challenge-calibrations',
    route((req, res, state) => {
      const { challenge_id: challengeId, baseline_run_id: baseline } = req.body ?? {};
      if (!challengeId || !baseline)
        return problem(res, 400, 'validation_error', 'Falta el desafío o la base.');
      if (baseline !== activeRunId(state))
        return problem(
          res,
          409,
          'CALIBRATION_PRECONDITION_REQUIRED',
          'La base tiene que ser la calibración activa del curso.',
        );
      const entry = challenge(state, challengeId);
      entry.overlay ??= {
        id: randomUUID(),
        courseId: state.id,
        challengeId,
        baselineId: baseline,
        state: 'REVIEW_REQUIRED',
        revision: 1,
        goldenSetMode: 'INHERITED',
        goldenSetVersionId: null,
        skills: [],
        dimensions: [],
      };
      return send(res, 200, overlayView(state, challengeId));
    }),
  );
  app.get(
    '/api/llm/courses/:courseId/challenge-calibrations/:challengeId/reviews',
    route((req, res, state) => {
      const view = overlayView(state, req.params.challengeId);
      return view
        ? send(res, 200, view)
        : problem(res, 409, 'CALIBRATION_CHALLENGE_NOT_ELIGIBLE', 'El desafío no tiene borrador.');
    }),
  );
  app.put(
    '/api/llm/courses/:courseId/challenge-calibrations/:challengeId/draft',
    route((req, res, state) => {
      const entry = challenge(state, req.params.challengeId);
      if (!entry.overlay)
        return problem(res, 409, 'CALIBRATION_DRAFT_EXPIRED', 'El desafío no tiene borrador.');
      if (req.body?.skills || req.body?.dimensions)
        return problem(
          res,
          422,
          'CALIBRATION_OVERLAY_CHANGE_UNSUPPORTED',
          'Por ahora la calibración propia del desafío solo admite reemplazar el Golden Set',
        );
      const id = req.body?.golden_set_version_id;
      if (id && !published(state.goldenSets, id))
        return problem(
          res,
          422,
          'CALIBRATION_GOLDEN_SET_NOT_AVAILABLE',
          'El Golden Set no está publicado en el curso.',
        );
      Object.assign(entry.overlay, {
        goldenSetVersionId: id ?? entry.overlay.goldenSetVersionId,
        goldenSetMode: id ? 'REPLACED' : entry.overlay.goldenSetMode,
        state: 'REVIEW_REQUIRED',
        revision: entry.overlay.revision + 1,
      });
      return send(res, 200, overlayView(state, req.params.challengeId));
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/challenge-calibrations/:challengeId/rebase',
    route((req, res, state) => {
      const entry = challenge(state, req.params.challengeId);
      const { baseline_run_id: baseline, expected_revision: revision } = req.body ?? {};
      if (!entry.overlay || revision !== entry.overlay.revision || baseline !== activeRunId(state))
        return problem(
          res,
          409,
          'CALIBRATION_REBASE_CONFLICT',
          'No se pudo actualizar el borrador.',
        );
      Object.assign(entry.overlay, { baselineId: baseline, revision: revision + 1 });
      return send(res, 200, overlayView(state, req.params.challengeId));
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/challenge-calibrations/:challengeId/runs',
    route((req, res, state) => {
      if (replay(req, res)) return;
      if (!req.get('Idempotency-Key'))
        return problem(res, 400, 'validation_error', 'Falta Idempotency-Key.');
      const entry = challenge(state, req.params.challengeId);
      if (!entry.overlay)
        return problem(
          res,
          409,
          'CALIBRATION_CHALLENGE_DRAFT_REQUIRED',
          'Creá primero el borrador de calibración del desafío',
        );
      if (!activeRunId(state))
        return problem(
          res,
          409,
          'CALIBRATION_PRECONDITION_REQUIRED',
          'El curso necesita una calibración activa y aprobada antes de calibrar un desafío',
        );
      if (entry.overlay.baselineId !== activeRunId(state))
        return problem(
          res,
          409,
          'CALIBRATION_REBASE_REQUIRED',
          'El borrador parte de una calibración anterior del curso: actualizalo (rebase) antes de correrlo',
        );
      if (scenario === 'no-model')
        return problem(
          res,
          409,
          'CALIBRATION_MODEL_NOT_SELECTED',
          'El administrador debe seleccionar un modelo candidato para calibrar',
        );
      const base = findRun(state, activeRunId(state));
      const run = newRun(state, {
        rubricId: base.rubricId,
        goldenSetId: entry.overlay.goldenSetVersionId ?? base.goldenSetId,
        seed: 0,
        outOfTolerance: scenario === 'fail',
        challengeId: req.params.challengeId,
      });
      entry.overlay.state = 'RUNNING';
      const body = runView(run);
      remember(req, 202, body);
      return send(res, 202, body);
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/challenge-calibrations/:challengeId/activation',
    route((req, res, state) => {
      const entry = challenge(state, req.params.challengeId);
      const run = findRun(state, req.body?.run_id);
      if (!run || run.challengeId !== req.params.challengeId)
        return problem(res, 404, 'not_found', 'La corrida no es de este desafío.');
      const view = runView(run);
      if (view.state !== 'PASSED')
        return problem(
          res,
          409,
          'CALIBRATION_RUN_NOT_PASSED',
          `Solo se activa una calibración aprobada (estado: ${view.state})`,
        );
      entry.ownRunId = run.id;
      if (entry.overlay) entry.overlay.state = 'PASSED';
      return send(res, 200, { source: 'CHALLENGE', calibration_run_id: run.id });
    }),
  );
  app.delete(
    '/api/llm/courses/:courseId/challenge-calibrations/:challengeId/activation',
    route((req, res, state) => {
      if (!activeRunId(state))
        return problem(
          res,
          409,
          'CALIBRATION_PRECONDITION_REQUIRED',
          'El curso no tiene una calibración activa para heredar',
        );
      const entry = challenge(state, req.params.challengeId);
      entry.ownRunId = null;
      entry.overlay = null;
      return send(res, 200, { source: 'COURSE', calibration_run_id: activeRunId(state) });
    }),
  );

  // ---- Administrative governance (ADMIN only) -----------------------------------------------

  const policies = new Map();
  // The calibration audit trail, with the codes llm-service records (resource_type CALIBRATION).
  const auditLog = [];
  const recordAudit = event =>
    auditLog.push({
      event_id: randomUUID(),
      calibration_run_id: null,
      reason_code: null,
      request_id: randomUUID(),
      occurred_at: now(),
      ...event,
    });
  const adminRoute = handler => (req, res) => {
    const user = requireSession(req, res);
    if (!user) return;
    if (user.role !== 'ADMIN') return problem(res, 403, 'ADMIN_FORBIDDEN', 'Requiere rol ADMIN');
    handler(req, res, user);
  };
  const reasonOk = req =>
    typeof req.query.reason === 'string' &&
    req.query.reason.trim() !== '' &&
    req.query.reason.trim().length <= 500;
  const paging = req => ({
    page: Number(req.query.page ?? 0),
    size: Number(req.query.size ?? 20),
  });
  const pageOf = (items, { page, size }) => ({
    items: items.slice(page * size, page * size + size),
    page,
    size,
    total_elements: items.length,
  });

  app.get(
    '/api/llm/admin/audit-events',
    adminRoute((req, res) => {
      if (!reasonOk(req)) return problem(res, 400, 'ADMIN_REASON_REQUIRED', 'Falta el motivo');
      const action = typeof req.query.action === 'string' ? req.query.action.trim() : '';
      const filtered = action ? auditLog.filter(item => item.action === action) : auditLog;
      return send(res, 200, pageOf([...filtered].reverse(), paging(req)));
    }),
  );
  app.get(
    '/api/llm/admin/calibration-verification-policy',
    adminRoute((req, res) => {
      const policy = policies.get(req.query.course_id);
      return policy
        ? send(res, 200, policy)
        : problem(res, 404, 'VERIFICATION_NOT_FOUND', 'El curso no tiene política');
    }),
  );
  app.put(
    '/api/llm/admin/calibration-verification-policy',
    adminRoute((req, res, user) => {
      if (replay(req, res)) return;
      const {
        course_cohort_id: courseId,
        enabled,
        interval_seconds: interval,
        reason,
      } = req.body ?? {};
      if (!Number.isInteger(interval) || interval < 60 || interval > 31_536_000)
        return problem(res, 400, 'validation_error', 'Intervalo inválido');
      if (typeof reason === 'string' && reason.trim().length > 500)
        return problem(res, 400, 'validation_error', 'Motivo demasiado largo');
      if (!enabled && !(typeof reason === 'string' && reason.trim()))
        return problem(res, 400, 'VERIFICATION_DISABLE_REASON_REQUIRED', 'Falta el motivo');
      const policy = {
        policy_id: policies.get(courseId)?.policy_id ?? randomUUID(),
        course_cohort_id: courseId,
        enabled: !!enabled,
        interval_seconds: interval,
        next_due_at: enabled ? new Date(Date.now() + interval * 1000).toISOString() : null,
        last_run_at: null,
        updated_by_user_id: user.id ?? null,
        updated_at: now(),
      };
      policies.set(courseId, policy);
      remember(req, 200, policy);
      return send(res, 200, policy);
    }),
  );

  // ---- Calibration drafts, limits, verification and reactivation ---------------------------
  // Like llm-service: draft writes need Idempotency-Key and X-Request-Id; `baseline` is text that
  // holds a JSON object; a stale revision answers 409; a draft starts one run and is consumed. A
  // manual verification needs an active calibration and only one can be open per course; it moves
  // QUEUED -> RUNNING -> PASSED with the clock. Reactivation takes a PASSED run that is not active.
  const LIMITS = {
    policy_id: '20000000-0000-4000-8000-0000000000aa',
    effective_from: '2026-01-01T00:00:00Z',
    effective_to: null,
    max_skill_count: 5,
    max_skill_bytes: 64 * 1024,
    max_context_tokens: 32_000,
    max_requests_per_window: 10,
    window_seconds: 3600,
  };
  let limits = { ...LIMITS };
  const draftsOf = state => (state.drafts ??= new Map());
  const verificationsOf = state => (state.verifications ??= new Map());
  const mutationHeaders = req =>
    req.get('Idempotency-Key') && req.get('X-Request-Id')
      ? null
      : 'Faltan Idempotency-Key o X-Request-Id.';
  const baselineOk = baseline => {
    try {
      const value = JSON.parse(baseline);
      return (
        typeof baseline === 'string' && value && typeof value === 'object' && !Array.isArray(value)
      );
    } catch {
      return false;
    }
  };
  const draftView = draft => ({
    draft_id: draft.id,
    course_id: draft.courseId,
    challenge_id: null,
    target_type: 'COURSE',
    revision: draft.revision,
    state: draft.state,
    baseline: draft.baseline,
    created_at: draft.createdAt,
    updated_at: draft.updatedAt,
  });
  const verificationView = verification => {
    const elapsed = Date.now() - verification.startedAt;
    const state = elapsed < QUEUED_MS ? 'QUEUED' : elapsed < RUN_MS ? 'RUNNING' : 'PASSED';
    return {
      verification_id: verification.id,
      course_cohort_id: verification.courseId,
      activation_id: verification.activationId,
      origin: 'MANUAL',
      reason: verification.reason,
      state,
      requested_at: verification.requestedAt,
      started_at: state === 'QUEUED' ? null : verification.requestedAt,
      finished_at: state === 'PASSED' ? now() : null,
      last_error_code: null,
      calibration_validity: state === 'PASSED' ? 'VALID' : 'VERIFICATION_PENDING',
      evaluator_availability: 'AVAILABLE',
      safe_reason_code: null,
    };
  };
  const reasonError = reason =>
    typeof reason === 'string' && reason.trim() && reason.trim().length <= 500
      ? null
      : 'El motivo es obligatorio y no puede exceder 500 caracteres';

  app.post(
    '/api/llm/courses/:courseId/calibration-drafts',
    route((req, res, state) => {
      if (replay(req, res)) return;
      const missing = mutationHeaders(req);
      if (missing) return problem(res, 400, 'validation_error', missing);
      if (!baselineOk(req.body?.baseline))
        return problem(
          res,
          400,
          'validation_error',
          'Calibration draft baseline must be a JSON object',
        );
      const draft = {
        id: randomUUID(),
        courseId: state.id,
        revision: 0,
        state: 'DRAFT',
        baseline: req.body.baseline,
        selection: req.body.selection ?? {},
        skills: [],
        createdAt: now(),
        updatedAt: now(),
      };
      draftsOf(state).set(draft.id, draft);
      recordAudit({ course_id: state.id, actor_role: 'TEACHER', action: 'DRAFT_CREATED' });
      remember(req, 201, draftView(draft));
      return send(res, 201, draftView(draft));
    }),
  );
  /**
   * Makes the draft of the copilot handoff on first read: a rubric and three cases whose scores
   * come from the target (TARGET), one of them rehearsed far from it, to show the doubt.
   */
  const ensureCopilotDraft = (state, draftId) => {
    if (draftId !== COPILOT_HANDOFF_DRAFT_ID || draftsOf(state).has(draftId)) return;
    const rubric = {
      id: randomUUID(),
      family_id: randomUUID(),
      version: 1,
      name: 'Rúbrica armada con el asistente',
      state: 'DRAFT',
      revision: 1,
      template_origin_version_id: TEMPLATE.id,
      dimensions: structuredClone(TEMPLATE.dimensions),
    };
    const set = {
      id: randomUUID(),
      family_id: randomUUID(),
      name: 'Casos armados con el asistente',
      version: 1,
      state: 'DRAFT',
      prepared_for_rubric_version_id: rubric.id,
      prepared_dimension_keys: rubric.dimensions.map(item => item.key),
      created_at: now(),
      cases: [
        [80, 75, 70, 85, 72],
        [55, 60, 50, 65, 58],
        [90, 88, 85, 92, 80],
      ].map((scores, index) => ({
        ...baseCase(
          index,
          ['sumar una lista', 'invertir una cadena', 'buscar el máximo'][index],
          scores,
        ),
        author: 'AI',
        review_state: 'DRAFT',
        score_sources: Object.fromEntries(DIMENSIONS.map(key => [key, 'TARGET'])),
        rehearsal_scores: Object.fromEntries(
          DIMENSIONS.map((key, i) => [key, scores[i] - (index === 1 ? 30 : 3)]),
        ),
      })),
    };
    state.rubrics.push(rubric);
    state.goldenSets.push(set);
    draftsOf(state).set(draftId, {
      id: draftId,
      courseId: state.id,
      revision: 0,
      state: 'DRAFT',
      baseline: '{}',
      selection: { rubric_version_id: rubric.id, golden_set_version_id: set.id },
      skills: [],
      createdAt: now(),
      updatedAt: now(),
    });
  };
  // Every handoff of the copilot makes a new draft (same id): the previous one, consumed or not,
  // is forgotten so the next read builds it again.
  app.locals.resetCopilotDraft = courseId =>
    draftsOf(course(courseId)).delete(COPILOT_HANDOFF_DRAFT_ID);
  app.get(
    '/api/llm/courses/:courseId/calibration-drafts/:draftId',
    route((req, res, state) => {
      ensureCopilotDraft(state, req.params.draftId);
      const draft = draftsOf(state).get(req.params.draftId);
      return draft
        ? send(res, 200, draftView(draft))
        : problem(res, 404, 'not_found', 'El borrador no existe.');
    }),
  );
  app.get(
    '/api/llm/courses/:courseId/calibration-drafts/:draftId/resources',
    route((req, res, state) => {
      ensureCopilotDraft(state, req.params.draftId);
      const draft = draftsOf(state).get(req.params.draftId);
      return draft
        ? send(res, 200, { ...draft.selection, skill_version_ids: draft.skills })
        : problem(res, 404, 'not_found', 'El borrador no existe.');
    }),
  );
  app.patch(
    '/api/llm/courses/:courseId/calibration-drafts/:draftId/resources',
    route((req, res, state) => {
      if (replay(req, res)) return;
      const missing = mutationHeaders(req);
      if (missing) return problem(res, 400, 'validation_error', missing);
      const draft = draftsOf(state).get(req.params.draftId);
      if (!draft) return problem(res, 404, 'not_found', 'El borrador no existe.');
      if (draft.state !== 'DRAFT' || req.body?.revision !== draft.revision)
        return problem(res, 409, 'conflict', 'El borrador cambió; recargalo.');
      Object.assign(draft, {
        selection: req.body.selection ?? {},
        revision: draft.revision + 1,
        updatedAt: now(),
      });
      recordAudit({ course_id: state.id, actor_role: 'TEACHER', action: 'DRAFT_UPDATED' });
      remember(req, 200, draftView(draft));
      return send(res, 200, draftView(draft));
    }),
  );
  // The mock does not parse multipart: it trusts the revision and only counts the skills.
  app.post(
    '/api/llm/courses/:courseId/calibration-drafts/:draftId/skills',
    route((req, res, state) => {
      if (replay(req, res)) return;
      const missing = mutationHeaders(req);
      if (missing) return problem(res, 400, 'validation_error', missing);
      const draft = draftsOf(state).get(req.params.draftId);
      if (!draft) return problem(res, 404, 'not_found', 'El borrador no existe.');
      if (draft.skills.length >= limits.max_skill_count)
        return problem(res, 413, 'SKILL_LIMIT_EXCEEDED', 'Se alcanzó el máximo de skills.');
      const skill = randomUUID();
      draft.skills.push(skill);
      draft.revision += 1;
      const body = { skill_version_id: skill, revision: draft.revision };
      recordAudit({ course_id: state.id, actor_role: 'TEACHER', action: 'DRAFT_SKILL_UPLOADED' });
      remember(req, 201, body);
      return send(res, 201, body);
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/calibration-drafts/:draftId/runs',
    route((req, res, state) => {
      if (replay(req, res)) return;
      const missing = mutationHeaders(req);
      if (missing) return problem(res, 400, 'validation_error', missing);
      const draft = draftsOf(state).get(req.params.draftId);
      if (!draft) return problem(res, 404, 'not_found', 'El borrador no existe.');
      if (draft.state !== 'DRAFT')
        return problem(res, 409, 'conflict', 'El borrador ya inició una corrida.');
      const { rubric_version_id: rubricId, golden_set_version_id: goldenSetId } = draft.selection;
      // Like llm-service, the run of the copilot's handoff publishes what the draft holds.
      if (draft.id === COPILOT_HANDOFF_DRAFT_ID) {
        for (const item of [
          state.rubrics.find(item => item.id === rubricId),
          findSet(state, goldenSetId),
        ])
          if (item?.state === 'DRAFT') item.state = 'PUBLISHED';
      }
      if (!published(state.rubrics, rubricId) || !published(state.goldenSets, goldenSetId))
        return problem(
          res,
          409,
          'CALIBRATION_VERSIONS_NOT_PUBLISHED',
          'Las versiones publicadas no pertenecen al curso',
        );
      if (scenario === 'no-model')
        return problem(
          res,
          409,
          'CALIBRATION_MODEL_NOT_SELECTED',
          'El administrador debe seleccionar un modelo candidato para calibrar',
        );
      draft.state = 'CONSUMED';
      const run = newRun(state, {
        rubricId,
        goldenSetId,
        seed: 0,
        outOfTolerance: scenario === 'fail',
      });
      const view = runView(run);
      recordAudit({
        course_id: state.id,
        calibration_run_id: run.id,
        actor_role: 'TEACHER',
        action: 'DRAFT_CONSUMED',
        reason_code: 'RUN_QUEUED',
      });
      remember(req, 202, view);
      return send(res, 202, view);
    }),
  );
  app.get(
    '/api/llm/courses/:courseId/calibration-limits',
    route((req, res) => send(res, 200, limits)),
  );
  app.post(
    '/api/llm/courses/:courseId/calibration-verifications',
    route((req, res, state) => {
      if (replay(req, res)) return;
      if (!req.get('Idempotency-Key'))
        return problem(res, 400, 'validation_error', 'Falta Idempotency-Key.');
      const invalid = reasonError(req.body?.reason);
      if (invalid) return problem(res, 400, 'MANUAL_VERIFICATION_REASON_REQUIRED', invalid);
      if (!state.active)
        return problem(res, 409, 'CALIBRATION_ACTIVATION_NOT_ACTIVE', 'No hay calibración activa.');
      const open = [...verificationsOf(state).values()].some(
        item => verificationView(item).state !== 'PASSED',
      );
      if (open)
        return problem(res, 409, 'VERIFICATION_ALREADY_OPEN', 'Ya hay una verificación abierta.');
      const verification = {
        id: randomUUID(),
        courseId: state.id,
        activationId: state.active.calibration_run_id,
        reason: req.body.reason.trim(),
        requestedAt: now(),
        startedAt: Date.now(),
      };
      verificationsOf(state).set(verification.id, verification);
      const view = verificationView(verification);
      remember(req, 202, view);
      return send(res, 202, view);
    }),
  );
  app.get(
    '/api/llm/courses/:courseId/calibration-verifications/:verificationId',
    route((req, res, state) => {
      const verification = verificationsOf(state).get(req.params.verificationId);
      return verification
        ? send(res, 200, verificationView(verification))
        : problem(res, 404, 'VERIFICATION_NOT_FOUND', 'La verificación no existe.');
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/calibrations/:runId/reactivate',
    route((req, res, state) => {
      if (replay(req, res)) return;
      if (!req.get('Idempotency-Key'))
        return problem(res, 400, 'validation_error', 'Falta Idempotency-Key.');
      const invalid = reasonError(req.body?.reason);
      if (invalid) return problem(res, 400, 'MANUAL_VERIFICATION_REASON_REQUIRED', invalid);
      const run = findRun(state, req.params.runId);
      if (!run || runView(run).state !== 'PASSED')
        return problem(
          res,
          409,
          'HISTORICAL_CALIBRATION_NOT_REACTIVATABLE',
          'La calibración no se puede reactivar.',
        );
      state.active = { course_id: state.id, calibration_run_id: run.id, activated_at: now() };
      remember(req, 200, state.active);
      return send(res, 200, state.active);
    }),
  );
  app.put(
    '/api/llm/admin/calibration-limits',
    adminRoute((req, res) => {
      if (!reasonOk(req)) return problem(res, 400, 'ADMIN_REASON_REQUIRED', 'Falta el motivo');
      const next = req.body?.limits ?? {};
      const fields = [
        'max_skill_count',
        'max_skill_bytes',
        'max_context_tokens',
        'max_requests_per_window',
        'window_seconds',
      ];
      if (
        fields.some(key => !Number.isInteger(next[key]) || next[key] < 0) ||
        next.window_seconds < 1
      )
        return problem(res, 400, 'validation_error', 'Límites inválidos.');
      limits = {
        policy_id: randomUUID(),
        effective_from: req.body.effective_from ?? now(),
        effective_to: null,
        ...Object.fromEntries(fields.map(key => [key, next[key]])),
      };
      recordAudit({
        course_id: null,
        actor_role: 'ADMIN',
        action: 'LIMIT_POLICY_VERSION_CREATED',
        reason_code: req.query.reason.trim(),
      });
      return send(res, 200, limits);
    }),
  );

  /** The confirmation of rubric authoring starts a group of 3 runs, like POST /calibrations. */
  function startCalibration(state, rubricId, goldenSetId, deploymentId = null) {
    const group = { id: randomUUID(), createdAt: now(), runIds: [] };
    for (let seed = 0; seed < 3; seed++) {
      const run = newRun(state, {
        rubricId,
        goldenSetId,
        seed,
        outOfTolerance: scenario === 'fail' && seed === 2,
        deploymentId,
      });
      group.runIds.push(run.id);
    }
    state.groups.unshift(group);
    return runView(findRun(state, group.runIds[0]));
  }

  registerRubricAuthoringMock(app, {
    route,
    send,
    problem,
    replay,
    remember,
    scenario,
    startCalibration,
  });

  registerLlmCalibrationCatalogMock(app, {
    route,
    send,
    problem,
    replay,
    remember,
    scenario,
    findRun,
    course,
  });

  // The calibration copilot answers its own routes (snake_case, own sessions per teacher).
  const copilot = registerCalibrationCopilotMock(app, { requireSession });

  // The panel's "Desafíos del curso" (and the Roadmap list that names them).
  registerCalibrationChallengesMock(app, {
    requireSession,
    problem,
    hasActiveSession: copilot.hasActiveSession,
  });
}
