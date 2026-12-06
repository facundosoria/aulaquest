// Empaqueta el recorrido (los módulos de Desktop usan imports sin extensión) y lo corre con Node.
// Uso: node apps/desktop/scripts/e2e-local/run.mjs     (desde la raíz del repositorio; necesita Docker)
import { spawnSync } from 'node:child_process';
import { mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { build } from 'esbuild';

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, '..', '..', '..', '..');
const out = join(root, '.screenshots', 'e2e');
mkdirSync(out, { recursive: true });

await build({
  entryPoints: [join(here, 'run.ts')],
  outfile: join(out, 'run.mjs'),
  bundle: true,
  format: 'esm',
  platform: 'node',
  target: 'node22',
  logLevel: 'warning',
  alias: {
    '@tpi/agent': join(root, 'agent', 'src', 'index.ts'),
    '@tpi/contracts': join(root, 'packages', 'contracts', 'src', 'index.ts'),
    '@tpi/core/assessment-telemetry': join(
      root,
      'packages',
      'core',
      'src',
      'assessment-telemetry.ts',
    ),
    '@tpi/core': join(root, 'packages', 'core', 'src', 'index.ts'),
  },
  // zod y compañía se resuelven desde node_modules al empaquetar; los módulos nativos de Node quedan afuera.
  banner: {
    js: "import { createRequire } from 'node:module'; const require = createRequire(import.meta.url);",
  },
});

const result = spawnSync(process.execPath, [join(out, 'run.mjs')], { stdio: 'inherit', cwd: root });
process.exit(result.status ?? 1);
