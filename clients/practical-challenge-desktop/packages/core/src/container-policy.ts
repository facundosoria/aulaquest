import { parsePinnedImage } from '@tpi/contracts';
import { PortError } from './errors';
import { SESSION_LABEL_KEY, type Labels } from './labels';
import { ROLE_LABEL_KEY, SERVICE_FORWARDER_ROLE, SERVICE_ROLE } from './session-resource-cleaner';
import type { ContainerSpec } from './ports/container-engine';

/** Fixed Docker DNS alias of the app-owned Git relay on the session's dedicated Git network. */
export const GIT_RELAY_ALIAS = 'tpi-git-relay';

/**
 * Shape of a declared service alias on the session network (RUN-005): a plain label, so it can also
 * become part of the container name.
 */
export const SERVICE_ALIAS_PATTERN = /^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/i;

/**
 * Names a declared service alias must never take: `tpi-*` is the app's own resource namespace (the
 * Git relay's alias is `tpi-git-relay`), and `localhost` always resolves to the container itself.
 * A service squatting one of them would shadow the app or confuse clients.
 */
export function isServiceAlias(value: string): boolean {
  return (
    SERVICE_ALIAS_PATTERN.test(value) &&
    !value.toLowerCase().startsWith('tpi-') &&
    value.toLowerCase() !== 'localhost'
  );
}

/** Docker container, network and volume names and ids: no path separators, no leading dash. */
const SAFE_REF = /^[A-Za-z0-9][A-Za-z0-9_.-]*$/;
const SAFE_USER = /^[A-Za-z0-9_][A-Za-z0-9_.-]*(:[A-Za-z0-9_][A-Za-z0-9_.-]*)?$/;
const SAFE_ENV_KEY = /^[A-Za-z_][A-Za-z0-9_]*$/;
const SAFE_TARGET = /^\/[^,:\0]*$/;
const SAFE_ENTRYPOINT = /^\/[A-Za-z0-9_./-]+$/;
const SAFE_TMPFS_MODE = /^[0-7]{3,4}$/;
/** A relative path inside an image: plain segments, no `.`/`..`, nothing that adds a mount option. */
const SAFE_IMAGE_SUBPATH = /^[A-Za-z0-9_-][A-Za-z0-9_.-]*(?:\/[A-Za-z0-9_-][A-Za-z0-9_.-]*)*$/;

const BUILT_IN_NETWORKS: ReadonlySet<string> = new Set(['host', 'none', 'bridge']);

/** The only options a container may be created with. Anything else is refused, not ignored. */
const ALLOWED_KEYS: ReadonlySet<string> = new Set([
  'name',
  'image',
  'user',
  'workdir',
  'entrypoint',
  'command',
  'env',
  'secretEnv',
  'ideSecret',
  'network',
  'networkAlias',
  'extraNetworks',
  'extraNetworkAliases',
  'mounts',
  'imageMounts',
  'tmpfs',
  'ports',
  'limits',
  'labels',
  'readOnlyRootFs',
  'dropAllCapabilities',
  'noNewPrivileges',
]);

/** Options that get a dedicated message because the specs name them (IDE-002, RUN-004). */
const FORBIDDEN_KEYS: Readonly<Record<string, string>> = {
  privileged: 'privileged containers are not allowed',
  capAdd: 'adding capabilities is not allowed',
  pid: 'sharing the host PID namespace is not allowed',
  ipc: 'sharing the host IPC namespace is not allowed',
  devices: 'host devices are not allowed',
  binds: 'host path mounts are not allowed',
  securityOpt: 'custom security options are not allowed',
};

/** True for a plain Docker resource name or id that cannot be mistaken for a flag or a path. */
export function isSafeResourceRef(value: string): boolean {
  return SAFE_REF.test(value);
}

function deny(message: string): never {
  throw new PortError('denied', message);
}

function assertTarget(target: string, what: string): void {
  if (!SAFE_TARGET.test(target)) {
    deny(`${what} target "${target}" must be an absolute container path`);
  }
  if (/docker\.sock/i.test(target)) {
    deny('the Docker socket must never be mounted (IDE-002, RUN-004)');
  }
}

function assertPositive(value: number, what: string, integer: boolean): void {
  if (!Number.isFinite(value) || value <= 0 || (integer && !Number.isInteger(value))) {
    deny(`${what} must be a positive ${integer ? 'integer' : 'number'}`);
  }
}

/**
 * Every Docker resource the app creates must carry `tpi.session=<id>` so cleanup and crash
 * recovery can find it (DSK-012). Throws `PortError('denied')` otherwise.
 */
export function assertSessionLabels(labels: Labels): void {
  const sessionId = labels[SESSION_LABEL_KEY];
  if (sessionId === undefined || sessionId.trim() === '') {
    deny(`resources must carry the label ${SESSION_LABEL_KEY}=<sessionId> (DSK-012)`);
  }
  for (const key of Object.keys(labels)) {
    if (key === '' || key.includes('=')) {
      deny(`invalid label key "${key}"`);
    }
  }
}

const MAX_ATTACH_ARGS = 32;

/**
 * Guard for `ContainerEnginePort.attachProcess`: the app may only `docker exec` a plain container
 * id/name as a plain user, running one absolute executable with plain string arguments. The
 * session-label check needs the engine and is done by the adapter. Throws `PortError('denied')`.
 */
export function assertAttachAllowed(request: {
  readonly containerId: string;
  readonly sessionId: string;
  readonly user?: string;
  readonly command: readonly string[];
}): void {
  if (!isSafeResourceRef(request.containerId)) {
    deny(`container "${request.containerId}" is not a valid Docker name or id`);
  }
  if (request.sessionId.trim() === '') {
    deny('an attached process needs the session id of its container');
  }
  // No user: the container's own (the service health check); when given, it must be plain.
  if (request.user !== undefined && !SAFE_USER.test(request.user)) {
    deny(`invalid user "${request.user}"`);
  }
  const [program, ...args] = request.command;
  if (program === undefined || !SAFE_ENTRYPOINT.test(program)) {
    deny('the command must start with one absolute executable path');
  }
  if (args.length > MAX_ATTACH_ARGS || args.some((arg) => arg.includes('\0'))) {
    deny('invalid command arguments');
  }
}

export function assertGitControlAttachAllowed(request: {
  readonly containerId: string;
  readonly sessionId: string;
  readonly user: string;
  readonly command: readonly string[];
}): void {
  assertAttachAllowed(request);
  if (
    request.user !== '1000:1000' ||
    request.command.length !== 2 ||
    request.command[0] !== '/opt/code-server/lib/node' ||
    request.command[1] !== '/opt/tpi/runner/git-control.mjs' ||
    request.sessionId.trim() === ''
  ) {
    deny('Git control attachment only permits the fixed bundled Node helper.');
  }
}

/**
 * Port-level guard of the hardened envelope (DSK-011, IDE-002, RUN-004). Throws
 * `PortError('denied')` for an option that would weaken isolation: privileged mode, the host
 * network, the default bridge network, the Docker socket, host path mounts, extra capabilities,
 * running as root, unknown options, images not pinned by digest, a missing session label or a
 * non-loopback port binding.
 *
 * Every container must use a read-only root filesystem, drop all capabilities and set
 * `no-new-privileges`: the adapter additionally checks that a named network and every named volume
 * a container uses exist and belong to the same session, so they cannot be swapped for the
 * default bridge or a foreign resource.
 */
export function assertContainerSpecAllowed(spec: ContainerSpec): void {
  const record = spec as unknown as Record<string, unknown>;
  for (const key of Object.keys(record)) {
    const forbidden = FORBIDDEN_KEYS[key];
    if (forbidden !== undefined) {
      deny(forbidden);
    }
    if (!ALLOWED_KEYS.has(key)) {
      deny(`container option "${key}" is not allowed`);
    }
  }

  if (!isSafeResourceRef(spec.name)) {
    deny(`container name "${spec.name}" is not a valid Docker name`);
  }

  const image = parsePinnedImage(spec.image);
  if (!image.ok) {
    deny(image.error);
  }
  if (image.value.repository.startsWith('-')) {
    deny('image reference must not start with "-"');
  }

  assertSessionLabels(spec.labels);

  const extraNetworks = new Set(spec.extraNetworks ?? []);
  for (const [network, alias] of Object.entries(spec.extraNetworkAliases ?? {})) {
    if (!extraNetworks.has(network) || !isServiceAlias(alias)) {
      deny('extra network aliases must target an extra network and use a DNS-safe alias');
    }
  }

  const role = spec.labels[ROLE_LABEL_KEY];

  if (spec.networkAlias !== undefined) {
    const isGitRelay = role === 'git-relay' && spec.networkAlias === GIT_RELAY_ALIAS;
    const isService = role === SERVICE_ROLE && isServiceAlias(spec.networkAlias);
    const isToolchainServer = role === 'toolchain' && isServiceAlias(spec.networkAlias);
    if (!isGitRelay && !isService && !isToolchainServer) {
      deny(
        'a network alias is allowed only for the Git relay, a declared service or a declared-port toolchain server (RUN-005, RUN-006)',
      );
    }
  }

  if (role === SERVICE_ROLE) {
    // A service serves its alias on the session internal network and nothing else: it publishes
    // nothing (the app-owned forwarder does) and joins no further network (RUN-005, RUN-006).
    if (spec.networkAlias === undefined) {
      deny('service containers must carry the declared alias as their network alias (RUN-005)');
    }
    if ((spec.extraNetworks?.length ?? 0) > 0) {
      deny('service containers join only the session internal network');
    }
    if ((spec.ports?.length ?? 0) > 0) {
      deny(
        'service containers publish nothing: the app-owned forwarder publishes the declared ports (RUN-006)',
      );
    }
  }

  if (role === SERVICE_FORWARDER_ROLE) {
    if (spec.networkAlias !== undefined) {
      deny('the service forwarder uses no DNS alias');
    }
    if ((spec.extraNetworks?.length ?? 0) > 1) {
      deny('the service forwarder joins at most the session internal network');
    }
    if ((spec.ports?.length ?? 0) === 0) {
      deny('the service forwarder exists to publish the declared ports of the session (RUN-006)');
    }
  }

  if (
    spec.labels[ROLE_LABEL_KEY] === 'repository-provisioner' &&
    (spec.network !== 'none' ||
      (spec.extraNetworks?.length ?? 0) > 0 ||
      (spec.ports?.length ?? 0) > 0)
  )
    deny('repository-provisioner containers must use network:none without published ports');
  if (
    spec.labels[ROLE_LABEL_KEY] === 'git-relay' &&
    (spec.network !== `tpi-git-${spec.labels[SESSION_LABEL_KEY] ?? ''}` ||
      spec.network === 'none' ||
      spec.networkAlias !== GIT_RELAY_ALIAS ||
      (spec.extraNetworks?.length ?? 0) > 0 ||
      (spec.ports?.length ?? 0) > 0)
  )
    deny('Git relay containers must use one dedicated network without published ports');

  if (spec.user !== undefined && !SAFE_USER.test(spec.user)) {
    deny(`invalid user "${spec.user}"`);
  }
  if (
    spec.user !== undefined &&
    spec.user.split(':').some((part) => part === 'root' || part === '0')
  ) {
    deny(`container user "${spec.user}" must not be root (IDE-002, RUN-004)`);
  }
  if (spec.workdir !== undefined && !spec.workdir.startsWith('/')) {
    deny('workdir must be an absolute container path');
  }
  if (spec.entrypoint !== undefined && !SAFE_ENTRYPOINT.test(spec.entrypoint)) {
    deny(`entrypoint "${spec.entrypoint}" must be one absolute executable path`);
  }
  for (const key of Object.keys(spec.env ?? {})) {
    if (!SAFE_ENV_KEY.test(key)) {
      deny(`invalid environment variable name "${key}"`);
    }
  }
  if (spec.secretEnv !== undefined && spec.labels[ROLE_LABEL_KEY] !== 'repository-provisioner') {
    deny('secretEnv is allowed only for repository-provisioner containers');
  }
  if (spec.ideSecret !== undefined) {
    if (
      spec.labels[ROLE_LABEL_KEY] !== 'ide' ||
      typeof spec.ideSecret !== 'string' ||
      spec.ideSecret === ''
    ) {
      deny('ideSecret is allowed only for IDE authentication');
    }
    if (spec.env !== undefined && 'TPI_IDE_SECRET' in spec.env) {
      deny('IDE secret must not also be a plain environment variable');
    }
  }
  for (const key of Object.keys(spec.secretEnv ?? {})) {
    if (!SAFE_ENV_KEY.test(key)) {
      deny(`invalid environment variable name "${key}"`);
    }
    if (spec.env !== undefined && key in spec.env) {
      deny(`secret variable "${key}" must not also be a plain environment variable`);
    }
  }

  if (spec.network !== undefined) {
    const network = spec.network.toLowerCase();
    if (network === 'host') {
      deny('the host network is not allowed (IDE-002, RUN-004)');
    }
    if (network === 'bridge') {
      deny(
        'the default bridge network is not allowed; use a session-labelled user-defined network (DSK-012)',
      );
    }
    if (!isSafeResourceRef(spec.network)) {
      deny(`network "${spec.network}" must be a named user-defined network`);
    }
  }
  // Extra networks are joined with `docker network connect`: only session networks, never a
  // built-in one (the default bridge would hand the container a route out).
  for (const network of spec.extraNetworks ?? []) {
    if (BUILT_IN_NETWORKS.has(network.toLowerCase())) {
      deny(`network "${network}" must be a named user-defined network`);
    }
    if (!isSafeResourceRef(network)) {
      deny(`network "${network}" must be a named user-defined network`);
    }
  }
  if ((spec.extraNetworks ?? []).length > 0 && spec.network === undefined) {
    deny('extra networks need a primary network');
  }

  for (const mount of spec.mounts ?? []) {
    if (!isSafeResourceRef(mount.volume)) {
      deny(`mount source "${mount.volume}" must be a named volume, host paths are not allowed`);
    }
    assertTarget(mount.target, 'mount');
  }
  if ((spec.imageMounts?.length ?? 0) > 0 && role !== 'ide') {
    deny('image mounts are allowed only for the IDE container');
  }
  for (const mount of spec.imageMounts ?? []) {
    const image = parsePinnedImage(mount.image);
    if (!image.ok || image.value.repository.startsWith('-') || /[,\s]/.test(mount.image)) {
      deny(`image mount source "${mount.image}" must be a pinned image (repository@sha256:...)`);
    }
    if (
      mount.subpath !== undefined &&
      (!SAFE_IMAGE_SUBPATH.test(mount.subpath) ||
        mount.subpath.split('/').some((segment) => segment === '.' || segment === '..'))
    ) {
      deny(`image mount subpath "${mount.subpath}" must be a relative folder of the image`);
    }
    assertTarget(mount.target, 'image mount');
  }
  for (const tmpfs of spec.tmpfs ?? []) {
    assertTarget(tmpfs.target, 'tmpfs');
    if (tmpfs.sizeMb !== undefined) {
      assertPositive(tmpfs.sizeMb, 'tmpfs size', true);
    }
    for (const [what, id] of [
      ['uid', tmpfs.uid],
      ['gid', tmpfs.gid],
    ] as const) {
      if (id !== undefined && (!Number.isInteger(id) || id < 0)) {
        deny(`tmpfs ${what} must be a non-negative integer`);
      }
    }
    if (tmpfs.mode !== undefined && !SAFE_TMPFS_MODE.test(tmpfs.mode)) {
      deny(`tmpfs mode "${tmpfs.mode}" must be 3 or 4 octal digits`);
    }
  }
  // The hardened envelope is not conditional for the app's own containers, and `no-new-privileges`
  // is required of EVERY container. Declared SERVICE images are exempt from the read-only root
  // filesystem and the cap-drop only: they come from the challenge stack (not from the student) and
  // commonly need a writable data directory and the ability to drop privileges from their
  // entrypoint themselves (a database image writes its data directory as root first). Their
  // isolation is the network, the missing host mounts and the limits; the forwarder that faces the
  // host port is app code and stays fully hardened above.
  if (role !== SERVICE_ROLE && spec.readOnlyRootFs !== true) {
    deny('containers must use a read-only root filesystem (IDE-002, RUN-004)');
  }
  if (role !== SERVICE_ROLE && spec.dropAllCapabilities !== true) {
    deny('containers must drop all capabilities (IDE-002, RUN-004)');
  }
  if (spec.noNewPrivileges !== true) {
    deny('containers must set no-new-privileges (IDE-002, RUN-004)');
  }

  for (const port of spec.ports ?? []) {
    const hostIp: string = port.hostIp;
    if (hostIp !== '127.0.0.1') {
      deny('published ports must bind to 127.0.0.1 (DSK-011)');
    }
    if (
      !Number.isInteger(port.containerPort) ||
      port.containerPort < 1 ||
      port.containerPort > 65535
    ) {
      deny(`invalid container port ${String(port.containerPort)}`);
    }
    // hostPort 0 lets the daemon pick a free port.
    if (!Number.isInteger(port.hostPort) || port.hostPort < 0 || port.hostPort > 65535) {
      deny(`invalid host port ${String(port.hostPort)}`);
    }
    const protocol: string = port.protocol;
    if (protocol !== 'tcp' && protocol !== 'udp') {
      deny(`invalid protocol "${protocol}"`);
    }
  }

  if (spec.limits?.cpus !== undefined) {
    assertPositive(spec.limits.cpus, 'cpus limit', false);
  }
  if (spec.limits?.memoryMb !== undefined) {
    assertPositive(spec.limits.memoryMb, 'memory limit', true);
  }
  if (spec.limits?.memoryReservationMb !== undefined) {
    assertPositive(spec.limits.memoryReservationMb, 'memory reservation', true);
    if (
      spec.limits.memoryMb !== undefined &&
      spec.limits.memoryReservationMb > spec.limits.memoryMb
    ) {
      deny('memory reservation must not exceed the memory limit');
    }
  }
  if (spec.limits?.pids !== undefined) {
    assertPositive(spec.limits.pids, 'pids limit', true);
  }
}
