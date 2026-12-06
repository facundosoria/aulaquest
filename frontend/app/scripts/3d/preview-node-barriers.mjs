import { createServer } from 'vite';

// Local inspection of the production barrier module; no auth, route or application config changes.
const server = await createServer({
  configFile: false,
  server: { host: '127.0.0.1', port: 5186, strictPort: true },
  appType: 'custom',
});
server.middlewares.use('/node-barriers', async (_request, response) => {
  response.setHeader('Content-Type', 'text/html');
  response.end(
    await server.transformIndexHtml(
      '/node-barriers',
      `<!doctype html>
<html lang="es"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Bloqueos por bioma · Vista local</title>
<style>
  *{box-sizing:border-box}body{margin:0;background:#18272e;color:#e5edef;font:16px system-ui}
  header{padding:20px 28px}h1{font-size:24px;margin:0 0 6px}p{margin:0;color:#b4c4ca}
  main{display:grid;grid-template-columns:repeat(5,minmax(0,1fr));gap:2px}
  section{position:relative;aspect-ratio: .88;overflow:hidden;background:#25353e}
  h2{position:absolute;top:0;left:0;right:0;margin:0;padding:14px;font-size:16px;z-index:1;background:#18272edd}
  canvas{display:block;width:100%;height:100%}
  body.single main{grid-template-columns:1fr;max-width:640px;margin:auto}body.single section{aspect-ratio:.9}@media(max-width:760px){main{grid-template-columns:repeat(2,minmax(0,1fr))}header{padding:16px}h1{font-size:20px}}
</style>
<header><h1>Bloqueos temáticos de nodos</h1><p>Modelos y bloqueos reales del juego · clic en un mapa para desbloquear o volver a bloquear</p></header>
<main></main>
<script type="module" src="/scripts/3d/node-barriers-preview.mjs"></script></html>`,
    ),
  );
});
await server.listen();
process.stdout.write('Node barrier preview: http://127.0.0.1:5186/node-barriers\n');
