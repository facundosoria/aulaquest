// Build-time smoke check of the runtime image: every runtime dependency of the desktop app (the
// ones electron-vite leaves external in the main bundle) must resolve from the directory the main
// bundle runs in, and the WASM files web-tree-sitter loads must exist. Fails the build otherwise,
// instead of crashing at startup with "Cannot find module".
//
// Usage: node check-runtime-deps.cjs <app package dir> <dir of the main bundle>
'use strict';
const { existsSync, readFileSync } = require('node:fs');
const { dirname, join, resolve } = require('node:path');

const [appDir, bundleDir] = process.argv.slice(2).map((p) => resolve(p));
const dependencies = Object.keys(
  JSON.parse(readFileSync(join(appDir, 'package.json'), 'utf8')).dependencies ?? {},
);
if (dependencies.length === 0)
  throw new Error('The desktop package declares no runtime dependency.');

/** The package directory Node would find for `id` when run from `from` (walks up node_modules). */
function locate(id, from) {
  for (let dir = from; ; dir = dirname(dir)) {
    const candidate = join(dir, 'node_modules', id);
    if (existsSync(join(candidate, 'package.json'))) return candidate;
    if (dirname(dir) === dir) return undefined;
  }
}

const missing = [];
for (const id of dependencies) {
  if (locate(id, bundleDir) === undefined) missing.push(id);
}
const wasm = [
  ['web-tree-sitter', 'tree-sitter.wasm'],
  ['tree-sitter-wasms', 'out/tree-sitter-java.wasm'],
  ['tree-sitter-wasms', 'out/tree-sitter-c_sharp.wasm'],
];
for (const [id, file] of wasm) {
  const dir = locate(id, bundleDir);
  if (dir !== undefined && !existsSync(join(dir, file))) missing.push(`${id}/${file}`);
}
if (missing.length > 0) {
  console.error(`Runtime image is missing: ${missing.join(', ')} (looked up from ${bundleDir}).`);
  process.exit(1);
}
console.log(`runtime dependencies resolve from ${bundleDir}: ${dependencies.join(', ')}`);
