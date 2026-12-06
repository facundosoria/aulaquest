import { execFileSync } from 'node:child_process';

/**
 * Rebuilds the development images before the integration suite runs, so the tests never exercise a
 * stale `tpi-*:dev` image after a Dockerfile or a script of an image changed (the app builds an
 * image only when it is missing). Docker's layer cache makes this cheap when nothing changed.
 * Skips silently when no daemon answers, like the suites themselves; set `TPI_SKIP_IMAGE_BUILD=1`
 * to skip the build.
 */
/** @type {readonly (readonly [tag: string, context: string])[]} */
const IMAGES = [
  ['tpi-ide:dev', 'images/ide'],
  ['tpi-egress-proxy:dev', 'images/egress-proxy'],
  ['tpi-editor-gateway:dev', 'images/editor-gateway'],
];

export default function setup() {
  if (process.env['TPI_SKIP_IMAGE_BUILD'] === '1') return;
  try {
    execFileSync('docker', ['version', '--format', '{{.Server.Version}}'], {
      stdio: 'ignore',
      timeout: 15_000,
    });
  } catch {
    return;
  }
  for (const [tag, context] of IMAGES) {
    try {
      execFileSync('docker', ['build', '--quiet', '--tag', tag, context], {
        stdio: 'ignore',
        timeout: 20 * 60_000,
      });
    } catch {
      console.warn(`[integration] Could not build ${tag}; the tests that need it will skip.`);
    }
  }
}
