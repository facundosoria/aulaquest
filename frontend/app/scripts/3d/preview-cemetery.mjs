import { createServer } from 'vite';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

// Local visual QA of the real world service, with no authentication or backend changes.
export async function createCemeteryPreviewServer(
  port = 5188,
  cacheDir = 'node_modules/.cache/cemetery-preview',
  watchSource = true,
) {
  const server = await createServer({
    configFile: false,
    cacheDir,
    optimizeDeps: { entries: ['scripts/3d/cemetery-preview.mjs'] },
    server: { host: '127.0.0.1', port, strictPort: true, watch: watchSource ? undefined : null },
    appType: 'custom',
    plugins: [
      {
        name: 'cemetery-preview-assets',
        configureServer(server) {
          server.middlewares.use((request, _response, next) => {
            if (request.url === '/favicon.ico') {
              _response.writeHead(204).end();
              return;
            }
            if (request.url?.startsWith('/assets/')) request.url = '/src' + request.url;
            next();
          });
        },
      },
    ],
  });
  server.middlewares.use('/cemetery', async (_request, response) => {
    response.setHeader('Content-Type', 'text/html');
    response.end(
      await server.transformIndexHtml(
        '/cemetery',
        `<!doctype html>
<html lang="es"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Cementerio · Escenario real</title>
<style>html,body{margin:0;height:100%;overflow:hidden}canvas{display:block;width:100%!important;height:100%!important}</style>
<canvas aria-label="Vista de prueba del escenario de Cementerio"></canvas>
<script type="module" src="/scripts/3d/cemetery-preview.mjs"></script></html>`,
      ),
    );
  });
  await server.listen();
  return server;
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const server = await createCemeteryPreviewServer();
  process.stdout.write(`Cemetery world preview: ${server.resolvedUrls.local[0]}cemetery\n`);
}
