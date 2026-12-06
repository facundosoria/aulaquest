#!/usr/bin/env node
import { build } from 'esbuild';
import { mkdir, rm } from 'node:fs/promises';
import { resolve, dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { STRING_WELL_FORMED_POLYFILL } from './string-well-formed-polyfill.mjs';

const run = promisify(execFile);
const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '../../..');
export async function bundleAgent({ entry, outfile, aliases = {} }) {
  await build({
    absWorkingDir: ROOT,
    entryPoints: [entry],
    bundle: true,
    platform: 'node',
    format: 'esm',
    target: 'node18',
    outfile,
    packages: 'bundle',
    banner: {
      js: `${STRING_WELL_FORMED_POLYFILL}\nimport { createRequire } from 'node:module'; const require = createRequire(import.meta.url);`,
    },
    alias: aliases,
  });
}
export async function buildAppDisk(arch, outDir) {
  if (!['aarch64', 'x86_64'].includes(arch)) throw new Error(`unsupported architecture: ${arch}`);
  const stage = resolve(outDir, 'app-stage');
  await rm(stage, { recursive: true, force: true });
  await mkdir(stage, { recursive: true });
  await bundleAgent({
    entry: 'images/guest/agent/src/main.mjs',
    outfile: join(stage, 'guest-agent.mjs'),
  });
  // Spawned by path from the agent (tpi-fsd-client.mjs), so it must ship as its own file next to the bundle.
  await bundleAgent({
    entry: 'images/guest/agent/src/tpi-fsd.mjs',
    outfile: join(stage, 'tpi-fsd.mjs'),
  });
  await bundleAgent({
    entry: 'agent/src/main.ts',
    outfile: join(stage, 'telemetry-agent.mjs'),
    aliases: {
      '@tpi/contracts': resolve(ROOT, 'packages/contracts/src/index.ts'),
      '@tpi/core/assessment-telemetry': resolve(ROOT, 'packages/core/src/assessment-telemetry.ts'),
      '@tpi/core': resolve(ROOT, 'packages/core/src/index.ts'),
    },
  });
  const output = resolve(outDir, 'app.squashfs');
  await run('mksquashfs', [
    stage,
    output,
    '-noappend',
    '-all-root',
    '-comp',
    'xz',
    '-mkfs-time',
    '0',
    '-all-time',
    '0',
  ]);
  await rm(stage, { recursive: true, force: true });
  return output;
}
if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  const [arch = 'aarch64', out = resolve(ROOT, 'out/guest/aarch64')] = process.argv.slice(2);
  buildAppDisk(arch, resolve(out))
    .then((output) => console.log(`app disk: ${output}`))
    .catch((error) => {
      console.error(`app-disk: ${error.message}`);
      process.exitCode = 1;
    });
}
