// AI usage mock profile for the Backoffice "Consumo de IA" screens (Tema 12).
//
// It reuses the routing of proxy.conf.json and only sends /api/llm (the llm-service of Tema 07)
// to the local mock server (mock-server/, port 8001), the same one that serves the mock login.
// Every teammate sees the same numbers: they come from one dataset (see mock-server/ai-consumption-api.mjs).
//
// Run, in two terminals:
//   npm run mock:auth      (login + AI usage mock; AI_MOCK_SCENARIO=empty|error503|forbidden for other states)
//   npm run dev:ai-mock    (this profile)
// Then log in as usuario2@example.com / admin123 (2FA code 000000) and open /admin/ai-consumption.
const base = require('./proxy.conf.json');

// The /api fallback is taken out and put back last, so /api/llm is reached before it.
const { '/api': fallback, ...routes } = base;

module.exports = {
  ...routes,
  '/api/llm': {
    target: 'http://localhost:8001',
    secure: false,
    changeOrigin: true,
    logLevel: 'debug',
  },
  '/api': fallback,
};
