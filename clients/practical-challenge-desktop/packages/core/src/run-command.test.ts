import { describe, expect, it } from 'vitest';
import { hardeningArgs } from './app-container-hardening';
import {
  APP_CONTAINER_NAME,
  DEFAULT_ALLOWED_IMAGE_REPOSITORIES,
  DEFAULT_DATA_VOLUME,
  buildRunCommand,
  runCommandArgs,
  type RunCommandInput,
} from './run-command';

const DIGEST = `sha256:${'0123456789abcdef'.repeat(4)}`;
const EXAMPLE_REPOSITORY = 'registro.example.invalid/aulaquest/tpi-desktop';
const EXAMPLE: RunCommandInput = {
  imageRef: `${EXAMPLE_REPOSITORY}@${DIGEST}`,
  pairingCode: '7KQX-M2XP',
  allowedImageRepositories: [EXAMPLE_REPOSITORY],
};

describe('web appearance in the launch command', () => {
  it.each(['powershell', 'cmd', 'bash'] as const)('carries safe appearance in %s', (shell) => {
    const result = buildRunCommand({ ...EXAMPLE, appearance: 'light:arcade:neon:10b981' }, shell);
    expect(result.ok && result.value.singleLine).toContain(
      'TPI_APPEARANCE=light:arcade:neon:10b981',
    );
  });
  it.each([
    'dark:sober:electric:ffffff;calc',
    '$(whoami)',
    'light:arcade:neon:red',
    'dark:sober:electric:ffffff\n',
  ])('omits invalid or injected appearance %s', (appearance) => {
    const result = runCommandArgs({ ...EXAMPLE, appearance });
    expect(result.ok).toBe(true);
    if (result.ok) {
      expect(result.value.some((arg) => arg.includes('TPI_APPEARANCE'))).toBe(false);
    }
  });
});

const built = (input: RunCommandInput, shell: 'powershell' | 'cmd' | 'bash') => {
  const result = buildRunCommand(input, shell);
  if (!result.ok) throw new Error(result.error.message);
  return result.value;
};

const errorOf = (input: RunCommandInput): string => {
  const result = runCommandArgs(input);
  return result.ok ? 'ok' : result.error.code;
};

/** The golden commands (docs/run-command-contract.md prints the same, checked by a desktop test). */
const GOLDEN = {
  powershell: [
    'docker run --rm --name tpi-desktop `',
    '  --cap-drop=ALL --cap-add=SETUID --cap-add=SETGID `',
    '  --security-opt=no-new-privileges `',
    '  --security-opt=seccomp=unconfined `',
    '  --read-only `',
    "  '--tmpfs=/tmp:rw,nosuid,nodev,size=256m' '--tmpfs=/home/tpi:rw,nosuid,nodev,noexec,size=64m,uid=1000,gid=1000,mode=0700' `",
    '  --shm-size=64m `',
    '  --memory-reservation=512m --memory=2g --memory-swap=2g --pids-limit=1024 `',
    '  --stop-timeout=20 `',
    '  -e DISPLAY=:0 -e WAYLAND_DISPLAY=wayland-0 -e XDG_RUNTIME_DIR=/mnt/wslg/runtime-dir `',
    '  -v /run/desktop/mnt/host/wslg/.X11-unix:/tmp/.X11-unix -v /run/desktop/mnt/host/wslg:/mnt/wslg `',
    '  -v /var/run/docker.sock:/var/run/docker.sock `',
    '  -v tpi-desktop-data:/data `',
    '  -e TPI_PAIRING_CODE=7KQX-M2XP `',
    `  'registro.example.invalid/aulaquest/tpi-desktop@${DIGEST}'`,
  ].join('\n'),
  cmd: [
    'docker run --rm --name tpi-desktop ^',
    '  --cap-drop=ALL --cap-add=SETUID --cap-add=SETGID ^',
    '  --security-opt=no-new-privileges ^',
    '  --security-opt=seccomp=unconfined ^',
    '  --read-only ^',
    '  --tmpfs=/tmp:rw,nosuid,nodev,size=256m --tmpfs=/home/tpi:rw,nosuid,nodev,noexec,size=64m,uid=1000,gid=1000,mode=0700 ^',
    '  --shm-size=64m ^',
    '  --memory-reservation=512m --memory=2g --memory-swap=2g --pids-limit=1024 ^',
    '  --stop-timeout=20 ^',
    '  -e DISPLAY=:0 -e WAYLAND_DISPLAY=wayland-0 -e XDG_RUNTIME_DIR=/mnt/wslg/runtime-dir ^',
    '  -v /run/desktop/mnt/host/wslg/.X11-unix:/tmp/.X11-unix -v /run/desktop/mnt/host/wslg:/mnt/wslg ^',
    '  -v /var/run/docker.sock:/var/run/docker.sock ^',
    '  -v tpi-desktop-data:/data ^',
    '  -e TPI_PAIRING_CODE=7KQX-M2XP ^',
    `  registro.example.invalid/aulaquest/tpi-desktop@${DIGEST}`,
  ].join('\n'),
  bash: [
    'MSYS_NO_PATHCONV=1 docker run --rm --name tpi-desktop \\',
    '  --cap-drop=ALL --cap-add=SETUID --cap-add=SETGID \\',
    '  --security-opt=no-new-privileges \\',
    '  --security-opt=seccomp=unconfined \\',
    '  --read-only \\',
    '  --tmpfs=/tmp:rw,nosuid,nodev,size=256m --tmpfs=/home/tpi:rw,nosuid,nodev,noexec,size=64m,uid=1000,gid=1000,mode=0700 \\',
    '  --shm-size=64m \\',
    '  --memory-reservation=512m --memory=2g --memory-swap=2g --pids-limit=1024 \\',
    '  --stop-timeout=20 \\',
    '  -e DISPLAY=:0 -e WAYLAND_DISPLAY=wayland-0 -e XDG_RUNTIME_DIR=/mnt/wslg/runtime-dir \\',
    '  -v /run/desktop/mnt/host/wslg/.X11-unix:/tmp/.X11-unix -v /run/desktop/mnt/host/wslg:/mnt/wslg \\',
    '  -v /var/run/docker.sock:/var/run/docker.sock \\',
    '  -v tpi-desktop-data:/data \\',
    '  -e TPI_PAIRING_CODE=7KQX-M2XP \\',
    `  registro.example.invalid/aulaquest/tpi-desktop@${DIGEST}`,
  ].join('\n'),
} as const;

describe('buildRunCommand (golden, C6)', () => {
  it.each(['powershell', 'cmd', 'bash'] as const)('%s multi-line', (shell) => {
    expect(built(EXAMPLE, shell).multiLine).toBe(GOLDEN[shell]);
  });

  it('single-line variants are the same tokens on one line, without continuation characters', () => {
    for (const shell of ['powershell', 'cmd', 'bash'] as const) {
      const command = built(EXAMPLE, shell);
      expect(command.singleLine).not.toContain('\n');
      expect(command.singleLine).toBe(
        GOLDEN[shell]
          .split('\n')
          .map((line) => line.trim().replace(/ (`|\^|\\)$/, ''))
          .join(' '),
      );
    }
  });

  it('the argument vector is the hardening, the WSLg wiring, the socket, the volume, the code and the image', () => {
    const result = runCommandArgs(EXAMPLE);
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    const args = result.value;
    expect(args.slice(0, 4)).toEqual(['run', '--rm', '--name', APP_CONTAINER_NAME]);
    for (const flag of hardeningArgs()) expect(args).toContain(flag);
    expect(args).toContain(`${DEFAULT_DATA_VOLUME}:/data`);
    expect(args.at(-1)).toBe(EXAMPLE.imageRef);
    expect(args.at(-2)).toBe('TPI_PAIRING_CODE=7KQX-M2XP');
  });

  it('accepts a local image id (sha256:<64 hex>), as immutable as a digest', () => {
    expect(errorOf({ ...EXAMPLE, imageRef: DIGEST })).toBe('ok');
  });

  it('uses another data volume when asked', () => {
    expect(built({ ...EXAMPLE, volumeName: 'tpi-data_2.x' }, 'bash').multiLine).toContain(
      '-v tpi-data_2.x:/data',
    );
  });

  it('places the allowed extra flags before the image', () => {
    const command = built(
      { ...EXAMPLE, extraArgs: ['--add-host=host.docker.internal:host-gateway', '--pull=always'] },
      'bash',
    );
    expect(command.singleLine).toContain(
      `--add-host=host.docker.internal:host-gateway --pull=always ghcr.io/`,
    );
  });
});

describe('buildRunCommand in native Linux window mode (x11)', () => {
  const X11 = {
    ui: { kind: 'x11', hostname: 'my-laptop', xauthority: '/home/ana/.Xauthority' },
  } as const;
  const CONTINUATION = { powershell: '`', cmd: '^', bash: '\\' } as const;

  /** The WSLg golden with its two WSLg lines (env and mounts) replaced by the three X11 lines. */
  const x11Golden = (shell: 'powershell' | 'cmd' | 'bash', display = ':0') => {
    const lines = GOLDEN[shell].split('\n');
    const c = CONTINUATION[shell];
    expect(lines[9]).toContain('DISPLAY=:0');
    expect(lines[10]).toContain('/run/desktop/mnt/host/wslg');
    lines.splice(
      9,
      2,
      `  --hostname my-laptop ${c}`,
      `  -e DISPLAY=${display} -e XAUTHORITY=/tmp/.Xauthority ${c}`,
      `  -v /home/ana/.Xauthority:/tmp/.Xauthority:ro -v /tmp/.X11-unix:/tmp/.X11-unix ${c}`,
    );
    return lines.join('\n');
  };

  it.each(['powershell', 'cmd', 'bash'] as const)('%s multi-line', (shell) => {
    expect(built({ ...EXAMPLE, ...X11 }, shell).multiLine).toBe(x11Golden(shell));
  });

  it('bash prints exactly the verified manual command', () => {
    expect(built({ ...EXAMPLE, ...X11 }, 'bash').multiLine).toBe(
      [
        'MSYS_NO_PATHCONV=1 docker run --rm --name tpi-desktop \\',
        '  --cap-drop=ALL --cap-add=SETUID --cap-add=SETGID \\',
        '  --security-opt=no-new-privileges \\',
        '  --security-opt=seccomp=unconfined \\',
        '  --read-only \\',
        '  --tmpfs=/tmp:rw,nosuid,nodev,size=256m --tmpfs=/home/tpi:rw,nosuid,nodev,noexec,size=64m,uid=1000,gid=1000,mode=0700 \\',
        '  --shm-size=64m \\',
        '  --memory-reservation=512m --memory=2g --memory-swap=2g --pids-limit=1024 \\',
        '  --stop-timeout=20 \\',
        '  --hostname my-laptop \\',
        '  -e DISPLAY=:0 -e XAUTHORITY=/tmp/.Xauthority \\',
        '  -v /home/ana/.Xauthority:/tmp/.Xauthority:ro -v /tmp/.X11-unix:/tmp/.X11-unix \\',
        '  -v /var/run/docker.sock:/var/run/docker.sock \\',
        '  -v tpi-desktop-data:/data \\',
        '  -e TPI_PAIRING_CODE=7KQX-M2XP \\',
        `  registro.example.invalid/aulaquest/tpi-desktop@${DIGEST}`,
      ].join('\n'),
    );
  });

  it('uses another display when asked', () => {
    const input = { ...EXAMPLE, ui: { ...X11.ui, display: ':1.0' } } as const;
    expect(built(input, 'bash').multiLine).toBe(x11Golden('bash', ':1.0'));
  });

  it('has no WSLg wiring and no browser wiring', () => {
    const result = runCommandArgs({ ...EXAMPLE, ...X11 });
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    const text = result.value.join(' ');
    expect(text).not.toMatch(/wslg|WAYLAND|XDG_RUNTIME_DIR|TPI_UI|TPI_WEB|--network=host/);
    expect(result.value).not.toContain('-p');
    expect(result.value).toContain('/tmp/.X11-unix:/tmp/.X11-unix');
    for (const flag of hardeningArgs()) expect(result.value).toContain(flag);
    expect(result.value.at(-2)).toBe('TPI_PAIRING_CODE=7KQX-M2XP');
    expect(result.value.at(-1)).toBe(EXAMPLE.imageRef);
  });

  it('an explicit wslg ui is the unchanged default', () => {
    for (const shell of ['powershell', 'cmd', 'bash'] as const) {
      expect(built({ ...EXAMPLE, ui: { kind: 'wslg' } }, shell).multiLine).toBe(GOLDEN[shell]);
    }
  });

  it.each(['', '-a', 'a-', '.a', 'a.', 'a b', 'a_b', 'a$b', 'a"b', '$(id)', 'x'.repeat(254)])(
    'refuses hostname %j',
    (hostname) => {
      expect(errorOf({ ...EXAMPLE, ui: { ...X11.ui, hostname } })).toBe('invalid-hostname');
    },
  );

  it.each(['a', 'my-laptop', 'host.example.com', 'PC01', 'x'.repeat(253)])(
    'accepts hostname %j',
    (hostname) => {
      expect(errorOf({ ...EXAMPLE, ui: { ...X11.ui, hostname } })).toBe('ok');
    },
  );

  it.each([
    '',
    '.Xauthority',
    'relative/.Xauthority',
    '/home/../etc/shadow',
    '/home/ana/..',
    '/home/ana/my file',
    '/home/ana/$HOME',
    '/home/ana/"x"',
    '/home/ana/(x)',
    '/',
    '/etc/shadow',
    '/var/run/docker.sock',
    '/run/user/1000/',
    '/home/ana/.Xauthority/',
    '/home/ana/Xauthority',
    '/home/ana/.Xauthority-',
    '/home/ana/.mutter-Xwaylandauth.',
    '/tmp/xauth_',
    '/home/ana/.xauthority',
    '/home/ana/.Xauthority-a/b',
    '/tmp/Xauthority',
    '/run/user/1000/Xauthority',
    '/run/user/1000/gdm/sub/Xauthority',
    '/run/user/abc/gdm/Xauthority',
    '/run/user//gdm/Xauthority',
    '/run/user/1000/gdm/Xauthority/',
    '/x/run/user/1000/gdm/Xauthority',
  ])('refuses xauthority %j', (xauthority) => {
    expect(errorOf({ ...EXAMPLE, ui: { ...X11.ui, xauthority } })).toBe('invalid-xauthority');
  });

  it.each([
    '/home/ana/.Xauthority',
    '/home/ana/.Xauthority-n',
    '/home/ana/.Xauthority-my_host.1',
    '/run/user/1000/.mutter-Xwaylandauth.ABC123',
    '/run/user/1000/gdm/Xauthority/xauth_Ab9-x',
    '/tmp/xauth_9fK2',
    '/run/user/1000/gdm/Xauthority',
    '/run/user/0/gdm/Xauthority',
  ])('accepts X authority file name %j', (xauthority) => {
    expect(errorOf({ ...EXAMPLE, ui: { ...X11.ui, xauthority } })).toBe('ok');
  });

  it('says the file must be an X authority file', () => {
    const result = runCommandArgs({ ...EXAMPLE, ui: { ...X11.ui, xauthority: '/etc/shadow' } });
    expect(result.ok).toBe(false);
    if (!result.ok)
      expect(result.error.message).toContain('X authority file such as ~/.Xauthority');
  });

  it('accepts runtime-dir style xauthority paths', () => {
    expect(
      errorOf({
        ...EXAMPLE,
        ui: { ...X11.ui, xauthority: '/run/user/1000/.mutter-Xwaylandauth.ABC123' },
      }),
    ).toBe('ok');
  });

  it.each(['', '0', ':', ':a', ':0.', ':0.a', ':0:1', 'host:0', ':0 ', ':$(id)'])(
    'refuses display %j',
    (display) => {
      expect(errorOf({ ...EXAMPLE, ui: { ...X11.ui, display } })).toBe('invalid-display');
    },
  );

  it.each([':0', ':1', ':10.2'])('accepts display %j', (display) => {
    expect(errorOf({ ...EXAMPLE, ui: { ...X11.ui, display } })).toBe('ok');
  });

  it('the errors never repeat the rejected value', () => {
    const result = runCommandArgs({ ...EXAMPLE, ui: { ...X11.ui, hostname: 'bad host' } });
    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.error.message.length).toBeGreaterThan(20);
    expect(result.error.message).not.toContain('bad host');
  });
});

describe('runCommandArgs validation (C6)', () => {
  it.each([
    ['', 'invalid-pairing-code'],
    ['7kqx-m2xp', 'invalid-pairing-code'],
    ['7KQX-M2X0', 'invalid-pairing-code'],
    ['7KQX-M2XPP', 'invalid-pairing-code'],
    ['7KQX M2XP', 'invalid-pairing-code'],
    ['7KQX-M2XP;calc', 'invalid-pairing-code'],
    ['7KQX-M2XP\n', 'invalid-pairing-code'],
  ])('refuses pairing code %j', (pairingCode, code) => {
    expect(errorOf({ ...EXAMPLE, pairingCode })).toBe(code);
  });

  it.each([
    ['registro.example.invalid/aulaquest/tpi-desktop:1.0.0', 'image-not-pinned'],
    ['registro.example.invalid/aulaquest/tpi-desktop', 'image-not-pinned'],
    [`registro.example.invalid/aulaquest/tpi-desktop:1.0@${DIGEST}`, 'invalid-image-reference'],
    [`registro.example.invalid/aulaquest/tpi-desktop@sha256:${'A'.repeat(64)}`, 'image-not-pinned'],
    [`registro.example.invalid/aulaquest/tpi-desktop@sha256:${'a'.repeat(63)}`, 'image-not-pinned'],
    [`GHCR.io/Org/tpi-desktop@${DIGEST}`, 'invalid-image-reference'],
    [`ghcr.io/org/tpi desktop@${DIGEST}`, 'invalid-image-reference'],
    [`ghcr.io/org/tpi-desktop;calc@${DIGEST}`, 'invalid-image-reference'],
    [`ghcr.io/org/$(calc)@${DIGEST}`, 'invalid-image-reference'],
    [`ghcr.io/org/\`calc\`@${DIGEST}`, 'invalid-image-reference'],
    [`-v/:/x@${DIGEST}`, 'invalid-image-reference'],
    [`ghcr.io//tpi@${DIGEST}`, 'invalid-image-reference'],
    [`ghcr.io/org/tpi-@${DIGEST}`, 'invalid-image-reference'],
    [`${DIGEST}\n`, 'image-not-pinned'],
    [`ghcr.io/${'a'.repeat(250)}@${DIGEST}`, 'invalid-image-reference'],
  ])('refuses image reference %j', (imageRef, code) => {
    expect(errorOf({ ...EXAMPLE, imageRef })).toBe(code);
  });

  it('accepts registry ports, nested paths and the separators of the reference grammar', () => {
    const repositories = [
      'localhost:5000/tpi-desktop',
      'ghcr.io/org/team/tpi_desktop',
      'registry.example.com/a.b/c__d/e--f',
      'tpi-desktop',
    ];
    for (const repo of repositories) {
      expect(
        errorOf({
          ...EXAMPLE,
          imageRef: `${repo}@${DIGEST}`,
          allowedImageRepositories: repositories,
        }),
      ).toBe('ok');
    }
  });

  it.each(['', '-v', 'a b', 'x;y', '_x', 'a/b', 'a'.repeat(65)])(
    'refuses volume name %j',
    (volumeName) => {
      expect(errorOf({ ...EXAMPLE, volumeName })).toBe('invalid-volume-name');
    },
  );

  it.each([
    '--privileged',
    '--network=host',
    '--cap-add=SYS_ADMIN',
    '--security-opt=seccomp=unconfined',
    '-v',
    '--volume=/:/host',
    '--add-host=x y',
    '--add-host=a;calc',
    '--add-host=host.docker.internal:203.0.113.7',
    '--add-host=HOST.docker.internal:10.0.0.1',
    '--add-host=backend:999.1.1.1',
    '--add-host=backend:1.2.3.256',
    '--pull=always;calc',
    '--pull=sometimes',
    '--entrypoint=sh',
    '-e',
  ])('refuses extra flag %j', (flag) => {
    expect(errorOf({ ...EXAMPLE, extraArgs: [flag] })).toBe('extra-arg-not-allowed');
  });

  it('accepts host-gateway for host.docker.internal and real IPv4 addresses for other names', () => {
    for (const flag of [
      '--add-host=host.docker.internal:host-gateway',
      '--add-host=backend:10.0.0.1',
      '--add-host=backend:255.255.255.255',
    ]) {
      expect(errorOf({ ...EXAMPLE, extraArgs: [flag] }), flag).toBe('ok');
    }
  });

  it('every error has a sentence the web page can show', () => {
    const result = runCommandArgs({ ...EXAMPLE, pairingCode: 'nope' });
    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.error.message.length).toBeGreaterThan(20);
    // Never echoes the rejected value (it could be anything the page received).
    expect(result.error.message).not.toContain('nope');
  });
});

describe('image repository allow-list', () => {
  const PRODUCTION = 'ghcr.io/ramiroreyna421291/tpi-desktop';
  const withoutList: RunCommandInput = { imageRef: EXAMPLE.imageRef, pairingCode: '7KQX-M2XP' };

  it('exports the production repository as the default', () => {
    expect(DEFAULT_ALLOWED_IMAGE_REPOSITORIES).toEqual([PRODUCTION]);
  });

  it('builds the production image without passing a list', () => {
    expect(errorOf({ ...withoutList, imageRef: `${PRODUCTION}@${DIGEST}` })).toBe('ok');
  });

  it('refuses a digest-pinned image from another registry by default', () => {
    expect(errorOf({ ...withoutList, imageRef: `evil.example.com/x@${DIGEST}` })).toBe(
      'image-repository-not-allowed',
    );
    expect(errorOf(withoutList)).toBe('image-repository-not-allowed');
  });

  it.each(['powershell', 'cmd', 'bash'] as const)('refuses it in %s too', (shell) => {
    const result = buildRunCommand(
      { ...withoutList, imageRef: `evil.example.com/x@${DIGEST}` },
      shell,
    );
    expect(result.ok).toBe(false);
    if (!result.ok) {
      expect(result.error.code).toBe('image-repository-not-allowed');
      expect(result.error.message).not.toContain('evil.example.com');
    }
  });

  it('keeps passing a local image id, which names no registry', () => {
    expect(errorOf({ ...withoutList, imageRef: DIGEST })).toBe('ok');
  });

  it('matches the repository exactly: no prefix, suffix or case trick', () => {
    for (const repo of [
      `${PRODUCTION}-evil`,
      `${PRODUCTION}/sub`,
      `x${PRODUCTION}`,
      'ghcr.io/ramiroreyna421291',
    ]) {
      expect(errorOf({ ...withoutList, imageRef: `${repo}@${DIGEST}` }), repo).toBe(
        'image-repository-not-allowed',
      );
    }
    expect(
      errorOf({
        ...withoutList,
        imageRef: `${PRODUCTION}@${DIGEST}`,
        allowedImageRepositories: [PRODUCTION.toUpperCase()],
      }),
    ).toBe('image-repository-not-allowed');
  });

  it('lets a caller widen the list explicitly, replacing the default', () => {
    const input = { ...withoutList, allowedImageRepositories: ['registry.example.com/team/app'] };
    expect(errorOf({ ...input, imageRef: `registry.example.com/team/app@${DIGEST}` })).toBe('ok');
    expect(errorOf({ ...input, imageRef: `${PRODUCTION}@${DIGEST}` })).toBe(
      'image-repository-not-allowed',
    );
  });

  it('an empty list refuses every registry image but still allows a local image id', () => {
    const input = { ...withoutList, allowedImageRepositories: [] };
    expect(errorOf(input)).toBe('image-repository-not-allowed');
    expect(errorOf({ ...input, imageRef: DIGEST })).toBe('ok');
  });

  it('checks the shape before the list', () => {
    expect(errorOf({ ...withoutList, imageRef: 'evil.example.com/x:1.0' })).toBe(
      'image-not-pinned',
    );
    expect(errorOf({ ...withoutList, imageRef: `Evil.example.com/x@${DIGEST}` })).toBe(
      'invalid-image-reference',
    );
  });
});

describe('buildRunCommand in macOS window mode (xquartz)', () => {
  const CONTINUATION = { powershell: '`', cmd: '^', bash: '\\' } as const;

  /** The WSLg golden with its two WSLg lines (env and mounts) replaced by the platform and display. */
  const xquartzGolden = (
    shell: 'powershell' | 'cmd' | 'bash',
    display = 'host.docker.internal:0',
  ) => {
    const lines = GOLDEN[shell].split('\n');
    const c = CONTINUATION[shell];
    expect(lines[9]).toContain('DISPLAY=:0');
    expect(lines[10]).toContain('/run/desktop/mnt/host/wslg');
    lines.splice(9, 2, `  --platform=linux/amd64 ${c}`, `  -e DISPLAY=${display} ${c}`);
    return lines.join('\n');
  };

  it.each(['powershell', 'cmd', 'bash'] as const)('%s multi-line', (shell) => {
    expect(built({ ...EXAMPLE, ui: { kind: 'xquartz' } }, shell).multiLine).toBe(
      xquartzGolden(shell),
    );
  });

  it('uses another display when asked', () => {
    const input = { ...EXAMPLE, ui: { kind: 'xquartz', display: 'mac.local:1.0' } } as const;
    expect(built(input, 'bash').multiLine).toBe(xquartzGolden('bash', 'mac.local:1.0'));
  });

  it('has the platform and the network display, and nothing of the Linux or WSLg wiring', () => {
    const result = runCommandArgs({ ...EXAMPLE, ui: { kind: 'xquartz' } });
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    const text = result.value.join(' ');
    expect(result.value).toContain('--platform=linux/amd64');
    expect(result.value).toContain('DISPLAY=host.docker.internal:0');
    expect(text).not.toMatch(/X11-unix|XAUTHORITY|--hostname|wslg|WAYLAND|XDG_RUNTIME_DIR|TPI_UI/);
    for (const flag of hardeningArgs()) expect(result.value).toContain(flag);
    expect(result.value.at(-2)).toBe('TPI_PAIRING_CODE=7KQX-M2XP');
    expect(result.value.at(-1)).toBe(EXAMPLE.imageRef);
  });

  it('the default ui is still wslg', () => {
    const result = runCommandArgs(EXAMPLE);
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.value).not.toContain('--platform=linux/amd64');
    expect(result.value).toContain('DISPLAY=:0');
  });

  it.each([
    '',
    ':0',
    'host',
    'host:',
    'host:a',
    'host:0.',
    'host:0.a',
    'host:1234',
    'host:0:1',
    '-host:0',
    'host-:0',
    '.host:0',
    'host.:0',
    'ho st:0',
    'ho_st:0',
    'host:0 ',
    '$(id):0',
    'host:$(id)',
    'a"b:0',
  ])('refuses display %j', (display) => {
    expect(errorOf({ ...EXAMPLE, ui: { kind: 'xquartz', display } })).toBe(
      'invalid-network-display',
    );
  });

  it.each(['host.docker.internal:0', 'localhost:0', '192.168.1.5:10', 'Mac-1.local:0.0', 'a:999'])(
    'accepts display %j',
    (display) => {
      expect(errorOf({ ...EXAMPLE, ui: { kind: 'xquartz', display } })).toBe('ok');
    },
  );
});
