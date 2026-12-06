#!/usr/bin/env node
// Build-time injection of the assistant overlay into the code-server workbench (the robot).
//
// The overlay is a script bundled by `agent/build.mjs` as `tpi-overlay.<10 hex>.js` (the hash is in the name
// because code-server serves static files with a one-year cache and its commit does not change when our
// script does). It is copied to `out/vs/code/browser/tpi/` and this script adds a same-origin
// `<script type="module">` after `workbench.js` in `workbench.html`. Like `strip-ai.mjs`, it fails the build
// when the layout of the release changed, so a bump of code-server cannot silently ship an image without
// the overlay (or with it twice).
//
// Usage: node patch-workbench.mjs <path to lib/vscode> <path to overlay.json>
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

export const WORKBENCH_HTML = 'out/vs/code/browser/workbench/workbench.html';
export const OVERLAY_DIR = 'out/vs/code/browser/tpi';
const OVERLAY_FILE_PATTERN = /^tpi-overlay\.[0-9a-f]{10}\.js$/;
const WORKBENCH_SCRIPT =
  /<script type="module" src="\{\{WORKBENCH_WEB_BASE_URL\}\}\/out\/vs\/code\/browser\/workbench\/workbench\.js"><\/script>/;
const CSP_META = /<meta[^>]+http-equiv="Content-Security-Policy"[^>]*content="([^"]*)"/i;

const layoutError = (reason) => new Error(`workbench.html layout changed: ${reason}`);

/** Returns `html` with the overlay script right after `workbench.js`; throws if the layout is not the expected one. */
export function patchWorkbench(html, file) {
  if (!OVERLAY_FILE_PATTERN.test(file))
    throw new Error(`overlay file name is not tpi-overlay.<10 hex>.js: ${file}`);
  if (html.includes('tpi-overlay')) throw layoutError('it already references tpi-overlay');
  const match = WORKBENCH_SCRIPT.exec(html);
  if (!match) throw layoutError('the workbench.js script line was not found');
  const csp = CSP_META.exec(html);
  if (csp) {
    const scriptSrc = /(?:^|;)\s*script-src([^;]*)/.exec(csp[1]);
    if (scriptSrc && !/'self'/.test(scriptSrc[1])) {
      throw layoutError(
        "its Content-Security-Policy script-src does not allow 'self', so the overlay would be blocked",
      );
    }
  }
  const tag = `<script type="module" src="{{WORKBENCH_WEB_BASE_URL}}/out/${OVERLAY_DIR.slice('out/'.length)}/${file}"></script>`;
  const end = match.index + match[0].length;
  return `${html.slice(0, end)}\n\t${tag}${html.slice(end)}`;
}

/** Patches `<root>/out/.../workbench.html` for the overlay named in `manifestFile` and checks the result. */
export function patchTree(root, manifestFile) {
  const htmlFile = join(root, WORKBENCH_HTML);
  if (!existsSync(htmlFile)) throw new Error(`${htmlFile} not found (workbench.html)`);
  if (!existsSync(manifestFile)) throw new Error(`${manifestFile} not found`);
  const { file } = JSON.parse(readFileSync(manifestFile, 'utf8'));
  const overlayDir = join(root, OVERLAY_DIR);
  if (!existsSync(join(overlayDir, String(file))))
    throw new Error(`${join(overlayDir, String(file))} not found`);
  writeFileSync(htmlFile, patchWorkbench(readFileSync(htmlFile, 'utf8'), file));
  if (!readFileSync(htmlFile, 'utf8').includes(`/${file}"></script>`))
    throw new Error('the overlay script is not in workbench.html');
  console.log(`patch-workbench: ${file} injected into workbench.html`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const root = process.argv[2] ?? '/opt/code-server/lib/vscode';
  patchTree(root, process.argv[3] ?? join(root, OVERLAY_DIR, 'overlay.json'));
}
