import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  CONTAINER_NETWORK_MODES,
  bakedContainerBuild,
  demoBackendRelay,
  flavourPolicy,
  needsEditorRelay,
  registersProtocolHandler,
  loadContainerEnvironment,
  parseContainerEnvironment,
  resolveRuntimeFlavour,
  bakedExecutionRuntime,
  resolveExecutionRuntime,
  type ContainerBuild,
} from './runtime-flavour';

const DEMO_FILE = {
  environment: 'demo-local',
  demo: true,
  placeholder: false,
  apiGatewayUrl: 'http://127.0.0.1:8089/',
  webAppUrl: 'http://localhost:4200',
  challengeApiBasePath: '/api/practical-challenge',
  downloadPageUrl: 'http://localhost:4200/download',
};

const REAL_FILE = {
  environment: 'staging',
  demo: false,
  placeholder: false,
  apiGatewayUrl: 'https://gw.example.org',
  webAppUrl: 'https://web.example.org',
  challengeApiBasePath: '/api/practical-challenge',
};

const DEMO_BUILD: ContainerBuild = {
  environment: 'demo-local',
  demo: true,
  apiGatewayUrl: 'http://127.0.0.1:8089',
  webAppUrl: 'http://localhost:4200',
  challengeApiBasePath: '/api/practical-challenge',
};

const REAL_BUILD: ContainerBuild = { ...DEMO_BUILD, ...REAL_FILE, demo: false };

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('parseContainerEnvironment', () => {
  it('accepts a demo environment with plain http to loopback and strips trailing slashes', () => {
    expect(parseContainerEnvironment(DEMO_FILE)).toEqual({ ok: true, value: DEMO_BUILD });
  });

  it('accepts a real environment over https', () => {
    expect(parseContainerEnvironment(REAL_FILE)).toEqual({
      ok: true,
      value: {
        environment: 'staging',
        demo: false,
        apiGatewayUrl: 'https://gw.example.org',
        webAppUrl: 'https://web.example.org',
        challengeApiBasePath: '/api/practical-challenge',
      },
    });
  });

  it('refuses plain http outside a demo environment, and to a non-loopback host even in a demo', () => {
    const real = parseContainerEnvironment({
      ...REAL_FILE,
      apiGatewayUrl: 'http://127.0.0.1:8089',
    });
    expect(real.ok).toBe(false);
    expect(real.ok ? [] : real.errors).toEqual([
      expect.stringMatching(/^apiGatewayUrl: must use https/),
    ]);
    const demo = parseContainerEnvironment({ ...DEMO_FILE, webAppUrl: 'http://web.example.org' });
    expect(demo.ok ? [] : demo.errors).toEqual([
      expect.stringMatching(/^webAppUrl: must use https/),
    ]);
  });

  it('refuses an environment that still holds placeholder values', () => {
    const result = parseContainerEnvironment({
      ...REAL_FILE,
      environment: 'production',
      placeholder: true,
      apiGatewayUrl: 'https://TO-BE-FILLED.invalid',
    });
    expect(result.ok ? [] : result.errors).toContainEqual(
      expect.stringMatching(/placeholder values/),
    );
  });

  it('reports every problem at once, unknown keys included', () => {
    const result = parseContainerEnvironment({
      environment: '',
      demo: 'yes',
      placeholder: false,
      apiGatewayUrl: 'not a url',
      webAppUrl: 'https://user:pw@web.example.org',
      challengeApiBasePath: 'api',
      extra: 1,
    });
    expect(result.ok ? [] : result.errors).toEqual([
      'extra is not a known key',
      'environment: is required',
      'demo: must be true or false',
      'apiGatewayUrl: must be an absolute https URL',
      'webAppUrl: must not embed credentials',
      'challengeApiBasePath: must be a path that starts with / (for example /api/x)',
    ]);
  });

  it('refuses something that is not an object', () => {
    expect(parseContainerEnvironment(null)).toEqual({
      ok: false,
      errors: ['the environment file must contain a JSON object'],
    });
    expect(parseContainerEnvironment([])).toMatchObject({ ok: false });
  });
});

describe('loadContainerEnvironment', () => {
  it('reads <dir>/<name>.json and validates it', () => {
    const read = vi.fn(() => JSON.stringify(DEMO_FILE));
    expect(loadContainerEnvironment('demo-local', '/envs', read)).toEqual(DEMO_BUILD);
    expect(read).toHaveBeenCalledWith('/envs/demo-local.json');
  });

  it('refuses a name that could leave the directory, without reading anything', () => {
    const read = vi.fn(() => '{}');
    for (const name of ['', '../secrets', 'a/b', 'Demo', 'demo.local']) {
      expect(() => loadContainerEnvironment(name, '/envs', read)).toThrow(/TPI_ENV/);
    }
    expect(read).not.toHaveBeenCalled();
  });

  it('names the file when it is missing, not JSON, or invalid', () => {
    expect(() =>
      loadContainerEnvironment('nope', '/envs', () => {
        throw new Error('ENOENT');
      }),
    ).toThrow(/nope\.json.*could not be read/);
    expect(() => loadContainerEnvironment('bad', '/envs', () => '{')).toThrow(
      /bad\.json.*not valid JSON/,
    );
    expect(() =>
      loadContainerEnvironment('production', '/envs', () =>
        JSON.stringify({ ...REAL_FILE, placeholder: true }),
      ),
    ).toThrow(/production\.json.*placeholder values/);
  });

  it('loads the committed demo and production environments (neither is a placeholder)', () => {
    const dir = fileURLToPath(new URL('../../packaging/environments', import.meta.url));
    const read = (file: string): string => readFileSync(file, 'utf8');
    expect(loadContainerEnvironment('demo-local', dir, read)).toEqual(DEMO_BUILD);
    expect(loadContainerEnvironment('production', dir, read)).toEqual({
      environment: 'production',
      demo: false,
      apiGatewayUrl: 'https://aulaquest.marketplace-utn.tech',
      webAppUrl: 'https://aulaquest.marketplace-utn.tech',
      challengeApiBasePath: '/api/practical-challenge',
    });
  });

  it('refuses an environment whose name does not match the file', () => {
    expect(() =>
      loadContainerEnvironment('demo-local', '/envs', () =>
        JSON.stringify({ ...DEMO_FILE, environment: 'staging' }),
      ),
    ).toThrow(/says it is "staging"/);
  });
});

describe('bakedContainerBuild', () => {
  it('is undefined when the bundle is not a container build (constant missing or null)', () => {
    expect(bakedContainerBuild()).toBeUndefined();
    vi.stubGlobal('__TPI_CONTAINER_BUILD__', null);
    expect(bakedContainerBuild()).toBeUndefined();
  });

  it('parses the inlined constant, and reports a malformed one instead of ignoring it', () => {
    vi.stubGlobal('__TPI_CONTAINER_BUILD__', DEMO_FILE);
    expect(bakedContainerBuild()).toEqual({ ok: true, value: DEMO_BUILD });
    vi.stubGlobal('__TPI_CONTAINER_BUILD__', { ...DEMO_FILE, apiGatewayUrl: 'ftp://x' });
    expect(bakedContainerBuild()).toMatchObject({ ok: false });
  });
});

describe('resolveRuntimeFlavour', () => {
  const base = {
    appIsPackaged: false,
    devBuild: false,
    container: undefined,
    envRuntime: undefined,
  };

  it('keeps the existing flavours of a build that is not a container build', () => {
    expect(resolveRuntimeFlavour({ ...base, devBuild: true })).toEqual({
      ok: true,
      value: { flavour: 'development', warnings: [] },
    });
    expect(resolveRuntimeFlavour(base)).toEqual({
      ok: true,
      value: { flavour: 'packaged', warnings: [] },
    });
    expect(resolveRuntimeFlavour({ ...base, appIsPackaged: true, devBuild: true })).toMatchObject({
      ok: true,
      value: { flavour: 'packaged' },
    });
  });

  it('takes the container flavour from the BUILD marker, demo or not', () => {
    const container = { ok: true as const, value: REAL_BUILD };
    expect(resolveRuntimeFlavour({ ...base, container, envRuntime: 'container' })).toEqual({
      ok: true,
      value: { flavour: 'container', container: REAL_BUILD, warnings: [] },
    });
    expect(
      resolveRuntimeFlavour({
        ...base,
        container: { ok: true, value: DEMO_BUILD },
        envRuntime: 'container',
      }),
    ).toEqual({
      ok: true,
      value: { flavour: 'container-demo', container: DEMO_BUILD, warnings: [] },
    });
  });

  it('ignores and reports a TPI_RUNTIME that disagrees with a container build', () => {
    const container = { ok: true as const, value: REAL_BUILD };
    for (const envRuntime of [undefined, '', 'development']) {
      const result = resolveRuntimeFlavour({ ...base, container, envRuntime });
      expect(result).toMatchObject({ ok: true, value: { flavour: 'container' } });
      expect(result.ok ? result.value.warnings : []).toEqual([
        expect.stringMatching(/TPI_RUNTIME.*container build.*ignored/),
      ]);
    }
  });

  it('refuses TPI_RUNTIME=container on a build that is not a container build', () => {
    const result = resolveRuntimeFlavour({ ...base, devBuild: true, envRuntime: 'container' });
    expect(result).toMatchObject({ ok: false });
    expect(result.ok ? '' : result.error).toMatch(/not a container build/);
  });

  it('ignores and reports any other TPI_RUNTIME on a build that is not a container build', () => {
    const result = resolveRuntimeFlavour({ ...base, envRuntime: 'something' });
    expect(result).toEqual({
      ok: true,
      value: { flavour: 'packaged', warnings: [expect.stringMatching(/TPI_RUNTIME.*ignored/)] },
    });
  });

  it('refuses a container build with an invalid baked configuration or a development bundle', () => {
    const invalid = resolveRuntimeFlavour({
      ...base,
      container: { ok: false, errors: ['apiGatewayUrl: is required'] },
    });
    expect(invalid.ok ? '' : invalid.error).toMatch(/apiGatewayUrl: is required/);
    const dev = resolveRuntimeFlavour({
      ...base,
      devBuild: true,
      container: { ok: true, value: REAL_BUILD },
    });
    expect(dev.ok ? '' : dev.error).toMatch(/development build/);
  });
});

describe('registersProtocolHandler', () => {
  it('registers the tpi-assessment:// handler only for a resolved desktop flavour', () => {
    for (const devBuild of [true, false]) {
      expect(
        registersProtocolHandler(
          resolveRuntimeFlavour({
            appIsPackaged: !devBuild,
            devBuild,
            container: undefined,
            envRuntime: undefined,
          }),
        ),
      ).toBe(true);
    }
  });

  it('never registers it in a container flavour', () => {
    const container = parseContainerEnvironment(DEMO_FILE);
    expect(
      registersProtocolHandler(
        resolveRuntimeFlavour({
          appIsPackaged: true,
          devBuild: false,
          container,
          envRuntime: 'container',
        }),
      ),
    ).toBe(false);
  });

  it('never registers it when the flavour was refused (the fallback policy is the desktop one)', () => {
    const refused = resolveRuntimeFlavour({
      appIsPackaged: true,
      devBuild: false,
      container: undefined,
      envRuntime: 'container',
    });
    expect(refused.ok).toBe(false);
    expect(registersProtocolHandler(refused)).toBe(false);
  });
});

describe('flavourPolicy', () => {
  it('opens every development path only in the development flavour', () => {
    expect(flavourPolicy('development')).toEqual({
      flavour: 'development',
      productionRules: false,
      developmentAffordances: true,
      imageSource: 'local-build',
      demoLabel: false,
      bakedConfig: false,
    });
  });

  it('applies the production rules to a packaged and to a container build', () => {
    for (const flavour of ['packaged', 'container'] as const) {
      expect(flavourPolicy(flavour)).toMatchObject({
        productionRules: true,
        developmentAffordances: false,
        imageSource: 'lock',
        demoLabel: false,
      });
    }
    expect(flavourPolicy('container').bakedConfig).toBe(true);
    expect(flavourPolicy('packaged').bakedConfig).toBe(false);
  });

  it('lets the container demo use the fixture and a loopback mock, never builds, and labels it', () => {
    expect(flavourPolicy('container-demo')).toEqual({
      flavour: 'container-demo',
      productionRules: false,
      developmentAffordances: false,
      imageSource: 'local-present',
      demoLabel: true,
      bakedConfig: true,
    });
  });
});

describe('needsEditorRelay', () => {
  it('relays the editor port unless the app shares the host network', () => {
    expect(needsEditorRelay('host')).toBe(false);
    expect(needsEditorRelay('bridge')).toBe(true);
    expect(needsEditorRelay('default')).toBe(true);
    expect(needsEditorRelay('my-network')).toBe(true);
    expect(needsEditorRelay(undefined)).toBe(true);
  });

  it('accepts the default bridge (also as Docker before v26 reports it) and host networks only', () => {
    expect(CONTAINER_NETWORK_MODES).toEqual(['bridge', 'default', 'host']);
  });
});

describe('demoBackendRelay', () => {
  it('relays the loopback port of a container demo backend to the Docker host', () => {
    expect(demoBackendRelay('container-demo', 'http://127.0.0.1:8089')).toEqual({
      listenPort: 8089,
      targetHost: 'host.docker.internal',
      targetPort: 8089,
    });
    expect(demoBackendRelay('container-demo', 'http://localhost')).toEqual({
      listenPort: 80,
      targetHost: 'host.docker.internal',
      targetPort: 80,
    });
  });

  it('relays nothing for a real backend or outside the container demo', () => {
    expect(demoBackendRelay('container-demo', 'https://gw.example.org')).toBeUndefined();
    expect(demoBackendRelay('container', 'http://127.0.0.1:8089')).toBeUndefined();
    expect(demoBackendRelay('development', 'http://127.0.0.1:8089')).toBeUndefined();
    expect(demoBackendRelay('container-demo', 'not a url')).toBeUndefined();
  });
});

describe('resolveExecutionRuntime (DSK-035: build-fixed runtime)', () => {
  it('defaults to docker when __TPI_RUNTIME__ is not inlined', () => {
    expect(bakedExecutionRuntime()).toBe('docker');
  });

  it('honors inlined __TPI_RUNTIME__ constant', () => {
    vi.stubGlobal('__TPI_RUNTIME__', 'vm');
    expect(bakedExecutionRuntime()).toBe('vm');

    vi.stubGlobal('__TPI_RUNTIME__', 'docker');
    expect(bakedExecutionRuntime()).toBe('docker');
  });

  it('DSK-035: ignores environment in packaged VM builds even when student sets TPI_RUNTIME=docker', () => {
    const resolution = resolveExecutionRuntime({
      appIsPackaged: true,
      bakedRuntime: 'vm',
      envRuntime: 'docker',
    });
    expect(resolution.runtime).toBe('vm');
    expect(resolution.warnings).toEqual([
      expect.stringMatching(/TPI_RUNTIME is "docker".*packaged builds strictly use.*"vm"/),
    ]);
  });

  it('DSK-035: ignores environment in packaged Docker builds even when TPI_RUNTIME=vm', () => {
    const resolution = resolveExecutionRuntime({
      appIsPackaged: true,
      bakedRuntime: 'docker',
      envRuntime: 'vm',
    });
    expect(resolution.runtime).toBe('docker');
    expect(resolution.warnings).toEqual([
      expect.stringMatching(/TPI_RUNTIME is "vm".*packaged builds strictly use.*"docker"/),
    ]);
  });

  it('produces no warning when environment matches baked runtime or is empty', () => {
    expect(
      resolveExecutionRuntime({
        appIsPackaged: true,
        bakedRuntime: 'vm',
        envRuntime: 'vm',
      }),
    ).toEqual({ runtime: 'vm', warnings: [] });

    expect(
      resolveExecutionRuntime({
        appIsPackaged: true,
        bakedRuntime: 'docker',
        envRuntime: undefined,
      }),
    ).toEqual({ runtime: 'docker', warnings: [] });
  });

  it('build-fixed runtime cannot be overridden by environment even in unpackaged development', () => {
    const resolution = resolveExecutionRuntime({
      appIsPackaged: false,
      bakedRuntime: 'vm',
      envRuntime: 'docker',
    });
    expect(resolution.runtime).toBe('vm');
    expect(resolution.warnings).toEqual([
      expect.stringMatching(/TPI_RUNTIME="docker".*does not override build-fixed runtime "vm"/),
    ]);
  });
});
