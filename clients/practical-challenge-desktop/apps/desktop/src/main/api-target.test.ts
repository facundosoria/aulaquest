import { describe, expect, it } from 'vitest';
import type { Stack } from '@tpi/contracts';
import { backendsOf, resolveApiAssociation } from './api-target';

const MAVEN = 'maven@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320';
const NODE = 'node@sha256:0e5f906573693feaa1e21057ebdcfdb5bd5021f050b2dc7c9deceb629c7da2a8';
const DOTNET = 'mcr.microsoft.com/dotnet/sdk@sha256:' + 'a'.repeat(64);

const stack = (toolchains: unknown[], ports: unknown[] = [], schemaVersion: 1 | 2 = 1): Stack =>
  ({ schemaVersion, toolchains, ports }) as unknown as Stack;

const v1 = (alias: string, image: string) => ({ alias, image, workdir: `/workspace/${alias}` });
const v2 = (
  alias: string,
  image: string,
  fn: string,
  mode: string,
  extra: Record<string, unknown> = {},
) => ({
  alias,
  image,
  workdir: `/workspace/${alias}`,
  component: { function: fn, mode },
  ...extra,
});
const port = (toolchain: string, containerPort = 8080, preview?: boolean) => ({
  name: toolchain,
  containerPort,
  protocol: 'tcp',
  toolchain,
  ...(preview === undefined ? {} : { preview }),
});

/** El valor, o un fallo claro del test si no está: sin aserciones no nulas. */
function need<T>(value: T | undefined): T {
  if (value === undefined) throw new Error('expected a value');
  return value;
}

const languageOfOnly = (input: Stack): string | undefined => {
  const association = resolveApiAssociation(input, 's-1', 'a-1');
  return association === undefined ? undefined : backendsOf(association)[0]?.language;
};

describe('resolveApiAssociation: which challenges get the API tab', () => {
  it.each([
    ['Java alone (v1)', stack([v1('maven', MAVEN)]), 'java'],
    [
      'Java + JS front (v1)',
      stack([v1('maven', MAVEN), v1('node', NODE)], [port('node', 4200)]),
      'java',
    ],
    ['C# alone (v1)', stack([v1('dotnet', DOTNET)]), 'csharp'],
    [
      'C# + front (v1)',
      stack([v1('dotnet', DOTNET), v1('node', NODE)], [port('node', 4200)]),
      'csharp',
    ],
    [
      'Spring Boot (v2 HTTP_SERVICE)',
      stack([v2('api', MAVEN, 'BACKEND', 'HTTP_SERVICE')], [port('api')], 2),
      'java',
    ],
    [
      'ASP.NET (v2 HTTP_SERVICE)',
      stack([v2('api', DOTNET, 'BACKEND', 'HTTP_SERVICE')], [port('api')], 2),
      'csharp',
    ],
    [
      'Java console component (v2 CONSOLE)',
      stack([v2('app', MAVEN, 'BACKEND', 'CONSOLE')], [], 2),
      'java',
    ],
    [
      'a Node backend (v2 HTTP_SERVICE)',
      stack(
        [v2('api', NODE, 'BACKEND', 'HTTP_SERVICE', { runnerProfile: 'node' })],
        [port('api', 3000)],
        2,
      ),
      'node',
    ],
    [
      'a Node console backend (v2 CONSOLE)',
      stack([v2('app', NODE, 'BACKEND', 'CONSOLE', { runnerProfile: 'node' })], [], 2),
      'node',
    ],
  ] as const)('offers the tab for %s', (_name, input, language) => {
    expect(languageOfOnly(input)).toBe(language);
  });

  it.each([
    ['JavaScript alone (v1)', stack([v1('node', NODE)])],
    ['TypeScript alone (v1)', stack([v1('node', NODE)], [port('node', 5173)])],
    [
      'front only (v2)',
      stack([v2('web', NODE, 'FRONTEND', 'BROWSER_DEV_SERVER')], [port('web', 4200)], 2),
    ],
    ['SQL (no toolchain)', stack([])],
  ] as const)('does not offer the tab for %s', (_name, input) => {
    expect(resolveApiAssociation(input, 's-1')).toBeUndefined();
  });
});

describe('resolveApiAssociation: where the backend is', () => {
  it('v2: declares the HTTP_SERVICE alias and port, and derives the network from the session', () => {
    const result = resolveApiAssociation(
      stack([v2('api', MAVEN, 'BACKEND', 'HTTP_SERVICE')], [port('api', 8080)], 2),
      's-1',
      'a-1',
    );
    expect(result?.sessionId).toBe('s-1');
    expect(result?.attemptKey).toBe('a-1');
    expect(result?.internalNetwork).toMatch(/s-1/);
    expect(backendsOf(need(result))[0]?.declared).toEqual({ host: 'api', port: 8080 });
  });

  it('v2: prefers the preview-flagged port and matches the alias case-insensitively', () => {
    const result = resolveApiAssociation(
      stack(
        [v2('Api', MAVEN, 'BACKEND', 'HTTP_SERVICE')],
        [port('api', 9090), port('API', 8080, true)],
        2,
      ),
      's',
    );
    expect(backendsOf(need(result))[0]?.declared).toEqual({ host: 'Api', port: 8080 });
  });

  it('v1 and console components declare nothing: the destination comes from the listeners', () => {
    expect(
      backendsOf(need(resolveApiAssociation(stack([v1('maven', MAVEN)]), 's')))[0]?.declared,
    ).toBeUndefined();
    const consoleStack = stack([v2('app', MAVEN, 'BACKEND', 'CONSOLE')], [], 2);
    expect(backendsOf(need(resolveApiAssociation(consoleStack, 's')))[0]?.declared).toBeUndefined();
  });

  it('excludes the ports of the other components (the front dev server)', () => {
    const result = resolveApiAssociation(
      stack(
        [
          v2('api', MAVEN, 'BACKEND', 'HTTP_SERVICE'),
          v2('web', NODE, 'FRONTEND', 'BROWSER_DEV_SERVER'),
        ],
        [port('api', 8080, true), port('web', 4200)],
        2,
      ),
      's',
    );
    expect(backendsOf(need(result))[0]?.excludedPorts).toEqual([4200]);
    expect(backendsOf(need(result))[0]?.declared).toEqual({ host: 'api', port: 8080 });
  });

  it('recognises the backend image and workdir so its container can be found among the session ones', () => {
    const result = resolveApiAssociation(stack([v1('maven', MAVEN)]), 's');
    expect(backendsOf(need(result))[0]?.image).toBe(MAVEN);
    expect(backendsOf(need(result))[0]?.workdir).toBe('/workspace/maven');
  });
});

describe('resolveApiAssociation: a challenge with several components', () => {
  const multi = stack(
    [
      v2('api-java', MAVEN, 'BACKEND', 'HTTP_SERVICE', {
        displayName: 'API de alumnos',
        technologyId: 'java',
        framework: 'spring-boot',
        api: { openapiPath: '/v3/api-docs' },
      }),
      v2('api-dotnet', DOTNET, 'BACKEND', 'HTTP_SERVICE', { runnerProfile: 'dotnet' }),
      v2('web', NODE, 'FRONTEND', 'BROWSER_DEV_SERVER'),
    ],
    [port('api-java', 8080, true), port('api-dotnet', 8081, true), port('web', 4200)],
    2,
  );

  it('lists every backend as its own destination, each with its own language and port', () => {
    const result = need(resolveApiAssociation(multi, 's'));
    const [java, dotnet] = backendsOf(result);
    expect(backendsOf(result)).toHaveLength(2);
    expect(java).toMatchObject({
      id: 'api-java',
      language: 'java',
      framework: 'spring-boot',
      declared: { host: 'api-java', port: 8080 },
      openapiPath: '/v3/api-docs',
    });
    expect(dotnet).toMatchObject({
      id: 'api-dotnet',
      language: 'csharp',
      declared: { host: 'api-dotnet', port: 8081 },
    });
  });

  it('never gives one backend the port of another: the second backend is reachable', () => {
    const [java, dotnet] = backendsOf(need(resolveApiAssociation(multi, 's')));
    expect(java?.declared?.port).not.toBe(dotnet?.declared?.port);
    expect(java?.excludedPorts).toEqual([8081, 4200]);
    expect(dotnet?.excludedPorts).toEqual([8080, 4200]);
  });

  it('names a component by its display name, and by its id when the contract sends none', () => {
    const [java, dotnet] = backendsOf(need(resolveApiAssociation(multi, 's')));
    expect(java?.name).toBe('API de alumnos');
    expect(dotnet?.name).toBe('api-dotnet');
  });

  it('lists the front as a component that is not a backend', () => {
    const result = need(resolveApiAssociation(multi, 's'));
    const web = result.targets.find((target) => target.id === 'web');
    expect(web).toMatchObject({ role: 'frontend', language: 'node' });
    expect(web?.declared).toBeUndefined();
    expect(backendsOf(result).map((target) => target.id)).toEqual(['api-java', 'api-dotnet']);
  });

  it('keeps the order of the composition', () => {
    expect(need(resolveApiAssociation(multi, 's')).targets.map((target) => target.id)).toEqual([
      'api-java',
      'api-dotnet',
      'web',
    ]);
  });

  it('lets the technology the contract declares decide the language over the runner profile', () => {
    const result = resolveApiAssociation(
      stack(
        [
          v2('svc', NODE, 'BACKEND', 'HTTP_SERVICE', {
            runnerProfile: 'node',
            technologyId: 'typescript',
          }),
        ],
        [port('svc', 3000)],
        2,
      ),
      's',
    );
    expect(backendsOf(need(result))[0]?.language).toBe('node');
  });
});
