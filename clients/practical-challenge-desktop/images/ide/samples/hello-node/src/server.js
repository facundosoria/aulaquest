import http from 'node:http';

const port = Number(process.env.PORT ?? 4200);

const server = http.createServer((_request, response) => {
  response.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
  response.end(`<!doctype html>
<html lang="en">
  <head>
    <meta charset="utf-8" />
    <meta name="viewport" content="width=device-width, initial-scale=1" />
    <title>Hello Node Preview</title>
    <style>
      :root { color-scheme: dark; font-family: system-ui, sans-serif; }
      body { display: grid; min-height: 100vh; place-items: center; margin: 0; background: #101827; color: #e5eefc; }
      main { max-width: 36rem; padding: 2.5rem; border: 1px solid #2f4c70; border-radius: 1rem; background: #17243a; box-shadow: 0 1rem 3rem #0006; }
      h1 { margin-top: 0; color: #7dd3fc; }
      code { color: #fbbf24; }
    </style>
  </head>
  <body>
    <main>
      <h1>Hello from Node</h1>
      <p>The Electron preview is reaching the Node toolchain.</p>
      <p>Change <code>src/server.js</code>, restart <code>npm start</code>, and refresh this window.</p>
      <small>Rendered at ${new Date().toISOString()}</small>
    </main>
  </body>
</html>`);
});

server.listen(port, '0.0.0.0', () => {
  console.log(`Preview listening on http://0.0.0.0:${String(port)}`);
});
