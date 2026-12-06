// Construye el arnés: un bundle del renderer (JS + CSS) y un HTML con el marco real de la app (src/renderer/index.html).
// Uso: node apps/desktop/scripts/sql-screen-harness/build.mjs
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { build } from 'esbuild';

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, '..', '..', '..', '..');
const out = join(root, '.screenshots', 'harness');
mkdirSync(out, { recursive: true });

// Monaco crea su worker con `?worker&inline` (una convención de Vite): en el arnés no hace falta, el editor corre sin él.
const noWorker = {
  name: 'no-worker',
  setup(b) {
    b.onResolve({ filter: /\?worker&inline$/ }, (args) => ({
      path: args.path,
      namespace: 'no-worker',
    }));
    b.onLoad({ filter: /.*/, namespace: 'no-worker' }, () => ({
      contents:
        'export default class NoWorker { constructor() { throw new Error("no worker in the harness"); } }',
      loader: 'js',
    }));
  },
};

await build({
  entryPoints: [join(here, 'entry.ts')],
  outfile: join(out, 'harness.js'),
  bundle: true,
  format: 'iife',
  platform: 'browser',
  target: 'chrome140',
  logLevel: 'warning',
  loader: {
    '.ttf': 'dataurl',
    '.woff': 'dataurl',
    '.woff2': 'dataurl',
    '.svg': 'dataurl',
    '.png': 'dataurl',
  },
  alias: {
    '@tpi/contracts': join(root, 'packages', 'contracts', 'src', 'index.ts'),
    '@tpi/core': join(root, 'packages', 'core', 'src', 'index.ts'),
  },
  plugins: [noWorker],
});

// El marco es el index.html real, sin su script ni su CSP (el arnés carga un bundle local).
let html = readFileSync(join(root, 'apps', 'desktop', 'src', 'renderer', 'index.html'), 'utf8');
html = html
  .replace(/<script[\s\S]*?<\/script>/g, '')
  .replace(/<meta[^>]*Content-Security-Policy[^>]*>/i, '');
html = html.replace('</head>', '<link rel="stylesheet" href="harness.css" /></head>');
html = html.replace('</body>', '<script src="harness.js"></script></body>');
writeFileSync(join(out, 'index.html'), html);
console.log(`harness built in ${out}`);
