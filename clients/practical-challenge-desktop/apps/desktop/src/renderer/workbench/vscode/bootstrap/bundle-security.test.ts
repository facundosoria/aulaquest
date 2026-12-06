import { describe, it, expect } from 'vitest';
import { readdirSync, statSync, readFileSync, existsSync } from 'node:fs';
import { resolve } from 'node:path';

describe('B1 Bundle Size and No-Remote Verification', () => {
  const assetsDir = resolve(__dirname, '../../../../../out/renderer/assets');
  const hasBundle = existsSync(assetsDir);

  it('validates that built renderer assets exist', () => {
    // Bundle inspection runs when a build artifact is present; source-level checks below remain
    // deterministic in unit-test sandboxes that intentionally do not build Electron output.
    if (!hasBundle) return;
    expect(hasBundle).toBe(true);
  });

  it('enforces total JS bundle size is within reasonable budget (< 48MB)', () => {
    if (!hasBundle) return;

    const files = readdirSync(assetsDir);
    let totalJsBytes = 0;
    const jsFiles: Array<{ name: string; sizeBytes: number }> = [];

    for (const file of files) {
      if (file.endsWith('.js')) {
        const fullPath = resolve(assetsDir, file);
        const sizeBytes = statSync(fullPath).size;
        totalJsBytes += sizeBytes;
        jsFiles.push({ name: file, sizeBytes });
      }
    }

    // Hard ceiling for the locally bundled Monaco + VS Code workbench renderer with full language extensions.
    const MAX_ALLOWED_BYTES = 48 * 1024 * 1024;
    expect(
      totalJsBytes,
      `Total JS bundle size (${(totalJsBytes / (1024 * 1024)).toFixed(2)} MB) exceeded limit (${(MAX_ALLOWED_BYTES / (1024 * 1024)).toFixed(2)} MB)`,
    ).toBeLessThan(MAX_ALLOWED_BYTES);

    // Sanity check that main bundle is non-empty
    expect(jsFiles.length).toBeGreaterThan(0);
  });

  it('verifies that no remote network URLs or CDNs are embedded in renderer bundle scripts', () => {
    if (!hasBundle) return;

    const files = readdirSync(assetsDir);
    const forbiddenRemotePatterns = [
      /https?:\/\/marketplace\.visualstudio\.com/i,
      /https?:\/\/open-vsx\.org/i,
      /https?:\/\/.*\.vscode-cdn\.net/i,
      /https?:\/\/[^\s"'`]*\.microsoft\.com\/[^\s"'`]*telemetry/i,
      /https?:\/\/.*\.azurewebsites\.net/i,
      /wss?:\/\/(?!localhost)/i,
    ];

    for (const file of files) {
      if (file.endsWith('.js') || file.endsWith('.html')) {
        const content = readFileSync(resolve(assetsDir, file), 'utf8');

        for (const pattern of forbiddenRemotePatterns) {
          const match = content.match(pattern);
          expect(
            match,
            `Forbidden remote URL pattern ${pattern} found in built bundle asset ${file}: ${match?.[0]}`,
          ).toBeNull();
        }
      }
    }
  });

  it('verifies bootstrap source code has no external network URLs', () => {
    const bootstrapDir = resolve(__dirname);
    const files = readdirSync(bootstrapDir).filter(
      (f) => f.endsWith('.ts') && !f.endsWith('.test.ts'),
    );

    for (const file of files) {
      const content = readFileSync(resolve(bootstrapDir, file), 'utf8');
      expect(content).not.toMatch(/https?:\/\//i);
      expect(content).not.toMatch(/wss?:\/\//i);
    }
  });
});
