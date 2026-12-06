import type { EgressBlockedEvent, EgressOrigin } from '@tpi/contracts';
import {
  EGRESS_PROXY_PORT,
  PortError,
  ROLE_LABEL_KEY,
  STUDENT_USER,
  assertNetworkIsolation,
  createEgressBlockAggregator,
  createProxyLogParser,
  isSafeResourceRef,
  isValidSessionId,
  m,
  proxyPolicyFile,
  sessionLabels,
  type ContainerEnginePort,
  type EgressBlockAggregator,
  type EgressPolicy,
  type LogChunk,
  type LogStream,
  type ProxyEndpoint,
  type ProxyLimits,
} from '@tpi/core';
import type { IdeImageSource } from './docker-ide-provider';

export interface ProxyChannelDeps {
  readonly engine: ContainerEnginePort;
  /** Where the egress proxy image comes from (`images/egress-proxy`). */
  readonly image: IdeImageSource;
  /** Runs `callback` once after `delayMs`; returns the function that cancels it. */
  readonly schedule: (callback: () => void, delayMs: number) => () => void;
  /** Receives `EGRESS_BLOCKED` (CON-110). */
  readonly onEvent: (event: EgressBlockedEvent) => void;
  /** Anomalies: a log stream that ended, dropped destinations, oversized lines. */
  readonly onWarning?: (message: string) => void;
  /**
   * The channel can no longer report what its proxy blocks (the log follower gave up). Called once,
   * with a sentence for the student: the app keeps it visible next to the status, it never clears.
   */
  readonly onDegraded?: (message: string) => void;
  /** Milliseconds clock. Default `Date.now`. */
  readonly now?: () => number;
  /** CON-110 aggregation window. Default 5 s. */
  readonly windowMs?: number;
  /** How long to wait for the proxy to listen. Default 20 s. */
  readonly readyTimeoutMs?: number;
}

export const EGRESS_PROXY_ROLE = 'egress-proxy';
export const EGRESS_CONFIG_ROLE = 'egress-config';
/**
 * Memory of the egress proxy container (toolchain `tpi-egress-*` and IDE `tpi-egide-*`). Measured:
 * 71 MB of cgroup memory, of which 16 anon (the rest is reclaimable page cache of the Node
 * binary); 96 MB leaves room for anon peaks under load.
 */
export const EGRESS_PROXY_MEMORY_MB = 96;
const EGRESS_INIT_ROLE = 'egress-init';
const EGRESS_NETWORK_ROLE = 'egress-network';
/** Bounded re-follows of a `docker logs -f` stream that ends while the proxy still runs. */
const MAX_LOG_REFOLDS = 3;
/** First wait before a re-follow; it doubles each time up to the cap. */
const REFOLLOW_BACKOFF_MS = 500;
const MAX_REFOLLOW_BACKOFF_MS = 8_000;
/** A stream that stayed up this long was healthy: the failures before it no longer count. */
const HEALTHY_STREAM_MS = 60_000;

/** `"t":"<ISO timestamp>"` as the proxy writes it at the start of every log line. */
const LINE_TIMESTAMP = /"t":"([^"]+)"/;

/**
 * Hands whole stdout lines to `forward`, dropping the ones a re-follow replays. `docker logs
 * --since` is inclusive and its clock is not the proxy's, so lines already delivered come again:
 * they are recognised by the proxy's own timestamp (and, for lines written in the same millisecond
 * as the last one seen, by how many of them had been seen), never by content, so two different
 * denials in one millisecond both survive.
 */
export function createLineDeduper(forward: (line: string) => void) {
  let partial = '';
  let lastT: string | undefined;
  let countAtLast = 0;
  let replay: { t: string; skip: number } | undefined;

  function handle(line: string): void {
    if (line === '') return;
    const t = LINE_TIMESTAMP.exec(line)?.[1];
    if (t !== undefined && replay !== undefined) {
      if (t < replay.t) return;
      if (t === replay.t && replay.skip > 0) {
        replay.skip -= 1;
        return;
      }
      if (t > replay.t) replay = undefined;
    }
    if (t !== undefined) {
      if (t === lastT) countAtLast += 1;
      else if (lastT === undefined || t > lastT) {
        lastT = t;
        countAtLast = 1;
      }
    }
    forward(`${line}\n`);
  }

  return {
    push(text: string): void {
      partial += text;
      const parts = partial.split('\n');
      partial = parts.pop() ?? '';
      for (const line of parts) handle(line);
    },
    /** A new stream starts: what it replays up to the last timestamp seen is dropped. */
    beginReplay(): void {
      partial = '';
      replay = lastT === undefined ? undefined : { t: lastT, skip: countAtLast };
    },
    /** Timestamp of the newest line forwarded, to pass to `--since`. */
    lastSeen: (): string | undefined => lastT,
  };
}

/** Same uid as the `node` user of the proxy image, so the config volume is readable by the proxy. */
const PROXY_USER = STUDENT_USER;
export const EGRESS_CONFIG_DIR = '/etc/egress';

export interface ChannelNetwork {
  readonly name: string;
  readonly internal: boolean;
}

/**
 * What differs between the proxies of a session. There is one proxy per channel and they never
 * share a client network that they do not have to (the IDE must not be able to use the proxy of the
 * toolchains, and the other way around): the topology is decided here, by the caller.
 */
export interface ProxyChannelConfig<Networking> {
  readonly origin: EgressOrigin;
  /** Resource names of the proxy itself. */
  names(sessionId: string): {
    readonly proxy: string;
    readonly config: string;
    readonly init: string;
  };
  /** Networks every client of the channel needs, whatever the policy (created on first use). */
  baseNetworks(sessionId: string): readonly ChannelNetwork[];
  /** Networks of the proxy itself: the first one is its primary, it joins the rest afterwards. */
  proxyNetworks(sessionId: string): readonly ChannelNetwork[];
  /** Connection limits written into the policy file; absent = the proxy defaults. */
  readonly limits?: ProxyLimits;
  /** Extra files of the config volume, next to `policy.json`. */
  clientFiles(sessionId: string, endpoint: ProxyEndpoint): Readonly<Record<string, string>>;
  /** The run that made a denied connection, from the name of the container behind it. */
  runIdOf?(sessionId: string, peer: string): string | undefined;
  /** How a client connects. `endpoint` is absent under `NONE`. */
  networking(sessionId: string, endpoint: ProxyEndpoint | undefined): Networking;
}

export interface ProxyChannel<Networking> {
  prepare(sessionId: string, policy: EgressPolicy): Promise<Networking>;
  shutdown(sessionId: string): Promise<void>;
}

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

interface SessionProxy<Networking> {
  readonly policyKey: string;
  readonly networking: Networking;
  /** Absent under `NONE`: there is no proxy to watch. */
  readonly proxyId: string | undefined;
  readonly aggregator: EgressBlockAggregator;
  readonly stream: LogStream | undefined;
}

/**
 * One allowlist proxy of a session, brought up and watched through `ContainerEnginePort` (RUN-015,
 * IDE-009): a hardened container (non-root, `cap-drop=ALL`, `no-new-privileges`, read-only rootfs,
 * limits, no published port) that sits on the channel's internal network and on a separate outbound
 * network that is its way out. The policy reaches it as a read-only file in a session volume written
 * by a one-shot container. Its denial log is parsed, aggregated (CON-110) and handed to `onEvent`.
 * Every resource carries `tpi.session`, so the session cleaner removes them all.
 *
 * Fails closed: if the proxy cannot be brought up, `prepare` rejects and nothing starts behind it.
 */
export function createProxyChannel<Networking>(
  deps: ProxyChannelDeps,
  config: ProxyChannelConfig<Networking>,
): ProxyChannel<Networking> {
  const engine = deps.engine;
  const now = deps.now ?? Date.now;
  const readyTimeoutMs = deps.readyTimeoutMs ?? 20_000;
  const degradedMessage =
    config.origin === 'IDE' ? m('egressProxy.ideDegraded') : m('egressProxy.toolchainDegraded');
  const sessions = new Map<string, SessionProxy<Networking>>();
  const inflight = new Map<string, Promise<Networking>>();

  function assertSessionId(sessionId: string): void {
    const names = config.names(sessionId);
    const refs = [
      ...Object.values(names),
      ...config.baseNetworks(sessionId).map((n) => n.name),
      ...config.proxyNetworks(sessionId).map((n) => n.name),
    ];
    if (!isValidSessionId(sessionId) || !refs.every((name) => isSafeResourceRef(name))) {
      throw new PortError('denied', `"${sessionId}" is not a valid session id.`);
    }
  }

  /**
   * Makes sure the network exists AND is as isolated as asked, failing closed otherwise. A network
   * this call creates is verified by the engine (it reads it back); one that already existed (a
   * reused session, a lost creation race) is read back here, so a leftover or foreign network of
   * that name can never stand in for an isolated one.
   */
  async function ensureNetwork(sessionId: string, network: ChannelNetwork): Promise<void> {
    // An internal network must not give its containers an address in the Docker host either.
    const wanted = {
      name: network.name,
      internal: network.internal,
      ...(network.internal ? { hostIsolated: true as const } : {}),
    };
    const existing = await engine.listNetworks({ labels: sessionLabels(sessionId) });
    if (!existing.some((found) => found.name === network.name)) {
      try {
        await engine.createNetwork({
          ...wanted,
          labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: EGRESS_NETWORK_ROLE }),
        });
        return;
      } catch (error) {
        // Lost a race with another creation of the same network: it exists now, check it below.
        if (!(error instanceof PortError && error.code === 'conflict')) throw error;
      }
    }
    assertNetworkIsolation(wanted, await engine.inspectNetwork(network.name));
  }

  async function ensureAll(sessionId: string, networks: readonly ChannelNetwork[]): Promise<void> {
    for (const network of networks) await ensureNetwork(sessionId, network);
  }

  /** Writes the policy and the client files into the config volume with a one-shot container. */
  async function writeConfig(
    sessionId: string,
    image: string,
    files: Readonly<Record<string, string>>,
  ): Promise<void> {
    const names = config.names(sessionId);
    const id = await engine.createContainer({
      name: names.init,
      image,
      user: PROXY_USER,
      entrypoint: '/usr/local/bin/node',
      command: [
        '/opt/egress/write-config.mjs',
        ...Object.entries(files).flatMap(([name, content]) => [name, content]),
      ],
      network: 'none',
      mounts: [{ volume: names.config, target: EGRESS_CONFIG_DIR }],
      limits: { cpus: 0.5, memoryMb: 64, pids: 32 },
      labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: EGRESS_INIT_ROLE }),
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
          `Writing the egress configuration failed (exit ${String(exitCode)}): ${logs?.stderr.trim() ?? ''}`,
        );
      }
    } finally {
      await engine.removeContainer(id, { force: true }).catch(() => undefined);
    }
  }

  /** Resolves once the proxy printed that it listens; fails when it exits or takes too long. */
  function waitListening(proxyId: string, listening: Promise<void>): Promise<void> {
    return new Promise<void>((resolve, reject) => {
      let settled = false;
      const finish = (action: () => void): void => {
        if (settled) return;
        settled = true;
        cancel();
        action();
      };
      const cancel = deps.schedule(() => {
        finish(() => {
          reject(new PortError('timeout', 'The egress proxy did not start listening in time.'));
        });
      }, readyTimeoutMs);
      void listening.then(() => {
        finish(resolve);
      });
      // A proxy that crashes while starting (bad policy, bad image) never prints LISTENING.
      const poll = (): void => {
        if (settled) return;
        void engine.inspectContainer(proxyId).then(
          async (info) => {
            if (settled) return;
            if (info.state === 'exited' || info.state === 'dead') {
              const logs = await engine
                .containerLogs(proxyId, { tail: 10 })
                .catch(() => ({ stdout: '', stderr: '' }));
              finish(() => {
                reject(
                  new PortError(
                    'unknown',
                    `The egress proxy stopped while starting: ${(logs.stderr || logs.stdout).trim() || 'no output'}`,
                  ),
                );
              });
              return;
            }
            deps.schedule(poll, 300);
          },
          (error: unknown) => {
            finish(() => {
              reject(error instanceof Error ? error : new Error(messageOf(error)));
            });
          },
        );
      };
      deps.schedule(poll, 300);
    });
  }

  async function startProxy(
    sessionId: string,
    policy: Extract<EgressPolicy, { mode: 'ALLOWLIST' }>,
    aggregator: EgressBlockAggregator,
  ): Promise<{ proxyId: string; stream: LogStream; networking: Networking }> {
    const names = config.names(sessionId);
    const image = await deps.image.resolve();
    if (!(await engine.hasImage(image))) {
      throw new PortError('not-found', `The egress proxy image ${image} is not available locally.`);
    }
    const endpoint: ProxyEndpoint = { host: names.proxy, port: EGRESS_PROXY_PORT };

    const proxyNetworks = config.proxyNetworks(sessionId);
    await ensureAll(sessionId, proxyNetworks);
    await engine.createVolume({
      name: names.config,
      // Role `egress-config`, not `workspace`: cleanup removes it with the session.
      labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: EGRESS_CONFIG_ROLE }),
    });
    await writeConfig(sessionId, image, {
      'policy.json': proxyPolicyFile(policy, config.limits),
      ...config.clientFiles(sessionId, endpoint),
    });

    const [primary, ...extra] = proxyNetworks;
    if (primary === undefined) throw new PortError('unknown', 'The proxy has no network.');
    const proxyId = await engine.createContainer({
      name: names.proxy,
      image,
      user: PROXY_USER,
      // Reachable by its name from the client network; the outbound one is its way out.
      network: primary.name,
      extraNetworks: extra.map((network) => network.name),
      mounts: [{ volume: names.config, target: EGRESS_CONFIG_DIR, readOnly: true }],
      tmpfs: [{ target: '/tmp', sizeMb: 8, mode: '1777' }],
      limits: { cpus: 0.5, memoryMb: EGRESS_PROXY_MEMORY_MB, pids: 64 },
      labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: EGRESS_PROXY_ROLE }),
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
    });

    let markListening!: () => void;
    const listening = new Promise<void>((resolve) => {
      markListening = resolve;
    });
    const parser = createProxyLogParser(({ peer, count, ...destination }) => {
      // The proxy names the container behind the connection; only one that this channel can
      // attribute counts. Anything else is still reported, just without a run.
      const runId = peer === undefined ? undefined : config.runIdOf?.(sessionId, peer);
      // `count` is what the proxy accumulated for this destination (CON-110): never dropped.
      aggregator.record({ ...destination, ...(runId === undefined ? {} : { runId }) }, count ?? 1);
    });
    let stream: LogStream | undefined;
    try {
      await engine.startContainer(proxyId);
      const following = followProxyLogs(proxyId, (chunk) => {
        if (chunk.stream !== 'stdout') return;
        if (chunk.text.includes('"ev":"LISTENING"')) markListening();
        parser.push(chunk.text);
      });
      stream = following;
      // Output errors must not become unhandled rejections.
      void following.done.catch(() => undefined);
      await waitListening(proxyId, listening);
      return { proxyId, stream: following, networking: config.networking(sessionId, endpoint) };
    } catch (error) {
      stream?.stop();
      await engine.removeContainer(proxyId, { force: true }).catch(() => undefined);
      throw error;
    }
  }

  /**
   * `docker logs -f` can end while the proxy keeps running (a daemon hiccup, a restarted stream):
   * re-follow from the last timestamp seen so the denials in the gap are not lost, and not counted
   * twice either. Re-follows back off (0.5 s, 1 s, 2 s...), and the count of consecutive failures
   * starts over once a stream has stayed up for a healthy stretch, so occasional drops over a long
   * session never add up to "giving up". When it finally gives up it says so, for good, through
   * `onWarning` and `onDegraded` (the app shows the latter next to the status).
   */
  function followProxyLogs(proxyId: string, onChunk: (chunk: LogChunk) => void): LogStream {
    let current: LogStream | undefined;
    let cancelRetry: (() => void) | undefined;
    let stopped = false;
    let attempts = 0;
    let startedAt = now();
    let settle!: () => void;
    const done = new Promise<void>((resolve) => {
      settle = resolve;
    });
    const lines = createLineDeduper((line) => {
      onChunk({ stream: 'stdout', text: line });
    });
    const forward = (chunk: LogChunk): void => {
      if (chunk.stream === 'stdout') lines.push(chunk.text);
      else onChunk(chunk);
    };
    const watch = (stream: LogStream): void => {
      current = stream;
      startedAt = now();
      void stream.done.then(
        () => {
          retry();
        },
        () => {
          retry();
        },
      );
    };
    const retry = (): void => {
      if (stopped) {
        settle();
        return;
      }
      if (now() - startedAt >= HEALTHY_STREAM_MS) attempts = 0;
      attempts += 1;
      if (attempts > MAX_LOG_REFOLDS) {
        deps.onWarning?.('The egress proxy log stream kept ending; giving up on its denials.');
        deps.onDegraded?.(degradedMessage);
        settle();
        return;
      }
      deps.onWarning?.('The egress proxy log stream ended; re-following with --since.');
      const delay = Math.min(REFOLLOW_BACKOFF_MS * 2 ** (attempts - 1), MAX_REFOLLOW_BACKOFF_MS);
      cancelRetry = deps.schedule(() => {
        cancelRetry = undefined;
        if (stopped) {
          settle();
          return;
        }
        lines.beginReplay();
        const since = lines.lastSeen() ?? new Date(now() - 2_000).toISOString();
        watch(engine.streamLogs(proxyId, forward, { since }));
      }, delay);
    };
    watch(engine.streamLogs(proxyId, forward));
    return {
      stop: () => {
        stopped = true;
        cancelRetry?.();
        current?.stop();
        settle();
      },
      done,
    };
  }

  function stopWatching(sessionId: string): void {
    const state = sessions.get(sessionId);
    if (state === undefined) return;
    state.stream?.stop();
    // Flush before forgetting the session: the pending denials still need their run attribution.
    state.aggregator.stop();
    sessions.delete(sessionId);
  }

  /** Removes the proxy, its init container and its config volume, whatever state they are in. */
  async function removeLeftovers(sessionId: string): Promise<void> {
    const names = config.names(sessionId);
    const containers = await engine
      .listContainers({ labels: sessionLabels(sessionId) })
      .catch(() => []);
    for (const container of containers) {
      if (container.name === names.proxy || container.name === names.init) {
        await engine.removeContainer(container.id, { force: true }).catch(() => undefined);
      }
    }
    const volumes = await engine.listVolumes({ labels: sessionLabels(sessionId) }).catch(() => []);
    if (volumes.some((volume) => volume.name === names.config)) {
      await engine.removeVolume(names.config).catch(() => undefined);
    }
  }

  async function setup(sessionId: string, policy: EgressPolicy): Promise<Networking> {
    const policyKey = JSON.stringify(policy);

    const known = sessions.get(sessionId);
    if (known !== undefined) {
      const alive =
        known.policyKey === policyKey &&
        (known.proxyId === undefined ||
          (await engine.inspectContainer(known.proxyId).then(
            (info) => info.state === 'running',
            () => false,
          )));
      if (alive) {
        // Cheap to check; the networks survive only as long as the session does.
        await ensureAll(sessionId, config.baseNetworks(sessionId));
        return known.networking;
      }
      // The proxy died, the session was cleaned up behind our back, or the policy changed.
      stopWatching(sessionId);
    }

    await ensureAll(sessionId, config.baseNetworks(sessionId));
    const aggregator = createEgressBlockAggregator({
      origin: config.origin,
      schedule: deps.schedule,
      ...(deps.windowMs === undefined ? {} : { windowMs: deps.windowMs }),
      ...(deps.onWarning === undefined ? {} : { onWarning: deps.onWarning }),
      onEvent: deps.onEvent,
    });

    // A leftover proxy or volume (an earlier attempt, a changed policy) would clash with the names.
    await removeLeftovers(sessionId);

    let state: SessionProxy<Networking>;
    if (policy.mode === 'NONE') {
      // No proxy at all: the client only sees its internal network.
      state = {
        policyKey,
        networking: config.networking(sessionId, undefined),
        proxyId: undefined,
        aggregator,
        stream: undefined,
      };
    } else {
      const started = await startProxy(sessionId, policy, aggregator).catch(
        async (error: unknown) => {
          aggregator.stop();
          await removeLeftovers(sessionId);
          throw error;
        },
      );
      state = {
        policyKey,
        networking: started.networking,
        proxyId: started.proxyId,
        aggregator,
        stream: started.stream,
      };
    }
    sessions.set(sessionId, state);
    return state.networking;
  }

  return {
    async prepare(sessionId, policy) {
      assertSessionId(sessionId);
      // Parallel first calls of one session share one setup.
      const pending = inflight.get(sessionId);
      if (pending !== undefined) return pending;
      const work = setup(sessionId, policy).finally(() => {
        inflight.delete(sessionId);
      });
      inflight.set(sessionId, work);
      return work;
    },

    shutdown(sessionId) {
      stopWatching(sessionId);
      return Promise.resolve();
    },
  };
}
