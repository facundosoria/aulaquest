// Market mock profile for local development with mocked auctions, coins and courses.
// Run mock server with: npm run mock:auth
// Run frontend with: npm run dev:market
const base = require('./proxy.conf.json');

const { '/api': fallback, ...routes } = base;

module.exports = {
  ...routes,
  '/api/market': {
    target: 'http://localhost:8001',
    secure: false,
    changeOrigin: true,
    logLevel: 'debug',
    headers: {
      'X-Principal-Type': 'user',
      'X-User-Id': '00000000-0000-4000-8000-000000000004',
      'X-User-Roles': 'STUDENT',
    },
  },
  '/api/accounting': {
    target: 'http://localhost:8001',
    secure: false,
    changeOrigin: true,
    logLevel: 'debug',
  },
  '/course': {
    target: 'http://localhost:8001',
    secure: false,
    changeOrigin: true,
    logLevel: 'debug',
  },
  '/api/course': {
    target: 'http://localhost:8001',
    secure: false,
    changeOrigin: true,
    logLevel: 'debug',
  },
  '/api': fallback,
};
