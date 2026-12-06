import { CHALLENGE_API_BASE_PATH, err, ok, type Result } from '@tpi/contracts';
import {
  parseFailureScript,
  type ScriptedFailure,
} from './adapters/fixture-repository-provisioner';
import type { ContainerBuild } from './runtime-flavour';
import { bakedPackagedGatewayUrl, bakedPackagedWebAppUrl } from './baked-gateway';

export type NodeEnv = 'development' | 'production' | 'test';
export type LogLevel = 'debug' | 'info' | 'warn' | 'error';

export interface AppConfig {
  /** API Gateway base URL without a trailing slash. */
  readonly apiGatewayUrl: string;
  /** Base URL of the web app, without a trailing slash; the "Open in web" button points here (decision B). */
  readonly webAppUrl: string;
  /** Base path de la API de desafíos (autoría del profesor); por defecto el de la API de sesión. */
  readonly challengeApiBasePath: string;
  readonly nodeEnv: NodeEnv;
  readonly logLevel: LogLevel;
  /**
   * Development only (`TPI_DEV_STACK_SUBSTITUTE`): a built-in example stack RUNS instead of the
   * delivered one, but only when an image of the delivered stack does not exist (a backend that hands
   * out placeholder image digests); never for a digest mismatch or an unreachable registry. The setup
   * says so on screen. `example` is the Maven stack, `example-node` the Node one. Refused in a
   * packaged build (design `environment-setup`, section 4).
   */
  readonly devStackSubstitute?: DevStackSubstitute;
  /**
   * Development only (`TPI_DEV_EXTRACTION_IMAGE`): the image the reviewer mode uses to extract the
   * verified archive, instead of the first toolchain of the package. A mock or a staging backend
   * may announce placeholder digests that cannot be pulled, and the extraction is the first thing
   * the review needs. Refused in a packaged build.
   */
  readonly devExtractionImage?: string;
  /**
   * Development only (`TPI_DEV_LOCAL_STACK_LAYER=1`): when the gateway serves no stack layer (404), the
   * VM gets the signed layer built in this checkout (`out/guest/<arch>/stack.squashfs`) instead of
   * none. Its manifest signature, image digests and sha256 are verified exactly like a downloaded
   * layer, and any mismatch fails the setup. Refused in a packaged build.
   */
  readonly devLocalStackLayer?: true;
  /**
   * Development only (`TPI_DEV_PROVISIONER_SCRIPT`): the failures the fixture repository provisioner
   * answers on its next calls, one per call, before it works (for example
   * `network,unavailable:30,repo-not-ready*2`), so every repository row of the failure matrix can be
   * seen without a Git server. Read in the main process; refused in a packaged build.
   */
  readonly devProvisionerScript?: readonly ScriptedFailure[];
  /**
   * Container mode (`TPI_SECRET_STORE=volume`, Linux only): the session secrets are stored
   * UNENCRYPTED in 0600 files of the user data directory (a named Docker volume) because a container
   * has no keyring. Absent means the OS secure storage, the default everywhere.
   */
  readonly secretStore?: 'volume';
  /**
   * Container flavour only: the environment variables that tried to set something the image fixes (a
   * URL that disagrees with the baked one, `NODE_ENV`, `TPI_SECRET_STORE`, a `TPI_DEV_*` flag,
   * `TPI_TUTOR_FAKE_MODE`). They had no effect; the names (never the values) are logged.
   */
  readonly ignoredEnvironment?: readonly string[];
}

export interface ConfigIssue {
  readonly variable: string;
  readonly message: string;
}

export class ConfigError extends Error {
  readonly issues: readonly ConfigIssue[];

  constructor(issues: readonly ConfigIssue[]) {
    super(
      `Invalid configuration:\n${issues.map((i) => `- ${i.variable}: ${i.message}`).join('\n')}`,
    );
    this.name = 'ConfigError';
    this.issues = issues;
  }
}

type Env = Readonly<Record<string, string | undefined>>;

const NODE_ENVS: readonly NodeEnv[] = ['development', 'production', 'test'];
const LOG_LEVELS: readonly LogLevel[] = ['debug', 'info', 'warn', 'error'];

function oneOf<T extends string>(
  env: Env,
  variable: string,
  allowed: readonly T[],
  fallback: T,
  issues: ConfigIssue[],
): T {
  const raw = env[variable]?.trim();
  if (raw === undefined || raw === '') {
    return fallback;
  }
  const match = allowed.find((value) => value === raw);
  if (match === undefined) {
    issues.push({ variable, message: `must be one of ${allowed.join(', ')} (got "${raw}")` });
    return fallback;
  }
  return match;
}

/** `localhost`, `127.0.0.0/8` and `::1`: the only hosts that may be reached without TLS. */
function isLoopbackHost(hostname: string): boolean {
  const host = hostname.toLowerCase();
  return host === 'localhost' || host === '[::1]' || /^127(?:\.\d{1,3}){3}$/.test(host);
}

function parseHttpUrl(
  variable: string,
  raw: string | undefined,
  issues: ConfigIssue[],
  transport: 'any' | 'secure-unless-dev-loopback' | 'secure-only' = 'any',
): string {
  const value = raw?.trim() ?? '';
  if (value === '') {
    issues.push({ variable, message: 'is required' });
    return '';
  }
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    issues.push({ variable, message: 'must be an absolute http(s) URL' });
    return '';
  }
  if (url.protocol !== 'http:' && url.protocol !== 'https:') {
    issues.push({ variable, message: 'must use http or https' });
    return '';
  }
  if (url.username !== '' || url.password !== '') {
    issues.push({ variable, message: 'must not embed credentials' });
    return '';
  }
  if (url.protocol === 'http:' && transport !== 'any') {
    if (transport === 'secure-only') {
      issues.push({
        variable,
        message:
          'must use https in production (plain http is only allowed for loopback hosts in development)',
      });
      return '';
    }
    if (!isLoopbackHost(url.hostname)) {
      issues.push({
        variable,
        message: 'must use https (plain http is only allowed for localhost, 127.0.0.1 and ::1)',
      });
      return '';
    }
  }
  return value.replace(/\/+$/, '');
}

const DEV_STACK_SUBSTITUTE = 'TPI_DEV_STACK_SUBSTITUTE';
const DEV_STACK_SUBSTITUTES = ['example', 'example-node'] as const;
export type DevStackSubstitute = (typeof DEV_STACK_SUBSTITUTES)[number];

/**
 * The development flag that swaps the delivered stack for the example one. A packaged build refuses
 * it, so a student cannot weaken a real assessment by setting an environment variable.
 */
function parseDevStackSubstitute(
  env: Env,
  packaged: boolean,
  issues: ConfigIssue[],
): DevStackSubstitute | undefined {
  const raw = env[DEV_STACK_SUBSTITUTE]?.trim();
  if (raw === undefined || raw === '') return undefined;
  if (packaged) {
    issues.push({ variable: DEV_STACK_SUBSTITUTE, message: 'is not allowed in a packaged build' });
    return undefined;
  }
  const value = DEV_STACK_SUBSTITUTES.find((candidate) => candidate === raw);
  if (value === undefined) {
    issues.push({
      variable: DEV_STACK_SUBSTITUTE,
      message: `must be "example" or "example-node" (got "${raw}")`,
    });
    return undefined;
  }
  return value;
}

const DEV_LOCAL_STACK_LAYER = 'TPI_DEV_LOCAL_STACK_LAYER';

const DEV_EXTRACTION_IMAGE = 'TPI_DEV_EXTRACTION_IMAGE';

/**
 * The development flag that lets the VM use the stack layer built in this checkout when the gateway
 * serves none. A packaged build refuses it: the layer a student runs always comes from the platform.
 */
function parseDevExtractionImage(
  env: Env,
  packaged: boolean,
  issues: ConfigIssue[],
): string | undefined {
  const raw = env[DEV_EXTRACTION_IMAGE]?.trim();
  if (raw === undefined || raw === '') return undefined;
  if (packaged) {
    issues.push({ variable: DEV_EXTRACTION_IMAGE, message: 'is not allowed in a packaged build' });
    return undefined;
  }
  if (/\s/.test(raw)) {
    issues.push({ variable: DEV_EXTRACTION_IMAGE, message: 'must be an image reference' });
    return undefined;
  }
  return raw;
}

function parseDevLocalStackLayer(
  env: Env,
  packaged: boolean,
  issues: ConfigIssue[],
): true | undefined {
  const raw = env[DEV_LOCAL_STACK_LAYER]?.trim();
  if (raw === undefined || raw === '') return undefined;
  if (packaged) {
    issues.push({ variable: DEV_LOCAL_STACK_LAYER, message: 'is not allowed in a packaged build' });
    return undefined;
  }
  if (raw !== '1') {
    issues.push({ variable: DEV_LOCAL_STACK_LAYER, message: `must be "1" (got "${raw}")` });
    return undefined;
  }
  return true;
}

const DEV_PROVISIONER_SCRIPT = 'TPI_DEV_PROVISIONER_SCRIPT';

/**
 * The development failure script of the fixture provisioner. A packaged build refuses it (a student
 * could otherwise make the setup of a real assessment fail on purpose, or hide a failure), and a
 * step the script does not understand is reported, not ignored.
 */
function parseDevProvisionerScript(
  env: Env,
  packaged: boolean,
  issues: ConfigIssue[],
): readonly ScriptedFailure[] | undefined {
  const raw = env[DEV_PROVISIONER_SCRIPT]?.trim();
  if (raw === undefined || raw === '') return undefined;
  if (packaged) {
    issues.push({
      variable: DEV_PROVISIONER_SCRIPT,
      message: 'is not allowed in a packaged build',
    });
    return undefined;
  }
  try {
    const script = parseFailureScript(raw);
    return script.length === 0 ? undefined : script;
  } catch (error) {
    issues.push({
      variable: DEV_PROVISIONER_SCRIPT,
      message: error instanceof RangeError ? error.message : 'is not a valid failure script',
    });
    return undefined;
  }
}

const SECRET_STORE = 'TPI_SECRET_STORE';

/**
 * Where the session secrets live: `os` (default) or `volume` (container mode). `volume` is refused
 * outside Linux, where the OS store (DPAPI, Keychain) always works and must not be bypassed.
 */
function parseSecretStore(
  env: Env,
  platform: NodeJS.Platform | undefined,
  packaged: boolean,
  issues: ConfigIssue[],
): 'volume' | undefined {
  const store = oneOf(env, SECRET_STORE, ['os', 'volume'] as const, 'os', issues);
  if (store !== 'volume') return undefined;
  if (platform !== 'linux') {
    issues.push({
      variable: SECRET_STORE,
      message: '"volume" is only allowed on Linux (container mode)',
    });
    return undefined;
  }
  // A packaged Linux build has a keyring: an environment variable must not switch it off. The
  // container flavour forces the volume store by itself (`parseContainerConfig`).
  if (packaged) {
    issues.push({
      variable: SECRET_STORE,
      message: '"volume" is only allowed in a container build (or an unpackaged development run)',
    });
    return undefined;
  }
  return 'volume';
}

/** `/algo/mas`: empieza con `/`, sin barra final ni caracteres que rompan una URL. */
function parseBasePath(
  variable: string,
  raw: string | undefined,
  fallback: string,
  issues: ConfigIssue[],
): string {
  const value = raw?.trim() ?? '';
  if (value === '') {
    return fallback;
  }
  if (!/^\/[A-Za-z0-9._~/-]*$/.test(value) || value.includes('//')) {
    issues.push({
      variable,
      message: 'must be a path that starts with / (for example /api/practical-challenge)',
    });
    return fallback;
  }
  return value.replace(/\/+$/, '');
}

export interface ConfigOptions {
  /**
   * The app is a packaged build. A packaged app always applies the production rules, so setting
   * `NODE_ENV=development` in the student's environment cannot weaken them.
   */
  readonly packaged?: boolean;
  /** `process.platform`; `TPI_SECRET_STORE=volume` needs `linux`. */
  readonly platform?: NodeJS.Platform;
  /**
   * The configuration baked into a container build (`runtime-flavour.ts`). When present the
   * environment is read for `LOG_LEVEL` only: see `parseContainerConfig`.
   */
  readonly container?: ContainerBuild;
  /** Gateway URL inlined into a packaged non-container desktop bundle. */
  readonly bakedApiGatewayUrl?: string;
  /** Web app URL inlined into a packaged non-container desktop bundle. */
  readonly bakedWebAppUrl?: string;
}

const DEV_FLAG_PREFIX = 'TPI_DEV_';
const TUTOR_FAKE_MODE = 'TPI_TUTOR_FAKE_MODE';

const withoutTrailingSlashes = (value: string): string => value.trim().replace(/\/+$/, '');

/**
 * What a container build refuses to take from the environment: a URL or base path that disagrees
 * with the baked one, a `NODE_ENV` other than production, a secret store other than the volume, every
 * `TPI_DEV_*` flag and the fake tutor. Names only, never failing: the student's `-e` cannot break the
 * app, it just has no effect.
 */
function ignoredInContainerBuild(env: Env, build: ContainerBuild): readonly string[] {
  const ignored: string[] = [];
  const disagrees = (variable: string, expected: string): void => {
    const raw = env[variable]?.trim();
    if (raw !== undefined && raw !== '' && withoutTrailingSlashes(raw) !== expected) {
      ignored.push(variable);
    }
  };
  disagrees('API_GATEWAY_URL', build.apiGatewayUrl);
  disagrees('WEB_APP_URL', build.webAppUrl);
  disagrees('CHALLENGE_API_BASE_PATH', build.challengeApiBasePath);
  disagrees('NODE_ENV', 'production');
  disagrees(SECRET_STORE, 'volume');
  const flags = Object.keys(env)
    .filter((name) => name.startsWith(DEV_FLAG_PREFIX) || name === TUTOR_FAKE_MODE)
    .filter((name) => (env[name]?.trim() ?? '') !== '')
    .sort();
  return [...ignored, ...flags];
}

/**
 * A container build is configured by what was baked into the image (`TPI_ENV` at build time). The
 * session secrets always go to the volume store (a container has no keyring) and the production
 * `nodeEnv` keeps every environment-driven development path closed, demo or not.
 */
function parseContainerConfig(
  env: Env,
  build: ContainerBuild,
  platform: NodeJS.Platform | undefined,
): Result<AppConfig, readonly ConfigIssue[]> {
  const issues: ConfigIssue[] = [];
  const logLevel = oneOf(env, 'LOG_LEVEL', LOG_LEVELS, 'info', issues);
  if (platform !== 'linux') {
    issues.push({ variable: 'container', message: 'a container build only runs on Linux' });
  }
  if (issues.length > 0) return err(issues);
  const ignored = ignoredInContainerBuild(env, build);
  return ok({
    apiGatewayUrl: build.apiGatewayUrl,
    webAppUrl: build.webAppUrl,
    challengeApiBasePath: build.challengeApiBasePath,
    nodeEnv: 'production',
    logLevel,
    secretStore: 'volume',
    ...(ignored.length === 0 ? {} : { ignoredEnvironment: ignored }),
  });
}

function ignoredPackagedGatewayEnvironment(
  env: Env,
  bakedApiGatewayUrl: string,
): readonly string[] {
  const raw = env['API_GATEWAY_URL']?.trim();
  return raw !== undefined && raw !== '' && withoutTrailingSlashes(raw) !== bakedApiGatewayUrl
    ? ['API_GATEWAY_URL']
    : [];
}

/**
 * Validates environment variables into a typed config. Reports every problem at once.
 *
 * `API_GATEWAY_URL` carries the session token and the pairing code: it must be https in production
 * (the default when `NODE_ENV` is unset) and in any packaged build. Plain http is accepted only for
 * loopback hosts in development, which is how the app talks to the local mock server.
 */
export function parseConfig(
  env: Env,
  options: ConfigOptions = {},
): Result<AppConfig, readonly ConfigIssue[]> {
  if (options.container !== undefined) {
    return parseContainerConfig(env, options.container, options.platform);
  }
  const issues: ConfigIssue[] = [];
  const bakedApiGatewayUrl = options.packaged
    ? (options.bakedApiGatewayUrl ?? bakedPackagedGatewayUrl())
    : undefined;
  if (options.packaged && bakedApiGatewayUrl === undefined) {
    issues.push({ variable: 'API_GATEWAY_URL', message: 'is not baked into this packaged build' });
  }
  const nodeEnvIssues: ConfigIssue[] = [];
  const nodeEnv = oneOf(env, 'NODE_ENV', NODE_ENVS, 'production', nodeEnvIssues);
  const strict = options.packaged === true || nodeEnv === 'production';
  const apiGatewayUrl = parseHttpUrl(
    'API_GATEWAY_URL',
    bakedApiGatewayUrl ?? env['API_GATEWAY_URL'],
    issues,
    strict ? 'secure-only' : 'secure-unless-dev-loopback',
  );
  // A packaged app is opened from a link, so it has no environment: the web URL travels with the build.
  const bakedWebAppUrl = options.packaged
    ? (options.bakedWebAppUrl ?? bakedPackagedWebAppUrl())
    : undefined;
  const webAppUrl = parseHttpUrl('WEB_APP_URL', bakedWebAppUrl ?? env['WEB_APP_URL'], issues);
  issues.push(...nodeEnvIssues);
  const challengeApiBasePath = parseBasePath(
    'CHALLENGE_API_BASE_PATH',
    env['CHALLENGE_API_BASE_PATH'],
    CHALLENGE_API_BASE_PATH,
    issues,
  );
  const logLevel = oneOf(env, 'LOG_LEVEL', LOG_LEVELS, 'info', issues);
  const substitute = parseDevStackSubstitute(env, options.packaged === true, issues);
  const extractionImage = parseDevExtractionImage(env, options.packaged === true, issues);
  const localStackLayer = parseDevLocalStackLayer(env, options.packaged === true, issues);
  const provisionerScript = parseDevProvisionerScript(env, options.packaged === true, issues);
  const secretStore = parseSecretStore(env, options.platform, options.packaged === true, issues);
  const ignoredEnvironment =
    options.packaged && bakedApiGatewayUrl !== undefined
      ? ignoredPackagedGatewayEnvironment(env, bakedApiGatewayUrl)
      : [];
  return issues.length > 0
    ? err(issues)
    : ok({
        apiGatewayUrl,
        webAppUrl,
        challengeApiBasePath,
        nodeEnv,
        logLevel,
        ...(substitute === undefined ? {} : { devStackSubstitute: substitute }),
        ...(extractionImage === undefined ? {} : { devExtractionImage: extractionImage }),
        ...(localStackLayer === undefined ? {} : { devLocalStackLayer: localStackLayer }),
        ...(provisionerScript === undefined ? {} : { devProvisionerScript: provisionerScript }),
        ...(secretStore === undefined ? {} : { secretStore }),
        ...(ignoredEnvironment.length === 0 ? {} : { ignoredEnvironment }),
      });
}

/** Fail-fast loader: throws `ConfigError` naming every invalid variable. */
export function loadConfig(env: Env, options: ConfigOptions = {}): AppConfig {
  const result = parseConfig(env, options);
  if (!result.ok) {
    throw new ConfigError(result.error);
  }
  return result.value;
}
