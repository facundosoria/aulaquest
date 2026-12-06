import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import canonicalize from 'canonicalize';
import { describe, expect, it } from 'vitest';
import { z } from 'zod';
import { FakeControlAgent } from '@tpi/fake-guest';
import type { PtyCommandFrame, PtyFrame, PtyOutputFrame } from '@tpi/guest-protocol';
import { TpiExecutor, createMockProcessRunner } from './index';

const fixturesDir = resolve(import.meta.dirname, '../../../../contracts/assessment/fixtures');

const fixtureSchema = z.object({
  name: z.string(),
  command: z.object({
    input: z.object({
      eventId: z.string(),
      sessionId: z.string(),
      seq: z.number(),
      clientTs: z.string(),
      type: z.string(),
      typeVersion: z.number(),
      payload: z.object({
        command: z.string(),
        cwd: z.string(),
        startedAt: z.string(),
      }),
      source: z.string(),
    }),
    expected: z.object({
      canonicalPayload: z.string(),
      payloadHash: z.string(),
      prevHash: z.string(),
      canonicalEvent: z.string(),
      eventHash: z.string(),
    }),
  }),
  output: z.object({
    input: z.object({
      eventId: z.string(),
      sessionId: z.string(),
      seq: z.number(),
      clientTs: z.string(),
      type: z.string(),
      typeVersion: z.number(),
      payload: z.object({
        commandEventId: z.string(),
        chunk: z.string(),
        truncated: z.boolean(),
      }),
      source: z.string(),
    }),
    expected: z.object({
      canonicalPayload: z.string(),
      payloadHash: z.string(),
      prevHash: z.string(),
      canonicalEvent: z.string(),
      eventHash: z.string(),
    }),
  }),
});

function sha256Hex(data: string): string {
  return createHash('sha256').update(data, 'utf8').digest('hex');
}

describe('TpiExecutor Contract Tests & Golden Fixtures (Stage 1 / E1)', () => {
  it('reproduces exact canonical payloads matching pty-execution-v1 golden fixture', async () => {
    const raw = readFileSync(resolve(fixturesDir, 'pty-execution-v1.json'), 'utf8');
    const fixture = fixtureSchema.parse(JSON.parse(raw) as unknown);

    const emittedPty: PtyFrame[] = [];

    // Configure executor to run the exact command from fixture with deterministic mock output
    const executor = new TpiExecutor({
      onPtyFrame: (f) => emittedPty.push(f),
      processSpawner: createMockProcessRunner(() => ({
        stdoutChunks: [fixture.output.input.payload.chunk],
        exitCode: 0,
        delayMs: 5,
      })),
    });

    const outcome = await executor.runJob({
      runId: 'fixture-run-1',
      kind: 'TEST',
      command: fixture.command.input.payload.command,
      cwd: fixture.command.input.payload.cwd,
    });

    expect(outcome.exitCode).toBe(0);
    expect(emittedPty.length).toBeGreaterThanOrEqual(2);

    // 1. Verify PTY_COMMAND structure and canonical hash
    const ptyCmd = emittedPty.find((f): f is PtyCommandFrame => f.t === 'pty-command');
    expect(ptyCmd).toBeDefined();
    if (!ptyCmd) throw new Error('pty-command not found');

    // Verify telemetry payload matches fixture fields exactly
    const cmdPayload = {
      command: ptyCmd.command,
      cwd: ptyCmd.cwd,
      startedAt: fixture.command.input.payload.startedAt, // normalize timestamp for deterministic comparison
    };

    const canonicalCmd = canonicalize(cmdPayload);
    expect(canonicalCmd).toBe(fixture.command.expected.canonicalPayload);
    expect(canonicalCmd).toBeDefined();
    if (canonicalCmd === undefined) throw new Error('canonicalCmd is undefined');
    expect(sha256Hex(canonicalCmd)).toBe(fixture.command.expected.payloadHash);

    // 2. Verify PTY_OUTPUT structure and canonical hash
    const ptyOut = emittedPty.find(
      (f): f is PtyOutputFrame => f.t === 'pty-output' && f.chunk.length > 0,
    );
    expect(ptyOut).toBeDefined();
    if (!ptyOut) throw new Error('pty-output not found');

    const outPayload = {
      chunk: ptyOut.chunk,
      commandEventId: fixture.command.input.eventId, // link to fixture command ID
      truncated: ptyOut.truncated,
    };

    const canonicalOut = canonicalize(outPayload);
    expect(canonicalOut).toBe(fixture.output.expected.canonicalPayload);
    expect(canonicalOut).toBeDefined();
    if (canonicalOut === undefined) throw new Error('canonicalOut is undefined');
    expect(sha256Hex(canonicalOut)).toBe(fixture.output.expected.payloadHash);
  });

  it('integrates seamlessly with FakeControlAgent capture pipeline', async () => {
    const controlAgent = new FakeControlAgent();
    controlAgent.handleFrame({ t: 'bootstrap', sessionId: 'sess-contract-test' });

    let commandEventId: string | undefined;

    const executor = new TpiExecutor({
      onPtyFrame: (frame) => {
        if (frame.t === 'pty-command') {
          commandEventId = 'test-cmd-uuid-12345';
          controlAgent.handleFrame({
            t: 'capture',
            event: {
              type: 'PTY_COMMAND',
              source: 'AGENT',
              payload: {
                command: frame.command,
                cwd: frame.cwd,
                startedAt: frame.startedAt,
              },
            },
          });
        } else if (frame.chunk.length > 0) {
          controlAgent.handleFrame({
            t: 'capture',
            event: {
              type: 'PTY_OUTPUT',
              source: 'AGENT',
              payload: {
                commandEventId: commandEventId ?? 'test-cmd-uuid-12345',
                chunk: frame.chunk,
                truncated: frame.truncated,
                ...(frame.final !== undefined ? { final: frame.final } : {}),
              },
            },
          });
        }
      },
      processSpawner: createMockProcessRunner(() => ({
        stdoutChunks: ['[INFO] Running tests...\n', '[INFO] BUILD SUCCESS\n'],
        exitCode: 0,
      })),
    });

    const outcome = await executor.runJob({
      runId: 'c-job-1',
      kind: 'TEST',
      command: 'mvn test -B',
    });

    expect(outcome.exitCode).toBe(0);

    // Verify events recorded by FakeControlAgent
    const captured = controlAgent.events;
    expect(captured.length).toBeGreaterThanOrEqual(2);

    const cmdEvent = captured.find((e: { type: string }) => e.type === 'PTY_COMMAND');
    expect(cmdEvent).toBeDefined();
    expect(cmdEvent?.source).toBe('AGENT');
    expect(cmdEvent?.payload['command']).toBe('mvn test -B');
    expect(cmdEvent?.payload['cwd']).toBe('.');

    const outEvent = captured.find((e: { type: string }) => e.type === 'PTY_OUTPUT');
    expect(outEvent).toBeDefined();
    expect(outEvent?.source).toBe('AGENT');
    expect(outEvent?.payload['commandEventId']).toBe('test-cmd-uuid-12345');
    expect(outEvent?.payload['truncated']).toBe(false);

    // Emits valid status and batch
    const status = controlAgent.emitStatus();
    expect(status['queuedEvents']).toBe(captured.length);
    const batch = controlAgent.emitBatch();
    expect(batch.sessionId).toBe('sess-contract-test');
    expect(batch.batchHash).toBeDefined();
  });

  it('guarantees telemetry field immutability and rejects unapproved fields', async () => {
    const emittedFrames: PtyFrame[] = [];
    const executor = new TpiExecutor({
      onPtyFrame: (f) => emittedFrames.push(f),
      processSpawner: createMockProcessRunner(() => ({
        stdoutChunks: ['OK\n'],
        exitCode: 0,
      })),
    });

    await executor.runJob({
      runId: 'field-check-1',
      kind: 'BUILD',
      command: 'mvn compile',
    });

    for (const frame of emittedFrames) {
      if (frame.t === 'pty-command') {
        const allowedKeys = ['t', 'command', 'cwd', 'startedAt', 'requestId'];
        const actualKeys = Object.keys(frame);
        for (const key of actualKeys) {
          expect(allowedKeys).toContain(key);
        }
      } else {
        const allowedKeys = ['t', 'commandEventId', 'chunk', 'truncated', 'final', 'requestId'];
        const actualKeys = Object.keys(frame);
        for (const key of actualKeys) {
          expect(allowedKeys).toContain(key);
        }
      }
    }
  });
});
