import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

const mainDir = fileURLToPath(new URL('../../apps/desktop/src/main', import.meta.url));

// The VM runtime must never depend on a container engine (Docker, Colima, docker.sock).
const FORBIDDEN = [/docker\.sock/i, /\bcolima\b/i, /\bdocker\s+(run|exec|ps|info|pull)\b/i];

function vmSources(dir: string): string[] {
  return readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const path = join(dir, entry.name);
    if (entry.isDirectory()) {
      return entry.name === 'adapters' ? vmSources(path) : [];
    }
    const isVmFile = /(^|\/)vm-[^/]*\.ts$/.test(path) || /\.vm\.ts$/.test(path);
    return isVmFile && !/\.test\.ts$/.test(path) ? [path] : [];
  });
}

describe('VM runtime has no container-engine dependency', () => {
  const files = vmSources(mainDir);

  it('finds the VM sources it is meant to scan', () => {
    expect(files.length).toBeGreaterThan(3);
  });

  it.each(files)('%s references no container engine', (file) => {
    const content = readFileSync(file, 'utf8');
    for (const pattern of FORBIDDEN) {
      expect(content, `${file} matches ${pattern.source}`).not.toMatch(pattern);
    }
  });
});
