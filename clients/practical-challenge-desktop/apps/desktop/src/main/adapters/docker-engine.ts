import { StringDecoder } from 'node:string_decoder';
import { isDigest, parsePinnedImage } from '@tpi/contracts';
import {
  INHIBIT_IPV4_OPTION,
  PortError,
  ROLE_LABEL_KEY,
  SERVICE_FORWARDER_NETWORK_ROLE,
  SESSION_LABEL_KEY,
  serviceForwarderNetworkName,
  isValidSessionId,
  isVolumeUsableBy,
  assertAttachAllowed,
  assertGitControlAttachAllowed,
  assertContainerSpecAllowed,
  assertNetworkIsolation,
  assertSessionLabels,
  isSafeResourceRef,
  type AttachedProcess,
  type AttachedControlProcess,
  type AttachRequest,
  type CancellationToken,
  type ContainerEnginePort,
  type ContainerInfo,
  type ContainerLogs,
  type ContainerSpec,
  type ContainerState,
  type ImageInfo,
  type Labels,
  type LogOptions,
  type LogStream,
  type NetworkInfo,
  type NetworkSpec,
  type ResourceFilter,
  type ResourceRef,
  type VolumeInfo,
  type VolumeSpec,
} from '@tpi/core';
import {
  API_GATEWAY_ROLE,
  EDITOR_GATEWAY_NETWORK_ROLE,
  PREVIEW_GATEWAY_ROLE,
  editorGatewayResourceNames,
} from './docker-editor-gateway';
import { SOCKET_PERMISSION_DENIED, createDockerProbe, type DockerProbeDeps } from './docker-probe';
import {
  decodeOutput,
  interactiveCommand,
  binaryInteractiveCommand,
  streamCommand,
  summarize,
  type CommandResult,
  type InteractiveRunner,
  type BinaryInteractiveRunner,
  type StreamRunner,
} from './exec';

export interface DockerEngineDeps extends DockerProbeDeps {
  /** Streaming runner for `docker logs --follow`; defaults to a real `spawn`. */
  readonly stream?: StreamRunner;
  /** Interactive runner for `docker exec -i`; defaults to a real `spawn` with piped stdin. */
  readonly interactive?: InteractiveRunner;
  readonly binaryInteractive?: BinaryInteractiveRunner;
}

const SHORT_TIMEOUT_MS = 30_000;
const STOP_GRACE_SEC = 10;
const PULL_TIMEOUT_MS = 10 * 60_000;
const WAIT_TIMEOUT_MS = 60 * 60_000;
const SIGNAL = /^[A-Z][A-Z0-9]{1,15}$/;
const CONTAINER_ID = /^[0-9a-f]{64}$/;
/** An absolute POSIX path with no character that could add a mount option (comma, colon). */
const SAFE_MOUNTPOINT = /^\/[A-Za-z0-9_./-]+$/;

/** Capped log store: a container can never grow an unbounded json-file on the host disk. */
const LOG_DRIVER_ARGS = [
  '--log-driver',
  'local',
  '--log-opt',
  'max-size=10m',
  '--log-opt',
  'max-file=3',
] as const;

type ResourceKind = 'container' | 'network' | 'volume';

const UNAVAILABLE =
  /cannot connect to the docker daemon|is the docker daemon running|error during connect|daemon is not running|docker desktop is unable to start|the system cannot find the file specified/i;
const NOT_FOUND = /no such (container|network|volume|image|object)|not found|manifest unknown/i;
/**
 * A published port that could not be bound: the host port belongs to another process or container.
 * It is a conflict, not an `unknown` (RUN-006): the caller must not pick another port silently.
 */
const PORT_TAKEN =
  /port is already allocated|address already in use|ports are not available|bind for .+ failed/i;
const CONFLICT =
  /already exists|already in use|is in use|has active endpoints|conflict|is being removed|is not running/i;
const DENIED = /denied|unauthorized|forbidden/i;
/** `docker network create` when the default address pools are all subnetted (too many networks). */
const ADDRESS_POOL_EXHAUSTED =
  /all predefined address pools have been fully subnetted|could not find an available, non-overlapping ipv4 address pool/i;
/**
 * What the CLI prints when the engine (or its VM) runs out of disk. Any command can hit it: a pull,
 * a volume, a network or a container creation. It is classified as `disk-full` by every operation so
 * the student gets the disk message instead of a generic failure.
 */
const DISK_FULL = /no space left on device|not enough space|disk quota exceeded/i;
const PULL_RATE_LIMITED =
  /toomanyrequests|rate limit|too many requests|unexpected http status: (?:429|50[0-9])|service unavailable|bad gateway|gateway time-?out/i;
const PULL_NETWORK =
  /dial tcp|no such host|server misbehaving|i\/o timeout|tls handshake timeout|connection (?:refused|reset)|network is unreachable|no route to host|context deadline exceeded|client.timeout|proxyconnect|unexpected eof|temporary failure in name resolution|failed to do request/i;
/**
 * A create that failed because the pinned reference could not be resolved as an image (not because
 * of a name conflict, a missing volume/network, or any other guard). Only this kind of failure may
 * fall back to the locally present image id; every other error is rethrown untouched.
 */
const IMAGE_UNRESOLVED =
  /pull access denied|repository does not exist|manifest unknown|manifest for .+ not found|not found: manifest|no such image|unable to find image|failed to resolve reference|failed to resolve image|repository .+ not found|does not exist on the (?:local|default)/i;

/**
 * Like `classify`, for `docker pull`: the registry and the network fail in ways the generic table
 * would call `unknown`, and a pull is the one call whose failure the student can often fix (free disk
 * space, reconnect) or wait out (a throttling registry). The daemon being down stays `unavailable`.
 */
function classifyPull(stderr: string, action: string): PortError {
  const detail = stderr === '' ? 'no error output' : stderr;
  const message = `Docker failed to ${action}: ${detail}`;
  if (SOCKET_PERMISSION_DENIED.test(stderr)) return new PortError('permission', message);
  if (UNAVAILABLE.test(stderr)) return new PortError('unavailable', message);
  if (DISK_FULL.test(stderr)) return new PortError('disk-full', message);
  if (NOT_FOUND.test(stderr)) return new PortError('not-found', message);
  if (PULL_RATE_LIMITED.test(stderr)) return new PortError('rate-limited', message);
  if (PULL_NETWORK.test(stderr)) return new PortError('network', message);
  return classify(stderr, action);
}

/** Translates a failed docker invocation into a typed `PortError`. */
function toPortError(
  result: CommandResult,
  action: string,
  classifier: (stderr: string, action: string) => PortError = classify,
): PortError {
  if (result.failure === 'not-found') {
    return new PortError('unavailable', 'The docker CLI was not found.');
  }
  if (result.failure === 'timeout') {
    return new PortError('timeout', `Docker timed out while trying to ${action}.`);
  }
  if (result.failure === 'aborted') {
    return new PortError('timeout', `Docker was cancelled while trying to ${action}.`);
  }
  return classifier(summarize(decodeOutput(result.stderr)), action);
}

function classify(stderr: string, action: string): PortError {
  const detail = stderr === '' ? 'no error output' : stderr;
  const message = `Docker failed to ${action}: ${detail}`;
  if (SOCKET_PERMISSION_DENIED.test(stderr)) return new PortError('permission', message);
  if (UNAVAILABLE.test(stderr)) return new PortError('unavailable', message);
  if (DISK_FULL.test(stderr)) return new PortError('disk-full', message);
  if (NOT_FOUND.test(stderr)) return new PortError('not-found', message);
  if (PORT_TAKEN.test(stderr)) {
    return new PortError(
      'conflict',
      `${message}. The loopback host port is already in use; free it or change the declared port (RUN-006).`,
    );
  }
  if (ADDRESS_POOL_EXHAUSTED.test(stderr)) {
    return new PortError(
      'address-pool-exhausted',
      `${message}. Docker has no free address pool for a new network: remove unused networks (docker network prune) or configure smaller default-address-pools.`,
    );
  }
  if (CONFLICT.test(stderr)) return new PortError('conflict', message);
  if (DENIED.test(stderr)) return new PortError('denied', message);
  return new PortError('unknown', message);
}

function assertRef(value: string, what: string): void {
  if (!isSafeResourceRef(value)) {
    throw new PortError('denied', `${what} "${value}" is not a valid Docker name or id`);
  }
}

/** Bridges the core cancellation token to the platform `AbortSignal` `execFile` understands. */
function toAbortSignal(token: CancellationToken): AbortSignal {
  const controller = new AbortController();
  token.onAbort(() => {
    controller.abort();
  });
  return controller.signal;
}

function labelArgs(labels: Labels): string[] {
  return Object.entries(labels).flatMap(([key, value]) => ['--label', `${key}=${value}`]);
}

function filterArgs(filter: ResourceFilter): string[] {
  const exact = Object.entries(filter.labels ?? {}).map(([k, v]) => `label=${k}=${v}`);
  const keys = (filter.hasLabelKeys ?? []).map((k) => `label=${k}`);
  return [...exact, ...keys].flatMap((expression) => ['--filter', expression]);
}

const asLabels = (value: unknown): Labels => {
  if (value === null || typeof value !== 'object') return {};
  const labels: Record<string, string> = {};
  for (const [key, v] of Object.entries(value as Record<string, unknown>)) {
    if (typeof v === 'string') labels[key] = v;
  }
  return labels;
};

const asString = (value: unknown, fallback = ''): string =>
  typeof value === 'string' ? value : fallback;

const STATES: Readonly<Record<string, ContainerState>> = {
  created: 'created',
  running: 'running',
  exited: 'exited',
  dead: 'dead',
};

/** `docker image inspect` answers an array with one object; this is the part the app reads. */
function toImageInfo(out: string): ImageInfo {
  let first: unknown;
  try {
    const parsed: unknown = JSON.parse(out);
    first = Array.isArray(parsed) ? (parsed as unknown[])[0] : undefined;
  } catch (cause) {
    throw new PortError('invalid-response', 'Unreadable image description from Docker.', { cause });
  }
  const raw = (typeof first === 'object' && first !== null ? first : {}) as {
    Id?: unknown;
    RepoDigests?: unknown;
    Size?: unknown;
  };
  const id = asString(raw.Id);
  if (id === '') {
    throw new PortError('invalid-response', 'Docker described an image without an id.');
  }
  const repoDigests = Array.isArray(raw.RepoDigests)
    ? (raw.RepoDigests as unknown[]).filter((d): d is string => typeof d === 'string')
    : [];
  return {
    id,
    repoDigests,
    ...(typeof raw.Size === 'number' && raw.Size >= 0 ? { sizeBytes: raw.Size } : {}),
  };
}

interface RawContainer {
  Id?: unknown;
  Name?: unknown;
  Config?: { Image?: unknown; Labels?: unknown } | null;
  State?: {
    Status?: unknown;
    ExitCode?: unknown;
    OOMKilled?: unknown;
    Health?: { Status?: unknown } | null;
  } | null;
  NetworkSettings?: { Networks?: unknown; Ports?: unknown } | null;
}

/** IPv4 address of the container on each attached network, read from the daemon. */
function toAddresses(raw: RawContainer): Readonly<Record<string, string>> | undefined {
  const networks = raw.NetworkSettings?.Networks;
  if (networks === null || typeof networks !== 'object') return undefined;
  const addresses: Record<string, string> = {};
  for (const [name, value] of Object.entries(networks as Record<string, unknown>)) {
    const address = (value as { IPAddress?: unknown } | null)?.IPAddress;
    if (typeof address === 'string' && address !== '') addresses[name] = address;
  }
  return Object.keys(addresses).length === 0 ? undefined : addresses;
}

/** Loopback bindings of the container, as `docker inspect` reports them (`"8080/tcp": [{HostIp, HostPort}]`). */
function toPublishedPorts(raw: RawContainer): ContainerInfo['publishedPorts'] {
  const ports = raw.NetworkSettings?.Ports;
  if (ports === null || typeof ports !== 'object') return undefined;
  const published: { containerPort: number; hostPort: number; protocol: 'tcp' | 'udp' }[] = [];
  for (const [key, bindings] of Object.entries(ports as Record<string, unknown>)) {
    const [portText, protocol] = key.split('/');
    const containerPort = Number(portText);
    if ((protocol !== 'tcp' && protocol !== 'udp') || !Number.isInteger(containerPort)) continue;
    if (!Array.isArray(bindings)) continue;
    for (const binding of bindings as ({ HostIp?: unknown; HostPort?: unknown } | null)[]) {
      const hostPort = Number(binding?.HostPort);
      if (binding?.HostIp === '127.0.0.1' && Number.isInteger(hostPort) && hostPort > 0) {
        published.push({ containerPort, hostPort, protocol });
      }
    }
  }
  return published.length === 0 ? undefined : published;
}

function toContainerInfo(raw: RawContainer): ContainerInfo {
  const health = asString(raw.State?.Health?.Status);
  const exitCode = raw.State?.ExitCode;
  const addresses = toAddresses(raw);
  const publishedPorts = toPublishedPorts(raw);
  return {
    id: asString(raw.Id),
    name: asString(raw.Name).replace(/^\//, ''),
    image: asString(raw.Config?.Image),
    state: STATES[asString(raw.State?.Status)] ?? 'unknown',
    ...(typeof exitCode === 'number' && raw.State?.Status === 'exited' ? { exitCode } : {}),
    ...(raw.State?.OOMKilled === true ? { oomKilled: true } : {}),
    ...(health === 'starting' || health === 'healthy' || health === 'unhealthy' ? { health } : {}),
    ...(addresses === undefined ? {} : { addresses }),
    ...(publishedPorts === undefined ? {} : { publishedPorts }),
    labels: asLabels(raw.Config?.Labels),
  };
}

/**
 * Docker adapter behind `ContainerEnginePort`. It drives the `docker` CLI through `execFile`
 * (argument vector, never a shell string), so the user's active Docker context is honoured and
 * the app handles no socket or pipe. Every create path goes through the policy guards of
 * `@tpi/core`: nothing privileged, no host network, no socket, no host paths, always labelled.
 */
export function createDockerEngine(deps: DockerEngineDeps): ContainerEnginePort {
  const probe = createDockerProbe(deps);
  const stream = deps.stream ?? streamCommand;
  const interactive = deps.interactive ?? interactiveCommand;
  const binaryInteractive = deps.binaryInteractive ?? binaryInteractiveCommand;

  async function docker(
    args: readonly string[],
    action: string,
    timeoutMs = SHORT_TIMEOUT_MS,
    env?: Readonly<Record<string, string>>,
    signal?: CancellationToken,
    classifier?: (stderr: string, action: string) => PortError,
  ): Promise<string> {
    const result = await deps.run('docker', args, {
      timeoutMs,
      ...(env === undefined ? {} : { env }),
      ...(signal === undefined ? {} : { signal: toAbortSignal(signal) }),
    });
    if (result.exitCode !== 0 || result.failure !== undefined) {
      throw toPortError(result, action, classifier);
    }
    return decodeOutput(result.stdout);
  }

  /** `docker <kind> inspect` for several ids; tolerates ids that vanished in the meantime. */
  async function inspectMany(kind: ResourceKind, ids: readonly string[]): Promise<unknown[]> {
    if (ids.length === 0) return [];
    for (const id of ids) assertRef(id, `${kind} reference`);
    const result = await deps.run('docker', [kind, 'inspect', ...ids], {
      timeoutMs: SHORT_TIMEOUT_MS,
    });
    if (result.failure === 'not-found' || result.failure === 'timeout') {
      throw toPortError(result, `inspect ${kind}`);
    }
    try {
      const parsed: unknown = JSON.parse(decodeOutput(result.stdout));
      if (Array.isArray(parsed)) return parsed as unknown[];
    } catch {
      // fall through to the error below
    }
    throw toPortError(result, `inspect ${kind}`);
  }

  async function listIds(args: readonly string[], action: string): Promise<string[]> {
    const out = await docker(args, action);
    return out.split(/\s+/).filter((line) => line !== '');
  }

  async function imageDigests(image: string): Promise<readonly string[]> {
    if (image.startsWith('-'))
      throw new PortError('denied', 'Image references must not start with a flag.');
    const out = await docker(
      ['image', 'inspect', '--format', '{{json .RepoDigests}}', image],
      `inspect image ${image}`,
    );
    try {
      const parsed: unknown = JSON.parse(out);
      return Array.isArray(parsed) ? parsed.filter((d): d is string => typeof d === 'string') : [];
    } catch (cause) {
      throw new PortError('invalid-response', 'Unreadable image digests from Docker.', { cause });
    }
  }

  /**
   * True only when a `docker create` failure is an image-RESOLUTION failure: the daemon could not
   * find or pull the pinned reference. A name conflict, a missing volume or network, or any other
   * guard refusal is NOT this, so it never reaches the local-id fallback.
   */
  function isImageResolutionFailure(error: PortError): boolean {
    return IMAGE_UNRESOLVED.test(error.message);
  }

  /**
   * The bare `sha256:<id>` of a locally present image whose id equals the pinned digest, or
   * `undefined`. Used only when this engine cannot resolve `repository@sha256:<image id>` because it
   * uses the classic (`overlay2`) image store: the image id is the same immutable content, so
   * creating from `sha256:<id>` does not weaken the digest pinning of `assertContainerSpecAllowed`.
   */
  async function localImageId(image: string): Promise<string | undefined> {
    const pinned = parsePinnedImage(image);
    if (!pinned.ok) return undefined;
    try {
      const out = (
        await docker(
          ['image', 'inspect', '--format', '{{.Id}}', pinned.value.digest],
          `inspect local image ${pinned.value.digest}`,
        )
      ).trim();
      return out === pinned.value.digest ? pinned.value.digest : undefined;
    } catch {
      return undefined;
    }
  }

  async function localPlatformImageId(image: string): Promise<string | undefined> {
    const pinned = parsePinnedImage(image);
    if (
      !pinned.ok ||
      !['tpi-ide', 'tpi-egress-proxy', 'tpi-editor-gateway'].includes(pinned.value.repository)
    ) {
      return undefined;
    }
    return localImageId(image);
  }

  /**
   * A volume mounted by a container must exist and be usable by it: the same session's, or the
   * workspace volume of the container's own attempt (DSK-017, `isVolumeUsableBy`). Nothing else.
   */
  async function assertMountsOwned(spec: ContainerSpec): Promise<void> {
    const mounts = spec.mounts ?? [];
    const found = (await inspectMany(
      'volume',
      mounts.map((m) => m.volume),
    )) as { Name?: unknown; Labels?: unknown }[];
    for (const mount of mounts) {
      const volume = found.find((v) => v.Name === mount.volume);
      if (volume === undefined) {
        throw new PortError('not-found', `Volume "${mount.volume}" does not exist.`);
      }
      if (!isVolumeUsableBy(asLabels(volume.Labels), spec.labels)) {
        throw new PortError(
          'denied',
          `Volume "${mount.volume}" does not belong to the session or the attempt of the container.`,
        );
      }
    }
  }

  /**
   * `docker volume create` options for an overlayfs view over `backing`. The paths come from the
   * backing volume's own mountpoint (as reported by the daemon), never from the caller, so this
   * cannot be bent into a host path mount.
   */
  async function overlayDriverArgs(backing: string, spec: VolumeSpec): Promise<string[]> {
    assertRef(backing, 'backing volume');
    const [found] = (await inspectMany('volume', [backing])) as {
      Name?: unknown;
      Labels?: unknown;
      Mountpoint?: unknown;
    }[];
    if (found === undefined) {
      throw new PortError('not-found', `Volume "${backing}" does not exist.`);
    }
    if (!isVolumeUsableBy(asLabels(found.Labels), spec.labels)) {
      throw new PortError(
        'denied',
        `Volume "${backing}" does not belong to the session or the attempt of the volume.`,
      );
    }
    const mountpoint = asString(found.Mountpoint);
    if (!SAFE_MOUNTPOINT.test(mountpoint)) {
      throw new PortError('invalid-response', `Unusable mountpoint reported for "${backing}".`);
    }
    return [
      '--driver',
      'local',
      '--opt',
      'type=overlay',
      '--opt',
      'device=overlay',
      '--opt',
      `o=nosuid,nodev,lowerdir=${mountpoint}/lower,upperdir=${mountpoint}/upper,workdir=${mountpoint}/work`,
    ];
  }

  /**
   * A container's user-defined networks must exist and belong to the same session. `none` is the
   * only built-in that is allowed (no route at all) and needs no lookup.
   */
  async function assertNetworkOwned(spec: ContainerSpec): Promise<void> {
    const names = [spec.network, ...(spec.extraNetworks ?? [])].filter(
      (name): name is string => name !== undefined && name.toLowerCase() !== 'none',
    );
    if (names.length === 0) return;
    const sessionId = spec.labels[SESSION_LABEL_KEY];
    const found = (await inspectMany('network', names)) as { Name?: unknown; Labels?: unknown }[];
    for (const name of names) {
      const network = found.find((n) => n.Name === name);
      if (network === undefined) {
        throw new PortError('not-found', `Network "${name}" does not exist.`);
      }
      if (asLabels(network.Labels)[SESSION_LABEL_KEY] !== sessionId) {
        throw new PortError(
          'denied',
          `Network "${name}" does not belong to the session of the container.`,
        );
      }
      if (spec.labels['tpi.role'] === 'git-relay') {
        const verified = await inspectNetwork(name);
        if (!verified.internal || !verified.hostIsolated) {
          throw new PortError(
            'denied',
            `Git relay network "${name}" must be internal and host-isolated.`,
          );
        }
      }
    }
  }

  async function inspectNetwork(name: string): Promise<NetworkInfo> {
    const [raw] = await inspectMany('network', [name]);
    if (raw === undefined) throw new PortError('not-found', `Network "${name}" does not exist.`);
    const r = raw as {
      Id?: unknown;
      Name?: unknown;
      Internal?: unknown;
      Options?: unknown;
      Labels?: unknown;
    };
    const options = (
      typeof r.Options === 'object' && r.Options !== null ? r.Options : {}
    ) as Record<string, unknown>;
    return {
      id: asString(r.Id),
      name: asString(r.Name),
      internal: r.Internal === true,
      hostIsolated: options[INHIBIT_IPV4_OPTION] === 'true',
      labels: asLabels(r.Labels),
    };
  }

  async function inspectVolume(name: string): Promise<VolumeInfo> {
    const [raw] = await inspectMany('volume', [name]);
    if (raw === undefined) throw new PortError('not-found', `Volume "${name}" does not exist.`);
    const r = raw as {
      Name?: unknown;
      Driver?: unknown;
      Mountpoint?: unknown;
      Options?: unknown;
      Labels?: unknown;
    };
    const options: Record<string, string> = {};
    if (typeof r.Options === 'object' && r.Options !== null) {
      for (const [key, value] of Object.entries(r.Options)) {
        if (typeof value === 'string') options[key] = value;
      }
    }
    return {
      name: asString(r.Name),
      driver: asString(r.Driver),
      mountpoint: asString(r.Mountpoint),
      labels: asLabels(r.Labels),
      options,
    };
  }

  function createArgs(spec: ContainerSpec): string[] {
    // The published platform images and toolchains currently target linux/amd64 only.
    const args = [
      'create',
      '--platform=linux/amd64',
      '--name',
      spec.name,
      ...LOG_DRIVER_ARGS,
      ...labelArgs(spec.labels),
    ];
    if (spec.user !== undefined) args.push('--user', spec.user);
    if (spec.workdir !== undefined) args.push('--workdir', spec.workdir);
    if (spec.entrypoint !== undefined) args.push('--entrypoint', spec.entrypoint);
    for (const [key, value] of Object.entries(spec.env ?? {}))
      args.push('--env', `${key}=${value}`);
    // No value: the CLI reads it from its own environment (see `createContainer`).
    for (const key of Object.keys(spec.secretEnv ?? {})) args.push('--env', key);
    if (spec.ideSecret !== undefined) args.push('--env', 'TPI_IDE_SECRET');
    if (spec.network !== undefined) args.push('--network', spec.network);
    if (spec.networkAlias !== undefined) args.push('--network-alias', spec.networkAlias);
    for (const m of spec.mounts ?? []) {
      args.push(
        '--mount',
        `type=volume,source=${m.volume},target=${m.target}${m.readOnly === true ? ',readonly' : ''}${m.noCopy === true ? ',volume-nocopy' : ''}`,
      );
    }
    // Always read-only: the content belongs to an image, never to the container.
    for (const m of spec.imageMounts ?? []) {
      args.push(
        '--mount',
        `type=image,source=${m.image},target=${m.target}${m.subpath === undefined ? '' : `,image-subpath=${m.subpath}`},readonly`,
      );
    }
    for (const t of spec.tmpfs ?? []) {
      const size = t.sizeMb === undefined ? '' : `,size=${String(t.sizeMb)}m`;
      const owner =
        (t.uid === undefined ? '' : `,uid=${String(t.uid)}`) +
        (t.gid === undefined ? '' : `,gid=${String(t.gid)}`) +
        (t.mode === undefined ? '' : `,mode=${t.mode}`);
      args.push(
        '--tmpfs',
        `${t.target}:rw,nosuid,nodev${t.exec === true ? ',exec' : ''}${size}${owner}`,
      );
    }
    for (const p of spec.ports ?? []) {
      const host = p.hostPort === 0 ? '' : String(p.hostPort);
      args.push('--publish', `${p.hostIp}:${host}:${String(p.containerPort)}/${p.protocol}`);
    }
    const limits = spec.limits;
    if (limits?.cpus !== undefined) args.push('--cpus', String(limits.cpus));
    if (limits?.memoryMb !== undefined) {
      // Same value for swap: the container cannot spill past its memory limit.
      args.push(
        '--memory',
        `${String(limits.memoryMb)}m`,
        '--memory-swap',
        `${String(limits.memoryMb)}m`,
      );
    }
    if (limits?.memoryReservationMb !== undefined) {
      // A soft limit: what the container keeps when the VM is short of memory (decision D5).
      args.push(`--memory-reservation=${String(limits.memoryReservationMb)}m`);
    }
    if (limits?.pids !== undefined) args.push('--pids-limit', String(limits.pids));
    if (spec.readOnlyRootFs === true) args.push('--read-only');
    if (spec.dropAllCapabilities === true) args.push('--cap-drop', 'ALL');
    if (spec.noNewPrivileges === true) args.push('--security-opt', 'no-new-privileges');
    args.push(spec.image, ...(spec.command ?? []));
    return args;
  }

  async function inspectOne(id: string): Promise<ContainerInfo> {
    const [raw] = await inspectMany('container', [id]);
    if (raw === undefined) {
      throw new PortError('not-found', `No such container: ${id}`);
    }
    return toContainerInfo(raw as RawContainer);
  }

  async function connectGitNetwork(
    containerId: string,
    network: string,
    sessionId: string,
  ): Promise<void> {
    assertRef(containerId, 'container id');
    assertRef(network, 'network name');
    if (network !== `tpi-git-${sessionId}`) {
      throw new PortError('denied', 'Git containers may join only their session Git network.');
    }
    const [container, target] = await Promise.all([
      inspectOne(containerId),
      inspectNetwork(network),
    ]);
    if (
      container.labels[SESSION_LABEL_KEY] !== sessionId ||
      !['ide', 'git-relay'].includes(container.labels['tpi.role'] ?? '') ||
      container.state !== 'running' ||
      target.labels[SESSION_LABEL_KEY] !== sessionId ||
      !target.internal ||
      !target.hostIsolated
    ) {
      throw new PortError(
        'denied',
        'Only a running session IDE or Git relay may join its isolated Git network.',
      );
    }
    await docker(
      ['network', 'connect', network, containerId],
      `connect ${containerId} to ${network}`,
    );
    const after = await inspectOne(containerId);
    if (after.labels[SESSION_LABEL_KEY] !== sessionId || after.state !== 'running') {
      throw new PortError('denied', 'Container ownership changed during Git network attachment.');
    }
  }

  /** Refuses anything but an editor/preview/API gateway network of this very session. */
  function assertEditorNetworkRef(containerId: string, network: string, sessionId: string): void {
    assertRef(containerId, 'container id');
    assertRef(network, 'network name');
    const legacyNetwork = editorGatewayResourceNames(sessionId).network; // tpi-edg-{sessionId}
    const newNetwork = `tpi-edg-editor-gateway-${sessionId}`; // tpi-edg-editor-gateway-{sessionId}
    const previewNetwork = `tpi-edg-${PREVIEW_GATEWAY_ROLE}-${sessionId}`;
    const apiNetwork = `tpi-edg-${API_GATEWAY_ROLE}-${sessionId}`;
    // One bridge per backend preview: `tpi-pvnw-<sessionId>-<token>`. The labels stay the authority.
    // The API tab keeps one bridge per component the same way: `tpi-apnw-<sessionId>-<token>`.
    const instancePrefixes = [`tpi-pvnw-${sessionId}-`, `tpi-apnw-${sessionId}-`];
    const instancedPreview = instancePrefixes.some(
      (prefix) =>
        network.startsWith(prefix) &&
        /^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(network.slice(prefix.length)),
    );
    if (
      !isValidSessionId(sessionId) ||
      !(
        instancedPreview ||
        [
          legacyNetwork,
          newNetwork,
          previewNetwork,
          apiNetwork,
          serviceForwarderNetworkName(sessionId),
        ].includes(network)
      )
    ) {
      throw new PortError(
        'denied',
        'The app container may join only the editor gateway or forwarder network of its session.',
      );
    }
  }

  function isEditorNetworkOf(labels: Labels, sessionId: string): boolean {
    return (
      labels[SESSION_LABEL_KEY] === sessionId &&
      [
        EDITOR_GATEWAY_NETWORK_ROLE,
        `${PREVIEW_GATEWAY_ROLE}-network`,
        `${API_GATEWAY_ROLE}-network`,
        SERVICE_FORWARDER_NETWORK_ROLE,
      ].includes(labels[ROLE_LABEL_KEY] ?? '')
    );
  }

  async function connectContainerToEditorNetwork(
    containerId: string,
    network: string,
    sessionId: string,
  ): Promise<void> {
    assertEditorNetworkRef(containerId, network, sessionId);
    const [container, target] = await Promise.all([
      inspectOne(containerId),
      inspectNetwork(network),
    ]);
    // The app container is not part of any session, so it carries no session label: a container of
    // a session (IDE, toolchain, proxy, gateway) never joins this network.
    if (
      container.labels[SESSION_LABEL_KEY] !== undefined ||
      container.state !== 'running' ||
      !isEditorNetworkOf(target.labels, sessionId) ||
      target.internal
    ) {
      throw new PortError(
        'denied',
        'Only the running app container may join the editor gateway network of its session.',
      );
    }
    // Joining is idempotent: the app container stays on the network while any server run of the
    // session needs it, so a later run finds it already attached.
    if (container.addresses?.[network] === undefined) {
      try {
        await docker(
          ['network', 'connect', network, containerId],
          `connect ${containerId} to ${network}`,
        );
      } catch (error) {
        // Two runs can race past the check above: Docker then refuses the second endpoint. That is
        // success only when the container really is on this very network; any other error stands.
        if (
          !(error instanceof PortError) ||
          !ENDPOINT_EXISTS.test(error.message) ||
          (await inspectOne(containerId)).addresses?.[network] === undefined
        ) {
          throw error;
        }
      }
    }
    const after = await inspectOne(containerId);
    if (after.labels[SESSION_LABEL_KEY] !== undefined || after.state !== 'running') {
      throw new PortError(
        'denied',
        'Container ownership changed during editor gateway network attachment.',
      );
    }
  }

  /** Docker's refusal to connect a container that already has an endpoint on the network. */
  const ENDPOINT_EXISTS = /endpoint with name .+ already exists in network/i;

  /** `--force` also detaches an endpoint of a container that is stopped or being removed. */
  const NOT_THERE = /is not connected|no such (container|network)|not found/i;

  async function disconnectEndpoint(network: string, containerId: string): Promise<void> {
    try {
      await docker(
        ['network', 'disconnect', '--force', network, containerId],
        `disconnect ${containerId} from ${network}`,
      );
    } catch (error) {
      // Already gone is what was asked for.
      if (error instanceof PortError && NOT_THERE.test(error.message)) return;
      throw error;
    }
  }

  async function disconnectContainerFromEditorNetwork(
    containerId: string,
    network: string,
    sessionId: string,
  ): Promise<void> {
    assertEditorNetworkRef(containerId, network, sessionId);
    let target: NetworkInfo;
    try {
      target = await inspectNetwork(network);
    } catch (error) {
      if (error instanceof PortError && error.code === 'not-found') return;
      throw error;
    }
    if (!isEditorNetworkOf(target.labels, sessionId)) {
      throw new PortError(
        'denied',
        'Only the editor gateway network of the session may be left this way.',
      );
    }
    await disconnectEndpoint(network, containerId);
  }

  /**
   * An editor gateway network that a crashed app left behind still has the app container attached,
   * which makes `docker network rm` fail. Detach what is still on it (the gateway container is
   * removed before) and remove it again. Any other network is left to fail as it did.
   */
  async function detachEditorNetworkEndpoints(id: string): Promise<boolean> {
    const [raw] = await inspectMany('network', [id]);
    const r = (raw ?? {}) as { Labels?: unknown; Containers?: unknown };
    const labels = asLabels(r.Labels);
    if (
      labels[SESSION_LABEL_KEY] === undefined ||
      ![EDITOR_GATEWAY_NETWORK_ROLE, SERVICE_FORWARDER_NETWORK_ROLE].includes(
        labels[ROLE_LABEL_KEY] ?? '',
      ) ||
      typeof r.Containers !== 'object' ||
      r.Containers === null
    ) {
      return false;
    }
    const endpoints = Object.keys(r.Containers);
    for (const endpoint of endpoints) await disconnectEndpoint(id, endpoint);
    return endpoints.length > 0;
  }

  return {
    ...probe,

    async pullByDigest(image, expected, signal) {
      const pinned = parsePinnedImage(image);
      if (!pinned.ok) {
        throw new PortError('denied', pinned.error);
      }
      if (pinned.value.digest !== expected) {
        throw new PortError(
          'integrity',
          `Image ${image} is pinned to ${pinned.value.digest} but ${expected} was expected.`,
        );
      }
      // The signal kills the CLI child: a cancelled run must not keep pulling for minutes.
      await docker(
        ['pull', '--platform=linux/amd64', '--quiet', image],
        `pull ${image}`,
        PULL_TIMEOUT_MS,
        undefined,
        signal,
        classifyPull,
      );
      const digests = await imageDigests(image);
      if (!digests.some((d) => d.endsWith(`@${expected}`))) {
        throw new PortError(
          'integrity',
          `The pulled image does not match the expected digest ${expected} (got ${digests.join(', ') || 'none'}).`,
        );
      }
    },

    async inspectImage(image) {
      const pinned = parsePinnedImage(image);
      if (!pinned.ok || image.startsWith('-')) {
        throw new PortError('denied', `Image "${image}" must be pinned by digest.`);
      }
      let out: string;
      try {
        out = await docker(['image', 'inspect', image], `inspect image ${image}`);
      } catch (error) {
        if (error instanceof PortError && error.code === 'not-found') {
          const local = await localPlatformImageId(image);
          if (local === undefined) return undefined;
          out = await docker(['image', 'inspect', local], `inspect local image ${local}`);
          return toImageInfo(out);
        }
        throw error;
      }
      return toImageInfo(out);
    },

    async hasImage(image) {
      try {
        const digests = await imageDigests(image);
        const pinned = parsePinnedImage(image);
        // A local image under the same name but another digest must not pass (RUN-003).
        return (
          !pinned.ok ||
          digests.some((d) => d.endsWith(`@${pinned.value.digest}`)) ||
          (await localPlatformImageId(image)) !== undefined
        );
      } catch (error) {
        if (error instanceof PortError && error.code === 'not-found') {
          return (await localPlatformImageId(image)) !== undefined;
        }
        throw error;
      }
    },

    async createContainer(spec) {
      assertContainerSpecAllowed(spec);
      await assertMountsOwned(spec);
      await assertNetworkOwned(spec);
      const secrets =
        spec.ideSecret === undefined ? spec.secretEnv : { TPI_IDE_SECRET: spec.ideSecret };
      const createEnv =
        secrets === undefined || Object.keys(secrets).length === 0 ? undefined : secrets;
      let id: string;
      try {
        id = (
          await docker(
            createArgs(spec),
            `create container ${spec.name}`,
            SHORT_TIMEOUT_MS,
            createEnv,
          )
        ).trim();
      } catch (error) {
        if (!(error instanceof PortError)) throw error;
        // A locally built image has no RepoDigests on the classic (`overlay2`) image store, so this
        // engine cannot resolve `repository@sha256:<image id>` and tries a registry pull instead.
        // The fallback below is allowed ONLY for that image-resolution failure: a name conflict, a
        // missing volume/network or any other guard refusal is rethrown untouched.
        if (!isImageResolutionFailure(error)) throw error;
        // The immutable content address of the pinned image, present locally. `localImageId` only
        // returns it when the pinned digest EQUALS the image's own config id, so a registry image
        // (a manifest digest) is unaffected, and the retry keeps the exact content the guard passed.
        const local = await localImageId(spec.image);
        const pinned = parsePinnedImage(spec.image);
        if (
          local === undefined ||
          !isDigest(local) ||
          !pinned.ok ||
          local !== pinned.value.digest
        ) {
          throw error;
        }
        // Re-run the guard on the original, proven spec before retrying: the only change to the spec
        // is the image string, which the check above pinned to the same immutable digest.
        assertContainerSpecAllowed(spec);
        id = (
          await docker(
            createArgs({ ...spec, image: local }),
            `create container ${spec.name}`,
            SHORT_TIMEOUT_MS,
            createEnv,
          )
        ).trim();
      }
      if (!CONTAINER_ID.test(id)) {
        throw new PortError('invalid-response', 'Docker did not return a container id.');
      }
      // `docker create` takes one network on every supported engine (24+); the rest join now,
      // before the container can run anything. A half-connected container is never left behind.
      try {
        for (const network of spec.extraNetworks ?? []) {
          const alias = spec.extraNetworkAliases?.[network];
          await docker(
            ['network', 'connect', ...(alias === undefined ? [] : ['--alias', alias]), network, id],
            `connect container ${spec.name} to network ${network}`,
          );
        }
      } catch (error) {
        await docker(['rm', '--force', id], `remove container ${spec.name}`).catch(() => undefined);
        throw error;
      }
      return id;
    },

    async startContainer(id) {
      assertRef(id, 'container id');
      await docker(['start', id], `start container ${id}`);
    },

    connectGitNetwork,
    connectContainerToEditorNetwork,
    disconnectContainerFromEditorNetwork,

    async stopContainer(id, timeoutSec = STOP_GRACE_SEC) {
      assertRef(id, 'container id');
      await docker(
        ['stop', '--time', String(Math.max(0, Math.trunc(timeoutSec))), id],
        `stop container ${id}`,
        SHORT_TIMEOUT_MS + timeoutSec * 1000,
      );
    },

    async killContainer(id, signal = 'SIGKILL') {
      assertRef(id, 'container id');
      if (!SIGNAL.test(signal)) {
        throw new PortError('denied', `"${signal}" is not a valid signal name`);
      }
      await docker(['kill', '--signal', signal, id], `kill container ${id}`);
    },

    async waitContainer(id) {
      assertRef(id, 'container id');
      const out = (await docker(['wait', id], `wait for container ${id}`, WAIT_TIMEOUT_MS)).trim();
      const code = Number(out);
      if (out === '' || !Number.isInteger(code)) {
        throw new PortError('invalid-response', `Unexpected output from docker wait: "${out}".`);
      }
      return code;
    },

    async containerLogs(id, options: LogOptions = {}): Promise<ContainerLogs> {
      assertRef(id, 'container id');
      const args = [
        'logs',
        ...(options.tail === undefined ? [] : ['--tail', String(options.tail)]),
        ...(options.since === undefined ? [] : ['--since', options.since]),
        id,
      ];
      const result = await deps.run('docker', args, { timeoutMs: SHORT_TIMEOUT_MS });
      if (result.exitCode !== 0 || result.failure !== undefined) {
        throw toPortError(result, `read logs of ${id}`);
      }
      // `docker logs` replays the container's stderr on its own stderr.
      return { stdout: decodeOutput(result.stdout), stderr: decodeOutput(result.stderr) };
    },

    streamLogs(id, onChunk, options: LogOptions = {}): LogStream {
      assertRef(id, 'container id');
      const decoders = { stdout: new StringDecoder('utf8'), stderr: new StringDecoder('utf8') };
      let lastError = '';
      const args = [
        'logs',
        '--follow',
        ...(options.tail === undefined ? [] : ['--tail', String(options.tail)]),
        ...(options.since === undefined ? [] : ['--since', options.since]),
        id,
      ];
      const handle = stream('docker', args, {
        onStdout: (chunk) => {
          const text = decoders.stdout.write(chunk);
          if (text !== '') onChunk({ stream: 'stdout', text });
        },
        onStderr: (chunk) => {
          const text = decoders.stderr.write(chunk);
          if (text !== '') {
            lastError = text;
            onChunk({ stream: 'stderr', text });
          }
        },
      });
      return {
        stop: () => {
          handle.stop();
        },
        done: handle.done.then((result) => {
          if (result.failure === 'not-found') {
            throw new PortError('unavailable', 'The docker CLI was not found.');
          }
          if (result.failure !== undefined) {
            throw classify(summarize(lastError), `follow logs of ${id}`);
          }
        }),
      };
    },

    inspectContainer: inspectOne,

    async removeContainer(id, options = {}) {
      assertRef(id, 'container id');
      await docker(
        [
          'rm',
          ...(options.force === true ? ['--force'] : []),
          ...(options.removeVolumes === true ? ['--volumes'] : []),
          id,
        ],
        `remove container ${id}`,
      );
    },

    async listContainers(filter) {
      const ids = await listIds(
        ['ps', '--all', '--quiet', '--no-trunc', ...filterArgs(filter)],
        'list containers',
      );
      return (await inspectMany('container', ids)).map((raw) =>
        toContainerInfo(raw as RawContainer),
      );
    },

    async attachProcess(request: AttachRequest): Promise<AttachedProcess> {
      assertAttachAllowed(request);
      // Only containers of the session itself: the label is read from the daemon, not trusted.
      const info = await inspectOne(request.containerId);
      if (info.labels[SESSION_LABEL_KEY] !== request.sessionId) {
        throw new PortError(
          'denied',
          `Container "${request.containerId}" does not belong to the session.`,
        );
      }
      if (info.state !== 'running') {
        throw new PortError('conflict', `Container "${request.containerId}" is not running.`);
      }
      const decoders = { stdout: new StringDecoder('utf8'), stderr: new StringDecoder('utf8') };
      const handle = interactive(
        'docker',
        [
          'exec',
          '--interactive',
          ...(request.user === undefined ? [] : ['--user', request.user]),
          request.containerId,
          ...request.command,
        ],
        {
          onStdout: (chunk) => {
            const text = decoders.stdout.write(chunk);
            if (text !== '') request.onStdout(text);
          },
          onStderr: (chunk) => {
            const text = decoders.stderr.write(chunk);
            if (text !== '') request.onStderr(text);
          },
        },
      );
      return {
        write: (text) => {
          handle.write(text);
        },
        endInput: () => {
          handle.endInput();
        },
        stop: () => {
          handle.stop();
        },
        done: handle.done.then((result) => ({ exitCode: result.exitCode })),
      };
    },

    async attachGitControl(request): Promise<AttachedControlProcess> {
      assertGitControlAttachAllowed(request);
      const info = await inspectOne(request.containerId);
      if (
        info.labels[SESSION_LABEL_KEY] !== request.sessionId ||
        !['repository-provisioner', 'ide', 'git-relay'].includes(info.labels['tpi.role'] ?? '') ||
        info.state !== 'running'
      ) {
        throw new PortError(
          'denied',
          'Git control attachment requires a running IDE, Git relay or session provisioner.',
        );
      }
      const handle = binaryInteractive(
        'docker',
        ['exec', '--interactive', '--user', request.user, request.containerId, ...request.command],
        { onStdout: request.onStdout, onStderr: request.onStderr },
      );
      return {
        write: (chunk) => handle.write(chunk),
        onDrain: (callback) => {
          handle.onDrain(callback);
        },
        endInput: () => {
          handle.endInput();
        },
        stop: () => {
          handle.stop();
        },
        done: handle.done.then((result) => ({ exitCode: result.exitCode })),
      };
    },

    async createNetwork(spec: NetworkSpec) {
      assertRef(spec.name, 'network name');
      assertSessionLabels(spec.labels);
      const args = [
        'network',
        'create',
        '--driver',
        'bridge',
        ...(spec.internal ? ['--internal'] : []),
        ...(spec.hostIsolated === true ? ['--opt', `${INHIBIT_IPV4_OPTION}=true`] : []),
        ...labelArgs(spec.labels),
        spec.name,
      ];
      const id = (await docker(args, `create network ${spec.name}`)).trim();
      // An engine that does not know an option may accept the create and ignore it: read the network
      // back and fail closed, removing it, when the isolation that was asked for is not there.
      try {
        assertNetworkIsolation(spec, await inspectNetwork(spec.name));
      } catch (error) {
        await docker(['network', 'rm', id], `remove network ${spec.name}`).catch(() => undefined);
        throw error;
      }
      return id;
    },

    inspectNetwork,

    async removeNetwork(id) {
      assertRef(id, 'network id');
      try {
        await docker(['network', 'rm', id], `remove network ${id}`);
      } catch (error) {
        if (!(error instanceof PortError && error.code === 'conflict')) throw error;
        // The conflict is what the caller needs to see, not a failure of the recovery attempt.
        const detached = await detachEditorNetworkEndpoints(id).catch(() => false);
        if (!detached) throw error;
        await docker(['network', 'rm', id], `remove network ${id}`);
      }
    },

    async listNetworks(filter): Promise<readonly ResourceRef[]> {
      const ids = await listIds(
        ['network', 'ls', '--quiet', '--no-trunc', ...filterArgs(filter)],
        'list networks',
      );
      return (await inspectMany('network', ids)).map((raw) => {
        const r = raw as { Id?: unknown; Name?: unknown; Labels?: unknown };
        return { id: asString(r.Id), name: asString(r.Name), labels: asLabels(r.Labels) };
      });
    },

    async createVolume(spec: VolumeSpec) {
      assertRef(spec.name, 'volume name');
      assertSessionLabels(spec.labels);
      const driver =
        spec.overlayOver === undefined ? [] : await overlayDriverArgs(spec.overlayOver, spec);
      const out = await docker(
        ['volume', 'create', ...driver, ...labelArgs(spec.labels), spec.name],
        `create volume ${spec.name}`,
      );
      return out.trim();
    },

    inspectVolume,

    async removeVolume(name) {
      assertRef(name, 'volume name');
      await docker(['volume', 'rm', name], `remove volume ${name}`);
    },

    async listVolumes(filter): Promise<readonly ResourceRef[]> {
      const names = await listIds(
        ['volume', 'ls', '--quiet', ...filterArgs(filter)],
        'list volumes',
      );
      return (await inspectMany('volume', names)).map((raw) => {
        const r = raw as { Name?: unknown; Labels?: unknown };
        const name = asString(r.Name);
        return { id: name, name, labels: asLabels(r.Labels) };
      });
    },
  };
}
