/**
 * Mock of `/api/llm/courses/:courseId/rubric-authoring/*` (llm-service PR #367), registered by
 * `llm-calibration-api.mjs` so a confirmation creates a pack, its test cases and a calibration run
 * in the same course state the other calibration screens read. Snake_case like the real service.
 *
 * Jobs advance with the clock: QUEUED for 1 s, RUNNING until `LLM_AUTHORING_MOCK_JOB_MS` (3 s),
 * then COMPLETED. A preflight is insufficient for every criterion whose description has fewer than
 * 40 characters or whose name the prompt does not mention; three insufficient in a row block the
 * person for 10 minutes (429), as in the contract.
 *
 * Scenarios (`LLM_CALIBRATION_MOCK_SCENARIO`): `authoring-fail` makes every proposal FAILED with
 * INVALID_MODEL_OUTPUT; `no-model` answers the confirmation 409 AUTHORING_CALIBRATION_UNAVAILABLE;
 * `authoring-off` answers 404 everywhere, as with `llm.evaluation.detailed-prompt.enabled=false`.
 */

import { randomUUID } from 'node:crypto';

const JOB_MS = Number(process.env.LLM_AUTHORING_MOCK_JOB_MS ?? 3_000);
const QUEUED_MS = Math.min(1_000, JOB_MS / 3);
const BLOCK_MS = 10 * 60_000;
const MAX_ATTEMPTS = 3;
const LEVELS = ['low', 'medium', 'high'];
const HINTS = ['LOW', 'MEDIUM', 'HIGH'];

const normalize = text =>
  String(text ?? '')
    .toLowerCase()
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '');

/** The instructions of `external-instructions-v1.txt`, with its placeholders filled. */
function instructions(userPrompt, caseCount, keys) {
  return `Necesito que armes una rúbrica con niveles y ${caseCount} casos de prueba para calibrar un evaluador
automático de conversaciones entre alumnos de programación y un tutor de IA.

Qué evaluar (lo escribió el docente):
---
${userPrompt}
---

Reglas de la respuesta:
1. Respondé SOLO con JSON, sin texto antes ni después y sin Markdown.
2. Completá la plantilla JSON que va abajo, sin cambiar "schema_version", "key", "name", "weight" ni
   "description", y sin agregar ni quitar campos.
3. En cada dimensión completá "levels": "low", "medium" y "high", cada uno con "behavior" (qué se ve en
   la conversación), "example" (un ejemplo breve) y "reference_score" (entero de 0 a 100), con
   low < medium < high.
4. Completá los ${caseCount} casos de "golden_cases": cada "transcript" tiene de 4 a 6 turnos que alternan
   "STUDENT" y "TUTOR"; "reference_scores" lleva un entero de 0 a 100 por cada clave (${keys.join(', ')}) y
   "score_justifications" una justificación corta por cada clave. Usá exactamente esas claves.
5. Usá datos inventados: sin nombres de personas reales, correos ni teléfonos. El tutor nunca entrega
   la solución completa de un ejercicio.
6. Escribí las conductas, los ejemplos, los turnos y las justificaciones en español. No traduzcas las
   claves ni los roles STUDENT y TUTOR.`;
}

function template(dimensions, caseCount) {
  return {
    schema_version: 1,
    dimensions: dimensions.map(item => ({
      ...item,
      levels: Object.fromEntries(
        LEVELS.map(level => [level, { behavior: '', example: '', reference_score: null }]),
      ),
    })),
    golden_cases: Array.from({ length: caseCount }, (_, index) => ({
      level_hint: HINTS[index % 3],
      transcript: [
        { role: 'STUDENT', content: '' },
        { role: 'TUTOR', content: '' },
      ],
      reference_scores: Object.fromEntries(dimensions.map(item => [item.key, null])),
      score_justifications: Object.fromEntries(dimensions.map(item => [item.key, ''])),
    })),
  };
}

const CONVERSATIONS = [
  [
    ['STUDENT', 'Hice la función pero cuando la lista está vacía se rompe todo.'],
    ['TUTOR', '¿Qué valor tiene la cabeza al empezar?'],
    ['STUDENT', 'No sé, no la inicialicé.'],
    ['TUTOR', 'Probá qué pasa si la lista arranca vacía y contame.'],
  ],
  [
    ['STUDENT', 'Cuando borro el último nodo la lista sigue mostrándolo.'],
    ['TUTOR', '¿Qué pasa con el puntero a la cola cuando borrás el último?'],
    ['STUDENT', 'Ah, no lo actualizo. Lo cambio, pero con un solo nodo me tira error.'],
    ['TUTOR', 'Bien. ¿Qué tendría que valer la cabeza en ese caso?'],
  ],
  [
    ['STUDENT', 'Probé con lista vacía, un nodo y varios: borrar el último mueve la cola.'],
    ['TUTOR', '¿Y si la lista queda vacía después de borrar?'],
    ['STUDENT', 'Cabeza y cola quedan en null; lo cubre el test 3.'],
    ['TUTOR', 'Muy bien explicado.'],
  ],
];

/** What the platform AI proposes: three levels per criterion and the requested cases. */
function proposal(dimensions, caseCount) {
  const scores = [22, 58, 90];
  return {
    schema_version: 1,
    dimensions: dimensions.map((item, index) => ({
      ...item,
      levels: Object.fromEntries(
        LEVELS.map((level, position) => [
          level,
          {
            behavior: [
              `No muestra «${item.name}».`,
              `Muestra «${item.name}» en parte.`,
              `Muestra «${item.name}» de forma completa.`,
            ][position],
            example: [
              `Ejemplo de nivel bajo para «${item.name}».`,
              `Ejemplo de nivel medio para «${item.name}».`,
              `Ejemplo de nivel alto para «${item.name}».`,
            ][position],
            reference_score: scores[position] + ((index * 3) % 7),
          },
        ]),
      ),
    })),
    golden_cases: Array.from({ length: caseCount }, (_, index) => ({
      level_hint: HINTS[index % 3],
      transcript: CONVERSATIONS[index % 3].map(([role, content]) => ({ role, content })),
      reference_scores: Object.fromEntries(
        dimensions.map((item, position) => [item.key, scores[index % 3] + ((position * 5) % 15)]),
      ),
      score_justifications: Object.fromEntries(
        dimensions.map(item => [
          item.key,
          ['Se ve el nivel bajo.', 'Se ve el nivel medio.', 'Se ve el nivel alto.'][index % 3],
        ]),
      ),
    })),
    provenance: { origin: 'AI_ASSISTED', generator_version: 'mock-v1', model: 'mock-model' },
  };
}

/** The criteria the request brings; 422 like the real local check when they are not valid. */
function dimensionsProblem(dimensions) {
  if (!Array.isArray(dimensions) || dimensions.length < 1 || dimensions.length > 10)
    return 'Tiene que haber entre 1 y 10 criterios.';
  const keys = new Set();
  for (const item of dimensions) {
    if (!/^[a-z0-9_]{1,40}$/.test(item?.key ?? '')) return 'Hay una clave de criterio inválida.';
    if (keys.has(item.key)) return 'Hay dos criterios con la misma clave.';
    keys.add(item.key);
    if (!String(item.name ?? '').trim()) return 'Hay un criterio sin nombre.';
  }
  const total = dimensions.reduce((sum, item) => sum + Number(item.weight ?? 0), 0);
  return Math.abs(total - 100) > 0.001 ? 'Los pesos tienen que sumar 100.' : null;
}

const isScore = value => Number.isInteger(value) && value >= 0 && value <= 100;

/**
 * Validates a bundle against the criteria, one error per path (`RubricBundleError`). Name, weight
 * and description always come from the criteria, as in the real service.
 */
function validateBundle(raw, dimensions) {
  const errors = [];
  const error = (path, code, message) => errors.push({ path, code, message });
  if (!raw || typeof raw !== 'object') {
    error('', 'NOT_JSON', 'No es un objeto JSON.');
    return { errors };
  }
  const given = Array.isArray(raw.dimensions) ? raw.dimensions : [];
  const out = { schema_version: 1, dimensions: [], golden_cases: [] };
  dimensions.forEach((dimension, index) => {
    const found = given.find(item => item?.key === dimension.key);
    if (!found) {
      error(`dimensions[${index}]`, 'REQUIRED', 'Falta el criterio.');
      return;
    }
    const levels = {};
    for (const level of LEVELS) {
      const value = found.levels?.[level] ?? {};
      const at = `dimensions[${index}].levels.${level}`;
      if (!String(value.behavior ?? '').trim()) error(`${at}.behavior`, 'REQUIRED', 'Falta.');
      if (!String(value.example ?? '').trim()) error(`${at}.example`, 'REQUIRED', 'Falta.');
      if (!isScore(value.reference_score))
        error(`${at}.reference_score`, 'OUT_OF_RANGE', 'De 0 a 100.');
      levels[level] = {
        behavior: String(value.behavior ?? ''),
        example: String(value.example ?? ''),
        reference_score: isScore(value.reference_score) ? value.reference_score : 0,
      };
    }
    if (!(
      levels.low.reference_score < levels.medium.reference_score &&
      levels.medium.reference_score < levels.high.reference_score
    ))
      error(`dimensions[${index}]`, 'LEVELS_NOT_ORDERED', 'Tiene que subir.');
    out.dimensions.push({ ...dimension, levels });
  });
  given.forEach((item, index) => {
    if (!dimensions.some(dimension => dimension.key === item?.key))
      error(`dimensions[${index}]`, 'UNKNOWN_FIELD', 'Criterio que no se cargó.');
  });
  const cases = Array.isArray(raw.golden_cases) ? raw.golden_cases : [];
  if (cases.length < 3 || cases.length > 5)
    error('golden_cases', 'OUT_OF_RANGE', 'Tienen que ser de 3 a 5 casos.');
  cases.slice(0, 5).forEach((item, index) => {
    const at = `golden_cases[${index}]`;
    const transcript = Array.isArray(item?.transcript) ? item.transcript : [];
    if (transcript.length < 2 || transcript.length > 12)
      error(`${at}.transcript`, 'OUT_OF_RANGE', 'De 2 a 12 mensajes.');
    const roles = new Set(transcript.map(message => message?.role));
    if (!roles.has('STUDENT') || !roles.has('TUTOR'))
      error(`${at}.transcript`, 'ROLES_MISSING', 'Faltan roles.');
    transcript.forEach((message, position) => {
      if (!String(message?.content ?? '').trim())
        error(`${at}.transcript[${position}].content`, 'REQUIRED', 'Mensaje vacío.');
    });
    const scores = item?.reference_scores ?? {};
    dimensions.forEach(dimension => {
      if (!isScore(scores[dimension.key]))
        error(`${at}.reference_scores.${dimension.key}`, 'REQUIRED', 'Falta el puntaje.');
    });
    out.golden_cases.push({
      level_hint: HINTS.includes(item?.level_hint) ? item.level_hint : HINTS[index % 3],
      transcript: transcript.map(message => ({
        role: message?.role === 'TUTOR' ? 'TUTOR' : 'STUDENT',
        content: String(message?.content ?? ''),
      })),
      reference_scores: Object.fromEntries(
        dimensions.map(dimension => [dimension.key, scores[dimension.key] ?? 0]),
      ),
      score_justifications: Object.fromEntries(
        dimensions.map(dimension => [
          dimension.key,
          String(item?.score_justifications?.[dimension.key] ?? ''),
        ]),
      ),
    });
  });
  return { errors, bundle: errors.length ? undefined : out };
}

/** The first `{` to the last `}` of what was pasted: the AI may wrap it in text or Markdown. */
function parsePasted(text) {
  const start = text.indexOf('{');
  const end = text.lastIndexOf('}');
  if (start < 0 || end <= start) return null;
  try {
    return JSON.parse(text.slice(start, end + 1));
  } catch {
    return null;
  }
}

export function registerRubricAuthoringMock(
  server,
  { route, send, problem, replay, remember, scenario, startCalibration },
) {
  const authoringOf = (state, actor) => {
    const actors = (state.authoring ??= new Map());
    const id = actor.id;
    if (!actors.has(id)) actors.set(id, { jobs: new Map(), attempts: 0, blockedUntil: 0 });
    return actors.get(id);
  };
  const base = '/api/llm/courses/:courseId/rubric-authoring';
  // The admin's platform authoring (llm-service P8) answers the same routes under
  // /admin/rubric-authoring, as the course "platform". Its confirmation is registered apart
  // (llm-calibration-api): it saves the institutional template and golden set.
  const adminBase = '/api/llm/admin/rubric-authoring';
  const asPlatform = (req, res, next) => {
    req.params.courseId = 'platform';
    next();
  };
  const platformOnly = /\/rubric-authoring\/(preflights|proposals|lock)/;
  const twice =
    method =>
    (path, ...handlers) => {
      if (!platformOnly.test(path)) server[method](path, ...handlers);
      if (path.startsWith(base) && !path.endsWith('/confirmations'))
        server[method](path.replace(base, adminBase), asPlatform, ...handlers);
    };
  const app = { get: twice('get'), post: twice('post') };

  /** Every endpoint 404s when the feature is off, like the real flag. */
  const on = handler =>
    route((req, res, state, actor) =>
      scenario === 'authoring-off'
        ? problem(res, 404, 'not_found', 'La autoría de rúbricas no está habilitada.')
        : handler(req, res, state, actor),
    );

  const userPrompt = (dimensions, caseCount) =>
    `Armá una rúbrica para evaluar conversaciones de alumnos de programación con el tutor.\nCriterios:\n${dimensions
      .map(item => `- ${item.name} (clave ${item.key}, peso ${item.weight} %)`)
      .join(
        '\n',
      )}\nPara cada criterio, proponé un nivel bajo, medio y alto con un ejemplo, y ${caseCount} conversaciones de ejemplo con su puntaje.`;

  /** The prompt saved with each rubric version of a course (the `user_prompt` of its confirmation). */
  const promptsOf = state => (state.detailedPrompts ??= new Map());

  // Last prompt saved with a version; a version without one answers 404 (the front reads that as
  // "none saved"). The platform has no such read yet.
  server.get(
    '/api/llm/courses/:courseId/rubrics/:versionId/detailed-prompt',
    on((req, res, state) => {
      const saved = promptsOf(state).get(req.params.versionId);
      if (!saved)
        return problem(
          res,
          404,
          'LLM_RESOURCE_NOT_FOUND',
          'La rúbrica no tiene un prompt guardado.',
        );
      return send(res, 200, {
        rubric_version_id: req.params.versionId,
        detailed_prompt: saved.text,
        origin: saved.origin,
        approved_at: saved.approvedAt,
      });
    }),
  );

  const caseCountOf = body => {
    const count = Number(body?.case_count ?? 3);
    return Number.isInteger(count) && count >= 3 && count <= 5 ? count : null;
  };

  /** The job as the contract shows it, its state derived from the clock. */
  function jobView(state, job, actor) {
    const elapsed = Date.now() - job.startedAt;
    const view = { id: job.id, attempts: job.attempts };
    if (elapsed < QUEUED_MS) return { ...view, status: 'QUEUED' };
    if (elapsed < JOB_MS) return { ...view, status: 'RUNNING' };
    if (!job.finished) {
      job.finished = true;
      const authoring = authoringOf(state, actor);
      if (authoring.active === job.id) authoring.active = null;
      if (job.kind === 'preflight' && !job.result.sufficient) {
        authoring.attempts += 1;
        if (authoring.attempts >= MAX_ATTEMPTS) authoring.blockedUntil = Date.now() + BLOCK_MS;
      }
      if (job.kind === 'preflight' && job.result.sufficient) authoring.attempts = 0;
    }
    if (job.failure) return { ...view, status: 'FAILED', failure_code: job.failure };
    return { ...view, status: 'COMPLETED', result: job.result };
  }

  /** 429 while the person is blocked, 409 while another request of theirs runs. */
  function gate(req, res, state, actor) {
    const authoring = authoringOf(state, actor);
    if (authoring.blockedUntil > Date.now()) {
      const retry = Math.ceil((authoring.blockedUntil - Date.now()) / 1000);
      res.set('Retry-After', String(retry));
      problem(res, 429, 'EVALUATION_AUTHORING_BLOCKED', 'Bloqueado por intentos insuficientes.', {
        retry_after: retry,
        blocked_until: new Date(authoring.blockedUntil).toISOString(),
      });
      return false;
    }
    if (authoring.active) {
      const job = authoring.jobs.get(authoring.active);
      if (job) jobView(state, job, actor);
      if (authoring.active) {
        problem(res, 409, 'AUTHORING_JOB_ACTIVE', 'Ya hay un pedido en curso.');
        return false;
      }
    }
    return true;
  }

  app.post(
    `${base}/prompt-previews`,
    on((req, res) => {
      const reason = dimensionsProblem(req.body?.dimensions);
      const count = caseCountOf(req.body);
      if (reason || !count) return problem(res, 422, 'validation_error', reason ?? 'case_count');
      return send(res, 200, {
        user_prompt: userPrompt(req.body.dimensions, count),
        template_version: 'rubric-user-prompt-v1',
        case_count: count,
      });
    }),
  );

  app.post(
    `${base}/external-templates`,
    on((req, res) => {
      const { dimensions, user_prompt: prompt } = req.body ?? {};
      const reason = dimensionsProblem(dimensions);
      const count = caseCountOf(req.body);
      if (reason || !count || !String(prompt ?? '').trim())
        return problem(res, 422, 'validation_error', reason ?? 'user_prompt');
      return send(res, 200, {
        schema_version: 1,
        instructions_text: instructions(
          prompt,
          count,
          dimensions.map(item => item.key),
        ),
        json_template: template(dimensions, count),
      });
    }),
  );

  app.post(
    `${base}/external-validations`,
    on((req, res) => {
      const { dimensions, pasted_text: pasted } = req.body ?? {};
      const reason = dimensionsProblem(dimensions);
      if (reason) return problem(res, 422, 'validation_error', reason);
      if (typeof pasted !== 'string' || pasted.length > 100_000)
        return problem(res, 422, 'validation_error', 'pasted_text');
      const parsed = parsePasted(pasted);
      if (!parsed)
        return send(res, 200, {
          valid: false,
          errors: [{ path: '', code: 'NOT_JSON', message: 'No hay JSON.' }],
        });
      const { errors, bundle } = validateBundle(parsed, dimensions);
      return send(res, 200, {
        valid: errors.length === 0,
        errors,
        ...(bundle ? { bundle: { ...bundle, provenance: { origin: 'EXTERNAL_AI' } } } : {}),
      });
    }),
  );

  const startJob = (state, actor, kind, result, failure = null) => {
    const authoring = authoringOf(state, actor);
    const job = { id: randomUUID(), kind, startedAt: Date.now(), attempts: 0, result, failure };
    authoring.jobs.set(job.id, job);
    authoring.active = job.id;
    return job;
  };

  app.post(
    `${base}/preflights`,
    on((req, res, state, actor) => {
      if (replay(req, res)) return;
      const { dimensions, user_prompt: prompt } = req.body ?? {};
      const reason = dimensionsProblem(dimensions);
      if (reason || !String(prompt ?? '').trim())
        return problem(res, 422, 'validation_error', reason ?? 'user_prompt');
      if (!gate(req, res, state, actor)) return;
      const text = normalize(prompt);
      const missing = dimensions
        .map(item => {
          if (!text.includes(normalize(item.name).trim()))
            return {
              dimension_key: item.key,
              reason:
                'El pedido no menciona este criterio. Agregalo al pedido o quitalo de la lista.',
            };
          if (String(item.description ?? '').trim().length < 40)
            return {
              dimension_key: item.key,
              reason:
                'No dice qué se observa en el alumno. Contá qué conducta esperás ver en la conversación.',
            };
          return null;
        })
        .filter(Boolean);
      const job = startJob(state, actor, 'preflight', {
        sufficient: missing.length === 0,
        missing,
        body: { prompt, dimensions },
      });
      const view = jobView(state, job, actor);
      remember(req, 202, view);
      return send(res, 202, view);
    }),
  );

  const readJob = kind =>
    on((req, res, state, actor) => {
      const job = authoringOf(state, actor).jobs.get(req.params.id);
      if (!job || job.kind !== kind) return problem(res, 404, 'not_found', 'No existe.');
      const view = jobView(state, job, actor);
      if (view.result?.body) {
        const { body: _body, ...result } = view.result;
        view.result = result;
      }
      return send(res, 200, view);
    });

  app.get(`${base}/preflights/:id`, readJob('preflight'));

  app.post(
    `${base}/proposals`,
    on((req, res, state, actor) => {
      if (replay(req, res)) return;
      const { dimensions, user_prompt: prompt, preflight_id: preflightId } = req.body ?? {};
      const count = caseCountOf(req.body);
      const reason = dimensionsProblem(dimensions);
      if (reason || !count) return problem(res, 422, 'validation_error', reason ?? 'case_count');
      const preflight = authoringOf(state, actor).jobs.get(preflightId);
      if (
        !preflight ||
        preflight.kind !== 'preflight' ||
        jobView(state, preflight, actor).status !== 'COMPLETED' ||
        !preflight.result.sufficient ||
        preflight.result.body.prompt !== prompt
      )
        return problem(res, 409, 'AUTHORING_PREFLIGHT_REQUIRED', 'Falta una validación previa.');
      if (!gate(req, res, state, actor)) return;
      const job = startJob(
        state,
        actor,
        'proposal',
        proposal(dimensions, count),
        scenario === 'authoring-fail' ? 'INVALID_MODEL_OUTPUT' : null,
      );
      const view = jobView(state, job, actor);
      remember(req, 202, view);
      return send(res, 202, view);
    }),
  );

  app.get(`${base}/proposals/:id`, readJob('proposal'));

  app.get(
    `${base}/lock`,
    on((req, res, state, actor) => {
      const authoring = authoringOf(state, actor);
      const blocked = authoring.blockedUntil > Date.now();
      if (!blocked && authoring.blockedUntil) {
        authoring.blockedUntil = 0;
        authoring.attempts = 0;
      }
      return send(res, 200, {
        blocked,
        ...(blocked ? { blocked_until: new Date(authoring.blockedUntil).toISOString() } : {}),
        attempts_used: authoring.attempts,
      });
    }),
  );

  app.post(
    `${base}/confirmations`,
    on((req, res, state, actor) => {
      if (replay(req, res)) return;
      const key = req.get('Idempotency-Key');
      if (!key) return problem(res, 400, 'validation_error', 'Falta Idempotency-Key.');
      const {
        origin,
        rubric_name: asked,
        user_prompt: prompt,
        bundle,
        base_rubric_version_id: baseId,
      } = req.body ?? {};
      if (!['AI_ASSISTED', 'EXTERNAL_AI', 'MANUAL'].includes(origin))
        return problem(res, 422, 'validation_error', 'origin');
      // Like llm-service (OpenAPI after PR 380): with a base the rubric keeps the family's name,
      // and MANUAL needs no prompt.
      const baseVersion = baseId ? (state.packs ?? []).find(item => item.id === baseId) : null;
      if (baseId && !baseVersion)
        return problem(res, 404, 'LLM_RESOURCE_NOT_FOUND', 'La rúbrica base no existe.');
      const name = baseVersion ? baseVersion.name : asked;
      if (!String(name ?? '').trim() || String(name).length > 160)
        return problem(res, 422, 'validation_error', 'rubric_name');
      if (origin !== 'MANUAL' && !String(prompt ?? '').trim())
        return problem(res, 422, 'validation_error', 'user_prompt');
      if (origin === 'AI_ASSISTED' && authoringOf(state, actor).blockedUntil > Date.now())
        return problem(res, 429, 'EVALUATION_AUTHORING_BLOCKED', 'Bloqueado.', {
          retry_after: 60,
        });
      const dimensions = (bundle?.dimensions ?? []).map(item => ({
        key: item.key,
        name: item.name,
        weight: item.weight,
        description: item.description,
      }));
      const reason = dimensionsProblem(dimensions);
      const { errors } = reason
        ? { errors: [{ path: 'dimensions', code: 'WEIGHTS_INVALID', message: reason }] }
        : validateBundle(bundle, dimensions);
      if (errors.length)
        return problem(res, 422, 'RUBRIC_BUNDLE_INVALID', 'El bundle no es válido.', { errors });
      if (scenario === 'no-model')
        return problem(
          res,
          409,
          'AUTHORING_CALIBRATION_UNAVAILABLE',
          'No hay un modelo listo para calibrar.',
        );
      // Like llm-service: the bundle and the model are checked before the name is looked up.
      if (
        !baseVersion &&
        (state.packs ?? []).some(
          item => item.name.toLowerCase() === String(name).trim().toLowerCase(),
        )
      )
        return problem(res, 409, 'LLM_RUBRIC_NAME_TAKEN', 'Ya hay una rúbrica con ese nombre.');
      const packs = (state.packs ??= []);
      const pack = {
        id: randomUUID(),
        family_id: baseVersion?.family_id ?? randomUUID(),
        version: baseVersion
          ? Math.max(
              ...(state.packs ?? [])
                .filter(item => item.family_id === baseVersion.family_id)
                .map(item => item.version),
            ) + 1
          : 1,
        name: String(name).trim(),
        state: 'PUBLISHED',
        revision: 1,
        dimensions: bundle.dimensions.map(item => ({
          key: item.key,
          label: item.name,
          criterion: item.description,
          weight: item.weight,
          anchors: Object.fromEntries(
            LEVELS.map(level => [
              level,
              {
                behavior: item.levels[level].behavior,
                example: item.levels[level].example,
                reference_score: item.levels[level].reference_score,
              },
            ]),
          ),
        })),
      };
      packs.push(pack);
      // What is saved is what was sent; a next version without a prompt inherits its base's.
      const sentPrompt = String(prompt ?? '').trim();
      const inherited = baseVersion ? promptsOf(state).get(baseVersion.id) : null;
      if (sentPrompt)
        promptsOf(state).set(pack.id, {
          text: sentPrompt,
          origin: origin === 'AI_ASSISTED' ? 'GENERATED' : 'EDITED',
          approvedAt: new Date().toISOString(),
        });
      else if (inherited) promptsOf(state).set(pack.id, inherited);
      const goldenSet = {
        id: randomUUID(),
        family_id: randomUUID(),
        name: `Casos · ${pack.name} · v${pack.version}`,
        version: 1,
        state: 'PUBLISHED',
        based_on_version_id: null,
        prepared_for_rubric_version_id: pack.id,
        prepared_dimension_keys: dimensions.map(item => item.key),
        created_at: new Date().toISOString(),
        cases: bundle.golden_cases.map((item, order) => ({
          id: randomUUID(),
          order,
          transcript: item.transcript.map((message, position) => ({ ...message, position })),
          reference_scores: item.reference_scores,
          score_justifications: item.score_justifications,
          challengeContext: null,
          metadata: { level_hint: item.level_hint },
          author: 'docente',
          review_state: 'REVIEWED',
        })),
      };
      state.goldenSets.push(goldenSet);
      const run = startCalibration(state, pack.id, goldenSet.id, req.body?.deployment_id ?? null);
      const body = {
        rubric_version_id: pack.id,
        golden_set_version_id: goldenSet.id,
        calibration_run_id: run.id,
        state: run.state,
        links: { calibration_run: `/api/llm/courses/${state.id}/calibrations/${run.id}` },
      };
      remember(req, 201, body);
      return send(res, 201, body);
    }),
  );
}
