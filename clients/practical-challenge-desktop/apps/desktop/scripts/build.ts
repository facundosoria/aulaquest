import { spawnSync } from 'node:child_process';
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { dirname, join } from 'node:path';
import { build } from 'esbuild';

const packaged = process.argv.includes('--packaged') || process.env['TPI_PACKAGED_TARGET'] === '1';
const releaseCheck = process.env['TPI_RUNTIME'] === 'container';
const checkArgs = ['out/packaging-check.mjs', ...(packaged ? ['--packaged'] : [])];
if (releaseCheck) {
  await build({
    entryPoints: ['scripts/check-packaged-build.ts'],
    bundle: true,
    platform: 'node',
    format: 'esm',
    tsconfig: 'tsconfig.json',
    outfile: 'out/packaging-check.mjs',
    logLevel: 'warning',
  });
  const check = spawnSync(process.execPath, checkArgs, { stdio: 'inherit' });
  if (check.status !== 0) process.exit(check.status ?? 1);
}
const require = createRequire(import.meta.url);
const cli = join(dirname(require.resolve('electron-vite/package.json')), 'bin/electron-vite.js');
const result = spawnSync(process.execPath, [cli, 'build'], {
  stdio: 'inherit',
  env: { ...process.env, ...(packaged ? { TPI_PACKAGED_TARGET: '1' } : {}) },
});
if (result.error) throw result.error;
if (result.status === 0 && releaseCheck) {
  const check = spawnSync(process.execPath, [...checkArgs, '--bundle'], { stdio: 'inherit' });
  if (check.status !== 0) process.exit(check.status ?? 1);
}
if (result.status === 0 && existsSync(join('out', 'preload'))) {
  // Los preloads corren con sandbox: un `require("./...")` o un chunk compartido impide que carguen y
  // `window.tpi` desaparece. Cada preload tiene que quedar en un solo archivo.
  const dir = join('out', 'preload');
  const relative = /(?:require\(|from\s*|import\s*\(?\s*)["']\.{1,2}\//;
  const offenders = [
    ...(existsSync(join(dir, 'chunks')) ? ['chunks/'] : []),
    ...readdirSync(dir).filter(
      (file) => file.endsWith('.js') && relative.test(readFileSync(join(dir, file), 'utf8')),
    ),
  ];
  if (offenders.length > 0) {
    console.error(
      `Preload no autocontenido (${offenders.join(', ')}): con sandbox no puede cargar archivos relativos.`,
    );
    process.exit(1);
  }
}
process.exit(result.status ?? 1);
