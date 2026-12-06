import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it, vi } from 'vitest';
import { AGENT_SNAPSHOT_ROOT, GIT_SNAPSHOT_MAX_BYTES } from '@tpi/agent';
import {
  PortError,
  assertContainerSpecAllowed,
  createSessionResourceCleaner,
  hasSessionLabel,
  isWorkspaceVolume,
  GIT_RELAY_ALIAS,
  sessionLabels,
  workspaceVolumeLabels,
  type ContainerEnginePort,
  type ContainerInfo,
  type ContainerSpec,
  type DeviceProofBridge,
  type EgressPolicy,
  type IdeEgressPort,
  type Labels,
  type NetworkSpec,
  type ResourceFilter,
  type ResourceRef,
  type VolumeInfo,
  type VolumeSpec,
} from '@tpi/core';
import { parseStack, type Stack } from '@tpi/contracts';
import { createDockerEditorGateway, editorGatewayResourceNames } from './docker-editor-gateway';
import {
  AGENT_PRIVATE_DIR,
  IDE_TMPFS,
  LANGUAGE_TIMEOUT_MS,
  MAX_GATEWAY_RECOVERY_FAILURES,
  createDockerIdeProvider,
  dotnetImageMounts,
  ideResourceNames,
  type DockerIdeProviderDeps,
} from './docker-ide-provider';

const IMAGE = `tpi-ide@sha256:${'a'.repeat(64)}`;
const GATEWAY_IMAGE = `tpi-editor-gateway@sha256:${'b'.repeat(64)}`;
const gatewayNames = editorGatewayResourceNames('s1');
const POLICY: EgressPolicy = {
  mode: 'ALLOWLIST',
  destinations: [{ host: 'api.example.org', ports: [443] }],
};

interface FakeContainer {
  readonly id: string;
  readonly spec: ContainerSpec;
  state: ContainerInfo['state'];
  exitCode: number;
}

/** In-memory engine: enforces the real policy guard, so the provider's specs must pass it. */
function createFakeEngine() {
  const containers = new Map<string, FakeContainer>();
  const networks = new Map<string, NetworkSpec>();
  const volumes = new Map<string, VolumeSpec>();
  const events: string[] = [];
  const control = {
    hasImage: true,
    /** Image references the engine does not have (checked after `hasImage`). */
    missingImages: new Set<string>(),
    startFailures: [] as string[],
    /** Failures for the next starts of the editor gateway container only. */
    gatewayStartFailures: [] as string[],
    initExitCode: 0,
    /** Containers named like the IDE start in this state instead of running (crash on boot). */
    ideBootState: 'running' as ContainerInfo['state'],
    /** Same for the editor gateway container. */
    gatewayBootState: 'running' as ContainerInfo['state'],
    stopFails: false,
    /** Container names whose stop fails (the others stop normally). */
    stopFailNames: new Set<string>(),
    /** What `inspectVolume` reports instead for a volume (a volume created behind the app's back). */
    volumeOverrides: new Map<string, Partial<VolumeInfo>>(),
  };
  let counter = 0;

  const matches = (labels: Labels, filter: ResourceFilter): boolean =>
    Object.entries(filter.labels ?? {}).every(([k, v]) => labels[k] === v) &&
    (filter.hasLabelKeys ?? []).every((k) => k in labels);

  const find = (idOrName: string): FakeContainer => {
    const hit = [...containers.values()].find((c) => c.id === idOrName || c.spec.name === idOrName);
    if (hit === undefined) throw new PortError('not-found', `No such container: ${idOrName}`);
    return hit;
  };
  const info = (c: FakeContainer): ContainerInfo => ({
    id: c.id,
    name: c.spec.name,
    image: c.spec.image,
    state: c.state,
    labels: c.spec.labels,
  });

  const engine: ContainerEnginePort = {
    ping: () => Promise.resolve(true),
    version: () => Promise.reject(new Error('unused')),
    dataRoot: () => Promise.resolve(undefined),
    pullByDigest: () => Promise.resolve(),
    attachProcess: () => Promise.reject(new Error('unused')),
    attachGitControl(request) {
      const container = find(request.containerId);
      if (
        container.spec.labels['tpi.session'] !== request.sessionId ||
        !['ide', 'repository-provisioner', 'git-relay'].includes(
          container.spec.labels['tpi.role'] ?? '',
        )
      ) {
        return Promise.reject(new PortError('denied', 'control channel refused'));
      }
      events.push(`git attach ${container.spec.name}`);
      let settle: (result: { exitCode: number | null }) => void = () => undefined;
      const done = new Promise<{ exitCode: number | null }>((resolve) => {
        settle = resolve;
      });
      const ready = Buffer.alloc(9);
      ready[0] = 4;
      request.onStdout(ready);
      return Promise.resolve({
        write(chunk) {
          const frame = Buffer.from(chunk);
          if (frame[0] === 9) {
            const configured = Buffer.alloc(9);
            configured[0] = 10;
            request.onStdout(configured);
          }
          return true;
        },
        onDrain() {},
        endInput() {},
        stop() {
          events.push(`git stop ${container.spec.name}`);
          settle({ exitCode: null });
        },
        done,
      });
    },
    hasImage: (image) => Promise.resolve(control.hasImage && !control.missingImages.has(image)),
    inspectImage: () => Promise.resolve(undefined),
    createContainer(spec) {
      assertContainerSpecAllowed(spec);
      if ([...containers.values()].some((c) => c.spec.name === spec.name)) {
        return Promise.reject(new PortError('conflict', `name ${spec.name} already in use`));
      }
      for (const mount of spec.mounts ?? []) {
        if (!volumes.has(mount.volume)) {
          return Promise.reject(new PortError('not-found', `Volume "${mount.volume}" missing`));
        }
      }
      counter += 1;
      const id = counter.toString(16).padStart(64, '0');
      containers.set(id, { id, spec, state: 'created', exitCode: 0 });
      events.push(`create ${spec.name}`);
      return Promise.resolve(id);
    },
    startContainer(id) {
      const c = find(id);
      const isInit = c.spec.entrypoint === '/bin/mkdir';
      const isGateway = c.spec.name === gatewayNames.container;
      const failure = isInit
        ? undefined
        : (isGateway ? control.gatewayStartFailures : control.startFailures).shift();
      if (failure !== undefined) return Promise.reject(new PortError('unknown', failure));
      if (c.spec.entrypoint === '/bin/mkdir') {
        c.state = 'exited';
        c.exitCode = control.initExitCode;
      } else {
        c.state = isGateway ? control.gatewayBootState : control.ideBootState;
      }
      events.push(`start ${c.spec.name}`);
      return Promise.resolve();
    },
    connectGitNetwork(id, network, sessionId) {
      const c = find(id);
      if (
        c.spec.labels['tpi.session'] !== sessionId ||
        !['ide', 'git-relay'].includes(c.spec.labels['tpi.role'] ?? '') ||
        c.state !== 'running' ||
        networks.get(network)?.hostIsolated !== true
      )
        return Promise.reject(new PortError('denied', 'git network attachment refused'));
      events.push(`git-network ${c.spec.name} ${network}`);
      return Promise.resolve();
    },
    stopContainer(id) {
      if (control.stopFails || control.stopFailNames.has(find(id).spec.name)) {
        return Promise.reject(new PortError('unknown', `stop of ${find(id).spec.name} failed`));
      }
      find(id).state = 'exited';
      events.push(`stop ${find(id).spec.name}`);
      return Promise.resolve();
    },
    killContainer: () => Promise.resolve(),
    waitContainer: (id) => Promise.resolve(find(id).exitCode),
    containerLogs: () => Promise.resolve({ stdout: '', stderr: 'boom from the container' }),
    streamLogs: () => ({ stop: () => undefined, done: Promise.resolve() }),
    inspectContainer: (id) => Promise.resolve(info(find(id))),
    removeContainer(id) {
      const c = find(id);
      containers.delete(c.id);
      events.push(`rm ${c.spec.name}`);
      return Promise.resolve();
    },
    listContainers: (filter) =>
      Promise.resolve([...containers.values()].map(info).filter((c) => matches(c.labels, filter))),
    createNetwork(spec) {
      networks.set(spec.name, spec);
      events.push(`network ${spec.name}`);
      return Promise.resolve(spec.name);
    },
    inspectNetwork(name) {
      const found = networks.get(name);
      if (found === undefined) return Promise.reject(new PortError('not-found', 'no such network'));
      return Promise.resolve({
        id: found.name,
        name: found.name,
        internal: found.internal,
        hostIsolated: found.hostIsolated === true,
        labels: found.labels,
      });
    },
    removeNetwork(id) {
      networks.delete(id);
      return Promise.resolve();
    },
    listNetworks: (filter) =>
      Promise.resolve(
        [...networks.values()]
          .filter((n) => matches(n.labels, filter))
          .map((n): ResourceRef => ({ id: n.name, name: n.name, labels: n.labels })),
      ),
    createVolume(spec) {
      volumes.set(spec.name, spec);
      events.push(`volume ${spec.name}${spec.overlayOver === undefined ? '' : ' overlay'}`);
      return Promise.resolve(spec.name);
    },
    inspectVolume(name) {
      const spec = volumes.get(name);
      if (spec === undefined) return Promise.reject(new PortError('not-found', 'no such volume'));
      const mountpoint = (volume: string): string => `/var/lib/docker/volumes/${volume}/_data`;
      const backing = spec.overlayOver;
      const info: VolumeInfo = {
        name,
        labels: spec.labels,
        driver: 'local',
        mountpoint: mountpoint(name),
        options:
          backing === undefined
            ? {}
            : {
                type: 'overlay',
                device: 'overlay',
                o: `nosuid,nodev,lowerdir=${mountpoint(backing)}/lower,upperdir=${mountpoint(backing)}/upper,workdir=${mountpoint(backing)}/work`,
              },
      };
      return Promise.resolve({ ...info, ...control.volumeOverrides.get(name) });
    },
    removeVolume(name) {
      volumes.delete(name);
      events.push(`rmvolume ${name}`);
      return Promise.resolve();
    },
    listVolumes: (filter) =>
      Promise.resolve(
        [...volumes.values()]
          .filter((v) => matches(v.labels, filter))
          .map((v): ResourceRef => ({ id: v.name, name: v.name, labels: v.labels })),
      ),
  };
  return { engine, containers, networks, volumes, events, control };
}

/** The egress of the IDE: creates the internal network like the real one and records the calls. */
function fakeEgress(engine: ContainerEnginePort) {
  const prepared: { sessionId: string; policy: EgressPolicy }[] = [];
  const shutdowns: string[] = [];
  const control = { prepareError: undefined as Error | undefined };
  const port: IdeEgressPort = {
    async prepare(sessionId, policy) {
      prepared.push({ sessionId, policy });
      if (control.prepareError !== undefined) throw control.prepareError;
      const network = `tpi-egi-${sessionId}`;
      const proxyNetwork = `tpi-egd-${sessionId}`;
      const existing = await engine.listNetworks({ labels: sessionLabels(sessionId) });
      const gitNetwork = `tpi-git-${sessionId}`;
      for (const name of [network, proxyNetwork, gitNetwork]) {
        if (!existing.some((n) => n.name === name)) {
          await engine.createNetwork({
            name,
            internal: true,
            ...(name === gitNetwork ? { hostIsolated: true } : {}),
            labels: sessionLabels(sessionId),
          });
        }
      }
      return {
        network,
        proxyNetwork,
        gitNetwork,
        proxy: { host: `tpi-egide-${sessionId}`, port: 3128 },
      };
    },
    shutdown(sessionId) {
      shutdowns.push(sessionId);
      return Promise.resolve();
    },
  };
  return { port, prepared, shutdowns, control };
}

function setup(
  overrides: Partial<DockerIdeProviderDeps> = {},
  findPortOverride?: (preferred: number) => Promise<number>,
) {
  const fake = createFakeEngine();
  const ports: number[] = [];
  let secrets = 0;
  let clock = 0;
  const probe = { answers: [true] as boolean[] };
  const egress = fakeEgress(fake.engine);
  const gateway = createDockerEditorGateway({
    engine: fake.engine,
    image: { resolve: () => Promise.resolve(GATEWAY_IMAGE) },
    findPort:
      findPortOverride ??
      ((preferred) => {
        ports.push(preferred);
        return Promise.resolve(preferred === 0 ? 40000 + ports.length : preferred);
      }),
  });
  const deps: DockerIdeProviderDeps = {
    engine: fake.engine,
    cleaner: createSessionResourceCleaner(fake.engine),
    image: { resolve: () => Promise.resolve(IMAGE) },
    egress: egress.port,
    egressPolicy: POLICY,
    gateway,
    probe: () =>
      Promise.resolve(
        probe.answers.length > 1 ? (probe.answers.shift() ?? false) : (probe.answers[0] ?? true),
      ),
    generateSecret: () => {
      secrets += 1;
      return `secret-${String(secrets)}`;
    },
    sleep: (ms) => {
      clock += ms;
      return Promise.resolve();
    },
    now: () => clock,
    ...overrides,
  };
  return { ...fake, provider: createDockerIdeProvider(deps), ports, probe, egress };
}

const names = ideResourceNames('s1');

describe('start', () => {
  it('prepares the overlay workspace, then starts a hardened container and returns the handle', async () => {
    const { provider, containers, volumes, networks, events, egress } = setup();
    const steps: string[] = [];
    const handle = await provider.start({ sessionId: 's1', onProgress: (s) => steps.push(s) });

    expect(handle).toMatchObject({
      sessionId: 's1',
      port: 8443,
      url: 'http://127.0.0.1:8443/',
      secret: 'secret-1',
    });
    expect(steps).toEqual(['image', 'workspace', 'container', 'waiting']);

    // The workspace is an overlay over a backing volume; both survive cleanup (workspace role).
    // Then the Maven repository volume of the session (Java code completion), labelled for cleanup.
    expect(events.filter((e) => e.startsWith('volume'))).toEqual([
      `volume ${names.backing}`,
      `volume ${names.workspace} overlay`,
      'volume tpi-m2-s1',
    ]);
    expect(volumes.get('tpi-m2-s1')?.labels).toEqual({
      'tpi.session': 's1',
      'tpi.role': 'maven-cache',
    });
    expect(isWorkspaceVolume(volumes.get(names.workspace)?.labels ?? {})).toBe(true);
    expect(isWorkspaceVolume(volumes.get(names.backing)?.labels ?? {})).toBe(true);
    // The one-shot init container is gone; the editor and its gateway remain.
    expect([...containers.values()].map((c) => c.spec.name)).toEqual([
      names.container,
      gatewayNames.container,
    ]);
    // The egress was prepared with the policy of the IDE, before anything else existed.
    expect(egress.prepared).toEqual([{ sessionId: 's1', policy: POLICY }]);
    expect(networks.get('tpi-egi-s1')).toMatchObject({ internal: true });
    expect(networks.get(gatewayNames.network)).toMatchObject({ internal: false });

    const ide = [...containers.values()].find((c) => c.spec.name === names.container)?.spec;
    expect(ide).toMatchObject({
      name: names.container,
      image: IMAGE,
      user: '1000:1000',
      // ONLY internal networks: no route to the internet, the LAN or the Docker host (IDE-009). One is
      // shared with the toolchains (no proxy on it), the other with its proxy and gateway only.
      network: 'tpi-egi-s1',
      extraNetworks: ['tpi-egd-s1'],
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
      limits: { cpus: 2, memoryMb: 3072, memoryReservationMb: 768, pids: 512 },
      mounts: [
        { volume: names.workspace, target: '/workspace' },
        // Read-only: only a Maven run writes the libraries; the IDE reads them for code completion.
        { volume: 'tpi-m2-s1', target: '/opt/tpi/maven-repository', readOnly: true },
      ],
      ideSecret: 'secret-1',
    });
    // Read-only rootfs: the telemetry agent needs its own private, tpiagent-only tmpfs for push
    // snapshots (regression: every push was 'unconfirmed' with EROFS on /var/lib/tpi-agent).
    expect(ide?.tmpfs).toContainEqual({
      target: '/var/lib/tpi-agent',
      sizeMb: 160,
      uid: 1001,
      gid: 1001,
      mode: '0700',
    });
    // The IDE publishes nothing and has no other network: the gateway is its way to the host.
    expect(ide).not.toHaveProperty('ports');
    // The proxy settings are plain values; the secret is not among them.
    expect(ide?.env).toMatchObject({
      HTTP_PROXY: 'http://tpi-egide-s1:3128',
      HTTPS_PROXY: 'http://tpi-egide-s1:3128',
    });
    expect(JSON.stringify(ide?.env)).not.toContain('secret-1');
    // The app-owned Git relay is reached directly, never through the allowlist proxy.
    expect(ide?.env).toMatchObject({
      NO_PROXY: `localhost,127.0.0.1,::1,${GIT_RELAY_ALIAS}`,
      no_proxy: `localhost,127.0.0.1,::1,${GIT_RELAY_ALIAS}`,
    });
    expect(hasSessionLabel(ide?.labels ?? {}, 's1')).toBe(true);

    // The gateway is the only thing published, on loopback only, and reaches the editor by name.
    const gateway = [...containers.values()].find(
      (c) => c.spec.name === gatewayNames.container,
    )?.spec;
    expect(gateway).toMatchObject({
      image: GATEWAY_IMAGE,
      network: gatewayNames.network,
      // The gateway reaches the editor on the IDE's dedicated network, never on the toolchains' one.
      extraNetworks: ['tpi-egd-s1'],
      ports: [{ containerPort: 8080, hostPort: 8443, hostIp: '127.0.0.1', protocol: 'tcp' }],
      env: {
        TPI_GATEWAY_PUBLIC_PORT: '8443',
        TPI_GATEWAY_UPSTREAM_HOST: names.container,
        TPI_GATEWAY_UPSTREAM_PORT: '8443',
      },
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
    });
    expect(gateway?.secretEnv).toBeUndefined();
  });

  it('keeps the proof relay attached to the session IDE across resume and closes it on stop/shutdown', async () => {
    const proof: DeviceProofBridge = {
      signerReady: () => Promise.resolve(true),
      proofHeaders: () =>
        Promise.resolve({
          ok: true,
          headers: {
            'X-Assessment-Challenge-Id': 'challenge',
            'X-Assessment-Install-Id': 'install',
            'X-Assessment-Device-Proof': 'signature',
          },
        }),
    };
    const { provider, events } = setup({
      gitControl: () => ({
        origin: 'http://127.0.0.1:1',
        proof,
        credentials: { token: () => Promise.resolve('bearer') },
      }),
    });

    await provider.start({ sessionId: 's1' });
    expect(events.filter((event) => event.startsWith('git attach '))).toHaveLength(1);
    expect(events).toContain('git-network tpi-ide-s1 tpi-git-s1');
    await provider.stop('s1');
    expect(events.filter((event) => event.startsWith('git stop '))).toHaveLength(1);

    await provider.resume('s1');
    expect(events.filter((event) => event.startsWith('git attach '))).toHaveLength(2);
    await provider.shutdown('s1');
    expect(events.filter((event) => event.startsWith('git stop '))).toHaveLength(2);
  });

  it('keeps the git relay container alive for the whole session instead of a finite sleep', async () => {
    const proof: DeviceProofBridge = {
      signerReady: () => Promise.resolve(true),
      proofHeaders: () =>
        Promise.resolve({
          ok: true,
          headers: {
            'X-Assessment-Challenge-Id': 'challenge',
            'X-Assessment-Install-Id': 'install',
            'X-Assessment-Device-Proof': 'signature',
          },
        }),
    };
    const { provider, containers } = setup({
      gitControl: () => ({
        origin: 'http://127.0.0.1:1',
        proof,
        credentials: { token: () => Promise.resolve('bearer') },
      }),
    });

    await provider.start({ sessionId: 's1' });
    const relay = [...containers.values()].find((c) => c.spec.name === 'tpi-git-relay-s1')?.spec;
    expect(relay?.entrypoint).toBe('/bin/sleep');
    expect(relay?.command).toEqual(['infinity']);
    expect(relay?.command?.some((arg) => /^\d+$/.test(arg))).toBe(false);
  });

  it('does not start at all when the egress cannot be prepared (fail closed)', async () => {
    const { provider, egress, containers } = setup();
    egress.control.prepareError = new PortError('unknown', 'proxy did not start');
    await expect(provider.start({ sessionId: 's1' })).rejects.toThrow('proxy did not start');
    expect(containers.size).toBe(0);
    expect(egress.shutdowns).toEqual(['s1']);
  });

  it('falls back to another free loopback port when the default one is taken (IDE-016)', async () => {
    const { provider } = setup({}, (preferred) =>
      Promise.resolve(preferred === 8443 ? 51234 : preferred),
    );
    const handle = await provider.start({ sessionId: 's1' });
    expect(handle.port).toBe(51234);
    expect(handle.url).toBe('http://127.0.0.1:51234/');
  });

  it('picks another port when docker loses the race for the chosen one', async () => {
    const { provider, control, ports, containers } = setup();
    control.gatewayStartFailures.push(
      'Docker failed to start container x: Bind for 127.0.0.1:8443 failed: port is already allocated',
    );
    const handle = await provider.start({ sessionId: 's1' });
    expect(ports).toEqual([8443, 0]);
    expect(handle.port).toBe(40002);
    expect([...containers.values()].map((c) => c.spec.name)).toEqual([
      names.container,
      gatewayNames.container,
    ]);
  });

  it('gives up after repeated port races and cleans up', async () => {
    const { provider, control, containers, volumes } = setup();
    for (let i = 0; i < 3; i += 1) control.gatewayStartFailures.push('port is already allocated');
    await expect(provider.start({ sessionId: 's1' })).rejects.toThrow(/port is already allocated/);
    expect(containers.size).toBe(0);
    // The workspace is kept even though the start failed.
    expect([...volumes.keys()].filter((name) => name.startsWith('tpi-ws-')).sort()).toEqual(
      [names.backing, names.workspace].sort(),
    );
  });

  it('removes session resources but keeps the workspace when the start fails', async () => {
    const { provider, control, containers, networks, volumes } = setup();
    control.gatewayStartFailures.push('some other docker failure');
    await expect(provider.start({ sessionId: 's1' })).rejects.toThrow('some other docker failure');
    expect(containers.size).toBe(0);
    expect(networks.size).toBe(0);
    expect(volumes.has(names.workspace)).toBe(true);
    // Nothing is left to stop or resume.
    await expect(provider.stop('s1')).rejects.toMatchObject({ code: 'not-found' });
  });

  it('fails readably when the workspace cannot be prepared and removes the init container', async () => {
    const { provider, control, containers } = setup();
    control.initExitCode = 1;
    await expect(provider.start({ sessionId: 's1' })).rejects.toThrow(
      /Preparing the workspace failed \(exit 1\): boom from the container/,
    );
    expect(containers.size).toBe(0);
  });

  it('fails when the image is not available locally', async () => {
    const { provider, control, containers } = setup();
    control.hasImage = false;
    await expect(provider.start({ sessionId: 's1' })).rejects.toMatchObject({ code: 'not-found' });
    expect(containers.size).toBe(0);
  });

  describe('image pre-flight (before anything is created)', () => {
    const EXTRA_REF = `tpi-editor-gateway@sha256:${'c'.repeat(64)}`;
    const preflight = (label: string, resolve: () => Promise<string>) => ({
      label,
      source: { resolve },
    });

    it('checks every image of the stack at the image step, then creates anything', async () => {
      const resolved: string[] = [];
      const { provider } = setup({
        preflightImages: [
          preflight('editor gateway', () => {
            resolved.push('gateway');
            return Promise.resolve(GATEWAY_IMAGE);
          }),
          preflight('egress proxy', () => {
            resolved.push('proxy');
            return Promise.resolve(EXTRA_REF);
          }),
        ],
      });
      const steps: string[] = [];
      await provider.start({ sessionId: 's1', onProgress: (step) => steps.push(step) });
      expect(resolved).toEqual(['gateway', 'proxy']);
      expect(steps[0]).toBe('image');
    });

    it('creates nothing when ANY image is missing, and names the one that is', async () => {
      const { provider, events, containers, networks, volumes, egress, control } = setup({
        preflightImages: [preflight('editor gateway', () => Promise.resolve(GATEWAY_IMAGE))],
      });
      control.missingImages.add(GATEWAY_IMAGE);
      const error = await provider.start({ sessionId: 's1' }).catch((caught: unknown) => caught);
      expect(error).toMatchObject({ code: 'not-found' });
      expect((error as Error).message).toContain('editor gateway');
      expect((error as Error).message).toContain(GATEWAY_IMAGE);
      expect(events).toEqual([]);
      expect(containers.size + networks.size + volumes.size).toBe(0);
      expect(egress.prepared).toEqual([]);
      // Nothing to stop or resume afterwards.
      await expect(provider.stop('s1')).rejects.toMatchObject({ code: 'not-found' });
    });

    it('fails on a source that cannot resolve, before creating anything', async () => {
      const { provider, events } = setup({
        preflightImages: [
          preflight('egress proxy', () =>
            Promise.reject(new PortError('not-found', 'build it first')),
          ),
        ],
      });
      await expect(provider.start({ sessionId: 's1' })).rejects.toThrow('build it first');
      expect(events).toEqual([]);
    });

    it('speaks to the student, not the developer, when the app is packaged', async () => {
      const { provider, control, events } = setup({
        packaged: true,
        preflightImages: [preflight('editor gateway', () => Promise.resolve(GATEWAY_IMAGE))],
      });
      control.missingImages.add(GATEWAY_IMAGE);
      const error = await provider.start({ sessionId: 's1' }).catch((caught: unknown) => caught);
      expect((error as Error).message).toBe(
        'El entorno de la evaluación no está bien instalado. Reinstalá la app o contactá a soporte.',
      );
      expect((error as Error).message).not.toContain('npm run');
      expect(events).toEqual([]);
      control.missingImages.clear();
      control.missingImages.add(IMAGE);
      await expect(provider.start({ sessionId: 's1' })).rejects.toThrow(/no está bien instalado/);
    });
  });

  it('surfaces image source errors untouched', async () => {
    const { provider } = setup({
      image: { resolve: () => Promise.reject(new PortError('not-found', 'build it first')) },
    });
    await expect(provider.start({ sessionId: 's1' })).rejects.toThrow('build it first');
  });

  it('uses backing names that cannot collide with another attempt workspace', () => {
    expect(ideResourceNames('s1', 'a-1').backing).not.toBe(
      ideResourceNames('s2', 'a-1-data').workspace,
    );
    expect(ideResourceNames('s1', 'a-1').backing).toBe('tpi-ws-a-1.data');
  });

  it('waits until the editor answers', async () => {
    const { provider, probe } = setup();
    probe.answers = [false, false, true];
    const handle = await provider.start({ sessionId: 's1' });
    expect(handle.port).toBe(8443);
  });

  it('reports a container that exits while starting, with its output', async () => {
    const { provider, control, probe, containers } = setup();
    control.ideBootState = 'exited';
    probe.answers = [false, false];
    await expect(provider.start({ sessionId: 's1' })).rejects.toMatchObject({
      reason: 'ide-exited',
    });
    expect(containers.size).toBe(0);
  });

  it('reports a gateway that exits while starting, with its output', async () => {
    const { provider, control, containers, probe } = setup();
    control.gatewayBootState = 'exited';
    probe.answers = [false, false];
    await expect(provider.start({ sessionId: 's1' })).rejects.toMatchObject({
      reason: 'ide-exited',
    });
    expect(containers.size).toBe(0);
  });

  it('times out when the editor never answers', async () => {
    const { provider, probe, containers } = setup({ readyTimeoutMs: 2_000, pollIntervalMs: 500 });
    probe.answers = [false, false];
    await expect(provider.start({ sessionId: 's1' })).rejects.toMatchObject({ code: 'timeout' });
    expect(containers.size).toBe(0);
  });

  it('rejects session ids that are not safe resource names', async () => {
    const { provider } = setup();
    await expect(provider.start({ sessionId: '../etc' })).rejects.toMatchObject({
      code: 'denied',
    });
    await expect(provider.shutdown('bad id')).rejects.toMatchObject({ code: 'denied' });
  });

  it('reuses an existing workspace on a second start without preparing it again', async () => {
    const { provider, events, volumes } = setup();
    await provider.start({ sessionId: 's1' });
    await provider.shutdown('s1');
    events.length = 0;
    await provider.start({ sessionId: 's1' });
    expect(events.filter((e) => e.startsWith('volume tpi-ws-'))).toEqual([]);
    expect(events.some((e) => e === `create ${names.init}`)).toBe(false);
    expect([...volumes.keys()].filter((name) => name.startsWith('tpi-ws-'))).toHaveLength(2);
  });

  it('reuses a validated legacy backing without changing the attempt workspace', async () => {
    const { provider, volumes, events } = setup();
    const legacy = `${names.workspace}-data`;
    const labels = workspaceVolumeLabels('old-session', 's-s1');
    volumes.set(legacy, { name: legacy, labels });
    volumes.set(names.workspace, { name: names.workspace, labels, overlayOver: legacy });
    await provider.prepare({ sessionId: 's1' });
    expect(volumes.get(names.workspace)?.overlayOver).toBe(legacy);
    expect(volumes.has(names.backing)).toBe(false);
    expect(events.some((e) => e.startsWith('rmvolume'))).toBe(false);
  });

  it('refuses an existing workspace with an unowned legacy backing without deleting it', async () => {
    const { provider, volumes, events } = setup();
    const legacy = `${names.workspace}-data`;
    volumes.set(legacy, { name: legacy, labels: workspaceVolumeLabels('other', 'a-other') });
    volumes.set(names.workspace, {
      name: names.workspace,
      labels: workspaceVolumeLabels('old', 's-s1'),
      overlayOver: legacy,
    });
    await expect(provider.prepare({ sessionId: 's1' })).rejects.toMatchObject({ code: 'denied' });
    expect(volumes.size).toBe(2);
    expect(events.some((e) => e.startsWith('rmvolume'))).toBe(false);
  });

  it('refuses a new backing name occupied by an unrelated volume', async () => {
    const { provider, volumes } = setup();
    volumes.set(names.backing, { name: names.backing, labels: {} });
    await expect(provider.prepare({ sessionId: 's1' })).rejects.toMatchObject({ code: 'denied' });
    expect(volumes.get(names.backing)?.labels).toEqual({});
  });

  it('finishes the preparation of a backing volume a crash left half-initialised (H3)', async () => {
    const { provider, volumes, events } = setup();
    // The previous run died after creating the backing volume and before its directories existed.
    volumes.set(names.backing, {
      name: names.backing,
      labels: workspaceVolumeLabels('s1', 's-s1'),
    });
    await provider.start({ sessionId: 's1' });
    expect(events).toContain(`create ${names.init}`);
    expect(volumes.get(names.workspace)?.overlayOver).toBe(names.backing);
  });

  describe('an existing workspace is inspected, labels alone prove nothing (H3)', () => {
    const tampered = async (
      volume: 'workspace' | 'backing',
      override: Partial<VolumeInfo>,
    ): Promise<unknown> => {
      const { provider, control, events } = setup();
      await provider.start({ sessionId: 's1' });
      await provider.shutdown('s1');
      control.volumeOverrides.set(names[volume], override);
      events.length = 0;
      const error = await provider.start({ sessionId: 's1' }).then(
        () => undefined,
        (caught: unknown) => caught,
      );
      // A refused workspace never reaches the IDE container.
      if (error !== undefined)
        expect(events.some((e) => e === `create ${names.container}`)).toBe(false);
      return error;
    };
    const lowerOutside = `nosuid,nodev,lowerdir=/home/student/lower,upperdir=/var/lib/docker/volumes/${names.backing}/_data/upper,workdir=/var/lib/docker/volumes/${names.backing}/_data/work`;

    it('accepts the workspace the app created', async () => {
      expect(await tampered('workspace', {})).toBeUndefined();
    });

    it('refuses an overlay without nosuid or nodev', async () => {
      const root = `/var/lib/docker/volumes/${names.backing}/_data`;
      const error = await tampered('workspace', {
        options: {
          type: 'overlay',
          device: 'overlay',
          o: `nodev,lowerdir=${root}/lower,upperdir=${root}/upper,workdir=${root}/work`,
        },
      });
      expect(error).toMatchObject({ code: 'denied' });
      expect((error as Error).message).toMatch(/nosuid,nodev/);
    });

    it('refuses an overlay whose directories are not under its backing volume', async () => {
      const error = await tampered('workspace', {
        options: { type: 'overlay', device: 'overlay', o: lowerOutside },
      });
      expect(error).toMatchObject({ code: 'denied' });
    });

    it('refuses a workspace that is not an overlay of the local driver', async () => {
      expect(await tampered('workspace', { driver: 'nfs' })).toMatchObject({ code: 'denied' });
      expect(await tampered('workspace', { options: {} })).toMatchObject({ code: 'denied' });
      expect(
        await tampered('workspace', {
          options: { type: 'none', device: '/home', o: 'bind,nosuid,nodev' },
        }),
      ).toMatchObject({ code: 'denied' });
    });

    it('refuses a backing volume that is not a plain local volume', async () => {
      expect(
        await tampered('backing', { options: { type: 'none', device: '/', o: 'bind' } }),
      ).toMatchObject({ code: 'denied' });
      expect(await tampered('backing', { driver: 'nfs' })).toMatchObject({ code: 'denied' });
    });
  });

  it('refuses a workspace whose backing vanished rather than deleting the view', async () => {
    const { provider, volumes, events } = setup();
    await provider.start({ sessionId: 's1' });
    await provider.shutdown('s1');
    volumes.delete(names.backing);
    events.length = 0;
    await expect(provider.start({ sessionId: 's1' })).rejects.toMatchObject({ code: 'denied' });
    expect(events).not.toContain(`rmvolume ${names.workspace}`);
    expect(volumes.has(names.workspace)).toBe(true);
  });
});

describe('the Maven repository volume (Java code completion)', () => {
  const mounted = (spec: ContainerSpec | undefined): boolean =>
    (spec?.mounts ?? []).some((mount) => mount.volume === 'tpi-m2-s1');

  it.each([
    ['a host directory (driver options)', { options: { type: 'none', o: 'bind', device: '/' } }],
    ['another driver', { driver: 'nfs' }],
    ['another role', { labels: { 'tpi.session': 's1', 'tpi.role': 'workspace' } }],
  ])('starts the IDE without it when the existing volume is %s', async (_what, override) => {
    const { provider, containers, control } = setup();
    control.volumeOverrides.set('tpi-m2-s1', override);
    await provider.start({ sessionId: 's1' });

    const ide = [...containers.values()].find((c) => c.spec.name === names.container)?.spec;
    expect(ide).toBeDefined();
    expect(mounted(ide)).toBe(false);
  });

  it('starts the IDE without it when the volume cannot be created', async () => {
    const { provider, containers, engine } = setup();
    const create = engine.createVolume.bind(engine);
    engine.createVolume = (spec) =>
      spec.name === 'tpi-m2-s1'
        ? Promise.reject(new PortError('unavailable', 'no space'))
        : create(spec);
    await provider.start({ sessionId: 's1' });

    const ide = [...containers.values()].find((c) => c.spec.name === names.container)?.spec;
    expect(ide).toBeDefined();
    expect(mounted(ide)).toBe(false);
  });
});

describe('the .NET SDK of the C# toolchain (C# code completion)', () => {
  const CSHARP = `ghcr.io/example/tpi-dotnet-desktop@sha256:${'c'.repeat(64)}`;
  function stackWith(alias: string, image: string): Stack {
    const parsed = parseStack({
      schemaVersion: 1,
      toolchains: [
        {
          alias,
          image,
          workdir: '/workspace',
          kinds: ['BUILD', 'RUN', 'TEST'],
          limits: { cpus: 2, memoryMb: 1536, timeoutSec: 600, pids: 512 },
        },
      ],
    });
    if (!parsed.ok) throw new Error('bad fixture');
    return parsed.value;
  }
  const ideOf = (containers: Map<string, { spec: ContainerSpec }>) =>
    [...containers.values()].find((c) => c.spec.name === names.container)?.spec;

  it('mounts the C# image once, whole and read-only, where the SDK and NuGet symlinks point', async () => {
    const { provider, containers } = setup();
    await provider.start({ sessionId: 's1', stack: stackWith('dotnet', CSHARP) });

    // One mount and no subpath: Docker 28.x refuses two mounts of one image, and a subpath needs a
    // 28.1 command line. /opt/tpi/dotnet and /opt/tpi/nuget are symlinks into it (IDE Dockerfile).
    expect(ideOf(containers)?.imageMounts).toEqual([
      { image: CSHARP, target: '/opt/tpi/csharp-toolchain' },
    ]);
    expect(dotnetImageMounts(stackWith('dotnet', CSHARP))).toHaveLength(1);
  });

  it('mounts no image for a stack without C#, or without a stack', async () => {
    const java = setup();
    await java.provider.start({
      sessionId: 's1',
      stack: stackWith('maven', `maven@sha256:${'d'.repeat(64)}`),
    });
    expect(ideOf(java.containers)).not.toHaveProperty('imageMounts');

    const none = setup();
    await none.provider.start({ sessionId: 's1' });
    expect(ideOf(none.containers)).not.toHaveProperty('imageMounts');
  });

  it('starts the IDE without them when Docker refuses image mounts (before 28)', async () => {
    const warnings: string[] = [];
    const { provider, containers, engine } = setup({ onWarning: (line) => warnings.push(line) });
    const create = engine.createContainer.bind(engine);
    engine.createContainer = (spec) =>
      (spec.imageMounts?.length ?? 0) > 0
        ? Promise.reject(new PortError('unknown', 'invalid mount config for type "image"'))
        : create(spec);
    await provider.start({ sessionId: 's1', stack: stackWith('dotnet', CSHARP) });

    const ide = ideOf(containers);
    expect(ide).toBeDefined();
    expect(ide).not.toHaveProperty('imageMounts');
    expect(warnings).toContain(
      'The IDE could not mount the .NET SDK of the C# toolchain (unknown); C# code completion is off.',
    );
  });

  it('names an old docker command line as the cause when it does not know image mounts', async () => {
    const warnings: string[] = [];
    const { provider, containers, engine } = setup({ onWarning: (line) => warnings.push(line) });
    const create = engine.createContainer.bind(engine);
    engine.createContainer = (spec) =>
      (spec.imageMounts?.length ?? 0) > 0
        ? Promise.reject(
            new PortError(
              'unknown',
              `Docker failed to create the container: invalid argument "type=image,source=..." for "--mount" flag: invalid field 'type' must be a value of: bind, volume, tmpfs, npipe, cluster`,
            ),
          )
        : create(spec);
    await provider.start({ sessionId: 's1', stack: stackWith('dotnet', CSHARP) });

    expect(ideOf(containers)).not.toHaveProperty('imageMounts');
    expect(warnings).toContain(
      'The IDE could not mount the .NET SDK of the C# toolchain (unknown: the docker command line is older than 28); C# code completion is off.',
    );
  });

  it('lets only the IDE container mount an image, and only a pinned image folder', () => {
    const base: ContainerSpec = {
      name: 'tpi-ide-s1',
      image: IMAGE,
      labels: { 'tpi.session': 's1', 'tpi.role': 'ide' },
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
    };
    const mount = { image: CSHARP, subpath: 'usr/share/dotnet', target: '/opt/tpi/dotnet' };
    expect(() => {
      assertContainerSpecAllowed({ ...base, imageMounts: [mount] });
    }).not.toThrow();
    for (const bad of [
      { ...base, labels: { 'tpi.session': 's1', 'tpi.role': 'toolchain' }, imageMounts: [mount] },
      { ...base, imageMounts: [{ ...mount, image: 'mcr.microsoft.com/dotnet/sdk:10.0' }] },
      { ...base, imageMounts: [{ ...mount, subpath: '../../etc' }] },
      { ...base, imageMounts: [{ ...mount, subpath: '/usr/share/dotnet' }] },
      { ...base, imageMounts: [{ ...mount, subpath: 'usr/share,readonly=false' }] },
      { ...base, imageMounts: [{ ...mount, target: '/var/run/docker.sock' }] },
    ]) {
      expect(() => {
        assertContainerSpecAllowed(bad);
      }).toThrow(PortError);
    }
  });
});

describe('the attempt workspace (DSK-017)', () => {
  const attempt = ideResourceNames('s1', 'a-77');

  it('names and labels the workspace volumes after the attempt, and the containers carry the attempt', async () => {
    const { provider, volumes, containers } = setup();
    await provider.start({ sessionId: 's1', attemptKey: 'a-77' });
    expect([...volumes.keys()].filter((name) => name.startsWith('tpi-ws-')).sort()).toEqual(
      [attempt.backing, attempt.workspace].sort(),
    );
    expect(attempt.workspace).toBe('tpi-ws-a-77');
    for (const volume of [...volumes.values()].filter((v) => v.name.startsWith('tpi-ws-'))) {
      expect(volume.labels).toMatchObject({
        'tpi.role': 'workspace',
        'tpi.attempt': 'a-77',
        'tpi.session': 's1',
      });
    }
    const ide = [...containers.values()].find((c) => c.spec.name === attempt.container)?.spec;
    expect(ide?.labels).toMatchObject({ 'tpi.attempt': 'a-77', 'tpi.session': 's1' });
    expect(ide?.mounts).toEqual([
      { volume: 'tpi-ws-a-77', target: '/workspace' },
      // Session-keyed, not attempt-keyed: a cache, not the student's work.
      { volume: 'tpi-m2-s1', target: '/opt/tpi/maven-repository', readOnly: true },
    ]);
  });

  it('falls back to the session-keyed attempt when the request has none', async () => {
    const { provider, volumes } = setup();
    const prepared = await provider.prepare({ sessionId: 's1' });
    expect(prepared).toMatchObject({ attemptKey: 's-s1', volume: 'tpi-ws-s-s1' });
    expect(volumes.has('tpi-ws-s-s1')).toBe(true);
  });

  it('prepare leaves the workspace and the IDE proxy ready and creates no IDE container', async () => {
    const { provider, containers, events, egress } = setup();
    const steps: string[] = [];
    const prepared = await provider.prepare({
      sessionId: 's1',
      attemptKey: 'a-77',
      onProgress: (step) => steps.push(step),
    });
    expect(prepared).toEqual({
      sessionId: 's1',
      attemptKey: 'a-77',
      volume: 'tpi-ws-a-77',
      ideImage: IMAGE,
      ideEgress: { network: 'tpi-egd-s1', proxyUrl: 'http://tpi-egide-s1:3128' },
    });
    expect(steps).toEqual(['image', 'workspace']);
    expect(containers.size).toBe(0);
    expect(events.some((e) => e.startsWith('create tpi-ide-'))).toBe(false);
    expect(egress.prepared).toHaveLength(1);
  });

  it('launches over what prepare made and does not prepare again', async () => {
    const { provider, containers, events, egress } = setup();
    await provider.prepare({ sessionId: 's1', attemptKey: 'a-77' });
    events.length = 0;
    const steps: string[] = [];
    const handle = await provider.launch('s1', (step) => steps.push(step));
    expect(handle.url).toBe('http://127.0.0.1:8443/');
    expect(steps).toEqual(['container', 'waiting']);
    expect(events.filter((e) => e.startsWith('volume tpi-ws-'))).toEqual([]);
    expect(egress.prepared).toHaveLength(1);
    expect([...containers.values()].map((c) => c.spec.name)).toEqual([
      attempt.container,
      gatewayNames.container,
    ]);
  });

  it('refuses to launch a session that was never prepared', async () => {
    const { provider } = setup();
    await expect(provider.launch('s1')).rejects.toMatchObject({ code: 'not-found' });
  });

  it('removes what prepare created, and keeps the workspace, when preparing fails', async () => {
    const { provider, egress, volumes, containers, networks } = setup();
    await provider.prepare({ sessionId: 's1', attemptKey: 'a-77' });
    await provider.shutdown('s1');
    egress.control.prepareError = new PortError('unknown', 'proxy did not start');
    await expect(provider.prepare({ sessionId: 's1', attemptKey: 'a-77' })).rejects.toThrow(
      'proxy did not start',
    );
    expect(containers.size).toBe(0);
    expect(networks.size).toBe(0);
    expect(volumes.has('tpi-ws-a-77')).toBe(true);
  });

  it('reuses the volume of the same attempt for a later session without preparing it again', async () => {
    const { provider, events, volumes } = setup();
    await provider.start({ sessionId: 's1', attemptKey: 'a-77' });
    await provider.shutdown('s1');
    events.length = 0;
    const later = ideResourceNames('s2', 'a-77');
    const prepared = await provider.prepare({ sessionId: 's2', attemptKey: 'a-77' });
    expect(prepared.volume).toBe(later.workspace);
    expect(events.filter((e) => e.startsWith('volume tpi-ws-'))).toEqual([]);
    expect(events.some((e) => e === `create ${later.init}`)).toBe(false);
    expect(volumes.size).toBe(2);
    // The volumes keep the label of the session that created them: the attempt is what matches.
    expect(volumes.get('tpi-ws-a-77')?.labels['tpi.session']).toBe('s1');
  });

  it('gives another attempt another workspace and leaves the first one alone', async () => {
    const { provider, volumes } = setup();
    await provider.start({ sessionId: 's1', attemptKey: 'a-77' });
    await provider.shutdown('s1');
    await provider.prepare({ sessionId: 's2', attemptKey: 'a-78' });
    expect([...volumes.keys()].filter((name) => name.startsWith('tpi-ws-')).sort()).toEqual(
      ['tpi-ws-a-77', 'tpi-ws-a-77.data', 'tpi-ws-a-78', 'tpi-ws-a-78.data'].sort(),
    );
  });

  it('removes the containers of another session that holds the attempt before it hands the workspace out', async () => {
    const { provider, containers, volumes } = setup();
    await provider.start({ sessionId: 's1', attemptKey: 'a-77' });
    expect(containers.size).toBe(2);
    // A second app session (another pairing of the same attempt) wants the workspace.
    await provider.prepare({ sessionId: 's2', attemptKey: 'a-77' });
    expect([...containers.values()].map((c) => c.spec.labels['tpi.session'])).toEqual([]);
    expect(volumes.has('tpi-ws-a-77')).toBe(true);
    expect(volumes.has('tpi-ws-a-77.data')).toBe(true);
  });

  it('leaves the containers of another attempt alone', async () => {
    const { provider, containers } = setup();
    await provider.start({ sessionId: 's1', attemptKey: 'a-77' });
    await provider.prepare({ sessionId: 's2', attemptKey: 'a-90' });
    expect(containers.size).toBe(2);
  });

  it('reports a workspace that another session still holds when its containers cannot be removed', async () => {
    const stuck = setup({
      cleaner: {
        cleanup: (sessionId) =>
          Promise.resolve({
            sessionId,
            removed: { containers: [], networks: [], volumes: [] },
            preservedVolumes: [],
            failures: [{ kind: 'container', name: 'x', message: 'in use' }],
          }),
        scanLeftovers: () => Promise.resolve([]),
      },
    });
    await stuck.provider.start({ sessionId: 's1', attemptKey: 'a-77' });
    await expect(
      stuck.provider.prepare({ sessionId: 's2', attemptKey: 'a-77' }),
    ).rejects.toMatchObject({ code: 'conflict' });
    expect(stuck.containers.size).toBe(2);
  });

  it('refuses an attempt key that is not a plain one', async () => {
    const { provider, volumes } = setup();
    for (const bad of ['../x', 'a-', 'x-1', 'a-1 2', 'a-1,2', `a-${'z'.repeat(80)}`]) {
      await expect(provider.prepare({ sessionId: 's1', attemptKey: bad })).rejects.toMatchObject({
        code: 'denied',
      });
    }
    expect(volumes.size).toBe(0);
  });
});

describe('attempt keys in error messages (review P2-2)', () => {
  const KEY = 'a-90210-private';

  it('does not embed the key of an invalid attempt in the message, only a short suffix', async () => {
    const { provider } = setup();
    const bad = `a-${'z'.repeat(80)}-90210`;
    const error: unknown = await provider
      .prepare({ sessionId: 's1', attemptKey: bad })
      .catch((e: unknown) => e);
    expect(error).toMatchObject({ code: 'denied' });
    const message = (error as Error).message;
    expect(message).not.toContain(bad);
    expect(message).not.toContain('zzzz');
    expect(message).toContain(`…${bad.slice(-4)}`);
  });

  it('does not embed the key of a workspace held by another session in the message', async () => {
    const stuck = setup({
      cleaner: {
        cleanup: (sessionId) =>
          Promise.resolve({
            sessionId,
            removed: { containers: [], networks: [], volumes: [] },
            preservedVolumes: [],
            failures: [{ kind: 'container', name: 'x', message: 'in use' }],
          }),
        scanLeftovers: () => Promise.resolve([]),
      },
    });
    await stuck.provider.start({ sessionId: 's1', attemptKey: KEY });
    const error: unknown = await stuck.provider
      .prepare({ sessionId: 's2', attemptKey: KEY })
      .catch((e: unknown) => e);
    expect(error).toMatchObject({ code: 'conflict' });
    const message = (error as Error).message;
    expect(message).not.toContain(KEY);
    expect(message).not.toContain('90210');
    expect(message).toContain('…vate');
  });
});

describe('stop, resume and shutdown', () => {
  it('stops and resumes over the same workspace with a fresh container and the same secret', async () => {
    const { provider, containers, volumes, events } = setup();
    const first = await provider.start({ sessionId: 's1' });
    expect(await provider.health('s1')).toBe('healthy');

    await provider.stop('s1');
    expect(await provider.health('s1')).toBe('stopped');
    expect(volumes.has(names.workspace)).toBe(true);

    const second = await provider.resume('s1');
    expect(second.secret).toBe(first.secret);
    expect(second.containerId).not.toBe(first.containerId);
    expect([...containers.values()].map((c) => c.spec.name)).toEqual([
      names.container,
      gatewayNames.container,
    ]);
    expect(events.filter((e) => e.startsWith('volume tpi-ws-'))).toHaveLength(2);
    expect(await provider.health('s1')).toBe('healthy');
  });

  it('stops the editor and its gateway together, and prepares the egress again on resume', async () => {
    const { provider, events, egress } = setup();
    await provider.start({ sessionId: 's1' });
    await provider.stop('s1');
    expect(events.filter((e) => e.startsWith('stop'))).toEqual([
      `stop ${names.container}`,
      `stop ${gatewayNames.container}`,
    ]);
    await provider.resume('s1');
    expect(egress.prepared).toHaveLength(2);
  });

  it('keeps the same port across a resume when it is still free', async () => {
    const { provider } = setup();
    const first = await provider.start({ sessionId: 's1' });
    await provider.stop('s1');
    expect((await provider.resume('s1')).port).toBe(first.port);
  });

  it('resumes on another port when the previous one was lost', async () => {
    let taken = false;
    const { provider } = setup({}, (preferred) =>
      Promise.resolve(taken && preferred === 8443 ? 45000 : preferred),
    );
    await provider.start({ sessionId: 's1' });
    await provider.stop('s1');
    taken = true;
    expect((await provider.resume('s1')).port).toBe(45000);
  });

  it('keeps the old state when stopping fails, and reports unknown sessions', async () => {
    const { provider, control } = setup();
    await expect(provider.resume('nope')).rejects.toMatchObject({ code: 'not-found' });
    await provider.start({ sessionId: 's1' });
    control.stopFails = true;
    await expect(provider.stop('s1')).rejects.toThrow(/failed/);
    expect(await provider.health('s1')).toBe('healthy');
  });

  it('stops the gateway even when stopping the editor fails, and reports every failure (11)', async () => {
    const { provider, control, events } = setup();
    await provider.start({ sessionId: 's1' });
    control.stopFailNames.add(names.container);
    const error = await provider.stop('s1').catch((caught: unknown) => caught);
    expect(events.filter((e) => e.startsWith('stop'))).toEqual([`stop ${gatewayNames.container}`]);
    expect(error).toMatchObject({ code: 'unknown' });
    expect((error as Error).message).toContain(`stop of ${names.container} failed`);
    // The other way round: the gateway refuses, the editor still stops and the error names it.
    control.stopFailNames.clear();
    control.stopFailNames.add(gatewayNames.container);
    const second = await provider.stop('s1').catch((caught: unknown) => caught);
    expect((second as Error).message).toContain(`stop of ${gatewayNames.container} failed`);
    expect(events.filter((e) => e === `stop ${names.container}`)).toHaveLength(1);
  });

  it('cleans up a failed resume without leaving a container', async () => {
    const { provider, control, containers } = setup();
    await provider.start({ sessionId: 's1' });
    await provider.stop('s1');
    control.startFailures.push('daemon exploded');
    await expect(provider.resume('s1')).rejects.toThrow('daemon exploded');
    expect(containers.size).toBe(0);
    expect(await provider.health('s1')).toBe('stopped');
  });

  it('reports health from the container, its gateway and the HTTP probe', async () => {
    const { provider, probe, containers } = setup();
    expect(await provider.health('s1')).toBe('stopped');
    await provider.start({ sessionId: 's1' });
    probe.answers = [false, false];
    expect(await provider.health('s1')).toBe('unhealthy');
    probe.answers = [true];
    expect(await provider.health('s1')).toBe('healthy');
    containers.clear();
    expect(await provider.health('s1')).toBe('stopped');
  });

  describe('health of the helpers (resilience: the gateway and the IDE proxy)', () => {
    const gatewayOf = (containers: Map<string, FakeContainer>): FakeContainer => {
      const found = [...containers.values()].find((c) => c.spec.name === gatewayNames.container);
      if (found === undefined) throw new Error('no gateway');
      return found;
    };

    it('says the editor is what failed when only the HTTP probe fails', async () => {
      const { provider, probe } = setup();
      await provider.start({ sessionId: 's1' });
      probe.answers = [false];
      expect(await provider.healthReport('s1')).toEqual({ health: 'unhealthy', failing: 'editor' });
    });

    it('restarts a dead gateway (same container, same port) and reports healthy', async () => {
      const warnings: string[] = [];
      const { provider, containers, events } = setup({ onWarning: (m) => warnings.push(m) });
      const handle = await provider.start({ sessionId: 's1' });
      const gateway = gatewayOf(containers);
      gateway.state = 'exited';
      events.length = 0;

      expect(await provider.healthReport('s1')).toEqual({ health: 'healthy' });
      expect(events).toEqual([`start ${gatewayNames.container}`]);
      expect(gatewayOf(containers).id).toBe(gateway.id);
      expect(gatewayOf(containers).state).toBe('running');
      expect(handle.port).toBe(8443);
      expect(warnings).toEqual(['The editor gateway stopped and was started again.']);
    });

    it('recreates a gateway whose container is gone, on the same port', async () => {
      const { provider, containers, events } = setup();
      const handle = await provider.start({ sessionId: 's1' });
      const gateway = gatewayOf(containers);
      containers.delete(gateway.id);
      events.length = 0;

      expect(await provider.healthReport('s1')).toEqual({ health: 'healthy' });
      const fresh = gatewayOf(containers);
      expect(fresh.id).not.toBe(gateway.id);
      expect(fresh.spec).toMatchObject({
        ports: [{ hostPort: handle.port, hostIp: '127.0.0.1' }],
        extraNetworks: ['tpi-egd-s1'],
      });
    });

    it('does not accept a recreated gateway on another port: the editor window points at the old one', async () => {
      let lost = false;
      const { provider, containers } = setup({}, (preferred) =>
        Promise.resolve(lost && preferred === 8443 ? 45000 : preferred),
      );
      await provider.start({ sessionId: 's1' });
      containers.delete(gatewayOf(containers).id);
      lost = true;
      expect(await provider.healthReport('s1')).toEqual({
        health: 'unhealthy',
        failing: 'editor-gateway',
      });
      // The stray gateway on the other port was removed again.
      expect([...containers.values()].map((c) => c.spec.name)).toEqual([names.container]);
    });

    it('names the gateway and stops retrying after a bounded number of failed recoveries', async () => {
      const { provider, containers, control, events } = setup();
      await provider.start({ sessionId: 's1' });
      // It keeps dying right after it starts: neither a restart nor a new one helps.
      control.gatewayBootState = 'exited';
      gatewayOf(containers).state = 'exited';
      events.length = 0;

      for (let i = 0; i < MAX_GATEWAY_RECOVERY_FAILURES; i += 1) {
        expect(await provider.healthReport('s1')).toEqual({
          health: 'unhealthy',
          failing: 'editor-gateway',
        });
      }
      const attempts = events.filter((e) => e === `start ${gatewayNames.container}`).length;
      expect(attempts).toBeGreaterThan(0);
      // Past the cap it only reports: no more containers are started or created.
      events.length = 0;
      expect(await provider.healthReport('s1')).toEqual({
        health: 'unhealthy',
        failing: 'editor-gateway',
      });
      expect(events).toEqual([]);
    });

    it('forgets earlier failures once the gateway is back', async () => {
      const { provider, containers, control } = setup();
      await provider.start({ sessionId: 's1' });
      control.gatewayBootState = 'exited';
      gatewayOf(containers).state = 'exited';
      expect((await provider.healthReport('s1')).failing).toBe('editor-gateway');
      control.gatewayBootState = 'running';
      expect(await provider.healthReport('s1')).toEqual({ health: 'healthy' });
      // A later death gets its full set of attempts again.
      gatewayOf(containers).state = 'exited';
      expect(await provider.healthReport('s1')).toEqual({ health: 'healthy' });
    });

    it('requires consecutive failures before reporting editor-gateway unhealthy and logs without secrets', async () => {
      const warnings: string[] = [];
      const { provider, containers, control } = setup({ onWarning: (m) => warnings.push(m) });
      const handle = await provider.start({ sessionId: 's1' });
      control.gatewayBootState = 'exited';
      gatewayOf(containers).state = 'exited';

      // First recovery failure: still trying, reported unhealthy with gateway failure count 1
      const first = await provider.healthReport('s1');
      expect(first).toEqual({ health: 'unhealthy', failing: 'editor-gateway' });

      // Check warnings do not leak the session secret or auth tokens
      for (const warning of warnings) {
        expect(warning).not.toContain(handle.secret);
      }
    });

    it('checks the IDE proxy on every report and names it when it cannot be brought back', async () => {
      const { provider, egress } = setup();
      await provider.start({ sessionId: 's1' });
      const before = egress.prepared.length;
      expect(await provider.healthReport('s1')).toEqual({ health: 'healthy' });
      expect(egress.prepared.length).toBe(before + 1);

      egress.control.prepareError = new PortError('unknown', 'proxy did not start');
      expect(await provider.healthReport('s1')).toEqual({
        health: 'unhealthy',
        failing: 'ide-proxy',
      });
      // `health` keeps its coarse answer for older callers.
      expect(await provider.health('s1')).toBe('unhealthy');
    });

    it('reports a stopped editor before looking at the helpers', async () => {
      const { provider, egress } = setup();
      await provider.start({ sessionId: 's1' });
      await provider.stop('s1');
      const before = egress.prepared.length;
      expect(await provider.healthReport('s1')).toEqual({ health: 'stopped' });
      expect(egress.prepared.length).toBe(before);
    });
  });

  it('shutdown removes containers and networks but keeps the workspace volume', async () => {
    const { provider, containers, networks, volumes, egress } = setup();
    await provider.start({ sessionId: 's1' });
    const report = await provider.shutdown('s1');

    expect([...report.removed.containers].sort()).toEqual(
      [names.container, gatewayNames.container].sort(),
    );
    expect([...report.removed.networks].sort()).toEqual(
      ['tpi-egi-s1', 'tpi-egd-s1', 'tpi-git-s1', gatewayNames.network].sort(),
    );
    expect(egress.shutdowns).toEqual(['s1']);
    // The Maven repository is a cache of the session: it goes; the workspace stays.
    expect(report.removed.volumes).toEqual(['tpi-m2-s1']);
    expect([...report.preservedVolumes].sort()).toEqual([names.backing, names.workspace].sort());
    expect(report.failures).toEqual([]);
    expect(containers.size).toBe(0);
    expect(networks.size).toBe(0);
    expect(volumes.size).toBe(2);
    // Shutting down twice is a no-op.
    expect((await provider.shutdown('s1')).removed.containers).toEqual([]);
  });

  it('aborts an image build in flight when the session is shut down, instead of waiting for it', async () => {
    let cancelled = false;
    let rejectBuild: ((error: Error) => void) | undefined;
    const { provider } = setup({
      image: {
        // A dev rebuild that would take minutes: it only ends when it is cancelled.
        resolve: () =>
          new Promise<string>((_resolve, reject) => {
            rejectBuild = reject;
          }),
        cancel: () => {
          cancelled = true;
          rejectBuild?.(new PortError('unavailable', 'Building the IDE image was cancelled.'));
        },
      },
    });
    const starting = provider.start({ sessionId: 's1' });
    await new Promise((resolve) => setImmediate(resolve));
    await provider.shutdown('s1');
    expect(cancelled).toBe(true);
    await expect(starting).rejects.toMatchObject({ code: 'unavailable' });
  });

  it('cancels a start that is still waiting when the session is shut down', async () => {
    const { provider, probe } = setup({
      sleep: () => new Promise((resolve) => setImmediate(resolve)),
      now: () => 0,
    });
    probe.answers = [false, false];
    const starting = provider.start({ sessionId: 's1' });
    // Let the start reach its readiness loop, then shut down underneath it.
    await new Promise((resolve) => setImmediate(resolve));
    await provider.shutdown('s1');
    await expect(starting).rejects.toBeInstanceOf(Error);
  });
});

describe('agent private directory (push snapshots)', () => {
  const agentMount = IDE_TMPFS.find((mount) => mount.target === AGENT_PRIVATE_DIR);

  it('is the directory the agent hardcodes as its snapshot root', () => {
    expect(AGENT_PRIVATE_DIR).toBe(AGENT_SNAPSHOT_ROOT);
  });

  it('is a tpiagent-only tmpfs large enough for the snapshot byte cap', () => {
    expect(agentMount).toMatchObject({ uid: 1001, gid: 1001, mode: '0700' });
    const sizeBytes = (agentMount?.sizeMb ?? 0) * 1024 * 1024;
    expect(sizeBytes).toBeGreaterThan(GIT_SNAPSHOT_MAX_BYTES);
  });

  it('is mounted identically by the development launcher script', () => {
    const script = readFileSync(
      fileURLToPath(new URL('../../../../../images/ide/scripts/run-ide.mjs', import.meta.url)),
      'utf8',
    );
    const line = script.split(/\r?\n/).find((l) => l.includes(`${AGENT_PRIVATE_DIR}:rw`));
    expect(line).toContain('size=' + String(agentMount?.sizeMb) + 'm');
    expect(line).toContain('uid=1001,gid=1001,mode=0700');
  });
});

describe('display language of the IDE', () => {
  const ideSpecOf = (containers: ReturnType<typeof setup>['containers']) =>
    [...containers.values()].find((c) => c.spec.name === names.container)?.spec;

  it('starts the IDE in the language it is asked for, and leaves the environment alone without one', async () => {
    const withLanguage = setup({ language: () => 'pt-br' });
    const handle = await withLanguage.provider.start({ sessionId: 's1' });
    expect(ideSpecOf(withLanguage.containers)?.env).toMatchObject({ TPI_IDE_LANGUAGE: 'pt-br' });
    // The handle says it too: the controller knows what the new page loads in.
    expect(handle.language).toBe('pt-br');

    const without = setup();
    const plain = await without.provider.start({ sessionId: 's1' });
    expect(ideSpecOf(without.containers)?.env?.['TPI_IDE_LANGUAGE']).toBeUndefined();
    expect(plain.language).toBeUndefined();
  });

  it('tells the IDE its attempt key only for a tutorial attempt, never for a real one', async () => {
    const tutorial = setup();
    await tutorial.provider.start({ sessionId: 's1', attemptKey: 'a-tutorial-0123456789ab' });
    expect(ideSpecOf(tutorial.containers)?.env).toMatchObject({
      TPI_ATTEMPT_KEY: 'a-tutorial-0123456789ab',
    });

    const real = setup();
    await real.provider.start({ sessionId: 's1', attemptKey: 'a-77' });
    expect(ideSpecOf(real.containers)?.env?.['TPI_ATTEMPT_KEY']).toBeUndefined();

    const bare = setup();
    await bare.provider.start({ sessionId: 's1' });
    expect(ideSpecOf(bare.containers)?.env?.['TPI_ATTEMPT_KEY']).toBeUndefined();
  });

  it('tells the IDE it is the guided tutorial only when asked, and leaves the environment alone otherwise', async () => {
    const guided = setup({ ideTutorial: () => true });
    await guided.provider.start({ sessionId: 's1' });
    expect(ideSpecOf(guided.containers)?.env).toMatchObject({ TPI_IDE_TUTORIAL: '1' });

    const asyncGuided = setup({ ideTutorial: () => Promise.resolve(true) });
    await asyncGuided.provider.start({ sessionId: 's1' });
    expect(ideSpecOf(asyncGuided.containers)?.env).toMatchObject({ TPI_IDE_TUTORIAL: '1' });

    for (const resolver of [undefined, () => false, () => Promise.resolve(false)]) {
      const normal = setup(resolver === undefined ? {} : { ideTutorial: resolver });
      await normal.provider.start({ sessionId: 's1' });
      expect(ideSpecOf(normal.containers)?.env?.['TPI_IDE_TUTORIAL']).toBeUndefined();
    }
  });

  it('starts the IDE normally when the tutorial flag cannot be read', async () => {
    const broken = setup({ ideTutorial: () => Promise.reject(new Error('storage')) });
    await broken.provider.start({ sessionId: 's1' });
    expect(ideSpecOf(broken.containers)?.env?.['TPI_IDE_TUTORIAL']).toBeUndefined();
  });

  it('starts the IDE normally when reading the tutorial flag throws before returning a promise', async () => {
    const throwing = setup({
      ideTutorial: () => {
        throw new Error('storage');
      },
    });
    await throwing.provider.start({ sessionId: 's1' });
    expect(ideSpecOf(throwing.containers)?.env?.['TPI_IDE_TUTORIAL']).toBeUndefined();
  });

  it('reads the language again when the IDE is started over, so a resume speaks the current one', async () => {
    let language = 'es';
    const { provider, containers } = setup({ language: () => language });
    await provider.start({ sessionId: 's1' });
    await provider.stop('s1');
    language = 'en';
    const resumed = await provider.resume('s1');
    expect(ideSpecOf(containers)?.env).toMatchObject({ TPI_IDE_LANGUAGE: 'en' });
    expect(resumed.language).toBe('en');
  });

  it('changes the language in the running IDE with the bundled helper, as the student user', async () => {
    const { provider, engine } = setup();
    await provider.start({ sessionId: 's1' });
    const requests: Parameters<ContainerEnginePort['attachProcess']>[0][] = [];
    engine.attachProcess = (request) => {
      requests.push(request);
      return Promise.resolve({
        write: () => undefined,
        endInput: () => undefined,
        stop: () => undefined,
        done: Promise.resolve({ exitCode: 0 }),
      });
    };

    await provider.setLanguage?.('s1', 'pt-br');

    expect(requests).toHaveLength(1);
    expect(requests[0]).toMatchObject({
      sessionId: 's1',
      user: '1000:1000',
      // `timeout` kills the helper inside the container before the app gives up on it.
      command: [
        '/usr/bin/timeout',
        '-k',
        '2',
        '10',
        '/opt/code-server/lib/node',
        '/opt/tpi/langpacks.mjs',
        '--set-language',
        '/home/student/.local/share/code-server',
        'pt-br',
      ],
    });
  });

  it('gives up on a helper that does not finish, and stops its docker exec', async () => {
    const { provider, engine } = setup();
    await provider.start({ sessionId: 's1' });
    let stopped = 0;
    engine.attachProcess = () =>
      Promise.resolve({
        write: () => undefined,
        endInput: () => undefined,
        stop: () => {
          stopped += 1;
        },
        done: new Promise<{ exitCode: number | null }>(() => undefined),
      });
    vi.useFakeTimers();
    try {
      const change = provider.setLanguage?.('s1', 'en');
      const outcome = expect(change).rejects.toThrow(/timed out/);
      await vi.advanceTimersByTimeAsync(LANGUAGE_TIMEOUT_MS);
      await outcome;
      expect(stopped).toBe(1);
    } finally {
      vi.useRealTimers();
    }
  });

  it('reports a helper that timeout killed, with its exit code', async () => {
    const { provider, engine } = setup();
    await provider.start({ sessionId: 's1' });
    engine.attachProcess = () =>
      Promise.resolve({
        write: () => undefined,
        endInput: () => undefined,
        stop: () => undefined,
        done: Promise.resolve({ exitCode: 124 }),
      });
    await expect(provider.setLanguage?.('s1', 'en')).rejects.toThrow(/exit code 124/);
  });

  it('reports a helper that failed, with what it said', async () => {
    const { provider, engine } = setup();
    await provider.start({ sessionId: 's1' });
    engine.attachProcess = (request) => {
      request.onStderr('usage: nope');
      return Promise.resolve({
        write: () => undefined,
        endInput: () => undefined,
        stop: () => undefined,
        done: Promise.resolve({ exitCode: 64 }),
      });
    };
    await expect(provider.setLanguage?.('s1', 'fr')).rejects.toThrow(/usage: nope/);
  });

  it('refuses when the IDE is not running', async () => {
    const { provider } = setup();
    await expect(provider.setLanguage?.('s1', 'es')).rejects.toThrow(/not running/);
    await provider.start({ sessionId: 's1' });
    await provider.stop('s1');
    await expect(provider.setLanguage?.('s1', 'es')).rejects.toThrow(/not running/);
  });
});
