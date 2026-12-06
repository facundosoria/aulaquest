// Theoretical challenges mock profile (teacher feedback, student appeals, the professor's appeals
// inbox and open-answer rubrics).
//
// It reuses proxy.conf.json and only sends /api/theoretical-challenge
// and /api/llm (the rubrics of the open questions) to the local mock server (mock-server/, port 8001),
// the same one that serves the mock login.
//
// Run, in two terminals:
//   THEORY_CORRECTIONS_MOCK=1 npm run mock:auth   (PowerShell: $env:THEORY_CORRECTIONS_MOCK=1; npm run mock:auth)
//   npm run dev:theory-mock                        (this profile)
// Then log in as usuario3@example.com / profesor123 (2FA code 000000).
const base = require('./proxy.conf.json');

// The more specific /api/theoretical-challenge* routes are replaced; the /api fallback goes last.
const {
  '/api/llm': _llm,
  '/api/theoretical-challenge/attempts': _attempts,
  '/api/theoretical-challenge': _theory,
  '/api': fallback,
  ...routes
} = base;

const mock = {
  target: 'http://localhost:8001',
  secure: false,
  changeOrigin: true,
  logLevel: 'debug',
};

module.exports = {
  ...routes,
  '/api/llm': mock,
  '/api/theoretical-challenge': mock,
  '/api': fallback,
};
