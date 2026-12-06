/**
 * Mock of the evaluator change notice of llm-service (OpenAPI 4.57.0): the admin changed the
 * platform evaluator and the course decides whether to keep its model or switch and calibrate.
 * One notice, on the demo cohort `calibration-demo`: the course keeps `claude-sonnet-5-5` (d4) and
 * is offered `gpt-4.1` (d5), the deployments of `llm-keys-api.mjs`. In memory, snake_case like the
 * real service; once answered, GET is a 204 and POST a 404 until the server restarts.
 *
 * Read only: the admin opens the course as PROFESSOR_READ_ONLY (see `course-cohort-mock-api.mjs`),
 * so their decision is a 403.
 *
 * Scenarios (`LLM_EVALUATOR_NOTICE_MOCK_SCENARIO`):
 * - `ok` (default): KEEP and SWITCH close the notice with a 200.
 * - `not-activatable`: SWITCH answers 409 LLM_CANDIDATE_NOT_ACTIVATABLE and closes the notice.
 */
import { randomUUID } from 'node:crypto';

const DEMO_COURSE_ID = 'calibration-demo';

const seed = () => ({
  kept_deployment_id: 'd4',
  kept_model: 'claude-sonnet-5-5',
  offered_deployment_id: 'd5',
  offered_model: 'gpt-4.1',
  created_at: new Date().toISOString(),
});

export function registerEvaluatorNoticeMock(app, { requireSession }) {
  const scenario = process.env.LLM_EVALUATOR_NOTICE_MOCK_SCENARIO ?? 'ok';
  const delayMs = Number(process.env.AI_MOCK_DELAY_MS ?? 400);
  const notices = new Map([[DEMO_COURSE_ID, seed()]]);

  // Raw JSON: the server's `res.json` renames keys to camelCase, and this wire stays snake_case.
  const send = (res, status, body) =>
    setTimeout(
      () =>
        body === undefined
          ? res.status(status).end()
          : res.status(status).type('application/json').send(JSON.stringify(body)),
      delayMs,
    );
  /** RFC 7807 like the real service: a stable `code` the screen decides on. */
  const problem = (res, status, code, detail) =>
    send(res, status, {
      type: `urn:tpi:llm:problem:${code.toLowerCase().replaceAll('_', '-')}`,
      title: code,
      status,
      detail,
      code,
      request_id: randomUUID(),
    });

  const route = handler => (req, res) => {
    const user = requireSession(req, res);
    if (!user) return;
    if (user.role !== 'ADMIN' && user.role !== 'PROFESSOR') {
      problem(res, 403, 'FORBIDDEN', 'No tenés permiso para el modelo evaluador de este curso.');
      return;
    }
    handler(req, res, user);
  };

  const base = '/api/llm/courses/:courseId/evaluator-change-notice';

  app.get(
    base,
    route((req, res) => {
      const notice = notices.get(req.params.courseId);
      return notice ? send(res, 200, notice) : send(res, 204);
    }),
  );

  app.post(
    `${base}/decision`,
    route((req, res, user) => {
      const { courseId } = req.params;
      const decision = req.body?.decision;
      if (decision !== 'KEEP' && decision !== 'SWITCH') {
        return send(res, 422, {
          status: 422,
          code: 'VALIDATION_ERROR',
          errors: [{ field: 'decision', code: 'VALIDATION_INVALID_VALUE' }],
        });
      }
      // The admin visits the course read only, like the cohort membership says.
      if (user.role === 'ADMIN') {
        return problem(res, 403, 'FORBIDDEN', 'Solo lectura: no podés responder el aviso.');
      }
      const notice = notices.get(courseId);
      if (!notice) {
        return problem(res, 404, 'NOT_FOUND', 'El curso no tiene un aviso pendiente.');
      }
      notices.delete(courseId);
      if (decision === 'SWITCH' && scenario === 'not-activatable') {
        return problem(
          res,
          409,
          'LLM_CANDIDATE_NOT_ACTIVATABLE',
          'El modelo ofrecido ya no se puede calibrar.',
        );
      }
      return send(res, 200, notice);
    }),
  );
}
