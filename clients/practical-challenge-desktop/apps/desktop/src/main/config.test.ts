import { describe, expect, it } from 'vitest';
import { ConfigError, loadConfig, parseConfig } from './config';
import { packagedGatewayUrlForBuild } from './baked-gateway';

const MINIMAL = { API_GATEWAY_URL: 'https://gw.example.com', WEB_APP_URL: 'http://localhost:4200' };

describe('loadConfig', () => {
  it('loads a minimal valid environment with defaults', () => {
    expect(loadConfig(MINIMAL)).toEqual({
      apiGatewayUrl: 'https://gw.example.com',
      webAppUrl: 'http://localhost:4200',
      challengeApiBasePath: '/api/practical-challenge',
      nodeEnv: 'production',
      logLevel: 'info',
    });
  });

  it('strips trailing slashes and accepts explicit values', () => {
    const config = loadConfig({
      API_GATEWAY_URL: ' https://gw.example.com/// ',
      WEB_APP_URL: 'https://web.example.com/',
      NODE_ENV: 'development',
      LOG_LEVEL: 'debug',
    });
    expect(config).toEqual({
      apiGatewayUrl: 'https://gw.example.com',
      webAppUrl: 'https://web.example.com',
      challengeApiBasePath: '/api/practical-challenge',
      nodeEnv: 'development',
      logLevel: 'debug',
    });
  });

  it('fails fast when API_GATEWAY_URL is missing or blank', () => {
    expect(() => loadConfig({ WEB_APP_URL: 'http://localhost:4200' })).toThrow(ConfigError);
    expect(() => loadConfig({ ...MINIMAL, API_GATEWAY_URL: '  ' })).toThrow(
      'API_GATEWAY_URL: is required',
    );
  });

  it('fails fast when WEB_APP_URL is missing', () => {
    expect(() => loadConfig({ API_GATEWAY_URL: 'https://gw.example.com' })).toThrow(
      'WEB_APP_URL: is required',
    );
  });

  it.each(['not a url', 'ftp://host', 'http://user:pass@host', 'javascript:alert(1)'])(
    'rejects URL %j',
    (url) => {
      expect(parseConfig({ ...MINIMAL, API_GATEWAY_URL: url }).ok).toBe(false);
      expect(parseConfig({ ...MINIMAL, WEB_APP_URL: url }).ok).toBe(false);
    },
  );

  it('reports every invalid variable at once', () => {
    const result = parseConfig({ NODE_ENV: 'staging', LOG_LEVEL: 'loud' });
    expect(result.ok).toBe(false);
    if (!result.ok) {
      expect(result.error.map((i) => i.variable)).toEqual([
        'API_GATEWAY_URL',
        'WEB_APP_URL',
        'NODE_ENV',
        'LOG_LEVEL',
      ]);
    }
  });

  describe('transport security of API_GATEWAY_URL', () => {
    const http = (host: string) => ({ ...MINIMAL, API_GATEWAY_URL: `http://${host}` });

    it('requires https in production (the default) and says so', () => {
      expect(() => loadConfig(http('gw.example.com'))).toThrow(
        /API_GATEWAY_URL: must use https in production/,
      );
      expect(() => loadConfig({ ...http('localhost:3000'), NODE_ENV: 'production' })).toThrow(
        /must use https in production/,
      );
    });

    it('requires https whenever the app is packaged, whatever NODE_ENV says', () => {
      const env = { ...http('localhost:3000'), NODE_ENV: 'development' };
      const options = { packaged: true, bakedApiGatewayUrl: 'https://gw.example.com' };
      expect(loadConfig(env, options).apiGatewayUrl).toBe('https://gw.example.com');
      expect(loadConfig({ ...MINIMAL, NODE_ENV: 'development' }, options).apiGatewayUrl).toBe(
        'https://gw.example.com',
      );
    });

    it.each(['localhost:3000', '127.0.0.1:8089', '127.5.0.1', '[::1]:8080', 'LOCALHOST'])(
      'allows plain http to the loopback host %s in development',
      (host) => {
        expect(loadConfig({ ...http(host), NODE_ENV: 'development' }).apiGatewayUrl).toBe(
          `http://${host}`,
        );
      },
    );

    it.each(['gw.example.com', '192.168.1.20:8080', '10.0.0.5', 'localhost.evil.com'])(
      'refuses plain http to the non loopback host %s even in development',
      (host) => {
        expect(() => loadConfig({ ...http(host), NODE_ENV: 'development' })).toThrow(
          /API_GATEWAY_URL: must use https/,
        );
      },
    );

    it('accepts https everywhere', () => {
      for (const nodeEnv of ['development', 'production', 'test']) {
        expect(
          loadConfig({ ...MINIMAL, API_GATEWAY_URL: 'https://gw.example.com', NODE_ENV: nodeEnv })
            .apiGatewayUrl,
        ).toBe('https://gw.example.com');
      }
    });
  });

  it('uses the baked gateway and reports a packaged environment override by name', () => {
    const config = loadConfig(
      { ...MINIMAL, API_GATEWAY_URL: 'https://student-controlled.example.org' },
      { packaged: true, bakedApiGatewayUrl: 'https://gateway.example.org' },
    );
    expect(config.apiGatewayUrl).toBe('https://gateway.example.org');
    expect(config.ignoredEnvironment).toEqual(['API_GATEWAY_URL']);
  });

  it('keeps API_GATEWAY_URL editable only for unpackaged development', () => {
    expect(
      loadConfig({ ...MINIMAL, API_GATEWAY_URL: 'http://localhost:8095', NODE_ENV: 'development' })
        .apiGatewayUrl,
    ).toBe('http://localhost:8095');
  });

  it('takes the challenge API base path from CHALLENGE_API_BASE_PATH', () => {
    expect(
      loadConfig({ ...MINIMAL, CHALLENGE_API_BASE_PATH: ' /api/desafiospracticos/ ' })
        .challengeApiBasePath,
    ).toBe('/api/desafiospracticos');
    const result = parseConfig({ ...MINIMAL, CHALLENGE_API_BASE_PATH: 'api//x' });
    expect(result.ok).toBe(false);
    if (!result.ok) {
      expect(result.error.map((i) => i.variable)).toEqual(['CHALLENGE_API_BASE_PATH']);
    }
  });

  it('does not expose a service token (the app uses a pairing session token)', () => {
    const config = loadConfig({ ...MINIMAL, SERVICE_TOKEN: 'x' });
    expect(Object.keys(config).sort()).toEqual([
      'apiGatewayUrl',
      'challengeApiBasePath',
      'logLevel',
      'nodeEnv',
      'webAppUrl',
    ]);
  });
});

describe('packaged gateway build input', () => {
  it('fails without a baked HTTPS gateway origin', () => {
    expect(() => packagedGatewayUrlForBuild(undefined)).toThrow(/API_GATEWAY_URL is required/);
    expect(() => packagedGatewayUrlForBuild('http://localhost:8095')).toThrow(/https URL/);
  });

  it('normalizes the HTTPS gateway origin before it is inlined', () => {
    expect(packagedGatewayUrlForBuild(' https://gateway.example.org/// ')).toBe(
      'https://gateway.example.org',
    );
  });
});

describe('TPI_DEV_STACK_SUBSTITUTE (development stack substitution)', () => {
  const DEV = { ...MINIMAL, NODE_ENV: 'development' };

  it('is off by default', () => {
    expect(loadConfig(DEV)).not.toHaveProperty('devStackSubstitute');
    expect(loadConfig({ ...DEV, TPI_DEV_STACK_SUBSTITUTE: '  ' })).not.toHaveProperty(
      'devStackSubstitute',
    );
  });

  it('accepts "example" in an unpackaged build', () => {
    expect(loadConfig({ ...DEV, TPI_DEV_STACK_SUBSTITUTE: 'example' })).toMatchObject({
      devStackSubstitute: 'example',
    });
  });

  it('accepts "example-node" for the Node example stack, and "example" still means Maven', () => {
    expect(loadConfig({ ...DEV, TPI_DEV_STACK_SUBSTITUTE: 'example-node' })).toMatchObject({
      devStackSubstitute: 'example-node',
    });
    expect(loadConfig({ ...DEV, TPI_DEV_STACK_SUBSTITUTE: ' example ' })).toMatchObject({
      devStackSubstitute: 'example',
    });
  });

  it('is refused in a packaged build, whatever NODE_ENV says', () => {
    expect(() =>
      loadConfig({ ...DEV, TPI_DEV_STACK_SUBSTITUTE: 'example' }, { packaged: true }),
    ).toThrow('TPI_DEV_STACK_SUBSTITUTE: is not allowed in a packaged build');
    expect(() =>
      loadConfig({ ...DEV, TPI_DEV_STACK_SUBSTITUTE: 'example-node' }, { packaged: true }),
    ).toThrow('TPI_DEV_STACK_SUBSTITUTE: is not allowed in a packaged build');
  });

  it('rejects any other value', () => {
    expect(() => loadConfig({ ...DEV, TPI_DEV_STACK_SUBSTITUTE: 'maven' })).toThrow(
      'must be "example"',
    );
    expect(() => loadConfig({ ...DEV, TPI_DEV_STACK_SUBSTITUTE: 'example-java' })).toThrow(
      'must be "example" or "example-node"',
    );
  });
});

describe('TPI_DEV_EXTRACTION_IMAGE (development extraction of a review archive)', () => {
  const DEV = { ...MINIMAL, NODE_ENV: 'development' };

  it('is off by default', () => {
    expect(loadConfig(DEV)).not.toHaveProperty('devExtractionImage');
    expect(loadConfig({ ...DEV, TPI_DEV_EXTRACTION_IMAGE: '  ' })).not.toHaveProperty(
      'devExtractionImage',
    );
  });

  it('accepts an image reference in an unpackaged build', () => {
    expect(loadConfig({ ...DEV, TPI_DEV_EXTRACTION_IMAGE: 'busybox:1.37-musl' })).toMatchObject({
      devExtractionImage: 'busybox:1.37-musl',
    });
  });

  it('is refused in a packaged build', () => {
    expect(() =>
      loadConfig({ ...DEV, TPI_DEV_EXTRACTION_IMAGE: 'busybox:1.37-musl' }, { packaged: true }),
    ).toThrow('TPI_DEV_EXTRACTION_IMAGE: is not allowed in a packaged build');
  });

  it('rejects a value that is not an image reference', () => {
    expect(() => loadConfig({ ...DEV, TPI_DEV_EXTRACTION_IMAGE: 'busy box' })).toThrow(
      'must be an image reference',
    );
  });
});

describe('TPI_DEV_LOCAL_STACK_LAYER (development use of the stack layer built in this checkout)', () => {
  const DEV = { ...MINIMAL, NODE_ENV: 'development' };

  it('is off by default', () => {
    expect(loadConfig(DEV)).not.toHaveProperty('devLocalStackLayer');
    expect(loadConfig({ ...DEV, TPI_DEV_LOCAL_STACK_LAYER: '  ' })).not.toHaveProperty(
      'devLocalStackLayer',
    );
  });

  it('accepts "1" in an unpackaged build', () => {
    expect(loadConfig({ ...DEV, TPI_DEV_LOCAL_STACK_LAYER: '1' })).toMatchObject({
      devLocalStackLayer: true,
    });
  });

  it('is refused in a packaged build, whatever NODE_ENV says', () => {
    expect(() =>
      loadConfig({ ...DEV, TPI_DEV_LOCAL_STACK_LAYER: '1' }, { packaged: true }),
    ).toThrow('TPI_DEV_LOCAL_STACK_LAYER: is not allowed in a packaged build');
  });

  it('rejects any other value', () => {
    expect(() => loadConfig({ ...DEV, TPI_DEV_LOCAL_STACK_LAYER: 'yes' })).toThrow('must be "1"');
  });
});

describe('TPI_DEV_PROVISIONER_SCRIPT (development failure script of the fixture provisioner)', () => {
  const DEV = { ...MINIMAL, NODE_ENV: 'development' };

  it('is off by default and for a blank value', () => {
    expect(loadConfig(DEV)).not.toHaveProperty('devProvisionerScript');
    expect(loadConfig({ ...DEV, TPI_DEV_PROVISIONER_SCRIPT: '  ' })).not.toHaveProperty(
      'devProvisionerScript',
    );
    expect(loadConfig({ ...DEV, TPI_DEV_PROVISIONER_SCRIPT: ' , ' })).not.toHaveProperty(
      'devProvisionerScript',
    );
  });

  it('parses the failures, with a wait and a repeat, into one step per call', () => {
    expect(
      loadConfig({
        ...DEV,
        TPI_DEV_PROVISIONER_SCRIPT: 'network,unavailable:30,repo-not-ready*2',
      }).devProvisionerScript,
    ).toEqual([
      { reason: 'network' },
      { reason: 'unavailable', retryAfterSec: 30 },
      { reason: 'repo-not-ready' },
      { reason: 'repo-not-ready' },
    ]);
  });

  it('is refused in a packaged build, whatever NODE_ENV says', () => {
    expect(() =>
      loadConfig({ ...DEV, TPI_DEV_PROVISIONER_SCRIPT: 'network' }, { packaged: true }),
    ).toThrow('TPI_DEV_PROVISIONER_SCRIPT: is not allowed in a packaged build');
    expect(() =>
      loadConfig(
        { ...MINIMAL, NODE_ENV: 'production', TPI_DEV_PROVISIONER_SCRIPT: 'network' },
        { packaged: true },
      ),
    ).toThrow('is not allowed in a packaged build');
  });

  it('names a step it does not understand instead of ignoring it', () => {
    expect(() => loadConfig({ ...DEV, TPI_DEV_PROVISIONER_SCRIPT: 'network,because' })).toThrow(
      /TPI_DEV_PROVISIONER_SCRIPT: invalid provisioner script step "because"/,
    );
  });
});

describe('TPI_SECRET_STORE (container mode secret storage)', () => {
  it('keeps the OS secure storage by default, on every platform', () => {
    expect(loadConfig(MINIMAL, { platform: 'linux' })).not.toHaveProperty('secretStore');
    expect(
      loadConfig({ ...MINIMAL, TPI_SECRET_STORE: ' ' }, { platform: 'win32' }),
    ).not.toHaveProperty('secretStore');
    expect(
      loadConfig({ ...MINIMAL, TPI_SECRET_STORE: 'os' }, { platform: 'linux' }),
    ).not.toHaveProperty('secretStore');
  });

  it('accepts "volume" on Linux in an unpackaged build', () => {
    expect(
      loadConfig({ ...MINIMAL, TPI_SECRET_STORE: 'volume' }, { platform: 'linux' }),
    ).toMatchObject({ secretStore: 'volume' });
  });

  it('refuses "volume" in a packaged build that is not a container build (it would bypass the keyring)', () => {
    expect(() =>
      loadConfig({ ...MINIMAL, TPI_SECRET_STORE: 'volume' }, { platform: 'linux', packaged: true }),
    ).toThrow('TPI_SECRET_STORE: "volume" is only allowed in a container build');
  });

  it.each(['win32', 'darwin'] as const)(
    'refuses "volume" on %s, where the OS store always works',
    (platform) => {
      expect(() => loadConfig({ ...MINIMAL, TPI_SECRET_STORE: 'volume' }, { platform })).toThrow(
        'TPI_SECRET_STORE: "volume" is only allowed on Linux (container mode)',
      );
    },
  );

  it('refuses "volume" when the platform is not known', () => {
    expect(() => loadConfig({ ...MINIMAL, TPI_SECRET_STORE: 'volume' })).toThrow(
      'only allowed on Linux',
    );
  });

  it('rejects any other value', () => {
    expect(() =>
      loadConfig({ ...MINIMAL, TPI_SECRET_STORE: 'plaintext' }, { platform: 'linux' }),
    ).toThrow('TPI_SECRET_STORE: must be one of os, volume (got "plaintext")');
  });
});

describe('container flavour (configuration baked into the image)', () => {
  const container = {
    environment: 'staging',
    demo: false,
    apiGatewayUrl: 'https://gw.example.org',
    webAppUrl: 'https://web.example.org',
    challengeApiBasePath: '/api/practical-challenge',
  };
  const options = { packaged: true, platform: 'linux' as const, container };

  it('takes the URLs from the build, forces the volume secret store and the production rules', () => {
    expect(loadConfig({}, options)).toEqual({
      apiGatewayUrl: 'https://gw.example.org',
      webAppUrl: 'https://web.example.org',
      challengeApiBasePath: '/api/practical-challenge',
      nodeEnv: 'production',
      logLevel: 'info',
      secretStore: 'volume',
    });
  });

  it('keeps the demo values of a demo build (plain http to a loopback mock)', () => {
    const demo = { ...container, demo: true, apiGatewayUrl: 'http://127.0.0.1:8089' };
    expect(loadConfig({}, { ...options, packaged: false, container: demo })).toMatchObject({
      apiGatewayUrl: 'http://127.0.0.1:8089',
      nodeEnv: 'production',
    });
  });

  it('ignores and reports by name what the environment tried to change, never failing', () => {
    const config = loadConfig(
      {
        API_GATEWAY_URL: 'https://evil.example.org',
        WEB_APP_URL: 'https://web.example.org/',
        CHALLENGE_API_BASE_PATH: '/other',
        NODE_ENV: 'development',
        TPI_SECRET_STORE: 'os',
        TPI_DEV_STACK_SUBSTITUTE: 'example',
        TPI_DEV_PROVISIONER_SCRIPT: 'network',
        TPI_TUTOR_FAKE_MODE: 'completed',
        TPI_DEV_EMPTY: ' ',
        LOG_LEVEL: 'debug',
      },
      options,
    );
    expect(config).toMatchObject({
      apiGatewayUrl: 'https://gw.example.org',
      challengeApiBasePath: '/api/practical-challenge',
      nodeEnv: 'production',
      logLevel: 'debug',
      secretStore: 'volume',
      ignoredEnvironment: [
        'API_GATEWAY_URL',
        'CHALLENGE_API_BASE_PATH',
        'NODE_ENV',
        'TPI_SECRET_STORE',
        'TPI_DEV_PROVISIONER_SCRIPT',
        'TPI_DEV_STACK_SUBSTITUTE',
        'TPI_TUTOR_FAKE_MODE',
      ],
    });
    expect(config).not.toHaveProperty('devStackSubstitute');
    expect(config).not.toHaveProperty('devProvisionerScript');
  });

  it('does not report values that agree with the build', () => {
    expect(
      loadConfig(
        {
          API_GATEWAY_URL: 'https://gw.example.org/',
          NODE_ENV: 'production',
          TPI_SECRET_STORE: 'volume',
        },
        options,
      ),
    ).not.toHaveProperty('ignoredEnvironment');
  });

  it('still validates LOG_LEVEL and refuses a platform other than Linux', () => {
    expect(() => loadConfig({ LOG_LEVEL: 'loud' }, options)).toThrow('LOG_LEVEL: must be one of');
    expect(() => loadConfig({}, { ...options, platform: 'win32' })).toThrow(
      'container: a container build only runs on Linux',
    );
  });
});
