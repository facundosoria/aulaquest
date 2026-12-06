import { createHash } from 'node:crypto';
import * as fsPromises from 'node:fs/promises';
import * as path from 'node:path';

export const MVN_SETTINGS_PATH = '/opt/tpi/maven/settings.xml';
/** The guest end of the egress relay (C6): the only proxy the toolchains use. */
export const EGRESS_RELAY_URL = 'http://127.0.0.1:3128';
export const MVN_ALLOWED_PATH = '/opt/tpi/maven/mvn-allowed.json';

export const ALLOWED_MVN_FILES = Object.freeze(['extensions.xml', 'maven.config', 'jvm.config']);

/** Variables the runner never inherits. `MAVEN_OPTS` is the exception it sets itself (see buildCleanEnv). */
export const FORBIDDEN_ENV_VARS = Object.freeze([
  'MAVEN_OPTS',
  'JAVA_TOOL_OPTIONS',
  '_JAVA_OPTIONS',
  'MAVEN_ARGS',
  'CLASSPATH',
]);

const STUDENT = Object.freeze({ uid: 1000, gid: 1000 });

/**
 * Creates an ephemeral home directory per run under /tmp (tmpfs) owned by uid/gid 1000, mode 0700.
 */
export async function createEphemeralHome({
  parentDir = '/tmp',
  fsImpl = fsPromises,
  uid = STUDENT.uid,
  gid = STUDENT.gid,
} = {}) {
  const prefix = path.join(parentDir, 'tpi-home-');
  const home = await fsImpl.mkdtemp(prefix);
  await fsImpl.chmod(home, 0o700).catch(() => undefined);
  await fsImpl.lchown(home, uid, gid).catch(() => undefined);
  return home;
}

/**
 * Recursively cleans up the ephemeral home directory upon completion, timeout, or error.
 */
export async function cleanupEphemeralHome(homePath, { fsImpl = fsPromises } = {}) {
  if (!homePath || typeof homePath !== 'string') return;
  try {
    await fsImpl.rm(homePath, { recursive: true, force: true });
  } catch {
    // Best-effort cleanup; ignore errors if already deleted
  }
}

/**
 * Constructs an environment object from scratch with a strict allowlist.
 * Never inherits process.env or forbidden variables.
 */
export function buildCleanEnv({ toolchain, home }) {
  const javaHome = toolchain?.javaHome ?? '/usr/lib/jvm/java-17-openjdk-arm64';
  const env = {
    PATH: `${javaHome}/bin:/usr/bin:/bin`,
    HOME: home,
    JAVA_HOME: javaHome,
    MAVEN_SKIP_RC: 'true',
    // The only JVM option Maven gets, and it is ours, never the student's: Jansi (Maven's console library)
    // unpacks a native library under java.io.tmpdir, which the sandbox keeps read-only, and warns with
    // "libjansi.so.lck (Permission denied)". The ephemeral home is the writable place it can use.
    MAVEN_OPTS: `-Djansi.tmpdir=${home}`,
  };
  if (toolchain?.mavenHome !== undefined) {
    env.MAVEN_HOME = toolchain.mavenHome;
  }
  return env;
}

/**
 * Constructs Maven arguments: prepends fixed -s and -gs flags before the goal.
 */
export function buildMvnArgs({ kind, extraArgs = [], settingsPath = MVN_SETTINGS_PATH }) {
  const settingsFlags = ['-s', settingsPath, '-gs', settingsPath];
  // Online on purpose: a new dependency resolves through the egress relay (C6); the policy decides.
  const goalArgs = kind === 'BUILD' || kind === 'RUN' ? ['-B', '-q', 'compile'] : ['-B', 'test'];
  return [...settingsFlags, ...goalArgs, ...extraArgs];
}

/**
 * Validates files inside /workspace/.mvn against an allowlist of SHA256 hashes.
 * Throws 'mvn-config-no-permitido: <filename>' if any forbidden file is present and not allowed.
 */
export async function validateMvnConfig({
  workspace = '/workspace',
  allowedPath = MVN_ALLOWED_PATH,
  fsImpl = fsPromises,
} = {}) {
  const mvnDir = path.join(workspace, '.mvn');
  let entries;
  try {
    entries = await fsImpl.readdir(mvnDir, { withFileTypes: true });
  } catch {
    // If .mvn does not exist or cannot be read, no config files are present.
    return;
  }

  // Any entry with a guarded name counts, whatever its type: a symlink or directory must not slip past the check.
  const foundTargetFiles = entries
    .map((e) => e.name)
    .filter((name) => ALLOWED_MVN_FILES.includes(name));

  if (foundTargetFiles.length === 0) {
    return;
  }

  let allowedMap;
  try {
    const raw = await fsImpl.readFile(allowedPath, 'utf8');
    allowedMap = JSON.parse(raw);
  } catch {
    // If the allowlist file does not exist or is unparseable, default to empty allowlist.
    allowedMap = {};
  }

  for (const fileName of foundTargetFiles) {
    const fullPath = path.join(mvnDir, fileName);
    const stat = await fsImpl.lstat(fullPath);
    if (!stat.isFile()) {
      throw new Error(`mvn-config-no-permitido: ${fileName}`);
    }
    const content = await fsImpl.readFile(fullPath);
    const hash = createHash('sha256').update(content).digest('hex');
    const allowedHashes = Array.isArray(allowedMap[fileName]) ? allowedMap[fileName] : [];
    if (!allowedHashes.includes(hash)) {
      throw new Error(`mvn-config-no-permitido: ${fileName}`);
    }
  }
}

/**
 * Splits the Maven repository into the Landlock lists it needs. The overlay under /tmp is writable
 * (Maven caches into it); the layer's own repository stays read-only. Anything that is not a clean
 * absolute path gets no grant at all.
 */
export function classifyRepoLocal(repoLocal) {
  const none = { readOnly: [], readWrite: [] };
  if (typeof repoLocal !== 'string' || !path.isAbsolute(repoLocal)) return none;
  if (path.normalize(repoLocal) !== repoLocal || repoLocal.split('/').includes('..')) return none;
  if (repoLocal.startsWith('/tmp/')) return { readOnly: [], readWrite: [repoLocal] };
  return { readOnly: [repoLocal], readWrite: [] };
}

/** npm hardening the runner always sets: no update notifier, no fund/audit, and no user or global npmrc. */
export const NPM_HARDENING_ENV = Object.freeze({
  npm_config_update_notifier: 'false',
  npm_config_fund: 'false',
  npm_config_audit: 'false',
  npm_config_userconfig: '/dev/null',
  npm_config_globalconfig: '/dev/null',
});

/**
 * Constructs the Node runner environment from scratch, like buildCleanEnv: nothing is inherited.
 * PATH starts at the node layer; the npm cache is the (writable) overlay of the layer.
 */
export function buildNodeCleanEnv({ toolchain, home }) {
  return {
    PATH: `${toolchain.nodeHome}/bin:/usr/bin:/bin`,
    HOME: home,
    npm_config_cache: toolchain.npmCache,
    // Registry traffic goes through the egress relay of the guest (C6); nothing else has a route.
    npm_config_proxy: EGRESS_RELAY_URL,
    npm_config_https_proxy: EGRESS_RELAY_URL,
    ...NPM_HARDENING_ENV,
  };
}

/**
 * The Maven settings of a run with the egress relay as its proxy (C6), written from the image's
 * settings: the proxy element goes into the existing `<proxies>` element, or a new one before
 * `</settings>`. Throws when the settings are not a settings document.
 */
export function mavenSettingsWithRelayProxy(xml) {
  if (typeof xml !== 'string' || !/<settings[\s>]/.test(xml) || !/<\/settings>\s*$/.test(xml)) {
    throw new Error('mvn-settings-unreadable');
  }
  const proxy =
    '<proxy><id>tpi-egress</id><active>true</active><protocol>http</protocol>' +
    '<host>127.0.0.1</host><port>3128</port><nonProxyHosts>localhost|127.0.0.1</nonProxyHosts></proxy>';
  if (/<proxies>/.test(xml)) return xml.replace('</proxies>', `${proxy}</proxies>`);
  return xml.replace(/<\/settings>\s*$/, `<proxies>${proxy}</proxies></settings>`);
}

/**
 * The settings path a Maven run uses (C6): a per-run copy with the relay proxy, in the run's own home.
 * When the image's settings cannot be read the image's own path is used: the guest has no NIC, so
 * Maven then has no route at all, and only the relay is lost.
 */
export async function relaySettingsPath({
  fsImpl = fsPromises,
  homeDir,
  sourcePath = MVN_SETTINGS_PATH,
}) {
  let xml;
  try {
    xml = await fsImpl.readFile(sourcePath, 'utf8');
  } catch {
    return sourcePath;
  }
  let proxied;
  try {
    proxied = mavenSettingsWithRelayProxy(xml);
  } catch {
    return sourcePath;
  }
  const path = `${homeDir}/settings.xml`;
  await fsImpl.writeFile(path, proxied, { mode: 0o644 });
  return path;
}
