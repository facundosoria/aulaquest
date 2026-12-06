import { spawn } from 'node:child_process';
import { chmodSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

const script = readFileSync(
  fileURLToPath(new URL('../../../../scripts/container-try.sh', import.meta.url)),
  'utf8',
);

describe.skipIf(process.platform !== 'linux')('Bash demo kit control flow', () => {
  async function run(arch: string, rebuild: boolean) {
    const repo = mkdtempSync(join(tmpdir(), 'tpi-kit-'));
    const bin = join(repo, 'bin');
    const calls = join(repo, 'calls');
    const write = (path: string, value: string) => {
      writeFileSync(path, value);
      chmodSync(path, 0o755);
    };
    mkdirSync(bin);
    mkdirSync(join(repo, 'scripts'));
    mkdirSync(join(repo, 'node_modules/esbuild/bin'), { recursive: true });
    write(join(repo, 'scripts/container-try.sh'), script);
    write(join(bin, 'uname'), '#!/bin/sh\necho Darwin\n');
    write(join(bin, 'xhost'), '#!/bin/sh\nexit 0\n');
    write(
      join(bin, 'docker'),
      `#!/bin/sh
printf '%s\\n' "$*" >> "$KIT_CALLS"
case "$1 $2" in
  'container inspect'|'volume inspect') exit 1 ;;
  'image inspect')
    case "$*" in
      *Architecture*) case "$*" in *tpi-desktop-container*) echo "$KIT_ARCH" ;; *) echo amd64 ;; esac ;;
      *org.tpi.environment*) echo demo-local ;;
      *Id*) echo sha256:test ;;
    esac ;;
esac
exit 0
`,
    );
    // This is an executable esbuild stand-in, like Unix npm ci's native binary. Running it
    // through node must fail, so the test covers the actual orchestration regression.
    write(
      join(repo, 'node_modules/esbuild/bin/esbuild'),
      `#!/bin/sh
printf 'BUNDLE\\n' >> "$KIT_CALLS"
for arg do case "$arg" in --outfile=*) : > "\${arg#--outfile=}" ;; esac; done
`,
    );
    write(
      join(bin, 'node'),
      `#!/bin/sh
case "$1" in
  */mock-server.mjs) sleep 30 & wait ;;
  */print-run-command.mjs)
    shift
    while [ "$#" -gt 0 ]; do
      if [ "$1" = --ui ]; then
        [ "\${2:-}" = xquartz ] || { echo 'the Mac UI mode is missing' >&2; exit 42; }
        echo 'docker run --platform=linux/amd64 demo'
        exit 0
      fi
      shift
    done
    echo 'the Mac UI mode is missing' >&2
    exit 42
    ;;
  *) echo 'node cannot execute a native esbuild binary' >&2; exit 1 ;;
esac
`,
    );
    write(
      join(bin, 'curl'),
      `#!/bin/sh
case "$*" in
  *__mock/state*) echo '{}' ;;
  *) echo '{"code":"ABCD-EFGH"}' ;;
esac
`,
    );
    try {
      const result = await new Promise<{ code: number | null; output: string }>((resolve) => {
        const child = spawn(
          'bash',
          [join(repo, 'scripts/container-try.sh'), rebuild ? '--rebuild' : '--no-build'],
          {
            env: {
              ...process.env,
              PATH: `${bin}:${process.env['PATH'] ?? ''}`,
              KIT_ARCH: arch,
              KIT_CALLS: calls,
            },
          },
        );
        let output = '';
        child.stdout.on('data', (chunk: Buffer) => {
          output += chunk.toString();
        });
        child.stderr.on('data', (chunk: Buffer) => {
          output += chunk.toString();
        });
        child.on('close', (code) => {
          resolve({ code, output });
        });
        child.stdin.end('\n');
      });
      return { ...result, calls: readFileSync(calls, 'utf8') };
    } finally {
      rmSync(repo, { recursive: true, force: true });
    }
  }

  it('bundles natively, prints the Mac command and cleans up without executing it', async () => {
    const result = await run('amd64', true);
    expect(result.code).toBe(0);
    expect(result.calls.match(/BUNDLE/g)).toHaveLength(2);
    expect(result.calls).toContain('build --platform=linux/amd64');
    expect(result.calls).not.toMatch(/^run /m);
    expect(result.output).toContain('docker run --platform=linux/amd64 demo');
    expect(result.output).toContain('Clean.');
  });

  it('refuses a cached ARM image with explicit rebuild advice before starting the mock', async () => {
    const result = await run('arm64', false);
    expect(result.code).toBe(1);
    expect(result.output).toContain('not linux/amd64');
    expect(result.output).toContain('container-try.sh --rebuild');
    expect(result.calls).not.toContain('BUNDLE');
  });
});
