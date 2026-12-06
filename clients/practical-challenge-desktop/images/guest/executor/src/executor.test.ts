import { PassThrough } from 'node:stream';
import { describe, expect, it } from 'vitest';
import { z } from 'zod';
import type { PtyFrame, PtyOutputFrame, SignedBridgeFrame } from '@tpi/guest-protocol';
import {
  TpiExecutor,
  createMockProcessRunner,
  parseTestSummary,
  classifyBuildOutcome,
} from './index';

describe('TpiExecutor Maven Output and Summary Parser', () => {
  it('parses test counts from surefire stdout', () => {
    const lines = [
      '[INFO] Compiling 2 source files\n',
      '[INFO] Running utn.frc.tpi.AppTest\n',
      '[INFO] Tests run: 5, Failures: 1, Errors: 0, Skipped: 1, Time elapsed: 0.125 s\n',
    ];
    const summary = parseTestSummary(lines);
    expect(summary).toBeDefined();
    expect(summary?.passed).toBe(3); // 5 - 1 - 1 = 3
    expect(summary?.failed).toBe(1);
    expect(summary?.skipped).toBe(1);
  });

  it('classifies successful and failed build observations', () => {
    const successLines = [
      '[INFO] --- maven-compiler-plugin:3.13.0:compile (default-compile) ---\n',
      '[INFO] Compiling 1 source file\n',
      '[INFO] BUILD SUCCESS\n',
    ];
    const successObs = classifyBuildOutcome(successLines, 0);
    expect(successObs.outcome).toBe('SUCCESS');
    expect(successObs.lastGoal).toBe('compiler:compile');

    const failLines = [
      '[INFO] --- maven-compiler-plugin:3.13.0:compile (default-compile) ---\n',
      "[ERROR] /workspace/App.java:[10,5] ';' expected\n",
      '[INFO] BUILD FAILURE\n',
      '[ERROR] COMPILATION ERROR :\n',
    ];
    const failObs = classifyBuildOutcome(failLines, 1);
    expect(failObs.outcome).toBe('COMPILE_ERROR');

    const cancelledObs = classifyBuildOutcome(['[INFO] running...'], 130, true);
    expect(cancelledObs.outcome).toBe('CANCELLED');
  });
});

describe('TpiExecutor Job Execution & PTY Emission', () => {
  it('executes TEST job, emits pty-command and pty-output frames, and returns outcome', async () => {
    const ptyFrames: PtyFrame[] = [];
    const executor = new TpiExecutor({
      defaultCwd: '.',
      onPtyFrame: (f) => ptyFrames.push(f),
      processSpawner: createMockProcessRunner(() => ({
        stdoutChunks: [
          '[INFO] Compiling 2 source files\n',
          '[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0\n',
          '[INFO] BUILD SUCCESS\n',
        ],
        exitCode: 0,
        durationMs: 200,
      })),
    });

    const outcome = await executor.runJob({
      runId: 'job-test-1',
      kind: 'TEST',
      command: 'mvn test -B',
      cwd: '.',
    });

    expect(outcome.exitCode).toBe(0);
    expect(outcome.runId).toBe('job-test-1');
    expect(outcome.testSummary?.passed).toBe(2);
    expect(outcome.buildObservation?.outcome).toBe('SUCCESS');

    // Verify PTY frames
    expect(ptyFrames.length).toBeGreaterThanOrEqual(2);

    const cmdFrame = ptyFrames[0];
    expect(cmdFrame).toBeDefined();
    if (!cmdFrame) throw new Error('cmdFrame not found');
    expect(cmdFrame.t).toBe('pty-command');
    if (cmdFrame.t === 'pty-command') {
      expect(cmdFrame.command).toBe('mvn test -B');
      expect(cmdFrame.cwd).toBe('.');
      expect(cmdFrame.startedAt).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}/);
    }

    const outputFrames = ptyFrames.filter((f): f is PtyOutputFrame => f.t === 'pty-output');
    expect(outputFrames.length).toBeGreaterThan(0);

    const finalFrame = outputFrames[outputFrames.length - 1];
    expect(finalFrame).toBeDefined();
    if (!finalFrame) throw new Error('finalFrame not found');
    expect(finalFrame.final).toBe(true);
    expect(finalFrame.truncated).toBe(false);
  });

  it('cancels active job on cancelJob()', async () => {
    let cancelledObserved = false;
    const executor = new TpiExecutor({
      processSpawner: createMockProcessRunner(() => ({
        delayMs: 150,
      })),
    });

    const jobPromise = executor.runJob({
      runId: 'job-cancel-1',
      kind: 'BUILD',
      command: 'mvn compile',
    });

    setTimeout(() => {
      cancelledObserved = executor.cancelJob('job-cancel-1');
    }, 20);

    const outcome = await jobPromise;
    expect(cancelledObserved).toBe(true);
    expect(outcome.exitCode).toBe(130);
    expect(outcome.buildObservation?.outcome).toBe('CANCELLED');
  });

  it('rejects invalid job requests fail-closed', async () => {
    const executor = new TpiExecutor();
    await expect(
      executor.runJob({
        runId: 'bad-cwd',
        kind: 'TEST',
        cwd: '/etc/passwd',
      }),
    ).rejects.toThrow('cwd must be relative');

    await expect(
      executor.runJob({
        runId: 'bad-cmd',
        kind: 'TEST',
        command: '',
      }),
    ).rejects.toThrow('command must be a non-empty string');
  });
});

describe('TpiExecutor Runner Stream Protocol', () => {
  const secret = 'test-secret-at-least-16-chars';

  it('handles hello handshake with signed ready frame and monotonic sequence', () => {
    const bridgeFrames: SignedBridgeFrame[] = [];
    const executor = new TpiExecutor({
      secret,
      onBridgeFrame: (f) => bridgeFrames.push(f),
    });

    const helloLine = JSON.stringify({
      v: 1,
      s: 'runner',
      t: 'hello',
      v_num: 1,
      secret,
    });
    const resp = executor.processLine(helloLine);
    expect(resp).toBeDefined();
    if (!resp) throw new Error('resp not found');
    expect(resp.length).toBe(1);

    const firstResp = resp[0];
    expect(firstResp).toBeDefined();
    if (!firstResp) throw new Error('firstResp not found');

    const readyResponseSchema = z.object({
      s: z.string(),
      t: z.string(),
      n: z.number(),
      mac: z.string(),
    });
    const parsed = readyResponseSchema.parse(JSON.parse(firstResp) as unknown);
    expect(parsed.s).toBe('runner');
    expect(parsed.t).toBe('ready');
    expect(parsed.n).toBe(0);
    expect(parsed.mac).toBeDefined();

    expect(bridgeFrames.length).toBe(1);
    const firstBridgeFrame = bridgeFrames[0];
    expect(firstBridgeFrame).toBeDefined();
    if (!firstBridgeFrame) throw new Error('bridge frame not found');
    expect(firstBridgeFrame.n).toBe(0);
  });

  it('handles run request, emits accepted, streaming out, and done frames', async () => {
    const bridgeFrames: SignedBridgeFrame[] = [];
    const executor = new TpiExecutor({
      secret,
      onBridgeFrame: (f) => bridgeFrames.push(f),
      processSpawner: createMockProcessRunner(() => ({
        stdoutChunks: ['[INFO] Compiling...\n', '[INFO] BUILD SUCCESS\n'],
        exitCode: 0,
        delayMs: 10,
      })),
    });

    // 1. Hello
    executor.processLine(JSON.stringify({ v: 1, s: 'runner', t: 'hello', secret }));

    // 2. Run
    const runLine = JSON.stringify({
      v: 1,
      s: 'runner',
      t: 'to',
      conn: 42,
      frame: {
        t: 'run',
        runId: 'run-conn-42',
        kind: 'BUILD',
        command: 'mvn compile -B',
      },
    });

    const runResp = executor.processLine(runLine);
    expect(runResp).toBeDefined();
    if (!runResp) throw new Error('runResp not found');
    const firstRunResp = runResp[0];
    expect(firstRunResp).toBeDefined();
    if (!firstRunResp) throw new Error('firstRunResp not found');

    const acceptedResponseSchema = z.object({
      conn: z.number(),
      frame: z.object({
        t: z.string(),
      }),
    });
    const parsedAccepted = acceptedResponseSchema.parse(JSON.parse(firstRunResp) as unknown);
    expect(parsedAccepted.frame.t).toBe('accepted');
    expect(parsedAccepted.conn).toBe(42);

    // Wait for async execution
    await new Promise((r) => setTimeout(r, 60));

    // Check emitted bridge frames
    const frameTypes = bridgeFrames.map((f) => {
      const body = f as unknown as { t: string; frame?: { t: string } };
      return body.frame?.t ?? body.t;
    });
    expect(frameTypes).toContain('ready');
    expect(frameTypes).toContain('accepted');
    expect(frameTypes).toContain('out');
    expect(frameTypes).toContain('done');

    // Check monotonic sequence n
    for (let i = 0; i < bridgeFrames.length; i++) {
      const frame = bridgeFrames[i];
      expect(frame).toBeDefined();
      if (!frame) throw new Error(`bridge frame at index ${i} not found`);
      expect(frame.n).toBe(i);
    }
  });

  it('handles close message by emitting signed gone frame', () => {
    const executor = new TpiExecutor({ secret });
    executor.processLine(JSON.stringify({ v: 1, s: 'runner', t: 'hello', secret }));

    const closeLine = JSON.stringify({ v: 1, s: 'runner', t: 'close', conn: 7 });
    const resp = executor.processLine(closeLine);
    expect(resp).toBeDefined();
    if (!resp) throw new Error('resp not found');
    const firstCloseResp = resp[0];
    expect(firstCloseResp).toBeDefined();
    if (!firstCloseResp) throw new Error('firstCloseResp not found');

    const goneResponseSchema = z.object({
      t: z.string(),
      conn: z.number(),
      n: z.number(),
    });
    const parsed = goneResponseSchema.parse(JSON.parse(firstCloseResp) as unknown);
    expect(parsed.t).toBe('gone');
    expect(parsed.conn).toBe(7);
    expect(parsed.n).toBe(1);
  });

  it('fails closed on malformed json, unknown stream, or oversize frame', () => {
    const executor = new TpiExecutor();
    expect(executor.processLine('{ malformed json')).toBeUndefined();
    expect(executor.alive).toBe(false);

    const executor2 = new TpiExecutor();
    expect(
      executor2.processLine(JSON.stringify({ v: 1, s: 'unknown-stream', t: 'test' })),
    ).toBeUndefined();
    expect(executor2.alive).toBe(false);

    const executor3 = new TpiExecutor();
    const oversize = JSON.stringify({ v: 1, s: 'runner', t: 'test', pad: 'x'.repeat(600 * 1024) });
    expect(executor3.processLine(oversize)).toBeUndefined();
    expect(executor3.alive).toBe(false);
  });

  it('attaches to duplex stream and communicates bidirectionally', () => {
    const executor = new TpiExecutor({ secret });
    const duplex = new PassThrough();
    executor.attach(duplex);

    const received: string[] = [];
    duplex.on('data', (chunk: Buffer | string) => {
      received.push(typeof chunk === 'string' ? chunk : chunk.toString('utf8'));
    });

    duplex.write(JSON.stringify({ v: 1, s: 'sys', id: 's-1', t: 'hello', secret }) + '\n');
    expect(received.length).toBeGreaterThan(0);
    expect(received.join('')).toContain('hello-ack');

    duplex.emit('close');
    expect(executor.alive).toBe(false);
  });
});
