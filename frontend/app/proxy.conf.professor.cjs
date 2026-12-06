// Professor dev profile for G05 (Tema 05 — Desafíos Prácticos).
//
// It reuses the routing of proxy.conf.json and only overrides the identity sent
// on the practical-challenges routes, so the professor authoring endpoints
// (create, edit the statement, sync/remove the template content) are allowed.
//
// Run it with:
//   npm run dev:professor
//
// In production the API Gateway injects the real identity from the session, so
// this profile only exists for local development. Keep proxy.conf.json (student,
// default) and this file free of hardcoded URLs: the target is the same.
const base = require('./proxy.conf.json');

module.exports = {
  ...base,
  '/api/practical-challenge': {
    ...base['/api/practical-challenge'],
    headers: {
      'X-Principal-Type': 'user',
      'X-User-Id': 'dev-professor-1',
      'X-User-Roles': 'PROFESSOR',
    },
  },
};
