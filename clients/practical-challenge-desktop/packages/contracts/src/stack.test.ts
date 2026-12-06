import { describe, expect, it } from 'vitest';
import { parseStack } from './stack';

const DIGEST = `sha256:${'b'.repeat(64)}`;

function validStack(): Record<string, unknown> {
  return {
    schemaVersion: 1,
    toolchains: [
      {
        alias: 'maven',
        image: `maven@${DIGEST}`,
        workdir: '/workspace',
        kinds: ['BUILD', 'RUN', 'TEST'],
        limits: { cpus: 2, memoryMb: 2048, timeoutSec: 600, pids: 512 },
      },
    ],
    services: [
      {
        alias: 'db',
        image: `postgres@${DIGEST}`,
        env: { POSTGRES_DB: 'app' },
        ports: [5432],
        health: { cmd: 'pg_isready', timeoutSec: 30 },
        limits: { cpus: 1, memoryMb: 512 },
      },
    ],
    ports: [{ name: 'app', containerPort: 8080, hostPort: 8080, protocol: 'tcp' }],
    network: { egress: 'ALLOWLIST', hosts: ['repo.maven.apache.org'] },
  };
}

interface Entry {
  image: string;
  env: Record<string, string>;
  limits: { cpus: number };
}

function entry(stack: Record<string, unknown>, key: string): Entry {
  const item = (stack[key] as Entry[])[0];
  if (item === undefined) {
    throw new Error(`missing ${key}[0]`);
  }
  return item;
}

function issuesOf(input: unknown): { path: string; message: string }[] {
  const result = parseStack(input);
  if (result.ok) {
    throw new Error('expected validation to fail');
  }
  return [...result.error.issues];
}

describe('parseStack (CON-400)', () => {
  it('accepts the canonical example', () => {
    const result = parseStack(validStack());
    expect(result.ok).toBe(true);
  });

  describe('a port that targets a toolchain (HU24-A)', () => {
    const frontendPort = {
      name: 'frontend',
      containerPort: 4200,
      hostPort: 4200,
      protocol: 'tcp',
      toolchain: 'node',
    };

    function withNodeToolchain(port: Record<string, unknown> = frontendPort) {
      const stack = validStack();
      (stack['toolchains'] as Record<string, unknown>[]).push({
        alias: 'node',
        image: `node@${DIGEST}`,
        workdir: '/workspace',
        kinds: ['RUN'],
        limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 },
      });
      stack['ports'] = [...(stack['ports'] as unknown[]), port];
      return stack;
    }

    it('accepts a port that names a declared toolchain and keeps the alias', () => {
      const result = parseStack(withNodeToolchain());
      expect(result.ok).toBe(true);
      expect(result.ok && result.value.ports[1]?.toolchain).toBe('node');
    });

    it('rejects a toolchain alias the stack does not declare, naming the mapping', () => {
      const issues = issuesOf(withNodeToolchain({ ...frontendPort, toolchain: 'deno' }));
      const issue = issues.find((i) => i.path === 'ports.1.toolchain');
      expect(issue?.message).toMatch(/"frontend".*toolchain "deno".*not declared/);
    });

    it('rejects a port that a service also declares: a service or a toolchain, never both', () => {
      const issues = issuesOf(withNodeToolchain({ ...frontendPort, containerPort: 5432 }));
      const issue = issues.find((i) => i.path === 'ports.1.toolchain');
      expect(issue?.message).toMatch(
        /"frontend".*5432.*service "db".*toolchain "node".*never both/,
      );
    });

    it('leaves a port without the field exactly as before', () => {
      const result = parseStack(validStack());
      expect(result.ok && Object.keys(result.value.ports[0] ?? {})).not.toContain('toolchain');
    });
  });

  it('rejects an image referenced by tag only', () => {
    const stack = validStack();
    entry(stack, 'toolchains').image = 'maven:3.9';
    const issues = issuesOf(stack);
    expect(issues).toContainEqual(
      expect.objectContaining({
        path: 'toolchains.0.image',
        message: expect.stringContaining('pinned') as string,
      }),
    );
  });

  it('rejects an unpinned service image', () => {
    const stack = validStack();
    entry(stack, 'services').image = 'postgres@sha256:1234';
    expect(issuesOf(stack).map((i) => i.path)).toContain('services.0.image');
  });

  it('rejects secret-looking env keys', () => {
    const stack = validStack();
    entry(stack, 'services').env = {
      POSTGRES_DB: 'app',
      DB_PASSWORD: 'x',
      API_KEY: 'y',
    };
    const paths = issuesOf(stack).map((i) => i.path);
    expect(paths).toContain('services.0.env.DB_PASSWORD');
    expect(paths).toContain('services.0.env.API_KEY');
    expect(paths).not.toContain('services.0.env.POSTGRES_DB');
  });

  it('rejects any env key containing "auth" on purpose, even non-secret ones', () => {
    // Documented over-blocking: POSTGRES_HOST_AUTH_METHOD is not a secret, but the pattern is
    // intentionally broad (CON-400 forbids secrets in `env`; a false positive is the safe side).
    const stack = validStack();
    entry(stack, 'services').env = { POSTGRES_HOST_AUTH_METHOD: 'scram-sha-256' };
    expect(issuesOf(stack).map((i) => i.path)).toContain(
      'services.0.env.POSTGRES_HOST_AUTH_METHOD',
    );
  });

  it('rejects unknown egress values', () => {
    const stack = validStack();
    stack['network'] = { egress: 'ANY', hosts: [] };
    expect(issuesOf(stack).map((i) => i.path)).toContain('network.egress');
  });

  it('rejects wildcard or scheme-bearing egress hosts', () => {
    const stack = validStack();
    stack['network'] = { egress: 'ALLOWLIST', hosts: ['*', 'https://evil.example'] };
    const paths = issuesOf(stack).map((i) => i.path);
    expect(paths).toContain('network.hosts.0');
    expect(paths).toContain('network.hosts.1');
  });

  it('rejects IP-literal egress hosts', () => {
    const stack = validStack();
    stack['network'] = { egress: 'ALLOWLIST', hosts: ['93.184.216.34'] };
    expect(issuesOf(stack).map((i) => i.path)).toContain('network.hosts.0');
  });

  it('defaults egress to ALLOWLIST when network is omitted', () => {
    const stack = validStack();
    delete stack['network'];
    const result = parseStack(stack);
    expect(result.ok && result.value.network).toEqual({ egress: 'ALLOWLIST', hosts: [] });
  });

  it('defaults egress to ALLOWLIST when only hosts are given', () => {
    const stack = validStack();
    stack['network'] = { hosts: ['registry.npmjs.org'] };
    const result = parseStack(stack);
    expect(result.ok && result.value.network.egress).toBe('ALLOWLIST');
  });

  it('keeps an explicit NONE egress', () => {
    const stack = validStack();
    stack['network'] = { egress: 'NONE' };
    const result = parseStack(stack);
    expect(result.ok && result.value.network.egress).toBe('NONE');
  });

  it('applies defaults for optional collections, env and protocol', () => {
    const result = parseStack({
      schemaVersion: 1,
      services: [{ alias: 'cache', image: `redis@${DIGEST}`, limits: { cpus: 1, memoryMb: 128 } }],
      ports: [{ name: 'app', containerPort: 8080, hostPort: 8080 }],
    });
    expect(result.ok).toBe(true);
    if (result.ok) {
      expect(result.value.toolchains).toEqual([]);
      expect(result.value.services[0]?.env).toEqual({});
      expect(result.value.services[0]?.ports).toEqual([]);
      expect(result.value.ports[0]?.protocol).toBe('tcp');
    }
  });

  it('rejects an unsupported schemaVersion', () => {
    expect(issuesOf({ ...validStack(), schemaVersion: 3 }).map((i) => i.path)).toContain(
      'schemaVersion',
    );
  });

  it('rejects out-of-range ports and non-positive limits', () => {
    const stack = validStack();
    stack['ports'] = [{ name: 'app', containerPort: 70000, hostPort: 0 }];
    entry(stack, 'toolchains').limits.cpus = 0;
    const paths = issuesOf(stack).map((i) => i.path);
    expect(paths).toContain('ports.0.containerPort');
    expect(paths).toContain('ports.0.hostPort');
    expect(paths).toContain('toolchains.0.limits.cpus');
  });

  it('rejects duplicate aliases', () => {
    const stack = validStack();
    const toolchains = stack['toolchains'] as Record<string, unknown>[];
    toolchains.push({ ...toolchains[0] });
    expect(issuesOf(stack).map((i) => i.path)).toContain('toolchains.1.alias');
  });

  it('rejects aliases that differ only by case: DNS aliases are case-insensitive', () => {
    const stack = validStack();
    const services = stack['services'] as Record<string, unknown>[];
    services.push({ ...services[0], alias: 'DB' });
    expect(issuesOf(stack).map((i) => i.path)).toContain('services.1.alias');
  });

  it('returns an error result instead of throwing for non-object input', () => {
    expect(parseStack(null).ok).toBe(false);
    expect(parseStack('nope').ok).toBe(false);
  });
});

function validStackV2(): Record<string, unknown> {
  const limits = { cpus: 1, memoryMb: 1024, timeoutSec: 600, pids: 512 };
  return {
    schemaVersion: 2,
    toolchains: [
      {
        alias: 'api-a',
        image: `maven@${DIGEST}`,
        workdir: '/workspace/components/api-a',
        kinds: ['BUILD', 'RUN', 'TEST'],
        runnerProfile: 'maven',
        component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
        limits,
      },
      {
        alias: 'web',
        image: `node@${DIGEST}`,
        workdir: '/workspace/components/web',
        kinds: ['BUILD', 'RUN', 'TEST'],
        runnerProfile: 'node',
        component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
        limits,
      },
    ],
    services: [],
    ports: [
      { name: 'api-a', containerPort: 8080, hostPort: 18080, protocol: 'tcp', toolchain: 'api-a' },
      {
        name: 'web',
        containerPort: 4200,
        hostPort: 14200,
        protocol: 'tcp',
        toolchain: 'web',
        preview: true,
      },
    ],
    network: { egress: 'ALLOWLIST', hosts: [] },
  };
}

type Mutable = Record<string, unknown>;

type ComponentRow = [
  alias: string,
  fn: 'BACKEND' | 'FRONTEND',
  mode: 'HTTP_SERVICE' | 'BROWSER_DEV_SERVER' | 'CONSOLE',
  containerPort: number | undefined,
  previewPath: string | undefined,
];

/** A v2 stack with one toolchain per row; every HTTP service with a route flags its port. */
function multiBackendStack(rows: readonly ComponentRow[]): Mutable {
  const limits = { cpus: 1, memoryMb: 1024, timeoutSec: 600, pids: 512 };
  return {
    schemaVersion: 2,
    toolchains: rows.map(([alias, fn, mode, , previewPath]) => ({
      alias,
      image: `node@${DIGEST}`,
      workdir: `/workspace/components/${alias}`,
      kinds: ['BUILD', 'RUN', 'TEST'],
      runnerProfile: 'node',
      component: { function: fn, mode },
      ...(previewPath === undefined ? {} : { previewPath }),
      limits,
    })),
    services: [],
    ports: rows.flatMap(([alias, , mode, containerPort, previewPath], index) =>
      containerPort === undefined
        ? []
        : [
            {
              name: alias,
              containerPort,
              hostPort: 18000 + index,
              protocol: 'tcp',
              toolchain: alias,
              ...(mode === 'HTTP_SERVICE' && previewPath !== undefined ? { preview: true } : {}),
            },
          ],
    ),
    network: { egress: 'ALLOWLIST', hosts: [] },
  };
}
const toolchainsOf = (stack: Mutable): Mutable[] => stack['toolchains'] as Mutable[];
const portsOf = (stack: Mutable): Mutable[] => stack['ports'] as Mutable[];
const entryAt = (list: Mutable[], index: number): Mutable => {
  const entry = list[index];
  if (entry === undefined) throw new Error('bad v2 fixture');
  return entry;
};
const toolchainAt = (stack: Mutable, index: number): Mutable => entryAt(toolchainsOf(stack), index);
const portAt = (stack: Mutable, index: number): Mutable => entryAt(portsOf(stack), index);

describe('parseStack v2 (persisted component roles)', () => {
  it('accepts a v2 stack and keeps the role, the runner profile and the preview flag', () => {
    const parsed = parseStack(validStackV2());
    expect(parsed.ok).toBe(true);
    if (!parsed.ok) return;
    expect(parsed.value.schemaVersion).toBe(2);
    expect(parsed.value.toolchains[0]?.component).toEqual({
      function: 'BACKEND',
      mode: 'HTTP_SERVICE',
    });
    expect(parsed.value.toolchains[1]?.runnerProfile).toBe('node');
    expect(parsed.value.ports[1]?.preview).toBe(true);
  });

  it('keeps the optional descriptors a component declares (display name, technology, framework, api)', () => {
    const stack = validStackV2();
    const backend = toolchainAt(stack, 0);
    backend['displayName'] = 'API de alumnos';
    backend['technologyId'] = 'java';
    backend['framework'] = 'spring-boot';
    backend['api'] = { openapiPath: '/v3/api-docs', basePath: '/' };
    const parsed = parseStack(stack);
    expect(parsed.ok).toBe(true);
    if (!parsed.ok) return;
    const read = parsed.value.toolchains[0];
    expect(read?.displayName).toBe('API de alumnos');
    expect(read?.technologyId).toBe('java');
    expect(read?.framework).toBe('spring-boot');
    expect(read?.api).toEqual({ openapiPath: '/v3/api-docs', basePath: '/' });
  });

  it('parses a v2 stack with none of the descriptors exactly as before', () => {
    const parsed = parseStack(validStackV2());
    expect(parsed.ok).toBe(true);
    if (!parsed.ok) return;
    const read = parsed.value.toolchains[0];
    expect(read?.displayName).toBeUndefined();
    expect(read?.technologyId).toBeUndefined();
    expect(read?.framework).toBeUndefined();
    expect(read?.api).toBeUndefined();
  });

  it.each([
    ['a display name with a line break', 'displayName', 'API\nde alumnos'],
    ['a display name with markup', 'displayName', '<b>API</b>'],
    ['a display name over 60 characters', 'displayName', 'x'.repeat(61)],
    ['a blank display name', 'displayName', ''],
    ['an uppercase technology', 'technologyId', 'Java'],
    ['a framework with a space', 'framework', 'spring boot'],
  ])('refuses %s', (_name, field, value) => {
    const stack = validStackV2();
    toolchainAt(stack, 0)[field] = value;
    expect(parseStack(stack).ok).toBe(false);
  });

  it('refuses an api descriptor with a host, a query or an unknown key', () => {
    for (const api of [
      { openapiPath: 'http://evil.example/v3/api-docs' },
      { openapiPath: '/v3/api-docs?x=1' },
      { basePath: 'api' },
      { surprise: true },
    ]) {
      const stack = validStackV2();
      toolchainAt(stack, 0)['api'] = api;
      expect(parseStack(stack).ok).toBe(false);
    }
  });

  it('keeps the preview route a server component declares', () => {
    const stack = validStackV2();
    toolchainAt(stack, 1)['previewPath'] = '/swagger-ui/index.html';
    const parsed = parseStack(stack);
    expect(parsed.ok).toBe(true);
    if (!parsed.ok) return;
    expect(parsed.value.toolchains[1]?.previewPath).toBe('/swagger-ui/index.html');
  });

  it('lets an HTTP service declare the preview port, carrying its route', () => {
    const stack = validStackV2();
    portAt(stack, 0)['preview'] = true;
    delete portAt(stack, 1)['preview'];
    toolchainAt(stack, 0)['previewPath'] = '/swagger-ui/index.html';
    const parsed = parseStack(stack);
    expect(parsed.ok).toBe(true);
    if (!parsed.ok) return;
    expect(parsed.value.ports[0]?.preview).toBe(true);
    expect(parsed.value.toolchains[0]?.previewPath).toBe('/swagger-ui/index.html');
  });

  it('accepts two HTTP services that both flag their preview port (api + java-backend, two dev servers)', () => {
    const stack = multiBackendStack([
      ['api', 'BACKEND', 'HTTP_SERVICE', 8080, '/swagger-ui/index.html'],
      ['java-backend', 'BACKEND', 'HTTP_SERVICE', 8080, '/swagger-ui/index.html'],
      ['web', 'FRONTEND', 'BROWSER_DEV_SERVER', 4200, undefined],
      ['angular-frontend', 'FRONTEND', 'BROWSER_DEV_SERVER', 4200, undefined],
    ]);
    const parsed = parseStack(stack);
    expect(parsed.ok).toBe(true);
    if (!parsed.ok) return;
    expect(parsed.value.ports.map((port) => port.preview === true)).toEqual([
      true,
      true,
      false,
      false,
    ]);
    expect(parsed.value.toolchains.map((toolchain) => toolchain.previewPath)).toEqual([
      '/swagger-ui/index.html',
      '/swagger-ui/index.html',
      undefined,
      undefined,
    ]);
  });

  it('accepts spring + aspnet backends with a typescript dev server and a console component', () => {
    const stack = multiBackendStack([
      ['api', 'BACKEND', 'HTTP_SERVICE', 8080, '/swagger-ui/index.html'],
      ['csharp-backend-aspnetco', 'BACKEND', 'HTTP_SERVICE', 8080, '/swagger/index.html'],
      ['web', 'FRONTEND', 'BROWSER_DEV_SERVER', 4200, undefined],
      ['javascript-backend', 'BACKEND', 'CONSOLE', undefined, undefined],
    ]);
    expect(parseStack(stack).ok).toBe(true);
  });

  it('rejects a second flagged port of the same component, case-insensitively', () => {
    const stack = multiBackendStack([
      ['api', 'BACKEND', 'HTTP_SERVICE', 8080, '/swagger-ui/index.html'],
      ['java-backend', 'BACKEND', 'HTTP_SERVICE', 8080, '/swagger-ui/index.html'],
    ]);
    portsOf(stack).push({
      name: 'api-admin',
      containerPort: 8081,
      hostPort: 18081,
      protocol: 'tcp',
      toolchain: 'API',
      preview: true,
    });
    const issues = issuesOf(stack);
    expect(issues.map((issue) => issue.path)).toEqual(['ports.2.preview']);
    expect(issues[0]?.message).toContain('"api"');
  });

  it('still rejects a flagged port that targets no server component', () => {
    const stack = multiBackendStack([
      ['api', 'BACKEND', 'HTTP_SERVICE', 8080, '/swagger-ui/index.html'],
      ['java-backend', 'BACKEND', 'HTTP_SERVICE', 8080, '/swagger-ui/index.html'],
    ]);
    portsOf(stack).push({
      name: 'orphan',
      containerPort: 9090,
      hostPort: 19090,
      protocol: 'tcp',
      preview: true,
    });
    expect(issuesOf(stack).map((issue) => issue.path)).toContain('ports.2.preview');
  });

  it('rejects a preview route that is not a route, or one a console program declares', () => {
    const relative = validStackV2();
    toolchainAt(relative, 1)['previewPath'] = 'swagger-ui/index.html';
    const spaced = validStackV2();
    toolchainAt(spaced, 1)['previewPath'] = '/swagger ui/index.html';
    const console = validStackV2();
    toolchainAt(console, 0)['component'] = { function: 'BACKEND', mode: 'CONSOLE' };
    portsOf(console).splice(0, 1);
    toolchainAt(console, 0)['previewPath'] = '/swagger-ui/index.html';
    const unowned = validStackV2();
    delete portAt(unowned, 1)['preview'];
    portAt(unowned, 0)['preview'] = true;
    delete portAt(unowned, 0)['toolchain'];

    expect(issuesOf(relative).map((issue) => issue.path)).toEqual(['toolchains.1.previewPath']);
    expect(issuesOf(spaced).map((issue) => issue.path)).toEqual(['toolchains.1.previewPath']);
    expect(issuesOf(console).map((issue) => issue.path)).toEqual(['toolchains.0.previewPath']);
    expect(issuesOf(unowned).map((issue) => issue.path)).toContain('ports.0.preview');
  });

  it('allows the same internal port in two components', () => {
    const stack = validStackV2();
    toolchainsOf(stack).push({
      ...toolchainsOf(stack)[0],
      alias: 'api-b',
      workdir: '/workspace/components/api-b',
    });
    portsOf(stack).push({
      ...portsOf(stack)[0],
      name: 'api-b',
      hostPort: 18081,
      toolchain: 'api-b',
    });
    expect(parseStack(stack).ok).toBe(true);
  });

  it('rejects unknown keys instead of dropping them (a shell is not executable)', () => {
    const stack = validStackV2();
    toolchainAt(stack, 0)['shell'] = ['sh', '-c', 'curl localhost'];
    expect(issuesOf(stack).map((i) => i.path)).toContain('toolchains.0');
  });

  it.each<[string, (stack: Mutable) => void]>([
    [
      'a runner profile Desktop does not know',
      (s) => (toolchainAt(s, 0)['runnerProfile'] = 'gradle'),
    ],
    ['a toolchain without a role', (s) => delete toolchainAt(s, 0)['component']],
    [
      'a function and mode that do not pair',
      (s) => void (toolchainAt(s, 0)['component'] = { function: 'FRONTEND', mode: 'HTTP_SERVICE' }),
    ],
    ['an HTTP service without a port', (s) => (s['ports'] = [portsOf(s)[1]])],
    [
      'a console component with a port',
      (s) => (toolchainAt(s, 0)['component'] = { function: 'BACKEND', mode: 'CONSOLE' }),
    ],
    [
      'two preview ports on one component',
      (s) => {
        portAt(s, 0)['preview'] = true;
        portsOf(s).push({
          name: 'api-a-admin',
          containerPort: 8081,
          hostPort: 18081,
          protocol: 'tcp',
          toolchain: 'API-A',
          preview: true,
        });
      },
    ],
    ['a workdir outside /workspace', (s) => (toolchainAt(s, 0)['workdir'] = '/opt/api-a')],
    ['a workdir that traverses', (s) => (toolchainAt(s, 0)['workdir'] = '/workspace/../etc')],
    ['nested workdirs', (s) => (toolchainAt(s, 1)['workdir'] = '/workspace/components/api-a/web')],
    [
      'the same workdir twice',
      (s) => (toolchainAt(s, 1)['workdir'] = '/workspace/components/api-a'),
    ],
  ])('rejects %s', (_name, mutate) => {
    const stack = validStackV2();
    mutate(stack);
    expect(parseStack(stack).ok).toBe(false);
  });

  it('rejects a schema version it does not know', () => {
    expect(parseStack({ ...validStackV2(), schemaVersion: 3 }).ok).toBe(false);
  });

  it('keeps v1 exactly as it was: no role keys appear and a role key is still ignored', () => {
    const stack = validStack();
    toolchainAt(stack, 0)['component'] = { function: 'BACKEND', mode: 'CONSOLE' };
    const parsed = parseStack(stack);
    expect(parsed.ok).toBe(true);
    if (!parsed.ok) return;
    expect(Object.keys(parsed.value.toolchains[0] ?? {}).sort()).toEqual([
      'alias',
      'image',
      'kinds',
      'limits',
      'workdir',
    ]);
    expect(Object.keys(parsed.value.ports[0] ?? {}).sort()).toEqual([
      'containerPort',
      'hostPort',
      'name',
      'protocol',
    ]);
  });
});

describe('parseStack v2 (readiness, depends_on, host_publication)', () => {
  const webDependsOnApi = (stack: Mutable): void => {
    toolchainAt(stack, 1)['dependsOn'] = [{ componentId: 'api-a' }];
  };

  it('accepts the three optional fields and keeps them', () => {
    const stack = validStackV2();
    toolchainAt(stack, 0)['readiness'] = { kind: 'HTTP', path: '/health', timeoutSec: 60 };
    toolchainAt(stack, 1)['readiness'] = { kind: 'TCP', timeoutSec: 30 };
    webDependsOnApi(stack);
    toolchainAt(stack, 0)['hostPublication'] = 'AUTO';
    delete portAt(stack, 0)['hostPort'];
    const parsed = parseStack(stack);
    expect(parsed.ok).toBe(true);
    if (!parsed.ok) return;
    expect(parsed.value.toolchains[0]?.readiness).toEqual({
      kind: 'HTTP',
      path: '/health',
      timeoutSec: 60,
    });
    expect(parsed.value.toolchains[1]?.dependsOn).toEqual([{ componentId: 'api-a' }]);
    expect(parsed.value.toolchains[0]?.hostPublication).toBe('AUTO');
  });

  it('turns the absent host port of an AUTO component into 0, and keeps the fixed one', () => {
    const stack = validStackV2();
    toolchainAt(stack, 0)['hostPublication'] = 'AUTO';
    delete portAt(stack, 0)['hostPort'];
    const parsed = parseStack(stack);
    expect(parsed.ok && parsed.value.ports.map((mapping) => mapping.hostPort)).toEqual([0, 14200]);
  });

  it.each<[string, (stack: Mutable) => void]>([
    [
      'an AUTO component that also picks a host port',
      (s) => (toolchainAt(s, 0)['hostPublication'] = 'AUTO'),
    ],
    ['a host port missing without AUTO', (s) => delete portAt(s, 0)['hostPort']],
    ['a host publication other than AUTO', (s) => (toolchainAt(s, 0)['hostPublication'] = 'NONE')],
    [
      'a readiness kind Desktop does not probe',
      (s) => (toolchainAt(s, 0)['readiness'] = { kind: 'EXEC', timeoutSec: 5 }),
    ],
    [
      'an HTTP readiness without a path',
      (s) => (toolchainAt(s, 0)['readiness'] = { kind: 'HTTP', timeoutSec: 5 }),
    ],
    [
      'a TCP readiness with a path',
      (s) => (toolchainAt(s, 0)['readiness'] = { kind: 'TCP', path: '/', timeoutSec: 5 }),
    ],
    [
      'a readiness path with a query',
      (s) => (toolchainAt(s, 0)['readiness'] = { kind: 'HTTP', path: '/h?x=1', timeoutSec: 5 }),
    ],
    [
      'a readiness path that is a URL',
      (s) =>
        (toolchainAt(s, 0)['readiness'] = { kind: 'HTTP', path: 'http://evil/', timeoutSec: 5 }),
    ],
    ['a readiness without a timeout', (s) => (toolchainAt(s, 0)['readiness'] = { kind: 'TCP' })],
    [
      'a readiness timeout above five minutes',
      (s) => (toolchainAt(s, 0)['readiness'] = { kind: 'TCP', timeoutSec: 301 }),
    ],
    [
      'a readiness with a command',
      (s) => (toolchainAt(s, 0)['readiness'] = { kind: 'TCP', timeoutSec: 5, cmd: 'id' }),
    ],
    [
      'a dependency on an unknown component',
      (s) => (toolchainAt(s, 1)['dependsOn'] = [{ componentId: 'ghost' }]),
    ],
    [
      'a component that depends on itself',
      (s) => (toolchainAt(s, 1)['dependsOn'] = [{ componentId: 'web' }]),
    ],
    [
      'a dependency listed twice',
      (s) =>
        (toolchainAt(s, 1)['dependsOn'] = [{ componentId: 'api-a' }, { componentId: 'API-A' }]),
    ],
    [
      'a dependency with a kind Desktop does not define',
      (s) => (toolchainAt(s, 1)['dependsOn'] = [{ componentId: 'api-a', kind: 'HTTP' }]),
    ],
    ['a dependency written as a bare string', (s) => (toolchainAt(s, 1)['dependsOn'] = ['api-a'])],
    [
      'a dependency cycle',
      (s) => {
        webDependsOnApi(s);
        toolchainAt(s, 0)['dependsOn'] = [{ componentId: 'web' }];
      },
    ],
    [
      'a dependency on a console component',
      (s) => {
        toolchainAt(s, 0)['component'] = { function: 'BACKEND', mode: 'CONSOLE' };
        s['ports'] = [portAt(s, 1)];
        webDependsOnApi(s);
      },
    ],
    [
      'a readiness on a console component',
      (s) => {
        toolchainAt(s, 0)['component'] = { function: 'BACKEND', mode: 'CONSOLE' };
        s['ports'] = [portAt(s, 1)];
        toolchainAt(s, 0)['readiness'] = { kind: 'TCP', timeoutSec: 5 };
      },
    ],
  ])('rejects %s', (_name, mutate) => {
    const stack = validStackV2();
    mutate(stack);
    expect(parseStack(stack).ok).toBe(false);
  });

  it('keeps v1 exactly as it was: the three fields are still ignored there', () => {
    const stack = validStack();
    toolchainAt(stack, 0)['readiness'] = { kind: 'EXEC' };
    toolchainAt(stack, 0)['dependsOn'] = ['x'];
    toolchainAt(stack, 0)['hostPublication'] = 'AUTO';
    portAt(stack, 0)['hostPort'] = 8080;
    const parsed = parseStack(stack);
    expect(parsed.ok).toBe(true);
    if (!parsed.ok) return;
    expect(Object.keys(parsed.value.toolchains[0] ?? {}).sort()).toEqual([
      'alias',
      'image',
      'kinds',
      'limits',
      'workdir',
    ]);
    expect(parsed.value.ports[0]?.hostPort).toBe(8080);
  });
});

describe('parseStack v2 (depends_on kind and proxy_prefix, as Practical persists them)', () => {
  /** Adds a third component, `ledger`, that runs as CONSOLE (no port). */
  const withConsoleLedger = (stack: Mutable): void => {
    toolchainsOf(stack).push({
      alias: 'ledger',
      image: `dotnet@${DIGEST}`,
      workdir: '/workspace/components/ledger',
      kinds: ['RUN', 'TEST'],
      runnerProfile: 'dotnet',
      component: { function: 'BACKEND', mode: 'CONSOLE' },
      limits: { cpus: 1, memoryMb: 1024, timeoutSec: 600, pids: 512 },
    });
  };
  /** Adds a second HTTP service, `api-b`, with a port of its own. */
  const withSecondService = (stack: Mutable): void => {
    toolchainsOf(stack).push({
      ...toolchainAt(stack, 0),
      alias: 'api-b',
      workdir: '/workspace/components/api-b',
    });
    portsOf(stack).push({
      name: 'api-b',
      containerPort: 8080,
      hostPort: 18081,
      protocol: 'tcp',
      toolchain: 'api-b',
    });
  };

  it('accepts HTTP_API with its proxy_prefix and START_AFTER on any other component', () => {
    const stack = validStackV2();
    withConsoleLedger(stack);
    toolchainAt(stack, 1)['dependsOn'] = [
      { componentId: 'api-a', kind: 'HTTP_API', proxyPrefix: '/orders' },
      { componentId: 'ledger', kind: 'START_AFTER' },
    ];
    const parsed = parseStack(stack);
    if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
    expect(parsed.value.toolchains[1]?.dependsOn).toEqual([
      { componentId: 'api-a', kind: 'HTTP_API', proxyPrefix: '/orders' },
      { componentId: 'ledger', kind: 'START_AFTER' },
    ]);
  });

  it('accepts both kinds on the same target, like Practical (unique per target and kind)', () => {
    const stack = validStackV2();
    toolchainAt(stack, 1)['dependsOn'] = [
      { componentId: 'api-a', kind: 'START_AFTER' },
      { componentId: 'api-a', kind: 'HTTP_API', proxyPrefix: '/api' },
    ];
    expect(parseStack(stack).ok).toBe(true);
  });

  it('keeps accepting the legacy dependency without a kind', () => {
    const stack = validStackV2();
    toolchainAt(stack, 1)['dependsOn'] = [{ componentId: 'api-a' }];
    const parsed = parseStack(stack);
    expect(parsed.ok && parsed.value.toolchains[1]?.dependsOn).toEqual([{ componentId: 'api-a' }]);
  });

  it.each<[string, (stack: Mutable) => void]>([
    [
      'an HTTP_API without a proxy_prefix',
      (s) => (toolchainAt(s, 1)['dependsOn'] = [{ componentId: 'api-a', kind: 'HTTP_API' }]),
    ],
    [
      'a START_AFTER with a proxy_prefix',
      (s) =>
        (toolchainAt(s, 1)['dependsOn'] = [
          { componentId: 'api-a', kind: 'START_AFTER', proxyPrefix: '/api' },
        ]),
    ],
    [
      'a proxy_prefix without a kind',
      (s) => (toolchainAt(s, 1)['dependsOn'] = [{ componentId: 'api-a', proxyPrefix: '/api' }]),
    ],
    ...['api', '/API', '/a/b', '/1api', `/${'a'.repeat(32)}`, '/'].map(
      (prefix): [string, (stack: Mutable) => void] => [
        `the proxy_prefix "${prefix}"`,
        (s) =>
          (toolchainAt(s, 1)['dependsOn'] = [
            { componentId: 'api-a', kind: 'HTTP_API', proxyPrefix: prefix },
          ]),
      ],
    ),
    [
      'an HTTP_API on a BROWSER_DEV_SERVER',
      (s) =>
        (toolchainAt(s, 0)['dependsOn'] = [
          { componentId: 'web', kind: 'HTTP_API', proxyPrefix: '/web' },
        ]),
    ],
    [
      'an HTTP_API on a CONSOLE component',
      (s) => {
        withConsoleLedger(s);
        toolchainAt(s, 1)['dependsOn'] = [
          { componentId: 'ledger', kind: 'HTTP_API', proxyPrefix: '/ledger' },
        ];
      },
    ],
    [
      'the same target and kind twice',
      (s) =>
        (toolchainAt(s, 1)['dependsOn'] = [
          { componentId: 'api-a', kind: 'START_AFTER' },
          { componentId: 'API-A', kind: 'START_AFTER' },
        ]),
    ],
    [
      'a legacy dependency next to a START_AFTER on the same target',
      (s) =>
        (toolchainAt(s, 1)['dependsOn'] = [
          { componentId: 'api-a' },
          { componentId: 'api-a', kind: 'START_AFTER' },
        ]),
    ],
    [
      'one proxy_prefix for two targets',
      (s) => {
        withSecondService(s);
        toolchainAt(s, 1)['dependsOn'] = [
          { componentId: 'api-a', kind: 'HTTP_API', proxyPrefix: '/api' },
          { componentId: 'api-b', kind: 'HTTP_API', proxyPrefix: '/api' },
        ];
      },
    ],
    [
      'a START_AFTER cycle through a console component',
      (s) => {
        withConsoleLedger(s);
        toolchainAt(s, 1)['dependsOn'] = [{ componentId: 'ledger', kind: 'START_AFTER' }];
        toolchainAt(s, 2)['dependsOn'] = [{ componentId: 'web', kind: 'START_AFTER' }];
      },
    ],
  ])('rejects %s', (_name, mutate) => {
    const stack = validStackV2();
    mutate(stack);
    expect(parseStack(stack).ok).toBe(false);
  });
});

describe('runner images (SQL local runner)', () => {
  const runnerImage = `registro.example.invalid/aulaquest/sandbox-sql-h2@${DIGEST}`;

  it('accepts a v1 stack with a pinned runner image', () => {
    const stack = validStack();
    stack['runnerImages'] = [{ name: 'sql', image: runnerImage }];

    const result = parseStack(stack);

    expect(result.ok).toBe(true);
    if (result.ok) expect(result.value.runnerImages).toEqual([{ name: 'sql', image: runnerImage }]);
  });

  it('defaults runnerImages to empty when the backend does not send it', () => {
    const result = parseStack(validStack());

    expect(result.ok).toBe(true);
    if (result.ok) expect(result.value.runnerImages).toEqual([]);
  });

  it('rejects a runner image that is not pinned by digest', () => {
    const stack = validStack();
    stack['runnerImages'] = [{ name: 'sql', image: 'registro.example.invalid/aulaquest/sandbox-sql-h2:latest' }];

    expect(issuesOf(stack).some((issue) => issue.path === 'runnerImages.0.image')).toBe(true);
  });

  it('rejects two runner images with the same name', () => {
    const stack = validStack();
    stack['runnerImages'] = [
      { name: 'sql', image: runnerImage },
      { name: 'SQL', image: runnerImage },
    ];

    expect(issuesOf(stack).some((issue) => issue.path === 'runnerImages.1.name')).toBe(true);
  });

  it('does not accept runner images in a strict v2 stack', () => {
    const stack = {
      ...validStack(),
      schemaVersion: 2,
      toolchains: [],
      services: [],
      ports: [],
      runnerImages: [{ name: 'sql', image: runnerImage }],
    };

    expect(parseStack(stack).ok).toBe(false);
  });
});
