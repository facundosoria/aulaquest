import { registerProfessorMarketDemo } from './professor-market-demo-api.mjs';

/**
 * Opt-in demo data for the professor screens (`--professor`, used by `npm run mock:professor`).
 *
 * It fills, with believable data, everything a PROFESSOR sees without any real backend: the home
 * (one card per course with pending corrections, appeals and enrollment requests), the course
 * summary, the participants and the teacher panel (students at every risk level, with XP, lives and
 * coins). Pair it with `npm run dev:professor-mock`, whose proxy sends every `/api` call here.
 *
 * The data is generated from a fixed seed, so every restart shows the same course. The students are
 * added to the in-memory users, so `GET /api/users/profile/:id` resolves their names. Snake_case
 * like the real services: the app's case converter turns it into camelCase.
 */

// Relative to the start of the mock, so countdowns and "due tomorrow" stay meaningful.
const NOW = new Date();
const DAY = 24 * 60 * 60 * 1000;
const iso = date => date.toISOString();
const daysAgo = days => iso(new Date(NOW.getTime() - days * DAY));
const hoursFromNow = hours => iso(new Date(NOW.getTime() + hours * 60 * 60 * 1000));

/** Small deterministic PRNG (mulberry32), so the demo looks the same on every restart. */
function seeded(seed) {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const FIRST_NAMES = [
  'Valentina',
  'Mateo',
  'Sofía',
  'Benjamín',
  'Martina',
  'Joaquín',
  'Catalina',
  'Thiago',
  'Lucía',
  'Santiago',
  'Camila',
  'Facundo',
  'Julieta',
  'Tomás',
  'Abril',
  'Agustín',
  'Milagros',
  'Lautaro',
  'Florencia',
  'Nicolás',
  'Agustina',
  'Franco',
  'Delfina',
  'Ignacio',
  'Rocío',
  'Bautista',
  'Micaela',
  'Gonzalo',
  'Antonella',
  'Ezequiel',
  'Paula',
  'Emiliano',
];
const LAST_NAMES = [
  'González',
  'Rodríguez',
  'Fernández',
  'López',
  'Martínez',
  'Pérez',
  'Gómez',
  'Sánchez',
  'Romero',
  'Díaz',
  'Álvarez',
  'Torres',
  'Ruiz',
  'Ramírez',
  'Flores',
  'Acosta',
  'Benítez',
  'Medina',
  'Herrera',
  'Suárez',
  'Aguirre',
  'Giménez',
  'Molina',
  'Castro',
  'Ortiz',
  'Silva',
  'Rojas',
  'Luna',
  'Ríos',
  'Vega',
  'Paz',
  'Ferreyra',
];

/** The courses of the demo professor. The first one is the richest. */
const COURSES = [
  {
    id: 'prog-iv-2026-a',
    base: 'base-prog-4',
    name: 'Programación IV',
    display: 'Programación IV · Comisión 1K1',
    students: 28,
    seed: 41,
    pendingRequests: 3,
    corrections: [
      { content: 'Parcial 1 · Patrones de diseño', pending: 9, dueHours: 20 },
      { content: 'TP 3 · Angular Signals', pending: 4, dueHours: 70 },
      { content: 'Quiz · Inyección de dependencias', pending: 0, dueHours: null },
    ],
    appeals: 2,
  },
  {
    id: 'prog-iv-2026-b',
    base: 'base-prog-4',
    name: 'Programación IV',
    display: 'Programación IV · Comisión 1K3',
    students: 21,
    seed: 77,
    pendingRequests: 0,
    corrections: [{ content: 'Parcial 1 · Patrones de diseño', pending: 3, dueHours: 44 }],
    appeals: 0,
  },
  {
    id: 'bd-ii-2026',
    base: 'base-bd-2',
    name: 'Bases de Datos II',
    display: 'Bases de Datos II · Comisión 2K2',
    students: 24,
    seed: 113,
    pendingRequests: 1,
    corrections: [],
    appeals: 1,
  },
];

const RISK_PROFILES = {
  RED: [
    'INACTIVITY_GT_10_DAYS,FAILURE_RATE_GT_60',
    'LIVES_EXHAUSTED,FAILURE_RATE_GT_60',
    'INACTIVITY_GT_10_DAYS,INSUFFICIENT_SAMPLE',
  ],
  YELLOW: [
    'INACTIVITY_5_TO_10_DAYS',
    'FAILURE_RATE_40_TO_60',
    'MODERATE_PERFORMANCE_GAP',
    'INACTIVITY_5_TO_10_DAYS,FAILURE_RATE_40_TO_60',
  ],
  GREEN: ['APPROVAL_RATE_GE_70', null],
};

const pick = (rand, list) => list[Math.floor(rand() * list.length)];
const between = (rand, min, max) => Math.round(min + rand() * (max - min));

/** Builds the students of one course: identity, enrollment and their activity for the panel. */
function buildStudents(course, courseIndex) {
  const rand = seeded(course.seed);
  const students = [];
  for (let n = 0; n < course.students; n++) {
    const id = `10000000-0000-4000-8${courseIndex}00-${String(n + 1).padStart(12, '0')}`;
    const first = FIRST_NAMES[(n * 7 + course.seed) % FIRST_NAMES.length];
    const last = LAST_NAMES[(n * 11 + course.seed * 3) % LAST_NAMES.length];
    const roll = rand();
    const risk = roll < 0.16 ? 'RED' : roll < 0.4 ? 'YELLOW' : 'GREEN';
    const factors = pick(rand, RISK_PROFILES[risk]);
    const inactiveDays =
      risk === 'RED'
        ? factors.includes('INACTIVITY')
          ? between(rand, 11, 24)
          : between(rand, 1, 6)
        : risk === 'YELLOW'
          ? between(rand, 2, 9)
          : between(rand, 0, 3);
    const attempts = factors?.includes('INSUFFICIENT_SAMPLE')
      ? between(rand, 0, 2)
      : between(rand, 6, 34);
    const passRate =
      risk === 'RED'
        ? 0.2 + rand() * 0.2
        : risk === 'YELLOW'
          ? 0.45 + rand() * 0.2
          : 0.7 + rand() * 0.28;
    const passed = Math.round(attempts * passRate);
    const level =
      risk === 'RED'
        ? between(rand, 1, 3)
        : risk === 'YELLOW'
          ? between(rand, 3, 6)
          : between(rand, 5, 12);
    const levelXp = 500 + level * 250;
    const maxLives = 5;
    const lives = factors?.includes('LIVES_EXHAUSTED')
      ? 0
      : risk === 'RED'
        ? between(rand, 0, 2)
        : between(rand, 2, 5);
    const previousRoll = rand();
    const previous =
      previousRoll < 0.55
        ? risk
        : previousRoll < 0.75
          ? 'GREEN'
          : previousRoll < 0.9
            ? 'YELLOW'
            : null;
    students.push({
      id,
      first,
      last,
      email: `${first}.${last}`
        .normalize('NFD')
        .replace(/[̀-ͯ]/g, '')
        .toLowerCase()
        .concat('@frc.utn.edu.ar'),
      legajo: String(90000 + courseIndex * 1000 + n * 13),
      enrolledAt: daysAgo(between(rand, 90, 97)),
      activity: {
        course_id: course.id,
        student_id: id,
        last_activity_at: attempts === 0 && rand() < 0.5 ? null : daysAgo(inactiveDays + rand()),
        attempts,
        passed,
        failed: attempts - passed,
        challenges_passed: Math.max(0, Math.round(passed * 0.6)),
        challenges_failed: Math.max(0, Math.round((attempts - passed) * 0.5)),
        lives_exhausted: lives === 0 ? between(rand, 1, 3) : 0,
        risk_level: risk,
        risk_factors: factors,
        risk_computed_at: daysAgo(0.2),
        previous_risk_level: previous,
        level,
        current_xp: between(rand, 0, levelXp - 1),
        level_xp: levelXp,
        lives,
        current_lives: lives,
        max_lives: maxLives,
        coins: between(rand, 0, risk === 'GREEN' ? 900 : 250),
      },
    });
  }
  return students;
}

export function registerProfessorDemoMock(app, { requireSession, db }) {
  const courses = COURSES.map((course, index) => ({
    ...course,
    roster: buildStudents(course, index),
  }));
  const byId = new Map(courses.map(course => [course.id, course]));
  registerProfessorMarketDemo(app, { requireSession, courses });

  // The students exist as accounts too, so the panel resolves their names one id at a time.
  for (const course of courses) {
    for (const student of course.roster) {
      db.users.push({
        id: student.id,
        email: student.email,
        password: 'alumno123',
        first_names: student.first,
        last_names: student.last,
        role: 'STUDENT',
        legajo: student.legajo,
        account_status: 'ACTIVE',
        must_change_password: false,
        first_login: false,
        guided_tour_completed: true,
        email_verified: true,
        created_at: student.enrolledAt,
      });
    }
  }

  const route = handler => (req, res, next) => {
    const course = req.params.cohortId ? byId.get(req.params.cohortId) : null;
    if (req.params.cohortId && !course) return next();
    const user = requireSession(req, res);
    if (user) handler(req, res, user, course);
  };
  const page = (content, size = 100) => ({
    content,
    page: 0,
    size,
    total_elements: content.length,
    total_pages: 1,
    number: 0,
    first: true,
    last: true,
  });
  const cohortDetail = course => ({
    id: course.id,
    course_base_id: course.base,
    course_base_name: course.name,
    status: 'ACTIVE',
    start_date: '2026-08-03',
    end_date: '2026-12-11',
    professor_role: 'PROFESSOR',
    is_active: true,
    settings: { displayName: course.display },
    ai_enabled: true,
    authoring_enabled: true,
    calibration_status: 'CALIBRATED',
    ai_requested_at: null,
  });
  const cohortCourseId = req => req.query.cohortId ?? req.query.cohort_id ?? req.query.courseId;

  // --- Courses (Tema 02) --------------------------------------------------------------------
  app.get(
    '/api/course/course-cohorts/me',
    route((req, res) =>
      res.json(
        page(
          courses.map(course => ({
            id: course.id,
            course_base_name: course.name,
            status: 'ACTIVE',
            start_date: '2026-08-03',
            end_date: '2026-12-11',
            professor_role: 'PROFESSOR',
            settings: { displayName: course.display },
          })),
        ),
      ),
    ),
  );
  app.get(
    '/api/course/course-cohorts/:cohortId',
    route((req, res, _u, course) => res.json(cohortDetail(course))),
  );
  app.get(
    '/api/course/course-cohorts/:cohortId/membership',
    route((req, res, _u, course) =>
      res.json({ course_cohort_id: course.id, role: 'PROFESSOR', can_read: true, can_write: true }),
    ),
  );
  app.get(
    '/api/course/course-cohorts/:cohortId/summary',
    route((req, res, _u, course) => {
      const active = course.roster.length;
      res.json({
        cohort_id: course.id,
        cohort_status: 'ACTIVE',
        status: 'OK',
        enrollments: {
          total: active + course.pendingRequests + 2,
          by_status: { ACTIVE: active, PENDING: course.pendingRequests, WITHDRAWN: 2 },
          withdrawn: 2,
        },
        invitations: {
          total: active + 4,
          counts: { ACCEPTED: active, PENDING: 3, EXPIRED: 1 },
          expired_count: 1,
          registration_alert_days: 7,
          unfinished_after_alert_days: 1,
        },
        groups: Math.ceil(active / 5),
        professors: 2,
        attendance: {
          status: 'OK',
          classes_given: 22,
          average_percent: 81.4,
          flagged_students: course.roster.filter(s => s.activity.risk_level === 'RED').length,
        },
        generated_at: daysAgo(0.05),
        from: '2026-08-03',
        to: NOW.toISOString().slice(0, 10),
      });
    }),
  );
  const participant = (course, student, index) => ({
    id: `enr-${student.id}`,
    user_id: student.id,
    first_name: student.first,
    last_name: student.last,
    full_name: `${student.first} ${student.last}`,
    email: student.email,
    role: 'STUDENT',
    status: 'ACTIVE',
    group_id: `grp-${course.id}-${(index % Math.ceil(course.roster.length / 5)) + 1}`,
    group_name: `Grupo ${(index % Math.ceil(course.roster.length / 5)) + 1}`,
    last_connection_datetime: student.activity.last_activity_at,
    enrolled_datetime: student.enrolledAt,
    student_number: student.legajo,
  });
  const staffOf = (course, user) => [
    {
      id: `prof-${course.id}-1`,
      user_id: user.id,
      first_name: user.first_names,
      last_name: user.last_names,
      full_name: `${user.first_names} ${user.last_names}`,
      email: user.email,
      role: 'PROFESSOR',
      status: 'ACTIVE',
    },
    {
      id: `prof-${course.id}-2`,
      user_id: 'prof-ayudante',
      first_name: 'Laura',
      last_name: 'Quiroga',
      full_name: 'Laura Quiroga',
      email: 'usuario11@example.com',
      role: 'PROFESSOR_READ_ONLY',
      status: 'ACTIVE',
    },
  ];
  for (const list of ['participants', 'enrollments']) {
    app.get(
      `/api/course/course-cohorts/:cohortId/${list}`,
      route((req, res, user, course) => {
        const everyone = [
          ...staffOf(course, user),
          ...course.roster.map((student, index) => participant(course, student, index)),
        ];
        const role = req.query.role;
        res.json(page(role ? everyone.filter(p => p.role === role) : everyone));
      }),
    );
  }
  app.get(
    '/api/course/course-cohorts/:cohortId/professors',
    route((req, res, user, course) => res.json(page(staffOf(course, user)))),
  );
  app.get(
    '/api/course/course-cohorts/:cohortId/groups',
    route((req, res, _u, course) =>
      res.json(
        Array.from({ length: Math.ceil(course.roster.length / 5) }, (_, index) => ({
          id: `grp-${course.id}-${index + 1}`,
          name: `Grupo ${index + 1}`,
          course_cohort_id: course.id,
        })),
      ),
    ),
  );
  // --- Roadmap (progress of the cohort) --------------------------------------------------------
  app.get(
    '/api/roadmap/courses/:cohortId/progress/summary',
    route((req, res, _u, course) => {
      const xp = course.roster
        .map(s => s.activity.level * 600 + s.activity.current_xp)
        .sort((a, b) => a - b);
      const at = q => xp[Math.min(xp.length - 1, Math.floor(q * xp.length))];
      const total = xp.reduce((sum, value) => sum + value, 0);
      res.json({
        data: {
          course_id: course.id,
          roadmap_id: `roadmap-${course.base}`,
          generated_at: daysAgo(0.05),
          status: 'AVAILABLE',
          total_enrolled: course.roster.length,
          active_last7_days: course.roster.filter(
            s =>
              s.activity.last_activity_at && NOW - new Date(s.activity.last_activity_at) < 7 * DAY,
          ).length,
          xp: {
            total,
            average: Math.round(total / xp.length),
            median: at(0.5),
            p10: at(0.1),
            p90: at(0.9),
          },
          nodes: {
            completed_pct_average: 46.5,
            by_status: { completed: 212, enabled: 87, blocked: 141 },
          },
        },
      });
    }),
  );
  app.get(
    '/api/roadmap/courses/:cohortId/xp-timeline',
    route((req, res, _u, course) => {
      const rand = seeded(course.seed + 1);
      const points = Array.from({ length: 14 }, (_, week) => {
        const monday = new Date(Date.UTC(2026, 7, 3) + week * 7 * DAY);
        return {
          period: monday.toISOString().slice(0, 10),
          xp_total: Math.round((900 + week * 260) * (0.75 + rand() * 0.5)),
          active_students: Math.min(
            course.roster.length,
            between(rand, course.roster.length * 0.55, course.roster.length),
          ),
        };
      });
      res.json({
        course_id: course.id,
        generated_at: daysAgo(0.05),
        granularity: 'week',
        from: points[0].period,
        to: points.at(-1).period,
        status: 'AVAILABLE',
        points,
      });
    }),
  );

  // --- Theoretical challenges: what the professor has to grade ----------------------------------
  app.get('/api/theoretical-challenge/corrections/pending/count', (req, res) => {
    if (!requireSession(req, res)) return;
    const course = byId.get(cohortCourseId(req));
    const list = course ? course.corrections : courses.flatMap(c => c.corrections);
    res.json(
      list.map((item, index) => ({
        content_id: `content-${course?.id ?? 'all'}-${index + 1}`,
        challenge_id: `challenge-${index + 1}`,
        title: item.content,
        pending: item.pending,
        next_due_at: item.dueHours ? hoursFromNow(item.dueHours + 48) : null,
        next_teacher_due_at: item.dueHours ? hoursFromNow(item.dueHours) : null,
        next_editable_until: item.dueHours ? hoursFromNow(item.dueHours + 96) : null,
      })),
    );
  });
  const appealsOf = course =>
    Array.from({ length: course.appeals }, (_, index) => {
      const student = course.roster[(index * 5 + 2) % course.roster.length];
      return {
        appeal_id: `appeal-${course.id}-${index + 1}`,
        correction_id: `corr-${course.id}-${index + 1}`,
        content_id: `content-${course.id}-1`,
        student_id: student.id,
        statement: '¿Qué ventaja tiene el patrón Strategy frente a un switch sobre el tipo?',
        instructions: 'Respondé en no más de 10 líneas, con un ejemplo.',
        answer:
          'Permite agregar comportamientos nuevos sin modificar el código existente (Open/Closed); cada estrategia encapsula su algoritmo y se inyecta en tiempo de ejecución.',
        points: 100,
        previous_points: 55,
        grade_scale: 'PERCENTAGE',
        reason:
          'Creo que mencioné el principio abierto/cerrado y di el ejemplo pedido, pero se me descontó como si faltara.',
        created_at: daysAgo(index + 1),
      };
    });
  app.get('/api/theoretical-challenge/corrections/appeals', (req, res) => {
    if (!requireSession(req, res)) return;
    const course = byId.get(cohortCourseId(req));
    res.json(course ? appealsOf(course) : courses.flatMap(appealsOf));
  });
  app.get('/api/theoretical-challenge/corrections/appeals/count', (req, res) => {
    if (!requireSession(req, res)) return;
    const course = byId.get(cohortCourseId(req));
    res.json({ pending: course ? course.appeals : courses.reduce((sum, c) => sum + c.appeals, 0) });
  });

  // --- Backoffice: the teacher panel and the course KPIs ---------------------------------------
  app.get('/api/backoffice/system-settings', (req, res) => {
    if (requireSession(req, res)) res.json([]);
  });
  const distribution = course =>
    course.roster.reduce(
      (acc, s) => ({ ...acc, [s.activity.risk_level]: (acc[s.activity.risk_level] ?? 0) + 1 }),
      { GREEN: 0, YELLOW: 0, RED: 0 },
    );
  app.get(
    '/api/backoffice/reports/courses/:cohortId/teacher',
    route((req, res, _u, course) => {
      const attempts = course.roster.reduce((sum, s) => sum + s.activity.attempts, 0);
      const passed = course.roster.reduce((sum, s) => sum + s.activity.passed, 0);
      res.json({
        course_id: course.id,
        students: course.roster.map(s => s.activity),
        risk_distribution: distribution(course),
        course_approval_rate: attempts ? Math.round((passed / attempts) * 10000) / 100 : null,
        freshness: {
          as_of: daysAgo(0.01),
          stale: false,
          threshold_minutes: 60,
          sources: ['engine-challenge', 'roadmap', 'accounting'].map(team => ({
            source_team: team,
            status: 'FRESH',
            last_event_at: daysAgo(0.01),
            minutes_since_last_event: 12,
          })),
        },
        lives_config: { initial_lives: 5, max_lives: 5, source: 'COHORT' },
      });
    }),
  );
  app.get(
    '/api/backoffice/reports/courses/:cohortId/kpis',
    route((req, res, _u, course) =>
      res.json({
        course_id: course.id,
        distribution: { 1: 1, 2: 2, 3: 4, 4: 9, 5: 7 },
        responses: 23,
        abstentions: 5,
        satisfied_pct: 69.6,
        detractor_pct: 13.0,
        insufficient_sample: false,
        available_after_course_close: false,
      }),
    ),
  );
  app.post('/api/backoffice/reports/alerts/manual', (req, res) => {
    const user = requireSession(req, res);
    if (!user) return;
    const body = req.body ?? {};
    res.status(201).json({
      id: `alert-${Date.now()}`,
      course_id: body.course_id,
      title: body.title,
      message: body.message,
      recipients: body.recipients ?? 'SELECTED',
      notices_count: body.student_ids?.length ?? 0,
      created_by: user.id,
      created_at: iso(new Date()),
      replayed: false,
    });
  });

  // --- Notifications: a quiet bell, so the shell has no error toasts ----------------------------
  app.get('/api/notifications/unread-count', (req, res) => {
    if (requireSession(req, res)) res.json({ count: 4 });
  });
  app.get('/api/notifications/chat/unread', (req, res) => {
    if (requireSession(req, res)) res.json({ total: 0, channels: [] });
  });
  app.get('/api/notifications/chat/channels', (req, res) => {
    if (requireSession(req, res)) res.json([]);
  });
  app.get('/api/notifications/chat/conversations', (req, res) => {
    if (requireSession(req, res)) res.json([]);
  });
  app.get('/api/notifications/chat/requests/sent', (req, res) => {
    if (requireSession(req, res)) res.json(page([], 50));
  });
  app.get('/api/notifications/stream', (req, res) => {
    if (!requireSession(req, res)) return;
    res.writeHead(200, {
      'Content-Type': 'text/event-stream',
      'Cache-Control': 'no-cache',
      Connection: 'keep-alive',
    });
    res.write(': professor demo\n\n');
    const keepAlive = setInterval(() => res.write(': ping\n\n'), 25000);
    req.on('close', () => clearInterval(keepAlive));
  });
}
