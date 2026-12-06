/**
 * Mock of the hybrid grading plan (`/challenges/:id/grading-plan`), for local development ONLY.
 * Registered by `registerPracticalRubricMock`; keeps its state in memory (resets on restart).
 *
 * - GET|PUT /api/practical-challenge/challenges/:id/grading-plan
 * - POST    .../grading-plan/simulations
 * - POST    .../grading-plan/prompt-previews
 * - GET     .../grading-plan/versions/:version/prompts
 * - PUT     .../grading-plan/versions/:version/prompts/approval (every pending prompt at once)
 * - PUT     .../grading-plan/versions/:version/items/:item/prompt/approval
 * - GET|POST /api/practical-challenge/grading-plan-templates, PUT|DELETE .../:templateId
 * - GET     /api/practical-challenge/technology-catalog (Java only; the create-challenge preview,
 *           registered earlier with CREATE_CHALLENGE_PREVIEW=1, answers first with its own catalog)
 *
 * It mirrors the contract of the backend: a PUT with a stale `expected_candidate_version_id` is a
 * 409 `CONFLICT`; a weight, minimum or threshold out of range is a 400 `VALIDATION_ERROR` with the
 * path of each field; weights that do not total 100 (or any other semantic problem) are a generic
 * 400 `PRACTICAL_EVALUATION_RUBRIC_INVALID`. A version activates in the same save unless an AI item
 * has an unapproved prompt; approving the last one activates it.
 */
import { createHash, randomUUID } from 'node:crypto';

const DIMENSION_LABELS = {
  CORRECTNESS: 'Corrección',
  COMPLEXITY: 'Complejidad',
  STYLE: 'Estilo',
};

const inRange = (value, min, max) => typeof value === 'number' && value >= min && value <= max;
const twoDecimals = value => Math.round(value * 100) / 100 === value;
const rangeError = field => ({
  field,
  code: 'VALIDATION_OUT_OF_RANGE',
  params: { min: 0, max: 100 },
});

/**
 * Active plan version of the demo rows of the authoring mock (`demo-pool` and its first variant), seeded on first
 * read so the grade recalculation screen has an active version to use. Read by
 * `practical-grading-recalculation-api.mjs`, which answers for the same ids.
 */
export const DEMO_ACTIVE_PLAN_VERSIONS = Object.freeze({
  'demo-pool': '6f1c2a10-0000-4000-8000-00000000b002',
  'demo-pool-variant-1': '6f1c2a10-0000-4000-8000-00000000a002',
});

const demoPlanDocument = () => ({
  schema_version: 1,
  language: 'JAVA',
  passing_threshold: 60,
  instruction_sections: [],
  items: [
    {
      item_id: 'correctness',
      source: 'DETERMINISTIC',
      ref_type: 'DIMENSION',
      ref_id: 'CORRECTNESS',
      weight: 70,
      priority: 2,
      minimum: null,
      configuration: { label: 'Corrección', description: '', params: {} },
    },
    {
      item_id: 'style',
      source: 'DETERMINISTIC',
      ref_type: 'DIMENSION',
      ref_id: 'STYLE',
      weight: 30,
      priority: 1,
      minimum: null,
      configuration: { label: 'Estilo', description: '', params: {} },
    },
  ],
});

export function registerGradingPlanMock(
  app,
  { BASE, requireSession, problem, criteria, styleChecks },
) {
  /** challengeId -> { versions, candidateId, activeId, prompts: Map<versionId:itemId, prompt> } */
  const plans = new Map();
  const planOf = id => {
    if (!plans.has(id)) {
      const plan = { versions: new Map(), candidateId: null, activeId: null, prompts: new Map() };
      if (Object.hasOwn(DEMO_ACTIVE_PLAN_VERSIONS, id)) {
        const planVersionId = DEMO_ACTIVE_PLAN_VERSIONS[id];
        plan.versions.set(planVersionId, {
          plan_version_id: planVersionId,
          version: 2,
          created_at: '2026-10-29T12:00:00.000Z',
          document: demoPlanDocument(),
        });
        plan.candidateId = planVersionId;
        plan.activeId = planVersionId;
      }
      plans.set(id, plan);
    }
    return plans.get(id);
  };
  const aiItems = version =>
    version.document.items.filter(item => item.source === 'NON_DETERMINISTIC');
  const pendingOf = (plan, version) =>
    aiItems(version)
      .map(item => item.item_id)
      .filter(
        itemId =>
          plan.prompts.get(`${version.plan_version_id}:${itemId}`)?.approval_status !== 'APPROVED',
      );
  const stateOf = plan => {
    const candidate = plan.versions.get(plan.candidateId) ?? null;
    return {
      candidate,
      active: plan.versions.get(plan.activeId) ?? null,
      pending_prompt_item_ids:
        candidate && plan.activeId !== plan.candidateId ? pendingOf(plan, candidate) : [],
    };
  };
  const send = (res, body) => res.set('Cache-Control', 'no-store').json(body);

  /** Fills what the server owns for system items: label, description and default parameters. */
  /** What the server stores for a catalog criterion: the defaults plus what the teacher set. */
  const catalogParams = (criterion, given) => ({
    ...Object.fromEntries(
      criterion.params
        .filter(param => param.default !== undefined)
        .map(param => [param.id, param.default]),
    ),
    ...given,
  });

  /** Fills what the server owns for system items: label, description and default parameters. */
  const filled = item => {
    if (item.source !== 'DETERMINISTIC') return item;
    const catalog = item.ref_type === 'CATALOG_CRITERION' ? criteria.get(item.ref_id) : undefined;
    const isStyle = item.ref_type === 'DIMENSION' && item.ref_id === 'STYLE';
    const given = item.configuration?.params ?? {};
    let params = given;
    if (isStyle) params = { style_checks: given.style_checks ?? styleChecks.slice(0, 3) };
    if (catalog) params = catalogParams(catalog, given);
    return {
      ...item,
      configuration: {
        label: catalog?.name ?? DIMENSION_LABELS[item.ref_id] ?? item.ref_id,
        description: catalog?.description ?? '',
        params,
      },
    };
  };

  /** Annotation errors: one per field, like the bean validation of the backend. */
  const fieldErrors = document => {
    const errors = [];
    (document.items ?? []).forEach((item, index) => {
      const path = `document.items[${index}]`;
      if (!inRange(item.weight, 0, 100) || item.weight <= 0) {
        errors.push(rangeError(`${path}.weight`));
      } else if (!twoDecimals(item.weight)) {
        errors.push({ field: `${path}.weight`, code: 'VALIDATION_INVALID_VALUE', params: {} });
      }
      if (item.minimum !== null && item.minimum !== undefined && !inRange(item.minimum, 0, 100)) {
        errors.push(rangeError(`${path}.minimum`));
      }
      if (item.source === 'NON_DETERMINISTIC') {
        for (const key of ['label', 'description']) {
          if (!String(item.configuration?.[key] ?? '').trim()) {
            errors.push({
              field: `${path}.configuration.${key}`,
              code: 'VALIDATION_REQUIRED',
              params: {},
            });
          }
        }
      }
    });
    if (!inRange(document.passing_threshold, 0, 100)) {
      errors.push(rangeError('document.passingThreshold'));
    }
    return errors;
  };

  /** The params a system item may carry: Style only style_checks, a catalog criterion its own. */
  const paramsInvalid = (item, language) => {
    const params = item.configuration?.params ?? {};
    const keys = Object.keys(params);
    if (item.ref_type === 'DIMENSION') {
      if (!DIMENSION_LABELS[item.ref_id]) return true;
      if (item.ref_id !== 'STYLE') return keys.length > 0;
      if (keys.some(key => key !== 'style_checks')) return true;
      const checks = params.style_checks;
      return (
        checks !== undefined &&
        (!Array.isArray(checks) ||
          checks.length === 0 ||
          checks.some(check => !styleChecks.includes(check)))
      );
    }
    const criterion = criteria.get(item.ref_id);
    if (!criterion) return true;
    const support = criterion.support?.find(entry => entry.language === language);
    if (support?.applicability === 'NOT_APPLICABLE') return true;
    if (keys.some(key => !criterion.params.some(param => param.id === key))) return true;
    return criterion.params.some(param => {
      const value = params[param.id];
      return typeof value === 'number' && (value < param.min || value > param.max);
    });
  };

  const semanticallyInvalid = document => {
    const items = document.items ?? [];
    const total = Math.round(items.reduce((sum, item) => sum + Number(item.weight), 0) * 100) / 100;
    const ids = items.map(item => item.item_id);
    const refs = items.map(item => `${item.source}:${item.ref_type}:${item.ref_id}`);
    return (
      items.length === 0 ||
      total !== 100 ||
      new Set(ids).size !== ids.length ||
      new Set(refs).size !== refs.length ||
      items.some(item => item.source === 'DETERMINISTIC' && paramsInvalid(item, document.language))
    );
  };

  const promptOf = (plan, version, item) => {
    const key = `${version.plan_version_id}:${item.item_id}`;
    if (!plan.prompts.has(key)) {
      const preview = {
        system_instructions: `Grade the code of the student against the criterion "${item.configuration.label}". Use only evidence found in the code.`,
        input_json: {
          criterion: {
            id: item.item_id,
            label: item.configuration.label,
            description: item.configuration.description,
          },
          submission_files: ['<student files>'],
        },
        output_schema_json: {
          type: 'object',
          required: ['score', 'evidence'],
          properties: { score: { type: 'number' }, evidence: { type: 'string' } },
        },
      };
      plan.prompts.set(key, {
        rubric_version_id: randomUUID(),
        prompt_template_version: 'practical-grading-v2',
        preview_sha256: createHash('sha256').update(JSON.stringify(preview)).digest('hex'),
        ...preview,
        approval_status: 'PENDING',
        approved_by: null,
        approved_at: null,
      });
    }
    return plan.prompts.get(key);
  };

  app.get(`${BASE}/challenges/:id/grading-plan`, (req, res) => {
    if (requireSession(req, res)) send(res, stateOf(planOf(req.params.id)));
  });

  app.put(`${BASE}/challenges/:id/grading-plan`, (req, res) => {
    if (!requireSession(req, res)) return;
    const plan = planOf(req.params.id);
    if ((req.body?.expected_candidate_version_id ?? null) !== plan.candidateId) {
      problem(res, 409, 'conflict', 'The candidate changed.', undefined, 'CONFLICT');
      return;
    }
    const document = req.body?.document ?? {};
    const errors = fieldErrors(document);
    if (errors.length > 0) {
      problem(res, 400, 'validation-error', 'Validation failed.', errors, 'VALIDATION_ERROR');
      return;
    }
    if (semanticallyInvalid(document)) {
      problem(
        res,
        400,
        'practical-evaluation-rubric-invalid',
        'The grading plan has invalid weights, references, parameters or language support',
        undefined,
        'PRACTICAL_EVALUATION_RUBRIC_INVALID',
      );
      return;
    }
    const normalized = { ...document, items: document.items.map(filled) };
    // Like the backend's hash check: the same content reuses the candidate instead of a new version.
    const current = plan.versions.get(plan.candidateId);
    if (current && JSON.stringify(current.document) === JSON.stringify(normalized)) {
      send(res, stateOf(plan));
      return;
    }
    const version = {
      plan_version_id: randomUUID(),
      version: plan.versions.size + 1,
      created_at: new Date().toISOString(),
      document: normalized,
    };
    plan.versions.set(version.plan_version_id, version);
    plan.candidateId = version.plan_version_id;
    if (req.body?.approve_prompts === true) approveAll(plan, version);
    if (aiItems(version).length === 0) plan.activeId = version.plan_version_id;
    send(res, stateOf(plan));
  });

  /** Approves every pending prompt of a version; the candidate activates when none is left. */
  const approveAll = (plan, version) => {
    for (const item of aiItems(version)) {
      const prompt = promptOf(plan, version, item);
      if (prompt.approval_status !== 'APPROVED') {
        Object.assign(prompt, {
          approval_status: 'APPROVED',
          approved_by: 'usuario3@example.com',
          approved_at: new Date().toISOString(),
        });
      }
    }
    if (version.plan_version_id === plan.candidateId) plan.activeId = version.plan_version_id;
  };

  app.post(`${BASE}/challenges/:id/grading-plan/prompt-previews`, (req, res) => {
    if (!requireSession(req, res)) return;
    const document = req.body?.document ?? {};
    const draft = {
      plan_version_id: 'draft',
      document: { ...document, items: document.items ?? [] },
    };
    const rules = document.prompt_instructions ?? null;
    send(
      res,
      aiItems(draft).map(item => ({
        plan_version_id: 'draft',
        item_id: item.item_id,
        prompt: {
          ...promptOf({ prompts: new Map() }, draft, item),
          ...(rules ? { editable_instructions: rules } : {}),
        },
      })),
    );
  });

  app.put(`${BASE}/challenges/:id/grading-plan/versions/:version/prompts/approval`, (req, res) => {
    if (!requireSession(req, res)) return;
    const plan = planOf(req.params.id);
    const version = plan.versions.get(req.params.version);
    if (!version) {
      problem(res, 404, 'not-found', 'Unknown version.', undefined, 'NOT_FOUND');
      return;
    }
    approveAll(plan, version);
    send(res, stateOf(plan));
  });

  app.post(`${BASE}/challenges/:id/grading-plan/simulations`, (req, res) => {
    if (!requireSession(req, res)) return;
    const document = req.body?.document ?? {};
    const cases = req.body?.cases;
    const errors = fieldErrors(document);
    if (errors.length > 0) {
      problem(res, 400, 'validation-error', 'Validation failed.', errors, 'VALIDATION_ERROR');
      return;
    }
    if (semanticallyInvalid(document)) {
      problem(
        res,
        400,
        'practical-evaluation-rubric-invalid',
        'The grading plan is invalid.',
        undefined,
        'PRACTICAL_EVALUATION_RUBRIC_INVALID',
      );
      return;
    }
    const caseErrors = simulationCaseErrors(document, cases);
    if (caseErrors.length > 0) {
      problem(res, 400, 'validation-error', 'Validation failed.', caseErrors, 'VALIDATION_ERROR');
      return;
    }
    const normalized = { ...document, items: document.items.map(filled) };
    send(res, {
      passing_threshold: normalized.passing_threshold,
      cases: cases.map(testCase => simulateCase(normalized, testCase)),
    });
  });

  app.get(`${BASE}/challenges/:id/grading-plan/versions/:version/prompts`, (req, res) => {
    if (!requireSession(req, res)) return;
    const plan = planOf(req.params.id);
    const version = plan.versions.get(req.params.version);
    if (!version) {
      problem(res, 404, 'not-found', 'Unknown version.', undefined, 'NOT_FOUND');
      return;
    }
    send(
      res,
      aiItems(version).map(item => ({
        plan_version_id: version.plan_version_id,
        item_id: item.item_id,
        prompt: promptOf(plan, version, item),
      })),
    );
  });

  app.put(
    `${BASE}/challenges/:id/grading-plan/versions/:version/items/:item/prompt/approval`,
    (req, res) => {
      if (!requireSession(req, res)) return;
      const plan = planOf(req.params.id);
      const version = plan.versions.get(req.params.version);
      const item = version && aiItems(version).find(entry => entry.item_id === req.params.item);
      if (!item) {
        problem(res, 404, 'not-found', 'Unknown item.', undefined, 'NOT_FOUND');
        return;
      }
      const prompt = promptOf(plan, version, item);
      if (
        req.body?.rubric_version_id !== prompt.rubric_version_id ||
        req.body?.preview_sha256 !== prompt.preview_sha256
      ) {
        problem(
          res,
          400,
          'validation-error',
          'The prompt changed.',
          [{ field: 'preview_sha256', code: 'VALIDATION_INVALID_VALUE', params: {} }],
          'VALIDATION_ERROR',
        );
        return;
      }
      if (prompt.approval_status !== 'APPROVED') {
        Object.assign(prompt, {
          approval_status: 'APPROVED',
          approved_by: 'usuario3@example.com',
          approved_at: new Date().toISOString(),
        });
      }
      if (version.plan_version_id === plan.candidateId && pendingOf(plan, version).length === 0) {
        plan.activeId = version.plan_version_id;
      }
      send(res, { plan_version_id: version.plan_version_id, item_id: item.item_id, prompt });
    },
  );

  registerGradingPlanTemplatesMock(app, { BASE, requireSession, problem });

  // Without the language catalog the rubric tab cannot tell what Java weighs and stays locked:
  // a minimal Java entry lets the tab be reviewed with `npm run mock:auth` alone.
  app.get(`${BASE}/technology-catalog`, (req, res) => {
    if (requireSession(req, res)) send(res, JAVA_TECHNOLOGY_CATALOG);
  });
}

/** The technology catalog of the backend, reduced to Java with its evaluation metadata. */
const JAVA_TECHNOLOGY_CATALOG = Object.freeze({
  catalog_version: 1,
  technologies: [
    {
      id: 'java',
      version: '1',
      technology: 'java',
      framework: null,
      runtime: 'jvm',
      supported_roles: ['PROFESSOR', 'STUDENT'],
      execution_roles: ['BACKEND'],
      capabilities: ['ALGORITHMS_WITH_AUTOMATIC_TESTS'],
      available: true,
      availability_reason: null,
      language: 'JAVA',
      display_name: 'Java',
      extensions: ['java'],
      default_file: 'Main.java',
      available_frontend_kinds: ['none'],
      evaluation: {
        applicable_dimensions: ['correctness', 'complexity', 'style'],
        available_style_checks: [
          'NAMING',
          'LONG_METHOD',
          'DUPLICATE_LITERAL',
          'UNUSED_CODE',
          'EMPTY_OR_BROAD_CATCH',
          'SYSTEM_OUT_OUTSIDE_MAIN',
          'LARGE_CLASS',
        ],
        default_style_checks: ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'],
      },
      challenge_types: [
        {
          challenge_type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
          frontend_kind: 'none',
          persistence_kind: 'none',
          available: true,
          availability_reason: null,
        },
      ],
    },
  ],
});

/**
 * The professor's grading plan templates, private and in memory: names unique ignoring case across
 * languages, at most 50, like the backend.
 */
export function registerGradingPlanTemplatesMock(app, { BASE, requireSession, problem }) {
  const templates = new Map();
  const send = (res, body, status = 200) =>
    res.status(status).set('Cache-Control', 'no-store').json(body);
  const clash = (name, except) =>
    [...templates.values()].some(
      entry =>
        entry.template_id !== except &&
        entry.name.trim().toLowerCase() ===
          String(name ?? '')
            .trim()
            .toLowerCase(),
    );
  const invalidName = name => {
    const trimmed = String(name ?? '').trim();
    return trimmed.length === 0 || trimmed.length > 100;
  };

  app.get(`${BASE}/grading-plan-templates`, (req, res) => {
    if (requireSession(req, res)) send(res, [...templates.values()]);
  });

  app.post(`${BASE}/grading-plan-templates`, (req, res) => {
    if (!requireSession(req, res)) return;
    const { name, document } = req.body ?? {};
    if (invalidName(name) || clash(name) || templates.size >= 50 || !document) {
      problem(res, 400, 'validation-error', 'Invalid template.', undefined, 'VALIDATION_ERROR');
      return;
    }
    const now = new Date().toISOString();
    const template = {
      template_id: randomUUID(),
      name: name.trim(),
      language: document.language,
      document,
      created_at: now,
      updated_at: now,
    };
    templates.set(template.template_id, template);
    send(res, template, 201);
  });

  app.put(`${BASE}/grading-plan-templates/:templateId`, (req, res) => {
    if (!requireSession(req, res)) return;
    const current = templates.get(req.params.templateId);
    if (!current) {
      problem(res, 404, 'not-found', 'Unknown template.', undefined, 'NOT_FOUND');
      return;
    }
    const { name, document } = req.body ?? {};
    if (invalidName(name) || clash(name, current.template_id) || !document) {
      problem(res, 400, 'validation-error', 'Invalid template.', undefined, 'VALIDATION_ERROR');
      return;
    }
    const updated = {
      ...current,
      name: name.trim(),
      language: document.language,
      document,
      updated_at: new Date().toISOString(),
    };
    templates.set(current.template_id, updated);
    send(res, updated);
  });

  app.delete(`${BASE}/grading-plan-templates/:templateId`, (req, res) => {
    if (!requireSession(req, res)) return;
    if (!templates.delete(req.params.templateId)) {
      problem(res, 404, 'not-found', 'Unknown template.', undefined, 'NOT_FOUND');
      return;
    }
    res.status(204).end();
  });
}

const simulationCaseErrors = (document, cases) => {
  const errors = [];
  if (!Array.isArray(cases) || cases.length < 1 || cases.length > 20) {
    errors.push({
      field: 'cases',
      code:
        Array.isArray(cases) && cases.length > 20 ? 'VALIDATION_TOO_LONG' : 'VALIDATION_TOO_SHORT',
      params: { min: 1, max: 20 },
    });
    return errors;
  }
  const caseIds = new Set();
  cases.forEach((testCase, caseIndex) => {
    const path = `cases[${caseIndex}]`;
    if (typeof testCase.case_id !== 'string' || !testCase.case_id.trim()) {
      errors.push({ field: `${path}.caseId`, code: 'VALIDATION_REQUIRED', params: {} });
    } else if (testCase.case_id.length > 64) {
      errors.push({ field: `${path}.caseId`, code: 'VALIDATION_TOO_LONG', params: { max: 64 } });
    } else if (caseIds.has(testCase.case_id)) {
      errors.push({ field: `${path}.case_id`, code: 'VALIDATION_DUPLICATE', params: {} });
    }
    caseIds.add(testCase.case_id);
    if (testCase.label != null && String(testCase.label).length > 160) {
      errors.push({ field: `${path}.label`, code: 'VALIDATION_TOO_LONG', params: { max: 160 } });
    }
    const supplied = Array.isArray(testCase.items) ? testCase.items : [];
    const seen = new Set();
    supplied.forEach((entry, itemIndex) => {
      const itemPath = `${path}.items[${itemIndex}]`;
      const planItem = document.items.find(item => item.item_id === entry.item_id);
      if (!planItem) {
        errors.push({ field: `${itemPath}.item_id`, code: 'VALIDATION_INVALID_VALUE', params: {} });
      }
      if (seen.has(entry.item_id)) {
        errors.push({ field: `${itemPath}.item_id`, code: 'VALIDATION_DUPLICATE', params: {} });
      }
      seen.add(entry.item_id);
      if (!['EVALUATED', 'NOT_APPLICABLE'].includes(entry.state)) {
        errors.push({ field: `${itemPath}.state`, code: 'VALIDATION_REQUIRED', params: {} });
      } else if (entry.state === 'EVALUATED') {
        if (typeof entry.score !== 'number') {
          errors.push({ field: `${itemPath}.score`, code: 'VALIDATION_REQUIRED', params: {} });
        } else if (!inRange(entry.score, 0, 100)) {
          errors.push(rangeError(`${itemPath}.score`));
        } else if (Number(entry.score.toFixed(12)) !== entry.score) {
          errors.push({ field: `${itemPath}.score`, code: 'VALIDATION_INVALID_VALUE', params: {} });
        } else if (planItem?.source === 'NON_DETERMINISTIC' && !Number.isInteger(entry.score)) {
          errors.push({ field: `${itemPath}.score`, code: 'VALIDATION_INVALID_VALUE', params: {} });
        }
      } else if (entry.score !== undefined && entry.score !== null) {
        errors.push({ field: `${itemPath}.score`, code: 'VALIDATION_INVALID_VALUE', params: {} });
      }
    });
    for (const item of document.items) {
      if (!seen.has(item.item_id)) {
        errors.push({
          field: `${path}.items`,
          code: 'VALIDATION_REQUIRED',
          params: { item_id: item.item_id },
        });
      }
    }
  });
  return errors;
};

const simulateCase = (document, testCase) => {
  const itemInputs = new Map(testCase.items.map(entry => [entry.item_id, entry]));
  const applicable = document.items.filter(
    item => itemInputs.get(item.item_id)?.state === 'EVALUATED',
  );
  const applicableWeight = applicable.reduce((sum, item) => sum + item.weight, 0);
  const rows = document.items.map(item => {
    const entry = itemInputs.get(item.item_id);
    const notApplicable = entry.state === 'NOT_APPLICABLE';
    const effectiveWeight =
      notApplicable || applicableWeight === 0 ? 0 : (item.weight / applicableWeight) * 100;
    const score = notApplicable ? null : entry.score;
    const exactContribution = notApplicable ? 0 : (effectiveWeight * score) / 100;
    const minimumMet = item.minimum == null || notApplicable ? null : score >= item.minimum;
    return {
      item_id: item.item_id,
      source: item.source,
      state: entry.state,
      score,
      weight: item.weight,
      effective_weight: effectiveWeight,
      contribution: Math.round(exactContribution * 100) / 100,
      exact_contribution: exactContribution,
      minimum: item.minimum ?? null,
      minimum_met: minimumMet,
    };
  });
  const allNotApplicable = applicable.length === 0;
  if (allNotApplicable) {
    rows.forEach(row => {
      row.weight = null;
      row.effective_weight = null;
      row.contribution = null;
      row.exact_contribution = null;
      row.minimum = null;
    });
  }
  const exactGrade = rows.reduce((sum, row) => sum + (row.exact_contribution ?? 0), 0);
  const automaticGrade = allNotApplicable ? null : Math.round(exactGrade * 100) / 100;
  if (!allNotApplicable) {
    const contributionTotal = rows.reduce((sum, row) => sum + row.contribution, 0);
    const adjustment = Math.round((automaticGrade - contributionTotal) * 100) / 100;
    const lastEvaluated = rows.findLast(row => row.state === 'EVALUATED');
    if (lastEvaluated) lastEvaluated.contribution += adjustment;
  }
  const failedMinimumItemIds = rows
    .filter(row => row.minimum_met === false)
    .map(row => row.item_id);
  const belowThreshold = automaticGrade !== null && automaticGrade < document.passing_threshold;
  const minimumNotMet = failedMinimumItemIds.length > 0;
  const reason = allNotApplicable
    ? 'ALL_NOT_APPLICABLE'
    : belowThreshold && minimumNotMet
      ? 'BELOW_THRESHOLD_AND_MINIMUM_NOT_MET'
      : belowThreshold
        ? 'BELOW_THRESHOLD'
        : minimumNotMet
          ? 'MINIMUM_NOT_MET'
          : 'PASSED';
  return {
    case_id: testCase.case_id,
    label: testCase.label ?? null,
    items: rows,
    automatic_grade: automaticGrade,
    suggested_pass: allNotApplicable ? null : !belowThreshold && !minimumNotMet,
    failed_minimum_item_ids: failedMinimumItemIds,
    reason,
  };
};
