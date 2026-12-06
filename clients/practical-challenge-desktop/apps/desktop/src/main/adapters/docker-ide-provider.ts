import {
  ATTEMPT_LABEL_KEY,
  createCancellationToken,
  GIT_RELAY_ALIAS,
  IdeStartupError,
  PortError,
  ROLE_LABEL_KEY,
  sessionLabels,
  SESSION_LABEL_KEY,
  toolchainFamily,
  STUDENT_USER,
  attemptLabels,
  isSafeResourceRef,
  isValidSessionId,
  proxyEnvironment,
  workspaceVolumeLabels,
  type CleanupReport,
  type ContainerEnginePort,
  type DeviceProofBridge,
  type ContainerSpec,
  type EditorGatewayPort,
  type EgressPolicy,
  type IdeEgressNetworking,
  type IdeEgressPort,
  type IdeHandle,
  type IdeHealth,
  type IdeHealthReport,
  type IdeProviderPort,
  type IdeStartRequest,
  type IdeStartStep,
  type ImageMount,
  type PreparedWorkspace,
  type SessionResourceCleaner,
  type SessionTokenAccessor,
  type TmpfsMount,
} from '@tpi/core';
import { GitControlChannel } from './git-control-channel';
import {
  CSHARP_TOOLCHAIN_DIR,
  MAVEN_REPOSITORY_DIR,
  mavenCacheVolumeName,
  mavenCacheVolumeReady,
} from './toolchain-names';
import type { Stack } from '@tpi/contracts';

/**
 * The session's C# toolchain image, mounted whole and read-only, where the IDE reads the .NET SDK and
 * the NuGet packages for C# code completion (see CSHARP_TOOLCHAIN_DIR), or nothing when the stack has
 * no C# toolchain. The first one wins: every C# toolchain of a stack uses the same platform image.
 */
export function dotnetImageMounts(stack: Stack | undefined): readonly ImageMount[] {
  const dotnet = stack?.toolchains.find((toolchain) => toolchainFamily(toolchain) === 'dotnet');
  if (dotnet === undefined) return [];
  return [{ image: dotnet.image, target: CSHARP_TOOLCHAIN_DIR }];
}
import {
  newGitRelaySecret,
  startGitProofHttpProxy,
  type GitProofHttpProxy,
} from './git-proof-http-proxy';
import { m } from '@tpi/core';

/** Where the IDE image comes from: a pinned reference, or a reason it is not available. */
export interface IdeImageSource {
  /** Resolves a `repository@sha256:<digest>` reference that exists locally. */
  resolve(): Promise<string>;
  /**
   * Aborts a build that is in flight (development sources only), so quitting does not wait for it.
   * A no-op when nothing is being built.
   */
  cancel?(): void;
}

/** What a student reads when an image of the environment is missing in a packaged app. */
export const ENVIRONMENT_NOT_INSTALLED = (): string =>
  m('adaptersDockerIdeProvider.el-entorno-de-la-evaluacion');

/** An image other than the IDE's that a session needs, checked before anything is created. */
export interface PreflightImage {
  /** Name used in messages, e.g. `editor gateway`. */
  readonly label: string;
  readonly source: IdeImageSource;
}

export interface DockerIdeProvider extends IdeProviderPort {
  /**
   * Arms the app-owned Git relay for a matching internal delivery request. A `DEADLINE` trigger also
   * carries the server-issued upload claim of the registered final push; the relay forwards it only for
   * that push's receive advertisement and receive-pack.
   */
  setSubmitPushTrigger(
    sessionId: string,
    requestId: string,
    trigger?: 'SUBMIT' | 'AUTO_PERIODIC' | 'DEADLINE',
    deadlineUploadId?: string,
  ): void;
}

/** Whether this start is the guided tutorial. Any failure (a rejection or a throw) means no tutorial. */
async function readIdeTutorial(deps: Pick<DockerIdeProviderDeps, 'ideTutorial'>): Promise<boolean> {
  try {
    return (await deps.ideTutorial?.()) === true;
  } catch {
    return false;
  }
}

export interface DockerIdeProviderDeps {
  readonly engine: ContainerEnginePort;
  readonly cleaner: SessionResourceCleaner;
  readonly image: IdeImageSource;
  /** Paired session custody for the app-owned Git proof relay. */
  readonly gitControl?: () =>
    | {
        readonly origin: string;
        readonly proof: DeviceProofBridge;
        readonly credentials: SessionTokenAccessor;
      }
    | undefined;
  /**
   * The other images the session creates containers from (the editor gateway, the egress proxy,
   * which the toolchain proxy shares). They are resolved and checked together with the IDE image at
   * the `image` step, so a missing one fails the start BEFORE any container, network or volume
   * exists, not halfway through.
   */
  readonly preflightImages?: readonly PreflightImage[];
  /**
   * The app is packaged: a missing image is a broken installation, and the message says so in
   * words for the student instead of telling a developer which command builds it.
   */
  readonly packaged?: boolean;
  /**
   * The only exit of the IDE (IDE-009): a dedicated `--internal` network shared with the allowlist
   * proxy and the editor gateway only, plus the `--internal` network it shares with the toolchains.
   * The IDE container joins those two and no other.
   */
  readonly egress: IdeEgressPort;
  /** What the IDE may reach through that proxy: the backend, nothing else. */
  readonly egressPolicy: EgressPolicy;
  /** Publishes the editor on the host's loopback (IDE-016); the IDE container publishes nothing. */
  readonly gateway: EditorGatewayPort;
  /** Optional preview gateway for the preview window (HU24-C). Uses the same hardened image and policy. */
  readonly previewGateway?: EditorGatewayPort;
  /** True when `url` answers HTTP with a status below 500. Never rejects. */
  readonly probe: (url: string) => Promise<boolean>;
  /** Anomalies that were handled (a helper container that died and was brought back). */
  readonly onWarning?: (message: string) => void;
  /** A fresh random per-session editor secret. */
  readonly generateSecret: () => string;
  /**
   * The display language the IDE starts in (`es`, `en` or `pt-br`), read each time a container is
   * created so a resume speaks the language the student has now. Absent: the image decides.
   */
  readonly language?: () => string;
  /**
   * Whether the attempt this IDE serves is the guided IDE tutorial (`ide_tutorial` of the exchange, or the dev
   * switch). Read each time a container is created. Only a true value reaches the container, as
   * `TPI_IDE_TUTORIAL=1`; absent or false leaves the environment exactly as it was.
   */
  readonly ideTutorial?: () => boolean | Promise<boolean>;
  readonly sleep: (ms: number) => Promise<void>;
  readonly now: () => number;
  readonly preferredPort?: number;
  readonly readyTimeoutMs?: number;
  readonly pollIntervalMs?: number;
}

/** Port code-server listens on inside the container (`images/ide`). */
export const IDE_CONTAINER_PORT = 8443;
export const DEFAULT_IDE_PORT = 8443;
/** Name of the variable the image entrypoint reads the secret from (`images/ide/entrypoint.sh`). */
export const IDE_SECRET_ENV = 'TPI_IDE_SECRET';
/** Name of the variable the image entrypoint reads the display language from. */
export const IDE_LANGUAGE_ENV = 'TPI_IDE_LANGUAGE';
/** Set (to `1`) only on the IDE of the guided tutorial: the assistant extension starts the wizard when it sees it. */
export const IDE_TUTORIAL_ENV = 'TPI_IDE_TUTORIAL';

/** Set only on the tutorial's IDE; the assistant extension reads it to explain it is not a real attempt. */
export const IDE_ATTEMPT_KEY_ENV = 'TPI_ATTEMPT_KEY';
/** The prefix of the tutorial's attempt keys (`tutorial-ids.ts`); a real attempt never starts with it. */
const TUTORIAL_ATTEMPT_PREFIX = 'a-tutorial-';
/** The image's language helper and the code-server user data dir it writes `User/argv.json` under. */
export const IDE_LANGUAGE_HELPER = '/opt/tpi/langpacks.mjs';
export const IDE_USER_DATA_DIR = '/home/student/.local/share/code-server';
const IDE_NODE = '/opt/code-server/lib/node';
/**
 * A language change is a few bytes, but it runs before the editor opens and changes run one after
 * the other: a stuck `docker exec` must not hold the IDE. `timeout` kills the helper inside the
 * container first (TERM at 10 s, KILL 2 s later), so it is gone by the time the app gives up at 15 s
 * (the `docker exec` client alone would leave it running and able to write a stale language late).
 */
const TIMEOUT_BINARY = '/usr/bin/timeout';
const LANGUAGE_DEADLINE_SECONDS = 10;
const LANGUAGE_KILL_AFTER_SECONDS = 2;
export const LANGUAGE_TIMEOUT_MS = 15_000;
export const IDE_ROLE = 'ide';
/** Private tmpfs of the tpiagent user (push snapshots); must match the agent's default directory. */
export const AGENT_PRIVATE_DIR = '/var/lib/tpi-agent';

/** tmpfs where the bridge creates its unix socket inside the IDE container. */
export const RUNNER_SOCKET_DIR = '/run/tpi';

/**
 * Writable scratch areas of the IDE container (its rootfs is read-only). Exported so integration
 * tests build their IDE container from the very same list instead of copying literals.
 */
/**
 * Memory of the IDE container (decision D5 of the dynamic WSL memory plan): a guarantee the kernel
 * keeps for it when the Docker VM runs short, and a high cap that is only a safety net (jdtls runs
 * with `-Xmx512m` and tsserver with 512 MB, so neither gets near it). Swap is never beyond the cap.
 */
export const IDE_MEMORY_RESERVATION_MB = 768;
export const IDE_MEMORY_LIMIT_MB = 3072;

export const IDE_TMPFS: readonly TmpfsMount[] = [
  { target: '/tmp', sizeMb: 256, mode: '1777' },
  { target: '/home/student', sizeMb: 512, uid: 1000, gid: 1000, mode: '0700' },
  // Home of the Runner bridge socket: owned by tpiagent, traversable by the student group
  // only; the socket inside it is 0660 tpiagent:student (RUN-001, see images/ide/runner).
  { target: RUNNER_SOCKET_DIR, sizeMb: 1, uid: 1001, gid: 1000, mode: '0750' },
  // Private working area of the telemetry agent (git push snapshots). The rootfs is read-only,
  // so the image's /var/lib/tpi-agent is not writable at run time: without this mount every push
  // failed with EROFS. Owned by tpiagent only (0700), invisible to the student. Sized for the
  // snapshot byte cap (GIT_SNAPSHOT_MAX_BYTES = 128 MiB) plus metadata; tmpfs pages count
  // against the IDE container memory limit, which is why the cap is kept small.
  { target: AGENT_PRIVATE_DIR, sizeMb: 160, uid: 1001, gid: 1001, mode: '0700' },
];

const STUDENT = STUDENT_USER;

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

/** The attempt a session without an explicit one works on: the session-keyed fallback (design 3). */
/**
 * How an attempt key is named in an error message: only a short suffix, never the key (it is a
 * capability to reach a workspace, and error messages end up in logs and support bundles).
 */
export function keyTag(attemptKey: string): string {
  return attemptKey.length > 8 ? `…${attemptKey.slice(-4)}` : '…';
}

export const sessionAttemptKey = (sessionId: string): string => `s-${sessionId}`;

/**
 * Names of every resource of one session. The containers and the init container follow the SESSION;
 * the workspace volumes follow the ATTEMPT (`tpi-ws-<attemptKey>` and `.data`, with legacy `-data` reuse), so a later session of
 * the same attempt finds the same work (DSK-017).
 */
export function ideResourceNames(sessionId: string, attemptKey = sessionAttemptKey(sessionId)) {
  return {
    container: `tpi-ide-${sessionId}`,
    workspace: `tpi-ws-${attemptKey}`,
    backing: `tpi-ws-${attemptKey}.data`,
    init: `tpi-wsinit-${sessionId}`,
  };
}

interface SessionState {
  readonly attemptKey: string;
  readonly image: string;
  /** The stack of the start request (absent in demos and tests): it says whether C# is there. */
  readonly stack: Stack | undefined;
  readonly secret: string;
  /** The session `--internal` network and the IDE proxy on it (set once the egress is prepared). */
  networking: IdeEgressNetworking | undefined;
  handle: IdeHandle | undefined;
  /** The editor gateway container that publishes `handle`'s port. */
  gatewayId: string | undefined;
  /** Health checks in a row in which a dead gateway could not be brought back. */
  gatewayRecoveryFailures: number;
  cancelled: boolean;
  gitRelay: GitProofHttpProxy | undefined;
  gitRelayChannel: GitControlChannel | undefined;
  gitSignal: ReturnType<typeof createCancellationToken> | undefined;
  gitRelayContainerId: string | undefined;
}

/**
 * After this many health checks in a row in which the dead editor gateway could not be brought back
 * the provider stops trying and reports it: a gateway that keeps dying has a cause a retry will not
 * remove.
 */
export const MAX_GATEWAY_RECOVERY_FAILURES = 3;
/** How long a recovered gateway gets to answer before the check reports it. */
const GATEWAY_RECOVERY_WAIT_MS = 10_000;

/**
 * `IdeProviderPort` over `ContainerEnginePort`. The container is as hardened as `run-ide.mjs`
 * makes it (read-only rootfs, cap-drop ALL, no-new-privileges, limits, secret through the CLI
 * environment, `nosuid,nodev` overlay workspace) but every create goes through the adapter and its
 * policy guard.
 *
 * Network (IDE-009, IDE-016): the IDE sits ONLY on two `--internal` networks, so it has no route to
 * the internet, the LAN or the Docker host and no external DNS. One is shared with the toolchains
 * (RUN-005) and carries no proxy. The other is dedicated to the IDE, its allowlist egress proxy and
 * the editor gateway: the proxy (the backend, nothing else) is the IDE's one exit, reached through
 * the usual proxy variables, and no toolchain can reach it. Docker does not publish ports of
 * containers that are only on internal networks, so the editor is published by the editor gateway,
 * a separate container that forwards to the IDE by name and enforces Host and Origin: the IDE
 * container itself publishes nothing.
 *
 * It is a single-user, in-memory supervisor: it remembers the secret and image of the sessions it
 * started. Reattaching to a container left by a crash is a later unit (DSK-012).
 */
export function createDockerIdeProvider(deps: DockerIdeProviderDeps): DockerIdeProvider {
  const engine = deps.engine;
  const preferredPort = deps.preferredPort ?? DEFAULT_IDE_PORT;
  const readyTimeoutMs = deps.readyTimeoutMs ?? 90_000;
  const pollIntervalMs = deps.pollIntervalMs ?? 500;
  const sessions = new Map<string, SessionState>();

  function assertSessionId(sessionId: string): void {
    if (!isValidSessionId(sessionId) || !isSafeResourceRef(`tpi-ws-${sessionId}-data`)) {
      throw new PortError('denied', `"${sessionId}" is not a valid session id.`);
    }
  }

  function assertAttemptKey(attemptKey: string): void {
    // The key lands in a volume name and a label value: plain characters only, a bounded length.
    if (!/^[as]-[A-Za-z0-9][A-Za-z0-9_-]{0,63}$/.test(attemptKey)) {
      throw new PortError('denied', `The attempt key ${keyTag(attemptKey)} is not valid.`);
    }
  }

  function known(sessionId: string): SessionState {
    const state = sessions.get(sessionId);
    if (state === undefined) {
      throw new PortError('not-found', `No IDE was started for session ${sessionId}.`);
    }
    return state;
  }

  async function closeGitControl(state: SessionState): Promise<void> {
    state.gitSignal?.abort();
    state.gitSignal = undefined;
    state.gitRelayChannel?.close();
    state.gitRelayChannel = undefined;
    const relay = state.gitRelay;
    state.gitRelay = undefined;
    await relay?.close().catch(() => undefined);
    if (state.gitRelayContainerId !== undefined) {
      await engine
        .removeContainer(state.gitRelayContainerId, { force: true })
        .catch(() => undefined);
      state.gitRelayContainerId = undefined;
    }
  }

  async function assertImagePresent(label: string, image: string): Promise<void> {
    if (await engine.hasImage(image)) return;
    throw new PortError(
      'not-found',
      deps.packaged === true
        ? ENVIRONMENT_NOT_INSTALLED()
        : `The ${label} image ${image} is not available locally.`,
    );
  }

  /** Creates, starts and waits for the one-shot container that prepares the overlay directories. */
  async function initBacking(
    sessionId: string,
    attemptKey: string,
    image: string,
    backing: string,
  ): Promise<void> {
    const names = ideResourceNames(sessionId, attemptKey);
    const id = await engine.createContainer({
      name: names.init,
      image,
      user: STUDENT,
      entrypoint: '/bin/mkdir',
      command: ['-p', '/workspace/lower', '/workspace/upper', '/workspace/work'],
      network: 'none',
      // Mounting the empty volume at /workspace makes Docker copy the image's /workspace
      // ownership (student) into it, so the student can later write to the overlay root.
      mounts: [{ volume: backing, target: '/workspace' }],
      limits: { cpus: 0.5, memoryMb: 64, pids: 32 },
      labels: attemptLabels(sessionId, attemptKey, { [ROLE_LABEL_KEY]: 'workspace-init' }),
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
    });
    try {
      await engine.startContainer(id);
      const exitCode = await engine.waitContainer(id);
      if (exitCode !== 0) {
        const logs = await engine.containerLogs(id, { tail: 10 }).catch(() => undefined);
        throw new PortError(
          'unknown',
          `Preparing the workspace failed (exit ${String(exitCode)}): ${logs?.stderr.trim() ?? ''}`,
        );
      }
    } finally {
      await engine.removeContainer(id, { force: true }).catch(() => undefined);
    }
  }

  /**
   * Workspace = overlay view (nosuid,nodev, IDE-018) over a plain backing volume, both named and
   * labelled after the ATTEMPT (DSK-017). They are found by the attempt label, so a volume that an
   * earlier session of the same attempt created is the one that is reused; the provider never looks
   * inside it or removes it; missing or unowned backing volumes fail closed without deleting the view.
   */
  async function ensureWorkspace(
    sessionId: string,
    attemptKey: string,
    image: string,
  ): Promise<string> {
    const names = ideResourceNames(sessionId, attemptKey);
    const existing = new Set(
      (await engine.listVolumes({ labels: { [ATTEMPT_LABEL_KEY]: attemptKey } })).map(
        (v) => v.name,
      ),
    );
    const allVolumes = await engine.listVolumes({});
    for (const name of [names.workspace, names.backing]) {
      const found = allVolumes.find((volume) => volume.name === name);
      if (
        found !== undefined &&
        (found.labels[ATTEMPT_LABEL_KEY] !== attemptKey ||
          found.labels[ROLE_LABEL_KEY] !== 'workspace')
      ) {
        throw unexpectedVolume(name, 'its ownership labels do not match this attempt');
      }
    }
    // Preserve existing attempt work: only legacy backing volumes with matching attempt labels
    // are candidates. The driver and overlay options are still verified before reuse.
    const legacyBacking = `${names.workspace}-data`;
    const legacy = allVolumes.find((volume) => volume.name === legacyBacking);
    const ownLegacy =
      legacy?.labels[ATTEMPT_LABEL_KEY] === attemptKey &&
      legacy.labels[ROLE_LABEL_KEY] === 'workspace';
    const backing = ownLegacy ? legacyBacking : names.backing;
    if (existing.has(names.workspace) && !existing.has(backing)) {
      throw unexpectedVolume(
        names.workspace,
        'its backing volume is missing or not owned by this attempt',
      );
    }
    if (!existing.has(backing)) {
      await engine.createVolume({
        name: backing,
        // Also a workspace-role volume: cleanup must keep it, or the overlay would lose its data.
        labels: workspaceVolumeLabels(sessionId, attemptKey),
      });
    } else {
      // Labels alone are forgeable: what an existing volume is backed by is read back, not assumed.
      const ownership = await engine.inspectVolume(backing);
      if (
        ownership.labels[ATTEMPT_LABEL_KEY] !== attemptKey ||
        ownership.labels[ROLE_LABEL_KEY] !== 'workspace'
      ) {
        throw unexpectedVolume(backing, 'its ownership labels do not match this attempt');
      }
      await assertBackingVolume(backing);
    }
    if (!existing.has(names.workspace)) {
      // The overlay is created only after the directories exist, so an overlay that is missing means
      // the preparation may have been cut short (a crash between the volume and its directories).
      // `mkdir -p` only adds what is missing and never touches content: always safe to run again.
      await initBacking(sessionId, attemptKey, image, backing);
      await engine.createVolume({
        name: names.workspace,
        labels: workspaceVolumeLabels(sessionId, attemptKey),
        overlayOver: backing,
      });
    } else {
      await assertOverlayVolume(names.workspace, backing);
    }
    return names.workspace;
  }

  const unexpectedVolume = (name: string, why: string): PortError =>
    new PortError(
      'denied',
      `Volume "${name}" is not the one the app created (a local volume, or a nosuid,nodev overlay over its backing volume): ${why}.`,
    );

  /** The backing volume is a plain local volume: no driver option can turn it into a host path. */
  async function assertBackingVolume(name: string): Promise<void> {
    const info = await engine.inspectVolume(name);
    if (info.driver !== 'local') throw unexpectedVolume(name, `driver ${info.driver}`);
    if (Object.keys(info.options).length > 0) throw unexpectedVolume(name, 'it has driver options');
  }

  /**
   * The workspace is the overlay the app creates: `nosuid,nodev` (IDE-018) over the `lower`, `upper`
   * and `work` directories of its own backing volume, and nothing else.
   */
  async function assertOverlayVolume(name: string, backing: string): Promise<void> {
    const info = await engine.inspectVolume(name);
    if (info.driver !== 'local') throw unexpectedVolume(name, `driver ${info.driver}`);
    const { type, device, o, ...rest } = info.options;
    if (type !== 'overlay' || device !== 'overlay' || o === undefined) {
      throw unexpectedVolume(name, 'it is not an overlay');
    }
    if (Object.keys(rest).length > 0) throw unexpectedVolume(name, 'it has extra driver options');
    const root = (await engine.inspectVolume(backing)).mountpoint;
    const expected = new Map([
      ['lowerdir', `${root}/lower`],
      ['upperdir', `${root}/upper`],
      ['workdir', `${root}/work`],
    ]);
    const flags = new Set<string>();
    for (const part of o.split(',')) {
      const [key = '', ...value] = part.split('=');
      if (value.length === 0) {
        flags.add(key);
      } else if (expected.get(key) === value.join('=')) {
        expected.delete(key);
      } else {
        throw unexpectedVolume(name, `unexpected mount option ${key}`);
      }
    }
    if (!flags.has('nosuid') || !flags.has('nodev') || flags.size !== 2) {
      throw unexpectedVolume(name, 'the mount flags are not exactly nosuid,nodev');
    }
    if (expected.size > 0) throw unexpectedVolume(name, 'it is not over its own backing volume');
  }

  function ideSpec(
    sessionId: string,
    state: SessionState,
    networking: IdeEgressNetworking,
    language: string | undefined,
    mavenCache: boolean,
    imageMounts: readonly ImageMount[],
    ideTutorial: boolean,
  ): ContainerSpec {
    const names = ideResourceNames(sessionId, state.attemptKey);
    const tutorial = state.attemptKey.startsWith(TUTORIAL_ATTEMPT_PREFIX);
    return {
      name: names.container,
      image: state.image,
      user: STUDENT,
      network: networking.network,
      // The proxy network is joined before the container starts; no other network, ever.
      extraNetworks: [networking.proxyNetwork],
      // Plain values only: the proxy address is not a secret. Git, curl and friends honour these.
      // The app-owned Git relay is exempt: it lives on the dedicated Git network, not behind the proxy.
      ...(networking.proxy === undefined && language === undefined && !tutorial && !ideTutorial
        ? {}
        : {
            env: {
              ...(networking.proxy === undefined
                ? {}
                : proxyEnvironment(networking.proxy, [GIT_RELAY_ALIAS])),
              ...(language === undefined ? {} : { [IDE_LANGUAGE_ENV]: language }),
              // Only the tutorial's attempt key reaches the IDE, so the assistant knows it is not a real attempt.
              ...(tutorial ? { [IDE_ATTEMPT_KEY_ENV]: state.attemptKey } : {}),
              ...(ideTutorial ? { [IDE_TUTORIAL_ENV]: '1' } : {}),
            },
          }),
      mounts: [
        { volume: names.workspace, target: '/workspace' },
        // The Maven libraries the toolchains downloaded, for Java code completion. Read-only: only a
        // Maven run writes it. Without noCopy on purpose: on the first mount Docker copies the
        // ownership of the image's empty MAVEN_REPOSITORY_DIR (the student's) into the new volume.
        ...(mavenCache
          ? [
              {
                volume: mavenCacheVolumeName(sessionId),
                target: MAVEN_REPOSITORY_DIR,
                readOnly: true,
              },
            ]
          : []),
      ],
      ...(imageMounts.length === 0 ? {} : { imageMounts }),
      tmpfs: IDE_TMPFS,
      limits: {
        cpus: 2,
        memoryMb: IDE_MEMORY_LIMIT_MB,
        memoryReservationMb: IDE_MEMORY_RESERVATION_MB,
        pids: 512,
      },
      labels: attemptLabels(sessionId, state.attemptKey, { [ROLE_LABEL_KEY]: IDE_ROLE }),
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
      ideSecret: state.secret,
    };
  }

  /** Removes the IDE container and the gateway of a half-started or replaced launch. */
  async function removeContainers(containerId: string, gatewayId: string | undefined) {
    await engine.removeContainer(containerId, { force: true }).catch(() => undefined);
    if (gatewayId !== undefined) {
      await engine.removeContainer(gatewayId, { force: true }).catch(() => undefined);
    }
  }

  /**
   * Creates and starts the IDE container, then the gateway that publishes it. The gateway picks
   * another free loopback port when the preferred one is taken or lost to a race.
   */
  async function launch(sessionId: string, state: SessionState): Promise<IdeHandle> {
    const networking = state.networking;
    if (networking === undefined) {
      throw new PortError('unknown', 'The IDE network is not prepared.');
    }
    const names = ideResourceNames(sessionId);
    const git = deps.gitControl?.();
    const signal = git === undefined ? undefined : createCancellationToken();
    state.gitSignal = signal;
    let relay: GitProofHttpProxy | undefined;
    const relayEarly: Uint8Array[] = [];
    let relaySecret: string;
    let containerId: string | undefined;
    let gatewayId: string | undefined;
    try {
      if (git !== undefined && signal !== undefined) {
        const signerReady = await git.proof.signerReady(sessionId).catch(() => false);
        if (!signerReady)
          throw new PortError('denied', 'Device signer custody is not ready for IDE Git.');
        relaySecret = newGitRelaySecret();
        if (networking.gitNetwork === undefined || engine.connectGitNetwork === undefined)
          throw new PortError('denied', 'The dedicated Git network is unavailable.');
        if (engine.attachGitControl === undefined)
          throw new PortError('denied', 'The container engine has no binary Git control channel.');
        const relayId = await engine.createContainer({
          name: `tpi-git-relay-${sessionId}`,
          image: state.image,
          user: STUDENT,
          // Must never expire: the relay runs through `docker exec`, so it dies with this container.
          // A finite sleep made the IDE restart on its own when it elapsed; the session removes it.
          entrypoint: '/bin/sleep',
          command: ['infinity'],
          network: networking.gitNetwork,
          networkAlias: GIT_RELAY_ALIAS,
          env: { TPI_GIT_RELAY_BIND: '0.0.0.0' },
          labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: 'git-relay' }),
          tmpfs: [{ target: '/tmp', sizeMb: 16, mode: '1777' }],
          limits: { cpus: 0.25, memoryMb: 64, pids: 32 },
          readOnlyRootFs: true,
          dropAllCapabilities: true,
          noNewPrivileges: true,
        });
        state.gitRelayContainerId = relayId;
        await engine.startContainer(relayId);
        const relayAttach = await engine.attachGitControl({
          containerId: relayId,
          sessionId,
          user: STUDENT,
          command: ['/opt/code-server/lib/node', '/opt/tpi/runner/git-control.mjs'],
          onStdout: (chunk) => {
            if (state.gitRelayChannel === undefined) relayEarly.push(Buffer.from(chunk));
            else state.gitRelayChannel.onBytes(chunk);
          },
          onStderr: () => undefined,
        });
        relay = await startGitProofHttpProxy({
          origin: git.origin,
          sessionId,
          bridgeSecret: relaySecret,
          credentials: git.credentials,
          listenPort: 0,
          proof: git.proof,
          signal,
        });
        state.gitRelay = relay;
        state.gitRelayChannel = new GitControlChannel(relayAttach, relay.port, relaySecret);
        for (const frame of relayEarly) state.gitRelayChannel.onBytes(frame);
        await state.gitRelayChannel.ready;
      }
      if (state.cancelled || signal?.aborted === true)
        throw new PortError('unavailable', 'The IDE start was cancelled.');
      // Read once: the handle tells the controller which language this container starts in.
      const language = deps.language?.();
      // A failed read means no tutorial: the wizard is an extra, never a reason to fail the start.
      const ideTutorial = await readIdeTutorial(deps);
      // Not having it only costs Java code completion and the Maven cache: the IDE starts anyway.
      const mavenCache = await mavenCacheVolumeReady(engine, sessionId, { create: true });
      const imageMounts = dotnetImageMounts(state.stack);
      try {
        containerId = await engine.createContainer(
          ideSpec(sessionId, state, networking, language, mavenCache, imageMounts, ideTutorial),
        );
      } catch (error) {
        // Image mounts need Docker 28 or later, in the engine AND in the `docker` command line the app
        // runs (an older CLI first on the PATH does not know `type=image`). Without them the student only
        // loses C# code completion (the entrypoint leaves the C# extension out), so a refusal gets the
        // IDE as before. Any other cause fails again below, with its own error.
        if (imageMounts.length === 0 || !(error instanceof PortError)) throw error;
        const oldCli =
          /type=image|invalid mount type|unknown mount type|invalid field 'type'/i.test(
            error.message,
          );
        deps.onWarning?.(
          `The IDE could not mount the .NET SDK of the C# toolchain (${error.code}${oldCli ? ': the docker command line is older than 28' : ''}); C# code completion is off.`,
        );
        containerId = await engine.createContainer(
          ideSpec(sessionId, state, networking, language, mavenCache, [], ideTutorial),
        );
      }
      await engine.startContainer(containerId);
      if (git !== undefined && networking.gitNetwork !== undefined) {
        if (engine.connectGitNetwork === undefined)
          throw new PortError(
            'denied',
            'The container engine cannot attach the IDE to its Git network.',
          );
        await engine.connectGitNetwork(containerId, networking.gitNetwork, sessionId);
      }
      if (relay !== undefined && signal !== undefined && git !== undefined) {
        // Git requests reach the dedicated sidecar through the Docker network; no IDE exec tunnel.
      }
      const gateway = await deps.gateway.start({
        sessionId,
        upstream: { host: names.container, port: IDE_CONTAINER_PORT },
        // The gateway reaches the editor on the IDE's dedicated network, not on the one it shares
        // with the toolchains: a toolchain cannot reach the gateway either.
        internalNetwork: networking.proxyNetwork,
        // A resumed editor keeps its port when it can.
        preferredPort: state.handle?.port ?? preferredPort,
      });
      gatewayId = gateway.containerId;
      state.gatewayId = gatewayId;
      return {
        sessionId,
        containerId,
        port: gateway.port,
        url: `http://127.0.0.1:${String(gateway.port)}/`,
        secret: state.secret,
        ...(language === undefined ? {} : { language }),
      };
    } catch (error) {
      await closeGitControl(state);
      if (containerId !== undefined) await removeContainers(containerId, gatewayId);
      state.gatewayId = undefined;
      throw error;
    }
  }

  async function waitReady(state: SessionState, handle: IdeHandle): Promise<void> {
    const deadline = deps.now() + readyTimeoutMs;
    for (;;) {
      if (state.cancelled) {
        throw new PortError('unavailable', 'The IDE start was cancelled.');
      }
      if (await deps.probe(`${handle.url}healthz`)) return;

      for (const [what, id] of [
        ['editor', handle.containerId],
        ['editor gateway', state.gatewayId],
      ] as const) {
        if (id === undefined) continue;
        const info = await engine.inspectContainer(id);
        if (info.state === 'exited' || info.state === 'dead') {
          const logs = await engine.containerLogs(id, { tail: 10 }).catch(() => ({
            stdout: '',
            stderr: '',
          }));
          throw new IdeStartupError(
            'ide-exited',
            `The ${what} stopped while starting: ${(logs.stderr || logs.stdout).trim() || 'no output'}`,
          );
        }
      }
      if (deps.now() >= deadline) {
        throw new PortError('timeout', 'The editor did not answer in time.');
      }
      await deps.sleep(pollIntervalMs);
    }
  }

  async function discard(sessionId: string, state: SessionState): Promise<void> {
    state.cancelled = true;
    // A newer start of the same session replaced this one: what exists now is the newer one's.
    if (sessions.get(sessionId) !== state) return;
    sessions.delete(sessionId);
    try {
      await closeGitControl(state);
      await deps.egress.shutdown(sessionId);
      await deps.cleaner.cleanup(sessionId);
    } catch {
      // The original failure is the useful one; leftovers are found by the crash-recovery scan.
    }
  }

  /** One error for several: the first one's code, every distinct message. */
  function combine(errors: readonly unknown[]): Error {
    const first = errors[0];
    const messages = [...new Set(errors.map((error) => messageOf(error)))];
    return first instanceof PortError
      ? new PortError(first.code, messages.join('; '), { cause: errors })
      : new Error(messages.join('; '), { cause: errors });
  }

  /** Removes a container that may already be gone; never throws. */
  async function removeQuietly(id: string): Promise<void> {
    try {
      await engine.removeContainer(id, { force: true });
    } catch {
      // already gone, or the engine refuses: the caller carries on either way
    }
  }

  async function isRunning(id: string): Promise<boolean> {
    try {
      return (await engine.inspectContainer(id)).state === 'running';
    } catch (error) {
      if (error instanceof PortError && error.code === 'not-found') return false;
      throw error;
    }
  }

  /** Waits (bounded) until the editor answers again through the gateway; true when it did. */
  async function answersSoon(handle: IdeHandle): Promise<boolean> {
    const deadline = deps.now() + GATEWAY_RECOVERY_WAIT_MS;
    while (deps.now() < deadline) {
      if (await deps.probe(`${handle.url}healthz`)) return true;
      await deps.sleep(pollIntervalMs);
    }
    return false;
  }

  /**
   * Brings a dead editor gateway back: first the same container (it keeps its published port), and
   * when that is not possible a new one on the same port. A gateway that comes back on ANOTHER port
   * is no use, because the open editor window points at the old one: that counts as a failure.
   */
  async function recoverGateway(
    sessionId: string,
    state: SessionState,
    handle: IdeHandle,
  ): Promise<boolean> {
    const networking = state.networking;
    const deadId = state.gatewayId;
    if (networking === undefined || deadId === undefined) return false;
    try {
      let recovered = false;
      try {
        await engine.startContainer(deadId);
        recovered = await isRunning(deadId);
      } catch {
        // The container is gone or will not start: a new one takes its place below.
      }
      if (!recovered) {
        await removeQuietly(deadId);
        const names = ideResourceNames(sessionId);
        const gateway = await deps.gateway.start({
          sessionId,
          upstream: { host: names.container, port: IDE_CONTAINER_PORT },
          internalNetwork: networking.proxyNetwork,
          preferredPort: handle.port,
        });
        state.gatewayId = gateway.containerId;
        if (gateway.port !== handle.port) {
          await removeQuietly(gateway.containerId);
          // Keep naming the dead one: the next check sees it is not running and reports the gateway.
          state.gatewayId = deadId;
          return false;
        }
        recovered = await isRunning(gateway.containerId);
      }
      return recovered && (await answersSoon(handle));
    } catch {
      return false;
    }
  }

  /**
   * Removes the containers (and the rest of the resources) of every OTHER session that works on the
   * same attempt, so the workspace volume is mounted by one session at a time (design 3, P4). The
   * workspace volumes themselves are never touched: the cleaner keeps them. A container that cannot
   * be removed means the workspace is busy: that is reported, not worked around.
   */
  async function releaseAttempt(sessionId: string, attemptKey: string): Promise<void> {
    const holders = (await engine.listContainers({ labels: { [ATTEMPT_LABEL_KEY]: attemptKey } }))
      .filter((c) => c.labels[ATTEMPT_LABEL_KEY] === attemptKey)
      .map((c) => c.labels[SESSION_LABEL_KEY])
      .filter((other): other is string => other !== undefined && other !== sessionId);
    for (const other of new Set(holders)) {
      await deps.cleaner.cleanup(other);
    }
    const remaining = (
      await engine.listContainers({ labels: { [ATTEMPT_LABEL_KEY]: attemptKey } })
    ).filter((c) => c.labels[SESSION_LABEL_KEY] !== sessionId);
    if (remaining.length > 0) {
      throw new PortError(
        'conflict',
        `The workspace of attempt ${keyTag(attemptKey)} is still in use by another session.`,
      );
    }
  }

  /** The first half of a start (see `IdeProviderPort.prepare`). */
  async function prepare(request: IdeStartRequest): Promise<PreparedWorkspace> {
    const { sessionId } = request;
    assertSessionId(sessionId);
    const attemptKey = request.attemptKey ?? sessionAttemptKey(sessionId);
    assertAttemptKey(attemptKey);
    if (!isSafeResourceRef(ideResourceNames(sessionId, attemptKey).backing)) {
      throw new PortError('denied', `The attempt key ${keyTag(attemptKey)} is not valid.`);
    }
    const progress = request.onProgress ?? (() => undefined);

    const previous = sessions.get(sessionId);
    if (previous !== undefined) {
      previous.cancelled = true;
      await closeGitControl(previous);
    }

    progress('image');
    const image = await deps.image.resolve();
    await assertImagePresent('IDE', image);
    for (const extra of deps.preflightImages ?? []) {
      await assertImagePresent(extra.label, await extra.source.resolve());
    }

    const state: SessionState = {
      attemptKey,
      image,
      stack: request.stack,
      secret: deps.generateSecret(),
      networking: undefined,
      handle: undefined,
      gatewayId: undefined,
      gatewayRecoveryFailures: 0,
      cancelled: false,
      gitRelay: undefined,
      gitRelayChannel: undefined,
      gitSignal: undefined,
      gitRelayContainerId: undefined,
    };
    sessions.set(sessionId, state);
    try {
      // A new start never inherits containers or networks of an earlier run (workspace kept).
      await deps.cleaner.cleanup(sessionId);
      progress('workspace');
      await releaseAttempt(sessionId, attemptKey);
      // Fail closed: without the internal network and its proxy the IDE does not start at all.
      state.networking = await deps.egress.prepare(sessionId, deps.egressPolicy);
      const volume = await ensureWorkspace(sessionId, attemptKey, image);
      const proxy = state.networking.proxy;
      return {
        sessionId,
        attemptKey,
        volume,
        ideImage: image,
        ...(proxy === undefined
          ? {}
          : {
              ideEgress: {
                network: state.networking.proxyNetwork,
                proxyUrl: `http://${proxy.host}:${String(proxy.port)}`,
              },
            }),
      };
    } catch (error) {
      await discard(sessionId, state);
      throw error;
    }
  }

  /** The second half of a start (see `IdeProviderPort.launch`). */
  async function launchPrepared(
    sessionId: string,
    onProgress?: (step: IdeStartStep) => void,
  ): Promise<IdeHandle> {
    assertSessionId(sessionId);
    const state = known(sessionId);
    const progress = onProgress ?? (() => undefined);
    try {
      if (state.cancelled) throw new PortError('unavailable', 'The IDE start was cancelled.');
      progress('container');
      const handle = await launch(sessionId, state);
      state.handle = handle;
      progress('waiting');
      await waitReady(state, handle);
      return handle;
    } catch (error) {
      await discard(sessionId, state);
      throw error;
    }
  }

  async function healthReport(sessionId: string): Promise<IdeHealthReport> {
    const state = sessions.get(sessionId);
    const handle = state?.handle;
    if (state === undefined || handle === undefined) return { health: 'stopped' };
    if (!(await isRunning(handle.containerId))) return { health: 'stopped' };
    if (deps.gitControl !== undefined && state.gitRelayChannel?.isRunning !== true) {
      return { health: 'unhealthy', failing: 'git-relay' };
    }

    // The IDE proxy is the IDE's only way to the backend. `prepare` is cheap when it is running and
    // rebuilds it (same name, same network) when it died, so the IDE reaches it again unchanged.
    try {
      state.networking = await deps.egress.prepare(sessionId, deps.egressPolicy);
    } catch {
      return { health: 'unhealthy', failing: 'ide-proxy' };
    }

    // The editor is only reachable through its gateway: if that one is gone, it is unusable.
    if (state.gatewayId !== undefined && !(await isRunning(state.gatewayId))) {
      if (
        state.gatewayRecoveryFailures >= MAX_GATEWAY_RECOVERY_FAILURES ||
        !(await recoverGateway(sessionId, state, handle))
      ) {
        state.gatewayRecoveryFailures += 1;
        return { health: 'unhealthy', failing: 'editor-gateway' };
      }
      state.gatewayRecoveryFailures = 0;
      deps.onWarning?.('The editor gateway stopped and was started again.');
    }
    return (await deps.probe(`${handle.url}healthz`))
      ? { health: 'healthy' }
      : { health: 'unhealthy', failing: 'editor' };
  }

  return {
    async setLanguage(sessionId: string, language: string): Promise<void> {
      const containerId = sessions.get(sessionId)?.handle?.containerId;
      if (containerId === undefined || !(await isRunning(containerId))) {
        throw new PortError(
          'unavailable',
          'The IDE is not running, so its language was not changed.',
        );
      }
      let failure = '';
      const process = await engine.attachProcess({
        containerId,
        sessionId,
        user: STUDENT,
        command: [
          TIMEOUT_BINARY,
          '-k',
          String(LANGUAGE_KILL_AFTER_SECONDS),
          String(LANGUAGE_DEADLINE_SECONDS),
          IDE_NODE,
          IDE_LANGUAGE_HELPER,
          '--set-language',
          IDE_USER_DATA_DIR,
          language,
        ],
        onStdout: () => undefined,
        onStderr: (text) => {
          failure = `${failure}${text}`.slice(-500);
        },
      });
      process.endInput();
      let timer: ReturnType<typeof setTimeout> | undefined;
      try {
        const { exitCode } = await Promise.race([
          process.done,
          new Promise<never>((_resolve, reject) => {
            timer = setTimeout(() => {
              process.stop();
              reject(new PortError('timeout', 'Changing the IDE language timed out.'));
            }, LANGUAGE_TIMEOUT_MS);
          }),
        ]);
        if (exitCode !== 0) {
          throw new PortError(
            'unavailable',
            `Changing the IDE language failed: ${failure.trim() || `exit code ${String(exitCode)}`}`,
          );
        }
      } finally {
        clearTimeout(timer);
      }
    },

    setSubmitPushTrigger(sessionId, requestId, trigger = 'SUBMIT', deadlineUploadId) {
      const state = sessions.get(sessionId);
      if (state?.gitRelayChannel?.isRunning !== true) {
        throw new PortError('unavailable', 'The Git proxy is not running for this session.');
      }
      if ((trigger === 'DEADLINE') !== (deadlineUploadId !== undefined)) {
        throw new PortError('denied', 'A deadline push needs exactly one upload claim.');
      }
      state.gitRelayChannel.setNextPushTrigger(trigger, requestId, deadlineUploadId);
    },

    prepare,

    launch: launchPrepared,

    async start(request: IdeStartRequest): Promise<IdeHandle> {
      await prepare(request);
      return launchPrepared(request.sessionId, request.onProgress);
    },

    async health(sessionId): Promise<IdeHealth> {
      return (await healthReport(sessionId)).health;
    },

    healthReport,

    async stop(sessionId): Promise<void> {
      const state = known(sessionId);
      const handle = state.handle;
      if (handle === undefined) return;
      await closeGitControl(state);
      // Both are stopped even if one refuses: a gateway left running with a dead editor would keep
      // a port published for nothing. Every failure is reported, not only the first.
      const failures: unknown[] = [];
      for (const id of [handle.containerId, state.gatewayId]) {
        if (id === undefined) continue;
        try {
          await engine.stopContainer(id);
        } catch (error) {
          failures.push(error);
        }
      }
      if (failures.length > 0) throw combine(failures);
    },

    async resume(sessionId): Promise<IdeHandle> {
      const state = known(sessionId);
      // A fresh container over the same workspace: the old one may sit on a port that is gone,
      // and system paths come back pristine (IDE-017).
      const previous = state.handle;
      if (previous !== undefined) {
        await closeGitControl(state);
        await removeContainers(previous.containerId, state.gatewayId);
        state.gatewayId = undefined;
      }
      try {
        // The proxy may have died or been cleaned up meanwhile: this rebuilds it if so.
        state.networking = await deps.egress.prepare(sessionId, deps.egressPolicy);
        const handle = await launch(sessionId, state);
        state.handle = handle;
        await waitReady(state, handle);
        return handle;
      } catch (error) {
        if (state.handle !== undefined && state.handle !== previous) {
          await removeContainers(state.handle.containerId, state.gatewayId);
        }
        state.handle = undefined;
        state.gatewayId = undefined;
        throw error;
      }
    },

    async shutdown(sessionId): Promise<CleanupReport> {
      assertSessionId(sessionId);
      const state = sessions.get(sessionId);
      if (state !== undefined) state.cancelled = true;
      sessions.delete(sessionId);
      if (state !== undefined) await closeGitControl(state);
      // Quitting must not wait up to minutes for a development image build that is still running.
      deps.image.cancel?.();
      for (const extra of deps.preflightImages ?? []) extra.source.cancel?.();
      await deps.egress.shutdown(sessionId);
      return deps.cleaner.cleanup(sessionId);
    },
  };
}
