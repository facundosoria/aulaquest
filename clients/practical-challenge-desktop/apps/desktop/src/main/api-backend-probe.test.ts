import { describe, expect, it, vi } from 'vitest';
import type { ContainerEnginePort, ContainerInfo } from '@tpi/core';
import { createEngineBackendProbe, type ApiBackendScope } from './api-backend-probe';

const MAVEN = 'maven@sha256:' + 'b'.repeat(64);
const NODE = 'node@sha256:' + 'c'.repeat(64);
const scope: ApiBackendScope = {
  sessionId: 's-1',
  internalNetwork: 'tpi-egt-s-1',
  alias: 'maven',
  image: MAVEN,
  matchByImage: true,
  excludedPorts: [4200],
};

const info = (
  id: string,
  image: string,
  overrides: Partial<ContainerInfo> = {},
): ContainerInfo => ({
  id,
  name: `tpi-run-s-1-${id}`,
  image,
  state: 'running',
  addresses: { 'tpi-egt-s-1': '172.20.0.5' },
  labels: { 'tpi.session': 's-1', 'tpi.role': 'toolchain', 'tpi.run': `r-${id}` },
  ...overrides,
});

const row = (index: number, port: string) =>
  `   ${String(index)}: 00000000:${port} 00000000:0000 0A 00000000:00000000 00:00000000 00000000  1000        0 12345 1 0000000000000000 100 0 0 10 0`;
const TABLE = [
  '  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode',
  row(0, '1F90'), // 8080
  row(1, '1070'), // 4208
  row(2, '0000'), // port 0: ignored
].join('\n');

function fakeEngine(containers: ContainerInfo[], table: string, exitCode: number | null = 0) {
  const attach = vi.fn((request: { onStdout: (text: string) => void }) => {
    request.onStdout(table);
    return Promise.resolve({
      write: vi.fn(),
      endInput: vi.fn(),
      stop: vi.fn(),
      done: Promise.resolve({ exitCode }),
    });
  });
  const engine = {
    listContainers: vi.fn(() => Promise.resolve(containers)),
    inspectContainer: vi.fn((id: string) =>
      Promise.resolve(containers.find((container) => container.id === id) as ContainerInfo),
    ),
    attachProcess: attach,
  } as unknown as ContainerEnginePort;
  return { engine, attach };
}

describe('engine backend probe', () => {
  it('lists the routable listeners of the backend container by its IP on the internal network', async () => {
    const f = fakeEngine([info('abc123def4567', MAVEN)], TABLE);
    const result = await createEngineBackendProbe(f.engine).listeners(scope);
    expect(result).toEqual([
      { id: 'abc123def456:4208', host: '172.20.0.5', port: 4208 },
      { id: 'abc123def456:8080', host: '172.20.0.5', port: 8080 },
    ]);
    // Lee la tabla con un ejecutable fijo, sin shell.
    expect(f.attach).toHaveBeenCalledWith(
      expect.objectContaining({
        sessionId: 's-1',
        command: ['/bin/cat', '/proc/net/tcp', '/proc/net/tcp6'],
      }),
    );
  });

  it('excludes the front dev-server port', async () => {
    const table = [TABLE, row(3, '1068')].join('\n'); // 4200
    const f = fakeEngine([info('abc123def4567', MAVEN)], table);
    const ports = (await createEngineBackendProbe(f.engine).listeners(scope)).map((l) => l.port);
    expect(ports).not.toContain(4200);
  });

  it('ignores containers that are not the backend, not running or without an internal address', async () => {
    const f = fakeEngine(
      [
        info('node00000000', NODE),
        info('stopped00000', MAVEN, { state: 'exited' }),
        info('noaddress0000', MAVEN, { addresses: {} }),
        info('loopback00000', MAVEN, { addresses: { 'tpi-egt-s-1': '127.0.0.1' } }),
        info('ide0000000000', MAVEN, { labels: { 'tpi.session': 's-1', 'tpi.role': 'ide' } }),
      ],
      TABLE,
    );
    expect(await createEngineBackendProbe(f.engine).listeners(scope)).toEqual([]);
    expect(f.attach).not.toHaveBeenCalled();
  });

  it('returns nothing, and does not throw, when the inspection fails', async () => {
    const failed = fakeEngine([info('abc123def4567', MAVEN)], '', 1);
    expect(await createEngineBackendProbe(failed.engine).listeners(scope)).toEqual([]);

    const broken = fakeEngine([], '');
    (broken.engine.listContainers as ReturnType<typeof vi.fn>).mockRejectedValueOnce(
      new Error('x'),
    );
    expect(await createEngineBackendProbe(broken.engine).listeners(scope)).toEqual([]);
  });

  it('keeps the IPv4 listeners when cat fails only because the IPv6 table is missing', async () => {
    // `cat` imprime /proc/net/tcp y sale con error por /proc/net/tcp6, que no existe en ese contenedor.
    const f = fakeEngine([info('abc123def4567', MAVEN)], TABLE, 1);
    const result = await createEngineBackendProbe(f.engine).listeners(scope);
    expect(result.map((listener) => listener.port)).toEqual([4208, 8080]);
  });

  it('still returns nothing when cat failed and printed nothing', async () => {
    const f = fakeEngine([info('abc123def4567', MAVEN)], '', 1);
    expect(await createEngineBackendProbe(f.engine).listeners(scope)).toEqual([]);
  });

  describe('several components of one challenge', () => {
    const tagged = (id: string, alias: string, overrides: Partial<ContainerInfo> = {}) =>
      info(id, MAVEN, {
        labels: {
          'tpi.session': 's-1',
          'tpi.role': 'toolchain',
          'tpi.run': `r-${id}`,
          'tpi.alias': alias,
        },
        ...overrides,
      });
    const many: ApiBackendScope = { ...scope, matchByImage: false };

    it('tells two backends that share an image apart by the alias label', async () => {
      const f = fakeEngine(
        [
          tagged('java0000000000', 'api-java', { addresses: { 'tpi-egt-s-1': '172.20.0.5' } }),
          tagged('java1111111111', 'api-other', { addresses: { 'tpi-egt-s-1': '172.20.0.6' } }),
        ],
        TABLE,
      );
      const probe = createEngineBackendProbe(f.engine);
      const mine = await probe.listeners({ ...many, alias: 'api-java' });
      const theirs = await probe.listeners({ ...many, alias: 'api-other' });
      expect(new Set(mine.map((l) => l.host))).toEqual(new Set(['172.20.0.5']));
      expect(new Set(theirs.map((l) => l.host))).toEqual(new Set(['172.20.0.6']));
    });

    it('matches the alias without regard to case', async () => {
      const f = fakeEngine([tagged('java0000000000', 'API-Java')], TABLE);
      const result = await createEngineBackendProbe(f.engine).listeners({
        ...many,
        alias: 'api-java',
      });
      expect(result.length).toBeGreaterThan(0);
    });

    it('never gives a container of another component to this one, even with the same image', async () => {
      const f = fakeEngine([tagged('java0000000000', 'api-other')], TABLE);
      const result = await createEngineBackendProbe(f.engine).listeners({
        ...scope,
        alias: 'api-java',
      });
      expect(result).toEqual([]);
    });

    it('does not attribute an unlabelled container to any component when several share the image', async () => {
      const f = fakeEngine([info('abc123def4567', MAVEN)], TABLE);
      expect(await createEngineBackendProbe(f.engine).listeners(many)).toEqual([]);
    });
  });
});
