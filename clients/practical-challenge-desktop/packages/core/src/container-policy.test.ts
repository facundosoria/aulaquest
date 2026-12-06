import { describe, expect, it } from 'vitest';
import {
  assertAttachAllowed,
  assertGitControlAttachAllowed,
  assertContainerSpecAllowed,
  assertSessionLabels,
  isSafeResourceRef,
} from './container-policy';
import { PortError } from './errors';
import { sessionLabels } from './labels';
import type { ContainerSpec } from './ports/container-engine';

const DIGEST = `sha256:${'a'.repeat(64)}`;

const spec = (overrides: Record<string, unknown> = {}): ContainerSpec => ({
  name: 'tpi-ide-1',
  image: `alpine@${DIGEST}`,
  labels: sessionLabels('s1'),
  user: '10001:10001',
  readOnlyRootFs: true,
  dropAllCapabilities: true,
  noNewPrivileges: true,
  ...overrides,
});

const denied = (overrides: Record<string, unknown>, message: RegExp) => {
  let caught: unknown;
  try {
    assertContainerSpecAllowed(spec(overrides));
  } catch (error) {
    caught = error;
  }
  expect(caught).toBeInstanceOf(PortError);
  expect(caught).toMatchObject({ code: 'denied' });
  expect((caught as PortError).message).toMatch(message);
};

describe('assertContainerSpecAllowed', () => {
  it('allows generic secretEnv only on provisioner-role containers', () => {
    for (const role of ['ide', 'toolchain', 'editor-gateway', '']) {
      expect(() => {
        assertContainerSpecAllowed(
          spec({
            labels: sessionLabels('s1', { 'tpi.role': role }),
            secretEnv: { TOKEN: 's' },
          }),
        );
      }).toThrow(PortError);
    }
    expect(() => {
      assertContainerSpecAllowed(
        spec({
          labels: sessionLabels('s1', { 'tpi.role': 'repository-provisioner' }),
          secretEnv: { TOKEN: 's' },
          network: 'none',
        }),
      );
    }).not.toThrow();
  });

  it('requires repository-provisioner containers to stay on network:none with no published ports', () => {
    for (const override of [
      { labels: sessionLabels('s1', { 'tpi.role': 'repository-provisioner' }) },
      { labels: sessionLabels('s1', { 'tpi.role': 'repository-provisioner' }), network: 'bridge' },
      {
        labels: sessionLabels('s1', { 'tpi.role': 'repository-provisioner' }),
        network: 'none',
        ports: [{ containerPort: 80, hostPort: 0, protocol: 'tcp', hostIp: '127.0.0.1' }],
      },
    ]) {
      expect(() => {
        assertContainerSpecAllowed(spec(override));
      }).toThrow(PortError);
    }
    expect(() => {
      assertContainerSpecAllowed(
        spec({
          labels: sessionLabels('s1', { 'tpi.role': 'repository-provisioner' }),
          network: 'none',
        }),
      );
    }).not.toThrow();
  });

  it('constrains the Git relay to one private network without published ports', () => {
    const relay = {
      labels: sessionLabels('s1', { 'tpi.role': 'git-relay' }),
      network: 'tpi-git-s1',
      networkAlias: 'tpi-git-relay',
    };
    expect(() => {
      assertContainerSpecAllowed(spec(relay));
    }).not.toThrow();
    expect(() => {
      assertContainerSpecAllowed(spec({ ...relay, network: 'none' }));
    }).toThrow(PortError);
    expect(() => {
      assertContainerSpecAllowed(spec({ ...relay, networkAlias: 'arbitrary' }));
    }).toThrow(PortError);
    expect(() => {
      assertContainerSpecAllowed(spec({ ...relay, extraNetworks: ['tpi-other'] }));
    }).toThrow(PortError);
    expect(() => {
      assertContainerSpecAllowed(
        spec({
          ...relay,
          ports: [{ containerPort: 43125, hostPort: 0, protocol: 'tcp', hostIp: '127.0.0.1' }],
        }),
      );
    }).toThrow(PortError);
  });

  it('constrains declared service containers to their alias, one network and no published port (RUN-005, RUN-006)', () => {
    const service = {
      labels: sessionLabels('s1', { 'tpi.role': 'service' }),
      network: 'tpi-egi-s1',
      networkAlias: 'db',
    };
    expect(() => {
      assertContainerSpecAllowed(spec(service));
    }).not.toThrow();
    // A challenge-declared image is the one role allowed to drop the read-only root filesystem and
    // the cap-drop (it writes its data dir and drops privileges itself); no-new-privileges stays.
    expect(() => {
      assertContainerSpecAllowed(
        spec({
          ...service,
          readOnlyRootFs: undefined,
          dropAllCapabilities: undefined,
        }),
      );
    }).not.toThrow();
    // The no-new-privileges guarantee is not negotiable, service role included.
    expect(() => {
      assertContainerSpecAllowed(spec({ ...service, noNewPrivileges: undefined }));
    }).toThrow(PortError);
    expect(() => {
      assertContainerSpecAllowed(spec({ ...service, networkAlias: undefined }));
    }).toThrow(PortError);
    expect(() => {
      assertContainerSpecAllowed(spec({ ...service, networkAlias: 'not a name' }));
    }).toThrow(PortError);
    expect(() => {
      assertContainerSpecAllowed(spec({ ...service, extraNetworks: ['tpi-other'] }));
    }).toThrow(PortError);
    expect(() => {
      assertContainerSpecAllowed(
        spec({
          ...service,
          ports: [{ containerPort: 5432, hostPort: 15432, protocol: 'tcp', hostIp: '127.0.0.1' }],
        }),
      );
    }).toThrow(PortError);
  });

  it('refuses reserved service aliases: nothing in the tpi- namespace or localhost', () => {
    const dotted = (alias: string) =>
      spec({
        labels: sessionLabels('s1', { 'tpi.role': 'service' }),
        network: 'tpi-egi-s1',
        networkAlias: alias,
      });
    for (const alias of ['tpi-git-relay', 'tpi-anything', 'TPI-x', 'localhost', 'LocalHost']) {
      expect(() => {
        assertContainerSpecAllowed(dotted(alias));
      }).toThrow(PortError);
    }
    for (const alias of ['db', 'db-1', 'cache2']) {
      expect(() => {
        assertContainerSpecAllowed(dotted(alias));
      }).not.toThrow();
    }
  });

  it('allows a DNS-safe alias for a declared-port toolchain server', () => {
    expect(() => {
      assertContainerSpecAllowed(
        spec({ labels: sessionLabels('s1', { 'tpi.role': 'toolchain' }), networkAlias: 'node' }),
      );
    }).not.toThrow();
    for (const alias of ['tpi-node', 'localhost', 'not a name']) {
      expect(() => {
        assertContainerSpecAllowed(
          spec({ labels: sessionLabels('s1', { 'tpi.role': 'toolchain' }), networkAlias: alias }),
        );
      }).toThrow(PortError);
    }
  });

  it('refuses a network alias outside the Git relay, services and toolchain servers', () => {
    denied({ networkAlias: 'db' }, /network alias/);
    for (const role of ['ide', 'editor-gateway', 'service-forwarder']) {
      expect(() => {
        assertContainerSpecAllowed(
          spec({ labels: sessionLabels('s1', { 'tpi.role': role }), networkAlias: 'db' }),
        );
      }).toThrow(PortError);
    }
  });

  it('constrains the service forwarder: no alias, at least one loopback port (RUN-006)', () => {
    const forwarder = {
      labels: sessionLabels('s1', { 'tpi.role': 'service-forwarder' }),
      network: 'tpi-svcp-s1',
      extraNetworks: ['tpi-egi-s1'],
      ports: [{ containerPort: 5432, hostPort: 15432, protocol: 'tcp', hostIp: '127.0.0.1' }],
    };
    expect(() => {
      assertContainerSpecAllowed(spec(forwarder));
    }).not.toThrow();
    expect(() => {
      assertContainerSpecAllowed(spec({ ...forwarder, ports: [] }));
    }).toThrow(PortError);
    expect(() => {
      assertContainerSpecAllowed(spec({ ...forwarder, networkAlias: 'db' }));
    }).toThrow(PortError);
    expect(() => {
      assertContainerSpecAllowed(
        spec({ ...forwarder, extraNetworks: ['tpi-egi-s1', 'tpi-other'] }),
      );
    }).toThrow(PortError);
  });

  it('constrains the dedicated IDE password channel to its role and fixed environment key', () => {
    expect(() => {
      assertContainerSpecAllowed(
        spec({
          labels: sessionLabels('s1', { 'tpi.role': 'ide' }),
          ideSecret: 'password',
        }),
      );
    }).not.toThrow();
    for (const role of ['toolchain', 'repository-provisioner', '']) {
      expect(() => {
        assertContainerSpecAllowed(
          spec({
            labels: sessionLabels('s1', { 'tpi.role': role }),
            ideSecret: 'password',
          }),
        );
      }).toThrow(PortError);
    }
    expect(() => {
      assertContainerSpecAllowed(
        spec({
          labels: sessionLabels('s1', { 'tpi.role': 'ide' }),
          ideSecret: 'password',
          env: { TPI_IDE_SECRET: 'plain' },
        }),
      );
    }).toThrow(PortError);
  });

  it('accepts a hardened spec with every supported option', () => {
    expect(() => {
      assertContainerSpecAllowed(
        spec({
          workdir: '/workspace',
          command: ['sleep', '1'],
          env: { A_B: '1' },
          network: 'tpi-net',
          extraNetworks: ['tpi-out'],
          mounts: [{ volume: 'tpi-ws', target: '/workspace' }],
          tmpfs: [{ target: '/tmp', sizeMb: 16 }],
          ports: [{ containerPort: 8080, hostPort: 0, protocol: 'tcp', hostIp: '127.0.0.1' }],
          limits: { cpus: 0.5, memoryMb: 128, pids: 64 },
          readOnlyRootFs: true,
        }),
      );
    }).not.toThrow();
  });

  it('refuses privileged mode and other dedicated forbidden options', () => {
    denied({ privileged: true }, /privileged/);
    denied({ capAdd: ['SYS_ADMIN'] }, /capabilities/);
    denied({ pid: 'host' }, /PID/);
    denied({ ipc: 'host' }, /IPC/);
    denied({ devices: ['/dev/kvm'] }, /devices/);
    denied({ binds: ['/:/host'] }, /host path/);
    denied({ securityOpt: ['seccomp=unconfined'] }, /security options/);
  });

  it('refuses unknown options instead of ignoring them', () => {
    denied({ sysctls: { a: 'b' } }, /"sysctls" is not allowed/);
  });

  it('refuses the host network, the default bridge and unnamed networks', () => {
    denied({ network: 'host' }, /host network/);
    denied({ network: 'HOST' }, /host network/);
    denied({ network: 'bridge' }, /default bridge/);
    denied({ network: 'BRIDGE' }, /default bridge/);
    denied({ network: 'container:abc' }, /named user-defined/);
  });

  it('lets a container join further session networks but never a built-in one', () => {
    denied({ network: 'tpi-in', extraNetworks: ['host'] }, /named user-defined/);
    denied({ network: 'tpi-in', extraNetworks: ['bridge'] }, /named user-defined/);
    denied({ network: 'tpi-in', extraNetworks: ['None'] }, /named user-defined/);
    denied({ network: 'tpi-in', extraNetworks: ['container:abc'] }, /named user-defined/);
    denied({ extraNetworks: ['tpi-out'] }, /primary network/);
  });

  it('refuses host path and Docker socket mounts', () => {
    denied({ mounts: [{ volume: '/var/run/docker.sock', target: '/x' }] }, /named volume/);
    denied({ mounts: [{ volume: 'v', target: '/var/run/docker.sock' }] }, /Docker socket/);
    denied({ tmpfs: [{ target: '/run/docker.sock' }] }, /Docker socket/);
    denied({ mounts: [{ volume: 'v', target: 'relative' }] }, /absolute/);
    denied({ mounts: [{ volume: 'v', target: '/a,b' }] }, /absolute/);
    denied({ tmpfs: [{ target: '/a:ro' }] }, /absolute/);
  });

  it('requires the hardened envelope on every container, with or without mounts', () => {
    denied({ readOnlyRootFs: undefined }, /read-only root/);
    denied({ readOnlyRootFs: false }, /read-only root/);
    denied({ dropAllCapabilities: undefined }, /drop all capabilities/);
    denied({ dropAllCapabilities: false }, /drop all capabilities/);
    denied({ noNewPrivileges: undefined }, /no-new-privileges/);
    denied({ noNewPrivileges: false }, /no-new-privileges/);
  });

  it('requires an image pinned by digest', () => {
    denied({ image: 'alpine:3.20' }, /pinned by digest/);
    denied({ image: `-evil@${DIGEST}` }, /start with/);
  });

  it('requires the session label and valid label keys', () => {
    denied({ labels: {} }, /tpi\.session/);
    denied({ labels: { 'tpi.session': ' ' } }, /tpi\.session/);
    denied({ labels: { ...sessionLabels('s1'), 'a=b': 'c' } }, /label key/);
  });

  it('refuses malformed names, users, workdir and env names', () => {
    denied({ name: '--rm' }, /container name/);
    denied({ user: '--privileged' }, /invalid user/);
    denied({ workdir: 'relative' }, /workdir/);
    denied({ env: { 'A B': '1' } }, /environment variable/);
  });

  it('refuses running as root, whatever the spelling (IDE-002, RUN-004)', () => {
    denied({ user: 'root' }, /must not be root/);
    denied({ user: '0' }, /must not be root/);
    denied({ user: '0:0' }, /must not be root/);
    denied({ user: 'root:root' }, /must not be root/);
    denied({ user: '1000:0' }, /must not be root/);
    denied({ user: 'root:1000' }, /must not be root/);
  });

  it('refuses ports that are not loopback or are out of range', () => {
    const port = { containerPort: 80, hostPort: 8080, protocol: 'tcp', hostIp: '127.0.0.1' };
    denied({ ports: [{ ...port, hostIp: '0.0.0.0' }] }, /127\.0\.0\.1/);
    denied({ ports: [{ ...port, containerPort: 0 }] }, /container port/);
    denied({ ports: [{ ...port, hostPort: 70000 }] }, /host port/);
    denied({ ports: [{ ...port, protocol: 'sctp' }] }, /protocol/);
  });

  it('refuses non-positive limits and tmpfs sizes', () => {
    denied({ limits: { cpus: 0 } }, /cpus/);
    denied({ limits: { memoryMb: 1.5 } }, /memory/);
    denied({ limits: { memoryReservationMb: 0 } }, /memory reservation/);
    denied({ limits: { memoryMb: 512, memoryReservationMb: 768 } }, /must not exceed/);
    denied({ limits: { pids: -1 } }, /pids/);
    denied({ tmpfs: [{ target: '/tmp', sizeMb: 0 }] }, /tmpfs size/);
  });
});

describe('assertSessionLabels', () => {
  it('requires a non-empty session label on any resource', () => {
    expect(() => {
      assertSessionLabels(sessionLabels('s1', { 'tpi.role': 'workspace' }));
    }).not.toThrow();
    expect(() => {
      assertSessionLabels({ 'tpi.role': 'workspace' });
    }).toThrow(PortError);
  });
});

describe('isSafeResourceRef', () => {
  it('accepts plain names and rejects flags and paths', () => {
    expect(isSafeResourceRef('tpi-ws_1.a')).toBe(true);
    expect(isSafeResourceRef('-rf')).toBe(false);
    expect(isSafeResourceRef('/etc')).toBe(false);
    expect(isSafeResourceRef('')).toBe(false);
  });
});

describe('assertAttachAllowed', () => {
  const valid = {
    containerId: 'tpi-ide-s1',
    sessionId: 's1',
    user: '1001:1001',
    command: ['/opt/code-server/lib/node', '/opt/tpi/bridge/tpi-bridge.mjs'],
  };

  it('accepts a plain container, user and absolute executable', () => {
    expect(() => {
      assertAttachAllowed(valid);
    }).not.toThrow();
  });

  it.each([
    ['a flag as container', { containerId: '--privileged' }],
    ['a path as container', { containerId: '/etc' }],
    ['an empty session', { sessionId: ' ' }],
    ['a bad user', { user: 'root;id' }],
    ['a relative executable', { command: ['node', 'x.js'] }],
    ['no command', { command: [] }],
    ['a NUL argument', { command: ['/bin/sh', 'a\0b'] }],
    ['too many arguments', { command: ['/bin/sh', ...Array.from({ length: 40 }, () => 'a')] }],
  ])('refuses %s', (_name, override) => {
    expect(() => {
      assertAttachAllowed({ ...valid, ...override });
    }).toThrow(PortError);
  });
});

describe('assertGitControlAttachAllowed', () => {
  const valid = {
    containerId: 'a'.repeat(64),
    sessionId: 's1',
    user: '1000:1000',
    command: ['/opt/code-server/lib/node', '/opt/tpi/runner/git-control.mjs'],
  };
  it('allows only the bundled Git control helper and student uid', () => {
    expect(() => {
      assertGitControlAttachAllowed(valid);
    }).not.toThrow();
    expect(() => {
      assertGitControlAttachAllowed({ ...valid, command: ['/bin/sh', '-c', 'id'] });
    }).toThrow(PortError);
    expect(() => {
      assertGitControlAttachAllowed({ ...valid, user: 'root' });
    }).toThrow(PortError);
  });
});
