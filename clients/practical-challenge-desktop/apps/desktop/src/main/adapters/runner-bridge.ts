import {
  ASSISTANT_FAILURE_STATUS,
  AssistantError,
  IdeStartupError,
  PortError,
  TutorError,
  type AssistantStreamEvent,
  type AttachedProcess,
  type ContainerEnginePort,
  type RunHandle,
  type RunnerService,
  type GuestVmPort,
} from '@tpi/core';
import {
  AI_MAX_DELTA_BYTES,
  AI_MAX_RESPONSE_BYTES,
  AI_MAX_STEP_BYTES,
  PROTOCOL_VERSION,
  createLineSplitter,
  frameSequence,
  verifyBridgeFrame,
  type HostFrame,
  type ServerFrame,
  type SignedBridgeFrame,
} from './runner-protocol';
import type { AssistantBridgeHandler } from '../ai-assistant-controller';
import {
  AssistantChatsError,
  type AssistantChatsBridgeHandler,
} from '../assistant-chats-controller';
import { RobotSkinsError, type RobotSkinsBridgeHandler } from '../robot-skins-controller';
import type { GuestProcessAttach } from './guest-channel-process';
import type { TutorBridgeHandler } from '../tutor-controller';

/**
 * The bridge runs as `tpiagent` (uid 1001) so the student cannot read its memory or environment or
 * signal it, with the group `student` (gid 1000) so the socket it creates is reachable by the
 * student's `tpi-run` and by nobody else.
 */
export const BRIDGE_USER = '1001:1000';
/** code-server's own Node (no extra runtime in the image) running the bridge script. */
export const BRIDGE_COMMAND: readonly string[] = [
  '/opt/code-server/lib/node',
  '/opt/tpi/bridge/tpi-bridge.mjs',
];

export interface RunnerBridgeDeps {
  readonly engine?: Pick<ContainerEnginePort, 'attachProcess' | 'inspectContainer'>;
  readonly guestVm?: Pick<GuestVmPort, 'channel'>;
  /** Attaches a VM stream as a process. Supplied by the VM composition, never imported here. */
  readonly attachGuestProcess?: GuestProcessAttach;
  readonly tutor?: TutorBridgeHandler;
  /** The AI assistant (`tpi.assistant`); absent means every `ai` request is refused. */
  readonly assistant?: AssistantBridgeHandler;
  /** The saved assistant chats; absent means every `chats` request is refused. */
  readonly chats?: AssistantChatsBridgeHandler;
  /** The robot skins; absent means every `robot-skins` request is refused. */
  readonly robotSkins?: RobotSkinsBridgeHandler;
  readonly runner: RunnerService;
  /** A fresh random per-session secret (RUN-001). */
  readonly generateSecret: () => string;
  /** How long to wait for the bridge to come up. Default 15 s. */
  readonly readyTimeoutMs?: number;
  /** Delay before an automatic re-attach. Default 1 s. */
  readonly reattachDelayMs?: number;
  /** Automatic re-attach attempts after unexpected deaths. Default 3. */
  readonly maxReattachAttempts?: number;
  /** Called for frames that fail authentication and other anomalies. Must not throw. */
  readonly onWarning?: (message: string) => void;
}

export interface RunnerBridgeTarget {
  readonly sessionId: string;
  readonly containerId?: string;
  readonly vmId?: string;
}

export interface RunnerBridge {
  /** Starts (or restarts) the bridge inside the IDE container and resolves once it listens. */
  start(target: RunnerBridgeTarget): Promise<void>;
  /** Stops the bridge. Runs in progress are NOT cancelled here: that is `RunnerService.cancelAll`. */
  stop(): Promise<void>;
  readonly running: boolean;
}

interface Connection {
  run: RunHandle | undefined;
  unsubscribe: (() => void) | undefined;
  /** The connection started its run (`run`), rather than following one (`attach`). */
  owns?: boolean;
  /** Aborts the streamed AI step of this connection (cancel frame or disconnected IDE). */
  abort?: AbortController;
}

const STDERR_TAIL = 2_000;
/** Unexpected bridge deaths are retried this many times before giving up. */
const MAX_REATTACH_ATTEMPTS = 3;
const REATTACH_DELAY_MS = 1_000;
/** Splits `text` in pieces of at most `size` UTF-16 units without cutting a surrogate pair. */
function chunkText(text: string, size: number): string[] {
  const pieces: string[] = [];
  for (let start = 0; start < text.length;) {
    let end = Math.min(start + size, text.length);
    const last = text.charCodeAt(end - 1);
    if (end < text.length && last >= 0xd800 && last <= 0xdbff) end -= 1;
    pieces.push(text.slice(start, end));
    start = end;
  }
  return pieces;
}
const byteLength = (value: unknown): number => Buffer.byteLength(JSON.stringify(value));
const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

/** The stable code and text the IDE gets for a failed robot skins request. */
function robotSkinsFailure(error: unknown): { code: string; message: string } {
  const code = error instanceof RobotSkinsError ? error.code : 'unavailable';
  if (code === 'not-owned') {
    return { code: 'robot-skin-not-owned', message: 'The student does not own this skin.' };
  }
  if (code === 'invalid') {
    return { code: 'robot-skin-invalid', message: 'The robot skins request was refused.' };
  }
  return { code: 'robot-skins-unavailable', message: 'The robot skins are unavailable right now.' };
}

/**
 * Host side of the IDE-to-Runner bridge (DSK-007, RUN-001, IDE-014). The app attaches a bridge
 * process inside the IDE container with `docker exec -i` (through the Docker adapter): the IDE
 * container needs no Docker socket or CLI, and the app opens no host port. Requests that students
 * make with `tpi-run` reach the bridge on a unix socket private to the container; the bridge relays
 * them here, signed with the per-session secret, and this host dispatches them to the
 * `RunnerService` and streams the output back.
 */
export function createRunnerBridge(deps: RunnerBridgeDeps): RunnerBridge {
  const warn = deps.onWarning ?? (() => undefined);
  const readyTimeoutMs = deps.readyTimeoutMs ?? 15_000;
  const reattachDelayMs = deps.reattachDelayMs ?? REATTACH_DELAY_MS;
  const maxReattachAttempts = deps.maxReattachAttempts ?? MAX_REATTACH_ATTEMPTS;
  let current: { process: AttachedProcess; connections: Map<number, Connection> } | undefined;
  let lastTarget: RunnerBridgeTarget | undefined;
  let stoppedByCaller = false;
  let reattachFailures = 0;

  async function start(target: RunnerBridgeTarget): Promise<void> {
    stoppedByCaller = false;
    reattachFailures = 0;
    await attachBridge(target);
  }

  /** Confirm an attachment race against container state; raw engine text is never a reason. */
  async function attachmentFailure(target: RunnerBridgeTarget, error: unknown): Promise<never> {
    if (error instanceof PortError && (error.code === 'unavailable' || error.code === 'timeout')) {
      throw error;
    }
    let exited = false;
    if (deps.guestVm !== undefined && target.vmId !== undefined) {
      throw new IdeStartupError('runner-bridge', 'The guest runner channel could not attach.', {
        cause: error,
      });
    }
    try {
      const engine = deps.engine;
      if (engine === undefined) throw error;
      const info = await engine.inspectContainer(target.containerId ?? '');
      exited = info.state === 'exited' || info.state === 'dead';
    } catch (inspectionError) {
      if (inspectionError instanceof PortError) {
        if (inspectionError.code === 'unavailable' || inspectionError.code === 'timeout') {
          throw inspectionError;
        }
        exited = inspectionError.code === 'not-found';
      }
      // If state cannot be confirmed, offer a bridge retry rather than inventing a degradation.
    }
    throw new IdeStartupError(
      exited ? 'ide-exited' : 'runner-bridge',
      exited
        ? 'The IDE stopped before the Runner bridge attached.'
        : 'The Runner bridge could not attach.',
      { cause: error },
    );
  }

  /**
   * Attaches a fresh bridge. An unexpected death is reported and retried a bounded number of
   * times: the IDE keeps running, but a silent dead bridge would make `tpi-run` hang forever.
   */
  async function attachBridge(target: RunnerBridgeTarget): Promise<void> {
    await stop();
    lastTarget = target;
    const secret = deps.generateSecret();
    const connections = new Map<number, Connection>();
    let expectedN = 0;
    let stderrTail = '';
    let processStop: () => void = () => undefined;
    let markReady!: () => void;
    const ready = new Promise<void>((resolve) => {
      markReady = resolve;
    });

    const splitter = createLineSplitter(
      (line) => {
        let parsed: unknown;
        try {
          parsed = JSON.parse(line);
        } catch {
          warn('Discarded an unreadable frame from the bridge.');
          return;
        }
        const frame = verifyBridgeFrame(secret, parsed, expectedN);
        if (frame === undefined) {
          const n = frameSequence(parsed);
          if (typeof n === 'number' && n > expectedN) {
            warn(
              `The Runner bridge frame sequence jumped (expected ${String(expectedN)}, got ${String(n)}); re-attaching the bridge.`,
            );
            processStop();
            return;
          }
          warn('Discarded a bridge frame that failed authentication.');
          return;
        }
        expectedN += 1;
        handle(frame);
      },
      () => {
        warn('Discarded an oversized frame from the bridge.');
      },
    );

    const process_ =
      deps.guestVm !== undefined &&
      deps.attachGuestProcess !== undefined &&
      target.vmId !== undefined
        ? deps.attachGuestProcess(
            deps.guestVm.channel(target.vmId),
            'runner',
            (text) => {
              splitter.push(text);
            },
            warn,
          )
        : await (
            deps.engine ??
            (() => {
              throw new PortError('conflict', 'Runner bridge transport is unavailable.');
            })()
          )
            .attachProcess({
              containerId: target.containerId ?? '',
              sessionId: target.sessionId,
              user: BRIDGE_USER,
              command: BRIDGE_COMMAND,
              onStdout: (text) => {
                splitter.push(text);
              },
              onStderr: (text) => {
                stderrTail = (stderrTail + text).slice(-STDERR_TAIL);
              },
            })
            .catch((error: unknown) => attachmentFailure(target, error));
    const bridge = { process: process_, connections };
    processStop = () => {
      process_.stop();
    };

    const send = (frame: HostFrame): void => {
      process_.write(`${JSON.stringify(frame)}\n`);
    };
    const reply = (conn: number, frame: ServerFrame): void => {
      send({ t: 'to', conn, frame });
    };
    const drop = (conn: number): void => {
      const state = connections.get(conn);
      state?.unsubscribe?.();
      state?.abort?.abort();
      connections.delete(conn);
    };

    function follow(conn: number, run: RunHandle, owns: boolean): void {
      const state = connections.get(conn);
      if (state === undefined) return;
      state.run = run;
      state.owns = owns;
      reply(conn, { t: 'accepted', runId: run.runId, alias: run.alias, kind: run.kind });
      state.unsubscribe = run.subscribe({
        onOutput: (chunk) => {
          reply(conn, { t: 'out', stream: chunk.stream, data: chunk.text });
        },
        onFinish: (result) => {
          reply(conn, {
            t: 'done',
            runId: result.runId,
            exitCode: result.exitCode,
            terminatedBy: result.terminatedBy,
            durationMs: result.durationMs,
            ...(result.message === undefined ? {} : { message: result.message }),
          });
          send({ t: 'close', conn });
          connections.delete(conn);
        },
      });
    }

    /** Closes an AI connection with an error frame the IDE client can word. */
    function aiFailure(conn: number, error: unknown): void {
      if (current !== bridge || !connections.has(conn)) return;
      const failure = error instanceof AssistantError ? error : new AssistantError('unavailable');
      reply(conn, {
        t: 'error',
        code: `ai-${failure.code}`,
        message: failure.message,
        status: ASSISTANT_FAILURE_STATUS[failure.code],
        ...(failure.retryAfterSec === undefined ? {} : { retryAfterSec: failure.retryAfterSec }),
        ...(failure.detail?.nextTurnSource === undefined
          ? {}
          : { nextTurnSource: failure.detail.nextTurnSource }),
        ...(failure.detail?.usedTokens === undefined
          ? {}
          : { usedTokens: failure.detail.usedTokens }),
        ...(failure.detail?.capTokens === undefined ? {} : { capTokens: failure.detail.capTokens }),
        ...(failure.detail?.assistance === undefined
          ? {}
          : { assistance: failure.detail.assistance }),
      });
      send({ t: 'close', conn });
      drop(conn);
    }

    /** Phase 2 answers once; phase 3 (`stream: true`) relays the events as they come. */
    function handleAi(conn: number, request: unknown): void {
      const handler = deps.assistant;
      if (handler === undefined) {
        aiFailure(conn, new AssistantError('unavailable'));
        return;
      }
      const wantsStream =
        request !== null &&
        typeof request === 'object' &&
        (request as { body?: { stream?: unknown } }).body?.stream === true;
      // Both phases own an AbortController: `cancel`, a closed connection and a stopped bridge abort
      // it, which aborts the HTTP call of the step instead of leaving it to run until its timeout.
      const abort = new AbortController();
      const state = connections.get(conn);
      if (state !== undefined) state.abort = abort;
      if (!wantsStream) {
        void handler.handle(target.sessionId, request, abort.signal).then(
          (response) => {
            if (abort.signal.aborted || current !== bridge || !connections.has(conn)) return;
            if (byteLength(response) > AI_MAX_RESPONSE_BYTES) {
              aiFailure(conn, new AssistantError('too-large'));
              return;
            }
            reply(conn, { t: 'ai-response', response });
            send({ t: 'close', conn });
            drop(conn);
          },
          (error: unknown) => {
            aiFailure(conn, error);
          },
        );
        return;
      }
      let relayed = 0;
      let overflowed = false;
      const relay = (event: AssistantStreamEvent): void => {
        if (overflowed || abort.signal.aborted || current !== bridge || !connections.has(conn)) {
          return;
        }
        // Long text deltas are cut so that no frame passes AI_MAX_DELTA_BYTES.
        const pieces =
          event.type === 'text_delta' && event.text.length > AI_MAX_DELTA_BYTES / 4
            ? chunkText(event.text, AI_MAX_DELTA_BYTES / 4).map((text) => ({ ...event, text }))
            : [event];
        for (const piece of pieces) {
          relayed += byteLength(piece);
          if (relayed > AI_MAX_STEP_BYTES) {
            overflowed = true;
            aiFailure(conn, new AssistantError('too-large'));
            return;
          }
          reply(conn, { t: 'ai-delta', event: piece });
        }
      };
      void handler.stream(target.sessionId, request, relay, abort.signal).then(
        () => {
          if (overflowed || current !== bridge || !connections.has(conn)) return;
          reply(conn, { t: 'ai-end' });
          send({ t: 'close', conn });
          drop(conn);
        },
        (error: unknown) => {
          if (!overflowed) aiFailure(conn, error);
        },
      );
    }

    /** One answer per `chats` request; the handler validates the frame and picks the attempt. */
    function handleChats(conn: number, request: unknown): void {
      const respond = (result: ServerFrame): void => {
        if (current !== bridge || !connections.has(conn)) return;
        reply(conn, result);
        send({ t: 'close', conn });
        drop(conn);
      };
      if (deps.chats === undefined) {
        respond({ t: 'error', code: 'chats-unavailable', message: 'Saved chats are unavailable.' });
        return;
      }
      void deps.chats.handle(target.sessionId, request).then(
        (result) => {
          respond({ t: 'chats-state', result });
        },
        (error: unknown) => {
          const refused = error instanceof AssistantChatsError && error.code === 'invalid';
          if (!(error instanceof AssistantChatsError)) {
            deps.onWarning?.(`A chats request failed: ${messageOf(error)}`);
          }
          respond({
            t: 'error',
            code: refused ? 'chats-invalid' : 'chats-unavailable',
            message: refused
              ? 'The chats request was refused.'
              : 'Saved chats are unavailable right now.',
          });
        },
      );
    }

    /** One answer per `robot-skins` request. The IDE only gets a stable code, never an upstream body. */
    function handleRobotSkins(conn: number, request: unknown): void {
      const respond = (result: ServerFrame): void => {
        if (current !== bridge || !connections.has(conn)) return;
        reply(conn, result);
        send({ t: 'close', conn });
        drop(conn);
      };
      if (deps.robotSkins === undefined) {
        respond({
          t: 'error',
          code: 'robot-skins-unavailable',
          message: 'The robot skins are unavailable.',
        });
        return;
      }
      void deps.robotSkins.handle(target.sessionId, request).then(
        (result) => {
          respond({ t: 'robot-skins-state', result });
        },
        (error: unknown) => {
          respond({ t: 'error', ...robotSkinsFailure(error) });
        },
      );
    }

    function handle(frame: SignedBridgeFrame): void {
      switch (frame.t) {
        case 'ready':
          markReady();
          return;
        case 'gone': {
          // The client that started a run is gone (its terminal was closed, or it was killed): the
          // run goes with it, as a program does when its terminal closes. Otherwise a server would
          // live on unseen and refuse the next one (`server-already-running`). Its output is still
          // buffered (RUN-008). A client that only followed a run (`attach`) leaves it running, and
          // a bridge that dies sends no `gone`: its runs stay, for `tpi-run attach`.
          const state = connections.get(frame.conn);
          if (state?.owns === true) state.run?.cancel();
          drop(frame.conn);
          return;
        }
        case 'cancel': {
          const state = connections.get(frame.conn);
          state?.run?.cancel();
          state?.abort?.abort();
          return;
        }
        case 'req': {
          if (connections.has(frame.conn)) return;
          connections.set(frame.conn, { run: undefined, unsubscribe: undefined });
          if (frame.op === 'tutor') {
            const conn = frame.conn;
            const respond = (result: ServerFrame): void => {
              // A disconnected IDE must never receive a late reply on a replacement bridge.
              if (current !== bridge || !connections.has(conn)) return;
              reply(conn, result);
              send({ t: 'close', conn });
              drop(conn);
            };
            if (deps.tutor === undefined) {
              respond({
                t: 'error',
                code: 'tutor-unavailable',
                message: 'The tutor is unavailable.',
              });
            } else {
              void deps.tutor.handle(target.sessionId, frame.request).then(
                (state) => {
                  respond({ t: 'tutor-state', state });
                },
                (error: unknown) => {
                  const disabled = error instanceof TutorError && error.code === 'disabled';
                  respond({
                    t: 'error',
                    code: disabled ? 'tutor-disabled' : 'tutor-denied',
                    message: disabled
                      ? error.message
                      : 'The tutor request could not be accepted. Check your session.',
                  });
                },
              );
            }
            return;
          }
          if (frame.op === 'ai') {
            handleAi(frame.conn, frame.request);
            return;
          }
          if (frame.op === 'chats') {
            handleChats(frame.conn, frame.request);
            return;
          }
          if (frame.op === 'robot-skins') {
            handleRobotSkins(frame.conn, frame.request);
            return;
          }
          if (frame.op === 'attach') {
            const run = typeof frame.runId === 'string' ? deps.runner.get(frame.runId) : undefined;
            if (run === undefined) {
              reply(frame.conn, { t: 'error', code: 'unknown-run', message: 'No such run.' });
              send({ t: 'close', conn: frame.conn });
              connections.delete(frame.conn);
              return;
            }
            follow(frame.conn, run, false);
            return;
          }
          const submitted = deps.runner.submit(frame.request);
          if (!submitted.ok) {
            reply(frame.conn, {
              t: 'error',
              code: submitted.error.code,
              message: submitted.error.message,
            });
            send({ t: 'close', conn: frame.conn });
            connections.delete(frame.conn);
            return;
          }
          follow(frame.conn, submitted.value, true);
        }
      }
    }

    const earlyExit = process_.done.then(() => {
      throw new IdeStartupError(
        'runner-bridge',
        `The Runner bridge stopped while starting: ${stderrTail.trim() || 'no output'}`,
        { code: 'unavailable' },
      );
    });
    let timer: ReturnType<typeof setTimeout> | undefined;
    const timeout = new Promise<never>((_resolve, reject) => {
      timer = setTimeout(() => {
        reject(
          new IdeStartupError(
            'runner-bridge',
            `The Runner bridge did not answer in time: ${stderrTail.trim() || 'no output'}`,
            { code: 'timeout' },
          ),
        );
      }, readyTimeoutMs);
    });
    try {
      send({ t: 'hello', v: PROTOCOL_VERSION, secret });
      await Promise.race([ready, earlyExit, timeout]);
    } catch (error) {
      process_.stop();
      throw error instanceof IdeStartupError
        ? error
        : new IdeStartupError('runner-bridge', `The Runner bridge failed: ${messageOf(error)}`, {
            cause: error,
          });
    } finally {
      clearTimeout(timer);
      // The race loser must not turn into an unhandled rejection.
      earlyExit.catch(() => undefined);
    }

    current = bridge;
    stoppedByCaller = false;
    void process_.done.then(() => {
      for (const conn of [...connections.keys()]) drop(conn);
      if (current !== bridge) return;
      current = undefined;
      if (stoppedByCaller || lastTarget === undefined) return;
      warn('The Runner bridge stopped unexpectedly.');
      void reattach();
    });
  }

  /** Retries the last target after an unexpected stop, with a cap so a crash loop cannot spin. */
  async function reattach(): Promise<void> {
    const target = lastTarget;
    if (target === undefined) return;
    if (reattachFailures >= maxReattachAttempts) {
      warn(
        'The Runner bridge keeps stopping; not re-attaching again. Stop and resume the IDE to recover.',
      );
      return;
    }
    await new Promise((done) => {
      setTimeout(done, reattachDelayMs);
    });
    try {
      await attachBridge(target);
      reattachFailures = 0;
      warn('The Runner bridge was re-attached after an unexpected stop.');
    } catch (error) {
      reattachFailures += 1;
      warn(`The Runner bridge could not be re-attached: ${messageOf(error)}`);
      await reattach();
    }
  }

  async function stop(): Promise<void> {
    const bridge = current;
    if (bridge === undefined) return;
    current = undefined;
    stoppedByCaller = true;
    for (const connection of bridge.connections.values()) {
      connection.unsubscribe?.();
      connection.abort?.abort();
    }
    bridge.connections.clear();
    bridge.process.write(`${JSON.stringify({ t: 'shutdown' } satisfies HostFrame)}\n`);
    bridge.process.endInput();
    let giveUp: ReturnType<typeof setTimeout> | undefined;
    await Promise.race([
      bridge.process.done,
      new Promise<void>((resolve) => {
        giveUp = setTimeout(resolve, 2_000);
      }),
    ]);
    clearTimeout(giveUp);
    bridge.process.stop();
  }

  return {
    start,
    stop,
    get running() {
      return current !== undefined;
    },
  };
}
