import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync, readdirSync } from 'node:fs';

/**
 * Red has two tokens on purpose: `--urgent` is tuned to read as text on each theme's surfaces, while
 * `--accent-danger` is for borders, fills and tints. Text set in `--accent-danger` can fall under the
 * 4.5:1 contrast the text needs, so it must use `--urgent`.
 */
describe('danger colour use', () => {
  const root = 'projects/tpi-ui/lib';

  it('sets no text colour with --accent-danger', () => {
    const files = (readdirSync(root, { recursive: true }) as string[]).filter(f =>
      f.endsWith('.css'),
    );
    const offenders = files.flatMap(file =>
      (readFileSync(`${root}/${file}`, 'utf8') as string)
        .split(/\r?\n/)
        .filter(line => /^\s*color:\s*var\(--accent-danger\b(?!-)/.test(line))
        .map(line => `${file}: ${line.trim()}`),
    );
    expect(offenders).toEqual([]);
  });
});
