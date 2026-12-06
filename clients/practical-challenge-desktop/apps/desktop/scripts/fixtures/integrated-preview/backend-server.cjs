'use strict';
// Technical fixture: a zero-dependency stand-in for one backend of a multi-backend stack. Every
// page names its component, so a probe can tell which upstream a gateway reached. It is CommonJS
// on purpose: the e2e probes pass its source to `node -e` inside a container with no files mounted.
const { createServer } = require('node:http');

async function startBackend({ port = 8080, host = '0.0.0.0', component = 'backend' } = {}) {
  const page = `<!doctype html><title>${component}</title><h1 id="component">${component}</h1>`;
  const server = createServer((_request, response) => {
    response.setHeader('content-type', 'text/html');
    response.end(page);
  });
  await new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(port, host, resolve);
  });
  return {
    port: server.address().port,
    async close() {
      server.closeAllConnections();
      await new Promise((resolve) => server.close(resolve));
    },
  };
}

module.exports = { startBackend };

if (require.main === module || process.argv[1] === undefined) {
  void startBackend({
    port: Number(process.env.PORT ?? 8080),
    component: process.env.COMPONENT ?? 'backend',
  }).then((backend) => {
    console.log(JSON.stringify({ event: 'listening', port: backend.port }));
  });
}
