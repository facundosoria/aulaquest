/**
 * Opt-in mock of the course cohort a professor needs to open Curso → IA → Calibración against the
 * calibration mock, without tpi-course (`--calibration`, used by `npm run mock:calibration`).
 * One cohort, `calibration-demo`, where the mock professor teaches with write access and AI on.
 * Snake_case like tpi-course: the mock server's middleware converts it for the app.
 */

export const DEMO_COHORT_ID = 'calibration-demo';

export function registerCourseCohortMock(app, { requireSession }) {
  const cohort = {
    id: DEMO_COHORT_ID,
    course_base_id: 'base-prog-4',
    course_base_name: 'Programación IV',
    status: 'ACTIVE',
    start_date: '2026-08-01',
    end_date: '2026-12-15',
    professor_role: 'PROFESSOR',
    is_active: true,
    settings: { displayName: 'Programación IV · Comisión 2026-A' },
    ai_enabled: true,
    authoring_enabled: false,
    calibration_status: 'PENDING',
    ai_requested_at: null,
  };

  const page = content => ({
    content,
    page: 0,
    size: 100,
    total_elements: content.length,
    total_pages: 1,
  });
  const route = handler => (req, res) => {
    const user = requireSession(req, res);
    if (user) handler(req, res, user);
  };

  app.get(
    '/api/course/course-cohorts/me',
    route((req, res) =>
      res.json(
        page([
          {
            id: cohort.id,
            course_base_name: cohort.course_base_name,
            status: cohort.status,
            start_date: cohort.start_date,
            end_date: cohort.end_date,
            professor_role: cohort.professor_role,
          },
        ]),
      ),
    ),
  );
  app.get(
    `/api/course/course-cohorts/${DEMO_COHORT_ID}`,
    route((req, res) => res.json(cohort)),
  );
  app.patch(
    `/api/course/course-cohorts/${DEMO_COHORT_ID}`,
    route((req, res) => {
      const { ai_enabled: ai, authoring_enabled: authoring } = req.body ?? {};
      if (typeof ai === 'boolean') cohort.ai_enabled = ai;
      if (typeof authoring === 'boolean') cohort.authoring_enabled = authoring;
      res.json(cohort);
    }),
  );
  app.get(
    `/api/course/course-cohorts/${DEMO_COHORT_ID}/membership`,
    route((req, res, user) =>
      res.json({
        course_cohort_id: DEMO_COHORT_ID,
        role: user.role === 'ADMIN' ? 'PROFESSOR_READ_ONLY' : 'PROFESSOR',
        can_read: true,
        can_write: user.role !== 'ADMIN',
      }),
    ),
  );
  for (const list of ['participants', 'professors', 'enrollments']) {
    app.get(
      `/api/course/course-cohorts/${DEMO_COHORT_ID}/${list}`,
      route((req, res) => res.json(page([]))),
    );
  }
}
