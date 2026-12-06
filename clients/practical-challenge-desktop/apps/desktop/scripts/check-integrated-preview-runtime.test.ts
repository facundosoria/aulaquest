import { createServer } from 'node:net';
import { createRequire } from 'node:module';
import {
  assessGatewayInstances,
  assessIndependentDispose,
  assessNoLabelledResources,
  MULTI_BACKEND_IDS,
  parseGatewayRows,
  type GatewayDocker,
} from './fixtures/integrated-preview/multi-backend';
import { runTwoBackendGateways } from './fixtures/integrated-preview/multi-backend-gateways';
import { describe, expect, it } from 'vitest';
import { acceptanceReport, withinDeadline } from './fixtures/integrated-preview/harness';

describe('acceptance evidence contract', () => {
  it('never defaults unexecuted scenarios to passed', () => {
    const report = acceptanceReport('probe-session');
    expect(Object.keys(report.acceptance)).toHaveLength(20);
    expect(Object.values(report.acceptance).every((item) => item.status === 'not_run')).toBe(true);
    expect(report.acceptance.A01?.evidence).not.toHaveLength(0);
  });
  it('bounds a never-settling operation', async () => {
    await expect(withinDeadline(new Promise(() => undefined), 10)).rejects.toThrow('deadline');
  });
  it('serves root and real WebSocket updates without healthz on an alternate port', async () => {
    const modulePath = './fixtures/integrated-preview/server.mjs';
    const { startFixture } = (await import(modulePath)) as {
      startFixture: (options: {
        port: number;
        host: string;
        child: boolean;
      }) => Promise<{ port: number; close(): Promise<void> }>;
    };
    const occupied = createServer();
    await new Promise<void>((done) => occupied.listen(0, '127.0.0.1', done));
    const address = occupied.address();
    if (!address || typeof address === 'string') throw new Error('Missing occupied port');
    let fixture: { port: number; close(): Promise<void> } | undefined;
    let socket: WebSocket | undefined;
    try {
      fixture = await startFixture({ port: address.port, host: '127.0.0.1', child: false });
      expect(fixture.port).not.toBe(address.port);
      const url = `http://127.0.0.1:${String(fixture.port)}`;
      expect((await fetch(`${url}/healthz`)).status).toBe(404);
      expect(await (await fetch(url)).text()).toContain('Preview fixture');
      socket = new WebSocket(url.replace('http:', 'ws:'));
      await withinDeadline(
        new Promise<void>((done) =>
          socket?.addEventListener('open', () => {
            done();
          }),
        ),
        1000,
      );
      const message = new Promise<string>((done) =>
        socket?.addEventListener(
          'message',
          (event) => {
            done(String(event.data));
          },
          { once: true },
        ),
      );
      await fetch(`${url}/update`, { method: 'POST' });
      expect(JSON.parse(await withinDeadline(message, 1000))).toEqual({
        type: 'update',
        version: 1,
      });
    } finally {
      socket?.close();
      await fixture?.close();
      await new Promise<void>((done) =>
        occupied.close(() => {
          done();
        }),
      );
    }
  });
});

const SESSION = 'tpi-probe-1234';
const row = (alias: string, ports: string, name = `tpi-pvgw-${SESSION}-${alias}`) =>
  `${name}|preview-gateway|${alias}|${ports}`;

describe('multi-backend acceptance reports', () => {
  it('adds the multi-backend ids without changing the default twenty', () => {
    const report = acceptanceReport('s', MULTI_BACKEND_IDS);
    expect(Object.keys(report.acceptance)).toHaveLength(20 + MULTI_BACKEND_IDS.length);
    expect(Object.keys(acceptanceReport('s').acceptance)).toHaveLength(20);
    expect(report.acceptance['M05']?.status).toBe('not_run');
  });
});

describe('two-backend gateway assessment', () => {
  it('parses docker rows with their labels and published ports', () => {
    expect(parseGatewayRows(`${row('api', '127.0.0.1:49153->8080/tcp')}\n\n`)).toEqual([
      {
        name: `tpi-pvgw-${SESSION}-api`,
        role: 'preview-gateway',
        instance: 'api',
        ports: [49153],
        loopbackOnly: true,
      },
    ]);
    const open = parseGatewayRows(row('api', '0.0.0.0:49153->8080/tcp'))[0];
    expect(open?.loopbackOnly).toBe(false);
  });
  it('passes with one labelled container per alias on two distinct loopback ports', () => {
    const rows = parseGatewayRows(
      [
        row('api', '127.0.0.1:49153->8080/tcp'),
        row('java-backend', '127.0.0.1:49154->8080/tcp'),
      ].join('\n'),
    );
    expect(assessGatewayInstances(rows, ['api', 'java-backend']).status).toBe('passed');
  });
  it.each([
    ['a missing instance', [row('api', '127.0.0.1:49153->8080/tcp')]],
    [
      'a shared port',
      [row('api', '127.0.0.1:49153->8080/tcp'), row('java-backend', '127.0.0.1:49153->8080/tcp')],
    ],
    [
      'a published non-loopback port',
      [row('api', '127.0.0.1:49153->8080/tcp'), row('java-backend', '0.0.0.0:49154->8080/tcp')],
    ],
    [
      'a repeated instance label',
      [row('api', '127.0.0.1:49153->8080/tcp'), row('api', '127.0.0.1:49154->8080/tcp', 'other')],
    ],
    [
      'a wrong role label',
      [
        row('api', '127.0.0.1:49153->8080/tcp'),
        'x|editor-gateway|java-backend|127.0.0.1:49154->8080/tcp',
      ],
    ],
  ])('fails on %s', (_name, lines) => {
    const verdict = assessGatewayInstances(parseGatewayRows(lines.join('\n')), [
      'api',
      'java-backend',
    ]);
    expect(verdict.status).toBe('failed');
    expect(verdict.evidence).not.toBe('');
  });
  it('checks that disposing one instance leaves the other serving', () => {
    const base = { disposed: 'java-backend', remainingServes: true, networksLeft: ['api'] };
    expect(assessIndependentDispose({ ...base, remaining: ['api'] }).status).toBe('passed');
    expect(assessIndependentDispose({ ...base, remaining: [] }).status).toBe('failed');
    expect(assessIndependentDispose({ ...base, remaining: ['api', 'java-backend'] }).status).toBe(
      'failed',
    );
    expect(
      assessIndependentDispose({ ...base, remaining: ['api'], remainingServes: false }).status,
    ).toBe('failed');
    expect(assessIndependentDispose({ ...base, remaining: ['api'], networksLeft: [] }).status).toBe(
      'failed',
    );
  });
  it('requires zero labelled resources after the session cleanup', () => {
    expect(assessNoLabelledResources({ containers: [], networks: [], volumes: [] }).status).toBe(
      'passed',
    );
    const left = assessNoLabelledResources({ containers: ['a'], networks: ['n'], volumes: [] });
    expect(left.status).toBe('failed');
    expect(left.evidence).toContain('a');
    expect(
      assessNoLabelledResources({
        containers: [],
        networks: [],
        volumes: [`${SESSION}-workspace`],
      }).status,
    ).toBe('passed');
  });
});

describe('two-backend gateway driver', () => {
  const common = {
    sessionId: SESSION,
    aliases: ['api', 'java-backend'],
    serverSource: 'x',
    upstreamImage: 'node:22-alpine',
  };
  it('blocks the gateway legs and creates nothing else when the upstreams cannot start', async () => {
    const started: unknown[] = [];
    const docker: GatewayDocker = (...args) => (args[0] === 'run' ? undefined : '');
    const legs = await runTwoBackendGateways({
      ...common,
      docker,
      gateway: {
        start: (request) => {
          started.push(request);
          return Promise.reject(new Error('never'));
        },
      },
      get: () => Promise.resolve(''),
      cleanup: () => Promise.resolve(),
    });
    expect(started).toEqual([]);
    expect(legs.map((item) => item.id)).toEqual(['M05', 'M06', 'M07']);
    expect(
      legs.filter((item) => item.id !== 'M07').every((item) => item.status === 'blocked'),
    ).toBe(true);
  });
  it('starts one instanced gateway per alias, disposes one and cleans the session', async () => {
    const requests: { instance?: string; internalNetwork: string }[] = [];
    const disposed: string[] = [];
    const rows = [
      row('api', '127.0.0.1:49153->8080/tcp'),
      row('java-backend', '127.0.0.1:49154->8080/tcp'),
    ];
    const networks = ['api', 'java-backend'];
    const legs = await runTwoBackendGateways({
      ...common,
      docker: (...args) => {
        if (args[0] === 'ps') return rows.join('\n');
        if (args[0] === 'network' && args[1] === 'ls') return networks.join('\n');
        return '';
      },
      gateway: {
        start: (request) => {
          requests.push(request);
          const alias = request.instance ?? '';
          return Promise.resolve({
            containerId: alias,
            port: alias === 'api' ? 49153 : 49154,
            dispose: () => {
              disposed.push(alias);
              rows.splice(
                rows.findIndex((item) => item.includes(`|${alias}|`)),
                1,
              );
              networks.splice(networks.indexOf(alias), 1);
              return Promise.resolve();
            },
          });
        },
      },
      get: (url) => Promise.resolve(url.includes('49153') ? 'api' : 'java-backend'),
      cleanup: () => {
        rows.length = 0;
        networks.length = 0;
        return Promise.resolve();
      },
    });
    expect(requests.map((item) => item.instance)).toEqual(['api', 'java-backend']);
    expect(new Set(requests.map((item) => item.internalNetwork)).size).toBe(1);
    expect(disposed).toEqual(['java-backend']);
    expect(legs.map((item) => `${item.id}:${item.status}`)).toEqual([
      'M05:passed',
      'M06:passed',
      'M07:passed',
    ]);
  });
});

describe('backend fixture', () => {
  it('serves its component name on the root and the swagger route', async () => {
    const load = createRequire(import.meta.url);
    const { startBackend } = load('./fixtures/integrated-preview/backend-server.cjs') as {
      startBackend: (options: {
        port: number;
        host: string;
        component: string;
      }) => Promise<{ port: number; close(): Promise<void> }>;
    };
    const backend = await startBackend({ port: 0, host: '127.0.0.1', component: 'java-backend' });
    try {
      const base = `http://127.0.0.1:${String(backend.port)}`;
      expect(await (await fetch(base)).text()).toContain('java-backend');
      expect(await (await fetch(`${base}/swagger-ui/index.html`)).text()).toContain('java-backend');
    } finally {
      await backend.close();
    }
  });
});
