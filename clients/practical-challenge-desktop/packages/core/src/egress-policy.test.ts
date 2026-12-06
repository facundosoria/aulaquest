import { parseStack } from '@tpi/contracts';
import { describe, expect, it } from 'vitest';
import {
  DEV_HOST_ALIAS,
  EGRESS_BASELINE_HOSTS,
  IDE_PROXY_LIMITS,
  deriveEgressPolicy,
  deriveIdeEgressPolicy,
  ideEgressWarning,
  mavenSettingsXml,
  proxyEnvironment,
  proxyPolicyFile,
} from './egress-policy';

function networkOf(input: unknown) {
  const parsed = parseStack({ schemaVersion: 1, network: input });
  if (!parsed.ok) throw new Error('bad fixture');
  return parsed.value.network;
}

describe('deriveEgressPolicy (RUN-015, CON-400)', () => {
  it('allows only the platform baseline by default', () => {
    const policy = deriveEgressPolicy(networkOf(undefined));
    expect(policy).toEqual({
      mode: 'ALLOWLIST',
      destinations: [
        { host: 'repo.maven.apache.org', ports: [80, 443] },
        { host: 'registry.npmjs.org', ports: [80, 443] },
      ],
    });
  });

  it('adds the hosts declared by the challenge to the baseline', () => {
    const policy = deriveEgressPolicy(
      networkOf({ egress: 'ALLOWLIST', hosts: ['api.example.org', 'Cdn.Example.org'] }),
    );
    expect(policy.mode === 'ALLOWLIST' && policy.destinations.map((d) => d.host)).toEqual([
      ...EGRESS_BASELINE_HOSTS,
      'api.example.org',
      'cdn.example.org',
    ]);
  });

  it('refuses IP-literal hosts even when the stack validator was bypassed', () => {
    expect(() => deriveEgressPolicy({ egress: 'ALLOWLIST', hosts: ['93.184.216.34'] })).toThrow(
      /IP literal/,
    );
    expect(() => deriveEgressPolicy({ egress: 'ALLOWLIST', hosts: ['::1'] })).toThrow(/IP literal/);
  });

  it('drops duplicates, including hosts that repeat a baseline registry', () => {
    const policy = deriveEgressPolicy(
      networkOf({
        egress: 'ALLOWLIST',
        hosts: ['REPO.maven.apache.org', 'a.example.org', 'a.example.org'],
      }),
    );
    expect(policy.mode === 'ALLOWLIST' && policy.destinations.map((d) => d.host)).toEqual([
      ...EGRESS_BASELINE_HOSTS,
      'a.example.org',
    ]);
  });

  it('never lets a stack opt into the private-address exception', () => {
    const policy = deriveEgressPolicy(
      networkOf({ egress: 'ALLOWLIST', hosts: [DEV_HOST_ALIAS, 'a.example.org'] }),
    );
    expect(JSON.stringify(policy)).not.toContain('allowPrivate');
  });

  it('gives NONE no hosts at all, whatever the stack lists', () => {
    expect(deriveEgressPolicy(networkOf({ egress: 'NONE', hosts: ['a.example.org'] }))).toEqual({
      mode: 'NONE',
    });
  });
});

describe('deriveIdeEgressPolicy (IDE-009)', () => {
  const dev = { developmentException: true } as const;
  const prod = { developmentException: false } as const;

  it('allows only the host and port of the backend', () => {
    expect(deriveIdeEgressPolicy({ apiGatewayUrl: 'https://API.Example.org', ...prod })).toEqual({
      mode: 'ALLOWLIST',
      destinations: [{ host: 'api.example.org', ports: [443] }],
    });
    expect(
      deriveIdeEgressPolicy({ apiGatewayUrl: 'https://api.example.org:8443/base', ...prod }),
    ).toEqual({
      mode: 'ALLOWLIST',
      destinations: [{ host: 'api.example.org', ports: [8443] }],
    });
    expect(deriveIdeEgressPolicy({ apiGatewayUrl: 'http://api.example.org', ...prod })).toEqual({
      mode: 'ALLOWLIST',
      destinations: [{ host: 'api.example.org', ports: [80] }],
    });
  });

  it('maps a loopback backend to the host alias only under the development exception', () => {
    for (const url of ['http://localhost:3000', 'http://127.0.0.1:3000', 'http://[::1]:3000']) {
      expect(deriveIdeEgressPolicy({ apiGatewayUrl: url, ...dev }), url).toEqual({
        mode: 'ALLOWLIST',
        destinations: [{ host: DEV_HOST_ALIAS, ports: [3000], allowPrivate: true }],
      });
      expect(deriveIdeEgressPolicy({ apiGatewayUrl: url, ...prod }), url).toEqual({
        mode: 'ALLOWLIST',
        destinations: [],
      });
    }
  });

  it('never grants the private exception to a public backend, even in development', () => {
    expect(
      JSON.stringify(deriveIdeEgressPolicy({ apiGatewayUrl: 'https://a.example.org', ...dev })),
    ).not.toContain('allowPrivate');
  });

  it('ends up with an empty allowlist when the backend cannot be allowed', () => {
    for (const apiGatewayUrl of [
      undefined,
      '',
      'not a url',
      'ftp://a.example.org',
      'https://93.184.216.34',
    ]) {
      expect(deriveIdeEgressPolicy({ apiGatewayUrl, ...dev }), String(apiGatewayUrl)).toEqual({
        mode: 'ALLOWLIST',
        destinations: [],
      });
    }
  });
});

describe('proxy configuration', () => {
  const proxy = { host: 'tpi-egress-s1', port: 3128 };

  it('writes the private exception into the policy file only where it was decided', () => {
    const policy = deriveIdeEgressPolicy({
      apiGatewayUrl: 'http://localhost:3000',
      developmentException: true,
    });
    if (policy.mode !== 'ALLOWLIST') throw new Error('expected an allowlist');
    expect(JSON.parse(proxyPolicyFile(policy))).toEqual({
      version: 2,
      destinations: [{ host: 'host.docker.internal', ports: [3000], allowPrivate: true }],
      listenPort: 3128,
    });
  });

  describe('ideEgressWarning (an allowlist that collapsed to nothing)', () => {
    it('is silent for a usable backend', () => {
      const policy = deriveIdeEgressPolicy({
        apiGatewayUrl: 'https://api.example.org',
        developmentException: false,
      });
      expect(ideEgressWarning(policy)).toBeUndefined();
    });

    it('explains an empty allowlist, whatever made it empty', () => {
      for (const input of [
        { apiGatewayUrl: undefined, developmentException: false },
        { apiGatewayUrl: 'not a url', developmentException: false },
        { apiGatewayUrl: 'http://10.1.2.3:3000', developmentException: false },
        // A loopback backend in a packaged build (no development exception) is dropped on purpose.
        { apiGatewayUrl: 'http://localhost:3000', developmentException: false },
      ]) {
        const warning = ideEgressWarning(deriveIdeEgressPolicy(input));
        expect(warning, JSON.stringify(input)).toMatch(/API_GATEWAY_URL/);
        expect(warning, JSON.stringify(input)).toMatch(/no puede llegar/i);
      }
    });

    it('never warns about the toolchain policies, which have their own rules', () => {
      expect(ideEgressWarning({ mode: 'NONE' })).toBeUndefined();
    });
  });

  it('adds the connection limits to the policy file only when the channel asks for them', () => {
    const policy = deriveIdeEgressPolicy({
      apiGatewayUrl: 'https://api.example.org',
      developmentException: false,
    });
    if (policy.mode !== 'ALLOWLIST') throw new Error('expected an allowlist');
    expect(JSON.parse(proxyPolicyFile(policy))).not.toHaveProperty('maxConnectionsPerSource');
    expect(JSON.parse(proxyPolicyFile(policy, IDE_PROXY_LIMITS))).toEqual({
      version: 2,
      destinations: [{ host: 'api.example.org', ports: [443] }],
      listenPort: 3128,
      maxConnectionsPerSource: 64,
      idleTimeoutMs: 60_000,
    });
  });

  it('renders the proxy policy file with exact hosts and their ports', () => {
    const policy = deriveEgressPolicy(networkOf({ egress: 'ALLOWLIST', hosts: ['a.example.org'] }));
    if (policy.mode !== 'ALLOWLIST') throw new Error('expected an allowlist');
    expect(JSON.parse(proxyPolicyFile(policy))).toEqual({
      version: 2,
      destinations: [
        { host: 'repo.maven.apache.org', ports: [80, 443] },
        { host: 'registry.npmjs.org', ports: [80, 443] },
        { host: 'a.example.org', ports: [80, 443] },
      ],
      listenPort: 3128,
    });
  });

  it('points the common tools at the proxy in both spellings', () => {
    const env = proxyEnvironment(proxy);
    for (const key of ['HTTP_PROXY', 'HTTPS_PROXY', 'http_proxy', 'https_proxy']) {
      expect(env[key]).toBe('http://tpi-egress-s1:3128');
    }
    expect(env['npm_config_proxy']).toBe('http://tpi-egress-s1:3128');
    expect(env['npm_config_https_proxy']).toBe('http://tpi-egress-s1:3128');
    expect(env['NO_PROXY']).toBe('localhost,127.0.0.1,::1');
    expect(env['no_proxy']).toBe('localhost,127.0.0.1,::1');
  });

  it('exempts extra hosts from the proxy in both spellings, keeping the loopback entries', () => {
    const env = proxyEnvironment(proxy, ['tpi-git-relay']);
    expect(env['NO_PROXY']).toBe('localhost,127.0.0.1,::1,tpi-git-relay');
    expect(env['no_proxy']).toBe('localhost,127.0.0.1,::1,tpi-git-relay');
    expect(env['HTTP_PROXY']).toBe('http://tpi-egress-s1:3128');
  });

  it('puts the proxy in a Maven settings file for http and https repositories', () => {
    const xml = mavenSettingsXml(proxy);
    expect(xml.match(/<proxy>/g)).toHaveLength(2);
    expect(xml).toContain('<protocol>http</protocol>');
    expect(xml).toContain('<protocol>https</protocol>');
    expect(xml).toContain('<host>tpi-egress-s1</host>');
    expect(xml).toContain('<port>3128</port>');
  });

  it('escapes the proxy host in the Maven settings', () => {
    expect(mavenSettingsXml({ host: 'a<b', port: 1 })).toContain('<host>a&lt;b</host>');
  });
});

describe('the IDE allowlist of a packaged app is the gateway host only (D2.5)', () => {
  const packaged = { developmentException: false } as const;

  it.each([
    'https://gateway.utn.example',
    'https://gateway.utn.example:8443/api',
    'http://gateway.utn.example',
  ])('has exactly one destination for %s, and it is the gateway', (apiGatewayUrl) => {
    const policy = deriveIdeEgressPolicy({ apiGatewayUrl, ...packaged });
    if (policy.mode !== 'ALLOWLIST') throw new Error('expected an allowlist');
    expect(policy.destinations).toHaveLength(1);
    expect(policy.destinations[0]?.host).toBe('gateway.utn.example');
    expect(policy.destinations[0]).not.toHaveProperty('allowPrivate');
  });

  it('never carries an AI vendor, the registries or a development alias', () => {
    const policy = deriveIdeEgressPolicy({
      apiGatewayUrl: 'https://gateway.utn.example',
      ...packaged,
    });
    const text = JSON.stringify(policy);
    for (const forbidden of [
      'github',
      'copilot',
      'openai',
      'anthropic',
      'openrouter',
      'npmjs',
      'maven',
      DEV_HOST_ALIAS,
    ]) {
      expect(text).not.toContain(forbidden);
    }
  });

  it('collapses to an empty allowlist, not to a wider one, when the gateway is a loopback address', () => {
    expect(deriveIdeEgressPolicy({ apiGatewayUrl: 'http://localhost:8080', ...packaged })).toEqual({
      mode: 'ALLOWLIST',
      destinations: [],
    });
  });

  it('has no input through which a policy, a stack or the student could add a host', () => {
    expect(
      deriveIdeEgressPolicy({
        apiGatewayUrl: 'https://gateway.utn.example',
        ...packaged,
        // @ts-expect-error extra hosts are not part of the input
        extraHosts: ['api.githubcopilot.com'],
      }),
    ).toEqual({
      mode: 'ALLOWLIST',
      destinations: [{ host: 'gateway.utn.example', ports: [443] }],
    });
  });
});
