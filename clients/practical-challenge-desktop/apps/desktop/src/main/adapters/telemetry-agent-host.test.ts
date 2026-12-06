/* eslint-disable @typescript-eslint/require-await -- Async test doubles preserve their port contracts. */
import { describe, expect, it, vi } from 'vitest';

import type { AssessmentBatch, RunEvent } from '@tpi/contracts';
import type { AgentSnapshot, AgentSnapshotStore } from '@tpi/agent';
import type { AttachedProcess, AttachRequest } from '@tpi/core';

import { AGENT_PUSH_TIMEOUT_MS } from '@tpi/agent';
import { gitPushArguments } from '@tpi/agent';
import { createPushHandler, type PushAttemptFrame } from '../../../../../agent/src/push-handler';

import {
  createTelemetryAgentHost,
  PUSH_REQUEST_TIMEOUT_MS,
  sanitizePushReason,
  TELEMETRY_AGENT_COMMAND,
  type TelemetryAgentHostDeps,
} from './telemetry-agent-host';
import { loadExampleStack } from '../example-stack';

const SESSION_ID = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';

class FakeAgentProcess implements AttachedProcess {
  readonly writes: string[] = [];
  pushResult: 'pushed' | 'up-to-date' | 'unconfirmed' = 'pushed';
  pushResultOverride: unknown = undefined;
  pushStderr: string | undefined;
  pushSilent = false;
  pushHandler: ((frame: PushAttemptFrame) => Promise<unknown>) | undefined;
  private finish!: (result: { readonly exitCode: number | null }) => void;
  readonly done = new Promise<{ readonly exitCode: number | null }>((resolve) => {
    this.finish = resolve;
  });

  constructor(readonly request: AttachRequest) {}

  write(text: string): void {
    this.writes.push(text);
    const frame = JSON.parse(text) as { t?: string; requestId?: string; sessionId?: string };
    if (frame.t === 'bootstrap') {
      this.emit({ t: 'ready', sessionId: frame.sessionId });
    } else if (frame.t === 'capture' && frame.requestId !== undefined) {
      this.emit({ t: 'capture-result', requestId: frame.requestId, ok: true });
    } else if (frame.t === 'flush' && frame.requestId !== undefined) {
      this.emit({ t: 'flush-result', requestId: frame.requestId, ok: true });
    } else if (frame.t === 'push-attempt' && frame.requestId !== undefined && !this.pushSilent) {
      if (this.pushHandler !== undefined) {
        void this.pushHandler(frame as PushAttemptFrame).then((result) => {
          this.emit(result);
        });
        return;
      }
      this.emit({
        t: 'push-result',
        requestId: frame.requestId,
        result: this.pushResultOverride ?? this.pushResult,
        ...(this.pushStderr === undefined ? {} : { stderr: this.pushStderr }),
      });
    } else if (frame.t === 'shutdown') {
      this.emit({ t: 'stopped', queuedEvents: 0 });
    }
  }

  endInput(): void {
    this.finish({ exitCode: 0 });
  }

  stop(): void {
    this.finish({ exitCode: 0 });
  }

  exit(exitCode = 1): void {
    this.finish({ exitCode });
  }

  emit(value: unknown): void {
    this.request.onStdout(`${JSON.stringify(value)}\n`);
  }
}

function fakeSnapshotStore(): AgentSnapshotStore & { readonly saved: AgentSnapshot[] } {
  const saved: AgentSnapshot[] = [];
  return {
    saved,
    load: async () => undefined,
    save: async (snapshot) => {
      saved.push(snapshot);
    },
    clear: async () => undefined,
  };
}

function accepted(batch: AssessmentBatch) {
  return {
    accepted: true as const,
    batchId: batch.batchId,
    acceptedFirstSeq: batch.firstSeq,
    acceptedLastSeq: batch.lastSeq,
    nextExpectedSeq: batch.lastSeq + 1,
    serverTs: '2026-10-04T12:30:45.123Z',
    serverHash: 'a'.repeat(64),
    sessionState: 'ACTIVE',
    heartbeatIntervalSec: 20,
    skewMs: 0,
    verdicts: [],
  };
}

describe('telemetry agent host', () => {
  describe('commitWorkingTree', () => {
    const hostWith = (attach: (request: AttachRequest) => Promise<AttachedProcess>) =>
      createTelemetryAgentHost({
        engine: { attachProcess: attach },
        snapshots: fakeSnapshotStore(),
        transport: {
          sendBatch: async () => {
            throw new Error('unexpected');
          },
          isReachable: async () => false,
        },
        credentials: async (sessionId) => ({
          sessionId,
          keyId: 'f'.repeat(64),
          privateKeyPkcs8Base64: 'private-key-der',
          heartbeatIntervalSec: 20,
        }),
      });

    it('answers commit-failed when no agent runs for the session, without touching the engine', async () => {
      const attach = vi.fn();
      const host = hostWith(attach);
      expect(await host.commitWorkingTree(SESSION_ID)).toEqual({
        kind: 'failed',
        reason: 'commit-failed',
      });
      expect(attach).not.toHaveBeenCalled();
    });

    it('runs git as the student in the container of the session, not as the agent', async () => {
      const requests: AttachRequest[] = [];
      const host = hostWith(async (request) => {
        requests.push(request);
        if (request.user === '1001:1000') return new FakeAgentProcess(request);
        // Every git call exits non-zero: the commit must fail, never pretend to succeed.
        return {
          write: () => undefined,
          endInput: () => undefined,
          stop: () => undefined,
          done: Promise.resolve({ exitCode: 128 }),
        };
      });
      await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });

      expect(await host.commitWorkingTree(SESSION_ID)).toEqual({
        kind: 'failed',
        reason: 'commit-failed',
      });
      // La preparación de exclusiones también corre como el alumno, así que se busca la invocación
      // de git en sí (no el `/bin/sh` que la precede).
      const gitRequest = requests.find(
        (request) => request.user === '1000:1000' && request.command.includes('/usr/bin/git'),
      );
      expect(gitRequest).toMatchObject({ containerId: 'container-1', sessionId: SESSION_ID });
      // Under a container-side deadline, with an empty environment.
      expect(gitRequest?.command[0]).toBe('/usr/bin/timeout');
      expect(gitRequest?.command.slice(3, 5)).toEqual(['/usr/bin/env', '-i']);
      expect(gitRequest?.command).toContain('/usr/bin/git');
      expect(await host.commitWorkingTree('another-session')).toMatchObject({ kind: 'failed' });
    });
  });

  it('waits for the agent flush receipt and performs a trigger-armed Git push request', async () => {
    let child: FakeAgentProcess | undefined;
    const order: string[] = [];
    const gitCalls: { args: string[]; cwd: string }[] = [];
    const handlePush = createPushHandler({
      createSnapshot: async () => ({ directory: '/snapshot', cleanup: async () => undefined }),
      runGit: async (args, cwd) => {
        gitCalls.push({ args, cwd });
        return { code: 0, stdout: '*\tHEAD:refs/heads/main\t[new branch]\n', stderr: '' };
      },
    });
    const host = createTelemetryAgentHost({
      engine: {
        attachProcess: async (request) => {
          child = new FakeAgentProcess(request);
          return child;
        },
      },
      snapshots: fakeSnapshotStore(),
      transport: {
        sendBatch: async () => {
          throw new Error('unexpected');
        },
        isReachable: async () => false,
      },
      credentials: async (sessionId) => ({
        sessionId,
        keyId: 'f'.repeat(64),
        privateKeyPkcs8Base64: 'private-key-der',
        heartbeatIntervalSec: 20,
      }),
      onSubmitPush: (_sessionId, id) => {
        order.push('arm');
        expect(id).toMatch(/^[0-9a-f-]{36}$/);
      },
    });
    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
    expect(await host.flush(SESSION_ID)).toBe(true);
    order.push('flush');
    if (child === undefined) throw new Error('agent process did not start');
    child.pushHandler = handlePush;
    expect(await host.pushAttempt(SESSION_ID, 'main', 'AUTO_PERIODIC')).toBe('pushed');
    order.push('push');
    expect(order).toEqual(['flush', 'arm', 'push']);
    const periodicFrame = child.writes
      .map(
        (line) =>
          JSON.parse(line) as {
            t?: unknown;
            sessionId?: unknown;
            branch?: unknown;
            trigger?: unknown;
            pushId?: string;
          },
      )
      .find((frame) => frame.t === 'push-attempt');
    if (typeof periodicFrame?.pushId !== 'string') throw new Error('push frame has no push id');
    expect(periodicFrame).toMatchObject({
      t: 'push-attempt',
      sessionId: SESSION_ID,
      branch: 'main',
      trigger: 'AUTO_PERIODIC',
    });
    expect(gitCalls).toEqual([
      {
        args: gitPushArguments({
          pushId: periodicFrame.pushId,
          sessionId: SESSION_ID,
          branch: 'main',
        }),
        cwd: '/snapshot',
      },
    ]);
    await host.stop(SESSION_ID);
  });

  describe('a deadline push', () => {
    const UPLOAD_ID = '0f8fad5b-d9cb-469f-a165-70867728950e';
    const SEALED = 'c'.repeat(40);

    function hostWith(
      onSubmitPush: TelemetryAgentHostDeps['onSubmitPush'],
      child: { current?: FakeAgentProcess },
    ) {
      return createTelemetryAgentHost({
        engine: {
          attachProcess: async (request) => {
            const process = new FakeAgentProcess(request);
            child.current = process;
            return process;
          },
        },
        snapshots: fakeSnapshotStore(),
        transport: {
          sendBatch: async () => {
            throw new Error('unexpected');
          },
          isReachable: async () => false,
        },
        credentials: async (sessionId) => ({
          sessionId,
          keyId: 'f'.repeat(64),
          privateKeyPkcs8Base64: 'private-key-der',
          heartbeatIntervalSec: 20,
        }),
        ...(onSubmitPush === undefined ? {} : { onSubmitPush }),
      });
    }

    function deadlinePushHandler() {
      return createPushHandler({
        createSnapshot: async () => ({
          directory: '/snapshot',
          cleanup: async () => undefined,
        }),
        runGit: async (args) =>
          args.includes('push')
            ? { code: 0, stdout: '*\tHEAD:refs/heads/main\t[new branch]\n', stderr: '' }
            : { code: 0, stdout: `${SEALED}\n`, stderr: '' },
      });
    }

    it('hands the app-owned claim to the relay and sends only the sealed commit to the agent', async () => {
      const child: { current?: FakeAgentProcess } = {};
      const arms: { trigger: unknown; uploadId?: string }[] = [];
      const host = hostWith((_sessionId, _requestId, trigger, deadlineUploadId) => {
        arms.push({
          trigger,
          ...(deadlineUploadId === undefined ? {} : { uploadId: deadlineUploadId }),
        });
      }, child);
      await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
      if (child.current === undefined) throw new Error('agent process did not start');
      child.current.pushHandler = deadlinePushHandler();

      expect(await host.pushDeadlineAttempt(SESSION_ID, 'main', UPLOAD_ID, SEALED)).toBe('pushed');

      expect(arms).toEqual([{ trigger: 'DEADLINE', uploadId: UPLOAD_ID }]);
      const frame = child.current.writes
        .map((line) => JSON.parse(line) as Record<string, unknown>)
        .find((value) => value['t'] === 'push-attempt');
      expect(frame).toMatchObject({
        t: 'push-attempt',
        sessionId: SESSION_ID,
        branch: 'main',
        trigger: 'DEADLINE',
        expectedSha: SEALED,
      });
      // The claim never crosses to the agent: it lives in the app-owned relay.
      expect(frame).not.toHaveProperty('uploadId');
      expect(frame).not.toHaveProperty('deadlineUploadId');
      await host.stop(SESSION_ID);
    });

    it.each([
      ['without an app-side arming seam', undefined, UPLOAD_ID, SEALED],
      ['with a claim that is not a uuid', (): void => undefined, 'grant-1', SEALED],
      ['with a sealed commit that is not a sha', (): void => undefined, UPLOAD_ID, 'abc123'],
    ] as const)(
      'stays unconfirmed %s and sends no push frame',
      async (_name, seam, uploadId, sha) => {
        const child: { current?: FakeAgentProcess } = {};
        const host = hostWith(seam === undefined ? undefined : (): void => undefined, child);
        await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
        if (child.current === undefined) throw new Error('agent process did not start');
        child.current.pushHandler = deadlinePushHandler();

        expect(await host.pushDeadlineAttempt(SESSION_ID, 'main', uploadId, sha)).toBe(
          'unconfirmed',
        );
        expect(
          child.current.writes.some(
            (line) => (JSON.parse(line) as Record<string, unknown>)['t'] === 'push-attempt',
          ),
        ).toBe(false);
        await host.stop(SESSION_ID);
      },
    );
  });

  it('starts as the protected system user and provisions the key only over stdin', async () => {
    let child: FakeAgentProcess | undefined;
    const snapshots = fakeSnapshotStore();
    const host = createTelemetryAgentHost({
      engine: {
        attachProcess: async (request) => {
          child = new FakeAgentProcess(request);
          return child;
        },
      },
      snapshots,
      transport: {
        sendBatch: async () => {
          throw new Error('unexpected');
        },
        isReachable: async () => false,
      },
      credentials: async (sessionId) => ({
        sessionId,
        keyId: 'f'.repeat(64),
        privateKeyPkcs8Base64: 'private-key-der',
        heartbeatIntervalSec: 20,
        limits: { maxBatchBytes: 1_048_576, maxEventsPerBatch: 123, maxPayloadBytes: 262_144 },
      }),
    });

    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });

    expect(child?.request.user).toBe('1001:1000');
    expect(child?.request.command).toEqual(TELEMETRY_AGENT_COMMAND);
    expect(child?.request.command.join(' ')).not.toContain('private-key-der');
    expect(child?.writes[0]).toContain('private-key-der');
    expect(child?.writes[0]).toContain('"maxEventsPerBatch":123');
    expect(host.running).toBe(true);
    await host.stop(SESSION_ID);
    expect(host.running).toBe(false);
  });

  it('preserves up-to-date and unconfirmed push results across the typed control frame', async () => {
    let child: FakeAgentProcess | undefined;
    const host = createTelemetryAgentHost({
      engine: {
        attachProcess: async (request) => {
          child = new FakeAgentProcess(request);
          return child;
        },
      },
      snapshots: fakeSnapshotStore(),
      transport: {
        sendBatch: async () => {
          throw new Error('unexpected');
        },
        isReachable: async () => false,
      },
      credentials: async (sessionId) => ({
        sessionId,
        keyId: 'f'.repeat(64),
        privateKeyPkcs8Base64: 'private-key-der',
        heartbeatIntervalSec: 20,
      }),
    });
    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
    if (child === undefined) throw new Error('agent process did not start');
    child.pushResult = 'up-to-date';
    expect(await host.pushAttempt(SESSION_ID, 'main')).toBe('up-to-date');
    child.pushResult = 'unconfirmed';
    expect(await host.pushAttempt(SESSION_ID, 'main')).toBe('unconfirmed');
    await host.stop(SESSION_ID);
  });

  it('treats a malformed child push result as unconfirmed', async () => {
    let child: FakeAgentProcess | undefined;
    const host = createTelemetryAgentHost({
      engine: {
        attachProcess: async (request) => {
          child = new FakeAgentProcess(request);
          return child;
        },
      },
      snapshots: fakeSnapshotStore(),
      transport: {
        sendBatch: async () => {
          throw new Error('unexpected');
        },
        isReachable: async () => false,
      },
      credentials: async (sessionId) => ({
        sessionId,
        keyId: 'f'.repeat(64),
        privateKeyPkcs8Base64: 'private-key-der',
        heartbeatIntervalSec: 20,
      }),
    });
    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
    if (child === undefined) throw new Error('agent process did not start');
    child.pushResultOverride = 'accepted-without-receipt';

    expect(await host.pushAttempt(SESSION_ID, 'main', 'AUTO_PERIODIC')).toBe('unconfirmed');
    await host.stop(SESSION_ID);
  });

  describe('insertion capture consent', () => {
    async function bootstrapOf(
      consentVersion: string | undefined,
    ): Promise<Record<string, unknown>> {
      let child: FakeAgentProcess | undefined;
      const host = createTelemetryAgentHost({
        engine: {
          attachProcess: async (request) => {
            child = new FakeAgentProcess(request);
            return child;
          },
        },
        snapshots: fakeSnapshotStore(),
        transport: {
          sendBatch: async () => {
            throw new Error('unexpected');
          },
          isReachable: async () => false,
        },
        credentials: async (sessionId) => ({
          sessionId,
          keyId: 'f'.repeat(64),
          privateKeyPkcs8Base64: 'private-key-der',
          heartbeatIntervalSec: 20,
          ...(consentVersion === undefined ? {} : { consentVersion }),
        }),
      });
      await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
      const line = child?.writes.find((text) => text.includes('"t":"bootstrap"'));
      if (line === undefined) throw new Error('the agent was not bootstrapped');
      return JSON.parse(line) as Record<string, unknown>;
    }

    it('turns insertion capture on for a session that accepted consent 4 or later', async () => {
      expect((await bootstrapOf('4'))['captureInsertions']).toBe(true);
      expect((await bootstrapOf('5'))['captureInsertions']).toBe(true);
    });

    it('leaves it off for sessions paired under consent 2 or 3, or without a recorded version', async () => {
      expect((await bootstrapOf('3'))['captureInsertions']).toBe(false);
      expect((await bootstrapOf('2'))['captureInsertions']).toBe(false);
      expect((await bootstrapOf(undefined))['captureInsertions']).toBe(false);
    });
  });

  describe('push warnings', () => {
    async function startHost(clock: { now: number }) {
      let child: FakeAgentProcess | undefined;
      const warnings: string[] = [];
      const host = createTelemetryAgentHost({
        engine: {
          attachProcess: async (request) => {
            child = new FakeAgentProcess(request);
            return child;
          },
        },
        snapshots: fakeSnapshotStore(),
        transport: {
          sendBatch: async () => {
            throw new Error('unexpected');
          },
          isReachable: async () => false,
        },
        credentials: async (sessionId) => ({
          sessionId,
          keyId: 'f'.repeat(64),
          privateKeyPkcs8Base64: 'private-key-der',
          heartbeatIntervalSec: 20,
        }),
        onWarning: (warning) => warnings.push(warning),
        now: () => clock.now,
      });
      await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
      if (child === undefined) throw new Error('agent process did not start');
      return { host, child, warnings };
    }

    it('logs the reason the agent gives for an unconfirmed push', async () => {
      const { host, child, warnings } = await startHost({ now: 0 });
      child.pushResult = 'unconfirmed';
      child.pushStderr = 'push-attempt failed: EROFS: read-only file system';
      expect(await host.pushAttempt(SESSION_ID, 'main')).toBe('unconfirmed');
      expect(warnings).toEqual([
        'Git push did not complete: push-attempt failed: EROFS: read-only file system',
      ]);
      await host.stop(SESSION_ID);
    });

    it('does not warn when the push succeeded, whatever git printed on stderr', async () => {
      const { host, child, warnings } = await startHost({ now: 0 });
      child.pushResult = 'pushed';
      child.pushStderr = 'remote: some progress';
      expect(await host.pushAttempt(SESSION_ID, 'main')).toBe('pushed');
      expect(warnings).toEqual([]);
      await host.stop(SESSION_ID);
    });

    it('sanitizes control characters and whitespace and bounds the reason', async () => {
      expect(sanitizePushReason('a\u0000b\u001b[31m\r\n\tc \u007f d')).toBe('a b [31m c d');
      expect(sanitizePushReason('x'.repeat(500))).toHaveLength(200);
      const { host, child, warnings } = await startHost({ now: 0 });
      child.pushResult = 'unconfirmed';
      child.pushStderr = `fatal:\u001b[2K\n\n  broken ${'y'.repeat(400)}`;
      await host.pushAttempt(SESSION_ID, 'main');
      expect(warnings).toHaveLength(1);
      const [warning = ''] = warnings;
      expect(warning.startsWith('Git push did not complete: fatal: [2K broken yyy')).toBe(true);
      expect(warning.length).toBeLessThanOrEqual('Git push did not complete: '.length + 200);
      const codes = Array.from({ length: warning.length }, (_, i) => warning.charCodeAt(i));
      expect(codes.filter((code) => code < 0x20 || code === 0x7f)).toEqual([]);
      await host.stop(SESSION_ID);
    });

    it('throttles an identical reason to one warning per minute, per distinct reason', async () => {
      const clock = { now: 1_000 };
      const { host, child, warnings } = await startHost(clock);
      child.pushResult = 'unconfirmed';
      child.pushStderr = 'reason A';
      await host.pushAttempt(SESSION_ID, 'main');
      clock.now += 30_000;
      await host.pushAttempt(SESSION_ID, 'main');
      child.pushStderr = 'reason B';
      await host.pushAttempt(SESSION_ID, 'main');
      expect(warnings).toEqual([
        'Git push did not complete: reason A',
        'Git push did not complete: reason B',
      ]);
      clock.now += 31_000;
      child.pushStderr = 'reason A';
      await host.pushAttempt(SESSION_ID, 'main');
      expect(warnings).toHaveLength(3);
      await host.stop(SESSION_ID);
    });

    it('treats reasons that differ only by ids or numbers as one throttled reason', async () => {
      const { host, child, warnings } = await startHost({ now: 1_000 });
      child.pushResult = 'unconfirmed';
      for (const id of ['4f3a9c12', '88', 'deadbeef01']) {
        child.pushStderr = `fatal: snapshot ${id} failed`;
        await host.pushAttempt(SESSION_ID, 'main');
      }
      expect(warnings).toHaveLength(1);
      await host.stop(SESSION_ID);
    });

    it('bounds the throttle map: the oldest reason is evicted after 50 distinct ones', async () => {
      const { host, child, warnings } = await startHost({ now: 1_000 });
      child.pushResult = 'unconfirmed';
      // Letters only, so the digit normalization keeps every reason distinct.
      const reasons = Array.from({ length: 60 }, (_, i) => `reason ${'q'.repeat(i + 1)}`);
      for (const reason of reasons) {
        child.pushStderr = reason;
        await host.pushAttempt(SESSION_ID, 'main');
      }
      expect(warnings).toHaveLength(60);
      // Recent reason: still throttled. Oldest reason: evicted, so it warns again within the minute.
      child.pushStderr = reasons[59] ?? '';
      await host.pushAttempt(SESSION_ID, 'main');
      expect(warnings).toHaveLength(60);
      child.pushStderr = reasons[0] ?? '';
      await host.pushAttempt(SESSION_ID, 'main');
      expect(warnings).toHaveLength(61);
      await host.stop(SESSION_ID);
    });
  });

  describe('push request timeout', () => {
    it('is at least 180 s and exceeds the agent push timeout, even with a push queued before it', () => {
      expect(PUSH_REQUEST_TIMEOUT_MS).toBeGreaterThanOrEqual(180_000);
      expect(PUSH_REQUEST_TIMEOUT_MS).toBeGreaterThan(AGENT_PUSH_TIMEOUT_MS);
      expect(PUSH_REQUEST_TIMEOUT_MS).toBeGreaterThanOrEqual(2 * AGENT_PUSH_TIMEOUT_MS);
    });

    it('keeps a push request pending past the default 30 s and fails it at the push timeout', async () => {
      vi.useFakeTimers();
      try {
        let child: FakeAgentProcess | undefined;
        const host = createTelemetryAgentHost({
          engine: {
            attachProcess: async (request) => {
              child = new FakeAgentProcess(request);
              return child;
            },
          },
          snapshots: fakeSnapshotStore(),
          transport: {
            sendBatch: async () => {
              throw new Error('unexpected');
            },
            isReachable: async () => false,
          },
          credentials: async (sessionId) => ({
            sessionId,
            keyId: 'f'.repeat(64),
            privateKeyPkcs8Base64: 'private-key-der',
            heartbeatIntervalSec: 20,
          }),
        });
        await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
        if (child === undefined) throw new Error('agent process did not start');
        child.pushSilent = true;
        let settled: string | undefined;
        void host.pushAttempt(SESSION_ID, 'main').then((result) => (settled = result));
        await vi.advanceTimersByTimeAsync(31_000);
        expect(settled).toBeUndefined();
        await vi.advanceTimersByTimeAsync(PUSH_REQUEST_TIMEOUT_MS);
        expect(settled).toBe('unconfirmed');
      } finally {
        vi.useRealTimers();
      }
    });
  });

  it('places the environment report first in the protected agent capture chain', async () => {
    let child: FakeAgentProcess | undefined;
    const environmentReport = vi.fn(async () => ({
      type: 'ENV_REPORTED',
      source: 'APP' as const,
      payload: {
        appVersion: '1.0.0',
        os: 'Linux',
        dockerVersion: '27.1.0',
        ideImageDigest: `sha256:${'a'.repeat(64)}`,
        toolchainImageDigests: [`sha256:${'b'.repeat(64)}`],
        stackHash: 'c'.repeat(64),
      },
    }));
    const host = createTelemetryAgentHost({
      engine: {
        attachProcess: async (request) => {
          child = new FakeAgentProcess(request);
          return child;
        },
      },
      snapshots: fakeSnapshotStore(),
      transport: {
        sendBatch: async () => {
          throw new Error('unexpected');
        },
        isReachable: async () => false,
      },
      credentials: async (sessionId) => ({
        sessionId,
        keyId: 'f'.repeat(64),
        privateKeyPkcs8Base64: 'private-key-der',
        heartbeatIntervalSec: 20,
      }),
      environmentReport,
    });

    await host.start({
      sessionId: SESSION_ID,
      containerId: 'container-1',
      stack: loadExampleStack(),
      ideImageDigest: `sha256:${'a'.repeat(64)}`,
    });

    expect(environmentReport).toHaveBeenCalledOnce();
    expect(child?.writes[0]).toContain('"type":"ENV_REPORTED"');
    expect(child?.writes[0]).toContain('"source":"APP"');
    await host.stop(SESSION_ID);
  });

  it('persists agent snapshots and sends signed batches through the host transport', async () => {
    let child: FakeAgentProcess | undefined;
    const snapshots = fakeSnapshotStore();
    const sendBatch = vi.fn(async (batch: { readonly body: AssessmentBatch }) =>
      accepted(batch.body),
    );
    const host = createTelemetryAgentHost({
      engine: {
        attachProcess: async (request) => {
          child = new FakeAgentProcess(request);
          return child;
        },
      },
      snapshots,
      transport: { sendBatch, isReachable: async () => true },
      credentials: async (sessionId) => ({
        sessionId,
        keyId: 'f'.repeat(64),
        privateKeyPkcs8Base64: 'private-key-der',
        heartbeatIntervalSec: 20,
      }),
    });
    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
    const process = child;
    if (process === undefined) throw new Error('Agent process did not attach.');

    const snapshot: AgentSnapshot = {
      version: 1,
      sessionId: SESSION_ID,
      nextSeq: 1,
      lastClientHash: '0'.repeat(64),
      prevReceiptHash: '0'.repeat(64),
      pendingEvents: [],
    };
    process.emit({ t: 'snapshot', requestId: 'save-1', snapshot });
    process.emit({
      t: 'batch',
      requestId: 'batch-1',
      batch: {
        batchId: 'b2f65174-4a0a-4ce6-9f46-97a9b7f25101',
        sessionId: SESSION_ID,
        stream: 'CLIENT',
        firstSeq: 1,
        lastSeq: 1,
        events: [],
        prevReceiptHash: '0'.repeat(64),
        clientSentAt: '2026-10-04T12:30:45.123Z',
        keyId: 'f'.repeat(64),
        batchHash: '1'.repeat(64),
        signature: 'signature',
      } satisfies AssessmentBatch,
    });
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(snapshots.saved).toEqual([snapshot]);
    expect(sendBatch).toHaveBeenCalledOnce();
    expect(
      process.writes.some((line) => line.includes('batch-result') && line.includes('a'.repeat(64))),
    ).toBe(true);
    await host.stop(SESSION_ID);
  });

  it('drains a held host snapshot save before clear and ignores frames after agent exit', async () => {
    let child: FakeAgentProcess | undefined;
    let finishSave!: () => void;
    const saved = new Promise<void>((resolve) => {
      finishSave = resolve;
    });
    let durableSnapshot = false;
    const clear = vi.fn(async () => {
      durableSnapshot = false;
    });
    const snapshots: AgentSnapshotStore = {
      load: async () => undefined,
      save: async () => {
        await saved;
        durableSnapshot = true;
      },
      clear,
    };
    const host = createTelemetryAgentHost({
      engine: {
        attachProcess: async (request) => {
          child = new FakeAgentProcess(request);
          return child;
        },
      },
      snapshots,
      transport: {
        sendBatch: async () => {
          throw new Error('unexpected');
        },
        isReachable: async () => false,
      },
      credentials: async (sessionId) => ({
        sessionId,
        keyId: 'f'.repeat(64),
        privateKeyPkcs8Base64: 'private-key-der',
        heartbeatIntervalSec: 20,
      }),
    });
    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
    if (child === undefined) throw new Error('Agent process did not attach.');
    const snapshot: AgentSnapshot = {
      version: 1,
      sessionId: SESSION_ID,
      nextSeq: 1,
      lastClientHash: '0'.repeat(64),
      prevReceiptHash: '0'.repeat(64),
      pendingEvents: [],
    };
    child.emit({ t: 'snapshot', requestId: 'held-save', snapshot });
    await host.stop(SESSION_ID);
    const clearing = host.clear(SESSION_ID);
    await Promise.resolve();
    expect(clear).not.toHaveBeenCalled();
    finishSave();
    await clearing;
    expect(clear).toHaveBeenCalledOnce();
    expect(durableSnapshot).toBe(false);
    child.emit({ t: 'snapshot', requestId: 'late-save', snapshot });
    await Promise.resolve();
    expect(durableSnapshot).toBe(false);
  });

  it('maps Runner events to a source assigned by the host, not by the event payload', async () => {
    let child: FakeAgentProcess | undefined;
    const host = createTelemetryAgentHost({
      engine: {
        attachProcess: async (request) => {
          child = new FakeAgentProcess(request);
          return child;
        },
      },
      snapshots: fakeSnapshotStore(),
      transport: {
        sendBatch: async () => {
          throw new Error('unexpected');
        },
        isReachable: async () => false,
      },
      credentials: async (sessionId) => ({
        sessionId,
        keyId: 'f'.repeat(64),
        privateKeyPkcs8Base64: 'private-key-der',
        heartbeatIntervalSec: 20,
      }),
    });
    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
    const event: RunEvent = {
      type: 'RUN_STARTED',
      typeVersion: 1,
      payload: {
        runId: 'run-1',
        kind: 'BUILD',
        toolchainAlias: 'maven',
        imageDigest: `sha256:${'b'.repeat(64)}`,
        command: 'mvn test',
      },
    };
    await host.capture(SESSION_ID, event);
    const captureFrame = child?.writes
      .map((line) => JSON.parse(line) as { event?: { source?: string } })
      .find((frame) => frame.event !== undefined);

    expect(captureFrame?.event?.source).toBe('RUNNER');
    await host.stop(SESSION_ID);
  });

  describe('consent v6 (AI client events and launchedBy)', () => {
    async function runStartedPayload(consentVersion: string | undefined) {
      let child: FakeAgentProcess | undefined;
      const host = createTelemetryAgentHost({
        engine: {
          attachProcess: async (request) => {
            child = new FakeAgentProcess(request);
            return child;
          },
        },
        snapshots: fakeSnapshotStore(),
        transport: {
          sendBatch: async () => {
            throw new Error('unexpected');
          },
          isReachable: async () => false,
        },
        credentials: async (sessionId) => ({
          sessionId,
          keyId: 'f'.repeat(64),
          privateKeyPkcs8Base64: 'private-key-der',
          heartbeatIntervalSec: 20,
          ...(consentVersion === undefined ? {} : { consentVersion }),
        }),
      });
      await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
      const bootstrap = JSON.parse(
        child?.writes.find((text) => text.includes('"t":"bootstrap"')) ?? '{}',
      ) as Record<string, unknown>;
      await host.capture(SESSION_ID, {
        type: 'RUN_STARTED',
        typeVersion: 1,
        payload: {
          runId: 'run-1',
          kind: 'BUILD',
          toolchainAlias: 'maven',
          imageDigest: `sha256:${'b'.repeat(64)}`,
          command: 'mvn test',
          launchedBy: 'AGENT',
        },
      });
      const frame = child?.writes
        .map((line) => JSON.parse(line) as { event?: { payload?: Record<string, unknown> } })
        .find((candidate) => candidate.event !== undefined);
      await host.stop(SESSION_ID);
      return { bootstrap, payload: frame?.event?.payload };
    }

    it('turns the AI events and launchedBy on for consent 6 or later', async () => {
      const { bootstrap, payload } = await runStartedPayload('6');
      expect(bootstrap['captureAiEvents']).toBe(true);
      expect(payload?.['launchedBy']).toBe('AGENT');
    });

    it('records no AI event and drops launchedBy for consent 5 or older, legacy labels or no version', async () => {
      for (const version of ['5', '4', '2026-1', undefined]) {
        const { bootstrap, payload } = await runStartedPayload(version);
        expect(bootstrap['captureAiEvents'], String(version)).toBe(false);
        expect(payload).not.toHaveProperty('launchedBy');
      }
    });
  });

  it('captures app-originated markers through the protected host control channel', async () => {
    let child: FakeAgentProcess | undefined;
    const host = createTelemetryAgentHost({
      engine: {
        attachProcess: async (request) => {
          child = new FakeAgentProcess(request);
          return child;
        },
      },
      snapshots: fakeSnapshotStore(),
      transport: {
        sendBatch: async () => {
          throw new Error('unexpected');
        },
        isReachable: async () => false,
      },
      credentials: async (sessionId) => ({
        sessionId,
        keyId: 'f'.repeat(64),
        privateKeyPkcs8Base64: 'private-key-der',
        heartbeatIntervalSec: 20,
      }),
    });
    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });

    await host.captureCurrentInput({
      type: 'APP_FOCUS_GAINED',
      source: 'APP',
      payload: { observedAt: '2026-10-04T12:30:45.123Z' },
    });

    expect(
      child?.writes.some(
        (line) => line.includes('APP_FOCUS_GAINED') && line.includes('"source":"APP"'),
      ),
    ).toBe(true);
    await host.stop(SESSION_ID);
  });

  it.each([
    ['4', true],
    ['3', false],
  ] as const)(
    'gates workbench insertion capture at consent version %s',
    async (consentVersion, expected) => {
      let child: FakeAgentProcess | undefined;
      const host = createTelemetryAgentHost({
        engine: {
          attachProcess: async (request) => {
            child = new FakeAgentProcess(request);
            return child;
          },
        },
        snapshots: fakeSnapshotStore(),
        transport: {
          sendBatch: async () => {
            throw new Error('unexpected');
          },
          isReachable: async () => false,
        },
        credentials: async (sessionId) => ({
          sessionId,
          keyId: 'f'.repeat(64),
          privateKeyPkcs8Base64: 'private-key-der',
          heartbeatIntervalSec: 20,
          consentVersion,
        }),
      });
      await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
      await host.captureWorkbenchInsertion(SESSION_ID, {
        t: 'editor-insertion',
        file: 'src/App.java',
        text: 'x'.repeat(120),
        insertedChars: 120,
        insertedLines: 1,
      });
      const capture = child?.writes
        .map(
          (line) =>
            JSON.parse(line) as { event?: { type?: string; payload?: Record<string, unknown> } },
        )
        .find((frame) => frame.event?.type === 'EDITOR_INSERTION');
      expect(capture !== undefined).toBe(expected);
      if (expected) {
        expect(capture?.event?.payload).toMatchObject({
          path: 'src/App.java',
          insertedChars: 120,
          reason: 'NO_KEYBOARD_PASTE',
        });
        expect(capture?.event?.payload).not.toHaveProperty('content');
      }
      await host.stop(SESSION_ID);
    },
  );

  it('reports unexpected process exit and preserves the most recent buffer estimate', async () => {
    let child: FakeAgentProcess | undefined;
    const statuses: {
      state: string;
      queuedEvents: number;
      queuedBytes: number;
      capacityBytes: number;
    }[] = [];
    const warnings: string[] = [];
    const host = createTelemetryAgentHost({
      engine: {
        attachProcess: async (request) => {
          child = new FakeAgentProcess(request);
          return child;
        },
      },
      snapshots: fakeSnapshotStore(),
      transport: {
        sendBatch: async () => {
          throw new Error('unexpected');
        },
        isReachable: async () => false,
      },
      credentials: async (sessionId) => ({
        sessionId,
        keyId: 'f'.repeat(64),
        privateKeyPkcs8Base64: 'private-key-der',
        heartbeatIntervalSec: 20,
      }),
      onStatus: (status) => statuses.push(status),
      onWarning: (warning) => warnings.push(warning),
    });
    await host.start({ sessionId: SESSION_ID, containerId: 'container-1' });
    child?.emit({
      t: 'status',
      state: 'offline',
      queuedEvents: 5,
      queuedBytes: 2_048,
      capacityBytes: 60 * 1024 * 1024,
    });
    child?.exit();
    await child?.done;
    await Promise.resolve();

    expect(host.running).toBe(false);
    expect(statuses.at(-1)).toMatchObject({
      state: 'blocked',
      queuedEvents: 5,
      queuedBytes: 2_048,
    });
    expect(warnings).toContain(
      'The telemetry agent process stopped unexpectedly; buffered evidence remains protected.',
    );
  });
});
