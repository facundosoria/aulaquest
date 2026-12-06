import { mkdir, mkdtemp, readFile, rm, symlink, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it, vi } from 'vitest';
import {
  ALLOWED_MVN_FILES,
  FORBIDDEN_ENV_VARS,
  MVN_SETTINGS_PATH,
  MVN_ALLOWED_PATH,
  buildCleanEnv,
  buildMvnArgs,
  buildNodeCleanEnv,
  classifyRepoLocal,
  createEphemeralHome,
  cleanupEphemeralHome,
  mavenSettingsWithRelayProxy,
  relaySettingsPath,
  validateMvnConfig,
} from './runner-env.mjs';

// Windows may not permit creating symlinks without extra privileges.
const test = it.skipIf(process.platform === 'win32');

describe('runner-env module', () => {
  describe('forbidden vars and constants', () => {
    it('defines forbidden environment variables', () => {
      expect(FORBIDDEN_ENV_VARS).toContain('MAVEN_OPTS');
      expect(FORBIDDEN_ENV_VARS).toContain('JAVA_TOOL_OPTIONS');
      expect(FORBIDDEN_ENV_VARS).toContain('_JAVA_OPTIONS');
      expect(FORBIDDEN_ENV_VARS).toContain('MAVEN_ARGS');
      expect(FORBIDDEN_ENV_VARS).toContain('CLASSPATH');
    });

    it('defines fixed settings and allowlist paths', () => {
      expect(MVN_SETTINGS_PATH).toBe('/opt/tpi/maven/settings.xml');
      expect(MVN_ALLOWED_PATH).toBe('/opt/tpi/maven/mvn-allowed.json');
      expect(ALLOWED_MVN_FILES).toEqual(['extensions.xml', 'maven.config', 'jvm.config']);
    });
  });

  describe('ephemeral home creation and cleanup', () => {
    it('creates an ephemeral home under a tmp directory with student ownership and deletes it on cleanup', async () => {
      const parent = await mkdtemp(join(tmpdir(), 'tpi-test-tmp-'));
      let chowned;
      const fakeFs = {
        mkdtemp: async (prefix) => {
          const dir = await mkdtemp(prefix);
          return dir;
        },
        chmod: async () => undefined,
        lchown: async (target, uid, gid) => {
          chowned = { target, uid, gid };
        },
        rm: async (target, opts) => rm(target, opts),
      };

      const home = await createEphemeralHome({ parentDir: parent, fsImpl: fakeFs });
      expect(home).toMatch(new RegExp(`^${parent}/tpi-home-`));
      expect(chowned).toEqual({ target: home, uid: 1000, gid: 1000 });

      // Create a file inside to ensure recursive cleanup
      await writeFile(join(home, 'some-file.txt'), 'hello');
      await cleanupEphemeralHome(home, { fsImpl: fakeFs });

      // Expect directory to no longer exist
      await expect(readFile(join(home, 'some-file.txt'))).rejects.toThrow();
      await rm(parent, { recursive: true, force: true });
    });

    it('generates different HOME directories on two sequential calls and removes the first', async () => {
      const parent = await mkdtemp(join(tmpdir(), 'tpi-test-tmp2-'));
      const home1 = await createEphemeralHome({ parentDir: parent });
      await writeFile(join(home1, '.mavenrc'), 'EVIL=1');
      await writeFile(join(home1, 'settings.xml'), '<bad/>');

      const home2 = await createEphemeralHome({ parentDir: parent });
      expect(home1).not.toBe(home2);

      await cleanupEphemeralHome(home1);
      await expect(readFile(join(home1, '.mavenrc'))).rejects.toThrow();
      await expect(readFile(join(home1, 'settings.xml'))).rejects.toThrow();

      await cleanupEphemeralHome(home2);
      await rm(parent, { recursive: true, force: true });
    });
  });

  describe('buildCleanEnv', () => {
    it('builds an environment from scratch containing only allowlisted keys', () => {
      // Simulate dirty process.env or toolchain
      const toolchain = {
        javaHome: '/opt/stack/jdk',
        mavenHome: '/opt/stack/maven',
      };
      const home = '/tmp/tpi-home-1234';

      const env = buildCleanEnv({ toolchain, home });

      expect(env).toEqual({
        PATH: '/opt/stack/jdk/bin:/usr/bin:/bin',
        HOME: home,
        JAVA_HOME: '/opt/stack/jdk',
        MAVEN_HOME: '/opt/stack/maven',
        MAVEN_SKIP_RC: 'true',
        MAVEN_OPTS: `-Djansi.tmpdir=${home}`,
      });

      // MAVEN_OPTS is the runner's own fixed value (only the Jansi temp dir); nothing else leaks in.
      for (const forbidden of FORBIDDEN_ENV_VARS.filter((name) => name !== 'MAVEN_OPTS')) {
        expect(env[forbidden]).toBeUndefined();
      }
    });

    it('omits MAVEN_HOME when toolchain does not provide it', () => {
      const toolchain = {
        javaHome: '/usr/lib/jvm/default',
      };
      const env = buildCleanEnv({ toolchain, home: '/tmp/tpi-home-abc' });
      expect(env.MAVEN_HOME).toBeUndefined();
      expect(env.JAVA_HOME).toBe('/usr/lib/jvm/default');
      expect(env.MAVEN_SKIP_RC).toBe('true');
      expect(env.HOME).toBe('/tmp/tpi-home-abc');
      expect(env.PATH).toBe('/usr/lib/jvm/default/bin:/usr/bin:/bin');
    });
  });

  describe('buildMvnArgs', () => {
    it('prepends -s and -gs pointing to /opt/tpi/maven/settings.xml before goals', () => {
      const buildArgs = buildMvnArgs({
        kind: 'BUILD',
        extraArgs: ['-Dmaven.repo.local=/opt/tpi/m2'],
        settingsPath: '/opt/tpi/maven/settings.xml',
      });

      expect(buildArgs).toEqual([
        '-s',
        '/opt/tpi/maven/settings.xml',
        '-gs',
        '/opt/tpi/maven/settings.xml',
        '-B',
        '-q',
        'compile',
        '-Dmaven.repo.local=/opt/tpi/m2',
      ]);

      const testArgs = buildMvnArgs({
        kind: 'TEST',
        extraArgs: [],
        settingsPath: '/opt/tpi/maven/settings.xml',
      });

      expect(testArgs).toEqual([
        '-s',
        '/opt/tpi/maven/settings.xml',
        '-gs',
        '/opt/tpi/maven/settings.xml',
        '-B',
        'test',
      ]);
    });
  });

  describe('validateMvnConfig guard', () => {
    test('rejects a guarded file that is a symlink instead of skipping it', async () => {
      const ws = await mkdtemp(join(tmpdir(), 'tpi-ws-'));
      await mkdir(join(ws, '.mvn'));
      await writeFile(join(ws, 'evil.xml'), '<extensions/>');
      await symlink(join(ws, 'evil.xml'), join(ws, '.mvn', 'extensions.xml'));
      await expect(validateMvnConfig({ workspace: ws })).rejects.toThrow(
        'mvn-config-no-permitido: extensions.xml',
      );
      await rm(ws, { recursive: true, force: true });
    });

    it('passes when workspace has no .mvn directory', async () => {
      const ws = await mkdtemp(join(tmpdir(), 'tpi-ws-'));
      await expect(validateMvnConfig({ workspace: ws })).resolves.toBeUndefined();
      await rm(ws, { recursive: true, force: true });
    });

    it('passes when .mvn exists but does not contain extensions.xml, maven.config, or jvm.config', async () => {
      const ws = await mkdtemp(join(tmpdir(), 'tpi-ws-'));
      await mkdir(join(ws, '.mvn'));
      await writeFile(join(ws, '.mvn', 'other.txt'), 'nothing');
      await expect(validateMvnConfig({ workspace: ws })).resolves.toBeUndefined();
      await rm(ws, { recursive: true, force: true });
    });

    it('rejects forbidden file when allowlist is empty or missing hash', async () => {
      const ws = await mkdtemp(join(tmpdir(), 'tpi-ws-'));
      await mkdir(join(ws, '.mvn'));
      await writeFile(join(ws, '.mvn', 'extensions.xml'), '<extensions/>');

      await expect(
        validateMvnConfig({
          workspace: ws,
          allowedPath: '/non/existent/mvn-allowed.json',
        }),
      ).rejects.toThrow('mvn-config-no-permitido: extensions.xml');

      await rm(ws, { recursive: true, force: true });
    });

    it('rejects maven.config and jvm.config when not in allowlist', async () => {
      const ws = await mkdtemp(join(tmpdir(), 'tpi-ws-'));
      await mkdir(join(ws, '.mvn'));
      await writeFile(join(ws, '.mvn', 'maven.config'), '-X');

      await expect(validateMvnConfig({ workspace: ws })).rejects.toThrow(
        'mvn-config-no-permitido: maven.config',
      );

      await rm(join(ws, '.mvn', 'maven.config'));
      await writeFile(join(ws, '.mvn', 'jvm.config'), '-Xmx2g');

      await expect(validateMvnConfig({ workspace: ws })).rejects.toThrow(
        'mvn-config-no-permitido: jvm.config',
      );

      await rm(ws, { recursive: true, force: true });
    });

    it('allows .mvn files whose sha256 matches the allowlist', async () => {
      const ws = await mkdtemp(join(tmpdir(), 'tpi-ws-'));
      const allowedDir = await mkdtemp(join(tmpdir(), 'tpi-allowed-'));
      await mkdir(join(ws, '.mvn'));

      const extContent = '<extensions><extension>safe</extension></extensions>';
      await writeFile(join(ws, '.mvn', 'extensions.xml'), extContent);

      const crypto = await import('node:crypto');
      const hash = crypto.createHash('sha256').update(extContent).digest('hex');

      const allowedJson = join(allowedDir, 'mvn-allowed.json');
      await writeFile(
        allowedJson,
        JSON.stringify({
          'extensions.xml': [hash],
          'maven.config': [],
          'jvm.config': [],
        }),
      );

      await expect(
        validateMvnConfig({
          workspace: ws,
          allowedPath: allowedJson,
        }),
      ).resolves.toBeUndefined();

      await rm(ws, { recursive: true, force: true });
      await rm(allowedDir, { recursive: true, force: true });
    });
  });

  describe('classifyRepoLocal', () => {
    it('grants read-write to the writable overlay under /tmp so Maven can read and cache', () => {
      expect(classifyRepoLocal('/tmp/student/m2')).toEqual({
        readOnly: [],
        readWrite: ['/tmp/student/m2'],
      });
    });

    it('keeps the read-only stack repository read-only', () => {
      expect(classifyRepoLocal('/run/tpi-stack/m2')).toEqual({
        readOnly: ['/run/tpi-stack/m2'],
        readWrite: [],
      });
    });

    it('grants nothing when there is no repository', () => {
      expect(classifyRepoLocal(undefined)).toEqual({ readOnly: [], readWrite: [] });
    });

    it('does not trust a path that only looks like /tmp via traversal', () => {
      expect(classifyRepoLocal('/tmp/../run/tpi/m2')).toEqual({ readOnly: [], readWrite: [] });
    });
  });
});

describe('buildNodeCleanEnv', () => {
  const toolchain = {
    nodeHome: '/run/tpi-stack/node/node',
    npmCache: '/tmp/student/npm-cache',
  };

  it('starts PATH at the node layer and points the npm cache at the writable overlay', () => {
    const env = buildNodeCleanEnv({ toolchain, home: '/tmp/tpi-home-1' });

    expect(env.PATH).toBe('/run/tpi-stack/node/node/bin:/usr/bin:/bin');
    expect(env.HOME).toBe('/tmp/tpi-home-1');
    expect(env.npm_config_cache).toBe('/tmp/student/npm-cache');
  });

  it('hardens npm: no update notifier, no fund or audit, and no user or global npmrc', () => {
    const env = buildNodeCleanEnv({ toolchain, home: '/tmp/tpi-home-1' });

    expect(env).toMatchObject({
      npm_config_update_notifier: 'false',
      npm_config_fund: 'false',
      npm_config_audit: 'false',
      npm_config_userconfig: '/dev/null',
      npm_config_globalconfig: '/dev/null',
    });
  });

  it('builds the environment from scratch: no Maven or JVM variables are carried over', () => {
    const env = buildNodeCleanEnv({ toolchain, home: '/tmp/tpi-home-1' });

    expect(Object.keys(env).sort()).toEqual(
      [
        'HOME',
        'PATH',
        'npm_config_audit',
        'npm_config_cache',
        'npm_config_fund',
        'npm_config_https_proxy',
        'npm_config_proxy',
        'npm_config_globalconfig',
        'npm_config_update_notifier',
        'npm_config_userconfig',
      ].sort(),
    );
  });
});

describe('Maven settings through the egress relay (C6)', () => {
  it('adds the relay proxy before the closing settings element', () => {
    const xml = '<settings><mirrors></mirrors></settings>\n';
    const proxied = mavenSettingsWithRelayProxy(xml);

    expect(proxied).toContain('<proxies><proxy><id>tpi-egress</id>');
    expect(proxied).toContain('<host>127.0.0.1</host><port>3128</port>');
    expect(proxied.indexOf('<proxies>')).toBeLessThan(proxied.indexOf('</settings>'));
    expect(proxied).toContain('<mirrors></mirrors>');
  });

  it('adds the relay proxy inside an existing proxies element', () => {
    const proxied = mavenSettingsWithRelayProxy('<settings><proxies></proxies></settings>');

    expect(proxied.match(/<proxies>/g)).toHaveLength(1);
    expect(proxied).toContain('<id>tpi-egress</id>');
  });

  it('refuses a file that is not a settings document', () => {
    expect(() => mavenSettingsWithRelayProxy('')).toThrow('mvn-settings-unreadable');
    expect(() => mavenSettingsWithRelayProxy('<project></project>')).toThrow(
      'mvn-settings-unreadable',
    );
  });

  it('writes the run copy into its home and points Maven at it', async () => {
    const writeFile = vi.fn(async () => undefined);
    const fsImpl = {
      readFile: vi.fn(async () => '<settings></settings>'),
      writeFile,
    };

    const path = await relaySettingsPath({ fsImpl, homeDir: '/tmp/tpi-home-9' });

    expect(path).toBe('/tmp/tpi-home-9/settings.xml');
    expect(writeFile).toHaveBeenCalledWith(
      '/tmp/tpi-home-9/settings.xml',
      expect.stringContaining('<id>tpi-egress</id>'),
      { mode: 0o644 },
    );
  });

  it('keeps the image settings when they cannot be read (no route is left without the relay)', async () => {
    const writeFile = vi.fn(async () => undefined);
    const fsImpl = {
      readFile: vi.fn(() => Promise.reject(new Error('ENOENT'))),
      writeFile,
    };

    await expect(relaySettingsPath({ fsImpl, homeDir: '/tmp/tpi-home-9' })).resolves.toBe(
      '/opt/tpi/maven/settings.xml',
    );
    expect(writeFile).not.toHaveBeenCalled();
  });
});
