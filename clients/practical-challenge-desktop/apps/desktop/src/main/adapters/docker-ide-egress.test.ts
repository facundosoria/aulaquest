import type { EgressBlockedEvent } from '@tpi/contracts';
import { describe, expect, it } from 'vitest';
import { sessionLabels, type EgressPolicy } from '@tpi/core';
import { createDockerIdeEgress } from './docker-ide-egress';
import { createDockerEgressGateway, egressResourceNames } from './docker-egress-gateway';
import { fakeEngine, manualClock, type FakeOptions } from './egress-test-support';

const IMAGE = `tpi-egress-proxy@sha256:${'e'.repeat(64)}`;
const BACKEND: EgressPolicy = {
  mode: 'ALLOWLIST',
  destinations: [{ host: 'api.example.org', ports: [443] }],
};
const TOOLCHAIN_ALLOWLIST: EgressPolicy = {
  mode: 'ALLOWLIST',
  destinations: [{ host: 'repo.maven.apache.org', ports: [80, 443] }],
};
const names = egressResourceNames('s1');

function setup(options: FakeOptions = {}) {
  const fake = fakeEngine(options, names.ideProxy);
  const clock = manualClock();
  const events: EgressBlockedEvent[] = [];
  const egress = createDockerIdeEgress({
    engine: fake.engine,
    image: { resolve: () => Promise.resolve(IMAGE) },
    schedule: clock.schedule,
    onEvent: (event) => events.push(event),
    windowMs: 5_000,
  });
  return { ...fake, clock, events, egress };
}

describe('createDockerIdeEgress (IDE-009)', () => {
  it('puts the IDE proxy on its own internal network and the outbound one, nothing else', async () => {
    const t = setup();
    const networking = await t.egress.prepare('s1', BACKEND);

    expect(networking).toEqual({
      // Shared with the toolchains (RUN-005): no proxy lives on it.
      network: 'tpi-egi-s1',
      // Dedicated: only the IDE, this proxy and the editor gateway are ever attached to it.
      proxyNetwork: 'tpi-egd-s1',
      gitNetwork: 'tpi-git-s1',
      proxy: { host: 'tpi-egide-s1', port: 3128 },
    });
    expect(t.networks.map((n) => [n.name, n.internal])).toEqual([
      ['tpi-egi-s1', true],
      ['tpi-egd-s1', true],
      ['tpi-git-s1', true],
      ['tpi-ego-s1', false],
    ]);
    // Every internal network gives its containers no address in the Docker host (IDE-009).
    expect(t.networks.filter((n) => n.internal).every((n) => n.hostIsolated === true)).toBe(true);
    const proxy = t.containers.get('tpi-egide-s1')?.spec;
    expect(proxy).toMatchObject({
      image: IMAGE,
      user: '1000:1000',
      network: 'tpi-egd-s1',
      extraNetworks: ['tpi-ego-s1'],
      mounts: [{ volume: 'tpi-egidecfg-s1', target: '/etc/egress', readOnly: true }],
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
      labels: { 'tpi.session': 's1', 'tpi.role': 'egress-proxy' },
    });
    expect(proxy).not.toHaveProperty('ports');
    // Its own config volume: it never shares the toolchain proxy's resources.
    expect(t.volumes.map((v) => v.name)).toEqual(['tpi-egidecfg-s1']);
  });

  it('hands the proxy only the backend as policy, with no client files', async () => {
    const t = setup();
    await t.egress.prepare('s1', BACKEND);
    const init = t.mocks.createContainer.mock.calls.find(
      ([spec]) => spec.name === 'tpi-egidecfg-init-s1',
    )?.[0];
    const command = init?.command ?? [];
    expect(command[1]).toBe('policy.json');
    expect(JSON.parse(command[2] ?? '{}')).toEqual({
      version: 2,
      destinations: [{ host: 'api.example.org', ports: [443] }],
      listenPort: 3128,
      // The IDE channel asks for tighter limits than the proxy defaults.
      maxConnectionsPerSource: 64,
      idleTimeoutMs: 60_000,
    });
    expect(command).toHaveLength(3);
  });

  it('reports a denial as EGRESS_BLOCKED with origin IDE and no run', async () => {
    const t = setup();
    await t.egress.prepare('s1', BACKEND);
    t.print(
      `${JSON.stringify({ ev: 'EGRESS_BLOCKED', host: 'evil.example', port: 443, protocol: 'tcp', peer: 'tpi-ide-s1', count: 3 })}\n`,
    );
    await t.clock.elapse(5_000);
    expect(t.events.map((e) => e.payload)).toEqual([
      {
        origin: 'IDE',
        destinationHost: 'evil.example',
        destinationPort: 443,
        protocol: 'tcp',
        count: 3,
      },
    ]);
  });

  it('does not attribute a denial to a run even when the peer looks like a toolchain', async () => {
    const t = setup();
    await t.egress.prepare('s1', BACKEND);
    t.print(
      `${JSON.stringify({ ev: 'EGRESS_BLOCKED', host: 'evil.example', port: 443, protocol: 'tcp', peer: 'tpi-run-s1-r-1' })}\n`,
    );
    await t.clock.elapse(5_000);
    expect(t.events[0]?.payload).not.toHaveProperty('runId');
  });

  it('serves an empty allowlist (everything blocked and reported) when the backend cannot be allowed', async () => {
    const t = setup();
    await t.egress.prepare('s1', { mode: 'ALLOWLIST', destinations: [] });
    const init = t.mocks.createContainer.mock.calls.find(
      ([spec]) => spec.name === 'tpi-egidecfg-init-s1',
    )?.[0];
    expect(JSON.parse(init?.command?.[2] ?? '{}')).toMatchObject({ destinations: [] });
  });

  it('flushes pending denials when the session shuts down', async () => {
    const t = setup();
    await t.egress.prepare('s1', BACKEND);
    t.print(
      `${JSON.stringify({ ev: 'EGRESS_BLOCKED', host: 'evil.example', port: 443, protocol: 'tcp' })}\n`,
    );
    await t.egress.shutdown('s1');
    expect(t.events).toHaveLength(1);
    expect(t.stops).toContain('tpi-egide-s1');
  });

  it('fails closed when the engine does not apply the host isolation: no proxy, no IDE network', async () => {
    const t = setup({ ignoresHostIsolation: true });
    await expect(t.egress.prepare('s1', BACKEND)).rejects.toMatchObject({ code: 'denied' });
    expect(t.containers.size).toBe(0);
    expect(t.mocks.createContainer).not.toHaveBeenCalled();
  });

  it('refuses to reuse an existing network that is not isolated as it must be', async () => {
    const t = setup();
    // A leftover of that name (older app, foreign actor) with the label but without inhibit_ipv4.
    t.networks.push({ name: names.internal, internal: true, labels: sessionLabels('s1') });
    const error = await t.egress.prepare('s1', BACKEND).catch((caught: unknown) => caught);
    expect(error).toMatchObject({ code: 'denied' });
    expect((error as Error).message).toMatch(/inhibit_ipv4/);
    expect(t.mocks.createContainer).not.toHaveBeenCalled();
    // The same for a network that is not internal at all.
    const u = setup();
    u.networks.push({
      name: names.internal,
      internal: false,
      hostIsolated: true,
      labels: sessionLabels('s1'),
    });
    await expect(u.egress.prepare('s1', BACKEND)).rejects.toMatchObject({ code: 'denied' });
  });

  it('accepts an existing network that is isolated as it must be', async () => {
    const t = setup();
    t.networks.push({
      name: names.internal,
      internal: true,
      hostIsolated: true,
      labels: sessionLabels('s1'),
    });
    await expect(t.egress.prepare('s1', BACKEND)).resolves.toMatchObject({
      proxy: { host: 'tpi-egide-s1' },
    });
  });

  it('keeps the IDE proxy out of the toolchains reach, whatever their policy (RUN-015 NONE is no route)', async () => {
    const ide = setup();
    const ideNetworking = await ide.egress.prepare('s1', BACKEND);
    const ideProxy = ide.containers.get('tpi-egide-s1')?.spec;
    // The proxy is on its dedicated network and the outbound one: NOT on the toolchains' networks.
    expect([ideProxy?.network, ...(ideProxy?.extraNetworks ?? [])].sort()).toEqual(
      [names.ideProxyNetwork, names.outbound].sort(),
    );

    for (const policy of [{ mode: 'NONE' } as const, TOOLCHAIN_ALLOWLIST]) {
      const fake = fakeEngine();
      const toolchains = createDockerEgressGateway({
        engine: fake.engine,
        image: { resolve: () => Promise.resolve(IMAGE) },
        schedule: manualClock().schedule,
        onEvent: () => undefined,
      });
      const networking = await toolchains.prepare('s1', policy);
      const joined = [networking.network, ...(networking.extraNetworks ?? [])];
      // A toolchain is never attached to the IDE's network, so it cannot resolve or reach the
      // IDE proxy or the editor gateway, and the network it shares with the IDE has no proxy.
      expect(joined, policy.mode).not.toContain(ideNetworking.proxyNetwork);
      expect(joined, policy.mode).toContain(ideNetworking.network);
      expect(fake.networks.map((n) => n.name)).not.toContain(ideNetworking.proxyNetwork);
      for (const container of fake.containers.values()) {
        const onIt = [container.spec.network, ...(container.spec.extraNetworks ?? [])];
        expect(onIt, `${container.spec.name} (${policy.mode})`).not.toContain(
          ideNetworking.network,
        );
      }
    }
  });

  it('says it is the IDE whose blocked connections may go unreported when the log is lost', async () => {
    const fake = fakeEngine({ streamEnds: true }, names.ideProxy);
    const clock = manualClock();
    const degraded: string[] = [];
    const egress = createDockerIdeEgress({
      engine: fake.engine,
      image: { resolve: () => Promise.resolve(IMAGE) },
      schedule: clock.schedule,
      onEvent: () => undefined,
      onDegraded: (message) => degraded.push(message),
    });
    await egress.prepare('s1', BACKEND);
    await clock.elapse(10_000);
    expect(degraded).toHaveLength(1);
    expect(degraded[0]).toMatch(/editor/);
    expect(degraded[0]).toMatch(/dejar de informarse/);
  });

  it('refuses a session id that cannot name Docker resources', async () => {
    const t = setup();
    await expect(t.egress.prepare('../x', BACKEND)).rejects.toMatchObject({ code: 'denied' });
    expect(t.mocks.createNetwork).not.toHaveBeenCalled();
  });
});
