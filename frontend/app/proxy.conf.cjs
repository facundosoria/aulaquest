// Local dev proxy (`npm run dev`): `proxy.conf.json` plus the entries that need the identity of the
// person signed in, read from the session cookies published by `publishDevGatewayIdentity`.
// - `/api/notifications` (chat, bell, SSE and STOMP): the browser cannot set the gateway identity
//   headers on WebSocket or EventSource.
// - `/api/llm/v1/help` (Help Center and help assistant): llm-service picks the manual by the role
//   of the caller, so each role must read its own manual instead of the fixed docente of `/api/llm`.
const base = require('./proxy.conf.json');

function readCookie(header, name) {
  const source = String(header || '');
  for (const part of source.split(';')) {
    const separator = part.indexOf('=');
    if (separator < 0) continue;
    const key = part.slice(0, separator).trim();
    if (key !== name) continue;
    return decodeURIComponent(part.slice(separator + 1).trim());
  }
  return '';
}

function applyIdentity(proxyReq, req) {
  const userId = readCookie(req.headers.cookie, 'fu_dev_uid');
  if (!userId) return;
  const roles = readCookie(req.headers.cookie, 'fu_dev_roles') || 'STUDENT';
  proxyReq.setHeader('X-Principal-Type', 'user');
  proxyReq.setHeader('X-User-Id', userId);
  proxyReq.setHeader('X-User-Roles', roles);
}

const notifications = base['/api/notifications'];
if (notifications) {
  const previous = notifications.configure;
  notifications.configure = proxy => {
    if (typeof previous === 'function') previous(proxy);
    proxy.on('proxyReq', applyIdentity);
    proxy.on('proxyReqWs', applyIdentity);
  };
}

// Goes before `/api/llm`, the first matching entry wins. Same llm-service, without the fixed identity.
const llm = base['/api/llm'];
const help = llm
  ? {
      '/api/llm/v1/help': {
        target: llm.target,
        secure: llm.secure,
        changeOrigin: llm.changeOrigin,
        configure: proxy => proxy.on('proxyReq', applyIdentity),
      },
    }
  : {};

module.exports = { ...help, ...base };
