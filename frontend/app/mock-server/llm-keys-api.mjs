/**
 * Mock of the llm-service providers and per-function models API (ADR-027), for local
 * development ONLY. Same shapes as `docs/contracts/llm-service.openapi.yaml` of tpi-llm, in
 * snake_case, and the same seed as the approved mockup: Groq, Anthropic, OpenAI and Local ONNX,
 * with the Tutor, Moderator, Evaluator and Embeddings assigned.
 *
 * Platform routes live under `/api/llm/admin/**` and `/api/llm/model-assignments/**`; course
 * routes under `/api/llm/courses/:courseId/**`; the teacher's own keys ("Mis claves") under
 * `/api/llm/me/**`. State is in memory and resets on restart.
 *
 * Rules the mock reproduces:
 * - a key that starts with `bad` is rejected by the "provider" (422, nothing stored);
 * - names and base URLs are unique per scope (409 `credential_duplicated` with `field`);
 * - a provider holds 3 registered models at most (409 `model_limit`);
 * - removing a provider or a model in use answers 409 `credential_in_use` with `usages`;
 * - `LLM_KEYS_MOCK_SCENARIO=vault-down` makes the Vault unreachable (status + 503 on writes);
 * - since 2026-10-21 a personal key ("Mis claves") is turned on per course only for the teacher's
 *   generator and the course tutor (`/personal-keys`); the course functions never list nor accept
 *   it, a teacher cannot change them (403; `LLM_KEYS_MOCK_SCENARIO=admin` lets the mock act as an
 *   ADMIN there) and the one-step `ai-setup` answers 422.
 */
import { randomUUID } from 'node:crypto';

/** Marker of the mock teacher's own keys and the user id it answers as their author. */
const MINE = 'me';
const MOCK_TEACHER = 'mock-teacher';
const MAX_MODELS = 3;

const PROTOCOLS = [
  {
    key: 'openai-compatible',
    display_name: 'OpenAI compatible',
    credential_fields: [
      { key: 'baseUrl', label: 'URL base', secret: false, required: true, hint: 'https://…/v1' },
      {
        key: 'sessionHeader',
        label: 'Header de sesión',
        secret: false,
        required: false,
        hint: 'Opcional. Ej.: x-opencode-session',
      },
      { key: 'apiKey', label: 'Clave de API', secret: true, required: true, hint: null },
    ],
  },
  {
    key: 'anthropic',
    display_name: 'Anthropic',
    credential_fields: [
      { key: 'apiKey', label: 'Clave de API', secret: true, required: true, hint: 'sk-ant-…' },
    ],
  },
  {
    key: 'gemini',
    display_name: 'Gemini',
    credential_fields: [
      { key: 'apiKey', label: 'Clave de API', secret: true, required: true, hint: 'AIza…' },
    ],
  },
  { key: 'onnx-local', display_name: 'Local ONNX', credential_fields: [] },
];

/**
 * What each destination "offers" on a connection test. Groq, OpenRouter and Gemini follow the fixed
 * lists of llm-service (OpenAPI 4.4.0); the third item is `recommended_for`.
 */
const GPT_OSS = [
  ['openai/gpt-oss-120b', 'chat', ['tutor', 'generator']],
  ['openai/gpt-oss-20b', 'chat', ['moderator']],
  ['qwen/qwen3.8-27b', 'chat', ['evaluator']],
];
// The chat moderation classifiers (OpenAPI 4.6.0): the safeguard of Groq is the recommended
// principal and omni-moderation of OpenAI the recommended backup.
const SAFEGUARD = ['openai/gpt-oss-safeguard-20b', 'moderation', ['social_moderation']];
const OMNI = ['omni-moderation-latest', 'moderation', ['social_moderation']];
const CATALOG = {
  'api.groq.com': [...GPT_OSS, SAFEGUARD],
  'api.openai.com': [
    ['gpt-4.1', 'chat'],
    ['gpt-4.1-mini', 'chat'],
    ['text-embedding-3-small', 'embedding'],
    OMNI,
  ],
  'openrouter.ai': GPT_OSS,
  anthropic: [
    ['claude-opus-5-5', 'chat'],
    ['claude-sonnet-5-5', 'chat'],
    ['claude-haiku-5-5', 'chat'],
  ],
  gemini: [['gemini-3.5-flash-lite', 'chat']],
  'onnx-local': [['all-MiniLM-L6-v2', 'embedding']],
};

/**
 * The shared mock middleware renames every request key to snake_case, map keys included
 * (`baseUrl` → `base_url`). The real service keeps the keys of `configuration` and `secrets` as
 * sent, so they are put back here.
 */
const camelMap = map =>
  Object.fromEntries(
    Object.entries(map ?? {}).map(([key, value]) => [
      key.replace(/_([a-z0-9])/g, (_, c) => c.toUpperCase()),
      value,
    ]),
  );

const mask = key => (key.length <= 8 ? '••••••••' : `${key.slice(0, 4)}••••${key.slice(-4)}`);
const hostOf = url => {
  try {
    return new URL(url).host;
  } catch {
    return url;
  }
};
const destinationOf = credential =>
  credential.configuration.baseUrl
    ? hostOf(credential.configuration.baseUrl)
    : credential.provider_key;
const catalogOf = credential =>
  (CATALOG[destinationOf(credential)] ?? [['modelo-propio', 'chat']]).map(
    ([model_id, kind, recommended_for]) => ({
      model_id,
      display_name: model_id,
      kind,
      // Like llm-service 4.4.0: only present when the model is recommended for some function.
      ...(recommended_for ? { recommended_for } : {}),
    }),
  );

function seed() {
  const credential = (
    id,
    provider_key,
    display_name,
    configuration,
    key,
    created_at,
    rotated_at,
    models,
  ) => ({
    id,
    provider_key,
    display_name,
    configuration,
    mask: key ? mask(key) : 'No necesita clave',
    secret: key,
    state: 'ACTIVE',
    created_at,
    rotated_at,
    course: null,
    models: models.map(([deploymentId, model_id, kind]) => ({ id: deploymentId, model_id, kind })),
  });
  return {
    credentials: [
      credential(
        'p1',
        'openai-compatible',
        'Groq',
        { baseUrl: 'https://api.groq.com/openai/v1' },
        'gsk_mockmockmocka91F',
        '2026-08-11T12:00:00Z',
        '2026-10-02T09:30:00Z',
        [
          ['d1', 'llama-3.3-70b-versatile', 'chat'],
          ['d2', 'meta-llama/llama-guard-4-12b', 'chat'],
        ],
      ),
      credential(
        'p2',
        'anthropic',
        'Anthropic',
        {},
        'sk-ant-mockmock7Qx2',
        '2026-09-03T10:00:00Z',
        null,
        [
          ['d3', 'claude-haiku-5-5', 'chat'],
          ['d4', 'claude-sonnet-5-5', 'chat'],
        ],
      ),
      credential(
        'p3',
        'openai-compatible',
        'OpenAI',
        { baseUrl: 'https://api.openai.com/v1' },
        'sk-proj-mockLw04',
        '2026-09-18T15:00:00Z',
        null,
        [['d5', 'gpt-4.1', 'chat']],
      ),
      credential('p4', 'onnx-local', 'Local ONNX', {}, null, '2026-08-11T12:00:00Z', null, [
        ['d6', 'all-MiniLM-L6-v2', 'embedding'],
      ]),
    ],
    global: {
      TUTOR: { principal: 'd1', backups: ['d3'] },
      MODERATOR: { principal: 'd2', backups: [] },
      EMBEDDING: { principal: 'd6', backups: [] },
    },
    evaluator: { active: 'd4', candidate: null },
    courses: {},
  };
}

export function registerLlmKeysMock(app, { requireSession }) {
  const scenario = process.env.LLM_KEYS_MOCK_SCENARIO ?? 'ok';
  const delayMs = Number(process.env.AI_MOCK_DELAY_MS ?? 400);
  const state = seed();
  const vaultUp = () => scenario !== 'vault-down';

  const send = (res, status, body) =>
    setTimeout(
      () => (body === undefined ? res.status(status).end() : res.status(status).json(body)),
      delayMs,
    );
  const problem = (res, status, error, detail, extra = {}) =>
    send(res, status, {
      type: `urn:tpi:llm:problem:${error}`,
      title: error,
      status,
      detail,
      error,
      request_id: randomUUID(),
      ...extra,
    });

  // "Mis claves" are stored with the `me` marker: the mock has a single teacher.
  const courseOf = req =>
    req.params.courseId ?? (req.originalUrl.startsWith('/api/llm/me/') ? MINE : null);
  const inScope = req => state.credentials.filter(c => c.course === courseOf(req));
  const find = req => inScope(req).find(c => c.id === req.params.id);
  const allDeployments = () =>
    state.credentials.flatMap(c => c.models.map(m => ({ ...m, credential: c })));
  const deployment = id => allDeployments().find(d => d.id === id);
  const courseState = courseId => (state.courses[courseId] ??= {});
  // Personal key activations per course: `generator` (the mock teacher's) and `tutor`.
  const personalState = courseId => ((state.personal ??= {})[courseId] ??= {});
  const dropPersonal = deploymentIds => {
    for (const course of Object.values(state.personal ?? {})) {
      for (const use of Object.keys(course)) {
        if (deploymentIds.includes(course[use].deployment)) delete course[use];
      }
    }
  };

  /** Who uses each model, platform-wide and in every course. */
  function usagesOf(credential) {
    const ids = new Set(credential.models.map(m => m.id));
    const rows = [];
    const add = (fn, assignment, course) => {
      if (!assignment) return;
      [assignment.principal, ...assignment.backups].forEach((id, index) => {
        if (ids.has(id)) {
          rows.push({
            function: fn,
            role: index === 0 ? 'principal' : `respaldo ${index}`,
            deployment_id: id,
            model_id: deployment(id).model_id,
            course_cohort_id: course,
          });
        }
      });
    };
    Object.entries(state.global).forEach(([fn, a]) => add(fn, a, null));
    if (ids.has(state.evaluator.active))
      add('EVALUATOR', { principal: state.evaluator.active, backups: [] }, null);
    if (ids.has(state.evaluator.candidate)) {
      rows.push({
        function: 'EVALUATOR',
        role: 'candidato',
        deployment_id: state.evaluator.candidate,
        model_id: deployment(state.evaluator.candidate).model_id,
        course_cohort_id: null,
      });
    }
    Object.entries(state.courses).forEach(([course, fns]) =>
      Object.entries(fns).forEach(([fn, a]) => add(fn, a, course)),
    );
    return rows;
  }

  /**
   * Approximate balance of a key (4.17.0): the last correction plus the top-ups after it, minus a
   * fixed usage, since this mock does not record calls.
   */
  const MOCK_CONSUMED_UNITS = 12500n;
  const units = amount => {
    const [whole, fraction = ''] = String(amount).split('.');
    return BigInt(whole) * 10000n + BigInt((fraction + '0000').slice(0, 4));
  };
  const usd = value => {
    const sign = value < 0n ? '-' : '';
    const abs = value < 0n ? -value : value;
    return `${sign}${abs / 10000n}.${String(abs % 10000n).padStart(4, '0')}`;
  };
  const fundsOf = c => {
    const movements = c.funds_movements ?? [];
    const lastSet = movements.map(m => m.kind).lastIndexOf('SET');
    const funded = movements
      .slice(Math.max(lastSet, 0))
      .reduce((total, m) => total + units(m.amount_usd), 0n);
    const consumed = movements.length ? MOCK_CONSUMED_UNITS : 0n;
    return {
      funded_usd: usd(funded),
      consumed_usd: usd(consumed),
      remaining_usd: usd(funded - consumed),
      since: lastSet >= 0 ? movements[lastSet].at : null,
      last_movement: movements.at(-1) ?? null,
    };
  };

  const card = c => ({
    id: c.id,
    provider_key: c.provider_key,
    display_name: c.display_name,
    configuration: c.configuration,
    mask: c.mask,
    state: c.state,
    created_at: c.created_at,
    rotated_at: c.rotated_at,
    models: c.models,
    usage: usagesOf(c),
    funds: fundsOf(c),
  });

  /** Loads the balance of a key and answers it as the consumption API does. */
  const loadFunds = (kind, findKey) => (req, res) => {
    const user = authorized(req, res);
    if (!user) return undefined;
    const credential = findKey(req);
    if (!credential) return problem(res, 404, 'not_found', 'La key no existe.');
    const amount = String(req.body?.amount_usd ?? '');
    if (!/^\d{1,8}(\.\d{1,4})?$/.test(amount)) {
      return problem(res, 422, 'invalid_amount', 'Monto inválido.');
    }
    if (kind === 'TOP_UP' && units(amount) === 0n) {
      return problem(res, 422, 'invalid_parameter', 'Una recarga tiene que ser mayor que cero.', {
        parameter: 'amount_usd',
      });
    }
    if (!String(req.body?.reason ?? '').trim()) {
      return problem(res, 422, 'invalid_parameter', 'Falta el motivo.', { parameter: 'reason' });
    }
    credential.funds_movements = [
      ...(credential.funds_movements ?? []),
      { kind, amount_usd: usd(units(amount)), by: user.id, at: new Date().toISOString() },
    ];
    return send(res, kind === 'TOP_UP' ? 201 : 200, {
      credential_id: credential.id,
      provider_key: credential.provider_key,
      display_name: credential.display_name,
      scope: credential.course ? 'COURSE' : 'GLOBAL',
      course_cohort_id: credential.course ?? null,
      ...fundsOf(credential),
    });
  };

  const authorized = (req, res) => {
    const user = requireSession(req, res);
    if (!user) return null;
    const role = user.role ?? '';
    const ok = courseOf(req) ? role === 'ADMIN' || role === 'PROFESSOR' : role === 'ADMIN';
    if (!ok) {
      problem(res, 403, 'forbidden', 'No tenés permiso para esta configuración.');
      return null;
    }
    return user;
  };
  const route = handler => (req, res) => {
    if (authorized(req, res)) handler(req, res);
  };

  /** 422 when the "provider" rejects the key, else the models it offers. */
  function tryConnection(res, provider_key, configuration, secrets) {
    const protocol = PROTOCOLS.find(p => p.key === provider_key);
    if (!protocol) {
      problem(res, 400, 'validation_error', 'Protocolo desconocido.');
      return null;
    }
    const key = secrets?.apiKey ?? '';
    if (protocol.credential_fields.some(f => f.secret) && (!key || key.startsWith('bad'))) {
      problem(res, 422, 'provider_rejected', 'El proveedor rechazó la clave.', {
        provider_code: 'PROVIDER_AUTHENTICATION_FAILED',
      });
      return null;
    }
    return catalogOf({ provider_key, configuration: configuration ?? {} });
  }

  function duplicated(req, res, name, baseUrl, exceptId) {
    const others = inScope(req).filter(c => c.id !== exceptId);
    if (others.some(c => c.display_name.toLowerCase() === name.trim().toLowerCase())) {
      problem(res, 409, 'credential_duplicated', 'Ya hay un proveedor con ese nombre.', {
        field: 'display_name',
      });
      return true;
    }
    const url = (baseUrl ?? '').replace(/\/+$/, '');
    if (url && others.some(c => (c.configuration.baseUrl ?? '').replace(/\/+$/, '') === url)) {
      problem(res, 409, 'credential_duplicated', 'Ya hay un proveedor con esa URL.', {
        field: 'baseUrl',
      });
      return true;
    }
    return false;
  }

  // The admin loads a global key through the consumption API; a course and a teacher, through
  // their own providers API.
  const byId = req => state.credentials.find(c => c.id === req.params.id && !c.course);
  app.put('/api/llm/admin/consumption/credentials/:id/funds', loadFunds('SET', byId));
  app.post('/api/llm/admin/consumption/credentials/:id/funds/top-ups', loadFunds('TOP_UP', byId));
  for (const base of ['/api/llm/courses/:courseId', '/api/llm/me']) {
    app.put(`${base}/provider-credentials/:id/funds`, loadFunds('SET', find));
    app.post(`${base}/provider-credentials/:id/funds/top-ups`, loadFunds('TOP_UP', find));
  }

  const scopes = ['/api/llm/admin', '/api/llm/courses/:courseId', '/api/llm/me'];
  for (const base of scopes) {
    app.get(
      `${base}/providers`,
      route((req, res) => send(res, 200, { items: PROTOCOLS })),
    );
    app.get(
      `${base}/secret-store/status`,
      route((req, res) => send(res, 200, { store: 'VAULT', reachable: vaultUp() })),
    );
    app.get(
      `${base}/provider-credentials`,
      route((req, res) => send(res, 200, { items: inScope(req).map(card) })),
    );

    app.post(
      `${base}/provider-credentials/connection-test`,
      route((req, res) => {
        const models = tryConnection(
          res,
          req.body.provider_key,
          camelMap(req.body.configuration),
          camelMap(req.body.secrets),
        );
        if (models) send(res, 200, { latency_ms: 180 + Math.floor(Math.random() * 300), models });
      }),
    );

    app.post(
      `${base}/provider-credentials`,
      route((req, res) => {
        const { provider_key, display_name } = req.body;
        const configuration = camelMap(req.body.configuration);
        const secrets = camelMap(req.body.secrets);
        if (!display_name?.trim()) return problem(res, 400, 'validation_error', 'Falta el nombre.');
        if (duplicated(req, res, display_name, configuration.baseUrl)) return undefined;
        if (!tryConnection(res, provider_key, configuration, secrets)) return undefined;
        if (secrets.apiKey && !vaultUp())
          return problem(res, 503, 'secret_store_unavailable', 'El vault no responde.');
        const created = {
          id: randomUUID(),
          provider_key,
          display_name: display_name.trim(),
          configuration,
          mask: secrets.apiKey ? mask(secrets.apiKey) : 'No necesita clave',
          secret: secrets.apiKey ?? null,
          state: 'ACTIVE',
          created_at: new Date().toISOString(),
          rotated_at: null,
          course: courseOf(req),
          models: [],
        };
        state.credentials.push(created);
        return send(res, 201, card(created));
      }),
    );

    app.post(
      `${base}/provider-credentials/:id/connection-test`,
      route((req, res) => {
        const credential = find(req);
        if (!credential) return problem(res, 404, 'not_found', 'El proveedor no existe.');
        return send(res, 200, {
          latency_ms: 150 + Math.floor(Math.random() * 250),
          models: catalogOf(credential),
        });
      }),
    );

    app.patch(
      `${base}/provider-credentials/:id`,
      route((req, res) => {
        const credential = find(req);
        if (!credential) return problem(res, 404, 'not_found', 'El proveedor no existe.');
        const name = req.body.display_name ?? credential.display_name;
        const configuration = req.body.configuration
          ? camelMap(req.body.configuration)
          : credential.configuration;
        if (duplicated(req, res, name, configuration.baseUrl, credential.id)) return undefined;
        credential.display_name = name.trim();
        credential.configuration = configuration;
        return send(res, 200, card(credential));
      }),
    );

    app.put(
      `${base}/provider-credentials/:id/secret`,
      route((req, res) => {
        const credential = find(req);
        if (!credential) return problem(res, 404, 'not_found', 'El proveedor no existe.');
        const key = camelMap(req.body.secrets).apiKey ?? '';
        if (!key || key.startsWith('bad')) {
          return problem(res, 422, 'provider_rejected', 'El proveedor rechazó la clave nueva.', {
            provider_code: 'PROVIDER_AUTHENTICATION_FAILED',
          });
        }
        if (!vaultUp())
          return problem(res, 503, 'secret_store_unavailable', 'El vault no responde.');
        credential.secret = key;
        credential.mask = mask(key);
        credential.rotated_at = new Date().toISOString();
        return send(res, 200, card(credential));
      }),
    );

    app.delete(
      `${base}/provider-credentials/:id`,
      route((req, res) => {
        const credential = find(req);
        if (!credential) return problem(res, 404, 'not_found', 'El proveedor ya no existe.');
        const usages = usagesOf(credential);
        if (usages.length) {
          return problem(res, 409, 'credential_in_use', 'Una función usa este proveedor.', {
            usages: usages.map(u => `${u.function} · ${u.role} · ${u.model_id}`),
          });
        }
        state.credentials = state.credentials.filter(c => c !== credential);
        dropPersonal(credential.models.map(m => m.id));
        return send(res, 200, { id: credential.id });
      }),
    );

    app.post(
      `${base}/provider-credentials/:id/models`,
      route((req, res) => {
        const credential = find(req);
        if (!credential) return problem(res, 404, 'not_found', 'El proveedor no existe.');
        const existing = credential.models.find(m => m.model_id === req.body.model_id);
        if (existing) return send(res, 200, existing);
        if (credential.models.length >= MAX_MODELS) {
          return problem(res, 409, 'model_limit', 'El proveedor ya tiene 3 modelos.');
        }
        const offered = catalogOf(credential).find(m => m.model_id === req.body.model_id);
        // Like llm-service: a chat model outside a fixed list is not registered.
        const fixedList = ['api.groq.com', 'openrouter.ai', 'gemini'].includes(
          destinationOf(credential),
        );
        const kind = req.body.kind ?? offered?.kind ?? 'chat';
        if (fixedList && kind === 'chat' && !offered) {
          return problem(
            res,
            400,
            'validation_error',
            `El modelo ${req.body.model_id} no está disponible en «${credential.display_name}».`,
          );
        }
        const model = {
          id: randomUUID(),
          model_id: req.body.model_id,
          kind,
        };
        credential.models.push(model);
        return send(res, 201, model);
      }),
    );

    app.delete(
      `${base}/model-deployments/:id`,
      route((req, res) => {
        const owner = inScope(req).find(c => c.models.some(m => m.id === req.params.id));
        if (!owner) return problem(res, 404, 'not_found', 'El modelo no existe.');
        if (usagesOf(owner).some(u => u.deployment_id === req.params.id)) {
          return problem(res, 409, 'credential_in_use', 'Una función usa este modelo.');
        }
        owner.models = owner.models.filter(m => m.id !== req.params.id);
        dropPersonal([req.params.id]);
        return send(res, 204);
      }),
    );
  }

  // Platform assignments.
  const single = fn => (req, res) => {
    const assignment = state.global[fn];
    // The Agent has no row of its own until an admin gives it one: it uses the Tutor's model.
    if (fn === 'AGENT' && !assignment && state.global.TUTOR) {
      return send(res, 200, {
        model_deployment_id: state.global.TUTOR.principal,
        inherited_from: 'TUTOR',
      });
    }
    if (!assignment)
      return problem(res, 409, 'not_assigned', 'La función no tiene modelo asignado.');
    return send(res, 200, { model_deployment_id: assignment.principal });
  };
  const putSingle = fn => (req, res) => {
    if (!deployment(req.body.model_deployment_id))
      return problem(res, 400, 'validation_error', 'Modelo desconocido.');
    state.global[fn] = { principal: req.body.model_deployment_id, backups: [] };
    return send(res, 200, { model_deployment_id: req.body.model_deployment_id });
  };
  // The Tutor and the Code agent chain a principal and backups. The Code agent has no seed and no
  // inheritance: without a chain its read answers 404 `LLM_MODEL_NOT_ASSIGNED` (disabled).
  for (const fn of ['TUTOR', 'CODE_AGENT']) {
    const path = `/api/llm/model-assignments/${fn.toLowerCase()}/candidates`;
    app.get(
      path,
      route((req, res) => {
        const a = state.global[fn];
        if (!a) {
          return problem(res, 404, 'model_not_assigned', 'La función no tiene modelo asignado.', {
            code: 'LLM_MODEL_NOT_ASSIGNED',
          });
        }
        send(res, 200, {
          function: fn,
          enabled: true,
          principal_model_deployment_id: a.principal,
          backups: a.backups.map((id, i) => ({ model_deployment_id: id, priority: i + 1 })),
        });
      }),
    );
    app.put(
      path,
      route((req, res) => {
        const ids = [
          req.body.principal_model_deployment_id,
          ...req.body.backups.map(b => b.model_deployment_id),
        ];
        const providers = ids.map(id => deployment(id)?.credential.id);
        if (providers.some(p => !p))
          return problem(res, 400, 'validation_error', 'Modelo desconocido.');
        if (new Set(providers).size !== providers.length) {
          return problem(
            res,
            400,
            'validation_error',
            'El principal y los respaldos tienen que ser de proveedores distintos.',
          );
        }
        state.global[fn] = { principal: ids[0], backups: ids.slice(1) };
        return send(res, 200, { function: fn, enabled: true, ...req.body });
      }),
    );
  }
  // Chat moderation (OpenAPI 4.6.0): a principal that decides and at most one backup, both
  // moderation classifiers of different kinds. Without an assignment the server configuration rules.
  // Safeguard (Groq) and omni-moderation (OpenAI) are the two kinds of classifier.
  const classifierOf = modelId => (modelId.includes('omni') ? 'omni' : 'safeguard');
  const moderationChain = () => {
    const a = state.global.SOCIAL_MODERATION;
    return (
      a && {
        function: 'SOCIAL_MODERATION',
        enabled: true,
        principal_model_deployment_id: a.principal,
        backups: a.backups.map((id, i) => ({ model_deployment_id: id, priority: i + 1 })),
      }
    );
  };
  app.get(
    '/api/llm/model-assignments/social_moderation/candidates',
    route((req, res) => {
      const chain = moderationChain();
      return chain
        ? send(res, 200, chain)
        : problem(res, 404, 'not_assigned', 'La moderación del chat no tiene asignación.');
    }),
  );
  app.put(
    '/api/llm/model-assignments/social_moderation/candidates',
    route((req, res) => {
      const ids = [
        req.body.principal_model_deployment_id,
        ...(req.body.backups ?? []).map(b => b.model_deployment_id),
      ];
      const found = ids.map(id => deployment(id));
      if (found.some(d => !d)) return problem(res, 400, 'validation_error', 'Modelo desconocido.');
      if (ids.length > 2 || found.some(d => d.kind !== 'moderation')) {
        return problem(
          res,
          422,
          'validation_error',
          'Solo se admiten clasificadores de moderación: un principal y, como mucho, un respaldo.',
        );
      }
      if (new Set(found.map(d => classifierOf(d.model_id))).size !== found.length) {
        return problem(
          res,
          422,
          'validation_error',
          'El principal y el respaldo tienen que ser de tipos distintos.',
        );
      }
      state.global.SOCIAL_MODERATION = { principal: ids[0], backups: ids.slice(1) };
      return send(res, 200, moderationChain());
    }),
  );
  for (const fn of [
    'MODERATOR',
    'PRACTICAL_GRADER',
    'GENERATOR',
    'AUTHORING',
    'OPEN_ANSWER_GRADER',
    'AGENT',
    'EMBEDDING',
  ]) {
    app.get(`/api/llm/model-assignments/${fn.toLowerCase()}`, route(single(fn)));
    app.put(`/api/llm/model-assignments/${fn.toLowerCase()}`, route(putSingle(fn)));
  }
  // Only the Agent goes back to inheriting the Tutor's model.
  app.delete(
    '/api/llm/model-assignments/agent',
    route((req, res) => {
      delete state.global.AGENT;
      return send(res, 204);
    }),
  );

  // Platform evaluator.
  const evaluatorView = id => {
    const d = id && deployment(id);
    return d
      ? {
          id: d.id,
          credential_id: d.credential.id,
          provider_key: d.credential.provider_key,
          credential_name: d.credential.display_name,
          model_id: d.model_id,
          state: id === state.evaluator.active ? 'ACTIVE' : 'CANDIDATE',
          created_at: d.credential.created_at,
        }
      : null;
  };
  // How many of the three evaluator places are taken (the principal counts as one). Start the mock
  // with MOCK_EVALUATOR_SLOTS=1, 2 or 3 to see the drawer with no candidate, one, or all taken.
  const takenPlaces = () => Math.min(3, Math.max(1, Number(process.env.MOCK_EVALUATOR_SLOTS) || 3));
  // Candidates with a card (the three slots), as /admin/evaluator-models lists them.
  state.evaluator.slots ??= {};
  const placeDeployments = () => {
    const chat = allDeployments().filter(d => d.kind !== 'moderation' && d.kind !== 'embedding');
    const inUse = chat.filter(d => d.id === state.evaluator.active);
    return [...inUse, ...chat.filter(d => d.id !== state.evaluator.active)].slice(0, takenPlaces());
  };
  const candidateView = (d, slot) => ({
    ...evaluatorView(d.id),
    candidate_slot: slot,
    chat_verified_at: state.evaluator.chatVerified?.[d.id] ?? null,
  });
  app.get(
    '/api/llm/admin/evaluator-models',
    route((req, res) =>
      send(res, 200, {
        items: placeDeployments().map((d, index) => candidateView(d, index + 1)),
      }),
    ),
  );
  // The candidates a calibration can run with, in the order the list shows them. The calibration
  // mock reads them through `app.locals` to refuse a model that is not one (422).
  const candidateDeployments = () => placeDeployments();
  app.locals.evaluatorCandidateIds = () => candidateDeployments().map(d => d.id);
  // What a course can calibrate with (llm-service B1): the model assigned to the course first, then
  // the one in use on the platform, then the candidates, each with its `source`; and the default
  // (the course's evaluator when it has one, else the platform's calibration target, else the
  // evaluator in use). `MOCK_LEGACY_CALIBRATION_MODELS=1` answers like the older back, which lists
  // only the candidates (the course's model then travels as the default only).
  const legacyModels = () => process.env.MOCK_LEGACY_CALIBRATION_MODELS === '1';
  const calibrationModelItems = courseId => {
    const candidates = candidateDeployments();
    const view = (d, source, index) => ({
      id: d.id,
      provider_key: d.credential.provider_key,
      credential_name: d.credential.display_name,
      model_id: d.model_id,
      candidate_slot: index >= 0 ? index + 1 : null,
      ...(legacyModels() ? {} : { source }),
    });
    if (legacyModels()) return candidates.map((d, index) => view(d, 'CANDIDATE', index));
    const own = deployment(courseState(courseId).EVALUATOR?.principal);
    const active = deployment(state.evaluator.active);
    const listed = [];
    for (const [d, source] of [
      [own, 'COURSE_ASSIGNED'],
      [active, 'PLATFORM_ACTIVE'],
    ]) {
      if (d && !listed.some(item => item.id === d.id)) {
        listed.push(
          view(
            d,
            source,
            candidates.findIndex(c => c.id === d.id),
          ),
        );
      }
    }
    for (const d of candidates) {
      if (!listed.some(item => item.id === d.id)) {
        listed.push(view(d, 'CANDIDATE', candidates.indexOf(d)));
      }
    }
    return listed;
  };
  app.locals.calibrationModelIds = courseId => calibrationModelItems(courseId).map(d => d.id);
  app.get(
    '/api/llm/courses/:courseId/calibration-models',
    route((req, res) => {
      const items = calibrationModelItems(req.params.courseId);
      const own = courseState(req.params.courseId).EVALUATOR?.principal;
      const wanted = own ?? state.evaluator.candidate ?? state.evaluator.active ?? null;
      return send(res, 200, { default_deployment_id: wanted, items });
    }),
  );
  app.post(
    '/api/llm/admin/evaluator-models/:id/chat',
    route((req, res) => {
      const d = deployment(req.params.id);
      if (!d) return problem(res, 404, 'not_found', 'El modelo no existe.');
      const message = String(req.body?.message ?? '').trim();
      if (!message) return problem(res, 400, 'validation_error', 'Escribí un mensaje.');
      (state.evaluator.chatVerified ??= {})[d.id] = new Date().toISOString();
      return send(res, 200, {
        text: `Respuesta de prueba de ${d.model_id}: recibí "${message.slice(0, 60)}".`,
        input_tokens: Math.max(1, Math.round(message.length / 4)),
        output_tokens: 24,
      });
    }),
  );
  app.get(
    '/api/llm/admin/evaluator-models/active',
    route((req, res) => {
      const index = placeDeployments().findIndex(d => d.id === state.evaluator.active);
      const view = evaluatorView(state.evaluator.active);
      return send(res, 200, view && index >= 0 ? { ...view, candidate_slot: index + 1 } : view);
    }),
  );
  app.get(
    '/api/llm/admin/evaluator-models/calibration-target',
    route((req, res) => send(res, 200, evaluatorView(state.evaluator.candidate))),
  );
  app.post(
    '/api/llm/admin/evaluator-models/:id/select-for-calibration',
    route((req, res) => {
      if (!deployment(req.params.id)) return problem(res, 404, 'not_found', 'El modelo no existe.');
      state.evaluator.candidate = req.params.id;
      return send(res, 200, evaluatorView(req.params.id));
    }),
  );
  app.delete(
    '/api/llm/admin/evaluator-models/:id',
    route((req, res) => {
      if (state.evaluator.candidate === req.params.id) state.evaluator.candidate = null;
      send(res, 204);
    }),
  );
  app.get(
    '/api/llm/admin/course-model-overrides',
    route((req, res) =>
      send(res, 200, {
        items: Object.entries(state.courses).flatMap(([course, fns]) =>
          Object.entries(fns).map(([fn, a]) => ({
            function: fn,
            course_cohort_id: course,
            activation_state: a.activation_state,
          })),
        ),
      }),
    ),
  );

  // Course assignments.
  const FUNCTIONS = [
    'TUTOR',
    'CODE_AGENT',
    'MODERATOR',
    'EVALUATOR',
    'PRACTICAL_GRADER',
    'AUTHORING',
    'EMBEDDING',
  ];
  const courseView = (courseId, fn) => {
    const own = courseState(courseId)[fn];
    const inherited =
      fn === 'EVALUATOR' ? { principal: state.evaluator.active, backups: [] } : state.global[fn];
    const a = own ?? inherited ?? { principal: null, backups: [] };
    return {
      function: fn,
      source: own ? 'COURSE' : 'GLOBAL',
      principal_model_deployment_id: a.principal,
      backups: a.backups.map((id, i) => ({ model_deployment_id: id, priority: i + 1 })),
      activation_state: own?.activation_state ?? 'ACTIVE',
      assigned_by_user_id: own ? MOCK_TEACHER : null,
      assigned_at: own?.assigned_at ?? null,
    };
  };
  app.get(
    '/api/llm/courses/:courseId/model-deployments',
    route((req, res) =>
      send(res, 200, {
        items: allDeployments()
          .filter(d => d.credential.course === null || d.credential.course === req.params.courseId)
          .map(d => ({
            id: d.id,
            provider: d.credential.provider_key,
            model_id: d.model_id,
            model_version: null,
            state: 'ENABLED',
            kind: d.kind ?? 'chat',
            credential_id: d.credential.id,
            credential_name: d.credential.display_name,
            credential_scope: d.credential.course === null ? 'GLOBAL' : 'COURSE',
            mine: false,
          })),
      }),
    ),
  );
  app.get(
    '/api/llm/courses/:courseId/model-assignments',
    route((req, res) =>
      send(res, 200, { items: FUNCTIONS.map(fn => courseView(req.params.courseId, fn)) }),
    ),
  );
  const adminOnly = res =>
    problem(res, 403, 'forbidden', 'Solo un ADMIN cambia la IA de la plataforma en un curso');
  app.put(
    '/api/llm/courses/:courseId/model-assignments/:fn',
    route((req, res) => {
      // The mock answers as a teacher: since 2026-10-21 only an ADMIN changes these.
      if (scenario !== 'admin') return adminOnly(res);
      const fn = req.params.fn.toUpperCase();
      const backups = (req.body.backups ?? []).map(b => b.model_deployment_id);
      if (fn !== 'TUTOR' && fn !== 'CODE_AGENT' && backups.length)
        return problem(
          res,
          400,
          'validation_error',
          'Solo el tutor y el agente de código admiten respaldos.',
        );
      courseState(req.params.courseId)[fn] = {
        principal: req.body.principal_model_deployment_id,
        backups,
        activation_state: fn === 'EVALUATOR' ? 'PENDING_CALIBRATION' : 'ACTIVE',
        assigned_at: new Date().toISOString(),
      };
      return send(res, 200, courseView(req.params.courseId, fn));
    }),
  );
  // "Usar en este curso" is deprecated (2026-10-21): it answers 422 without changing anything.
  app.post(
    '/api/llm/courses/:courseId/ai-setup',
    route((req, res) =>
      problem(
        res,
        422,
        'validation_error',
        'El paso único ya no existe: las funciones del curso usan la IA de la plataforma y tu key personal se activa en "Tu key en este curso"',
      ),
    ),
  );

  // "Tu key en este curso": the generator is the mock teacher's; the tutor is one per course.
  const PERSONAL_USES = ['generator', 'tutor'];
  const activationView = (use, a) => {
    const d = deployment(a.deployment);
    const mine = a.owner === MOCK_TEACHER;
    const usable = !!d && d.credential.state === 'ACTIVE';
    return {
      function: use,
      owner_user_id: a.owner,
      mine,
      status: usable ? 'ACTIVE' : 'UNAVAILABLE',
      ...(mine && d
        ? {
            model: {
              model_deployment_id: d.id,
              model_id: d.model_id,
              credential_id: d.credential.id,
              credential_name: d.credential.display_name,
            },
          }
        : {}),
      updated_at: a.updated_at,
    };
  };
  app.get(
    '/api/llm/courses/:courseId/personal-keys',
    route((req, res) => {
      const course = personalState(req.params.courseId);
      send(res, 200, {
        items: PERSONAL_USES.filter(use => course[use]).map(use =>
          activationView(use, course[use]),
        ),
      });
    }),
  );
  app.put(
    '/api/llm/courses/:courseId/personal-keys/:use',
    route((req, res) => {
      const use = req.params.use;
      if (!PERSONAL_USES.includes(use))
        return problem(
          res,
          422,
          'validation_error',
          `La key personal solo se usa para el generador y el tutor: ${use}`,
        );
      const d = deployment(req.body.model_deployment_id);
      if (!d) return problem(res, 422, 'validation_error', 'El modelo no existe');
      if (d.credential.course !== MINE)
        return problem(
          res,
          422,
          'validation_error',
          'Elegí un modelo de una de tus keys personales',
        );
      if ((d.kind ?? 'chat') === 'embedding')
        return problem(res, 422, 'validation_error', 'Esta función necesita un modelo de chat');
      const activation = {
        owner: MOCK_TEACHER,
        deployment: d.id,
        updated_at: new Date().toISOString(),
      };
      personalState(req.params.courseId)[use] = activation;
      return send(res, 200, activationView(use, activation));
    }),
  );
  app.delete(
    '/api/llm/courses/:courseId/personal-keys/:use',
    route((req, res) => {
      delete personalState(req.params.courseId)[req.params.use];
      send(res, 204);
    }),
  );
  // @agente in the course channel and forums (2026-10-22): off by default per course.
  const agentView = courseId =>
    (state.agent ??= {})[courseId] ?? { enabled: false, updated_at: null, updated_by: null };
  app.get(
    '/api/llm/courses/:courseId/agent',
    route((req, res) => send(res, 200, agentView(req.params.courseId))),
  );
  app.put(
    '/api/llm/courses/:courseId/agent',
    route((req, res) => {
      if (typeof req.body?.enabled !== 'boolean')
        return problem(res, 400, 'validation_error', 'enabled es obligatorio');
      (state.agent ??= {})[req.params.courseId] = {
        enabled: req.body.enabled,
        updated_at: new Date().toISOString(),
        updated_by: MOCK_TEACHER,
      };
      return send(res, 200, agentView(req.params.courseId));
    }),
  );
  app.delete(
    '/api/llm/courses/:courseId/model-assignments/:fn',
    route((req, res) => {
      if (scenario !== 'admin') return adminOnly(res);
      const fn = req.params.fn.toUpperCase();
      delete courseState(req.params.courseId)[fn];
      send(res, 200, courseView(req.params.courseId, fn));
    }),
  );

  console.log(`[llm-keys mock] providers and models ready (scenario: ${scenario})`);
}
