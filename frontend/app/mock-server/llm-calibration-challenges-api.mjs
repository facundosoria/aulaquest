/**
 * Mock of `GET /api/llm/courses/:courseId/calibration/challenges` (llm-service, KD-c) and of the
 * Roadmap list that names the challenges (`GET /api/roadmap/courses/:courseId/challenges`), used
 * by the "Desafíos del curso" section of the calibration hub. Registered by `llm-calibration-api.mjs`.
 *
 * The llm contract is snake_case and carries no title: the front takes the names from Roadmap.
 * Four ways a challenge can be graded (inherits, own, frozen, own with a newer course calibration)
 * and one challenge Roadmap does not name. `copilot_session_active` is real: it follows the copilot
 * sessions of the calling teacher (see `registerCalibrationCopilotMock`).
 */

/** One challenge per case the panel has to show. `title: null` is a challenge Roadmap does not name. */
export const COURSE_CHALLENGES = [
  {
    challenge_id: 'reto-hereda',
    title: 'Calculadora de impuestos',
    governing: 'INHERITS',
    course_calibration_newer: false,
  },
  {
    challenge_id: 'reto-propio',
    title: 'Parser de logs',
    governing: 'OWN',
    calibration_run_id: '5f1c0f00-0000-4000-8000-000000000001',
    state: 'PASSED',
    course_calibration_newer: false,
  },
  {
    challenge_id: 'reto-congelado',
    title: 'Cajero automático',
    governing: 'FROZEN',
    calibration_run_id: '5f1c0f00-0000-4000-8000-000000000002',
    state: 'PASSED',
    frozen_at: '2026-10-20T14:30:00Z',
    course_calibration_newer: false,
  },
  {
    challenge_id: 'reto-curso-mas-nuevo',
    title: 'Cola de prioridad',
    governing: 'OWN',
    calibration_run_id: '5f1c0f00-0000-4000-8000-000000000003',
    state: 'PASSED',
    course_calibration_newer: true,
  },
  {
    challenge_id: 'reto-sin-titulo',
    title: null,
    governing: 'INHERITS',
    course_calibration_newer: false,
  },
];

/**
 * @param app the express app to register the routes on
 * @param options.requireSession answers the signed-in user, or sends 401 and returns null
 * @param options.hasActiveSession whether the user has an open copilot session for the challenge
 * @param options.problem sends an RFC 7807 answer
 */
export function registerCalibrationChallengesMock(
  app,
  { requireSession, hasActiveSession, problem },
) {
  app.get('/api/llm/courses/:courseId/calibration/challenges', (req, res) => {
    const user = requireSession(req, res);
    if (!user) return undefined;
    if (user.role !== 'ADMIN' && user.role !== 'PROFESSOR') {
      return problem(res, 403, 'forbidden', 'No tenés permiso para la calibración de este curso.');
    }
    const challenges = COURSE_CHALLENGES.map(({ title: _title, ...item }) => ({
      ...item,
      copilot_session_active: hasActiveSession(user.id, req.params.courseId, item.challenge_id),
    }));
    return res.json({ challenges });
  });

  // Roadmap names the challenges of the course (ApiResponse envelope, camelCase after the converter).
  app.get('/api/roadmap/courses/:courseId/challenges', (req, res) => {
    const user = requireSession(req, res);
    if (!user) return undefined;
    const data = COURSE_CHALLENGES.filter(item => item.title !== null).map(item => ({
      challenge_id: item.challenge_id,
      title: item.title,
    }));
    return res.json({ data });
  });
}
