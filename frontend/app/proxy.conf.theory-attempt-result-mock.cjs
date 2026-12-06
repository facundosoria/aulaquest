// Result summary of a delivered theoretical attempt, with test data from the mock server.
//
// It reuses proxy.conf.json and sends to the local mock server (mock-server/, port 8001) only the
// route prefixes the screen reads: the attempt itself (Tema 04), Motor's attempt, its summary of the
// items and the title (Tema 03), the account, inventory and ledgers of a course (Accounting) and the
// world of a challenge (Roadmap). Everything else
// follows proxy.conf.json. The mock answers only the test ids
// 00000000-0000-4000-8000-0000000000NN; for any other id it hands the request on to the other
// modules of the same mock server, so a prefix here never hides them.
//
// Run, in two terminals:
//   npm run mock:auth                       (the mock server, with the login)
//   npm run dev:theory-attempt-result-mock  (this profile)
// Then log in as usuario1@example.com / alumno123 (2FA code 000000) and open
//   /challenges/theoretical/attempts/00000000-0000-4000-8000-000000000001
// See DEV_MODE.md for the table of cases.
const base = require('./proxy.conf.json');

const mock = {
  target: 'http://localhost:8001',
  secure: false,
  changeOrigin: true,
  logLevel: 'debug',
};

// Listed before the broader entries of proxy.conf.json (/api/engine-challenge, /api/accounting...),
// which would otherwise take the same paths first.
const mocked = {
  '/api/theoretical-challenge/attempts': mock,
  // `attempts/me` and `attempts/{id}/summary`.
  '/api/engine-challenge/attempts': mock,
  '/api/engine-challenge/challenges': mock,
  '/api/accounting/courses': mock,
  '/api/roadmap/challenges': mock,
};

const { '/api': fallback, ...routes } = base;
const rest = Object.fromEntries(Object.entries(routes).filter(([key]) => !(key in mocked)));

module.exports = {
  ...mocked,
  ...rest,
  '/api': fallback,
};
