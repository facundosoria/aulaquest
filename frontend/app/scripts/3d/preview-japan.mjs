import { createServer } from 'vite';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

// Local visual QA of the real world service, with no authentication or backend changes.
export async function createJapanPreviewServer(
  port = 5187,
  cacheDir = 'node_modules/.cache/japan-preview',
  base = '/',
) {
  const server = await createServer({
    configFile: false,
    base,
    cacheDir,
    optimizeDeps: { entries: ['scripts/3d/japan-preview.mjs'] },
    server: { host: process.env.WORLD_PILOT_HOST ?? '127.0.0.1', port, strictPort: true },
    appType: 'custom',
    plugins: [
      {
        name: 'japan-preview-assets',
        configureServer(server) {
          server.middlewares.use((request, _response, next) => {
            if (request.url === '/favicon.ico') {
              _response.writeHead(204).end();
              return;
            }
            if (base !== '/' && request.url?.startsWith(`${base}assets/`))
              request.url = `${base}src/${request.url.slice(base.length)}`;
            else if (request.url?.startsWith('/assets/')) request.url = '/src' + request.url;
            next();
          });
        },
      },
    ],
  });
  server.middlewares.use('/japan', async (request, response) => {
    const parameters = new URL(request.url, 'http://preview.invalid').searchParams;
    const pilot = parameters.get('layout') !== 'city';
    const requestedNodes = Number(parameters.get('nodes'));
    const nodes =
      Number.isFinite(requestedNodes) && requestedNodes > 0
        ? Math.min(200, Math.floor(requestedNodes))
        : pilot
          ? 10
          : 1;
    const names = {
      meadow: 'Pradera',
      desert: 'Desierto',
      japan: 'Japón',
      snow: 'Hielo',
      lava: 'Lava',
      space: 'Espacio',
      zombie: 'Zombi',
      cemetery: 'Cementerio',
      cyberpunk: 'Cyberpunk',
      pirate: 'Pirata',
    };
    const title = pilot
      ? `${names[parameters.get('biome')] ?? 'Japón'} · ${nodes} nodos · Piloto`
      : 'Japón · Escenario real';
    response.setHeader('Content-Type', 'text/html');
    response.end(
      await server.transformIndexHtml(
        '/japan',
        `<!doctype html>
<html lang="es"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${title}</title>
<style>html,body{margin:0;height:100%;overflow:hidden}canvas{display:block;width:100%!important;height:100%!important}</style>
<canvas aria-label="Vista de prueba del escenario de Japón"></canvas>
${pilot ? `<p style="position:absolute;left:16px;bottom:12px;margin:0;padding:8px 12px;background:#151d25df;color:white;font:14px system-ui;pointer-events:none">${title} · Datos de prueba, modelos reales</p>` : ''}
<script type="module" src="/scripts/3d/japan-preview.mjs"></script></html>`,
      ),
    );
  });
  if (base === '/world-pilot/')
    server.middlewares.use((request, response, next) => {
      if (new URL(request.url, 'http://preview.invalid').pathname !== '/') {
        next();
        return;
      }
      response.writeHead(302, { Location: `${base}japan?biome=japan&nodes=10` });
      response.end();
    });
  await server.listen();
  return server;
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const server = await createJapanPreviewServer();
  process.stdout.write(`Japan world preview: ${server.resolvedUrls.local[0]}japan\n`);
}
