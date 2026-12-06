import { afterEach, describe, expect, it, vi } from 'vitest';
import { release as osRelease, tmpdir } from 'node:os';
import { MacosGuestVmLauncher } from '../../../../../launcher/macos/src/macos-launcher';
import { createStackDiskResolver } from '../stack-layer/stack-disk-resolver';
import { parseStack, type Stack } from '@tpi/contracts';
import { createFakeGuestVm, type GuestVmFrame } from '@tpi/core';
import { createVmRuntimePlaceholders } from './vm';

const telemetryCapture = vi.hoisted(() => vi.fn());
const telemetryHostOptions = vi.hoisted(() => vi.fn());
const telemetryStart = vi.hoisted(() =>
  vi.fn((options: { stack?: unknown }) =>
    options.stack === undefined
      ? Promise.reject(new Error('requires the session stack'))
      : Promise.resolve(),
  ),
);
vi.mock('../adapters/telemetry-agent-host', () => ({
  createTelemetryAgentHost: (options: unknown) => {
    telemetryHostOptions(options);
    return {
      capture: telemetryCapture,
      start: telemetryStart,
      stop: vi.fn(),
    };
  },
}));

vi.mock('electron', () => ({
  app: {
    isPackaged: true,
    getAppPath: () => '/repo/apps/desktop',
    getPath: () => tmpdir(),
  },
}));
vi.mock('../../../../../launcher/macos/src/macos-launcher', () => ({
  MacosGuestVmLauncher: vi.fn(),
}));
vi.mock('../stack-layer/stack-disk-resolver', () => ({
  createStackDiskResolver: vi.fn(),
  createStackLayerClient: vi.fn(() => ({})),
}));

vi.mock('../adapters/vm-guest-image', () => ({
  resolveVmGuestImage: vi.fn().mockResolvedValue({
    digest: `sha256:${'b'.repeat(64)}`,
  }),
}));

// The macOS-only VM runtime tests need sh and a sparse disk file.
const describeVm = describe.skipIf(process.platform === 'win32');

afterEach(() => vi.restoreAllMocks());

const telemetry = {
  apiGatewayUrl: 'https://gateway.example.org',
  contractVersion: '1.0',
  appVersion: '0.0.0-test',
  os: 'macos',
  credentials: () => Promise.resolve(undefined),
  getSessionToken: () => Promise.resolve('session-token'),
  snapshots: {},
  onStatus: () => undefined,
} as never;

/** Builds the VM composition on darwin and returns the disk resolver the launcher was given. */
function launcherDiskResolver(): (request: { sessionId: string }) => Promise<unknown> {
  vi.spyOn(process, 'platform', 'get').mockReturnValue('darwin');
  createVmRuntimePlaceholders({
    image: { resolve: () => Promise.resolve(`tpi-guest@sha256:${'0'.repeat(64)}`) },
    apiGatewayUrl: 'https://gateway.example.org',
    telemetry,
  });
  const options = vi.mocked(MacosGuestVmLauncher).mock.calls[0]?.[0];
  if (options?.resolveStackDisk === undefined) throw new Error('launcher got no disk resolver');
  return options.resolveStackDisk;
}

describeVm('VM composition: stack disks reach the macOS launcher', () => {
  it('forwards the ordered multi-layer disks from the stack-layer resolver', async () => {
    const disks = [
      { family: 'maven', path: '/cache/maven.sqsh', isV1: true },
      { family: 'node', path: '/cache/node.sqsh', serial: 'stack-node' },
    ];
    vi.mocked(createStackDiskResolver).mockReturnValue(() => Promise.resolve(disks));

    const resolve = launcherDiskResolver();

    await expect(resolve({ sessionId: 'session-1' })).resolves.toEqual(disks);
  });

  it('forwards a legacy single-disk path unchanged', async () => {
    vi.mocked(createStackDiskResolver).mockReturnValue(() =>
      Promise.resolve('/cache/legacy.sqsh' as never),
    );

    const resolve = launcherDiskResolver();

    await expect(resolve({ sessionId: 'session-2' })).resolves.toBe('/cache/legacy.sqsh');
  });
});

describeVm('VM composition: C1 allow uses the session stack', () => {
  const DIGEST = `sha256:${'e'.repeat(64)}`;
  const toolchains = [
    {
      alias: 'maven',
      image: `maven@${DIGEST}`,
      workdir: '/workspace',
      kinds: ['BUILD', 'TEST'],
      limits: { cpus: 1.5, memoryMb: 1024, timeoutSec: 60, pids: 256 },
    },
    {
      alias: 'node',
      image: `node@${DIGEST}`,
      workdir: '/workspace',
      kinds: ['BUILD', 'TEST', 'RUN'],
      limits: { cpus: 1.5, memoryMb: 1024, timeoutSec: 60, pids: 256 },
    },
  ];
  const sessionStack = (ports: unknown[]): Stack => {
    const parsed = parseStack({ schemaVersion: 1, toolchains, ports });
    if (!parsed.ok) throw new Error('bad fixture');
    return parsed.value;
  };
  const allowFrames = (guestVm: ReturnType<typeof createFakeGuestVm>, vmId: string) =>
    guestVm
      .getChannel(vmId)
      .sentFrames.filter(
        (frame): frame is GuestVmFrame => typeof frame !== 'string' && frame.t === 'allow',
      );

  /** The VM composition on darwin around an injected guest, as the container-free runtime is built. */
  function vmRuntimeWith(
    guestVm: ReturnType<typeof createFakeGuestVm>,
    extra: Record<string, unknown> = {},
  ) {
    vi.spyOn(process, 'platform', 'get').mockReturnValue('darwin');
    return createVmRuntimePlaceholders({
      image: { resolve: () => Promise.resolve(`tpi-guest@sha256:${'0'.repeat(64)}`) },
      apiGatewayUrl: 'https://gateway.example.org',
      guestVm,
      ...extra,
    } as never);
  }

  it('sends exactly the node port of a composite session stack, not the example stack', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const runtime = vmRuntimeWith(guestVm);

    await runtime.provider.start({
      sessionId: 'composite',
      stack: sessionStack([
        {
          name: 'frontend',
          containerPort: 5173,
          hostPort: 5173,
          protocol: 'tcp',
          toolchain: 'node',
        },
        { name: 'api', containerPort: 8080, hostPort: 8080, protocol: 'tcp', toolchain: 'maven' },
      ]),
    });

    expect(allowFrames(guestVm, 'vm-composite')).toEqual([
      expect.objectContaining({ s: 'port', t: 'allow', ports: [5173] }),
    ]);
  });

  it('sends an empty allow for a session stack that declares no ports', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const runtime = vmRuntimeWith(guestVm);

    await runtime.provider.start({ sessionId: 'plain', stack: sessionStack([]) });

    expect(allowFrames(guestVm, 'vm-plain')).toEqual([
      expect.objectContaining({ s: 'port', t: 'allow', ports: [] }),
    ]);
  });

  it('remembers the stack of prepare for the launch that follows it', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const runtime = vmRuntimeWith(guestVm);
    const stack = sessionStack([
      { name: 'frontend', containerPort: 5173, hostPort: 5173, protocol: 'tcp', toolchain: 'node' },
    ]);

    await runtime.provider.prepare({ sessionId: 'prepared', attemptKey: 'a-1', stack });
    await runtime.provider.launch('prepared');

    expect(allowFrames(guestVm, 'vm-prepared')).toEqual([
      expect.objectContaining({ s: 'port', t: 'allow', ports: [5173] }),
    ]);
  });

  it('keeps the session stack across a stop, so the resume allows the same node ports', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const runtime = vmRuntimeWith(guestVm);

    await runtime.provider.start({
      sessionId: 'again',
      stack: sessionStack([
        {
          name: 'frontend',
          containerPort: 5173,
          hostPort: 5173,
          protocol: 'tcp',
          toolchain: 'node',
        },
      ]),
    });
    await runtime.provider.stop('again');
    await runtime.provider.resume('again');

    // The resumed boot has its own channel: its allow is the one the resume sent.
    expect(allowFrames(guestVm, 'vm-again').map((frame) => frame['ports'])).toEqual([[5173]]);
  });
});

describeVm('VM composition: telemetry never reports an example stack', () => {
  it('reports the verified guest digest as the VM runtime identity in the legacy Docker field', async () => {
    vi.spyOn(process, 'platform', 'get').mockReturnValue('darwin');
    createVmRuntimePlaceholders({
      image: { resolve: () => Promise.resolve(`tpi-guest@sha256:${'0'.repeat(64)}`) },
      apiGatewayUrl: 'https://gateway.example.org',
      telemetry,
    });
    const options = telemetryHostOptions.mock.lastCall?.[0] as {
      environmentReport: (target: { ideImageDigest: string; stack: Stack }) => Promise<{
        payload: Record<string, unknown>;
      }>;
    };
    const parsed = parseStack({
      schemaVersion: 1,
      toolchains: [
        {
          alias: 'node',
          image: `node@sha256:${'e'.repeat(64)}`,
          workdir: '/workspace',
          kinds: ['BUILD', 'TEST', 'RUN'],
          limits: { cpus: 1, memoryMb: 1024, timeoutSec: 60, pids: 256 },
        },
      ],
      ports: [],
    });
    if (!parsed.ok) throw new Error('bad fixture');
    const digest = `sha256:${'b'.repeat(64)}`;
    const event = await options.environmentReport({ ideImageDigest: digest, stack: parsed.value });
    expect(event.payload.dockerVersion).toBe(`apple-virtualization-${osRelease()} (microvm)`);
    expect(event.payload.ideImageDigest).toBe(digest);
  });

  it('refuses to start telemetry for a session whose stack is not known', async () => {
    vi.spyOn(process, 'platform', 'get').mockReturnValue('darwin');
    const guestVm = createFakeGuestVm('healthy');
    const runtime = createVmRuntimePlaceholders({
      image: { resolve: () => Promise.resolve(`tpi-guest@sha256:${'0'.repeat(64)}`) },
      apiGatewayUrl: 'https://gateway.example.org',
      guestVm,
      telemetry: {
        apiGatewayUrl: 'https://gateway.example.org',
        contractVersion: '1.0',
        appVersion: '0.0.0-test',
        os: 'macos',
        getSessionToken: () => Promise.resolve('session-token'),
        onStatus: () => undefined,
        credentials: () => Promise.resolve({ sessionId: 'no-stack' }),
        snapshots: { load: () => Promise.resolve(undefined) },
      },
    } as never);

    await expect(runtime.provider.start({ sessionId: 'no-stack' })).rejects.toThrow(
      'requires the session stack',
    );
  });
});

describeVm('VM composition: submission commit uses the guest workbench Git operation', () => {
  it('commits through the runner channel and recognizes an already clean tree', async () => {
    vi.spyOn(process, 'platform', 'get').mockReturnValue('darwin');
    const guestVm = createFakeGuestVm('healthy');
    const runtime = createVmRuntimePlaceholders({
      image: { resolve: () => Promise.resolve(`tpi-guest@sha256:${'0'.repeat(64)}`) },
      apiGatewayUrl: 'https://gateway.example.org',
      guestVm,
    } as never);

    const committed = runtime.commitWorkingTree('commit-session');
    const channel = guestVm.getChannel('vm-commit-session');
    const request = channel.sentFrames[0];
    expect(request).toMatchObject({ s: 'runner', t: 'exec', line: 'git commit' });
    if (typeof request === 'string' || request === undefined) throw new Error('missing request');
    channel.receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-output',
      execId: request.execId,
      stream: 'stderr',
      data: 'sin-cambios\n',
    });
    channel.receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-done',
      execId: request.execId,
      exitCode: 1,
      terminatedBy: 'EXIT',
      truncated: false,
    });
    await expect(committed).resolves.toEqual({ kind: 'clean' });
  });

  it('returns committed when the guest Git handler succeeds', async () => {
    vi.spyOn(process, 'platform', 'get').mockReturnValue('darwin');
    const guestVm = createFakeGuestVm('healthy');
    const runtime = createVmRuntimePlaceholders({
      image: { resolve: () => Promise.resolve(`tpi-guest@sha256:${'0'.repeat(64)}`) },
      apiGatewayUrl: 'https://gateway.example.org',
      guestVm,
    } as never);

    const committed = runtime.commitWorkingTree('commit-session');
    const channel = guestVm.getChannel('vm-commit-session');
    const request = channel.sentFrames[0];
    if (typeof request === 'string' || request === undefined) throw new Error('missing request');
    channel.receiveFrame({
      v: 1,
      s: 'runner',
      t: 'exec-done',
      execId: request.execId,
      exitCode: 0,
      terminatedBy: 'EXIT',
      truncated: false,
    });
    await expect(committed).resolves.toEqual({ kind: 'committed' });
  });
});

describeVm('VM composition: the stack-layer resolver asks for the session stack only', () => {
  it('gives no stack for a session it does not know, never the example one', () => {
    vi.mocked(createStackDiskResolver).mockReturnValue(() => Promise.resolve(undefined));
    launcherDiskResolver();

    const options = vi.mocked(createStackDiskResolver).mock.calls.at(-1)?.[0];

    expect(options?.stack('unknown-session')).toBeUndefined();
  });
});

type FakeChannel = ReturnType<ReturnType<typeof createFakeGuestVm>['getChannel']>;

describeVm('VM composition: the guest egress goes through the session policy (C6)', () => {
  function runtimeWith(
    guestVm: ReturnType<typeof createFakeGuestVm>,
    extra: Record<string, unknown> = {},
  ) {
    vi.spyOn(process, 'platform', 'get').mockReturnValue('darwin');
    return createVmRuntimePlaceholders({
      image: { resolve: () => Promise.resolve(`tpi-guest@sha256:${'0'.repeat(64)}`) },
      apiGatewayUrl: 'https://gateway.example.org',
      guestVm,
      ...extra,
    } as never);
  }

  const DIGEST = `sha256:${'f'.repeat(64)}`;
  const egressStack = (network: { egress: 'NONE' | 'ALLOWLIST'; hosts: string[] }): Stack => {
    const parsed = parseStack({
      schemaVersion: 1,
      toolchains: [
        {
          alias: 'node',
          image: `node@${DIGEST}`,
          workdir: '/workspace',
          kinds: ['BUILD', 'TEST', 'RUN'],
          limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 64 },
        },
      ],
      network,
    });
    if (!parsed.ok) throw new Error('bad fixture');
    return parsed.value;
  };

  /** Opens a guest egress stream on the VM channel and sends one request head through it. */
  function guestRequest(channel: FakeChannel, head: string) {
    channel.receiveFrame({
      v: 1,
      s: 'port',
      t: 'open',
      id: 'egress-1',
      dir: 'to-host',
      target: 'egress',
    });
    channel.receiveFrame({
      v: 1,
      s: 'port',
      t: 'data',
      id: 'egress-1',
      b64: Buffer.from(head, 'latin1').toString('base64'),
    });
  }

  /** What the relay wrote back to the guest through the port mux. */
  function relayed(channel: FakeChannel): string {
    return channel.sentFrames
      .filter((frame): frame is GuestVmFrame => typeof frame !== 'string' && frame.t === 'data')
      .map((frame) => Buffer.from(String(frame['b64']), 'base64').toString('latin1'))
      .join('');
  }

  it('refuses a host outside the session allowlist and reports it when the session stops', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const events: unknown[] = [];
    const runtime = runtimeWith(guestVm, { onRunEvent: (event: unknown) => events.push(event) });
    await runtime.provider.start({
      sessionId: 'egress-s',
      stack: egressStack({ egress: 'ALLOWLIST', hosts: [] }),
    });
    const channel = guestVm.getChannel('vm-egress-s');

    guestRequest(channel, 'CONNECT evil.example:443 HTTP/1.1\r\n\r\n');
    await vi.waitFor(() => {
      expect(relayed(channel)).toContain('403 Forbidden');
    });
    await runtime.provider.stop('egress-s');

    expect(events).toHaveLength(1);
    expect(events[0]).toMatchObject({
      type: 'EGRESS_BLOCKED',
      payload: { destinationHost: 'evil.example', destinationPort: 443 },
    });
  });

  it('captures relay denials in session telemetry and still forwards them to the UI callback', async () => {
    telemetryCapture.mockClear().mockResolvedValue(undefined);
    telemetryStart.mockClear();
    const guestVm = createFakeGuestVm('healthy');
    const events: unknown[] = [];
    const runtime = runtimeWith(guestVm, {
      telemetry,
      onRunEvent: (event: unknown) => events.push(event),
    });
    await runtime.provider.start({
      sessionId: 'telemetry-egress',
      stack: egressStack({ egress: 'ALLOWLIST', hosts: [] }),
    });
    const channel = guestVm.getChannel('vm-telemetry-egress');

    guestRequest(channel, 'CONNECT evil.example:443 HTTP/1.1\r\n\r\n');
    await vi.waitFor(() => {
      expect(relayed(channel)).toContain('403 Forbidden');
    });
    await runtime.provider.stop('telemetry-egress');
    expect(telemetryCapture).toHaveBeenCalledTimes(1);

    expect(telemetryCapture.mock.calls[0]?.[0]).toBe('telemetry-egress');
    expect(JSON.stringify(telemetryCapture.mock.calls[0]?.[1])).toContain('"origin":"RUNNER"');
    expect(JSON.stringify(telemetryCapture.mock.calls[0]?.[1])).toContain(
      '"destinationHost":"evil.example"',
    );
    expect(JSON.stringify(telemetryCapture.mock.calls[0]?.[1])).toContain('"count":1');
    expect(events).toHaveLength(1);
  });

  it('warns if relay denial telemetry cannot be captured', async () => {
    telemetryCapture.mockClear().mockRejectedValue(new Error('capture failed'));
    const warnings: string[] = [];
    const guestVm = createFakeGuestVm('healthy');
    const runtime = runtimeWith(guestVm, {
      telemetry,
      onWarning: (message: string) => warnings.push(message),
    });
    await runtime.provider.start({
      sessionId: 'telemetry-fail',
      stack: egressStack({ egress: 'ALLOWLIST', hosts: [] }),
    });

    const channel = guestVm.getChannel('vm-telemetry-fail');
    guestRequest(channel, 'CONNECT evil.example:443 HTTP/1.1\r\n\r\n');
    await vi.waitFor(() => {
      expect(relayed(channel)).toContain('403 Forbidden');
    });
    await runtime.provider.stop('telemetry-fail');
    await vi.waitFor(() => {
      expect(warnings).toContain('The telemetry agent could not durably capture a Runner event.');
    });
  });

  it('refuses everything for a session whose stack has no egress (NONE)', async () => {
    const guestVm = createFakeGuestVm('healthy');
    const runtime = runtimeWith(guestVm);
    await runtime.provider.start({
      sessionId: 'none-s',
      stack: egressStack({ egress: 'NONE', hosts: [] }),
    });
    const channel = guestVm.getChannel('vm-none-s');

    guestRequest(channel, 'CONNECT registry.npmjs.org:443 HTTP/1.1\r\n\r\n');
    await vi.waitFor(() => {
      expect(relayed(channel)).toContain('403 Forbidden');
    });
  });
});
