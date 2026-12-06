/**
 * Opt-in mock of the theoretical challenges service (Tema 04), for local development ONLY: the
 * review of a graded attempt with the professor's feedback (HU121), the student's appeals and
 * the professor's inbox to resolve them (HU122), and the rubrics of the open questions (L5).
 * Enabled with `THEORY_CORRECTIONS_MOCK=1`; run the front with `npm run dev:theory-mock`, which
 * sends `/api/theoretical-challenge` and `/api/llm` here.
 *
 * It answers for ANY attempt id: open `/challenges/theoretical/attempts/<any>/review` to see a
 * graded attempt with a corrected-by-AI answer, one with feedback and one to appeal. The professor
 * sees those appeals, and one already waiting, in the course at `/courses/<id>/grades/appeals`
 * (the course pages still need the gateway behind `/api/course`).
 *
 * Wire JSON is snake_case, like the real service. State is in memory and resets on restart.
 */

const BASE = '/api/theoretical-challenge';
const CONTENT_ID = '2f1c9d6e-0a41-4a55-9d1e-5b6a7c8d9e01';

/**
 * The graded attempt every attempt id answers with: an open answer that the AI helped grade
 * (with feedback), one graded with feedback and no AI, and one with neither, to appeal.
 */
const ATTEMPT_QUESTIONS = [
  {
    item_version_id: 101,
    statement: 'Explique qué es la herencia.',
    type: 'OPEN_ANSWER',
    points: 40,
    points_obtained: 32,
    payload: { instructions: 'Máximo 10 líneas.' },
    answer: 'Permite reutilizar comportamiento en una subclase.',
    teacher_feedback: 'Bien planteado; agregá un ejemplo.',
    ai_assisted: true,
  },
  {
    item_version_id: 102,
    statement: 'Defina interfaz.',
    type: 'OPEN_ANSWER',
    points: 30,
    points_obtained: 12,
    payload: { instructions: 'Una oración.' },
    answer: 'Es un contrato.',
    teacher_feedback: 'Falta nombrar las firmas de los métodos.',
    ai_assisted: false,
  },
  {
    item_version_id: 103,
    statement: 'Qué es el encapsulamiento.',
    type: 'OPEN_ANSWER',
    points: 30,
    points_obtained: 6,
    payload: { instructions: 'Con tus palabras.' },
    answer: 'Ocultar el estado interno.',
    teacher_feedback: null,
    ai_assisted: true,
  },
];

/** What the student reads of an appeal: the attempt it belongs to never travels. */
const studentView = ({ attempt_id: _attempt, ...appeal }) => appeal;

/** The scale the professor reads the mocked content in. */
const GRADE_SCALE = 10;

/**
 * What the professor reads of a pending appeal: the question and the answer, never the student
 * nor the attempt (HU56).
 */
const professorView = appeal => {
  const question = ATTEMPT_QUESTIONS.find(q => q.item_version_id === appeal.item_version_id);
  return {
    appeal_id: appeal.appeal_id,
    correction_id: `c0000000-0000-4000-8000-${String(appeal.item_version_id).padStart(12, '0')}`,
    content_id: CONTENT_ID,
    statement: question.statement,
    instructions: question.payload.instructions,
    answer: question.answer,
    points: question.points,
    previous_points: appeal.previous_points,
    grade_scale: GRADE_SCALE,
    reason: appeal.reason,
    created_at: appeal.created_at,
    suggestion: null,
  };
};

/** An appeal already waiting, from an attempt nobody opens, so the inbox is not empty. */
const seededAppeal = () => ({
  appeal_id: 'a0000000-0000-4000-8000-000000000000',
  attempt_id: 'seeded-attempt',
  item_version_id: 102,
  status: 'PENDING',
  reason: 'Nombré que es un contrato, que es lo que pide la consigna.',
  previous_points: 12,
  new_points: null,
  teacher_response: null,
  created_at: '2026-10-21T09:00:00Z',
  resolved_at: null,
});

export function registerTheoryCorrectionsMock(app, { requireSession }) {
  /** Appeals made through the student endpoints, and the one already waiting. */
  const appeals = [seededAppeal()];

  // ---- Appeals (HU122) -------------------------------------------------------------------
  const student = itemVersionId => ATTEMPT_QUESTIONS.find(q => q.item_version_id === itemVersionId);

  app.get(`${BASE}/attempts/:attemptId/student-view`, (req, res) => {
    if (!requireSession(req, res)) return;
    res.json({
      content_id: CONTENT_ID,
      questions: ATTEMPT_QUESTIONS.map(({ item_version_id, statement, type, points, payload }) => ({
        item_version_id,
        statement,
        type,
        points,
        payload,
      })),
      draft: {
        saved_at: '2026-10-20T10:00:00Z',
        answers: ATTEMPT_QUESTIONS.map(q => ({
          item_version_id: q.item_version_id,
          response: { answer: q.answer },
        })),
      },
    });
  });

  app.get(`${BASE}/attempts/:attemptId/result`, (req, res) => {
    if (!requireSession(req, res)) return;
    res.json({
      attempt_id: req.params.attemptId,
      status: 'GRADED',
      submitted: true,
      correction: 'DEFERRED',
      grade: 50,
      grade_scale: 10,
      submitted_at: '2026-10-20T10:01:00Z',
      items: ATTEMPT_QUESTIONS.map(q => ({
        item_version_id: q.item_version_id,
        points_obtained: q.points_obtained,
        points_possible: q.points,
      })),
    });
  });

  // The back only sends the feedback of the professor and whether the AI helped (HU121).
  app.get(`${BASE}/attempts/:attemptId/review`, (req, res) => {
    if (!requireSession(req, res)) return;
    res.json({
      attempt_id: req.params.attemptId,
      status: 'GRADED',
      grade: 50,
      grade_scale: 10,
      answers_revealed: true,
      questions: ATTEMPT_QUESTIONS.map(q => ({
        item_version_id: q.item_version_id,
        teacher_feedback: q.teacher_feedback,
        ai_assisted: q.ai_assisted,
      })),
    });
  });

  app.get(`${BASE}/attempts/:attemptId/appeals`, (req, res) => {
    if (!requireSession(req, res)) return;
    res.json(appeals.filter(appeal => appeal.attempt_id === req.params.attemptId).map(studentView));
  });

  app.post(`${BASE}/attempts/:attemptId/questions/:itemVersionId/appeal`, (req, res) => {
    if (!requireSession(req, res)) return;
    const itemVersionId = Number(req.params.itemVersionId);
    const question = student(itemVersionId);
    const reason = typeof req.body?.reason === 'string' ? req.body.reason.trim() : '';
    if (!question || reason === '' || [...reason].length > 1000) {
      return res
        .status(400)
        .json({ title: 'El motivo es obligatorio y llega hasta 1000 caracteres' });
    }
    if (
      appeals.some(
        a => a.attempt_id === req.params.attemptId && a.item_version_id === itemVersionId,
      )
    ) {
      return res.status(409).json({ code: 'THEORY_APPEAL_ALREADY_EXISTS', status: 409 });
    }
    const appeal = {
      appeal_id: `a0000000-0000-4000-8000-${String(appeals.length + 1).padStart(12, '0')}`,
      attempt_id: req.params.attemptId,
      item_version_id: itemVersionId,
      status: 'PENDING',
      reason,
      previous_points: question.points_obtained,
      new_points: null,
      teacher_response: null,
      created_at: new Date().toISOString(),
      resolved_at: null,
    };
    appeals.push(appeal);
    return res.status(201).json(studentView(appeal));
  });

  // ---- The professor's appeals (HU122) -----------------------------------------------------
  const pendingAppeals = () => appeals.filter(appeal => appeal.status === 'PENDING');

  app.get(`${BASE}/corrections/appeals`, (req, res) => {
    if (!requireSession(req, res)) return;
    res.json(pendingAppeals().map(professorView));
  });

  app.get(`${BASE}/corrections/appeals/count`, (req, res) => {
    if (!requireSession(req, res)) return;
    res.json({ pending: pendingAppeals().length });
  });

  // Answer with "falla" in the text to see the error the professor can retry.
  app.post(`${BASE}/corrections/appeals/:appealId/resolve`, (req, res) => {
    if (!requireSession(req, res)) return;
    const appeal = appeals.find(a => a.appeal_id === req.params.appealId);
    if (!appeal) {
      return res.status(404).json({ status: 404 });
    }
    if (appeal.status !== 'PENDING') {
      return res.status(409).json({ code: 'THEORY_APPEAL_ALREADY_RESOLVED', status: 409 });
    }
    const { decision, points } = req.body ?? {};
    const response =
      typeof req.body?.teacher_response === 'string' ? req.body.teacher_response.trim() : '';
    const question = student(appeal.item_version_id);
    const validPoints = typeof points === 'number' && points >= 0 && points <= question.points;
    if (
      (decision !== 'UPHELD' && decision !== 'MODIFIED') ||
      (decision === 'MODIFIED' && !validPoints) ||
      (decision === 'UPHELD' && points !== undefined) ||
      [...response].length < 5 ||
      [...response].length > 2000
    ) {
      return res.status(400).json({ title: 'La resolución no es válida' });
    }
    if (response.includes('falla')) {
      return res.status(503).json({ status: 503 });
    }
    Object.assign(appeal, {
      status: decision,
      new_points: decision === 'MODIFIED' ? points : null,
      teacher_response: response,
      resolved_at: new Date().toISOString(),
    });
    return res.json({
      appeal_id: appeal.appeal_id,
      status: appeal.status,
      previous_points: appeal.previous_points,
      new_points: appeal.new_points,
      resolved_at: appeal.resolved_at,
    });
  });

  // ---- Rubrics of the open questions (llm-service, L5) -------------------------------------
  app.get('/api/llm/v1/open-answer-rubrics', (req, res) => {
    if (!requireSession(req, res)) return;
    res.json({
      rubrics: [
        {
          id: 'general-criterion',
          version: 1,
          title: 'Criterio general',
          description: 'Sirve para casi cualquier pregunta abierta.',
          grading_instructions:
            'La respuesta es correcta si explica el concepto con precisión y sin errores. Parcial si lo explica incompleto.',
          default: true,
        },
        {
          id: 'comparison',
          version: 1,
          title: 'Comparación',
          description: 'Para preguntas que piden comparar dos conceptos.',
          grading_instructions:
            'La respuesta compara ambos conceptos: nombra al menos una semejanza y una diferencia.',
          default: false,
        },
      ],
    });
  });

  // Ask for it with the statement "falla" to see the error, or "lento" to see the wait.
  app.post('/api/llm/v1/courses/:courseCohortId/open-answer-rubric-suggestions', (req, res) => {
    if (!requireSession(req, res)) return;
    const statement = String(req.body?.question_statement ?? '').trim();
    if (statement === '') {
      return res.status(400).json({
        status: 400,
        error: 'validation',
        violations: ['question_statement es obligatorio'],
      });
    }
    if (statement.includes('falla')) {
      return res.status(503).json({ status: 503, error: 'unavailable' });
    }
    const answer = () =>
      res.json({
        grading_instructions: `${req.body?.grading_instructions ?? 'Criterio'}

Reparto: 60 % concepto, 40 % ejemplo.`.trim(),
        rationale: 'Agrega cómo se reparte la nota, para que dos docentes corrijan igual.',
        model: 'mock-assistant',
        prompt_version: 'mock-1',
      });
    return statement.includes('lento') ? setTimeout(answer, 4000) : answer();
  });

  app.post(`${BASE}/__reset`, (req, res) => {
    if (!requireSession(req, res)) return;
    appeals.splice(0, appeals.length, seededAppeal());
    res.status(204).end();
  });
}
