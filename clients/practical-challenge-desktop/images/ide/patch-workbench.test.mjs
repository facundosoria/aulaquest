import { mkdirSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { patchWorkbench, patchTree } from './patch-workbench.mjs';

const WORKBENCH_4_140 = readFileSync(
  new URL('./fixtures/workbench-4.140.html', import.meta.url),
  'utf8',
);
const FILE = 'tpi-overlay.abc1234567.js';
const WORKBENCH_LINE =
  '<script type="module" src="{{WORKBENCH_WEB_BASE_URL}}/out/vs/code/browser/workbench/workbench.js"></script>';

describe('patchWorkbench', () => {
  it('inserts the module script right after workbench.js', () => {
    const out = patchWorkbench(WORKBENCH_4_140, FILE);
    const tag = `<script type="module" src="{{WORKBENCH_WEB_BASE_URL}}/out/vs/code/browser/tpi/${FILE}"></script>`;
    expect(out).toContain(`${WORKBENCH_LINE}\n\t${tag}`);
    expect(out.split(tag)).toHaveLength(2);
    // Nothing else changed.
    expect(out.replace(`\n\t${tag}`, '')).toBe(WORKBENCH_4_140);
  });

  it('fails when the workbench.js line is missing', () => {
    const changed = WORKBENCH_4_140.replace('workbench/workbench.js', 'workbench/main.js');
    expect(() => patchWorkbench(changed, FILE)).toThrow(/workbench\.html layout changed/);
  });

  it('fails when already patched', () => {
    const once = patchWorkbench(WORKBENCH_4_140, FILE);
    expect(() => patchWorkbench(once, FILE)).toThrow(/workbench\.html layout changed/);
  });

  it('fails on a file name that is not a hashed overlay bundle', () => {
    expect(() => patchWorkbench(WORKBENCH_4_140, '../evil.js')).toThrow(/overlay file name/);
  });

  it('fails when a CSP meta would block a same-origin module script', () => {
    const csp = '<meta http-equiv="Content-Security-Policy" content="script-src \'none\'">';
    const html = WORKBENCH_4_140.replace('<head>', `<head>\n${csp}`);
    expect(() => patchWorkbench(html, FILE)).toThrow(/Content-Security-Policy/);
    const ok = WORKBENCH_4_140.replace(
      '<head>',
      `<head>\n<meta http-equiv="Content-Security-Policy" content="script-src 'self' 'nonce-x'">`,
    );
    expect(() => patchWorkbench(ok, FILE)).not.toThrow();
  });
});

describe('patchTree', () => {
  const setup = ({ withOverlay = true, withHtml = true } = {}) => {
    const root = mkdtempSync(join(tmpdir(), 'tpi-patch-'));
    const workbenchDir = join(root, 'out/vs/code/browser/workbench');
    const tpiDir = join(root, 'out/vs/code/browser/tpi');
    mkdirSync(workbenchDir, { recursive: true });
    if (withHtml) writeFileSync(join(workbenchDir, 'workbench.html'), WORKBENCH_4_140);
    if (withOverlay) {
      mkdirSync(tpiDir, { recursive: true });
      writeFileSync(join(tpiDir, FILE), '/* overlay */');
      writeFileSync(join(tpiDir, 'overlay.json'), JSON.stringify({ file: FILE }));
    }
    return {
      root,
      manifest: join(tpiDir, 'overlay.json'),
      html: join(workbenchDir, 'workbench.html'),
    };
  };

  it('patches the file in the tree', () => {
    const { root, manifest, html } = setup();
    patchTree(root, manifest);
    expect(readFileSync(html, 'utf8')).toContain(`browser/tpi/${FILE}"></script>`);
  });

  it('fails when the destination directory or the overlay is missing', () => {
    const missing = setup({ withOverlay: false });
    expect(() => patchTree(missing.root, missing.manifest)).toThrow();
    const noHtml = setup({ withHtml: false });
    expect(() => patchTree(noHtml.root, noHtml.manifest)).toThrow(/workbench\.html/);
  });
});
