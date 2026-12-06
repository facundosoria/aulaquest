import type { EgressBlockedEvent } from '@tpi/contracts';
import { describe, expect, it } from 'vitest';
import type { EgressPolicy } from '@tpi/core';
import { createDockerEgressGateway, egressResourceNames } from './docker-egress-gateway';
import { EGRESS_PROXY_MEMORY_MB } from './egress-proxy-channel';
import { drive, fakeEngine, manualClock, type FakeOptions } from './egress-test-support';

const IMAGE = `tpi-egress-proxy@sha256:${'e'.repeat(64)}`;
const ALLOWLIST: EgressPolicy = {
  mode: 'ALLOWLIST',
  destinations: [
    { host: 'repo.maven.apache.org', ports: [80, 443] },
    { host: 'registry.npmjs.org', ports: [80, 443] },
    { host: 'api.example.org', ports: [80, 443] },
  ],
};
const names = egressResourceNames('s1');

function setup(options: FakeOptions & { readyTimeoutMs?: number } = {}) {
  const fake = fakeEngine(options);
  const clock = manualClock();
  const events: EgressBlockedEvent[] = [];
  const warnings: string[] = [];
  const degraded: string[] = [];
  const gateway = createDockerEgressGateway({
    engine: fake.engine,
    image: { resolve: () => Promise.resolve(IMAGE) },
    schedule: clock.schedule,
    now: () => 1_700_000_000_000 + clock.now(),
    onEvent: (event) => events.push(event),
    onWarning: (message) => warnings.push(message),
    onDegraded: (message) => degraded.push(message),
    windowMs: 5_000,
    ...(options.readyTimeoutMs === undefined ? {} : { readyTimeoutMs: options.readyTimeoutMs }),
  });
  return { ...fake, clock, events, warnings, degraded, gateway };
}

describe('createDockerEgressGateway', () => {
  it('names every resource after the session', () => {
    expect(names).toEqual({
      internal: 'tpi-egi-s1',
      ideProxyNetwork: 'tpi-egd-s1',
      gitNetwork: 'tpi-git-s1',
      toolchain: 'tpi-egt-s1',
      outbound: 'tpi-ego-s1',
      proxy: 'tpi-egress-s1',
      config: 'tpi-egcfg-s1',
      init: 'tpi-egcfg-init-s1',
      ideProxy: 'tpi-egide-s1',
      ideConfig: 'tpi-egidecfg-s1',
      ideInit: 'tpi-egidecfg-init-s1',
    });
  });

  it('re-follows a proxy log stream that ends while the proxy runs, with a growing backoff', async () => {
    const t = setup({ streamEnds: true });
    await t.gateway.prepare('s1', ALLOWLIST);
    await t.clock.elapse(0);
    // Nothing is re-followed in a tight loop: the first retry waits 500 ms.
    expect(t.mocks.streamLogs.mock.calls.length).toBe(1);
    await t.clock.elapse(500);
    expect(t.mocks.streamLogs.mock.calls.length).toBe(2);
    await t.clock.elapse(999);
    expect(t.mocks.streamLogs.mock.calls.length).toBe(2);
    await t.clock.elapse(1);
    expect(t.mocks.streamLogs.mock.calls.length).toBe(3);
    await t.clock.elapse(2_000);
    // The initial stream plus the three bounded re-follows, then it gives up.
    expect(t.mocks.streamLogs.mock.calls.length).toBe(4);
    expect(t.warnings.join('\n')).toContain('re-following with --since');
    expect(t.warnings.join('\n')).toContain('giving up');
  });

  it('tells the app, once and for good, that denials may no longer be reported when it gives up', async () => {
    const t = setup({ streamEnds: true });
    await t.gateway.prepare('s1', ALLOWLIST);
    await t.clock.elapse(10_000);
    expect(t.degraded).toHaveLength(1);
    expect(t.degraded[0]).toMatch(/herramientas/);
    expect(t.degraded[0]).toMatch(/dejar de informarse/);
    // Giving up is final: no more streams, no more messages.
    await t.clock.elapse(60_000);
    expect(t.degraded).toHaveLength(1);
    expect(t.mocks.streamLogs.mock.calls.length).toBe(4);
  });

  it('does not count sporadic drops of a healthy stream towards giving up', async () => {
    const t = setup();
    await t.gateway.prepare('s1', ALLOWLIST);
    // Ten drops, each after the stream had been fine for two minutes: never "kept ending".
    for (let i = 0; i < 10; i += 1) {
      await t.clock.elapse(120_000);
      t.endStream('tpi-egress-s1');
      await t.clock.elapse(0);
      await t.clock.elapse(500);
    }
    expect(t.degraded).toEqual([]);
    expect(t.warnings.join('\n')).not.toContain('giving up');
    expect(t.mocks.streamLogs.mock.calls.length).toBe(11);
  });

  it('still gives up when the stream drops again and again without a healthy stretch', async () => {
    const t = setup();
    await t.gateway.prepare('s1', ALLOWLIST);
    for (let i = 0; i < 4; i += 1) {
      await t.clock.elapse(5_000);
      t.endStream('tpi-egress-s1');
      await t.clock.elapse(0);
      await t.clock.elapse(10_000);
    }
    expect(t.degraded).toHaveLength(1);
  });

  it('re-follows from the last timestamp it saw and does not count a replayed denial twice', async () => {
    const t = setup();
    await t.gateway.prepare('s1', ALLOWLIST);
    const line = (at: string, host: string) =>
      `${JSON.stringify({ t: at, ev: 'EGRESS_BLOCKED', host, port: 443, protocol: 'tcp' })}\n`;
    t.print(
      line('2026-01-01T00:00:01.000Z', 'a.example') + line('2026-01-01T00:00:02.000Z', 'b.example'),
    );
    t.endStream('tpi-egress-s1');
    await t.clock.elapse(0);
    await t.clock.elapse(500);

    const second = t.mocks.streamLogs.mock.calls[1] as unknown[] | undefined;
    expect(second?.[2]).toEqual({ since: '2026-01-01T00:00:02.000Z' });
    // `--since` is inclusive: Docker replays the last line it already delivered, then new ones.
    t.print(
      line('2026-01-01T00:00:02.000Z', 'b.example') + line('2026-01-01T00:00:03.000Z', 'c.example'),
    );
    await t.clock.elapse(5_000);
    expect(t.events.map((e) => e.payload.destinationHost).sort()).toEqual([
      'a.example',
      'b.example',
      'c.example',
    ]);
    expect(t.events.every((e) => e.payload.count === 1)).toBe(true);
  });

  it('keeps a distinct denial that shares the millisecond of the last line it saw', async () => {
    const t = setup();
    await t.gateway.prepare('s1', ALLOWLIST);
    const line = (at: string, host: string) =>
      `${JSON.stringify({ t: at, ev: 'EGRESS_BLOCKED', host, port: 443, protocol: 'tcp' })}\n`;
    t.print(line('2026-01-01T00:00:01.000Z', 'a.example'));
    t.endStream('tpi-egress-s1');
    await t.clock.elapse(0);
    await t.clock.elapse(500);
    // The replay of a.example, and a different line written in the very same millisecond.
    t.print(
      line('2026-01-01T00:00:01.000Z', 'a.example') + line('2026-01-01T00:00:01.000Z', 'z.example'),
    );
    await t.clock.elapse(5_000);
    expect(t.events.map((e) => e.payload.destinationHost).sort()).toEqual([
      'a.example',
      'z.example',
    ]);
  });

  it('does not re-follow after the session shut down while a retry was pending', async () => {
    const t = setup();
    await t.gateway.prepare('s1', ALLOWLIST);
    t.endStream('tpi-egress-s1');
    await t.clock.elapse(0);
    await t.gateway.shutdown('s1');
    await t.clock.elapse(10_000);
    expect(t.mocks.streamLogs.mock.calls.length).toBe(1);
  });

  it('does not re-follow or warn while the log stream stays open', async () => {
    const t = setup();
    await t.gateway.prepare('s1', ALLOWLIST);
    expect(t.mocks.streamLogs).toHaveBeenCalledTimes(1);
    expect(t.warnings).toEqual([]);
  });

  describe('ALLOWLIST', () => {
    it('creates the internal networks, an outbound one, the config volume and a hardened proxy', async () => {
      const t = setup();
      const networking = await t.gateway.prepare('s1', ALLOWLIST);

      expect(networking).toEqual({
        network: 'tpi-egi-s1',
        extraNetworks: ['tpi-egt-s1'],
        proxy: { host: 'tpi-egress-s1', port: 3128 },
        configVolume: 'tpi-egcfg-s1',
      });
      expect(t.networks.map((n) => [n.name, n.internal])).toEqual([
        ['tpi-egi-s1', true],
        ['tpi-egt-s1', true],
        ['tpi-ego-s1', false],
      ]);
      // Both internal networks give their containers no address in the Docker host (IDE-009).
      expect(t.networks.map((n) => [n.name, n.hostIsolated === true])).toEqual([
        ['tpi-egi-s1', true],
        ['tpi-egt-s1', true],
        ['tpi-ego-s1', false],
      ]);
      for (const resource of [...t.networks, ...t.volumes]) {
        expect(resource.labels).toMatchObject({ 'tpi.session': 's1' });
      }
      // The proxy joins the network it shares with the toolchains ONLY (the IDE is not on it, so the
      // student in the IDE cannot use this wider allowlist) and the outbound one, nothing else.
      const proxy = t.containers.get('tpi-egress-s1')?.spec;
      expect(proxy).toMatchObject({
        image: IMAGE,
        user: '1000:1000',
        network: 'tpi-egt-s1',
        extraNetworks: ['tpi-ego-s1'],
        mounts: [{ volume: 'tpi-egcfg-s1', target: '/etc/egress', readOnly: true }],
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
        labels: { 'tpi.session': 's1', 'tpi.role': 'egress-proxy' },
      });
      expect(proxy?.limits).toEqual({ cpus: 0.5, memoryMb: EGRESS_PROXY_MEMORY_MB, pids: 64 });
      // No published port: nothing outside the session can reach the proxy.
      expect(proxy).not.toHaveProperty('ports');
    });

    it('hands the allowlist to the proxy as a file written by a one-shot container', async () => {
      const t = setup();
      await t.gateway.prepare('s1', ALLOWLIST);

      const init = t.mocks.createContainer.mock.calls.find(
        ([spec]) => spec.name === 'tpi-egcfg-init-s1',
      )?.[0];
      expect(init).toMatchObject({
        entrypoint: '/usr/local/bin/node',
        network: 'none',
        mounts: [{ volume: 'tpi-egcfg-s1', target: '/etc/egress' }],
      });
      const command = init?.command ?? [];
      expect(command[0]).toBe('/opt/egress/write-config.mjs');
      expect(command[1]).toBe('policy.json');
      expect(JSON.parse(command[2] ?? '{}')).toEqual({
        version: 2,
        destinations: [
          { host: 'repo.maven.apache.org', ports: [80, 443] },
          { host: 'registry.npmjs.org', ports: [80, 443] },
          { host: 'api.example.org', ports: [80, 443] },
        ],
        listenPort: 3128,
      });
      expect(command[3]).toBe('maven-settings.xml');
      expect(command[4]).toContain('<host>tpi-egress-s1</host>');
      // The init container is gone, the proxy never sees the allowlist as environment.
      expect(t.containers.has('tpi-egcfg-init-s1')).toBe(false);
      expect(t.containers.get('tpi-egress-s1')?.spec.env).toBeUndefined();
    });

    it('shares one setup between parallel first runs and reuses it afterwards', async () => {
      const t = setup();
      const [a, b] = await Promise.all([
        t.gateway.prepare('s1', ALLOWLIST),
        t.gateway.prepare('s1', ALLOWLIST),
      ]);
      expect(a).toBe(b);
      await t.gateway.prepare('s1', ALLOWLIST);
      const proxies = t.mocks.createContainer.mock.calls.filter(
        ([s]) => s.name === 'tpi-egress-s1',
      );
      expect(proxies).toHaveLength(1);
      expect(t.mocks.createNetwork).toHaveBeenCalledTimes(3);
    });

    it('rebuilds the proxy when it died or was cleaned up behind its back', async () => {
      const t = setup();
      await t.gateway.prepare('s1', ALLOWLIST);
      t.kill('tpi-egress-s1');
      await t.gateway.prepare('s1', ALLOWLIST);

      expect(t.removed).toContain('container:tpi-egress-s1');
      expect(t.removed).toContain('volume:tpi-egcfg-s1');
      expect(t.containers.get('tpi-egress-s1')?.state).toBe('running');
      expect(t.stops).toContain('tpi-egress-s1');
    });

    it('fails closed when the proxy dies while starting, leaving nothing behind', async () => {
      const t = setup({ proxyDies: true, listening: false });
      const outcome = await drive(t.clock, t.gateway.prepare('s1', ALLOWLIST));
      expect(outcome).toMatchObject({ status: 'rejected' });
      expect(String((outcome as PromiseRejectedResult).reason)).toMatch(
        /stopped while starting: bad policy/,
      );
      expect(t.containers.size).toBe(0);
      expect(t.volumes).toEqual([]);
    });

    it('fails closed when the proxy never listens', async () => {
      const t = setup({ listening: false, readyTimeoutMs: 2_000 });
      const outcome = await drive(t.clock, t.gateway.prepare('s1', ALLOWLIST));
      expect(outcome).toMatchObject({ status: 'rejected', reason: { code: 'timeout' } });
      expect(t.containers.size).toBe(0);
    });

    it('fails closed when writing the configuration fails or the image is missing', async () => {
      const broken = setup({ initExit: 1 });
      await expect(broken.gateway.prepare('s1', ALLOWLIST)).rejects.toThrow(
        /Writing the egress configuration failed/,
      );
      expect(broken.containers.size).toBe(0);

      const noImage = setup({ hasImage: false });
      await expect(noImage.gateway.prepare('s1', ALLOWLIST)).rejects.toMatchObject({
        code: 'not-found',
      });
      expect(noImage.containers.size).toBe(0);
    });

    it('refuses a session id that cannot name Docker resources', async () => {
      const t = setup();
      await expect(t.gateway.prepare('../x', ALLOWLIST)).rejects.toMatchObject({ code: 'denied' });
      await expect(t.gateway.prepare('', ALLOWLIST)).rejects.toMatchObject({ code: 'denied' });
      expect(t.mocks.createNetwork).not.toHaveBeenCalled();
    });
  });

  describe('NONE', () => {
    it('creates only the internal network: no proxy, no config, no route', async () => {
      const t = setup();
      const networking = await t.gateway.prepare('s1', { mode: 'NONE' });
      expect(networking).toEqual({ network: 'tpi-egi-s1' });
      expect(t.networks.map((n) => [n.name, n.internal])).toEqual([['tpi-egi-s1', true]]);
      expect(t.containers.size).toBe(0);
      expect(t.volumes).toEqual([]);
    });

    it('drops the proxy of an earlier ALLOWLIST policy', async () => {
      const t = setup();
      await t.gateway.prepare('s1', ALLOWLIST);
      await t.gateway.prepare('s1', { mode: 'NONE' });
      expect(t.containers.size).toBe(0);
      expect(t.volumes).toEqual([]);
    });
  });

  describe('EGRESS_BLOCKED (CON-110)', () => {
    /** A line of the proxy log: `peer` is the container it resolved behind the connection. */
    const denial = (host: string, peer?: string, port = 443, count?: number): string =>
      `${JSON.stringify({
        ev: 'EGRESS_BLOCKED',
        host,
        port,
        protocol: 'tcp',
        src: '172.20.0.3',
        peer,
        ...(count === undefined ? {} : { count }),
      })}
`;

    it('emits one event with count=40 when the proxy denies 40 attempts in a window', async () => {
      const t = setup();
      await t.gateway.prepare('s1', ALLOWLIST);

      for (let i = 0; i < 40; i += 1) t.print(denial('evil.example.com', 'tpi-run-s1-r-7'));
      t.print(denial('other.example.net', 'tpi-run-s1-r-7', 80));
      expect(t.events).toEqual([]);
      await t.clock.elapse(5_000);

      expect(t.events.map((e) => e.payload)).toEqual([
        {
          origin: 'RUNNER',
          runId: 'r-7',
          destinationHost: 'evil.example.com',
          destinationPort: 443,
          protocol: 'tcp',
          count: 40,
        },
        {
          origin: 'RUNNER',
          runId: 'r-7',
          destinationHost: 'other.example.net',
          destinationPort: 80,
          protocol: 'tcp',
          count: 1,
        },
      ]);
    });

    it('carries the accumulated count the proxy sends in a single line', async () => {
      const t = setup();
      await t.gateway.prepare('s1', ALLOWLIST);
      t.print(denial('evil.example.com', 'tpi-run-s1-r-7', 443, 40));
      await t.clock.elapse(5_000);
      expect(t.events.map((e) => e.payload)).toEqual([
        {
          origin: 'RUNNER',
          runId: 'r-7',
          destinationHost: 'evil.example.com',
          destinationPort: 443,
          protocol: 'tcp',
          count: 40,
        },
      ]);
    });

    it('keeps the runs of a session apart', async () => {
      const t = setup();
      await t.gateway.prepare('s1', ALLOWLIST);
      t.print(denial('evil.example.com', 'tpi-run-s1-r-1'));
      t.print(denial('evil.example.com', 'tpi-run-s1-r-2'));
      t.print(denial('evil.example.com', 'tpi-run-s1-r-1'));
      await t.clock.elapse(5_000);
      expect(t.events.map((e) => [e.payload.runId, e.payload.count])).toEqual([
        ['r-1', 2],
        ['r-2', 1],
      ]);
    });

    it('reports a denial without a run when the container is unknown or not a toolchain of the session', async () => {
      const t = setup();
      await t.gateway.prepare('s1', ALLOWLIST);
      t.print(denial('a.example.com'));
      t.print(denial('b.example.com', 'tpi-run-s2-r-1'));
      t.print(denial('c.example.com', 'tpi-ide-s1'));
      await t.clock.elapse(5_000);
      expect(t.events.map((e) => e.payload.destinationHost)).toEqual([
        'a.example.com',
        'b.example.com',
        'c.example.com',
      ]);
      for (const event of t.events) expect(event.payload).not.toHaveProperty('runId');
    });

    it('flushes what is pending when the session shuts down, and then stops watching', async () => {
      const t = setup();
      await t.gateway.prepare('s1', ALLOWLIST);
      t.print(denial('evil.example.com'));
      await t.gateway.shutdown('s1');
      expect(t.events).toHaveLength(1);
      expect(t.stops).toContain('tpi-egress-s1');
      await t.gateway.shutdown('s1');
      t.print(denial('evil.example.com'));
      await t.clock.elapse(10_000);
      expect(t.events).toHaveLength(1);
    });

    it('ignores log lines that are not denials', async () => {
      const t = setup();
      await t.gateway.prepare('s1', ALLOWLIST);
      t.print('garbage\n{"ev":"LISTENING"}\n');
      await t.clock.elapse(10_000);
      expect(t.events).toEqual([]);
    });
  });
});
