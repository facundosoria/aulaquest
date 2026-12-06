/**
 * Mock of the calibration catalogs of llm-service, registered by `llm-calibration-api.mjs` so it
 * shares its course state and helpers: the evaluator skills (catalog and course selection), the
 * context estimate, evaluation presets, course rubric packs and shadow runs. Snake_case like the
 * real service.
 *
 * Shadow runs advance with the clock like calibration runs: queued for 1 s, then running until
 * `LLM_CALIBRATION_MOCK_RUN_MS`. A pack as candidate fails with UNSUPPORTED_MODULAR_RUBRIC, as in
 * llm-service today.
 *
 * Scenario `estimate-fail` (`LLM_CALIBRATION_MOCK_SCENARIO`): the estimate answers 503, as the
 * real skill handler does when a dependency fails.
 */

import { randomUUID } from 'node:crypto';

const SKILLS = [
  {
    skill_key: 'rigor-pedagogico',
    name: 'Rigor pedagógico',
    description: 'Penaliza cuando el tutor da la solución en lugar de guiar.',
    tool_type: 'PROMPT',
    tags: ['pedagogia'],
    system_instruction:
      'Revisá si el tutor entregó código completo o la respuesta final. Si lo hizo, bajá la autonomía.',
  },
  {
    skill_key: 'claridad-tecnica',
    name: 'Claridad técnica',
    description: 'Mira si el estudiante explica su razonamiento con términos correctos.',
    tool_type: 'PROMPT',
    tags: ['programacion', 'comunicacion'],
    system_instruction:
      'Valorá que el estudiante nombre estructuras y conceptos con precisión. No premies la jerga vacía.',
  },
  {
    skill_key: 'buenas-practicas',
    name: 'Buenas prácticas',
    description: 'Tiene en cuenta nombres, pruebas y casos borde en lo que propone el estudiante.',
    tool_type: 'PROMPT',
    tags: ['programacion'],
    system_instruction:
      'Considerá si el estudiante prueba casos borde y elige nombres claros. Es un criterio menor.',
  },
];
/** The keys of the catalog, for the copilot mock to validate `select_skill` against. */
export const CATALOG_SKILL_KEYS = SKILLS.map(skill => skill.skill_key);
const LIMIT_TOKENS = 8192;

/** About four characters per token, like llm-service when it has no exact tokenizer. */
const approximateTokens = text =>
  !text || !String(text).trim() ? 0 : Math.floor(([...String(text)].length + 3) / 4);

export function registerLlmCalibrationCatalogMock(
  app,
  { route, send, problem, replay, remember, scenario, findRun, course },
) {
  const skillsOf = state => {
    state.activeSkills ??= new Set(['rigor-pedagogico']);
    return state.activeSkills;
  };
  // The versioned catalog: one version per skill, its id derived from the key so a test can follow it.
  const versionIdOf = skill => `version-${skill.skill_key}`;
  const catalogEntry = skill => ({
    skill_version_id: versionIdOf(skill),
    artifact_id: `artifact-${skill.skill_key}`,
    skill_key: skill.skill_key,
    name: skill.name,
    description: skill.description,
    visibility: 'PUBLIC',
    state: 'AVAILABLE',
    execution_order: 0,
    tags: skill.tags ?? [],
    version: 1,
  });
  const versionView = (skill, withContent) => ({
    skill_version_id: versionIdOf(skill),
    artifact_id: `artifact-${skill.skill_key}`,
    skill_key: skill.skill_key,
    name: skill.name,
    description: skill.description,
    version: 1,
    state: 'AVAILABLE',
    content_hash: `hash-${skill.skill_key}`.padEnd(64, '0'),
    ...(withContent ? { content_markdown: skill.system_instruction } : {}),
  });
  const attachedSkills = state => SKILLS.filter(skill => skillsOf(state).has(skill.skill_key));

  app.get(
    '/api/llm/evaluator-skill-catalog',
    route((req, res) => {
      const tag = String(req.query.tag ?? '').toLowerCase();
      const list = tag ? SKILLS.filter(skill => (skill.tags ?? []).includes(tag)) : SKILLS;
      return send(res, 200, list.map(catalogEntry));
    }),
  );
  app.get(
    '/api/llm/courses/:courseId/evaluator-skill-attachments',
    route((req, res, state) =>
      send(
        res,
        200,
        attachedSkills(state).map(skill => versionView(skill, false)),
      ),
    ),
  );
  app.put(
    '/api/llm/courses/:courseId/evaluator-skill-attachments',
    route((req, res, state) => {
      const ids = req.body?.skill_version_ids ?? [];
      const chosen = Array.isArray(ids)
        ? ids.map(id => SKILLS.find(skill => versionIdOf(skill) === id))
        : [undefined];
      if (chosen.some(skill => skill === undefined))
        return problem(res, 404, 'SKILL_VERSION_NOT_FOUND', 'La versión de la skill no existe');
      state.activeSkills = new Set(chosen.map(skill => skill.skill_key));
      return send(
        res,
        200,
        attachedSkills(state).map(skill => versionView(skill, false)),
      );
    }),
  );
  app.get(
    '/api/llm/evaluator-skill-versions/:skillVersionId/content',
    route((req, res) => {
      const skill = SKILLS.find(item => versionIdOf(item) === req.params.skillVersionId);
      return skill
        ? send(res, 200, versionView(skill, true))
        : problem(res, 404, 'SKILL_VERSION_NOT_FOUND', 'La versión de la skill no existe');
    }),
  );
  app.post(
    '/api/llm/evaluator-skill-context/estimate',
    route((req, res) => {
      if (scenario === 'estimate-fail')
        return problem(res, 503, 'SKILL_DEPENDENCY_FAILURE', 'SKILL_DEPENDENCY_FAILURE');
      const model = req.query.model;
      const components = req.body ?? {};
      if (!model || typeof components !== 'object' || Array.isArray(components))
        return problem(res, 400, 'SKILL_REQUEST_INVALID', 'SKILL_REQUEST_INVALID');
      const counts = Object.fromEntries(
        Object.entries(components).map(([key, text]) => [key, approximateTokens(text)]),
      );
      const total = Object.values(counts).reduce((sum, value) => sum + value, 0);
      return send(res, 200, {
        model,
        estimated_tokens: total,
        limit_tokens: LIMIT_TOKENS,
        components: counts,
        exact_tokenizer: /gpt-4|gpt-3\.5|gpt-oss/.test(model),
        within_limit: total <= LIMIT_TOKENS,
      });
    }),
  );

  registerPresetsPacksAndShadow(app, {
    route,
    send,
    problem,
    replay,
    remember,
    findRun,
    course,
  });
}

const RUN_MS = Number(process.env.LLM_CALIBRATION_MOCK_RUN_MS ?? 10_000);
const QUEUED_MS = Math.min(1_000, RUN_MS / 4);
const MAX_SAMPLE = 100;

const anchors = (low, medium, high) => ({
  low: { behavior: low, reference_score: 30, example: `Ejemplo: ${low.toLowerCase()}` },
  medium: { behavior: medium, reference_score: 60, example: `Ejemplo: ${medium.toLowerCase()}` },
  high: { behavior: high, reference_score: 90, example: `Ejemplo: ${high.toLowerCase()}` },
});

const PRESETS = [
  {
    id: '30000000-0000-4000-8000-000000000001',
    title: 'Depuración guiada',
    description: 'Mide si el estudiante aísla el error antes de pedir la solución.',
    author_user_id: '30000000-0000-4000-8000-0000000000f1',
    author_name: 'Docente de Programación I',
    visibility: 'PUBLIC',
    course_id: null,
    suggested_user_prompt: 'Evaluá cómo el estudiante busca el error con ayuda del tutor.',
    created_at: '2026-09-20T13:00:00Z',
    rubric_snapshot: {
      kind: 'MODULAR_CUSTOM',
      name: 'Depuración guiada',
      user_prompt: 'Evaluá cómo el estudiante busca el error.',
      dimensions: [
        {
          key: 'aislamiento',
          label: 'Aislamiento del error',
          criterion: 'Reduce el problema a un caso mínimo.',
          anchors: anchors('Pide la solución', 'Prueba algún caso', 'Arma un caso mínimo'),
          weight: 60,
          display_order: 0,
        },
        {
          key: 'hipotesis',
          label: 'Hipótesis',
          criterion: 'Formula y descarta hipótesis.',
          anchors: anchors('No formula ninguna', 'Formula una', 'Descarta varias'),
          weight: 40,
          display_order: 1,
        },
      ],
    },
    golden_set_snapshot: {
      cases: [1, 2, 3].map(n => ({
        transcript: [
          { role: 'STUDENT', content: `El caso ${n} falla y no sé por qué.` },
          { role: 'TUTOR', content: '¿Con qué entrada mínima falla?' },
        ],
        reference_scores: { aislamiento: 50 + n * 10, hipotesis: 40 + n * 10 },
        review_state: 'REVIEWED',
      })),
    },
  },
  {
    id: '30000000-0000-4000-8000-000000000002',
    title: 'Diseño antes de codificar',
    description: 'Valora que el estudiante planifique la solución antes de escribir código.',
    author_user_id: '30000000-0000-4000-8000-0000000000f2',
    author_name: 'Cátedra de Programación II',
    visibility: 'PUBLIC',
    course_id: null,
    suggested_user_prompt: null,
    created_at: '2026-10-01T15:30:00Z',
    rubric_snapshot: {
      kind: 'MODULAR_CUSTOM',
      name: 'Diseño antes de codificar',
      user_prompt: '',
      dimensions: [
        {
          key: 'planificacion',
          label: 'Planificación',
          criterion: 'Describe los pasos antes de codificar.',
          anchors: anchors('Codifica directo', 'Esboza pasos', 'Planifica completo'),
          weight: 100,
          display_order: 0,
        },
      ],
    },
    golden_set_snapshot: null,
  },
];

const presetSummary = preset => ({
  id: preset.id,
  title: preset.title,
  author_name: preset.author_name,
  visibility: preset.visibility,
  dimension_count: preset.rubric_snapshot.dimensions.length,
  golden_set_case_count: preset.golden_set_snapshot?.cases.length ?? 0,
  created_at: preset.created_at,
});

const packView = pack => structuredClone(pack);

/** The backend's draft checks of a pack: a reason when it fails, null when it passes. */
function packProblem(body) {
  const name = typeof body?.name === 'string' ? body.name.trim() : '';
  if (!name || name.length > 160) return 'El nombre es obligatorio (hasta 160 caracteres)';
  if (!Array.isArray(body.dimensions)) return 'Las dimensiones son obligatorias';
  const keys = new Set();
  for (const dimension of body.dimensions) {
    const key = dimension?.key;
    if (typeof key !== 'string' || !key.trim() || key !== key.trim() || key.length > 64)
      return 'Cada dimensión necesita una clave válida';
    if (keys.has(key)) return `La clave ${key} está repetida`;
    keys.add(key);
    if (!dimension.label?.trim() || !dimension.criterion?.trim())
      return `La dimensión ${key} necesita nombre y criterio`;
    if (!(dimension.weight > 0 && dimension.weight <= 100))
      return `El peso de ${key} tiene que estar entre 0 y 100`;
    for (const level of ['low', 'medium', 'high']) {
      const anchor = dimension.anchors?.[level];
      const score = anchor?.reference_score;
      if (
        !anchor?.behavior?.trim() ||
        !anchor?.example?.trim() ||
        !Number.isInteger(score) ||
        score < 0 ||
        score > 100
      )
        return `El anclaje ${level} de ${key} está incompleto`;
    }
  }
  return null;
}

function registerPresetsPacksAndShadow(
  app,
  { route, send, problem, replay, remember, findRun, course },
) {
  const packsOf = state => (state.packs ??= []);
  // Retired packs (DELETE of a published one) are logically gone: lists and lookups skip them.
  const liveOf = state => packsOf(state).filter(pack => !pack.retired);
  const shadowOf = state => (state.shadowRuns ??= []);
  const findPack = (state, id) => liveOf(state).find(pack => pack.id === id);
  const newPack = (state, name, dimensions, basedOn = null) => {
    const family = basedOn?.family_id ?? randomUUID();
    const pack = {
      id: randomUUID(),
      family_id: family,
      version: basedOn ? basedOn.version + 1 : 1,
      name,
      state: 'DRAFT',
      revision: 1,
      dimensions: structuredClone(dimensions),
    };
    packsOf(state).push(pack);
    return pack;
  };
  const newGoldenSet = (state, name, cases, extra = {}) => {
    const version = {
      id: randomUUID(),
      family_id: randomUUID(),
      name,
      version: 1,
      state: 'DRAFT',
      based_on_version_id: null,
      cases: cases.map((item, order) => ({
        id: randomUUID(),
        order,
        challengeContext: null,
        metadata: {},
        score_justifications: {},
        ...structuredClone(item),
      })),
      created_at: new Date().toISOString(),
      ...extra,
    };
    state.goldenSets.push(version);
    return version;
  };

  // ---- Presets ---------------------------------------------------------------------------
  app.get(
    '/api/llm/evaluation-presets',
    route((req, res) => {
      const page = Number(req.query.page ?? 0);
      const size = Number(req.query.size ?? 20);
      if (!Number.isInteger(page) || page < 0 || !Number.isInteger(size) || size < 1 || size > 100)
        return problem(res, 422, 'validation_error', 'page o size fuera de rango');
      const q = String(req.query.q ?? '')
        .trim()
        .toLowerCase();
      const matches = PRESETS.filter(
        preset =>
          !q ||
          preset.title.toLowerCase().includes(q) ||
          preset.description.toLowerCase().includes(q),
      ).sort((a, b) => b.created_at.localeCompare(a.created_at));
      return send(res, 200, {
        items: matches.slice(page * size, page * size + size).map(presetSummary),
        total: matches.length,
        page,
        size,
      });
    }),
  );
  app.get(
    '/api/llm/evaluation-presets/:presetId',
    route((req, res) => {
      const preset = PRESETS.find(item => item.id === req.params.presetId);
      return preset
        ? send(res, 200, structuredClone(preset))
        : problem(res, 404, 'not_found', 'El preset no existe');
    }),
  );
  app.post(
    '/api/llm/evaluation-presets/:presetId/clone-to-course/:targetCourseId',
    route((req, res) => {
      if (!req.get('Idempotency-Key'))
        return problem(res, 400, 'validation_error', 'Falta Idempotency-Key');
      if (replay(req, res)) return;
      const preset = PRESETS.find(item => item.id === req.params.presetId);
      if (!preset) return problem(res, 404, 'not_found', 'El preset no existe');
      const state = course(req.params.targetCourseId);
      const pack = newPack(state, preset.title, preset.rubric_snapshot.dimensions);
      if (preset.golden_set_snapshot) {
        newGoldenSet(
          state,
          `${preset.title} · ${pack.id.slice(0, 8)}`,
          preset.golden_set_snapshot.cases,
        );
      }
      const body = {
        ...packView(pack),
        rubric_kind: 'MODULAR_CUSTOM',
        user_prompt: preset.suggested_user_prompt,
        custom_dimensions: pack.dimensions,
      };
      delete body.dimensions;
      remember(req, 201, body);
      return send(res, 201, body);
    }),
  );

  // ---- Rubric packs ----------------------------------------------------------------------
  app.get(
    '/api/llm/courses/:courseId/rubric-packs',
    route((req, res, state) =>
      send(res, 200, {
        items: [...liveOf(state)]
          .sort((a, b) => a.name.localeCompare(b.name) || b.version - a.version)
          .map(packView),
      }),
    ),
  );
  app.post(
    '/api/llm/courses/:courseId/rubric-packs',
    route((req, res, state) => {
      const reason = packProblem(req.body);
      if (reason) return problem(res, 422, 'validation_error', reason);
      const pack = newPack(state, req.body.name.trim(), req.body.dimensions);
      return send(res, 201, packView(pack));
    }),
  );
  app.get(
    '/api/llm/courses/:courseId/rubric-packs/:versionId',
    route((req, res, state) => {
      const pack = findPack(state, req.params.versionId);
      return pack
        ? send(res, 200, packView(pack))
        : problem(res, 404, 'not_found', 'El pack no existe');
    }),
  );
  app.patch(
    '/api/llm/courses/:courseId/rubric-packs/:versionId',
    route((req, res, state) => {
      const pack = findPack(state, req.params.versionId);
      if (!pack) return problem(res, 404, 'not_found', 'El pack no existe');
      const ifMatch = req.get('If-Match');
      if (!ifMatch) return problem(res, 400, 'validation_error', 'Falta If-Match');
      const reason = packProblem(req.body);
      if (reason) return problem(res, 422, 'validation_error', reason);
      if (pack.state !== 'DRAFT' || Number(ifMatch) !== pack.revision)
        return problem(res, 409, 'conflict', 'El borrador fue actualizado en otro dispositivo');
      pack.name = req.body.name.trim();
      pack.dimensions = structuredClone(req.body.dimensions);
      pack.revision += 1;
      return send(res, 200, packView(pack));
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/rubric-packs/:versionId/publish',
    route((req, res, state) => {
      const pack = findPack(state, req.params.versionId);
      if (!pack) return problem(res, 404, 'not_found', 'El pack no existe');
      const total = pack.dimensions.reduce((sum, item) => sum + item.weight, 0);
      if (pack.dimensions.length === 0 || total !== 100)
        return problem(res, 422, 'validation_error', 'Los pesos tienen que sumar 100');
      const set = state.goldenSets.find(
        item => item.id === req.body?.golden_set_version_id && item.state === 'PUBLISHED',
      );
      if (!set)
        return problem(
          res,
          422,
          'validation_error',
          'Seleccioná un Golden Set publicado del mismo curso',
        );
      const lower = key => key.toLowerCase();
      const missing = pack.dimensions.find(dimension =>
        set.cases.some(
          item =>
            !Object.keys(item.reference_scores ?? {}).some(
              key => lower(key) === lower(dimension.key),
            ),
        ),
      );
      if (missing)
        return problem(
          res,
          422,
          'validation_error',
          `Algún caso del Golden Set no tiene puntaje para ${missing.key}`,
        );
      if (pack.state !== 'DRAFT')
        return problem(res, 409, 'conflict', 'El pack ya no es un borrador publicable');
      pack.state = 'PUBLISHED';
      return send(res, 200, packView(pack));
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/rubric-packs/:versionId/derive-golden-set',
    route((req, res, state) => {
      const pack = findPack(state, req.params.versionId);
      if (!pack) return problem(res, 404, 'not_found', 'El pack no existe');
      const set = state.goldenSets.find(
        item => item.id === req.body?.golden_set_version_id && item.state === 'PUBLISHED',
      );
      if (!set)
        return problem(
          res,
          422,
          'validation_error',
          'Seleccioná un Golden Set publicado del mismo curso',
        );
      const derived = newGoldenSet(state, set.name, set.cases, {
        family_id: set.family_id,
        version:
          Math.max(
            ...state.goldenSets.filter(i => i.family_id === set.family_id).map(i => i.version),
          ) + 1,
        based_on_version_id: set.id,
        prepared_for_rubric_version_id: pack.id,
        prepared_dimension_keys: pack.dimensions.map(item => item.key),
      });
      return send(res, 201, {
        id: derived.id,
        family_id: derived.family_id,
        version: derived.version,
        state: derived.state,
        based_on_version_id: derived.based_on_version_id,
        prepared_for_rubric_version_id: pack.id,
        prepared_dimension_keys: derived.prepared_dimension_keys,
      });
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/rubric-packs/:versionId/next-version',
    route((req, res, state) => {
      const pack = findPack(state, req.params.versionId);
      if (!pack) return problem(res, 404, 'not_found', 'El pack no existe');
      if (pack.state !== 'PUBLISHED')
        return problem(res, 409, 'conflict', 'Solo un pack publicado tiene versión siguiente');
      return send(res, 201, packView(newPack(state, pack.name, pack.dimensions, pack)));
    }),
  );
  app.delete(
    '/api/llm/courses/:courseId/rubric-packs/:versionId',
    route((req, res, state) => {
      const pack = findPack(state, req.params.versionId);
      if (!pack) return problem(res, 404, 'not_found', 'El pack no existe');
      // A draft is thrown away; a published (or superseded) pack is retired, with its prepared
      // test cases, unless something still depends on it.
      if (pack.state === 'DRAFT') {
        state.packs = packsOf(state).filter(item => item.id !== pack.id);
        return send(res, 204);
      }
      const activeRun = state.active && findRun(state, state.active.calibration_run_id);
      const inUse =
        activeRun?.rubricId === pack.id ||
        state.runs.some(run => run.rubricId === pack.id && Date.now() - run.startedAt < RUN_MS);
      if (inUse)
        return problem(
          res,
          409,
          'LLM_RESOURCE_IN_USE',
          'La rúbrica está en uso: calibrándose, activa en el curso o asignada a un desafío',
          { params: { resourceType: 'RUBRIC_PACK' } },
        );
      pack.retired = true;
      (state.retiredRubrics ??= new Set()).add(pack.id);
      return send(res, 204);
    }),
  );

  // ---- Shadow runs -----------------------------------------------------------------------
  function shadowView(run) {
    const elapsed = Date.now() - run.startedAt;
    const view = { ...run };
    delete view.startedAt;
    delete view.modular;
    if (elapsed < QUEUED_MS) return { ...view, state: 'QUEUED', progress: 0 };
    if (elapsed < RUN_MS) {
      return {
        ...view,
        state: 'RUNNING',
        started_at: new Date(run.startedAt + QUEUED_MS).toISOString(),
        progress: Math.min(99, Math.round(((elapsed - QUEUED_MS) / (RUN_MS - QUEUED_MS)) * 100)),
      };
    }
    const finished = {
      ...view,
      progress: 100,
      started_at: new Date(run.startedAt + QUEUED_MS).toISOString(),
      finished_at: new Date(run.startedAt + RUN_MS).toISOString(),
    };
    if (run.modular) {
      return { ...finished, state: 'FAILED', failure_code: 'UNSUPPORTED_MODULAR_RUBRIC' };
    }
    const human = run.source === 'GOLDEN_SET';
    const compared = human ? 3 : Math.min(run.sample_size, 6);
    return {
      ...finished,
      state: 'COMPLETED',
      summary: {
        total_cases: compared,
        compared_cases: compared,
        failed_cases: 0,
        mae: 4.2,
        bias: -1.5,
        max_divergence: 12,
        share_over_threshold: 1 / compared,
        baseline_mae_vs_human: human ? 3.1 : null,
        candidate_mae_vs_human: human ? 2.7 : null,
        most_divergent: [
          { source_ref: 'case-1', baseline_final: 72, candidate_final: 60, delta: -12 },
          { source_ref: 'case-2', baseline_final: 55, candidate_final: 61, delta: 6 },
        ],
        recommendation: human ? 'PROCEED_TO_CALIBRATION' : 'REVIEW',
      },
    };
  }

  app.get(
    '/api/llm/courses/:courseId/shadow-runs',
    route((req, res, state) =>
      send(res, 200, {
        items: [...shadowOf(state)]
          .sort((a, b) => b.created_at.localeCompare(a.created_at))
          .slice(0, 100)
          .map(shadowView),
      }),
    ),
  );
  app.get(
    '/api/llm/courses/:courseId/shadow-runs/:runId',
    route((req, res, state) => {
      const run = shadowOf(state).find(item => item.id === req.params.runId);
      return run
        ? send(res, 200, shadowView(run))
        : problem(res, 404, 'not_found', 'La corrida no existe');
    }),
  );
  app.post(
    '/api/llm/courses/:courseId/shadow-runs',
    route((req, res, state) => {
      if (!req.get('Idempotency-Key'))
        return problem(res, 400, 'validation_error', 'Falta Idempotency-Key');
      if (replay(req, res)) return;
      const body = req.body ?? {};
      const source = body.source;
      if (
        !body.candidate_rubric_version_id ||
        !['GOLDEN_SET', 'TUTOR_CONVERSATIONS'].includes(source)
      )
        return problem(res, 422, 'validation_error', 'Faltan la rúbrica candidata o la fuente');
      if ((source === 'GOLDEN_SET') !== !!body.golden_set_version_id)
        return problem(
          res,
          422,
          'validation_error',
          'El Golden Set va solo con la fuente GOLDEN_SET',
        );
      const size = body.sample_size ?? MAX_SAMPLE;
      if (!Number.isInteger(size) || size < 1 || size > MAX_SAMPLE)
        return problem(res, 422, 'validation_error', `sample_size va de 1 a ${MAX_SAMPLE}`);
      const threshold = body.divergence_threshold ?? 10;
      if (!(threshold > 0))
        return problem(
          res,
          422,
          'validation_error',
          'divergence_threshold tiene que ser mayor que 0',
        );
      const activeRun = state.active && findRun(state, state.active.calibration_run_id);
      if (!activeRun)
        return problem(res, 409, 'conflict', 'El curso no tiene una calibración activa');
      if (body.candidate_rubric_version_id === activeRun.rubricId)
        return problem(res, 422, 'validation_error', 'La candidata es la rúbrica activa');
      const modular = !!findPack(state, body.candidate_rubric_version_id);
      if (!modular && !state.rubrics.some(item => item.id === body.candidate_rubric_version_id))
        return problem(res, 404, 'not_found', 'La rúbrica candidata no existe en el curso');
      if (
        source === 'GOLDEN_SET' &&
        !state.goldenSets.some(item => item.id === body.golden_set_version_id)
      )
        return problem(res, 404, 'not_found', 'El Golden Set no existe en el curso');
      const run = {
        id: randomUUID(),
        course_id: state.id,
        baseline_rubric_version_id: activeRun.rubricId,
        candidate_rubric_version_id: body.candidate_rubric_version_id,
        source,
        golden_set_version_id: body.golden_set_version_id ?? null,
        sample_size: size,
        divergence_threshold: threshold,
        state: 'QUEUED',
        progress: 0,
        summary: null,
        failure_code: null,
        created_by_user_id: null,
        created_at: new Date().toISOString(),
        started_at: null,
        finished_at: null,
        modular,
        startedAt: Date.now(),
      };
      shadowOf(state).push(run);
      const view = shadowView(run);
      remember(req, 202, view);
      return send(res, 202, view);
    }),
  );
}
