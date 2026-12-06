import { randomUUID } from 'node:crypto';

import { consentCoversAiEvents, consentCoversInsertion } from '@tpi/contracts';
import type { AssessmentJsonObject, RunEvent, Stack } from '@tpi/contracts';
import type {
  AgentSnapshotStore,
  AgentToHostFrame,
  CaptureInput,
  EditorSealOutcome,
  SnapshotFailureReason,
} from '@tpi/agent';
import {
  AGENT_PUSH_TIMEOUT_MS,
  DEFAULT_AGENT_BUFFER_LIMIT_BYTES,
  isFullCommitSha,
} from '@tpi/agent';
import {
  PortError,
  type AttachedProcess,
  type ContainerEnginePort,
  type TelemetryAck,
  type TelemetryTransportPort,
  type WorkingTreeCommitOutcome,
  type GuestVmPort,
} from '@tpi/core';
import type { AssessmentBatchLimits } from '@tpi/core/assessment-telemetry';
import type { GuestProcessAttach } from './guest-channel-process';

import { commitWorkingTree, createContainerGitRunner, type GitRun } from './workspace-commit';
import { buildEditorInsertion } from '../../../../../agent/src/clipboard-capture';

export const TELEMETRY_AGENT_USER = '1001:1000';
export const TELEMETRY_AGENT_COMMAND: readonly string[] = [
  '/opt/code-server/lib/node',
  '/opt/tpi/agent/telemetry-agent.mjs',
];
const AGENT_READY_TIMEOUT_MS = 30_000;
const AGENT_STOP_TIMEOUT_MS = 5_000;
const MAX_CONTROL_LINE_BYTES = 72 * 1024 * 1024;
const PUSH_WARNING_INTERVAL_MS = 60_000;
const MAX_PUSH_REASON_CHARS = 200;
const MAX_PUSH_WARNING_KEYS = 50;
/** The server-issued opaque claim of the registered final deadline push. */
const UPLOAD_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
/**
 * The agent serializes pushes, so a request can wait for the push in front of it and then run its
 * own: two full agent push timeouts plus headroom for snapshot creation and cleanup.
 */
export const PUSH_REQUEST_TIMEOUT_MS = 2 * AGENT_PUSH_TIMEOUT_MS + 60_000;
/**
 * Bound of the deadline save-and-lock round trip. The agent bounds the editor acknowledgement at 5 s,
 * so this leaves room for the control channel without eating the deadline window.
 */
export const EDITOR_SEAL_TIMEOUT_MS = 15_000;

/** Throttle key: ids, counters and hashes in a reason must not make every message look distinct. */
function pushWarningKey(reason: string): string {
  return reason.replace(/[0-9a-f]*\d[0-9a-f]*/gi, '#');
}

/** Agent stderr is student-adjacent text: drop control characters, collapse whitespace, bound it. */
export function sanitizePushReason(text: string): string {
  return (
    text
      // eslint-disable-next-line no-control-regex -- stripping control characters is the point.
      .replace(/[\x00-\x1f\x7f]/g, ' ')
      .replace(/\s+/g, ' ')
      .trim()
      .slice(0, MAX_PUSH_REASON_CHARS)
  );
}

export interface TelemetryAgentCredentials {
  readonly sessionId: string;
  readonly keyId: string;
  readonly privateKeyPkcs8Base64: string;
  readonly heartbeatIntervalSec: number;
  /** Session limits from the pairing exchange; the agent falls back to CON-202 defaults. */
  readonly limits?: AssessmentBatchLimits;
  /** Version of the consent the student accepted at pairing; absent for a build that did not keep it. */
  readonly consentVersion?: string;
}

export interface TelemetryAgentHostDeps {
  /** Docker transport retained for TPI_RUNTIME=docker. */
  readonly engine?: Pick<ContainerEnginePort, 'attachProcess'>;
  /** VM transport used when the guest has no network interface. */
  readonly guestVm?: Pick<GuestVmPort, 'channel'>;
  /** Attaches a VM stream as a process. Supplied by the VM composition, never imported here. */
  readonly attachGuestProcess?: GuestProcessAttach;
  readonly snapshots: AgentSnapshotStore;
  readonly transport: TelemetryTransportPort;
  readonly credentials: (sessionId: string) => Promise<TelemetryAgentCredentials | undefined>;
  /**
   * Arms the app-owned Git relay for the push this request is about to make. The deadline claim, when
   * present, is the server-issued one of the registered final push; it never comes from the Git process.
   */
  readonly onSubmitPush?: (
    sessionId: string,
    requestId: string,
    trigger: 'SUBMIT' | 'AUTO_PERIODIC' | 'DEADLINE',
    deadlineUploadId?: string,
  ) => void | Promise<void>;
  readonly environmentReport?: (target: TelemetryAgentTarget) => Promise<CaptureInput>;
  readonly onStatus?: (status: Extract<AgentToHostFrame, { t: 'status' }>) => void;
  readonly onWarning?: (message: string) => void;
  /** Clock for the push warning throttle; tests inject one. */
  readonly now?: () => number;
}

export interface TelemetryAgentTarget {
  readonly sessionId: string;
  readonly containerId?: string;
  readonly vmId?: string;
  readonly stack?: Stack;
  readonly reportedStack?: Readonly<Record<string, unknown>>;
  readonly ideImageDigest?: string;
}

export interface TelemetryAgentHost {
  start(target: TelemetryAgentTarget): Promise<void>;
  capture(sessionId: string, event: RunEvent): Promise<void>;
  captureCurrent(event: RunEvent): Promise<void>;
  captureInput(sessionId: string, event: CaptureInput): Promise<void>;
  captureCurrentInput(event: CaptureInput): Promise<void>;
  captureWorkbenchInsertion(sessionId: string, frame: unknown): Promise<void>;
  /** Flushes the current queue and resolves true only after all queued batches receive receipts. */
  flush(sessionId: string): Promise<boolean>;
  /** Pushes the fixed workspace's checked-out attempt branch as a GitRemotePort operation. */
  pushAttempt(
    sessionId: string,
    branch: string,
    trigger?: 'SUBMIT' | 'AUTO_PERIODIC',
  ): Promise<'pushed' | 'up-to-date' | 'unconfirmed'>;
  /**
   * Pushes the final commit sealed for an academic deadline under the server-issued upload claim. The
   * agent refuses the push unless its own snapshot is exactly `expectedSha`; the claim is armed on the
   * app-owned Git relay and never reaches the renderer or the Git process. `unconfirmed` is not a
   * failure verdict: the academic receipt decides, and a retry reuses the same sealed commit.
   */
  pushDeadlineAttempt(
    sessionId: string,
    branch: string,
    uploadId: string,
    expectedSha: string,
    remainingMs?: () => number,
  ): Promise<'pushed' | 'up-to-date' | 'unconfirmed'>;
  pushAttemptConfirmed(sessionId: string, branch: string): Promise<boolean>;
  /**
   * The fixed save-and-lock command for the code-server editor of the session, through the trusted
   * agent channel. `undefined` when no agent runs for the session; a running agent that does not
   * answer is `unacknowledged`, never a seal.
   */
  sealEditor(sessionId: string, locale?: string): Promise<EditorSealOutcome | undefined>;
  /**
   * Saves everything in the workspace in one commit before a SUBMIT push. It runs in the IDE
   * container as the student (the telemetry agent user cannot write /workspace), never throws and
   * answers `failed` when there is no running agent for the session. With `captureSha` the successful
   * outcome carries the exact commit of the delivery (the new commit, or HEAD when it was clean).
   */
  commitWorkingTree(sessionId: string, captureSha?: boolean): Promise<WorkingTreeCommitOutcome>;
  /**
   * Runs a program in the workspace container of the session as the student, with the same confinement
   * as the automatic commit. `undefined` when there is no running agent for the session. Main process only.
   */
  workspaceRunner(sessionId: string): GitRun | undefined;
  stop(sessionId: string): Promise<void>;
  clear(sessionId: string): Promise<void>;
  readonly running: boolean;
}

interface PendingRequest {
  readonly resolve: (value: unknown) => void;
  readonly reject: (reason: Error) => void;
  readonly timer: ReturnType<typeof setTimeout>;
}

interface RunningAgent {
  readonly target: TelemetryAgentTarget;
  readonly insertionsEnabled: boolean;
  readonly process: AttachedProcess;
  readonly pending: Map<string, PendingRequest>;
  ready: (() => void) | undefined;
  readyReject: ((error: Error) => void) | undefined;
  stopped: (() => void) | undefined;
  lastStatus: Extract<AgentToHostFrame, { t: 'status' }> | undefined;
  shutdownRequested: boolean;
  output: string;
  done: boolean;
  /** The session's consent discloses the AI client events (version 6 on). */
  readonly aiEvents: boolean;
}

/** Main-process control plane for one protected Node telemetry agent inside the IDE container. */
export function createTelemetryAgentHost(deps: TelemetryAgentHostDeps): TelemetryAgentHost {
  let current: RunningAgent | undefined;
  const snapshotWrites = new Map<string, Set<Promise<void>>>();
  const pushWarnedAt = new Map<string, number>();
  const now = deps.now ?? Date.now;

  /** At most one warning per distinct reason per minute: periodic pushes would otherwise flood the log. */
  function warnPushIncomplete(stderr: string): void {
    const reason = sanitizePushReason(stderr);
    if (reason === '') return;
    const at = now();
    const key = pushWarningKey(reason);
    const last = pushWarnedAt.get(key);
    if (last !== undefined && at - last < PUSH_WARNING_INTERVAL_MS) return;
    pushWarnedAt.delete(key);
    pushWarnedAt.set(key, at);
    // Map keeps insertion order: the first key is the oldest warning.
    while (pushWarnedAt.size > MAX_PUSH_WARNING_KEYS) {
      const oldest = pushWarnedAt.keys().next();
      if (oldest.done === true) break;
      pushWarnedAt.delete(oldest.value);
    }
    deps.onWarning?.(`Git push did not complete: ${reason}`);
  }

  function send(agent: RunningAgent, frame: Record<string, unknown>): void {
    if (agent.done) throw new Error('telemetry-agent-stopped');
    agent.process.write(`${JSON.stringify(frame)}\n`);
  }

  function respond(agent: RunningAgent, frame: Record<string, unknown>): void {
    try {
      send(agent, frame);
    } catch {
      deps.onWarning?.('The telemetry agent control channel is unavailable.');
    }
  }

  function request<T>(
    agent: RunningAgent,
    frame: Record<string, unknown>,
    timeoutMs = AGENT_READY_TIMEOUT_MS,
  ): Promise<T> {
    const requestId = randomUUID();
    return new Promise<T>((resolve, reject) => {
      const timer = setTimeout(() => {
        agent.pending.delete(requestId);
        reject(new Error('telemetry-agent-request-timeout'));
      }, timeoutMs);
      agent.pending.set(requestId, {
        resolve: (value) => {
          resolve(value as T);
        },
        reject,
        timer,
      });
      try {
        send(agent, { ...frame, requestId });
      } catch {
        clearTimeout(timer);
        agent.pending.delete(requestId);
        reject(new Error('telemetry-agent-control-channel-closed'));
      }
    });
  }

  function settleRequest(
    agent: RunningAgent,
    requestId: string,
    value: unknown,
    error?: string,
  ): void {
    const pending = agent.pending.get(requestId);
    if (pending === undefined) return;
    agent.pending.delete(requestId);
    clearTimeout(pending.timer);
    if (error !== undefined) pending.reject(new Error(error));
    else pending.resolve(value);
  }

  function handleFrame(agent: RunningAgent, value: unknown): void {
    if (!isRecord(value) || typeof value['t'] !== 'string') {
      deps.onWarning?.('The telemetry agent sent an invalid control frame.');
      return;
    }
    const frame = value as AgentToHostFrame;
    switch (frame.t) {
      case 'ready':
        if (frame.sessionId !== agent.target.sessionId) {
          agent.readyReject?.(new Error('telemetry-agent-session-mismatch'));
          return;
        }
        agent.ready?.();
        agent.ready = undefined;
        agent.readyReject = undefined;
        return;
      case 'snapshot': {
        const sessionId = agent.target.sessionId;
        let writes = snapshotWrites.get(sessionId);
        if (writes === undefined) {
          writes = new Set();
          snapshotWrites.set(sessionId, writes);
        }
        const pending = deps.snapshots.save(frame.snapshot);
        const trackedWrites = writes;
        trackedWrites.add(pending);
        const forget = (): void => {
          trackedWrites.delete(pending);
          if (trackedWrites.size === 0) snapshotWrites.delete(sessionId);
        };
        pending.then(forget, forget);
        void pending.then(
          () => {
            respond(agent, { t: 'snapshot-result', requestId: frame.requestId, ok: true });
          },
          (error: unknown) => {
            deps.onWarning?.('The encrypted telemetry snapshot could not be persisted.');
            respond(agent, {
              t: 'snapshot-result',
              requestId: frame.requestId,
              ok: false,
              reason: snapshotFailureReason(error),
            });
          },
        );
        return;
      }
      case 'batch':
        void deps.transport.sendBatch({ body: frame.batch }).then(
          (ack) => {
            respond(agent, { t: 'batch-result', requestId: frame.requestId, ack });
          },
          () => {
            const ack: TelemetryAck = {
              accepted: false,
              problemType: 'https://tpi.utn.frc/errors/service-unavailable',
            };
            respond(agent, { t: 'batch-result', requestId: frame.requestId, ack });
          },
        );
        return;
      case 'probe':
        void deps.transport.isReachable().then(
          (reachable) => {
            respond(agent, { t: 'probe-result', requestId: frame.requestId, reachable });
          },
          () => {
            respond(agent, { t: 'probe-result', requestId: frame.requestId, reachable: false });
          },
        );
        return;
      case 'capture-result':
        settleRequest(
          agent,
          frame.requestId,
          undefined,
          frame.ok ? undefined : 'telemetry-capture-rejected',
        );
        return;
      case 'flush-result':
        settleRequest(agent, frame.requestId, frame.ok);
        return;
      case 'seal-result':
        settleRequest(agent, frame.requestId, frame.outcome);
        return;
      case 'push-result':
        settleRequest(
          agent,
          frame.requestId,
          isPushResult(frame)
            ? { result: frame.result, stderr: frame.stderr }
            : { result: 'unconfirmed' },
        );
        return;
      case 'status':
        agent.lastStatus = frame;
        deps.onStatus?.(frame);
        return;
      case 'warning':
        deps.onWarning?.(`Telemetry agent: ${frame.code}`);
        return;
      case 'stopped':
        agent.stopped?.();
        agent.stopped = undefined;
        return;
    }
  }

  function acceptStdout(agent: RunningAgent, text: string): void {
    if (agent.done) return;
    agent.output += text;
    if (Buffer.byteLength(agent.output, 'utf8') > MAX_CONTROL_LINE_BYTES) {
      deps.onWarning?.('The telemetry agent control frame exceeded its size limit.');
      agent.process.stop();
      agent.output = '';
      return;
    }
    for (;;) {
      const newline = agent.output.indexOf('\n');
      if (newline < 0) return;
      const line = agent.output.slice(0, newline);
      agent.output = agent.output.slice(newline + 1);
      if (line.trim() === '') continue;
      try {
        handleFrame(agent, JSON.parse(line) as unknown);
      } catch {
        deps.onWarning?.('The telemetry agent emitted malformed control data.');
      }
    }
  }

  async function captureInput(sessionId: string, event: CaptureInput): Promise<void> {
    const agent = current;
    if (agent === undefined || agent.target.sessionId !== sessionId || agent.done) return;
    await request(agent, { t: 'capture', event }, 10_000);
  }

  async function captureWorkbenchInsertion(sessionId: string, value: unknown): Promise<void> {
    const agent = current;
    if (
      agent === undefined ||
      agent.target.sessionId !== sessionId ||
      agent.done ||
      !agent.insertionsEnabled
    )
      return;
    if (typeof value !== 'object' || value === null) return;
    const frame = value as Record<string, unknown>;
    const file = frame['file'];
    const content = frame['text'];
    const insertedChars = frame['insertedChars'];
    const insertedLines = frame['insertedLines'];
    if (
      frame['t'] !== 'editor-insertion' ||
      typeof file !== 'string' ||
      file.length === 0 ||
      file.startsWith('/') ||
      file.split('/').some((part) => part === '..' || part === '.' || part === '') ||
      typeof content !== 'string' ||
      Buffer.byteLength(content, 'utf8') > 128 * 1024 ||
      typeof insertedChars !== 'number' ||
      !Number.isSafeInteger(insertedChars) ||
      insertedChars < 100 ||
      typeof insertedLines !== 'number' ||
      !Number.isSafeInteger(insertedLines) ||
      insertedLines < 1
    )
      return;
    const built = buildEditorInsertion({ file, text: content, insertedChars, insertedLines });
    await captureInput(sessionId, {
      type: 'EDITOR_INSERTION',
      source: 'AGENT',
      payload: built.payload,
      redaction: built.redaction,
    });
  }

  async function captureRunEvent(sessionId: string, event: RunEvent): Promise<void> {
    const source =
      event.type === 'EGRESS_BLOCKED'
        ? event.payload.origin === 'IDE'
          ? 'IDE'
          : 'RUNNER'
        : 'RUNNER';
    const payload = JSON.parse(JSON.stringify(event.payload)) as Record<string, unknown>;
    // `launchedBy` is disclosed from consent v6 on: older sessions never report it.
    if (event.type === 'RUN_STARTED' && current?.aiEvents !== true) delete payload['launchedBy'];
    await captureInput(sessionId, {
      type: event.type,
      source,
      payload: payload as AssessmentJsonObject,
    });
  }

  function onDone(agent: RunningAgent): void {
    if (agent.done) return;
    agent.done = true;
    for (const pending of agent.pending.values()) {
      clearTimeout(pending.timer);
      pending.reject(new Error('telemetry-agent-stopped'));
    }
    agent.pending.clear();
    agent.readyReject?.(new Error('telemetry-agent-stopped-before-ready'));
    agent.stopped?.();
    if (current === agent) {
      current = undefined;
      const lastStatus = agent.lastStatus;
      deps.onStatus?.({
        t: 'status',
        state: agent.shutdownRequested ? 'stopped' : 'blocked',
        queuedEvents: lastStatus?.queuedEvents ?? 0,
        queuedBytes: lastStatus?.queuedBytes ?? 0,
        capacityBytes: lastStatus?.capacityBytes ?? DEFAULT_AGENT_BUFFER_LIMIT_BYTES,
      });
      if (!agent.shutdownRequested) {
        deps.onWarning?.(
          'The telemetry agent process stopped unexpectedly; buffered evidence remains protected.',
        );
      }
    }
  }

  async function stopAgent(sessionId: string): Promise<void> {
    const agent = current;
    if (agent === undefined || agent.target.sessionId !== sessionId || agent.done) return;
    const stopped = new Promise<void>((resolve) => {
      agent.stopped = resolve;
    });
    agent.shutdownRequested = true;
    send(agent, { t: 'shutdown' });
    await Promise.race([
      stopped,
      new Promise<void>((resolve) => setTimeout(resolve, AGENT_STOP_TIMEOUT_MS)),
    ]);
    agent.process.endInput();
    agent.process.stop();
    await agent.process.done;
    onDone(agent);
  }

  /**
   * Runs one push of the agent and maps its answer. A `DEADLINE` push additionally names the sealed
   * commit and the server-issued claim the app arms on the relay before the agent starts.
   */
  async function push(
    sessionId: string,
    branch: string,
    trigger: 'SUBMIT' | 'AUTO_PERIODIC' | 'DEADLINE',
    deadline?: {
      readonly uploadId: string;
      readonly expectedSha: string;
      readonly remainingMs?: () => number;
    },
  ): Promise<'pushed' | 'up-to-date' | 'unconfirmed'> {
    const agent = current;
    if (agent === undefined || agent.done || agent.target.sessionId !== sessionId)
      return 'unconfirmed';
    // Without an app-side arming seam there is no claim to hand over: fail closed instead of pushing.
    if (trigger === 'DEADLINE') {
      if (
        deps.onSubmitPush === undefined ||
        deadline === undefined ||
        !UPLOAD_ID.test(deadline.uploadId) ||
        !isFullCommitSha(deadline.expectedSha)
      )
        return 'unconfirmed';
    }
    const timeout = () => Math.min(PUSH_REQUEST_TIMEOUT_MS, deadline?.remainingMs?.() ?? Infinity);
    try {
      if (!(timeout() > 0)) return 'unconfirmed';
      const pushId = randomUUID();
      await deps.onSubmitPush?.(sessionId, pushId, trigger, deadline?.uploadId);
      const remaining = timeout();
      if (!(remaining > 0)) return 'unconfirmed';
      const answer = await request<{
        readonly result: 'pushed' | 'up-to-date' | 'unconfirmed';
        readonly stderr?: string;
      }>(
        agent,
        {
          t: 'push-attempt',
          branch,
          pushId,
          sessionId,
          trigger,
          ...(deadline === undefined ? {} : { expectedSha: deadline.expectedSha }),
        },
        remaining,
      );
      if (answer.result === 'unconfirmed' && answer.stderr !== undefined) {
        warnPushIncomplete(answer.stderr);
      }
      return answer.result;
    } catch {
      return 'unconfirmed';
    }
  }

  return {
    async start(target) {
      if (current?.target.sessionId === target.sessionId && !current.done) return;
      if (current !== undefined) await stopAgent(current.target.sessionId);
      const credentials = await deps.credentials(target.sessionId);
      if (credentials === undefined || credentials.sessionId !== target.sessionId) {
        throw new PortError(
          'conflict',
          'Pair the assessment session before starting the telemetry agent.',
        );
      }
      const snapshot = await deps.snapshots.load(target.sessionId);
      const initialEvent = await deps.environmentReport?.(target);
      let stdoutListener: (text: string) => void = () => undefined;
      const process =
        deps.guestVm !== undefined &&
        deps.attachGuestProcess !== undefined &&
        target.vmId !== undefined
          ? deps.attachGuestProcess(
              deps.guestVm.channel(target.vmId),
              'control',
              (text) => {
                stdoutListener(text);
              },
              (text) => {
                if (text.trim() !== '')
                  deps.onWarning?.('Telemetry agent reported a process-level warning.');
              },
            )
          : await (
              deps.engine ??
              (() => {
                throw new PortError('conflict', 'Telemetry agent transport is unavailable.');
              })()
            ).attachProcess({
              containerId: target.containerId ?? '',
              sessionId: target.sessionId,
              user: '1001:1000',
              command: TELEMETRY_AGENT_COMMAND,
              onStdout: (text) => {
                stdoutListener(text);
              },
              onStderr: (text) => {
                if (text.trim() !== '')
                  deps.onWarning?.('Telemetry agent reported a process-level warning.');
              },
            });
      const agent: RunningAgent = {
        target,
        insertionsEnabled: consentCoversInsertion(credentials.consentVersion),
        process,
        pending: new Map(),
        ready: undefined,
        readyReject: undefined,
        stopped: undefined,
        lastStatus: undefined,
        shutdownRequested: false,
        output: '',
        done: false,
        aiEvents: consentCoversAiEvents(credentials.consentVersion),
      };
      current = agent;
      stdoutListener = (text) => {
        acceptStdout(agent, text);
      };
      void process.done.then(() => {
        onDone(agent);
      });
      const ready = new Promise<void>((resolve, reject) => {
        agent.ready = resolve;
        agent.readyReject = reject;
      });
      let readyTimer: ReturnType<typeof setTimeout> | undefined;
      try {
        send(agent, {
          t: 'bootstrap',
          sessionId: target.sessionId,
          key: {
            keyId: credentials.keyId,
            privateKeyPkcs8Base64: credentials.privateKeyPkcs8Base64,
          },
          ...(snapshot === undefined ? {} : { snapshot }),
          ...(initialEvent === undefined ? {} : { initialEvent }),
          workspaceRoot: '/workspace',
          heartbeatIntervalSec: credentials.heartbeatIntervalSec,
          ...(credentials.limits === undefined ? {} : { limits: credentials.limits }),
          // Only a session whose accepted consent discloses large insertions records them.
          captureInsertions: consentCoversInsertion(credentials.consentVersion),
          captureAiEvents: consentCoversAiEvents(credentials.consentVersion),
        });
        await Promise.race([
          ready,
          new Promise<never>((_, reject) => {
            readyTimer = setTimeout(() => {
              reject(new Error('telemetry-agent-ready-timeout'));
            }, AGENT_READY_TIMEOUT_MS);
          }),
        ]);
      } catch (error) {
        process.stop();
        throw error;
      } finally {
        if (readyTimer !== undefined) clearTimeout(readyTimer);
      }
    },

    captureInput,
    captureWorkbenchInsertion,

    capture: captureRunEvent,

    async captureCurrent(event) {
      if (current === undefined || current.done) return;
      await captureRunEvent(current.target.sessionId, event);
    },

    async captureCurrentInput(event) {
      const agent = current;
      if (agent === undefined || agent.done) return;
      await captureInput(agent.target.sessionId, event);
    },

    async flush(sessionId) {
      const agent = current;
      if (agent === undefined || agent.done || agent.target.sessionId !== sessionId) return false;
      try {
        return await request<boolean>(agent, { t: 'flush' });
      } catch {
        return false;
      }
    },

    async pushAttempt(sessionId, branch, trigger = 'SUBMIT') {
      return push(sessionId, branch, trigger);
    },

    async pushDeadlineAttempt(sessionId, branch, uploadId, expectedSha, remainingMs) {
      return push(sessionId, branch, 'DEADLINE', {
        uploadId,
        expectedSha,
        ...(remainingMs === undefined ? {} : { remainingMs }),
      });
    },

    async commitWorkingTree(sessionId, captureSha) {
      const agent = current;
      if (agent === undefined || agent.done || agent.target.sessionId !== sessionId) {
        return { kind: 'failed', reason: 'commit-failed' };
      }
      // The container git runner cannot address a repository inside a no-NIC guest.
      if (agent.target.vmId !== undefined || agent.target.containerId === undefined) {
        return { kind: 'failed', reason: 'commit-failed' };
      }
      const engine = deps.engine;
      if (engine === undefined) return { kind: 'failed', reason: 'commit-failed' };
      return commitWorkingTree(
        createContainerGitRunner({
          engine,
          containerId: agent.target.containerId,
          sessionId,
        }),
        {
          ...(captureSha === true ? { captureSha: true } : {}),
          onWarning: (warning) => {
            deps.onWarning?.(
              warning === 'index-resync-failed'
                ? 'Automatic commit done, but the git index of the workspace could not be brought to the new HEAD.'
                : 'Automatic commit: a git process of the submission may still run in the container.',
            );
          },
        },
      );
    },

    workspaceRunner(sessionId) {
      const agent = current;
      if (
        agent === undefined ||
        agent.done ||
        agent.target.sessionId !== sessionId ||
        agent.target.vmId !== undefined ||
        agent.target.containerId === undefined
      )
        return undefined;
      const engine = deps.engine;
      if (engine === undefined) return undefined;
      return createContainerGitRunner({
        engine,
        containerId: agent.target.containerId,
        sessionId,
      });
    },

    async pushAttemptConfirmed(sessionId, branch) {
      return (await this.pushAttempt(sessionId, branch)) !== 'unconfirmed';
    },

    async sealEditor(sessionId, locale) {
      const agent = current;
      if (agent === undefined || agent.done || agent.target.sessionId !== sessionId)
        return undefined;
      try {
        const outcome = await request<EditorSealOutcome>(
          agent,
          { t: 'seal-editor', ...(locale === undefined ? {} : { locale }) },
          EDITOR_SEAL_TIMEOUT_MS,
        );
        return readSealOutcome(outcome);
      } catch {
        // A command that did not come back is not a seal, not even a partial one.
        return { kind: 'unacknowledged' };
      }
    },

    stop: stopAgent,

    async clear(sessionId) {
      await stopAgent(sessionId);
      // Process exit may precede asynchronous host-side snapshot persistence.
      const writes = snapshotWrites.get(sessionId);
      if (writes !== undefined) await Promise.allSettled([...writes]);
      await deps.snapshots.clear(sessionId);
    },

    get running() {
      return current !== undefined && !current.done;
    },
  };
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isPushResult(value: unknown): value is Extract<AgentToHostFrame, { t: 'push-result' }> {
  return (
    isRecord(value) &&
    (value['result'] === 'pushed' ||
      value['result'] === 'up-to-date' ||
      value['result'] === 'unconfirmed') &&
    (value['stderr'] === undefined || typeof value['stderr'] === 'string')
  );
}

/** The agent is a subprocess: its answer is validated before it is reported as a seal. */
function readSealOutcome(value: unknown): EditorSealOutcome {
  if (!isRecord(value)) return { kind: 'unacknowledged' };
  const dirtyBefore = value['dirtyBefore'];
  const dirtyAfter = value['dirtyAfter'];
  if (value['kind'] === 'no-editor' || value['kind'] === 'unacknowledged')
    return { kind: value['kind'] };
  if (value['kind'] === 'sealed' && isEditorFileCount(dirtyBefore))
    return { kind: 'sealed', dirtyBefore };
  if (
    value['kind'] === 'unsaved' &&
    isEditorFileCount(dirtyBefore) &&
    isEditorFileCount(dirtyAfter)
  )
    return { kind: 'unsaved', dirtyBefore, dirtyAfter };
  return { kind: 'unacknowledged' };
}

function isEditorFileCount(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0 && value <= 100_000;
}

function snapshotFailureReason(error: unknown): SnapshotFailureReason {
  if (error instanceof PortError && error.code === 'conflict') return 'BUFFER_FULL';
  let current: unknown = error;
  while (current instanceof Error) {
    const code = (current as NodeJS.ErrnoException).code;
    if (code === 'ENOSPC' || code === 'EDQUOT') return 'DISK_FULL';
    current = current.cause;
  }
  return 'UNAVAILABLE';
}
