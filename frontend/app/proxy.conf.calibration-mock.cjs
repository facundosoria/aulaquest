// Calibration mock profile (Tema 07): Curso → IA → Calibración without any backend.
//
// It reuses the routing of proxy.conf.json and sends /api/users (login), /api/course (one demo
// cohort) and /api/llm (calibration and rubric authoring) to the local mock server (port 8001).
//
// Run, in two terminals:
//   npm run mock:calibration     (mock server with the demo cohort)
//   npm run dev:calibration-mock (this profile)
// Then log in as usuario3@example.com / profesor123 (2FA code 000000) and open
// /courses/calibration-demo/ai-consumption/calibration.
const base = require('./proxy.conf.json');

const { '/api': fallback, ...routes } = base;
const mock = { target: 'http://localhost:8001', secure: false, changeOrigin: true };

module.exports = {
  // Roadmap names the challenges of the course in the "Desafíos del curso" section; the rest of
  // /api/roadmap keeps the routing of proxy.conf.json. First key wins, so this one goes first.
  '^/api/roadmap/courses/[^/]+/challenges$': mock,
  ...routes,
  '/api/users': mock,
  '/api/course': mock,
  '/api/llm': mock,
  '/api': fallback,
};
