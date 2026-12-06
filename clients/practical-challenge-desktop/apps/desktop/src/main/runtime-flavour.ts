/**
 * The runtime flavour of this build and what each flavour may do (container mode, see
 * `docs/container-mode.md`).
 *
 * - `development`: an unpackaged Electron running a development bundle (`__TPI_DEV_BUILD__`). Every
 *   development path is open: `.env`, `TPI_DEV_*`, the fake tutor, local `docker build` of the platform
 *   images, the fixture repository and plain http to a loopback backend.
 * - `packaged`: any other build that is not a container build. Production rules; the configuration
 *   still comes from the environment (the baked configuration of an installer is another unit).
 * - `container`: the app inside the Linux container of `docker/desktop/Dockerfile`. Production rules,
 *   and the backend and web URLs are BAKED into the bundle at build time (`TPI_ENV` selects a
 *   committed `packaging/environments/<name>.json`): the student's `-e` cannot change them.
 * - `container-demo`: a container build from a demo environment (`"demo": true`). It may seed the
 *   workspace from the fixture repository, talk to a loopback mock over http and use platform images
 *   that are already on the Docker host (it never builds them). The window says DEMO.
 *
 * The flavour comes from what the BUILD inlined (`__TPI_CONTAINER_BUILD__`), never from the
 * environment alone: the image also sets `TPI_RUNTIME=container`, and a disagreement is reported.
 *
 * This module has no imports on purpose: the build configuration (`electron.vite.config.ts`) loads it.
 */

export type RuntimeFlavour = 'development' | 'packaged' | 'container' | 'container-demo';

/** The configuration a container build carries, validated at build time and again at start. */
export interface ContainerBuild {
  /** Name of the environment file the image was built from (`demo-local`, `staging`, ...). */
  readonly environment: string;
  /** A demo environment: the build is the `container-demo` flavour. */
  readonly demo: boolean;
  /** API Gateway base URL without a trailing slash. */
  readonly apiGatewayUrl: string;
  /** Base URL of the web app without a trailing slash. */
  readonly webAppUrl: string;
  /** Base path of the challenge API. */
  readonly challengeApiBasePath: string;
}

export type ContainerBuildResult =
  | { readonly ok: true; readonly value: ContainerBuild }
  | { readonly ok: false; readonly errors: readonly string[] };

/** The image-level marker (`ENV TPI_RUNTIME=container` in the Dockerfile). */
export const RUNTIME_ENV = 'TPI_RUNTIME';
export const CONTAINER_RUNTIME = 'container';

/** The keys of an environment file; `downloadPageUrl` is read by the installer flavour only. */
const KNOWN_KEYS = [
  'environment',
  'demo',
  'placeholder',
  'apiGatewayUrl',
  'webAppUrl',
  'challengeApiBasePath',
  'downloadPageUrl',
];

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** `localhost`, `127.0.0.0/8` and `::1`: the only hosts a demo may reach without TLS. */
function isLoopbackHost(hostname: string): boolean {
  const host = hostname.toLowerCase();
  return host === 'localhost' || host === '[::1]' || /^127(?:\.\d{1,3}){3}$/.test(host);
}

function urlField(raw: unknown, key: string, demo: boolean, errors: string[]): string {
  const value = typeof raw === 'string' ? raw.trim() : '';
  if (value === '') {
    errors.push(`${key}: is required`);
    return '';
  }
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    errors.push(`${key}: must be an absolute https URL`);
    return '';
  }
  if (url.protocol !== 'http:' && url.protocol !== 'https:') {
    errors.push(`${key}: must use http or https`);
    return '';
  }
  if (url.username !== '' || url.password !== '') {
    errors.push(`${key}: must not embed credentials`);
    return '';
  }
  if (url.protocol === 'http:' && !(demo && isLoopbackHost(url.hostname))) {
    errors.push(
      `${key}: must use https (plain http to a loopback host is only allowed in a demo environment)`,
    );
    return '';
  }
  return value.replace(/\/+$/, '');
}

function basePathField(raw: unknown, errors: string[]): string {
  const value = typeof raw === 'string' ? raw.trim() : '';
  if (!/^\/[A-Za-z0-9._~/-]*$/.test(value) || value.includes('//')) {
    errors.push('challengeApiBasePath: must be a path that starts with / (for example /api/x)');
    return '';
  }
  return value.replace(/\/+$/, '');
}

/**
 * Validates the content of an environment file for a container build. Reports every problem at once.
 * A file that still holds placeholder values is refused: a container image is what students run.
 */
export function parseContainerEnvironment(raw: unknown): ContainerBuildResult {
  if (!isRecord(raw)) {
    return { ok: false, errors: ['the environment file must contain a JSON object'] };
  }
  const errors: string[] = [];
  for (const key of Object.keys(raw)) {
    if (!KNOWN_KEYS.includes(key)) errors.push(`${key} is not a known key`);
  }
  const environment = typeof raw['environment'] === 'string' ? raw['environment'].trim() : '';
  if (environment === '') errors.push('environment: is required');
  if (typeof raw['demo'] !== 'boolean') errors.push('demo: must be true or false');
  const demo = raw['demo'] === true;
  if (raw['placeholder'] !== undefined && typeof raw['placeholder'] !== 'boolean') {
    errors.push('placeholder: must be true or false');
  }
  if (raw['placeholder'] === true) {
    errors.push('placeholder: the environment still holds placeholder values (refused)');
  }
  const apiGatewayUrl = urlField(raw['apiGatewayUrl'], 'apiGatewayUrl', demo, errors);
  const webAppUrl = urlField(raw['webAppUrl'], 'webAppUrl', demo, errors);
  const challengeApiBasePath = basePathField(raw['challengeApiBasePath'], errors);
  if (raw['downloadPageUrl'] !== undefined) {
    urlField(raw['downloadPageUrl'], 'downloadPageUrl', demo, errors);
  }
  return errors.length > 0
    ? { ok: false, errors }
    : { ok: true, value: { environment, demo, apiGatewayUrl, webAppUrl, challengeApiBasePath } };
}

/** Lowercase letters, digits and dashes: a file name, never a path. */
const ENVIRONMENT_NAME = /^[a-z0-9][a-z0-9-]*$/;

/**
 * Build time: reads `<dir>/<name>.json` (the `TPI_ENV` build argument) and validates it. Throws a
 * message that names the file, so a bad build stops with the reason instead of baking nothing.
 */
export function loadContainerEnvironment(
  name: string,
  dir: string,
  readText: (file: string) => string,
): ContainerBuild {
  if (!ENVIRONMENT_NAME.test(name)) {
    throw new Error(
      `TPI_ENV must name an environment file in packaging/environments (lowercase letters, digits and dashes), got "${name}".`,
    );
  }
  const file = `${dir}/${name}.json`;
  let text: string;
  try {
    text = readText(file);
  } catch {
    throw new Error(`The environment file ${file} could not be read.`);
  }
  let raw: unknown;
  try {
    raw = JSON.parse(text);
  } catch {
    throw new Error(`The environment file ${file} is not valid JSON.`);
  }
  const result = parseContainerEnvironment(raw);
  if (!result.ok) {
    throw new Error(`The environment file ${file} is invalid: ${result.errors.join('; ')}`);
  }
  if (result.value.environment !== name) {
    throw new Error(
      `The environment file ${file} says it is "${result.value.environment}", not "${name}".`,
    );
  }
  return result.value;
}

declare const __TPI_CONTAINER_BUILD__: unknown;

/**
 * The container configuration inlined into this bundle, or `undefined` when the bundle is not a
 * container build (the constant is `null`, or not defined as in unit tests). A malformed constant is
 * reported, never treated as "not a container build".
 */
export function bakedContainerBuild(): ContainerBuildResult | undefined {
  if (typeof __TPI_CONTAINER_BUILD__ === 'undefined' || __TPI_CONTAINER_BUILD__ === null) {
    return undefined;
  }
  return parseContainerEnvironment(__TPI_CONTAINER_BUILD__);
}

export type ExecutionRuntime = 'docker' | 'vm';
export const DEFAULT_EXECUTION_RUNTIME: ExecutionRuntime = 'docker';

declare const __TPI_RUNTIME__: unknown;

/**
 * Returns the execution runtime ('docker' | 'vm') baked into the bundle at build time.
 * In packaged builds, this is the only source of truth and the environment is ignored (DSK-035).
 */
export function bakedExecutionRuntime(): ExecutionRuntime {
  if (
    typeof __TPI_RUNTIME__ === 'string' &&
    (__TPI_RUNTIME__ === 'vm' || __TPI_RUNTIME__ === 'docker')
  ) {
    return __TPI_RUNTIME__;
  }
  return DEFAULT_EXECUTION_RUNTIME;
}

export interface ExecutionRuntimeInputs {
  /** app.isPackaged */
  readonly appIsPackaged: boolean;
  /** Explicitly baked runtime (defaults to bakedExecutionRuntime()) */
  readonly bakedRuntime?: ExecutionRuntime;
  /** process.env.TPI_RUNTIME or candidate from environment */
  readonly envRuntime?: string | undefined;
}

export interface ExecutionRuntimeResolution {
  readonly runtime: ExecutionRuntime;
  readonly warnings: readonly string[];
}

/**
 * Resolves the execution runtime.
 * DSK-035: In packaged builds, the runtime is strictly decided at build time
 * and MUST NOT be read from the environment or any config.
 */
export function resolveExecutionRuntime(
  inputs: ExecutionRuntimeInputs,
): ExecutionRuntimeResolution {
  const baked = inputs.bakedRuntime ?? bakedExecutionRuntime();
  const envVal = inputs.envRuntime?.trim() ?? '';
  const warnings: string[] = [];

  if (inputs.appIsPackaged) {
    if (envVal !== '' && envVal !== baked && envVal !== CONTAINER_RUNTIME) {
      warnings.push(
        `${RUNTIME_ENV} is "${envVal}" in environment, but packaged builds strictly use build-time runtime "${baked}". Environment value is ignored.`,
      );
    }
    return { runtime: baked, warnings };
  }

  // Unpackaged/development: build-fixed runtime still takes precedence over environment
  if (envVal !== '' && envVal !== baked && envVal !== CONTAINER_RUNTIME) {
    warnings.push(
      `${RUNTIME_ENV}="${envVal}" in environment does not override build-fixed runtime "${baked}". Build-fixed runtime is used.`,
    );
  }
  return { runtime: baked, warnings };
}

export interface FlavourInputs {
  /** `app.isPackaged`. */
  readonly appIsPackaged: boolean;
  /** `isDevBuild()`: the bundle is a development build. */
  readonly devBuild: boolean;
  /** `bakedContainerBuild()`. */
  readonly container: ContainerBuildResult | undefined;
  /** `process.env.TPI_RUNTIME` (the image sets it; the student can override it with `-e`). */
  readonly envRuntime: string | undefined;
}

export interface FlavourResolution {
  readonly flavour: RuntimeFlavour;
  /** Present for the container flavours. */
  readonly container?: ContainerBuild;
  /** Disagreements that had no effect, for the log. */
  readonly warnings: readonly string[];
}

export type FlavourResult =
  | { readonly ok: true; readonly value: FlavourResolution }
  | { readonly ok: false; readonly error: string };

/**
 * Which flavour this run is. The build marker decides; the environment can only disagree (reported)
 * or claim a container flavour the build does not have (refused: the image was built wrong).
 */
export function resolveRuntimeFlavour(inputs: FlavourInputs): FlavourResult {
  const envRuntime = inputs.envRuntime?.trim() ?? '';
  if (inputs.container !== undefined) {
    if (!inputs.container.ok) {
      return {
        ok: false,
        error: `This container build carries an invalid configuration: ${inputs.container.errors.join('; ')}`,
      };
    }
    if (inputs.devBuild) {
      return {
        ok: false,
        error: 'A container build cannot also be a development build: rebuild the image.',
      };
    }
    const warnings =
      envRuntime === CONTAINER_RUNTIME
        ? []
        : [
            `${RUNTIME_ENV} is "${envRuntime}" but this is a container build: the environment value is ignored.`,
          ];
    const build = inputs.container.value;
    return {
      ok: true,
      value: {
        flavour: build.demo ? 'container-demo' : 'container',
        container: build,
        warnings,
      },
    };
  }
  if (envRuntime === CONTAINER_RUNTIME) {
    return {
      ok: false,
      error: `${RUNTIME_ENV}=container is set but this bundle is not a container build: build the image with docker/desktop/Dockerfile.`,
    };
  }
  const warnings =
    envRuntime === ''
      ? []
      : [`${RUNTIME_ENV} is "${envRuntime}", which this build does not use: it is ignored.`];
  const flavour: RuntimeFlavour =
    !inputs.appIsPackaged && inputs.devBuild ? 'development' : 'packaged';
  return { ok: true, value: { flavour, warnings } };
}

/**
 * Whether this run may register the `tpi-assessment://` handler with the operating system. Only a
 * RESOLVED desktop flavour does: a container has no desktop to register with, and a refused flavour
 * (for example `TPI_RUNTIME=container` on a bundle that is not a container build) falls back to the
 * packaged rules, which must not touch the host before the app exits with the error.
 */
export function registersProtocolHandler(result: FlavourResult): boolean {
  return result.ok && !flavourPolicy(result.value.flavour).bakedConfig;
}

export interface FlavourPolicy {
  readonly flavour: RuntimeFlavour;
  /**
   * The production rules of the session pipeline: https backend only, no loopback egress exception,
   * no fixture repository, platform images from the image lock, the release-readiness gate.
   */
  readonly productionRules: boolean;
  /**
   * Developer affordances driven by the environment: the repository `.env`, `ELECTRON_RENDERER_URL`,
   * `TPI_DEV_*`, `TPI_TUTOR_FAKE_MODE`, the Professor mode button. Development only.
   */
  readonly developmentAffordances: boolean;
  /**
   * Where the platform images come from: built locally from `images/` (`local-build`), the local
   * `*:dev` images that are already on the Docker host, never built (`local-present`), or pulled by
   * digest from the image lock compiled into the bundle (`lock`).
   */
  readonly imageSource: 'local-build' | 'local-present' | 'lock';
  /** The window shows a DEMO label. */
  readonly demoLabel: boolean;
  /** The configuration comes from the values baked into the bundle, not from the environment. */
  readonly bakedConfig: boolean;
}

/**
 * The network modes of the app's own container the container flavour works with (the
 * `network-mode` requirement check). `bridge` (Docker's default, the recommended command) needs the
 * editor relay (`needsEditorRelay`); `host` shares the Docker VM's loopback, where the editor is
 * published, and needs none. `default` is what Docker engines before v26 keep in
 * `HostConfig.NetworkMode` when the command has no `--network` (newer engines normalize it to
 * `bridge`), so it is the same recommended command. `none` and `container:<id>` cannot reach the
 * editor.
 */
export const CONTAINER_NETWORK_MODES: readonly string[] = ['bridge', 'default', 'host'];

/**
 * Whether the app container must relay the editor's published loopback port (C3): every mode but
 * `host`, whose loopback already is the Docker VM's. An unknown mode relays too (the `network-mode`
 * check fails it before any editor starts anyway).
 */
export function needsEditorRelay(networkMode: string | undefined): boolean {
  return networkMode !== 'host';
}

/** How Docker Desktop names the student's computer from inside a container. */
export const DOCKER_HOST_ALIAS = 'host.docker.internal';

export interface BackendRelay {
  readonly listenPort: number;
  readonly targetHost: string;
  readonly targetPort: number;
}

/**
 * Container demo only: the demo backend is a mock on the student's computer at a LOOPBACK address
 * (`http://127.0.0.1:8089`), and the container's loopback is not that computer (Docker Desktop's host
 * network is the VM's, not Windows'). The app relays that loopback port to `host.docker.internal`,
 * so every policy keeps seeing the loopback URL it was built with. Nothing for a real backend.
 */
export function demoBackendRelay(
  flavour: RuntimeFlavour,
  apiGatewayUrl: string,
): BackendRelay | undefined {
  if (flavour !== 'container-demo') return undefined;
  let url: URL;
  try {
    url = new URL(apiGatewayUrl);
  } catch {
    return undefined;
  }
  if (url.protocol !== 'http:' || !isLoopbackHost(url.hostname)) return undefined;
  const port = url.port === '' ? 80 : Number(url.port);
  return { listenPort: port, targetHost: DOCKER_HOST_ALIAS, targetPort: port };
}

export function flavourPolicy(flavour: RuntimeFlavour): FlavourPolicy {
  switch (flavour) {
    case 'development':
      return {
        flavour,
        productionRules: false,
        developmentAffordances: true,
        imageSource: 'local-build',
        demoLabel: false,
        bakedConfig: false,
      };
    case 'packaged':
      return {
        flavour,
        productionRules: true,
        developmentAffordances: false,
        imageSource: 'lock',
        demoLabel: false,
        bakedConfig: false,
      };
    case 'container':
      return {
        flavour,
        productionRules: true,
        developmentAffordances: false,
        imageSource: 'lock',
        demoLabel: false,
        bakedConfig: true,
      };
    case 'container-demo':
      return {
        flavour,
        productionRules: false,
        developmentAffordances: false,
        imageSource: 'local-present',
        demoLabel: true,
        bakedConfig: true,
      };
  }
}
