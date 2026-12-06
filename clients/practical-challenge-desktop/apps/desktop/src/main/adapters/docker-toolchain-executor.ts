import { parsePinnedImage } from '@tpi/contracts';
import {
  MAVEN_SETTINGS_FILE,
  PortError,
  ROLE_LABEL_KEY,
  STUDENT_USER,
  assertServiceAlias,
  proxyEnvironment,
  attemptLabels,
  sessionLabels,
  sharesWorkspaceVolume,
  toolchainFamily,
  type CancellationToken,
  type ContainerEnginePort,
  type EgressGatewayPort,
  type ContainerSpec,
  type LogChunk,
  type ServiceSupervisorPort,
  type ToolchainExecution,
  type ToolchainFamily,
  type ToolchainExecutorPort,
  type ToolchainNetworking,
  type ToolchainPublication,
  type ToolchainOutcome,
  type ToolchainRunSpec,
} from '@tpi/core';
import { ideResourceNames, sessionAttemptKey } from './docker-ide-provider';
import {
  MAVEN_REPOSITORY_DIR,
  NPM_CACHE_ROLE,
  mavenCacheVolumeName,
  mavenCacheVolumeReady,
  npmCacheVolumeName,
  toolchainContainerName,
} from './toolchain-names';
import { probeFrontendListener } from './frontend-listener-probe';

export interface DockerToolchainExecutorDeps {
  readonly engine: ContainerEnginePort;
  /** Egress enforcement: the internal network of the session and its proxy (RUN-015). */
  readonly egress: EgressGatewayPort;
  /** Declared services and published ports: started before the toolchain container (RUN-006, RUN-010). */
  readonly services: ServiceSupervisorPort;
  /** How long to wait for the log stream to drain after the container exited. Default 5 s. */
  readonly logDrainMs?: number;
}

export const TOOLCHAIN_ROLE = 'toolchain';
/** Label that ties a toolchain container to its run. */
export const RUN_LABEL_KEY = 'tpi.run';
/**
 * Label that says which component (toolchain alias) a container runs. Two backends can share an image,
 * so the API tab tells their containers apart by this label and never by the image alone.
 */
export const ALIAS_LABEL_KEY = 'tpi.alias';

/** uid:gid of the student: files written to the workspace stay editable from the IDE. */
const TOOLCHAIN_USER = STUDENT_USER;
const TOOLCHAIN_HOME = '/home/tpi';
/** Where the workspace volume sits for a v2 component (the stack schema keeps every component under it). */
const WORKSPACE_MOUNT = '/workspace';

/** Where the read-only egress client configuration (Maven settings) shows up in a toolchain. */
export const EGRESS_CONFIG_MOUNT = '/etc/tpi-egress';

/**
 * Environment a known toolchain image needs to work as a non-root user on a read-only root
 * filesystem, keyed by image repository. Anything else only gets `HOME`. `viaProxy` is true when
 * the container reaches the outside only through the egress proxy.
 */
const PROFILES: Readonly<Record<string, (viaProxy: boolean) => Readonly<Record<string, string>>>> =
  {
    maven: (viaProxy) => ({
      MAVEN_CONFIG: `${TOOLCHAIN_HOME}/.m2`,
      MAVEN_OPTS: `-Duser.home=${TOOLCHAIN_HOME}`,
      // No TTY: the per-chunk download progress bars would only flood the terminal. Maven ignores
      // HTTP_PROXY and the JVM proxy properties, so its proxy comes from a mounted settings file.
      MAVEN_ARGS: viaProxy
        ? `--no-transfer-progress --settings ${EGRESS_CONFIG_MOUNT}/${MAVEN_SETTINGS_FILE}`
        : '--no-transfer-progress',
    }),
    // The proxy itself reaches npm through `npm_config_proxy` (see `proxyEnvironment`). The cache
    // lives on its own volume, not under the tmpfs HOME that disappears with every run. The update
    // notifier and the funding message only add requests and noise to a throwaway container.
    node: () => ({
      npm_config_cache: NPM_CACHE_DIR,
      npm_config_update_notifier: 'false',
      npm_config_fund: 'false',
    }),
  };

/**
 * Upper bounds for the toolchain container, whatever the stack asks for (the backend sends the
 * limits and the contract only requires them positive). Today's stack is 2 CPU, 1536 MB, 512 pids.
 */
export const MAX_TOOLCHAIN_CPUS = 4;
export const MAX_TOOLCHAIN_MEMORY_MB = 4096;
export const MAX_TOOLCHAIN_PIDS = 1024;

export function clampToolchainLimits(limits: {
  readonly cpus: number;
  readonly memoryMb: number;
  readonly pids: number;
}): { readonly cpus: number; readonly memoryMb: number; readonly pids: number } {
  return {
    cpus: Math.min(limits.cpus, MAX_TOOLCHAIN_CPUS),
    memoryMb: Math.min(limits.memoryMb, MAX_TOOLCHAIN_MEMORY_MB),
    pids: Math.min(limits.pids, MAX_TOOLCHAIN_PIDS),
  };
}

/**
 * JVM settings of a Maven toolchain. `JAVA_TOOL_OPTIONS` reaches every JVM of the container: Maven, the
 * Surefire fork and the application `spring-boot:run` forks. Two of them run at once, so each gets a
 * quarter of the container limit as heap; the serial collector has the smallest footprint.
 */
export const JAVA_HEAP_OPTIONS = '-XX:MaxRAMPercentage=25 -XX:+UseSerialGC';

/** Largest V8 old space of a Node toolchain, in MB. */
export const MAX_NODE_OLD_SPACE_MB = 768;

/**
 * Runtime memory settings of a toolchain container, by family and by its (clamped) memory limit in MB.
 * Without them each runtime sizes itself from defaults that do not account for the other processes of
 * the same container.
 */
export function heapSizingEnvironment(
  family: ToolchainFamily,
  memoryMb: number,
): Readonly<Record<string, string>> {
  if (family === 'maven') return { JAVA_TOOL_OPTIONS: JAVA_HEAP_OPTIONS };
  if (family === 'node') {
    const oldSpaceMb = Math.min(MAX_NODE_OLD_SPACE_MB, Math.floor(memoryMb / 2));
    return { NODE_OPTIONS: `--max-old-space-size=${String(oldSpaceMb)}` };
  }
  // Workstation GC: the server GC keeps one heap per core.
  if (family === 'dotnet') return { DOTNET_gcServer: '0' };
  return {};
}

/** Home of the `node` user of the official Node image: it exists there, owned by uid 1000. */
const NODE_USER_HOME = '/home/node';
/** Where npm keeps its cache in a Node toolchain; it is on the per-session cache volume. */
export const NPM_CACHE_DIR = `${NODE_USER_HOME}/.npm`;

/**
 * Per image repository, the extra named volume a toolchain mounts besides the workspace. Node only:
 * the npm cache outlives a run (a throwaway container would start every `npm ci` cold) without living
 * in `/workspace`, where it would reach the telemetry and the delivery. The target is a directory the
 * image already has, owned by the student's uid 1000: Docker copies that ownership into the empty
 * volume on first use, so the volume is writable without a root helper.
 */
const CACHE_MOUNTS: Readonly<Record<string, string>> = { node: NODE_USER_HOME };

/** The directory a toolchain image mounts its cache volume at, if its repository has one. */
function cacheTargetOf(image: string): string | undefined {
  const pinned = parsePinnedImage(image);
  if (!pinned.ok || !Object.hasOwn(CACHE_MOUNTS, pinned.value.repository)) return undefined;
  return CACHE_MOUNTS[pinned.value.repository];
}

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

export { toolchainContainerName };

/**
 * `ToolchainExecutorPort` over `ContainerEnginePort` (RUN-003..RUN-005, RUN-013). One throwaway
 * container per run: non-root, `cap-drop=ALL`, `no-new-privileges`, read-only root filesystem,
 * the session workspace volume at the declared workdir and nothing else from the host, no socket,
 * the session INTERNAL network (no route out, no external DNS), labelled `tpi.session=<id>`;
 * removed as soon as the run ends. Every create goes through the adapter and its policy guard.
 *
 * Egress (RUN-015): under `ALLOWLIST` the container gets the proxy environment and Maven settings
 * and can only reach the hosts the proxy lets through; under `NONE` it has no proxy at all. The
 * gateway is prepared before the container exists and a failure there fails the run (fail closed).
 * Traffic that ignores the proxy simply finds no route.
 *
 * Node toolchains also mount the session's npm cache volume (see `CACHE_MOUNTS`). Maven toolchains
 * mount the session's Maven repository volume and use it as their local repository, so a later run
 * does not download everything again and the IDE can read the libraries for code completion. The
 * IDE creates that volume and gives it the student's ownership; when it is missing or not the plain
 * session volume, the run goes on exactly as before (the repository on the throwaway HOME).
 *
 * Services (RUN-006, RUN-010): after the gateway and before the container, the declared services are
 * started on the same internal network under their aliases, waited on with their own health timeout
 * and the declared ports are published on loopback. The wait is re-entered on every run but reuses
 * the running services, so a session starts each one once.
 *
 * Memory: each run gets explicit runtime settings for its family (`heapSizingEnvironment`), derived from
 * the clamped limit.
 */
export function createDockerToolchainExecutor(
  deps: DockerToolchainExecutorDeps,
): ToolchainExecutorPort {
  const engine = deps.engine;
  const drainMs = deps.logDrainMs ?? 5_000;
  /** One pull per image at a time: parallel first runs must not pull twice. */
  const preparing = new Map<string, Promise<void>>();

  /** One cache volume creation per session at a time: parallel first runs share it. */
  const creatingCache = new Map<string, Promise<void>>();

  /**
   * The npm cache volume of the session, created on the first Node run. `volume create` of a volume
   * that exists is a no-op, so a later run (or a volume that cleanup removed meanwhile) needs no
   * bookkeeping here. It carries the session label only, never the attempt's: cleanup removes it
   * with the other session resources (RUN-013) and no other session or attempt may mount it.
   */
  function ensureCacheVolume(sessionId: string): Promise<void> {
    let pending = creatingCache.get(sessionId);
    if (pending === undefined) {
      pending = engine
        .createVolume({
          name: npmCacheVolumeName(sessionId),
          labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: NPM_CACHE_ROLE }),
        })
        .then(() => undefined)
        .finally(() => {
          creatingCache.delete(sessionId);
        });
      creatingCache.set(sessionId, pending);
    }
    return pending;
  }

  async function ensureImage(
    image: string,
    onOutput: (chunk: LogChunk) => void,
    signal?: CancellationToken,
  ): Promise<void> {
    const pinned = parsePinnedImage(image);
    if (!pinned.ok) throw new PortError('denied', pinned.error);
    // `hasImage` demands the pinned digest locally: another image under the same name is refused.
    if (await engine.hasImage(image)) return;
    let pending = preparing.get(image);
    if (pending === undefined) {
      onOutput({
        stream: 'stderr',
        text: `[tpi-run] descargando ${pinned.value.repository} (primer uso, verificado por digest)...\n`,
      });
      pending = engine.pullByDigest(image, pinned.value.digest, signal).finally(() => {
        preparing.delete(image);
      });
      preparing.set(image, pending);
    }
    await pending;
  }

  function containerSpec(
    spec: ToolchainRunSpec,
    networking: ToolchainNetworking,
    mavenCache: boolean,
  ): ContainerSpec {
    const { toolchain, sessionId } = spec;
    const attemptKey = spec.attemptKey ?? sessionAttemptKey(sessionId);
    const names = ideResourceNames(sessionId, attemptKey);
    const repository = parsePinnedImage(toolchain.image);
    const profile =
      repository.ok && Object.hasOwn(PROFILES, repository.value.repository)
        ? PROFILES[repository.value.repository]
        : undefined;
    const cacheTarget = cacheTargetOf(toolchain.image);
    const proxy = networking.proxy;
    const profileEnv = profile?.(proxy !== undefined) ?? {};
    const firstExtraNetwork = networking.extraNetworks?.[0];
    const limits = clampToolchainLimits(toolchain.limits);
    return {
      name: toolchainContainerName(sessionId, spec.runId),
      image: toolchain.image,
      user: TOOLCHAIN_USER,
      workdir: spec.workdir,
      command: spec.command,
      env: {
        // Heap sizing first: a same-named variable of the stack (next) wins over it.
        ...heapSizingEnvironment(toolchainFamily(toolchain), limits.memoryMb),
        // Stack-derived variables: every platform variable below overrides a same-named one.
        ...spec.env,
        HOME: TOOLCHAIN_HOME,
        ...(proxy === undefined ? {} : proxyEnvironment(proxy)),
        ...profileEnv,
        ...(mavenCache
          ? {
              MAVEN_OPTS: [profileEnv.MAVEN_OPTS, `-Dmaven.repo.local=${MAVEN_REPOSITORY_DIR}`]
                .filter((part) => part !== undefined)
                .join(' '),
            }
          : {}),
        ...(toolchainFamily(toolchain) === 'dotnet'
          ? {
              DOTNET_CLI_HOME: TOOLCHAIN_HOME,
              DOTNET_CLI_UI_LANGUAGE: 'en-US',
              DOTNET_CLI_TELEMETRY_OPTOUT: '1',
              DOTNET_SKIP_FIRST_TIME_EXPERIENCE: '1',
              DOTNET_NOLOGO: '1',
              NUGET_PACKAGES: '/opt/tpi/nuget',
              // Runtime has no network: audit requests would stall and report NU1900 on every restore.
              NuGetAudit: 'false',
              NUGET_HTTP_CACHE_PATH: `${TOOLCHAIN_HOME}/.nuget/http-cache`,
              MSBUILDDISABLENODEREUSE: '1',
            }
          : {}),
      },
      network: networking.network,
      ...(spec.networkAlias === undefined ? {} : { networkAlias: spec.networkAlias }),
      ...(networking.extraNetworks === undefined || networking.extraNetworks.length === 0
        ? {}
        : {
            extraNetworks: networking.extraNetworks,
            ...(spec.networkAlias === undefined || firstExtraNetwork === undefined
              ? {}
              : {
                  extraNetworkAliases: {
                    [firstExtraNetwork]: spec.networkAlias,
                  },
                }),
          }),
      mounts: [
        // noCopy: the image has no such directory; Docker must not chown the workspace to root.
        {
          volume: names.workspace,
          // A v2 component shares one volume: it is mounted at the workspace root, and the run starts in
          // the folder of the component. A v1 toolchain keeps the mount at its own workdir.
          target: sharesWorkspaceVolume(toolchain, WORKSPACE_MOUNT)
            ? WORKSPACE_MOUNT
            : toolchain.workdir,
          noCopy: true,
        },
        ...(networking.configVolume === undefined
          ? []
          : [{ volume: networking.configVolume, target: EGRESS_CONFIG_MOUNT, readOnly: true }]),
        ...(cacheTarget === undefined
          ? []
          : [{ volume: npmCacheVolumeName(sessionId), target: cacheTarget }]),
        // noCopy: the ownership comes from the IDE's mount (see MAVEN_REPOSITORY_DIR), never from
        // whatever the toolchain image has at that path.
        ...(mavenCache
          ? [
              {
                volume: mavenCacheVolumeName(sessionId),
                target: MAVEN_REPOSITORY_DIR,
                noCopy: true,
              },
            ]
          : []),
      ],
      tmpfs: [
        // exec: the JVM (jansi, JNA, ...) extracts native libraries into /tmp and maps them executable.
        { target: '/tmp', sizeMb: 256, mode: '1777', exec: true },
        { target: TOOLCHAIN_HOME, sizeMb: 512, uid: 1000, gid: 1000, mode: '0700' },
      ],
      limits,
      labels: attemptLabels(sessionId, attemptKey, {
        [ROLE_LABEL_KEY]: TOOLCHAIN_ROLE,
        [RUN_LABEL_KEY]: spec.runId,
        [ALIAS_LABEL_KEY]: toolchain.alias,
      }),
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
    };
  }

  return {
    async start(spec, onOutput, signal): Promise<ToolchainExecution> {
      if (spec.networkAlias !== undefined) assertServiceAlias(spec.networkAlias);
      const cancelled = (): boolean => signal?.aborted === true;
      await ensureImage(spec.toolchain.image, onOutput, signal);
      // The run may have been cancelled while the image was being pulled: start nothing.
      if (cancelled()) {
        throw new PortError('timeout', 'The run was cancelled before the toolchain started.');
      }
      const pinned = parsePinnedImage(spec.toolchain.image);
      if (
        pinned.ok &&
        !Object.hasOwn(PROFILES, pinned.value.repository) &&
        toolchainFamily(spec.toolchain) !== 'dotnet'
      ) {
        onOutput({
          stream: 'stderr',
          text: `[tpi-run] Warning: no runtime profile is configured for image repository "${pinned.value.repository}" (toolchain "${spec.toolchain.alias}"). Running with the default hardened environment; tool-specific cache and proxy settings may be unavailable.\n`,
        });
      }
      const networking = await deps.egress.prepare(spec.sessionId, spec.egress);
      // RUN-010: the declared services run (and are healthy) BEFORE the toolchain container exists;
      // RUN-006: the declared ports are published (loopback) at the same moment. A failure here
      // fails the run: the toolchain never starts without the environment its command expects. The
      // run's cancellation token interrupts the bring-up, so cancelling is never stuck in a health
      // wait.
      // An empty stack is still passed on: the supervisor removes what an earlier run declared.
      await deps.services.ensureStarted(spec.sessionId, spec.services, spec.ports, signal);

      if (cacheTargetOf(spec.toolchain.image) !== undefined) {
        await ensureCacheVolume(spec.sessionId);
      }

      const mavenCache =
        toolchainFamily(spec.toolchain) === 'maven' &&
        (await mavenCacheVolumeReady(engine, spec.sessionId, { create: false }));

      const id = await engine.createContainer(containerSpec(spec, networking, mavenCache));
      const discard = (): Promise<void> =>
        engine.removeContainer(id, { force: true }).catch(() => undefined);
      if (cancelled()) {
        await discard();
        throw new PortError('timeout', 'The run was cancelled before the toolchain started.');
      }
      let logs: ReturnType<ContainerEnginePort['streamLogs']>;
      try {
        await engine.startContainer(id);
        logs = engine.streamLogs(id, onOutput);
      } catch (error) {
        await discard();
        throw error;
      }
      // Output errors must not become unhandled rejections; engine failure shows in `wait`.
      const drained = logs.done.catch(() => undefined);
      let active = true;

      // A toolchain is only on `--internal` networks, where Docker publishes nothing: the declared
      // ports of a server run go out through app-owned forwarders that live as long as the run. A
      // failure fails the run (the forwarders are already gone, the container is discarded).
      const targeted =
        spec.networkAlias === undefined
          ? []
          : spec.ports.filter(
              (mapping) => mapping.toolchain?.toLowerCase() === spec.networkAlias?.toLowerCase(),
            );
      let publication: ToolchainPublication | undefined;
      if (targeted.length > 0) {
        try {
          publication = await deps.services.publishToolchainPorts(
            {
              sessionId: spec.sessionId,
              runId: spec.runId,
              containerId: id,
              ports: targeted,
            },
            signal,
          );
        } catch (error) {
          active = false;
          logs.stop();
          await discard();
          throw error;
        }
      }

      const finished = (async (): Promise<ToolchainOutcome> => {
        try {
          const exitCode = await engine.waitContainer(id);
          // The log stream ends by itself once the container exited: let the tail arrive.
          let giveUp: ReturnType<typeof setTimeout> | undefined;
          await Promise.race([
            drained,
            new Promise<void>((resolve) => {
              giveUp = setTimeout(resolve, drainMs);
            }),
          ]);
          clearTimeout(giveUp);
          const info = await engine.inspectContainer(id).catch(() => undefined);
          return { exitCode, oomKilled: info?.oomKilled === true };
        } catch (error) {
          throw error instanceof PortError
            ? error
            : new PortError('unknown', `Toolchain run failed: ${messageOf(error)}`);
        } finally {
          active = false;
          logs.stop();
          await publication?.release();
          await discard();
        }
      })();

      return {
        finished,
        discoverFrontendListener: () =>
          probeFrontendListener(
            engine,
            {
              containerId: id,
              sessionId: spec.sessionId,
              attemptKey: spec.attemptKey ?? sessionAttemptKey(spec.sessionId),
              runId: spec.runId,
              network: networking.network,
            },
            () => active && !cancelled(),
          ),
        // The engine decides a port that the stack left to it (host_publication AUTO): read it back.
        publishedPorts: () => Promise.resolve(publication?.ports ?? []),
        kill: async () => {
          active = false;
          // The kill must not be swallowed: if `docker kill` fails, force-remove the container so
          // the run can settle (the Runner ends it as TIMEOUT/CANCELLED).
          try {
            await engine.killContainer(id);
          } catch {
            try {
              await engine.removeContainer(id, { force: true });
            } catch {
              // The container may already be gone; `wait` decides the ending.
            }
          }
        },
      };
    },
  };
}
