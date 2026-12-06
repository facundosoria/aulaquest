import { describe, expect, it } from 'vitest';
import {
  APP_CONTAINER_NAME,
  DEFAULT_DATA_VOLUME,
  RunCommand,
  RunCommandInput,
  buildPullCommand,
  buildRunCommand,
  runCommandArgs,
} from './run-command';

/** The hardening flags of the desktop's `app-container-hardening.ts`, in order. */
const hardeningArgs = (): readonly string[] => [
  '--cap-drop=ALL',
  '--cap-add=SETUID',
  '--cap-add=SETGID',
  '--security-opt=no-new-privileges',
  '--security-opt=seccomp=unconfined',
  '--read-only',
  '--tmpfs=/tmp:rw,nosuid,nodev,size=256m',
  '--tmpfs=/home/tpi:rw,nosuid,nodev,noexec,size=64m,uid=1000,gid=1000,mode=0700',
  '--shm-size=64m',
  '--memory-reservation=512m',
  '--memory=2g',
  '--memory-swap=2g',
  '--pids-limit=1024',
  '--stop-timeout=20',
];

const DIGEST = `sha256:${'0123456789abcdef'.repeat(4)}`;
const EXAMPLE: RunCommandInput = {
  imageRef: `registro.example.invalid/aulaquest/tpi-desktop@${DIGEST}`,
  pairingCode: '7KQX-M2XP',
};

describe('web appearance in the launch command', () => {
  it.each(['powershell', 'cmd', 'bash'] as const)('carries safe appearance in %s', shell => {
    const result = buildRunCommand({ ...EXAMPLE, appearance: 'light:arcade:neon:10b981' }, shell);
    expect(result.ok && result.value.singleLine).toContain(
      'TPI_APPEARANCE=light:arcade:neon:10b981',
    );
    expect(result.ok && result.value.multiLine).toContain(
      'TPI_APPEARANCE=light:arcade:neon:10b981',
    );
  });
  it.each([
    'dark:sober:electric:ffffff;calc',
    '$(whoami)',
    'light:arcade:neon:red',
    'dark:sober:electric:ffffff\n',
    'dark:sober:future:default',
    ' dark:sober:electric:default',
    '',
  ])('omits invalid or unsupported appearance %j without changing launch arguments', appearance => {
    expect(runCommandArgs({ ...EXAMPLE, appearance })).toEqual(runCommandArgs(EXAMPLE));
    for (const shell of ['powershell', 'cmd', 'bash'] as const) {
      expect(buildRunCommand({ ...EXAMPLE, appearance }, shell)).toEqual(
        buildRunCommand(EXAMPLE, shell),
      );
    }
  });
});

const built = (input: RunCommandInput, shell: 'powershell' | 'cmd' | 'bash'): RunCommand => {
  const result = buildRunCommand(input, shell);
  if (!result.ok) throw new Error(result.error.code);
  return result.value;
};

const errorOf = (input: RunCommandInput): string => {
  const result = runCommandArgs(input);
  return result.ok ? 'ok' : result.error.code;
};

/**
 * The golden commands, copied from the desktop's `run-command.test.ts`: the same input must give
 * exactly the same command in both repositories.
 */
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
  it.each(['powershell', 'cmd', 'bash'] as const)('%s multi-line', shell => {
    expect(built(EXAMPLE, shell).multiLine).toBe(GOLDEN[shell]);
  });

  it('single-line variants are the same tokens on one line, without continuation characters', () => {
    for (const shell of ['powershell', 'cmd', 'bash'] as const) {
      const command = built(EXAMPLE, shell);
      expect(command.singleLine).not.toContain('\n');
      expect(command.singleLine).toBe(
        GOLDEN[shell]
          .split('\n')
          .map(line => line.trim().replace(/ (`|\^|\\)$/, ''))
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
    for (const repo of [
      'localhost:5000/tpi-desktop',
      'ghcr.io/org/team/tpi_desktop',
      'registry.example.com/a.b/c__d/e--f',
      'tpi-desktop',
    ]) {
      expect(errorOf({ ...EXAMPLE, imageRef: `${repo}@${DIGEST}` })).toBe('ok');
    }
  });

  it.each(['', '-v', 'a b', 'x;y', '_x', 'a/b', 'a'.repeat(65)])(
    'refuses volume name %j',
    volumeName => {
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
  ])('refuses extra flag %j', flag => {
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

  it('reports the code of the rejection and never echoes the rejected value', () => {
    const result = runCommandArgs({ ...EXAMPLE, pairingCode: 'nope' });
    expect(result).toEqual({ ok: false, error: { code: 'invalid-pairing-code' } });
  });
});

describe('buildPullCommand', () => {
  it('downloads a registry image, quoted for PowerShell', () => {
    expect(buildPullCommand(EXAMPLE.imageRef, 'powershell')).toBe(
      `docker pull 'registro.example.invalid/aulaquest/tpi-desktop@${DIGEST}'`,
    );
    expect(buildPullCommand(EXAMPLE.imageRef, 'cmd')).toBe(
      `docker pull registro.example.invalid/aulaquest/tpi-desktop@${DIGEST}`,
    );
  });

  it('has nothing to download for a local image id or an invalid reference', () => {
    expect(buildPullCommand(DIGEST, 'powershell')).toBeUndefined();
    expect(buildPullCommand('ghcr.io/org/app:1.0', 'powershell')).toBeUndefined();
  });
});
