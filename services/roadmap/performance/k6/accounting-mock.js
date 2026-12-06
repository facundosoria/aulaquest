const http = require('node:http');

const port = Number(process.env.LOAD_ACCOUNTING_PORT || 18081);
let requests = 0;

http.createServer((request, response) => {
  if (!request.url.endsWith('/lives-availability')) {
    response.writeHead(404);
    response.end();
    return;
  }
  if (request.headers.authorization !== 'Bearer local-load-test-token') {
    response.writeHead(401);
    response.end();
    return;
  }
  requests += 1;
  console.log(`Accounting lives-availability requests: ${requests}`);
  response.writeHead(200, { 'Content-Type': 'application/json' });
  response.end(JSON.stringify({ currentLives: 2, reservedLives: 1 }));
}).listen(port, '127.0.0.1', () => {
  console.log(`Accounting mock listening on http://127.0.0.1:${port}`);
});
