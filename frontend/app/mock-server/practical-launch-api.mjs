/** Local-only launch fixtures. No image is published and no desktop session is created. */

/** How long the fake Motor takes to create an attempt (the real one takes about 10 s). */
export const SLOW_START_MS = 2500;
/** How long a `demo-provisioning` repository stays PROVISIONING after it is first read. */
export const PROVISIONING_MS = 6000;

/**
 * Challenge ids that exercise the start flow, and the attempt each one opens:
 * - `demo-early`: the pending attempt is returned at once (activation contract revision 1).
 * - `demo-slow`: slow start, repository PROVISIONING for 6 s and then READY.
 * - `demo-slow-failed`: slow start, repository FAILED (technical abort with pending cleanup).
 * - `demo-slow-no-fields`: slow start, session status without `workspace_status` (tolerance of a backend that does not send it).
 * - `demo-exhausted`: 409 attempts exhausted. `demo-unavailable`: 503.
 * Any other challenge id behaves like `demo-slow-no-fields`.
 */
const ATTEMPT_OF_CHALLENGE = {
  'demo-slow': 'demo-provisioning',
  'demo-slow-failed': 'demo-failed',
  'demo-slow-no-fields': 'demo-launch',
  'demo-bug-hunting': 'demo-bug-hunting-student',
  'demo-code-completion': 'demo-code-completion-student',
};

export function registerPracticalLaunchMock(app, requireSession) {
  const base = '/api/practical-challenge';
  const firstRead = new Map();
  const inlineAnswers = new Map();
  const inlineIds = ['demo-bug-hunting-student', 'demo-code-completion-student'];
  const isCorrect = (id, answer) =>
    id === 'demo-code-completion-student'
      ? answer.blanks['blank-1'] === 'a + b'
      : answer.bug_ranges.some(range => range.from <= 5 && range.to >= 5);
  for (const prefix of [base, '/api/engine-challenge', '/api/roadmap']) {
    app.use(prefix, (req, res, next) => {
      if (requireSession(req, res)) next();
    });
  }
  app.get('/api/roadmap/courses/:courseId/nodes/:nodeId/eligibility', (req, res) => {
    res.json({
      data: {
        eligible: true,
        reason: null,
        challenge_id: null, // the node's own challenge id is used
        attempt_type: 'NORMAL',
      },
      success: true,
      timestamp: new Date().toISOString(),
    });
  });
  app.post('/api/engine-challenge/challenges/:id/intentos', (req, res) => {
    const challengeId = req.params.id;
    if (challengeId === 'demo-early') {
      // The async opening: the persisted attempt is returned before the repository is ready.
      firstRead.delete('demo-provisioning');
      return res.status(201).json({
        attempt_id: 'demo-provisioning',
        challenge_id: challengeId,
        status: 'PROVISIONING',
        provisioning_phase: 'PREPARING_WORKSPACE',
        started_at: null,
        expires_at: null,
        reserved_items: [],
      });
    }
    if (challengeId === 'demo-exhausted' || challengeId === 'demo-unavailable') {
      const exhausted = challengeId === 'demo-exhausted';
      return setTimeout(
        () =>
          res.status(exhausted ? 409 : 503).json({
            type: `https://tpi.utn.frc/errors/${exhausted ? 'attempts-exhausted' : 'service-unavailable'}`,
            title: exhausted ? 'Attempts exhausted' : 'Service unavailable',
            status: exhausted ? 409 : 503,
          }),
        1000,
      );
    }
    const attemptId = ATTEMPT_OF_CHALLENGE[challengeId] ?? 'demo-launch';
    // A new start restarts the provisioning clock of the attempt.
    firstRead.delete(attemptId);
    setTimeout(
      () =>
        res.status(201).json({
          attempt_id: attemptId,
          challenge_id: challengeId,
          status: 'STARTED',
        }),
      SLOW_START_MS,
    );
  });
  // Motor's lifecycle read, used only for the technical compensation of an aborted attempt.
  app.get('/api/engine-challenge/challenges/:challengeId/intentos/:attemptId', (req, res) => {
    const attemptId = req.params.attemptId;
    const phase =
      attemptId === 'demo-failed'
        ? 'COMPENSATION_PENDING'
        : attemptId === 'demo-aborted-confirmed'
          ? 'COMPENSATION_CONFIRMED'
          : attemptId === 'demo-aborted-preserved'
            ? 'COMPENSATION_REJECTED'
            : 'COMPENSATION_NOT_REQUIRED';
    res.json({
      attempt_id: attemptId,
      status: attemptId.startsWith('demo-') ? 'FAILED' : 'STARTED',
      provisioning_phase: phase,
      started_at: null,
      expires_at: null,
    });
  });
  // The attempt route probes inline support before rendering the desktop launch page.
  app.get(`${base}/attempts/:id/inline`, (req, res) => {
    if (req.params.id === 'demo-code-completion-student') {
      const saved = inlineAnswers.get(req.params.id);
      return res.json({
        attempt_id: req.params.id,
        challenge_id: 'demo-code-completion',
        challenge_type: 'CODE_COMPLETION',
        title: 'Completa la suma de enteros',
        statement: 'Completa el codigo para devolver la suma de dos enteros.',
        source:
          'package ar.edu.utn;\n\npublic class Main {\n    public static int sum(int a, int b) {\n        return [[1]];\n    }\n}',
        line_count: 7,
        blanks: [
          { blank_id: 'blank-1', number: 1, kind: 'OPTIONS', options: ['a + b', 'a - b', 'a * b'] },
        ],
        answer: saved?.answer ?? { bug_ranges: [], blanks: {} },
        revision: saved?.revision ?? 0,
        saved_at: saved?.savedAt ?? null,
        status: saved?.submittedAt ? 'SUBMITTED' : 'IN_PROGRESS',
        deadline: null,
        submitted_at: saved?.submittedAt ?? null,
      });
    }
    if (req.params.id === 'demo-bug-hunting-student') {
      const saved = inlineAnswers.get(req.params.id);
      return res.json({
        attempt_id: req.params.id,
        challenge_id: 'demo-bug-hunting',
        challenge_type: 'BUG_HUNTING',
        title: 'Encuentra el bug: suma de enteros',
        statement: 'Identificá la línea que impide calcular correctamente la suma de dos enteros.',
        source:
          'package ar.edu.utn;\n\npublic class Main {\n    public static int sum(int a, int b) {\n        return a - b;\n    }\n}',
        line_count: 7,
        blanks: [],
        answer: saved?.answer ?? { bug_ranges: [], blanks: {} },
        revision: saved?.revision ?? 0,
        saved_at: saved?.savedAt ?? null,
        status: saved?.submittedAt ? 'SUBMITTED' : 'IN_PROGRESS',
        deadline: null,
        submitted_at: saved?.submittedAt ?? null,
      });
    }
    res.status(409).json({
      type: 'https://tpi.utn.frc/errors/not-inline-attempt',
      title: 'This attempt uses the desktop app',
      status: 409,
    });
  });
  app.put(`${base}/attempts/:id/answer`, (req, res) => {
    if (!inlineIds.includes(req.params.id)) return res.sendStatus(404);
    const revision = Number(req.body?.revision ?? 0);
    const current = inlineAnswers.get(req.params.id);
    if (current?.submittedAt)
      return res.status(409).json({ status: 409, title: 'Attempt submitted' });
    if (revision !== (current?.revision ?? 0)) {
      return res.status(409).json({ status: 409, title: 'Revision conflict' });
    }
    const savedAt = new Date().toISOString();
    inlineAnswers.set(req.params.id, {
      answer: { bug_ranges: req.body?.bug_ranges ?? [], blanks: req.body?.blanks ?? {} },
      revision: revision + 1,
      savedAt,
      submittedAt: null,
    });
    res.json({ revision: revision + 1, saved_at: savedAt });
  });
  app.post(`${base}/attempts/:id/answer/submit`, (req, res) => {
    if (!inlineIds.includes(req.params.id)) return res.sendStatus(404);
    const current = inlineAnswers.get(req.params.id) ?? {
      answer: { bug_ranges: [], blanks: {} },
      revision: 0,
      savedAt: null,
    };
    const submittedAt = current.submittedAt ?? new Date().toISOString();
    inlineAnswers.set(req.params.id, { ...current, submittedAt });
    res.json({
      attempt_id: req.params.id,
      status: 'GRADED',
      quality: isCorrect(req.params.id, current.answer) ? 100 : 0,
      submitted_at: submittedAt,
      items: [
        {
          item_id: req.params.id === 'demo-code-completion-student' ? 'blank-1' : 'bugs',
          correct: isCorrect(req.params.id, current.answer),
        },
      ],
    });
  });
  app.get(`${base}/attempts/:id/inline/result`, (req, res) => {
    const current = inlineAnswers.get(req.params.id);
    if (!inlineIds.includes(req.params.id) || !current?.submittedAt) return res.sendStatus(404);
    const correct = isCorrect(req.params.id, current.answer);
    res.json({
      attempt_id: req.params.id,
      status: 'GRADED',
      quality: correct ? 100 : 0,
      submitted_at: current.submittedAt,
      items: [
        { item_id: req.params.id === 'demo-code-completion-student' ? 'blank-1' : 'bugs', correct },
      ],
    });
  });
  app.get(`${base}/attempts/:id`, (req, res) => {
    res.json({
      id: req.params.id,
      practicalChallengeId: 'demo-challenge',
      challengeTitle: 'Práctica de colecciones · Demo local',
      statement:
        'Implementá una lista de tareas en Java. Agregá, completá y filtrá tareas, y verificá el comportamiento con los tests del proyecto.',
      status: 'STARTED',
      challengeRepositoryUrl: null,
      challengeVersionCommitSha: null,
      creationDatetime: new Date().toISOString(),
    });
  });
  app.get(`${base}/challenges/:id`, (req, res, next) => {
    if (
      process.env.PRACTICAL_AUTHORING_MOCK === '1' &&
      ['demo-bug-hunting', 'demo-code-completion'].includes(req.params.id)
    ) {
      return next();
    }
    res.json({
      id: req.params.id,
      title: 'Práctica de colecciones · Demo local',
      statement:
        'Implementá una lista de tareas en Java. Agregá, completá y filtrá tareas, y verificá el comportamiento con los tests del proyecto.',
      language: 'JAVA',
      difficulty: 'BASIC',
      type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
    });
  });
  app.get(`${base}/assessment/attempts/:id/session-status`, (req, res) => {
    const connected = req.params.id === 'demo-connected';
    const closed = req.params.id === 'demo-closed';
    res.json({
      session: closed ? 'ENDED' : connected ? 'ACTIVE' : 'NONE',
      connection: connected ? 'ONLINE' : null,
      closeReason: closed ? 'SUBMIT' : null,
      closedAt: closed ? new Date().toISOString() : null,
      ...lifecycleFields(req.params.id, firstRead),
    });
  });
  app.post(`${base}/assessment/attempts/:id/pairing-codes`, (req, res) => {
    if (req.params.id === 'demo-error') {
      return res.status(503).json({ type: 'about:blank', title: 'Mock unavailable', status: 503 });
    }
    const code = '7KQX-M2XP';
    // Fictional host: the short commands exist to preview the screen and must not be executed.
    const shortCommands =
      req.params.id === 'demo-no-short'
        ? {}
        : {
            windows_launch_command: `irm 'https://preview.invalid/launch.ps1?code=${code}' | iex`,
            unix_launch_command: `curl -fsSL 'https://preview.invalid/launch.sh?code=${code}' | sh`,
          };
    res.json({
      code,
      expiresAt: new Date(
        Date.now() + (req.params.id === 'demo-expired' ? 5000 : 300000),
      ).toISOString(),
      launchUri: `tpi-assessment://pair?code=${code}`,
      desktopImageRef: `ghcr.io/example/tpi-preview@sha256:${'a'.repeat(64)}`,
      ...shortCommands,
    });
  });
}

/**
 * Student session-status fields of the async activation contract. Only the demo attempts report
 * them, so every other attempt answers exactly as before the fields existed:
 * - `demo-provisioning`: PROVISIONING for 6 s after it is first read, then READY, activation PENDING.
 * - `demo-failed`: FAILED, technically aborted by the 120 s preparation limit, cleanup PENDING.
 * - `demo-ready-waiting`: READY, activation PENDING, no desktop connected yet.
 * - `demo-connected`: READY and ACTIVE, with the authoritative deadline.
 * - `demo-aborted-preserved` / `demo-aborted-confirmed`: terminal cleanup outcomes.
 * - `demo-null`: an explicit `null` workspace status.
 */
function lifecycleFields(attemptId, firstRead) {
  if (attemptId === 'demo-null') return { workspace_status: null };
  if (attemptId === 'demo-failed') {
    return {
      workspace_status: 'FAILED',
      ...activation({ state: 'ABORTED', cleanup: 'PENDING' }),
      technical_aborted_at: new Date().toISOString(),
      technical_abort_reason: 'PREPARATION_TIMEOUT',
    };
  }
  if (attemptId === 'demo-ready-waiting') {
    return {
      workspace_status: 'READY',
      workspace_ready_at: new Date(Date.now() - 3_000).toISOString(),
      ...activation({ state: 'PENDING', preparing: false }),
    };
  }
  if (attemptId === 'demo-connected') {
    const activatedAt = new Date(Date.now() - 60_000).toISOString();
    const deadline = new Date(Date.now() + 3_600_000).toISOString();
    return {
      workspace_status: 'READY',
      workspace_ready_at: activatedAt,
      deadline,
      ...activation({ state: 'ACTIVE', activatedAt, deadline }),
    };
  }
  if (attemptId === 'demo-aborted-preserved' || attemptId === 'demo-aborted-confirmed') {
    return {
      workspace_status: 'FAILED',
      ...activation({
        state: 'ABORTED',
        cleanup: attemptId === 'demo-aborted-preserved' ? 'PRESERVED' : 'CONFIRMED',
      }),
      technical_aborted_at: new Date().toISOString(),
      technical_abort_reason: 'PROVIDER_TERMINAL_FAILURE',
    };
  }
  if (attemptId !== 'demo-provisioning') return {};
  if (!firstRead.has(attemptId)) firstRead.set(attemptId, Date.now());
  const provisioning = Date.now() - firstRead.get(attemptId) < PROVISIONING_MS;
  return {
    workspace_status: provisioning ? 'PROVISIONING' : 'READY',
    ...(provisioning ? {} : { workspace_ready_at: new Date().toISOString() }),
    ...activation({ state: 'PENDING', preparing: provisioning }),
  };
}

/** Activation fields of a demo attempt, always with the contract delimiter fields. */
function activation({
  state,
  cleanup = 'NOT_REQUIRED',
  activatedAt = null,
  deadline = null,
  preparing = false,
}) {
  const preparingDeadline =
    state === 'PENDING' && preparing ? new Date(Date.now() + 120_000).toISOString() : null;
  return {
    activation_supported: true,
    activation_required: true,
    activation_state: state,
    activated_at: activatedAt,
    activation_deadline: deadline,
    preparation_deadline_at: preparingDeadline,
    technical_deadline_at: preparingDeadline,
    cleanup_state: cleanup,
    cleanup_reason: null,
  };
}
