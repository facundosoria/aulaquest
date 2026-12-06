/**
 * CSAT / NPS KPI mock of the Backoffice reports (Tema 12) for the "KPIs de satisfacción" screen.
 * Local development ONLY.
 *
 * Serves GET /api/backoffice/reports/platform the way the real service does: a plain array, the
 * consolidated entry (`course_id: "ALL"`) first and then one entry per course, in snake_case.
 * Everything is DERIVED from the raw counts of a few demo courses, so the numbers agree.
 *
 * It follows the privacy rules of the real service: a course whose survey is still open, or with
 * fewer answers than the minimum sample (PAR-18, 5), shows no values, and the consolidated entry
 * leaves those courses out so they cannot be deduced by subtraction.
 */

/** Minimum number of answers before the values of a course are shown (PAR-18). */
const MIN_SAMPLE = 5;

/**
 * Demo courses, as raw counts: answers per star (1 to 5), explicit abstentions, answers per NPS
 * score (1 to 10), eligible students and whether the survey already closed.
 */
const COURSES = [
  {
    id: '3f2b8c1e-5a4d-4e6f-9a7b-1c2d3e4f5a6b',
    stars: [3, 5, 12, 38, 52],
    abstentions: 4,
    nps: [2, 1, 2, 3, 4, 6, 14, 18, 30, 30],
    eligible: 130,
    closed: true,
  },
  {
    id: '9a1d4e2f-7b6c-4a8d-8e5f-2b3c4d5e6f7a',
    stars: [1, 3, 9, 20, 27],
    abstentions: 2,
    nps: [0, 1, 1, 2, 3, 5, 8, 10, 15, 15],
    eligible: 80,
    closed: true,
  },
  // Closed, but under the minimum sample: the values stay hidden.
  {
    id: '5c7e9a1b-2d3f-4a6b-8c9d-0e1f2a3b4c5d',
    stars: [1, 1, 1, 1, 0],
    abstentions: 0,
    nps: [],
    eligible: 40,
    closed: true,
  },
  // Still open: the values appear only when the survey closes.
  {
    id: '7d9f1b3c-4e5a-4b7c-9d0e-1f2a3b4c5d6e',
    stars: [0, 2, 3, 6, 7],
    abstentions: 1,
    nps: [],
    eligible: 30,
    closed: false,
  },
];

const sum = values => values.reduce((total, value) => total + value, 0);
const round1 = value => Math.round(value * 10) / 10;

const status = course => {
  if (!course.closed) return 'AVAILABLE_AFTER_COURSE_CLOSE';
  return sum(course.stars) < MIN_SAMPLE ? 'INSUFFICIENT_SAMPLE' : 'AVAILABLE';
};

const distributionOf = stars =>
  Object.fromEntries(stars.map((count, index) => [String(index + 1), count]));

/** NPS block: promoters 9-10, passives 7-8, detractors 1-6; the score is promoters minus detractors. */
const npsOf = counts => {
  const responses = sum(counts);
  const promoters = sum(counts.slice(8));
  const passives = sum(counts.slice(6, 8));
  const detractors = sum(counts.slice(0, 6));
  const pct = count => round1((count / responses) * 100);
  return {
    score: round1(pct(promoters) - pct(detractors)),
    promoters_pct: pct(promoters),
    passives_pct: pct(passives),
    detractors_pct: pct(detractors),
    responses,
    distribution: distributionOf(counts),
  };
};

const participationOf = (submissions, eligible) => ({
  eligible,
  submissions,
  rate_pct: round1((submissions / eligible) * 100),
});

/** KPI entry of a set of courses that are all visible (or of none). */
const visibleEntry = (courseId, stars, abstentions, npsCounts, eligible) => {
  const responses = sum(stars);
  return {
    course_id: courseId,
    status: 'AVAILABLE',
    distribution: distributionOf(stars),
    responses,
    abstentions,
    satisfied_pct: round1(((stars[3] + stars[4]) / responses) * 100),
    detractor_pct: round1(((stars[0] + stars[1]) / responses) * 100),
    insufficient_sample: false,
    available_after_course_close: false,
    participation: participationOf(responses + abstentions, eligible),
    nps: npsOf(npsCounts),
  };
};

const hiddenEntry = course => {
  const state = status(course);
  return {
    course_id: course.id,
    status: state,
    distribution: {},
    responses: sum(course.stars),
    abstentions: null,
    satisfied_pct: null,
    detractor_pct: null,
    insufficient_sample: state === 'INSUFFICIENT_SAMPLE',
    available_after_course_close: state === 'AVAILABLE_AFTER_COURSE_CLOSE',
    participation: null,
    nps: null,
  };
};

const courseEntry = course =>
  status(course) === 'AVAILABLE'
    ? visibleEntry(course.id, course.stars, course.abstentions, course.nps, course.eligible)
    : hiddenEntry(course);

/** Consolidated entry: only the visible courses count, so a hidden one cannot be deduced. */
const consolidatedEntry = () => {
  const visible = COURSES.filter(course => status(course) === 'AVAILABLE');
  const stars = [0, 1, 2, 3, 4].map(index => sum(visible.map(course => course.stars[index])));
  const npsCounts = [...Array(10).keys()].map(index =>
    sum(visible.map(course => course.nps[index])),
  );
  return visibleEntry(
    'ALL',
    stars,
    sum(visible.map(course => course.abstentions)),
    npsCounts,
    sum(visible.map(course => course.eligible)),
  );
};

/** Statuses in the order the Backoffice sorts them. */
const STATUS_ORDER = [
  'AVAILABLE',
  'INSUFFICIENT_SAMPLE',
  'AVAILABLE_AFTER_COURSE_CLOSE',
  'NO_DATA',
];

/** Value of an entry in each column the Backoffice sorts by; null for a hidden one. */
const SORT_VALUES = {
  course_id: entry => entry.course_id,
  satisfied_pct: entry => entry.satisfied_pct,
  detractor_pct: entry => entry.detractor_pct,
  responses: entry => entry.responses,
  abstentions: entry => entry.abstentions,
  nps: entry => entry.nps?.score ?? null,
  participation: entry => entry.participation?.rate_pct ?? null,
  status: entry => STATUS_ORDER.indexOf(entry.status),
};

/**
 * One page of the KPIs by course, as POST /reports/platform/courses/query answers it: the courses
 * of `course_ids` in that order (every course by id without it), sorted by `sort` with the hidden
 * values last, then paged in the envelope of the Backoffice.
 */
const coursePageOf = body => {
  const ids = Array.isArray(body?.course_ids) ? body.course_ids : null;
  const position = new Map((ids ?? []).map((id, index) => [id, index]));
  const [column, direction] = String(body?.sort ?? '').split(',');
  const valueOf = SORT_VALUES[column];
  const sign = direction === 'desc' ? -1 : 1;
  const byOrder = (left, right) =>
    ids === null
      ? left.course_id.localeCompare(right.course_id)
      : position.get(left.course_id) - position.get(right.course_id);
  const sorted = COURSES.map(courseEntry)
    .filter(entry => ids === null || position.has(entry.course_id))
    .sort((left, right) => {
      const a = valueOf?.(left) ?? null;
      const b = valueOf?.(right) ?? null;
      if (valueOf && a !== b) {
        if (a === null || b === null) return a === null ? 1 : -1;
        return sign * (typeof a === 'number' ? a - b : String(a).localeCompare(String(b)));
      }
      return byOrder(left, right);
    });
  const page = Math.max(0, Number(body?.page) || 0);
  const size = Math.min(100, Math.max(1, Number(body?.size) || 20));
  return {
    content: sorted.slice(page * size, page * size + size),
    page,
    size,
    total_elements: sorted.length,
    total_pages: Math.ceil(sorted.length / size),
  };
};

/** The open question of the demo surveys. */
const COMMENTS_QUESTION = '¿Qué cambiarías o mejorarías de la cursada?';

/** Demo comments, newest first as T02 sends them: 25 for the first visible course, 8 for the second. */
const COMMENT_TEXTS = [
  'Más ejemplos resueltos en clase, sobre todo en los temas de arquitectura.',
  'Los trabajos prácticos estuvieron muy bien pensados.',
  'Me gustaría que las consultas tuvieran un horario fijo.',
  'El material de la plataforma es claro, pero falta más práctica de testing.',
  'Las clases grabadas me ayudaron mucho a ponerme al día.',
  'Sería bueno tener las rúbricas de corrección desde el principio.',
  'El ritmo de la segunda mitad fue demasiado rápido.',
  'Excelente la dinámica de trabajo en equipo.',
  'Faltó tiempo para profundizar en bases de datos.',
  'Los desafíos prácticos me parecieron muy motivadores.',
  'Algunas consignas eran ambiguas y costó interpretarlas.',
  'Agradezco la disponibilidad de los docentes fuera del horario de clase.',
  'Más devoluciones sobre las entregas, aunque sean breves.',
  'El tutor de IA ayudó, pero a veces daba respuestas demasiado genéricas.',
  'La carga de trabajo fue razonable.',
  'Me hubiera gustado más ejemplos de proyectos reales.',
  'Las evaluaciones reflejaron bien lo que se vio en clase.',
  'Mejorar la comunicación de las fechas de entrega.',
  'Muy buena la integración entre teoría y práctica.',
  'Costó configurar el entorno de desarrollo al principio.',
  'Las presentaciones de los compañeros fueron muy enriquecedoras.',
  'Sería útil una guía de estudio por unidad.',
  'El foro de la comunidad resolvió muchas dudas.',
  'Más tiempo para el trabajo final.',
  'Recomendaría la cursada, aprendí muchísimo.',
];

const COMMENT_COUNTS = [25, 8];

/** Comments of a course: only a visible one has any, since T02 answers an empty page otherwise. */
const commentsOf = course => {
  const visible = COURSES.filter(entry => status(entry) === 'AVAILABLE');
  const count = status(course) === 'AVAILABLE' ? COMMENT_COUNTS[visible.indexOf(course)] : 0;
  return COMMENT_TEXTS.slice(0, count ?? 0);
};

const fakeAnswerId = index => `00000000-0000-4000-8000-${String(index).padStart(12, '0')}`;

/**
 * Registers the platform KPI endpoint of the Backoffice reports and the open comments of the
 * survey of a cohort (T02, Cursos), which the KPI screen reads for the course picked.
 *
 * @param {import('express').Express} app mock server
 * @param {{ requireSession: Function }} helpers session check of the mock server.
 */
export function registerCsatKpiMock(app, { requireSession }) {
  app.get('/api/backoffice/reports/platform', (req, res) => {
    if (!requireSession(req, res)) return;
    res.json([consolidatedEntry(), ...COURSES.map(courseEntry)]);
  });

  // The server of the mock parses JSON bodies (server.mjs); without a parser the body is empty.
  app.post('/api/backoffice/reports/platform/courses/query', (req, res) => {
    if (!requireSession(req, res)) return;
    res.json(coursePageOf(req.body));
  });

  // T02 answers a plain array, with no total: the screen asks for the next page while one comes full.
  app.get('/api/course/course-cohorts/:cohortId/survey/analytics/comments', (req, res) => {
    if (!requireSession(req, res)) return;
    const course = COURSES.find(entry => entry.id === req.params.cohortId);
    if (!course) {
      res.status(404).json({ title: 'not-found', status: 404 });
      return;
    }
    const page = Math.max(0, Number.parseInt(req.query.page ?? '0', 10) || 0);
    const size = Math.max(1, Number.parseInt(req.query.size ?? '20', 10) || 20);
    res.json(
      commentsOf(course)
        .map((text, index) => ({
          answer_id: fakeAnswerId(index),
          question_text: COMMENTS_QUESTION,
          text_value: text,
        }))
        .slice(page * size, page * size + size),
    );
  });
}
