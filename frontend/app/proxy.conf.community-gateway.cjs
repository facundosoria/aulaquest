// Gateway dev profile for the Community (Tema 11) screens.
//
// The local profile (proxy.conf.json) sends community straight to :8102 with fixed identity
// headers. tpi-community resolves author names and avatars through the API Gateway (users-service),
// so without a gateway every author shows as a placeholder with no photo.
//
// This profile sends EVERY /api route to the gateway instead, so the session is real: log in with a
// Tema 01 account and the gateway injects the identity. Nothing else of proxy.conf.json is changed.
//
// It targets the local gateway (http://localhost:8080). Set GATEWAY_URL to use another one, e.g. the
// team tailnet (the machine must be joined to nodo-1.red-privada.invalid).
//
// From Git Bash:
//   GATEWAY_URL=http://nodo-2.red-privada.invalid:8080 npx ng serve --port 4200 --proxy-config proxy.conf.community-gateway.cjs
// From PowerShell:
//   $env:GATEWAY_URL="http://nodo-2.red-privada.invalid:8080"; npx ng serve --port 4200 --proxy-config proxy.conf.community-gateway.cjs
const base = require('./proxy.conf.json');

const gatewayUrl = process.env.GATEWAY_URL || 'http://localhost:8080';

const toGateway = () => ({
  target: gatewayUrl,
  secure: false,
  changeOrigin: true,
  // Keeps the session cookies on the dev server host instead of the gateway domain.
  cookieDomainRewrite: { '*': '' },
  logLevel: 'debug',
});

// The gateway routes /api/** without rewriting the path, so every /api rule becomes a plain
// pass-through to it. Keys that are not /api routes keep their original rule.
module.exports = Object.fromEntries(
  Object.entries(base).map(([path, rule]) => [path, path.startsWith('/api') ? toGateway() : rule]),
);
