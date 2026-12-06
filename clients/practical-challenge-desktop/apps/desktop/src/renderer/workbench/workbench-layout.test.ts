import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const indexHtml = readFileSync(resolve(import.meta.dirname, '../index.html'), 'utf8');

describe('VM workbench screen layout', () => {
  it('has one workbench mount point owned by the full-height workbench screen', () => {
    expect(indexHtml.match(/id="workbench-root"/g)).toHaveLength(1);
    expect(indexHtml).toMatch(
      /<main id="screen-workbench" class="workbench-screen"[^>]*>\s*<div id="workbench-root"><\/div>/,
    );
  });
});
