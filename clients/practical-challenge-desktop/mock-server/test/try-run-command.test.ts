import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { printRunCommand } from '../src/try-run-command';

const ID = `sha256:${'ab'.repeat(32)}`;
const CODE = '7KQX-M2XP';

describe('try-run-command', () => {
  describe('printRunCommand', () => {
    it('returns exitCode 0 for valid input', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE]);
      expect(result.exitCode).toBe(0);
    });

    it('returns stdout with command', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE]);
      expect(result.stdout.trimEnd().length).toBeGreaterThan(0);
    });

    it('returns empty stderr for valid input', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE]);
      expect(result.stderr).toBe('');
    });

    it('requires --image', () => {
      const result = printRunCommand(['--code', CODE]);
      expect(result.exitCode).toBe(2);
      expect(result.stderr).toContain('--image and --code are required');
    });

    it('requires --code', () => {
      const result = printRunCommand(['--image', ID]);
      expect(result.exitCode).toBe(2);
      expect(result.stderr).toContain('--image and --code are required');
    });

    it('rejects unknown options', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE, '--unknown', 'value']);
      expect(result.exitCode).toBe(2);
      expect(result.stderr).toContain('unexpected argument');
    });

    it('rejects missing value for option', () => {
      const result = printRunCommand(['--image']);
      expect(result.exitCode).toBe(2);
    });

    it('validates --shell values', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE, '--shell', 'invalid']);
      expect(result.exitCode).toBe(2);
      expect(result.stderr).toContain('--shell must be powershell, cmd or bash');
    });

    it('validates --layout values', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE, '--layout', 'invalid']);
      expect(result.exitCode).toBe(2);
      expect(result.stderr).toContain('--layout must be single or multi');
    });

    it('defaults shell to powershell', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE]);
      expect(result.exitCode).toBe(0);
      expect(result.stdout).not.toContain('MSYS_NO_PATHCONV');
      expect(result.stdout).toContain('`');
    });

    it('defaults layout to multi', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE]);
      expect(result.exitCode).toBe(0);
      expect(result.stdout).toContain('\n');
    });

    it('accepts single layout', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE, '--layout', 'single']);
      expect(result.exitCode).toBe(0);
      expect(result.stdout.trimEnd()).not.toContain('\n');
    });

    it('accepts multi layout', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE, '--layout', 'multi']);
      expect(result.exitCode).toBe(0);
    });

    it('accepts powershell shell', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE, '--shell', 'powershell']);
      expect(result.exitCode).toBe(0);
    });

    it('accepts cmd shell', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE, '--shell', 'cmd']);
      expect(result.exitCode).toBe(0);
    });

    it('accepts bash shell', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE, '--shell', 'bash']);
      expect(result.exitCode).toBe(0);
    });

    it('handles volume option', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE, '--volume', 'my-volume']);
      expect(result.exitCode).toBe(0);
    });

    it('returns exitCode 2 for usage error with usage message', () => {
      const result = printRunCommand([]);
      expect(result.exitCode).toBe(2);
      expect(result.stderr).toContain('usage:');
    });

    it('returns exitCode 1 for builder error', () => {
      // An image ref that the builder rejects (not pinned by digest)
      const result = printRunCommand(['--image', 'ubuntu:latest', '--code', CODE]);
      expect(result.exitCode).toBe(1);
    });

    it('rejects a pairing code that is not in XXXX-XXXX format', () => {
      const result = printRunCommand(['--image', ID, '--code', 'ABC123']);
      expect(result.exitCode).toBe(1);
    });
  });

  describe('printRunCommand (try-it kit, C7) — original assertions', () => {
    it('prints the builder command for the requested shell and layout', () => {
      const result = printRunCommand([
        '--image',
        ID,
        '--code',
        CODE,
        '--volume',
        'tpi-try-data',
        '--shell',
        'powershell',
        '--layout',
        'single',
      ]);
      expect(result.exitCode).toBe(0);
      expect(result.stdout).toMatch(/^docker run --rm --name tpi-desktop /);
      expect(result.stdout).toContain('-v tpi-try-data:/data');
      expect(result.stdout).toContain('-e TPI_PAIRING_CODE=7KQX-M2XP');
      expect(result.stdout.trimEnd().endsWith(ID)).toBe(true);
      expect(result.stdout.trimEnd()).not.toContain('\n');
    });

    it('defaults to the multi-line PowerShell form', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE]);
      expect(result.exitCode).toBe(0);
      expect(result.stdout).toContain(' `\n');
    });

    it('refuses a missing or unknown option and an invalid value, with the builder message', () => {
      expect(printRunCommand(['--code', CODE]).exitCode).toBe(2);
      expect(printRunCommand(['--image', ID, '--code', CODE, '--x', 'y']).exitCode).toBe(2);
      expect(printRunCommand(['--image', ID, '--code', CODE, '--shell', 'zsh']).exitCode).toBe(2);
      const bad = printRunCommand(['--image', 'tpi-desktop-container:demo', '--code', CODE]);
      expect(bad.exitCode).toBe(1);
      expect(bad.stderr).toMatch(/pinned by digest/);
      expect(bad.stdout).toBe('');
    });

    it('refuses an option without a value and a bad layout or volume', () => {
      expect(printRunCommand(['--image', ID, '--code']).exitCode).toBe(2);
      expect(printRunCommand(['--image', ID, '--code', CODE, '--layout', 'wide']).exitCode).toBe(2);
      const volume = printRunCommand(['--image', ID, '--code', CODE, '--volume', 'a b;rm']);
      expect(volume.exitCode).toBe(1);
      expect(volume.stderr).not.toContain('rm');
    });

    it('prints the bash form with MSYS_NO_PATHCONV for the bash twin', () => {
      const result = printRunCommand(['--image', ID, '--code', CODE, '--shell', 'bash']);
      expect(result.exitCode).toBe(0);
      expect(result.stdout).toMatch(/^MSYS_NO_PATHCONV=1 docker run /);
      expect(result.stdout).toContain(' \\\n');
    });
  });
});

describe('printRunCommand native Linux window (x11)', () => {
  const base = ['--image', ID, '--code', '7KQX-M2XP', '--shell', 'bash'];
  const x11 = ['--ui', 'x11', '--hostname', 'my-laptop', '--xauthority', '/home/ana/.Xauthority'];

  it('prints the x11 wiring instead of the WSLg one', () => {
    const result = printRunCommand([...base, ...x11]);
    expect(result.exitCode).toBe(0);
    expect(result.stdout).toContain('--hostname my-laptop');
    expect(result.stdout).toContain('-e DISPLAY=:0 -e XAUTHORITY=/tmp/.Xauthority');
    expect(result.stdout).toContain('-v /home/ana/.Xauthority:/tmp/.Xauthority:ro');
    expect(result.stdout).not.toMatch(/wslg|WAYLAND/);
  });

  it('passes the display through', () => {
    const result = printRunCommand([...base, ...x11, '--display', ':1']);
    expect(result.stdout).toContain('-e DISPLAY=:1 ');
  });

  it('keeps wslg as the default and accepts --ui wslg', () => {
    expect(printRunCommand([...base, '--ui', 'wslg']).stdout).toBe(printRunCommand(base).stdout);
    expect(printRunCommand(base).stdout).toContain('/mnt/wslg');
  });

  it('needs the hostname and the xauthority with x11, and refuses an unknown ui', () => {
    expect(printRunCommand([...base, '--ui', 'x11', '--hostname', 'h']).exitCode).toBe(2);
    expect(printRunCommand([...base, '--ui', 'x11', '--xauthority', '/a/b']).exitCode).toBe(2);
    expect(printRunCommand([...base, '--ui', 'web']).exitCode).toBe(2);
  });

  it('refuses invalid values with the builder message', () => {
    const bad = printRunCommand([
      ...base,
      '--ui',
      'x11',
      '--hostname',
      'h',
      '--xauthority',
      'relative',
    ]);
    expect(bad.exitCode).toBe(1);
    expect(bad.stderr).toMatch(/absolute path/);
  });
});

describe('printRunCommand macOS window (xquartz)', () => {
  const base = ['--image', ID, '--code', '7KQX-M2XP', '--shell', 'bash'];

  it('prints the platform and the network display, with no socket, authority or host name', () => {
    const result = printRunCommand([...base, '--ui', 'xquartz']);
    expect(result.exitCode).toBe(0);
    expect(result.stdout).toContain('--platform=linux/amd64');
    expect(result.stdout).toContain('-e DISPLAY=host.docker.internal:0');
    expect(result.stdout).not.toMatch(/wslg|WAYLAND|X11-unix|XAUTHORITY|--hostname/);
  });

  it('passes the display through', () => {
    const result = printRunCommand([...base, '--ui', 'xquartz', '--display', 'mac.local:1']);
    expect(result.stdout).toContain('-e DISPLAY=mac.local:1 ');
  });

  it('refuses an invalid display with the builder message', () => {
    const bad = printRunCommand([...base, '--ui', 'xquartz', '--display', ':0']);
    expect(bad.exitCode).toBe(1);
    expect(bad.stderr).toMatch(/host\.docker\.internal:0/);
  });
});

describe('try-it kit files (C7)', () => {
  const root = resolve(__dirname, '..', '..');
  const read = (path: string): string => readFileSync(resolve(root, path), 'utf8');
  const BUILD =
    'docker build --platform=linux/amd64 -f docker/desktop/Dockerfile --build-arg TPI_ENV=demo-local -t tpi-desktop-container:demo .';

  it('documents the one-liner, the cleanup and the exact build command of the image the kit uses', () => {
    const docs = read('docs/container-mode.md');
    expect(docs).toContain('powershell -ExecutionPolicy Bypass -File scripts\\container-try.ps1');
    expect(docs).toContain('scripts\\container-try-cleanup.ps1');
    expect(docs).toContain('bash scripts/container-try.sh');
    expect(docs).toContain(BUILD);
    expect(read('scripts/container-try-common.ps1')).toContain(
      "$TryImage = 'tpi-desktop-container:demo'",
    );
    expect(read('scripts/container-try.sh')).toContain(
      'image=${TPI_TRY_IMAGE:-tpi-desktop-container:demo}',
    );
  });

  it('prints the native Linux window command from the bash twin, and fails without an xauthority file', () => {
    const bash = read('scripts/container-try.sh');
    expect(bash).toContain('--ui x11');
    expect(bash).toContain('--hostname');
    expect(bash).toContain('--xauthority');
    expect(bash).toContain('.Xauthority');
    expect(bash).toMatch(/die .*Xauthority/);
  });

  it('prints the macOS XQuartz command and its prerequisites from the bash twin, never running xhost', () => {
    const bash = read('scripts/container-try.sh');
    expect(bash).toContain('Darwin');
    expect(bash).toContain('--ui xquartz');
    expect(bash).toContain('Allow connections from network clients');
    expect(bash).toContain('/opt/X11/bin/xhost');
    expect(bash).toMatch(/die .*XQuartz/);
    // xhost is only ever printed for the student, never run (it relaxes X access control).
    const runs = bash
      .split('\n')
      .filter((line) => /\bxhost\b/.test(line) && !/echo|die|\[ -x|command -v|^\s*#/.test(line));
    expect(runs).toEqual([]);
  });

  it('cleans up session resources by label only and keeps the same names in both twins', () => {
    const common = read('scripts/container-try-common.ps1');
    const bash = read('scripts/container-try.sh');
    expect(common).toContain("$TrySessionLabel = 'tpi.session'");
    expect(bash).toContain('label=tpi.session');
    expect(common).toContain("$TryVolume = 'tpi-try-data'");
    expect(bash).toContain('volume=tpi-try-data');
    expect(common).toContain("$TryAppContainer = 'tpi-desktop'");
    expect(bash).toContain('app=tpi-desktop');
    // Nothing broad: no prune and no removal of images.
    for (const script of [
      common,
      bash,
      read('scripts/container-try.ps1'),
      read('scripts/container-try-cleanup.ps1'),
    ]) {
      expect(script).not.toMatch(/\bprune\b/);
      expect(script).not.toMatch(/docker (rmi|image rm)\b/);
    }
  });

  it("removes only resources labelled with a session id of the try's own mock", () => {
    const cleanup = read('scripts/container-try-cleanup.ps1');
    const bash = read('scripts/container-try.sh');
    expect(cleanup).toContain('$filter = "label=$TrySessionLabel=$id"');
    expect(read('scripts/container-try-common.ps1')).toContain('/__mock/state');
    expect(bash).toContain('--filter "label=$label=$session"');
    expect(bash).toContain('/__mock/state');
    for (const script of [cleanup, bash]) {
      for (const line of script
        .split('\n')
        .filter((l) => /docker (rm|network rm|volume rm)/.test(l))) {
        expect(line).not.toMatch(/--filter "label=\$(TrySessionLabel|label)"/);
      }
    }
    expect(read('scripts/container-try-common.ps1')).toContain(
      'Contains($TryMockBundle.ToLowerInvariant())',
    );
  });

  it('never passes a Go template with double quotes from PowerShell (5.1 strips them)', () => {
    for (const path of [
      'scripts/container-try.ps1',
      'scripts/container-try-cleanup.ps1',
      'scripts/container-try-common.ps1',
    ]) {
      for (const template of read(path).match(/\{\{[^}]*\}\}/g) ?? []) {
        expect(template, path).not.toContain('"');
      }
    }
  });
});
