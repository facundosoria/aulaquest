// CSAT / NPS KPI mock profile for the Backoffice "KPIs de satisfacción" screen (Tema 12).
//
// It reuses the routing of proxy.conf.json and only sends the platform KPI endpoint, and the open
// comments of a cohort survey, to the local mock server (mock-server/, port 8001), the same one that
// serves the mock login. The rest of /api/backoffice and /api/course still goes where
// proxy.conf.json sends it. These routes go first: the proxy takes the first rule that matches, and
// /api/backoffice would otherwise capture the KPI one.
//
// Run, in two terminals:
//   npm run mock:auth      (login + KPI mock)
//   npm run dev:kpi-mock   (this profile)
// Then log in as usuario2@example.com / admin123 (2FA code 000000) and open /admin/reports/kpis.
const base = require('./proxy.conf.json');

const toMock = {
  target: 'http://localhost:8001',
  secure: false,
  changeOrigin: true,
  logLevel: 'debug',
};

module.exports = {
  '/api/backoffice/reports/platform': toMock,
  // The open comments of a cohort survey, which the screen reads from T02 (Cursos).
  '/api/course/course-cohorts/*/survey/analytics/**': toMock,
  ...base,
};
