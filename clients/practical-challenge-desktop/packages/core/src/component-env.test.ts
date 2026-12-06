import { parseStack, type Stack, type Toolchain } from '@tpi/contracts';
import { describe, expect, it } from 'vitest';
import { componentRunEnvOf } from './component-env';

const DIGEST = `sha256:${'d'.repeat(64)}`;
const limits = { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 };
const SAFE_ENV_KEY = /^[A-Za-z_][A-Za-z0-9_]*$/;

const component = (
  alias: string,
  role: 'BACKEND' | 'FRONTEND',
  mode: string,
  extra: object = {},
): object => ({
  alias,
  image: `${role === 'FRONTEND' ? 'node' : 'maven'}@${DIGEST}`,
  workdir: `/workspace/components/${alias}`,
  kinds: ['RUN'],
  runnerProfile: role === 'FRONTEND' ? 'node' : 'maven',
  component: { function: role, mode },
  limits,
  ...extra,
});

const port = (alias: string, containerPort: number): object => ({
  name: alias,
  containerPort,
  hostPort: 10_000 + containerPort,
  protocol: 'tcp',
  toolchain: alias,
});

const backend = (alias: string, extra: object = {}): object =>
  component(alias, 'BACKEND', 'HTTP_SERVICE', extra);
const web = (extra: object = {}): object =>
  component('web', 'FRONTEND', 'BROWSER_DEV_SERVER', extra);

const v2 = (toolchains: object[], ports: object[]): Stack => {
  const parsed = parseStack({ schemaVersion: 2, toolchains, ports });
  if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
  return parsed.value;
};

const toolchainOf = (stack: Stack, alias: string): Toolchain => {
  const found = stack.toolchains.find((toolchain) => toolchain.alias === alias);
  if (found === undefined) throw new Error(`no toolchain ${alias}`);
  return found;
};

const envOf = (stack: Stack, alias = 'web', kind: 'RUN' | 'BUILD' | 'TEST' = 'RUN') =>
  componentRunEnvOf(stack, toolchainOf(stack, alias), kind);

describe('componentRunEnvOf', () => {
  it('points a frontend at its only backend', () => {
    const stack = v2([backend('api'), web()], [port('api', 8080), port('web', 4200)]);
    expect(envOf(stack)).toEqual({
      TPI_SERVICE_API_URL: 'http://api:8080',
      TPI_API_TARGET: 'http://api:8080',
    });
  });

  it('serves the prod shape: api and web with no depends_on', () => {
    const stack = v2([backend('api'), web()], [port('api', 5000), port('web', 4200)]);
    expect(envOf(stack).TPI_API_TARGET).toBe('http://api:5000');
  });

  it('with several backends and no depends_on exposes every URL and picks no target', () => {
    const stack = v2(
      [backend('api'), backend('billing'), web()],
      [port('api', 8080), port('billing', 9090), port('web', 4200)],
    );
    expect(envOf(stack)).toEqual({
      TPI_SERVICE_API_URL: 'http://api:8080',
      TPI_SERVICE_BILLING_URL: 'http://billing:9090',
    });
  });

  it('with several backends picks the one it depends on', () => {
    const stack = v2(
      [backend('api'), backend('billing'), web({ dependsOn: [{ componentId: 'billing' }] })],
      [port('api', 8080), port('billing', 9090), port('web', 4200)],
    );
    const env = envOf(stack);
    expect(env.TPI_API_TARGET).toBe('http://billing:9090');
    expect(env.TPI_SERVICE_API_URL).toBe('http://api:8080');
  });

  it('with several backends and several dependencies picks no target', () => {
    const stack = v2(
      [
        backend('api'),
        backend('billing'),
        web({ dependsOn: [{ componentId: 'api' }, { componentId: 'billing' }] }),
      ],
      [port('api', 8080), port('billing', 9090), port('web', 4200)],
    );
    expect(envOf(stack).TPI_API_TARGET).toBeUndefined();
  });

  it('does not fall back to the only backend when the dependency names another HTTP service', () => {
    const stack = v2(
      [backend('api'), backend('billing'), web({ dependsOn: [{ componentId: 'api' }] })],
      [port('api', 8080), port('billing', 9090), port('web', 4200)],
    );
    expect(envOf(stack).TPI_API_TARGET).toBe('http://api:8080');
  });

  it('emits nothing without a backend', () => {
    const stack = v2([web()], [port('web', 4200)]);
    expect(envOf(stack)).toEqual({});
  });

  it('ignores a CONSOLE component: it is not an HTTP service', () => {
    const stack = v2([component('job', 'BACKEND', 'CONSOLE'), web()], [port('web', 4200)]);
    expect(envOf(stack)).toEqual({});
  });

  it('maps a hyphenated id to a valid underscore variable name', () => {
    const stack = v2([backend('api-b'), web()], [port('api-b', 8081), port('web', 4200)]);
    const env = envOf(stack);
    expect(env.TPI_SERVICE_API_B_URL).toBe('http://api-b:8081');
    expect(Object.keys(env).every((key) => SAFE_ENV_KEY.test(key))).toBe(true);
  });

  it('gives nothing to BUILD and TEST runs', () => {
    const stack = v2([backend('api'), web()], [port('api', 8080), port('web', 4200)]);
    expect(envOf(stack, 'web', 'BUILD')).toEqual({});
    expect(envOf(stack, 'web', 'TEST')).toEqual({});
  });

  it('gives nothing to a backend run', () => {
    const stack = v2([backend('api'), web()], [port('api', 8080), port('web', 4200)]);
    expect(envOf(stack, 'api')).toEqual({});
  });

  it('gives nothing to a v1 stack', () => {
    const parsed = parseStack({
      schemaVersion: 1,
      toolchains: [
        {
          alias: 'node',
          image: `node@${DIGEST}`,
          workdir: '/workspace',
          kinds: ['RUN'],
          limits,
        },
      ],
      ports: [port('node', 4200)],
    });
    if (!parsed.ok) throw new Error(JSON.stringify(parsed.error));
    const stack = parsed.value;
    expect(componentRunEnvOf(stack, toolchainOf(stack, 'node'), 'RUN')).toEqual({});
  });
});
