import { describe, expect, it } from 'vitest';
import { parseStack } from './stack';
import {
  authoringLaunchRequestFromWire,
  authoringLaunchRequestToWire,
  authoringLaunchResponseFromWire,
  authoringLaunchResponseToWire,
  camelToSnake,
  createChallengeRequestFromWire,
  createChallengeResponseToWire,
  exchangeRequestFromWire,
  exchangeRequestToWire,
  exchangeResponseFromWire,
  exchangeResponseToWire,
  pairingCodeResponseFromWire,
  pairingCodeResponseToWire,
  refreshRequestFromWire,
  refreshRequestToWire,
  refreshResponseFromWire,
  refreshResponseToWire,
  runEventToWire,
  sessionLifecycleStatusFromWire,
  snakeToCamel,
  stackFromWire,
  stackToWire,
  templateSyncRequestFromWire,
  templateSyncRequestToWire,
  templateSyncResponseFromWire,
  templateSyncResponseToWire,
} from './wire';
import { sessionLifecycleStatusSchema } from './pairing';
import type { ExchangeResponse, RefreshRequest, RefreshResponse } from './pairing';
import type {
  AuthoringLaunchRequest,
  AuthoringLaunchResponse,
  TemplateSyncRequest,
  TemplateSyncResponse,
} from './challenge-authoring';
import type { RunEvent } from './run-events';
import { fixtures } from '../../../mock-server/fixtures';

const DIGEST = `sha256:${'a'.repeat(64)}`;

/**
 * The wire names are the org convention (`snake-case-wire-java` / `snake-case-wire-angular`):
 * HTTP bodies travel snake_case while the app keeps camelCase. These tests pin the exact names, so
 * renaming a field on either side of the boundary fails here.
 */
describe('session wire mapping (CON-200..205)', () => {
  it('maps the exchange request to snake_case and back', () => {
    const request = exchangeRequestFromWire(fixtures.exchangeRequest.valid) as Parameters<
      typeof exchangeRequestToWire
    >[0];
    const wire = exchangeRequestToWire(request);
    expect(wire).toEqual(fixtures.exchangeRequest.valid);
    expect(exchangeRequestFromWire(wire)).toEqual(request);
  });

  it('maps the exchange response, stack included, to camelCase and back', () => {
    const camel = exchangeResponseFromWire(fixtures.exchangeResponse.valid) as ExchangeResponse;
    expect(camel.sessionToken).toBe('a.b.c');
    expect(camel.sessionToken).toBe(
      (fixtures.exchangeResponse.valid as { session_token: string }).session_token,
    );
    expect(camel.limits.maxBatchBytes).toBe(1_048_576);
    expect(camel.stack).toMatchObject({
      schemaVersion: 1,
      toolchains: [{ alias: 'maven', limits: { memoryMb: 1536, timeoutSec: 600 } }],
      network: { egress: 'ALLOWLIST', hosts: [] },
    });
    expect(exchangeResponseToWire(camel)).toEqual(fixtures.exchangeResponse.valid);
  });

  it('retains the stack as delivered next to the parsed one, and answers it back verbatim', () => {
    const delivered = (fixtures.exchangeResponse.valid as { stack: unknown }).stack;
    const camel = exchangeResponseFromWire(fixtures.exchangeResponse.valid) as ExchangeResponse;
    expect(camel.stackWire).toEqual(delivered);
    const extended = { ...camel, stackWire: { ...camel.stackWire, x_future_field: 1 } };
    expect((exchangeResponseToWire(extended) as { stack: unknown }).stack).toEqual({
      ...(delivered as object),
      x_future_field: 1,
    });
  });

  it('maps the attempt deadline only when it is present', () => {
    const base = fixtures.exchangeResponse.valid as Record<string, unknown>;
    expect(exchangeResponseFromWire(base)).not.toHaveProperty('attemptDeadline');
    const camel = exchangeResponseFromWire({
      ...base,
      attempt_deadline: '2026-10-03T14:00:00Z',
    }) as ExchangeResponse;
    expect(camel.attemptDeadline).toBe('2026-10-03T14:00:00Z');
    expect(exchangeResponseToWire(camel)).toHaveProperty(
      'attempt_deadline',
      '2026-10-03T14:00:00Z',
    );
    expect(exchangeResponseToWire({ ...camel, attemptDeadline: undefined })).not.toHaveProperty(
      'attempt_deadline',
    );
  });

  it('round-trips the IDE tutorial mark and never emits it for a normal exchange', () => {
    const base = fixtures.exchangeResponse.valid as Record<string, unknown>;
    const tutorial = exchangeResponseFromWire({ ...base, ide_tutorial: true }) as ExchangeResponse;
    expect(tutorial.ideTutorial).toBe(true);
    expect(exchangeResponseToWire(tutorial)).toMatchObject({ ide_tutorial: true });

    const normal = exchangeResponseFromWire(base) as ExchangeResponse;
    expect(exchangeResponseToWire(normal)).not.toHaveProperty('ide_tutorial');
    const explicitFalse = exchangeResponseFromWire({
      ...base,
      ide_tutorial: false,
    }) as ExchangeResponse;
    expect(exchangeResponseToWire(explicitFalse)).not.toHaveProperty('ide_tutorial');
  });

  it('maps the activation snapshot only when delivered, keeping false distinct from absent', () => {
    const base = fixtures.exchangeResponse.valid as Record<string, unknown>;
    const absent = exchangeResponseFromWire(base) as ExchangeResponse;
    expect(absent).not.toHaveProperty('activationSupported');
    expect(absent).not.toHaveProperty('activationRequired');
    expect(absent).not.toHaveProperty('activationState');
    expect(absent).not.toHaveProperty('activatedAt');

    const pending = exchangeResponseFromWire({
      ...base,
      attempt_deadline: null,
      activation_supported: true,
      activation_required: false,
      activation_state: 'PENDING',
      activated_at: null,
    }) as ExchangeResponse;
    expect(pending.activationSupported).toBe(true);
    expect(pending.activationRequired).toBe(false);
    expect(pending.activationState).toBe('PENDING');
    expect(pending).not.toHaveProperty('attemptDeadline');
    expect(pending).not.toHaveProperty('activatedAt');
    expect(exchangeResponseToWire(pending)).toMatchObject({
      activation_supported: true,
      activation_required: false,
      activation_state: 'PENDING',
    });
    expect(exchangeResponseToWire(pending)).not.toHaveProperty('activated_at');
    expect(exchangeResponseToWire(pending)).not.toHaveProperty('attempt_deadline');

    const active = exchangeResponseFromWire({
      ...base,
      activation_supported: true,
      activation_required: true,
      activation_state: 'ACTIVE',
      activated_at: '2026-10-03T13:00:00Z',
      attempt_deadline: '2026-10-03T14:00:00Z',
    }) as ExchangeResponse;
    expect(active.activationState).toBe('ACTIVE');
    expect(active.activatedAt).toBe('2026-10-03T13:00:00Z');
    expect(exchangeResponseToWire(active)).toMatchObject({
      activation_state: 'ACTIVE',
      activated_at: '2026-10-03T13:00:00Z',
      attempt_deadline: '2026-10-03T14:00:00Z',
    });
  });

  it('maps the attempt id only when it is present', () => {
    const base = fixtures.exchangeResponse.valid as Record<string, unknown>;
    expect(exchangeResponseFromWire(base)).not.toHaveProperty('attemptId');
    const camel = exchangeResponseFromWire({ ...base, attempt_id: 'att-42' }) as ExchangeResponse;
    expect(camel.attemptId).toBe('att-42');
    expect(exchangeResponseToWire(camel)).toHaveProperty('attempt_id', 'att-42');
    expect(exchangeResponseToWire({ ...camel, attemptId: undefined })).not.toHaveProperty(
      'attempt_id',
    );
  });

  it('maps the repo author identity only when the backend delivers it', () => {
    const base = fixtures.exchangeResponse.valid as Record<string, unknown>;
    const repo = base['repo'] as Record<string, unknown>;
    expect(repo).not.toHaveProperty('author_login');
    expect((exchangeResponseFromWire(base) as ExchangeResponse).repo).not.toHaveProperty(
      'authorLogin',
    );

    const withIdentity = {
      ...base,
      repo: { ...repo, author_login: 'student-gh', author_email: 'student@example.com' },
    };
    const mapped = exchangeResponseFromWire(withIdentity) as ExchangeResponse;
    expect(mapped.repo.authorLogin).toBe('student-gh');
    expect(mapped.repo.authorEmail).toBe('student@example.com');
    expect(
      (exchangeResponseToWire(mapped) as { repo: Record<string, unknown> }).repo,
    ).toMatchObject({
      url: repo['url'],
      branch: repo['branch'],
      author_login: 'student-gh',
      author_email: 'student@example.com',
    });
  });

  it('maps the refresh bodies', () => {
    const request = refreshRequestFromWire(fixtures.refreshRequest.valid) as RefreshRequest;
    expect(request.signedAt).toBe(
      (fixtures.refreshRequest.valid as { signed_at: string }).signed_at,
    );
    expect(refreshRequestToWire(request)).toEqual(fixtures.refreshRequest.valid);

    const response = refreshResponseFromWire(fixtures.refreshResponse.valid) as RefreshResponse;
    expect(refreshResponseToWire(response)).toEqual(fixtures.refreshResponse.valid);
  });

  it('maps the pairing code response', () => {
    const camel = pairingCodeResponseFromWire(fixtures.pairingCodeResponse.valid) as {
      code: string;
      expiresAt: string;
      launchUri: string;
    };
    expect(camel.launchUri).toBe(`tpi-assessment://pair?code=${camel.code}`);
    expect(pairingCodeResponseToWire(camel)).toEqual(fixtures.pairingCodeResponse.valid);
  });
});

describe('stack wire mapping (CON-400)', () => {
  const parsed = parseStack({
    schemaVersion: 1,
    toolchains: [
      {
        alias: 'maven',
        image: `maven@${DIGEST}`,
        workdir: '/workspace',
        kinds: ['TEST'],
        limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 },
      },
    ],
    services: [
      {
        alias: 'db',
        image: `postgres@${DIGEST}`,
        // Dynamic map keys are DATA: they must survive verbatim.
        env: { POSTGRES_DB: 'app', PGDATA: '/var/lib/postgresql/data' },
        ports: [5432],
        health: { cmd: 'pg_isready', timeoutSec: 30 },
        limits: { cpus: 1, memoryMb: 512 },
      },
    ],
    ports: [{ name: 'app', containerPort: 8080, hostPort: 18080, protocol: 'tcp' }],
    network: { egress: 'ALLOWLIST', hosts: ['repo.maven.apache.org'] },
  });
  if (!parsed.ok) throw new Error('bad stack fixture');
  const stack = parsed.value;

  it('renames every multi-word stack field to snake_case', () => {
    const wire = stackToWire(stack) as {
      schema_version: number;
      toolchains: { limits: Record<string, unknown> }[];
      services: { health: Record<string, unknown>; limits: Record<string, unknown> }[];
      ports: Record<string, unknown>[];
    };
    expect(wire.schema_version).toBe(1);
    expect(wire.toolchains[0]?.limits).toEqual({
      cpus: 1,
      memory_mb: 512,
      timeout_sec: 60,
      pids: 128,
    });
    expect(wire.services[0]?.health).toEqual({ cmd: 'pg_isready', timeout_sec: 30 });
    expect(wire.services[0]?.limits).toEqual({ cpus: 1, memory_mb: 512 });
    expect(wire.ports[0]).toEqual({
      name: 'app',
      container_port: 8080,
      host_port: 18080,
      protocol: 'tcp',
    });
  });

  it('keeps the data keys of a service env verbatim, in both directions', () => {
    const wire = stackToWire(stack) as { services: { env: Record<string, string> }[] };
    expect(wire.services[0]?.env).toEqual({
      POSTGRES_DB: 'app',
      PGDATA: '/var/lib/postgresql/data',
    });
    expect(stackFromWire(wire)).toEqual(stack);
  });

  it('carries runner_images explicitly through a v1 stack, in both directions', () => {
    const wire = {
      schema_version: 1,
      toolchains: [],
      runner_images: [{ name: 'sql', image: `registro.example.invalid/aulaquest/sandbox-sql-h2@${DIGEST}` }],
      services: [],
      ports: [],
      network: { egress: 'NONE', hosts: [] },
    };

    const parsed = parseStack(stackFromWire(wire));

    expect(parsed.ok).toBe(true);
    if (!parsed.ok) return;
    expect(parsed.value.runnerImages).toEqual([
      { name: 'sql', image: `registro.example.invalid/aulaquest/sandbox-sql-h2@${DIGEST}` },
    ]);
    expect(stackToWire(parsed.value)).toEqual(wire);
  });

  it('carries the optional port toolchain through the wire, in both directions', () => {
    const wirePort = {
      name: 'frontend',
      container_port: 4200,
      host_port: 4200,
      protocol: 'tcp',
      toolchain: 'node',
    };
    const withToolchain = parseStack(
      stackFromWire({
        schema_version: 1,
        toolchains: [
          {
            alias: 'node',
            image: `node@${DIGEST}`,
            workdir: '/workspace',
            kinds: ['RUN'],
            limits: { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 },
          },
        ],
        ports: [wirePort],
      }),
    );
    if (!withToolchain.ok) throw new Error('bad stack fixture');

    expect(withToolchain.value.ports[0]?.toolchain).toBe('node');
    const wire = stackToWire(withToolchain.value) as { ports: Record<string, unknown>[] };
    expect(wire.ports[0]).toEqual(wirePort);
  });

  it('carries the role, the runner profile and the preview flag of a v2 stack both ways', () => {
    const limits = { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 };
    const wireStack = {
      schema_version: 2,
      toolchains: [
        {
          alias: 'web',
          image: `node@${DIGEST}`,
          workdir: '/workspace/components/web',
          kinds: ['RUN'],
          runner_profile: 'node',
          component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
          limits,
        },
      ],
      services: [],
      ports: [
        {
          name: 'web',
          container_port: 4200,
          host_port: 14200,
          protocol: 'tcp',
          toolchain: 'web',
          preview: true,
        },
      ],
      network: { egress: 'NONE', hosts: [] },
    };
    const parsed = parseStack(stackFromWire(wireStack));
    if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));

    expect(parsed.value.toolchains[0]?.runnerProfile).toBe('node');
    expect(parsed.value.toolchains[0]?.component?.mode).toBe('BROWSER_DEV_SERVER');
    expect(parsed.value.ports[0]?.preview).toBe(true);
    expect(stackToWire(parsed.value)).toEqual(wireStack);
  });

  it('round-trips readiness, depends_on and host_publication; an AUTO port has no host_port', () => {
    const limits = { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 };
    const wireStack = {
      schema_version: 2,
      toolchains: [
        {
          alias: 'api',
          image: `maven@${DIGEST}`,
          workdir: '/workspace/components/api',
          kinds: ['RUN'],
          runner_profile: 'maven',
          component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
          readiness: { kind: 'HTTP', path: '/health', timeout_sec: 45 },
          host_publication: 'AUTO',
          limits,
        },
        {
          alias: 'web',
          image: `node@${DIGEST}`,
          workdir: '/workspace/components/web',
          kinds: ['RUN'],
          runner_profile: 'node',
          component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
          depends_on: [{ component_id: 'api' }],
          limits,
        },
      ],
      services: [],
      ports: [
        { name: 'api', container_port: 8080, protocol: 'tcp', toolchain: 'api' },
        { name: 'web', container_port: 4200, host_port: 14200, protocol: 'tcp', toolchain: 'web' },
      ],
      network: { egress: 'NONE', hosts: [] },
    };
    const parsed = parseStack(stackFromWire(wireStack));
    if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));

    expect(parsed.value.toolchains[0]?.readiness).toEqual({
      kind: 'HTTP',
      path: '/health',
      timeoutSec: 45,
    });
    expect(parsed.value.toolchains[1]?.dependsOn).toEqual([{ componentId: 'api' }]);
    expect(parsed.value.ports[0]?.hostPort).toBe(0);
    expect(stackToWire(parsed.value)).toEqual(wireStack);
  });

  it('round-trips the preview route and the preview port of an HTTP service', () => {
    const limits = { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 };
    const wireStack = {
      schema_version: 2,
      toolchains: [
        {
          alias: 'api',
          image: `maven@${DIGEST}`,
          workdir: '/workspace/components/api',
          kinds: ['RUN'],
          runner_profile: 'maven',
          component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
          preview_path: '/swagger-ui/index.html',
          limits,
        },
      ],
      services: [],
      ports: [
        {
          name: 'api',
          container_port: 8080,
          host_port: 18080,
          protocol: 'tcp',
          toolchain: 'api',
          preview: true,
        },
      ],
      network: { egress: 'NONE', hosts: [] },
    };
    const parsed = parseStack(stackFromWire(wireStack));
    if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));

    expect(parsed.value.toolchains[0]?.previewPath).toBe('/swagger-ui/index.html');
    expect(parsed.value.ports[0]?.preview).toBe(true);
    expect(stackToWire(parsed.value)).toEqual(wireStack);
  });

  it('translates the preview flag of every port', () => {
    const limits = { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 };
    const backend = (alias: string, hostPort: number) => ({
      toolchain: {
        alias,
        image: `maven@${DIGEST}`,
        workdir: `/workspace/components/${alias}`,
        kinds: ['RUN'],
        runner_profile: 'maven',
        component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
        preview_path: '/swagger-ui/index.html',
        limits,
      },
      port: {
        name: alias,
        container_port: 8080,
        host_port: hostPort,
        protocol: 'tcp',
        toolchain: alias,
        preview: true,
      },
    });
    const api = backend('api', 18080);
    const javaBackend = backend('java-backend', 18081);
    const wireStack = {
      schema_version: 2,
      toolchains: [api.toolchain, javaBackend.toolchain],
      services: [],
      ports: [api.port, javaBackend.port],
      network: { egress: 'NONE', hosts: [] },
    };
    const parsed = parseStack(stackFromWire(wireStack));
    if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));

    expect(parsed.value.ports.map((port) => port.preview)).toEqual([true, true]);
    expect(stackToWire(parsed.value)).toEqual(wireStack);
  });

  it('round-trips the dependency kind and proxy_prefix Practical persists', () => {
    const limits = { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 };
    const wireStack = {
      schema_version: 2,
      toolchains: [
        {
          alias: 'orders',
          image: `maven@${DIGEST}`,
          workdir: '/workspace/components/orders',
          kinds: ['RUN'],
          runner_profile: 'maven',
          component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
          limits,
        },
        {
          alias: 'web',
          image: `node@${DIGEST}`,
          workdir: '/workspace/components/web',
          kinds: ['RUN'],
          runner_profile: 'node',
          component: { function: 'FRONTEND', mode: 'BROWSER_DEV_SERVER' },
          depends_on: [
            { component_id: 'orders', kind: 'HTTP_API', proxy_prefix: '/orders' },
            { component_id: 'orders', kind: 'START_AFTER' },
          ],
          limits,
        },
      ],
      services: [],
      ports: [
        {
          name: 'orders',
          container_port: 8080,
          host_port: 18080,
          protocol: 'tcp',
          toolchain: 'orders',
        },
        { name: 'web', container_port: 4200, host_port: 14200, protocol: 'tcp', toolchain: 'web' },
      ],
      network: { egress: 'NONE', hosts: [] },
    };
    const parsed = parseStack(stackFromWire(wireStack));
    if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));

    expect(parsed.value.toolchains[1]?.dependsOn).toEqual([
      { componentId: 'orders', kind: 'HTTP_API', proxyPrefix: '/orders' },
      { componentId: 'orders', kind: 'START_AFTER' },
    ]);
    expect(stackToWire(parsed.value)).toEqual(wireStack);
  });

  it('hands an unknown dependency key to the strict parser instead of dropping it', () => {
    const parsed = parseStack(
      stackFromWire({
        schema_version: 2,
        toolchains: [
          {
            alias: 'api',
            image: `maven@${DIGEST}`,
            workdir: '/workspace/components/api',
            kinds: ['RUN'],
            runner_profile: 'maven',
            component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
            depends_on: [{ component_id: 'db', kind: 'HTTP', proxy_prefix: '/db' }],
            limits: { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 },
          },
        ],
        ports: [{ name: 'api', container_port: 8080, host_port: 18080, toolchain: 'api' }],
        network: { egress: 'NONE', hosts: [] },
      }),
    );
    expect(parsed.ok).toBe(false);
  });

  it('hands a v2 key Desktop does not execute to the strict parser instead of dropping it', () => {
    const wireStack = {
      schema_version: 2,
      toolchains: [
        {
          alias: 'api',
          image: `maven@${DIGEST}`,
          workdir: '/workspace/components/api',
          kinds: ['RUN'],
          runner_profile: 'maven',
          component: { function: 'BACKEND', mode: 'CONSOLE' },
          shell: ['sh', '-c', 'id'],
          limits: { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 },
        },
      ],
      depends_on: [],
      network: { egress: 'NONE', hosts: [] },
    };
    const parsed = parseStack(stackFromWire(wireStack));
    expect(parsed.ok).toBe(false);
    if (parsed.ok) return;
    expect(parsed.error.issues.map((issue) => issue.path).sort()).toEqual(['', 'toolchains.0']);
  });

  it('keeps ignoring an unknown key of a v1 stack, as it always did', () => {
    const parsed = parseStack(
      stackFromWire({
        schema_version: 1,
        toolchains: [
          {
            alias: 'maven',
            image: `maven@${DIGEST}`,
            workdir: '/workspace',
            kinds: ['RUN'],
            readiness: { kind: 'TCP' },
            limits: { cpus: 1, memory_mb: 512, timeout_sec: 60, pids: 128 },
          },
        ],
        x_future: true,
      }),
    );
    expect(parsed.ok).toBe(true);
  });

  it('adds no v2 key to a v1 stack on the wire', () => {
    const wire = stackToWire({
      schemaVersion: 1,
      toolchains: [
        { alias: 'maven', image: `maven@${DIGEST}`, workdir: '/workspace', kinds: ['RUN'] },
      ],
      ports: [{ name: 'app', containerPort: 8080, hostPort: 8080, protocol: 'tcp' }],
    }) as { toolchains: Record<string, unknown>[]; ports: Record<string, unknown>[] };
    expect(Object.keys(wire.toolchains[0] ?? {}).sort()).toEqual([
      'alias',
      'image',
      'kinds',
      'limits',
      'workdir',
    ]);
    expect(Object.keys(wire.ports[0] ?? {}).sort()).toEqual([
      'container_port',
      'host_port',
      'name',
      'protocol',
    ]);
  });
});

describe('run event wire mapping (CON-104, CON-110)', () => {
  it('maps RUN_STARTED and RUN_FINISHED', () => {
    const started: RunEvent = {
      type: 'RUN_STARTED',
      typeVersion: 1,
      payload: {
        runId: 'r-1',
        kind: 'TEST',
        toolchainAlias: 'maven',
        imageDigest: DIGEST,
        command: 'mvn test',
      },
    };
    expect(runEventToWire(started)).toEqual({
      type: 'RUN_STARTED',
      type_version: 1,
      payload: {
        run_id: 'r-1',
        kind: 'TEST',
        toolchain_alias: 'maven',
        image_digest: DIGEST,
        command: 'mvn test',
      },
    });

    const finished: RunEvent = {
      type: 'RUN_FINISHED',
      typeVersion: 1,
      payload: {
        runId: 'r-1',
        kind: 'TEST',
        toolchainAlias: 'maven',
        imageDigest: DIGEST,
        command: 'mvn test',
        exitCode: 0,
        durationMs: 42,
        terminatedBy: 'EXIT',
        testSummary: { passed: 3, failed: 0, skipped: 1 },
      },
    };
    expect(runEventToWire(finished)).toEqual({
      type: 'RUN_FINISHED',
      type_version: 1,
      payload: {
        run_id: 'r-1',
        kind: 'TEST',
        toolchain_alias: 'maven',
        image_digest: DIGEST,
        command: 'mvn test',
        exit_code: 0,
        duration_ms: 42,
        terminated_by: 'EXIT',
        test_summary: { passed: 3, failed: 0, skipped: 1 },
      },
    });
  });

  it('maps EGRESS_BLOCKED', () => {
    const event: RunEvent = {
      type: 'EGRESS_BLOCKED',
      typeVersion: 1,
      payload: {
        origin: 'RUNNER',
        runId: 'r-1',
        destinationHost: 'example.com',
        destinationPort: 443,
        protocol: 'tcp',
        count: 3,
      },
    };
    expect(runEventToWire(event)).toEqual({
      type: 'EGRESS_BLOCKED',
      type_version: 1,
      payload: {
        origin: 'RUNNER',
        run_id: 'r-1',
        destination_host: 'example.com',
        destination_port: 443,
        protocol: 'tcp',
        count: 3,
      },
    });
  });
});

describe('challenge authoring wire mapping (PROVISIONAL, AUTH MOCK)', () => {
  it('maps the launch bodies', () => {
    const request = authoringLaunchRequestFromWire(
      fixtures.authoringLaunchRequest.valid,
    ) as AuthoringLaunchRequest;
    expect(request).toEqual({ code: 'DEVP-ST22' });
    expect(authoringLaunchRequestToWire(request)).toEqual(fixtures.authoringLaunchRequest.valid);

    const response = authoringLaunchResponseFromWire(
      fixtures.authoringLaunchResponse.valid,
    ) as AuthoringLaunchResponse;
    expect(response.authoringSessionToken).toBe(
      (fixtures.authoringLaunchResponse.valid as { authoring_session_token: string })
        .authoring_session_token,
    );
    expect(response.challengeId).toBe('motor-1');
    expect(response.metadata.title).toBe('Sum of two numbers');
    expect(authoringLaunchResponseToWire(response)).toEqual(fixtures.authoringLaunchResponse.valid);
  });

  it('maps the template sync bodies, deletedPaths included', () => {
    const request = templateSyncRequestFromWire(
      fixtures.templateSyncRequest.valid,
    ) as TemplateSyncRequest;
    expect(request.deletedPaths).toBeUndefined();
    expect(templateSyncRequestToWire(request)).toEqual(fixtures.templateSyncRequest.valid);
    expect(templateSyncRequestToWire({ files: [], deletedPaths: ['old.txt'] })).toEqual({
      files: [],
      deleted_paths: ['old.txt'],
    });

    const response = templateSyncResponseFromWire(
      fixtures.templateSyncResponse.valid,
    ) as TemplateSyncResponse;
    expect(response.commitSha).toBe(
      (fixtures.templateSyncResponse.valid as { commit_sha: string }).commit_sha,
    );
    expect(templateSyncResponseToWire(response)).toEqual(fixtures.templateSyncResponse.valid);
  });

  it('maps the create challenge request and response', () => {
    const request = createChallengeRequestFromWire(fixtures.challengeCreateRequest.valid);
    expect(request).toMatchObject({ challengeId: 'motor-1', courseId: 'course-1' });

    expect(
      createChallengeResponseToWire({
        id: 'motor-1',
        title: 'Sum of two numbers',
        statement: 'Read two integers and print their sum.',
        difficulty: 'BASIC',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
        language: 'JAVA',
        repositoryUrl: null,
        versionCommitSha: null,
      }),
    ).toEqual(fixtures.challengeCreateResponse.valid);
  });
});

describe('generic case helpers', () => {
  it('converts keys recursively, arrays included', () => {
    expect(camelToSnake({ aB: [{ cD: 1 }] })).toEqual({ a_b: [{ c_d: 1 }] });
    expect(snakeToCamel({ a_b: [{ c_d: 1 }] })).toEqual({ aB: [{ cD: 1 }] });
    // Not objects: returned as-is.
    expect(camelToSnake('x')).toBe('x');
    expect(snakeToCamel(null)).toBeNull();
  });
});

describe('session lifecycle status wire (revision 1)', () => {
  const SESSION = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';
  const base = {
    session_id: SESSION,
    attempt_id: 'att-1',
    session_state: 'ACTIVE',
    connection: 'ONLINE',
    last_signal_at: '2026-11-02T13:00:00Z',
    heartbeat_interval_sec: 20,
    token_expires_at: '2026-11-02T13:10:00Z',
    workspace_status: 'READY',
    workspace_ready_at: '2026-11-02T12:59:00Z',
    activation_supported: true,
    activation_required: true,
    activation_state: 'PENDING',
    activated_at: null,
    activation_deadline: null,
    deadline: null,
    preparation_deadline_at: '2026-11-02T12:58:00Z',
    technical_deadline_at: '2026-11-02T14:00:00Z',
    absolute_deadline_at: '2026-11-02T14:00:00Z',
    technical_aborted_at: null,
    technical_abort_reason: null,
    cleanup_state: 'NOT_REQUIRED',
    cleanup_reason: null,
    closed_at: null,
    close_reason: null,
    accepting_pending_activity_until: null,
  } as const;

  it('maps the snake_case status to the plain model', () => {
    const parsed = sessionLifecycleStatusSchema.parse(sessionLifecycleStatusFromWire(base));
    expect(parsed.sessionId).toBe(SESSION);
    expect(parsed.connection).toBe('ONLINE');
    expect(parsed.heartbeatIntervalSec).toBe(20);
    expect(parsed.workspaceStatus).toBe('READY');
    expect(parsed.activationState).toBe('PENDING');
    expect(parsed.deadline).toBeNull();
  });

  it('maps an activated status with its authoritative deadline', () => {
    const parsed = sessionLifecycleStatusSchema.parse(
      sessionLifecycleStatusFromWire({
        ...base,
        activation_state: 'ACTIVE',
        activated_at: '2026-11-02T13:01:00Z',
        activation_deadline: '2026-11-02T13:31:00Z',
        deadline: '2026-11-02T13:31:00Z',
      }),
    );
    expect(parsed.activationState).toBe('ACTIVE');
    expect(parsed.activatedAt).toBe('2026-11-02T13:01:00Z');
    expect(parsed.deadline).toBe('2026-11-02T13:31:00Z');
  });

  it('keeps a missing activation capability unknown rather than true or false', () => {
    const without = { ...base } as Record<string, unknown>;
    for (const key of [
      'activation_supported',
      'activation_required',
      'activation_state',
      'activated_at',
      'activation_deadline',
      'cleanup_state',
    ]) {
      Reflect.deleteProperty(without, key);
    }
    const parsed = sessionLifecycleStatusSchema.parse(sessionLifecycleStatusFromWire(without));
    expect(parsed.activationSupported).toBeUndefined();
    expect(parsed.activationRequired).toBeUndefined();
    expect(parsed.activationState).toBeUndefined();
    expect(parsed.activatedAt).toBeUndefined();
    expect(parsed.cleanupState).toBeUndefined();
  });

  it('maps a technical abort readable with a revoked session', () => {
    const parsed = sessionLifecycleStatusSchema.parse(
      sessionLifecycleStatusFromWire({
        ...base,
        session_state: 'REVOKED',
        connection: 'OFFLINE',
        activation_state: 'ABORTED',
        technical_aborted_at: '2026-11-02T13:05:00Z',
        technical_abort_reason: 'PREPARATION_TIMEOUT',
        cleanup_state: 'PENDING',
        cleanup_reason: 'CLEANUP_RETRY_PENDING',
      }),
    );
    expect(parsed.sessionState).toBe('REVOKED');
    expect(parsed.activationState).toBe('ABORTED');
    expect(parsed.technicalAbortReason).toBe('PREPARATION_TIMEOUT');
    expect(parsed.cleanupState).toBe('PENDING');
  });

  it('maps accepts_late_delivery of the lifecycle status', () => {
    const parsed = sessionLifecycleStatusSchema.parse(
      sessionLifecycleStatusFromWire({ ...base, accepts_late_delivery: true }),
    );
    expect(parsed.acceptsLateDelivery).toBe(true);
  });

  it('an old server without accepts_late_delivery still parses and leaves it unknown', () => {
    const parsed = sessionLifecycleStatusSchema.parse(sessionLifecycleStatusFromWire(base));
    expect(parsed.acceptsLateDelivery).toBeUndefined();
  });
});

describe('component descriptors on the wire (display_name, technology_id, framework, api)', () => {
  const digest = `sha256:${'c'.repeat(64)}`;
  const wire = {
    schema_version: 2,
    toolchains: [
      {
        alias: 'api-alumnos',
        image: `maven@${digest}`,
        workdir: '/workspace/api-alumnos',
        kinds: ['BUILD', 'RUN', 'TEST'],
        limits: { cpus: 1, memory_mb: 1024, timeout_sec: 600, pids: 512 },
        runner_profile: 'maven',
        component: { function: 'BACKEND', mode: 'HTTP_SERVICE' },
        display_name: 'API de alumnos',
        technology_id: 'java',
        framework: 'spring-boot',
        api: { openapi_path: '/v3/api-docs', base_path: '/' },
      },
    ],
    services: [],
    ports: [
      {
        name: 'api-alumnos',
        container_port: 8080,
        host_port: 18080,
        protocol: 'tcp',
        toolchain: 'api-alumnos',
      },
    ],
    network: { egress: 'ALLOWLIST', hosts: [] },
  };

  it('reads the snake_case descriptors into the camelCase model and parses them', () => {
    const parsed = parseStack(stackFromWire(wire));
    expect(parsed.ok).toBe(true);
    if (!parsed.ok) return;
    const read = parsed.value.toolchains[0];
    expect(read?.displayName).toBe('API de alumnos');
    expect(read?.technologyId).toBe('java');
    expect(read?.framework).toBe('spring-boot');
    expect(read?.api).toEqual({ openapiPath: '/v3/api-docs', basePath: '/' });
  });

  it('writes them back in snake_case and leaves a stack without them untouched', () => {
    const parsed = parseStack(stackFromWire(wire));
    if (!parsed.ok) throw new Error('the fixture must parse');
    const back = stackToWire(parsed.value) as { toolchains: Record<string, unknown>[] };
    expect(back.toolchains[0]).toMatchObject({
      display_name: 'API de alumnos',
      technology_id: 'java',
      framework: 'spring-boot',
      api: { openapi_path: '/v3/api-docs', base_path: '/' },
    });
    const [first, ...others] = wire.toolchains;
    const bare = {
      ...wire,
      toolchains: [
        {
          alias: first?.alias,
          image: first?.image,
          workdir: first?.workdir,
          kinds: first?.kinds,
          limits: first?.limits,
          runner_profile: first?.runner_profile,
          component: first?.component,
        },
        ...others,
      ],
    };
    const parsedBare = parseStack(stackFromWire(bare));
    if (!parsedBare.ok) throw new Error('the bare fixture must parse');
    const bareBack = stackToWire(parsedBare.value) as { toolchains: Record<string, unknown>[] };
    for (const key of ['display_name', 'technology_id', 'framework', 'api']) {
      expect(bareBack.toolchains[0]).not.toHaveProperty(key);
    }
  });
});
