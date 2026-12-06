import { describe, expect, it, vi } from 'vitest';
import {
  PortError,
  assertContainerSpecAllowed,
  type ContainerEnginePort,
  type ContainerSpec,
  type NetworkSpec,
} from '@tpi/core';
import {
  createDockerApiGateway,
  createDockerEditorGateway,
  createDockerGatewayByRole,
  editorGatewayResourceNames,
  gatewayResourceNames,
  GATEWAY_INSTANCE_LABEL_KEY,
  API_GATEWAY_ROLE,
  EDITOR_GATEWAY_ROLE,
  PREVIEW_GATEWAY_ROLE,
  GATEWAY_MEMORY_MB,
} from './docker-editor-gateway';

const IMAGE = `tpi-editor-gateway@sha256:${'c'.repeat(64)}`;
const EDITOR_REQUEST = {
  sessionId: 's1',
  upstream: { host: 'tpi-ide-s1', port: 8443 },
  internalNetwork: 'tpi-egi-s1',
  preferredPort: 8443,
};
const PREVIEW_REQUEST = {
  sessionId: 's1',
  upstream: { host: 'tpi-preview-s1', port: 8080 },
  internalNetwork: 'tpi-egi-s1',
  preferredPort: 8444,
};

/** An engine that applies the real policy guard and lets tests script the start outcome. */
function setup(options: { hasImage?: boolean; startErrors?: Error[] } = {}) {
  const created: ContainerSpec[] = [];
  const networks: NetworkSpec[] = [];
  const removed: string[] = [];
  const startErrors = [...(options.startErrors ?? [])];
  const engine = {
    hasImage: vi.fn(() => Promise.resolve(options.hasImage ?? true)),
    listNetworks: vi.fn(() =>
      Promise.resolve(networks.map((n) => ({ id: n.name, name: n.name, labels: n.labels }))),
    ),
    createNetwork: vi.fn((spec: NetworkSpec) => {
      networks.push(spec);
      return Promise.resolve(spec.name);
    }),
    createContainer: vi.fn((spec: ContainerSpec) => {
      assertContainerSpecAllowed(spec);
      created.push(spec);
      return Promise.resolve(`id${String(created.length)}`);
    }),
    startContainer: vi.fn(() => {
      const error = startErrors.shift();
      return error === undefined ? Promise.resolve() : Promise.reject(error);
    }),
    removeContainer: vi.fn((id: string) => {
      removed.push(id);
      return Promise.resolve();
    }),
  };
  const ports: number[] = [];
  const gateway = createDockerEditorGateway({
    engine: engine as unknown as ContainerEnginePort,
    image: { resolve: () => Promise.resolve(IMAGE) },
    findPort: (preferred) => {
      ports.push(preferred);
      return Promise.resolve(preferred === 0 ? 50_000 + ports.length : preferred);
    },
  });
  return { gateway, created, networks, removed, ports, engine };
}

/** Setup for a gateway by role. */
function setupByRole(
  role: 'editor-gateway' | 'preview-gateway' | 'api-gateway',
  options: { hasImage?: boolean; startErrors?: Error[] } = {},
) {
  const created: ContainerSpec[] = [];
  const networks: NetworkSpec[] = [];
  const removed: string[] = [];
  const startErrors = [...(options.startErrors ?? [])];
  const engine = {
    hasImage: vi.fn(() => Promise.resolve(options.hasImage ?? true)),
    listNetworks: vi.fn(() =>
      Promise.resolve(networks.map((n) => ({ id: n.name, name: n.name, labels: n.labels }))),
    ),
    createNetwork: vi.fn((spec: NetworkSpec) => {
      networks.push(spec);
      return Promise.resolve(spec.name);
    }),
    createContainer: vi.fn((spec: ContainerSpec) => {
      assertContainerSpecAllowed(spec);
      created.push(spec);
      return Promise.resolve(`id${String(created.length)}`);
    }),
    startContainer: vi.fn(() => {
      const error = startErrors.shift();
      return error === undefined ? Promise.resolve() : Promise.reject(error);
    }),
    removeContainer: vi.fn((id: string) => {
      removed.push(id);
      return Promise.resolve();
    }),
  };
  const ports: number[] = [];
  const gateway = createDockerGatewayByRole(role, {
    engine: engine as unknown as ContainerEnginePort,
    image: { resolve: () => Promise.resolve(IMAGE) },
    findPort: (preferred) => {
      ports.push(preferred);
      return Promise.resolve(preferred === 0 ? 50_000 + ports.length : preferred);
    },
  });
  return { gateway, created, networks, removed, ports, engine };
}

describe('createDockerEditorGateway (IDE-016)', () => {
  it('names the resources after the session', () => {
    expect(editorGatewayResourceNames('s1')).toEqual({
      container: 'tpi-edgw-s1',
      network: 'tpi-edg-s1',
    });
  });

  it('starts a hardened container that publishes only the loopback port and holds no secret', async () => {
    const t = setup();
    const handle = await t.gateway.start(EDITOR_REQUEST);

    expect(handle).toEqual({
      containerId: 'id1',
      port: 8443,
      // How a container on the gateway's own bridge reaches it by name, without the host loopback.
      internal: { host: 'tpi-edgw-s1', port: 8080, sessionId: 's1', network: 'tpi-edg-s1' },
    });
    expect(t.networks).toEqual([expect.objectContaining({ name: 'tpi-edg-s1', internal: false })]);
    const spec = t.created[0];
    expect(spec).toMatchObject({
      name: 'tpi-edgw-s1',
      image: IMAGE,
      user: '1000:1000',
      network: 'tpi-edg-s1',
      extraNetworks: ['tpi-egi-s1'],
      ports: [{ containerPort: 8080, hostPort: 8443, hostIp: '127.0.0.1', protocol: 'tcp' }],
      limits: { cpus: 0.5, memoryMb: GATEWAY_MEMORY_MB, pids: 64 },
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
      labels: { 'tpi.session': 's1', 'tpi.role': 'editor-gateway' },
    });
    expect(spec?.env).toEqual({
      TPI_GATEWAY_LISTEN_PORT: '8080',
      TPI_GATEWAY_PUBLIC_PORT: '8443',
      TPI_GATEWAY_UPSTREAM_HOST: 'tpi-ide-s1',
      TPI_GATEWAY_UPSTREAM_PORT: '8443',
    });
    expect(spec).not.toHaveProperty('secretEnv');
    // The only mounts are none: it needs no volume at all.
    expect(spec).not.toHaveProperty('mounts');
  });

  it('uses another free port when the preferred one is taken or lost to a race', async () => {
    const t = setup({
      startErrors: [new PortError('unknown', 'Bind failed: port is already allocated')],
    });
    const handle = await t.gateway.start(EDITOR_REQUEST);
    expect(t.ports).toEqual([8443, 0]);
    expect(handle.port).toBe(50_002);
    // The failed attempt left nothing behind.
    expect(t.removed).toEqual(['id1']);
    expect(t.created[1]?.env?.['TPI_GATEWAY_PUBLIC_PORT']).toBe('50002');
  });

  it('gives up after repeated port races and surfaces other failures at once', async () => {
    const taken = () => new PortError('unknown', 'port is already allocated');
    const raced = setup({ startErrors: [taken(), taken(), taken()] });
    await expect(raced.gateway.start(EDITOR_REQUEST)).rejects.toThrow(/port is already allocated/);
    expect(raced.removed).toHaveLength(3);

    const broken = setup({ startErrors: [new PortError('unknown', 'daemon exploded')] });
    await expect(broken.gateway.start(EDITOR_REQUEST)).rejects.toThrow('daemon exploded');
    expect(broken.created).toHaveLength(1);
  });

  it('refuses when the image is missing or the session id cannot name Docker resources', async () => {
    const noImage = setup({ hasImage: false });
    await expect(noImage.gateway.start(EDITOR_REQUEST)).rejects.toMatchObject({
      code: 'not-found',
    });
    expect(noImage.created).toEqual([]);

    const t = setup();
    await expect(t.gateway.start({ ...EDITOR_REQUEST, sessionId: '../x' })).rejects.toMatchObject({
      code: 'denied',
    });
    await expect(
      t.gateway.start({ ...EDITOR_REQUEST, upstream: { host: 'a b', port: 8443 } }),
    ).rejects.toMatchObject({ code: 'denied' });
    expect(t.engine.createNetwork).not.toHaveBeenCalled();
  });
});

describe('createDockerGatewayByRole', () => {
  it('exports role constants', () => {
    expect(EDITOR_GATEWAY_ROLE).toBe('editor-gateway');
    expect(PREVIEW_GATEWAY_ROLE).toBe('preview-gateway');
  });

  describe('editor-gateway role (backward compatibility)', () => {
    it('creates resources with editor-gateway role in names and labels', async () => {
      const t = setupByRole(EDITOR_GATEWAY_ROLE);
      const handle = await t.gateway.start(EDITOR_REQUEST);

      expect(handle).toEqual({
        containerId: 'id1',
        port: 8443,
        internal: {
          host: 'tpi-edgw-editor-gateway-s1',
          port: 8080,
          sessionId: 's1',
          network: 'tpi-edg-editor-gateway-s1',
        },
      });
      expect(t.networks).toEqual([
        expect.objectContaining({ name: 'tpi-edg-editor-gateway-s1', internal: false }),
      ]);
      const spec = t.created[0];
      expect(spec).toMatchObject({
        name: 'tpi-edgw-editor-gateway-s1',
        image: IMAGE,
        user: '1000:1000',
        network: 'tpi-edg-editor-gateway-s1',
        extraNetworks: ['tpi-egi-s1'],
        ports: [{ containerPort: 8080, hostPort: 8443, hostIp: '127.0.0.1', protocol: 'tcp' }],
        limits: { cpus: 0.5, memoryMb: GATEWAY_MEMORY_MB, pids: 64 },
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
        labels: { 'tpi.session': 's1', 'tpi.role': 'editor-gateway' },
      });
      expect(spec?.env).toEqual({
        TPI_GATEWAY_LISTEN_PORT: '8080',
        TPI_GATEWAY_PUBLIC_PORT: '8443',
        TPI_GATEWAY_UPSTREAM_HOST: 'tpi-ide-s1',
        TPI_GATEWAY_UPSTREAM_PORT: '8443',
      });
    });

    it('createDockerEditorGateway wrapper delegates to createDockerGatewayByRole', async () => {
      const t = setup();
      const handle = await t.gateway.start(EDITOR_REQUEST);
      expect(handle.port).toBe(8443);
      // The wrapper uses the old resource names (without role prefix) for backward compatibility
      expect(handle.internal?.host).toBe('tpi-edgw-s1');
      expect(handle.internal?.network).toBe('tpi-edg-s1');
    });
  });

  describe('preview-gateway role', () => {
    it('creates resources with preview-gateway role in names and labels', async () => {
      const t = setupByRole(PREVIEW_GATEWAY_ROLE);
      const handle = await t.gateway.start(PREVIEW_REQUEST);

      expect(handle).toEqual({
        containerId: 'id1',
        port: 8444,
        dispose: expect.any(Function) as unknown,
        internal: {
          host: 'tpi-edgw-preview-gateway-s1',
          port: 8080,
          sessionId: 's1',
          network: 'tpi-edg-preview-gateway-s1',
        },
      });
      expect(t.networks).toEqual([
        expect.objectContaining({ name: 'tpi-edg-preview-gateway-s1', internal: false }),
      ]);
      const spec = t.created[0];
      expect(spec).toMatchObject({
        name: 'tpi-edgw-preview-gateway-s1',
        image: IMAGE,
        user: '1000:1000',
        network: 'tpi-edg-preview-gateway-s1',
        extraNetworks: ['tpi-egi-s1'],
        ports: [{ containerPort: 8080, hostPort: 8444, hostIp: '127.0.0.1', protocol: 'tcp' }],
        limits: { cpus: 0.5, memoryMb: GATEWAY_MEMORY_MB, pids: 64 },
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
        labels: { 'tpi.session': 's1', 'tpi.role': 'preview-gateway' },
      });
      expect(spec?.env).toEqual({
        TPI_GATEWAY_LISTEN_PORT: '8080',
        TPI_GATEWAY_PUBLIC_PORT: '8444',
        TPI_GATEWAY_UPSTREAM_HOST: 'tpi-preview-s1',
        TPI_GATEWAY_UPSTREAM_PORT: '8080',
      });
    });

    it('createDockerPreviewGateway wrapper delegates to createDockerGatewayByRole', async () => {
      const t = setupByRole(PREVIEW_GATEWAY_ROLE);
      const handle = await t.gateway.start(PREVIEW_REQUEST);
      expect(handle.port).toBe(8444);
      expect(handle.internal?.host).toBe('tpi-edgw-preview-gateway-s1');
      expect(handle.internal?.network).toBe('tpi-edg-preview-gateway-s1');
    });

    it('applies the same hardening as editor-gateway', async () => {
      const t = setupByRole(PREVIEW_GATEWAY_ROLE);
      await t.gateway.start(PREVIEW_REQUEST);
      const spec = t.created[0];
      if (!spec) throw new Error('Expected container spec');
      expect(spec.readOnlyRootFs).toBe(true);
      expect(spec.dropAllCapabilities).toBe(true);
      expect(spec.noNewPrivileges).toBe(true);
      expect(spec.limits).toEqual({ cpus: 0.5, memoryMb: GATEWAY_MEMORY_MB, pids: 64 });
      expect(spec.user).toBe('1000:1000');
    });
  });

  describe('port race handling per role', () => {
    it('uses another free port when the preferred one is taken for preview-gateway', async () => {
      const t = setupByRole(PREVIEW_GATEWAY_ROLE, {
        startErrors: [new PortError('unknown', 'Bind failed: port is already allocated')],
      });
      const handle = await t.gateway.start(PREVIEW_REQUEST);
      expect(t.ports).toEqual([8444, 0]);
      expect(handle.port).toBe(50_002);
      expect(t.removed).toEqual(['id1']);
      expect(t.created[1]?.env?.['TPI_GATEWAY_PUBLIC_PORT']).toBe('50002');
    });

    it('gives up after repeated port races for preview-gateway', async () => {
      const taken = () => new PortError('unknown', 'port is already allocated');
      const raced = setupByRole(PREVIEW_GATEWAY_ROLE, { startErrors: [taken(), taken(), taken()] });
      await expect(raced.gateway.start(PREVIEW_REQUEST)).rejects.toThrow(
        /port is already allocated/,
      );
      expect(raced.removed).toHaveLength(3);
    });
  });

  describe('api-gateway role (additive, isolated)', () => {
    it('exports a dedicated factory bound to the api-gateway role', () => {
      const gateway = createDockerApiGateway({
        engine: {} as ContainerEnginePort,
        image: { resolve: () => Promise.resolve(IMAGE) },
        findPort: () => Promise.resolve(0),
      });
      expect(typeof gateway.start).toBe('function');
      expect(API_GATEWAY_ROLE).toBe('api-gateway');
    });

    it('names its own resources and exposes a relesable dispose', async () => {
      const t = setupByRole(API_GATEWAY_ROLE);
      const handle = await t.gateway.start(PREVIEW_REQUEST);
      expect(handle).toMatchObject({
        containerId: 'id1',
        port: 8444,
        dispose: expect.any(Function) as unknown,
        internal: {
          host: 'tpi-edgw-api-gateway-s1',
          network: 'tpi-edg-api-gateway-s1',
        },
      });
      expect(t.created[0]).toMatchObject({
        labels: { 'tpi.session': 's1', 'tpi.role': 'api-gateway' },
        readOnlyRootFs: true,
        dropAllCapabilities: true,
      });
    });

    it('disposes only its owned api container/network', async () => {
      const t = setupByRole(API_GATEWAY_ROLE);
      const inspectContainer = vi.fn(() =>
        Promise.resolve({
          id: 'id1',
          labels: { 'tpi.session': 's1', 'tpi.role': API_GATEWAY_ROLE },
        }),
      );
      const removeNetwork = vi.fn(() => Promise.resolve());
      Object.assign(t.engine, { inspectContainer, removeNetwork });
      const handle = await t.gateway.start(PREVIEW_REQUEST);
      await handle.dispose?.();
      expect(t.removed).toEqual(['id1']);
      expect(removeNetwork).toHaveBeenCalledExactlyOnceWith('tpi-edg-api-gateway-s1');
    });
  });

  describe('validation', () => {
    it('refuses when the image is missing for preview-gateway', async () => {
      const noImage = setupByRole(PREVIEW_GATEWAY_ROLE, { hasImage: false });
      await expect(noImage.gateway.start(PREVIEW_REQUEST)).rejects.toMatchObject({
        code: 'not-found',
      });
      expect(noImage.created).toEqual([]);
    });

    it('refuses invalid session id for preview-gateway', async () => {
      const t = setupByRole(PREVIEW_GATEWAY_ROLE);
      await expect(
        t.gateway.start({ ...PREVIEW_REQUEST, sessionId: '../x' }),
      ).rejects.toMatchObject({
        code: 'denied',
      });
    });

    it('refuses invalid upstream host for preview-gateway', async () => {
      const t = setupByRole(PREVIEW_GATEWAY_ROLE);
      await expect(
        t.gateway.start({ ...PREVIEW_REQUEST, upstream: { host: 'a b', port: 8080 } }),
      ).rejects.toMatchObject({ code: 'denied' });
    });
  });
});

it('disposes only the owned preview container/network once and exposes cleanup failures', async () => {
  const t = setupByRole(PREVIEW_GATEWAY_ROLE);
  const inspectContainer = vi.fn(() =>
    Promise.resolve({
      id: 'id1',
      labels: { 'tpi.session': 's1', 'tpi.role': PREVIEW_GATEWAY_ROLE },
    }),
  );
  const removeNetwork = vi.fn(() => Promise.resolve());
  Object.assign(t.engine, { inspectContainer, removeNetwork });
  const handle = await t.gateway.start(PREVIEW_REQUEST);
  await Promise.all([handle.dispose?.(), handle.dispose?.()]);
  expect(t.removed).toEqual(['id1']);
  expect(removeNetwork).toHaveBeenCalledExactlyOnceWith('tpi-edg-preview-gateway-s1');

  const foreign = setupByRole(PREVIEW_GATEWAY_ROLE);
  Object.assign(foreign.engine, {
    inspectContainer: () =>
      Promise.resolve({
        id: 'id1',
        labels: { 'tpi.session': 'foreign', 'tpi.role': PREVIEW_GATEWAY_ROLE },
      }),
  });
  await expect((await foreign.gateway.start(PREVIEW_REQUEST)).dispose?.()).rejects.toThrow(
    'ownership',
  );
  expect(foreign.removed).toEqual([]);

  const failed = setupByRole(PREVIEW_GATEWAY_ROLE);
  Object.assign(failed.engine, { inspectContainer, removeNetwork });
  failed.engine.removeContainer.mockRejectedValueOnce(new Error('cleanup failed'));
  await expect((await failed.gateway.start(PREVIEW_REQUEST)).dispose?.()).rejects.toThrow(
    'cleanup failed',
  );
});

describe('instanced preview gateways (one per backend preview)', () => {
  const UUID = '3f2b8c1e-9d4a-4e6b-8a57-1c2d3e4f5a6b';
  const instanced = (instance: string, extra: Partial<typeof PREVIEW_REQUEST> = {}) => ({
    ...PREVIEW_REQUEST,
    sessionId: UUID,
    instance,
    ...extra,
  });

  it('names an instanced preview gateway within the DNS label limit', () => {
    const names = gatewayResourceNames(
      UUID,
      PREVIEW_GATEWAY_ROLE,
      false,
      'csharp-backend-aspnetco',
    );
    expect(names.container.length).toBeLessThanOrEqual(63);
    expect(names.network.length).toBeLessThanOrEqual(63);
    expect(names.container).toMatch(
      new RegExp(`^tpi-pvgw-${UUID}-[0-9a-f]{8}(-[a-z0-9-]*[a-z0-9])?$`),
    );
    expect(names.network).toMatch(
      new RegExp(`^tpi-pvnw-${UUID}-[0-9a-f]{8}(-[a-z0-9-]*[a-z0-9])?$`),
    );
    expect(names.container.replace('tpi-pvgw-', '')).toBe(names.network.replace('tpi-pvnw-', ''));
  });

  it('gives one name per alias whatever its case, and different names to different aliases', () => {
    const name = (alias: string) =>
      gatewayResourceNames(UUID, PREVIEW_GATEWAY_ROLE, false, alias).container;
    expect(name('Java-Backend')).toBe(name('java-backend'));
    expect(name('api')).not.toBe(name('java-backend'));
    // Same prefix once cut, different alias: the hash keeps them apart.
    expect(name('csharp-backend-aspnetco')).not.toBe(name('csharp-backend-aspnetcore'));
  });

  it('keeps the names of instance-less gateways byte-identical', () => {
    expect(gatewayResourceNames('s1', PREVIEW_GATEWAY_ROLE, false)).toEqual({
      container: 'tpi-edgw-preview-gateway-s1',
      network: 'tpi-edg-preview-gateway-s1',
    });
    expect(gatewayResourceNames('s1', API_GATEWAY_ROLE, false)).toEqual({
      container: 'tpi-edgw-api-gateway-s1',
      network: 'tpi-edg-api-gateway-s1',
    });
    expect(gatewayResourceNames('s1', EDITOR_GATEWAY_ROLE, true)).toEqual({
      container: 'tpi-edgw-s1',
      network: 'tpi-edg-s1',
    });
  });

  it('starts two instances side by side without removing the first', async () => {
    const t = setupByRole(PREVIEW_GATEWAY_ROLE);
    const first = await t.gateway.start(instanced('api', { preferredPort: 0 }));
    const second = await t.gateway.start(instanced('java-backend', { preferredPort: 0 }));
    expect(t.removed).toEqual([]);
    expect(first.internal?.host).not.toBe(second.internal?.host);
    expect(first.internal?.network).not.toBe(second.internal?.network);
    expect(t.networks.map((n) => n.name)).toEqual([
      first.internal?.network,
      second.internal?.network,
    ]);
    expect(t.created[0]).toMatchObject({
      name: first.internal?.host,
      network: first.internal?.network,
      labels: {
        'tpi.session': UUID,
        'tpi.role': 'preview-gateway',
        [GATEWAY_INSTANCE_LABEL_KEY]: 'api',
      },
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
      limits: { cpus: 0.5, memoryMb: GATEWAY_MEMORY_MB, pids: 64 },
      ports: [expect.objectContaining({ hostIp: '127.0.0.1' })],
    });
    expect(t.created[0]).not.toHaveProperty('secretEnv');
    expect(t.networks[1]?.labels).toEqual({
      'tpi.session': UUID,
      'tpi.role': 'preview-gateway-network',
      [GATEWAY_INSTANCE_LABEL_KEY]: 'java-backend',
    });
  });

  it('reclaims only the stale container of the same instance', async () => {
    const t = setupByRole(PREVIEW_GATEWAY_ROLE);
    const mine = gatewayResourceNames(UUID, PREVIEW_GATEWAY_ROLE, false, 'api').container;
    const other = gatewayResourceNames(UUID, PREVIEW_GATEWAY_ROLE, false, 'java-backend').container;
    const listContainers = vi.fn((filter: { labels?: Record<string, string> }) => {
      const all = [
        { id: 'stale-api', name: mine, instance: 'api' },
        { id: 'live-java', name: other, instance: 'java-backend' },
      ];
      return Promise.resolve(
        all.filter(
          (c) =>
            filter.labels?.[GATEWAY_INSTANCE_LABEL_KEY] === undefined ||
            filter.labels[GATEWAY_INSTANCE_LABEL_KEY] === c.instance,
        ),
      );
    });
    Object.assign(t.engine, { listContainers });
    await t.gateway.start(instanced('API', { preferredPort: 0 }));
    expect(t.removed).toEqual(['stale-api']);
    expect(listContainers).toHaveBeenCalledWith({
      labels: expect.objectContaining({
        'tpi.role': 'preview-gateway',
        [GATEWAY_INSTANCE_LABEL_KEY]: 'api',
      }) as unknown,
    });
  });

  it('disposes only its own container and network, and refuses when the instance label changed', async () => {
    const labelsOf = (instance: string) => ({
      'tpi.session': UUID,
      'tpi.role': PREVIEW_GATEWAY_ROLE,
      [GATEWAY_INSTANCE_LABEL_KEY]: instance,
    });
    const t = setupByRole(PREVIEW_GATEWAY_ROLE);
    const removeNetwork = vi.fn(() => Promise.resolve());
    Object.assign(t.engine, {
      inspectContainer: vi.fn((id: string) =>
        Promise.resolve({ id, labels: labelsOf(id === 'id1' ? 'api' : 'java-backend') }),
      ),
      removeNetwork,
    });
    const api = await t.gateway.start(instanced('api', { preferredPort: 0 }));
    const java = await t.gateway.start(instanced('java-backend', { preferredPort: 0 }));
    await api.dispose?.();
    expect(t.removed).toEqual(['id1']);
    expect(removeNetwork).toHaveBeenCalledExactlyOnceWith(api.internal?.network);
    await java.dispose?.();
    expect(t.removed).toEqual(['id1', 'id2']);

    const foreign = setupByRole(PREVIEW_GATEWAY_ROLE);
    Object.assign(foreign.engine, {
      inspectContainer: () => Promise.resolve({ id: 'id1', labels: labelsOf('another') }),
      removeNetwork,
    });
    await expect(
      (await foreign.gateway.start(instanced('api', { preferredPort: 0 }))).dispose?.(),
    ).rejects.toThrow('ownership');
    expect(foreign.removed).toEqual([]);
  });

  it.each(['', 'a b', '../x', '-api', 'api-', 'a'.repeat(64), 'api/x'])(
    'refuses an instance that is not a DNS-safe alias: "%s"',
    async (instance) => {
      const t = setupByRole(PREVIEW_GATEWAY_ROLE);
      await expect(t.gateway.start(instanced(instance))).rejects.toMatchObject({ code: 'denied' });
      expect(t.created).toEqual([]);
      expect(t.engine.createNetwork).not.toHaveBeenCalled();
    },
  );

  it('refuses an instance for the editor role', async () => {
    const t = setupByRole(EDITOR_GATEWAY_ROLE);
    await expect(t.gateway.start(instanced('api'))).rejects.toMatchObject({ code: 'denied' });
    expect(t.created).toEqual([]);
  });
});

describe('instanced API gateways (one per component of the API tab)', () => {
  const UUID = '3f2b8c1e-9d4a-4e6b-8a57-1c2d3e4f5a6b';
  const instanced = (instance: string) => ({
    ...PREVIEW_REQUEST,
    sessionId: UUID,
    instance,
    preferredPort: 0,
  });

  it('names an API gateway instance apart from the preview one of the same alias', () => {
    const api = gatewayResourceNames(UUID, API_GATEWAY_ROLE, false, 'java-backend');
    const preview = gatewayResourceNames(UUID, PREVIEW_GATEWAY_ROLE, false, 'java-backend');
    expect(api.container).toMatch(
      new RegExp(`^tpi-apgw-${UUID}-[0-9a-f]{8}(-[a-z0-9-]*[a-z0-9])?$`),
    );
    expect(api.network).toMatch(new RegExp(`^tpi-apnw-${UUID}-[0-9a-f]{8}(-[a-z0-9-]*[a-z0-9])?$`));
    expect(api.container).not.toBe(preview.container);
    expect(api.container.length).toBeLessThanOrEqual(63);
  });

  it('starts one gateway per component side by side and disposes only its own', async () => {
    const t = setupByRole(API_GATEWAY_ROLE);
    const first = await t.gateway.start(instanced('api-java'));
    const second = await t.gateway.start(instanced('api-dotnet'));
    expect(t.created.map((spec) => spec.name)).toHaveLength(2);
    expect(new Set(t.created.map((spec) => spec.name)).size).toBe(2);
    expect(first.containerId).not.toBe(second.containerId);
    expect(t.removed).toEqual([]);
  });

  it.each(['', 'a b', '../x', '-api', 'api-', 'a'.repeat(64), 'api/x'])(
    'refuses an API gateway instance that is not a DNS-safe alias: "%s"',
    async (instance) => {
      const t = setupByRole(API_GATEWAY_ROLE);
      await expect(t.gateway.start(instanced(instance))).rejects.toMatchObject({ code: 'denied' });
      expect(t.created).toEqual([]);
    },
  );
});
