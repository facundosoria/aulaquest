import type { Digest } from '@tpi/contracts';
import type { CancellationToken } from '../cancellation';
import type { EngineInfo } from '../engine-compat';
import type { Labels } from '../labels';

export interface EngineVersion {
  readonly engineVersion: string;
  readonly apiVersion: string;
  readonly os: string;
  readonly arch: string;
}

export interface ResourceLimits {
  readonly cpus?: number;
  /** Hard memory cap (`--memory`, with the same `--memory-swap`: no spill past it). */
  readonly memoryMb?: number;
  /**
   * Memory the container is guaranteed under pressure (`--memory-reservation`, a soft limit): it may
   * use more up to `memoryMb`, and the kernel reclaims down to it first when the VM runs short.
   * Never above `memoryMb`.
   */
  readonly memoryReservationMb?: number;
  readonly pids?: number;
}

export interface PortBinding {
  readonly containerPort: number;
  readonly hostPort: number;
  readonly protocol: 'tcp' | 'udp';
  /** Bindings MUST target loopback (DSK-011). */
  readonly hostIp: '127.0.0.1';
}

export interface VolumeMount {
  readonly volume: string;
  readonly target: string;
  readonly readOnly?: boolean;
  /**
   * Do not copy the image's content (and ownership) at `target` into the volume on first use. A
   * toolchain image has no `/workspace`, so without this Docker would reset the ownership of an
   * empty workspace to root and lock the student out of it.
   */
  readonly noCopy?: boolean;
}

/**
 * A folder of an image, mounted read-only (Docker's `--mount type=image` with `image-subpath`,
 * Engine 28 or later). The IDE uses it to read the .NET SDK and the NuGet packages of the session's
 * C# toolchain image for code completion, without copying them or adding them to its own image.
 */
export interface ImageMount {
  /** `repository@sha256:<digest>`: a pinned image the session already pulled. */
  readonly image: string;
  /**
   * Folder inside the image, relative (`usr/share/dotnet`), without `.` or `..` segments; the whole
   * image when absent. A subpath needs Docker 28.1 in the engine and in the CLI.
   */
  readonly subpath?: string;
  readonly target: string;
}

export interface TmpfsMount {
  readonly target: string;
  readonly sizeMb?: number;
  /** Owner of the mount root; needed when the container runs as a non-root user. */
  readonly uid?: number;
  readonly gid?: number;
  /** Octal permission bits of the mount root, for example `1777` or `0700`. */
  readonly mode?: string;
  /**
   * Allow executing files from the mount (Docker's tmpfs default is `noexec`). Off unless needed:
   * JVM tooling extracts native libraries into `/tmp` and cannot run without it.
   */
  readonly exec?: boolean;
}

export interface ContainerSpec {
  readonly name: string;
  /** Always `repository@sha256:<digest>` (CON-400, RUN-003). */
  readonly image: string;
  readonly user?: string;
  readonly workdir?: string;
  /** Overrides the image entrypoint with a single absolute executable; `command` are its arguments. */
  readonly entrypoint?: string;
  readonly command?: readonly string[];
  /** Plain values. They appear in the `docker create` argument vector: never put secrets here. */
  readonly env?: Readonly<Record<string, string>>;
  /**
   * Secret values (session tokens), accepted only on role `repository-provisioner`. The adapter hands them to the docker CLI through its own
   * process environment (`--env NAME` without a value), so they never show up in the argument
   * vector, in `ps` output or in logs. Names must not repeat `env`.
   */
  readonly secretEnv?: Readonly<Record<string, string>>;
  /** IDE authentication only, accepted on role `ide`; passed through CLI process env, never argv. */
  readonly ideSecret?: string;
  readonly network?: string;
  /** Fixed DNS alias for the app-owned Git relay on its private network only. */
  readonly networkAlias?: string;
  /** DNS aliases to add when joining extra networks. */
  readonly extraNetworkAliases?: Readonly<Record<string, string>>;
  /**
   * Further networks the container joins before it starts (the egress proxy sits on the session
   * internal network AND on its outbound network). Same rules as `network`.
   */
  readonly extraNetworks?: readonly string[];
  /** Named volumes only: host paths and the Docker socket are rejected (RUN-004, IDE-002). */
  readonly mounts?: readonly VolumeMount[];
  /** Read-only image folders; only the IDE container may have them. */
  readonly imageMounts?: readonly ImageMount[];
  /** Writable scratch space for a read-only root filesystem; always `nosuid,nodev`. */
  readonly tmpfs?: readonly TmpfsMount[];
  readonly ports?: readonly PortBinding[];
  readonly limits?: ResourceLimits;
  /** Must include `tpi.session=<id>` (see `sessionLabels`). */
  readonly labels: Labels;
  readonly readOnlyRootFs?: boolean;
  readonly dropAllCapabilities?: boolean;
  readonly noNewPrivileges?: boolean;
}

export type ContainerState = 'created' | 'running' | 'exited' | 'dead' | 'unknown';

export interface ContainerInfo {
  readonly id: string;
  readonly name: string;
  readonly image: string;
  readonly state: ContainerState;
  readonly exitCode?: number;
  /** The kernel killed the container for exceeding its memory limit (RUN-007). */
  readonly oomKilled?: boolean;
  readonly health?: 'starting' | 'healthy' | 'unhealthy';
  /**
   * IPv4 address of the container on each network it is attached to, by network name. The service
   * supervisor pins the forwarder upstream to the literal address, so an unresolvable or
   * search-domain DNS lookup can never become an egress path (RUN-006, RUN-015). Empty or absent
   * when the engine reports no address.
   */
  readonly addresses?: Readonly<Record<string, string>>;
  /**
   * The ports the engine published on host loopback, read back from the daemon: the real host port
   * of a binding that asked for 0 ("allocate a free one"). Absent when nothing is published.
   */
  readonly publishedPorts?: readonly {
    readonly containerPort: number;
    readonly hostPort: number;
    readonly protocol: 'tcp' | 'udp';
  }[];
  readonly labels: Labels;
}

export interface NetworkSpec {
  readonly name: string;
  /** `internal` networks have no route to the outside (RUN-005, IDE-009). */
  readonly internal: boolean;
  /**
   * The bridge gets no IP address of its own (Docker's `inhibit_ipv4`). Without it the gateway
   * address of even an `--internal` network answers inside the Docker host, so a container could
   * reach whatever the host (or the Docker VM) listens on at `0.0.0.0`. With it there is no host
   * address to reach; containers still talk to each other and resolve each other by name.
   * IDE-009 needs it for every network the IDE shares.
   */
  readonly hostIsolated?: boolean;
  readonly labels: Labels;
}

/** What the engine reports about an existing network (read back to verify its isolation). */
export interface NetworkInfo {
  readonly id: string;
  readonly name: string;
  /** Docker's `Internal`: no route to the outside. */
  readonly internal: boolean;
  /** The `com.docker.network.bridge.inhibit_ipv4` option is set to `true`. */
  readonly hostIsolated: boolean;
  readonly labels: Labels;
}

/**
 * What the engine reports about an existing volume. Labels alone prove nothing about how a volume is
 * backed (anyone can create a volume with our labels): the driver, the options and the mountpoint do.
 */
export interface VolumeInfo {
  readonly name: string;
  readonly labels: Labels;
  /** Docker's `Driver` (`local` for every volume the app creates). */
  readonly driver: string;
  /** Docker's `Options` (the `--opt` of `volume create`); empty for a plain named volume. */
  readonly options: Readonly<Record<string, string>>;
  /** Docker's `Mountpoint` on the daemon host. */
  readonly mountpoint: string;
}

export interface VolumeSpec {
  readonly name: string;
  readonly labels: Labels;
  /**
   * Makes this volume an overlayfs view mounted `nosuid,nodev` over the `lower`, `upper` and
   * `work` directories of the named backing volume (IDE-018). Plain named volumes cannot carry
   * mount flags, and a local `bind` volume silently drops them; a real filesystem honours them.
   * The backing volume must exist, belong to the same session and hold those three directories.
   * Callers never pass paths or driver options: the adapter derives them from the backing volume.
   */
  readonly overlayOver?: string;
}

export interface ResourceRef {
  readonly id: string;
  readonly name: string;
  readonly labels: Labels;
}

/** Selects resources by label. Both criteria must hold; omitting both matches everything. */
export interface ResourceFilter {
  /** Exact `key=value` pairs. */
  readonly labels?: Labels;
  /** Label keys that must be present, whatever their value (crash recovery scans). */
  readonly hasLabelKeys?: readonly string[];
}

/** What the engine itself reports about an image it holds (read back to report what really runs). */
export interface ImageInfo {
  /** The image id (config digest), `sha256:<64 hex>`. */
  readonly id: string;
  /** `repository@sha256:<64 hex>` entries the engine recorded for the image; empty for a local build. */
  readonly repoDigests: readonly string[];
  /** Uncompressed size, when the engine reports it. */
  readonly sizeBytes?: number;
}

export interface ContainerLogs {
  readonly stdout: string;
  readonly stderr: string;
}

export interface LogOptions {
  /** Only the last N lines. */
  readonly tail?: number;
  /** Only entries since this timestamp (Docker's `--since`, e.g. an ISO string). */
  readonly since?: string;
}

export interface LogChunk {
  readonly stream: 'stdout' | 'stderr';
  readonly text: string;
}

export interface LogStream {
  /** Stops following. Safe to call more than once. */
  stop(): void;
  /** Settles when the stream ended or was stopped; rejects with `PortError` on engine failure. */
  readonly done: Promise<void>;
}

/** A command to run inside an already running container of the session, with stdin attached. */
export interface AttachRequest {
  readonly containerId: string;
  /** The container must carry the label `tpi.session=<sessionId>`; the adapter refuses any other. */
  readonly sessionId: string;
  /**
   * `uid`, `uid:gid` or a user name. Absent: the container's own configured user; the service
   * health check uses that, because a service image decides which user it needs.
   */
  readonly user?: string;
  /** One absolute executable path followed by its arguments. Never interpreted by a shell. */
  readonly command: readonly string[];
  readonly onStdout: (text: string) => void;
  readonly onStderr: (text: string) => void;
}

export interface AttachedProcess {
  /** Writes text to the process stdin. */
  write(text: string): void;
  /** Closes stdin (the process sees EOF). */
  endInput(): void;
  /** Terminates the attachment (the process sees EOF on stdin and is expected to exit). */
  stop(): void;
  /** Settles when the attachment ended. Never rejects. */
  readonly done: Promise<{ readonly exitCode: number | null }>;
}

/** Binary-safe attachment dedicated to the temporary repository Git control channel. */
export interface AttachedControlProcess {
  write(chunk: Uint8Array): boolean;
  onDrain(callback: () => void): void;
  endInput(): void;
  stop(): void;
  readonly done: Promise<{ readonly exitCode: number | null }>;
}

/**
 * Read-only engine facts needed before anything is created (requirement checks, version report).
 *
 * Serves: DSK-002, DSK-010.
 */
export interface ContainerEngineProbe {
  /** Resolves true when the daemon answers; never rejects for an unreachable daemon. */
  ping(): Promise<boolean>;
  version(): Promise<EngineVersion>;
  /**
   * Docker data root as a path on the HOST filesystem, so free space can be measured. Resolves
   * `undefined` when it is not host-visible (for example inside a Docker Desktop VM).
   */
  dataRoot(): Promise<string | undefined>;
  /**
   * Facts about the engine behind the resolved CLI (OS type, memory, context, flavour hints) for
   * the compatibility checks (DSK-028). Optional so probes that cannot tell skip those checks.
   */
  info?(): Promise<EngineInfo>;
  /**
   * Whether the image pinned by digest is already present. Optional: only the requirement checks use
   * it, to report (and later weigh) the platform images that still have to be downloaded.
   */
  hasImage?(image: string): Promise<boolean>;
}

/**
 * Docker behind an interface. Every created resource MUST carry the label `tpi.session=<id>`
 * so crash recovery can find and remove it.
 *
 * Serves: DSK-002 (engine availability), DSK-005 (environment preparation), DSK-007 (runner host),
 * DSK-011 (local security, cleanup), DSK-012 (crash recovery), RUN-003..RUN-005, RUN-013,
 * IDE-016..IDE-018.
 *
 * Failures reject with `PortError`. `createContainer` rejects with `PortError('denied')` for any
 * option outside the hardened envelope (see `assertContainerSpecAllowed`).
 */
export interface ContainerEnginePort extends ContainerEngineProbe {
  /**
   * Pulls `repository@sha256:<digest>` and verifies the resulting image id/digest matches
   * the requested one. Rejects with `PortError('integrity')` on mismatch (CON-400, RUN-003).
   * An aborted `signal` kills the pull process.
   */
  pullByDigest(image: string, expected: Digest, signal?: CancellationToken): Promise<void>;
  hasImage(image: string): Promise<boolean>;
  /**
   * What the engine holds under `image`, read back from the engine and not from the caller: the id,
   * the digests it recorded and the size. Resolves `undefined` when the image is not present. Used to
   * report the digests of the images that really run (DSK-019).
   */
  inspectImage(image: string): Promise<ImageInfo | undefined>;

  createContainer(spec: ContainerSpec): Promise<string>;
  startContainer(id: string): Promise<void>;
  stopContainer(id: string, timeoutSec?: number): Promise<void>;
  /** Sends `signal` (default `SIGKILL`) to a running container. */
  killContainer(id: string, signal?: string): Promise<void>;
  /** Resolves with the exit code once the container stops. */
  waitContainer(id: string): Promise<number>;
  /** Collects what the container wrote so far. */
  containerLogs(id: string, options?: LogOptions): Promise<ContainerLogs>;
  /** Follows the logs, delivering chunks as they arrive. */
  streamLogs(id: string, onChunk: (chunk: LogChunk) => void, options?: LogOptions): LogStream;
  inspectContainer(id: string): Promise<ContainerInfo>;
  removeContainer(
    id: string,
    options?: { force?: boolean; removeVolumes?: boolean },
  ): Promise<void>;
  listContainers(filter: ResourceFilter): Promise<readonly ContainerInfo[]>;
  /**
   * `docker exec -i` into a running container of the session (the IDE bridge, DSK-007). Rejects
   * with `PortError('denied')` for anything outside `assertAttachAllowed`.
   */
  attachProcess(request: AttachRequest): Promise<AttachedProcess>;
  /** Restricted to the fixed Git helper in a running IDE or repository-provisioner container. */
  attachGitControl?(
    request: Omit<AttachRequest, 'onStdout' | 'onStderr' | 'user'> & {
      /** The Git helper runs as the workspace user; the guard refuses anything else. */
      readonly user: string;
      readonly onStdout: (chunk: Uint8Array) => void;
      readonly onStderr: (chunk: Uint8Array) => void;
    },
  ): Promise<AttachedControlProcess>;

  /** Attach the running IDE or the app-owned Git relay to an isolated network for its session. */
  connectGitNetwork?(containerId: string, network: string, sessionId: string): Promise<void>;

  /**
   * Joins the APP container (the one this process runs in, never a container of a session) to the
   * regular bridge of its session's editor gateway (`tpi-edg-<session>`), so the app can reach the
   * gateway by name when the host's loopback is not reachable from a bridge container. Rejects with
   * `PortError('denied')` for any other network, a network that is not a session-owned editor
   * gateway network, or a container that carries a session label.
   */
  connectContainerToEditorNetwork?(
    containerId: string,
    network: string,
    sessionId: string,
  ): Promise<void>;

  /**
   * Leaves that network again. Idempotent: a network or an endpoint that is already gone counts as
   * left. Applies the same ownership guards as the join.
   */
  disconnectContainerFromEditorNetwork?(
    containerId: string,
    network: string,
    sessionId: string,
  ): Promise<void>;

  /**
   * Creates the network and READS IT BACK: when the engine did not apply `internal` or
   * `hostIsolated` (an engine that ignores the option) the network is removed again and this rejects
   * with `PortError('denied')`. Callers can rely on the isolation they asked for.
   */
  createNetwork(spec: NetworkSpec): Promise<string>;
  /** Rejects with `PortError('not-found')` when the network does not exist. */
  inspectNetwork(name: string): Promise<NetworkInfo>;
  removeNetwork(id: string): Promise<void>;
  listNetworks(filter: ResourceFilter): Promise<readonly ResourceRef[]>;

  createVolume(spec: VolumeSpec): Promise<string>;
  /** Reads back an existing volume (`not-found` when there is none). */
  inspectVolume(name: string): Promise<VolumeInfo>;
  removeVolume(name: string): Promise<void>;
  listVolumes(filter: ResourceFilter): Promise<readonly ResourceRef[]>;
}
