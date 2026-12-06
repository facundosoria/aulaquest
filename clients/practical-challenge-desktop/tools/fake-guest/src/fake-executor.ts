import { randomUUID } from 'node:crypto';
import type { FakeJobOutcome, FakeJobRequest } from './types';

export interface PtyFrameEmission {
  readonly t: 'pty-command' | 'pty-output';
  readonly [key: string]: unknown;
}

export class FakeExecutor {
  private inFlightRuns = new Map<string, { cancelled: boolean }>();

  constructor(private readonly onPtyFrame?: (frame: PtyFrameEmission) => void) {}

  runJob(request: FakeJobRequest): FakeJobOutcome {
    const runId = request.runId;
    const kind = request.kind;
    const command = request.command ?? (kind === 'TEST' ? 'mvn test -B' : 'mvn compile -B');
    const cwd = request.cwd ?? '.';
    const commandEventId = randomUUID();
    const startedAt = new Date().toISOString();

    this.inFlightRuns.set(runId, { cancelled: false });

    // 1. Emit pty-command
    const ptyCommand: PtyFrameEmission = {
      t: 'pty-command',
      command,
      cwd,
      startedAt,
    };
    this.onPtyFrame?.(ptyCommand);

    // 2. Build deterministic stdout chunks based on command
    const chunks: string[] = [];
    if (kind === 'TEST') {
      chunks.push('[INFO] Scanning for projects...\n');
      chunks.push(
        '[INFO] --------------------------------[ jar ]---------------------------------\n',
      );
      chunks.push(
        '[INFO] --- maven-compiler-plugin:3.13.0:testCompile (default-testCompile) ---\n',
      );
      chunks.push('[INFO] Compiling 2 source files with javac\n');
      chunks.push('[INFO] --- maven-surefire-plugin:3.2.5:test (default-test) ---\n');
      chunks.push('[INFO] Running utn.frc.tpi.AppTest\n');
      chunks.push(
        '[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.125 s\n',
      );
      chunks.push(
        '[INFO] ------------------------------------------------------------------------\n',
      );
      chunks.push('[INFO] BUILD SUCCESS\n');
    } else {
      chunks.push('[INFO] Scanning for projects...\n');
      chunks.push('[INFO] --- maven-compiler-plugin:3.13.0:compile (default-compile) ---\n');
      chunks.push('[INFO] Compiling 1 source file with javac\n');
      chunks.push('[INFO] BUILD SUCCESS\n');
    }

    // 3. Emit pty-output chunks
    for (let i = 0; i < chunks.length; i++) {
      const chunk = chunks[i] ?? '';
      const isFinal = i === chunks.length - 1;
      this.onPtyFrame?.({
        t: 'pty-output',
        commandEventId,
        chunk,
        truncated: false,
        ...(isFinal ? { final: true } : {}),
      });
    }

    const state = this.inFlightRuns.get(runId);
    const wasCancelled = state?.cancelled ?? false;
    this.inFlightRuns.delete(runId);

    return {
      runId,
      exitCode: wasCancelled ? 130 : 0,
      durationMs: 450,
      stdout: chunks,
      stderr: [],
      ptyChunks: chunks,
      testSummary:
        kind === 'TEST'
          ? {
              passed: wasCancelled ? 0 : 2,
              failed: 0,
              skipped: 0,
            }
          : undefined,
      buildObservation: {
        outcome: wasCancelled ? 'COMPILE_ERROR' : 'SUCCESS',
        evidence: [chunks[chunks.length - 1] ?? ''],
      },
    };
  }

  cancelJob(runId: string): boolean {
    const run = this.inFlightRuns.get(runId);
    if (!run) return false;
    run.cancelled = true;
    return true;
  }
}

export interface FakeNodeOutcome {
  readonly stdout: readonly string[];
  readonly stderr: readonly string[];
  readonly exitCode: number | null;
  /** Set when the guest refuses the line before it starts (C5: install with a spec). */
  readonly rejection?: string;
}

/**
 * Deterministic output of the node toolchain (C5): `npm run build`, `npm test` (vitest summary),
 * `npm start`, `npm ci` and `npm install <spec>` (through the egress relay, C6).
 */
export function runFakeNodeJob(
  subcommand: string | undefined,
  spec: string | undefined,
): FakeNodeOutcome {
  switch (subcommand) {
    case 'build':
      return {
        stdout: [
          '\n> app@1.0.0 build\n> vite build\n',
          'vite v5.4.0 building for production...\n',
          '✓ built in 120ms\n',
        ],
        stderr: [],
        exitCode: 0,
      };
    case 'test':
      return {
        stdout: [
          '\n RUN  v2.1.0 /workspace\n',
          ' ✓ src/App.test.ts (2 tests) 4ms\n',
          '\n Test Files  1 passed (1)\n',
          '      Tests  2 passed (2)\n',
        ],
        stderr: [],
        exitCode: 0,
      };
    case 'run':
      return {
        stdout: ['\n> app@1.0.0 start\n> vite\n', '  VITE ready at http://127.0.0.1:5173/\n'],
        stderr: [],
        exitCode: 0,
      };
    case 'install':
      // A spec installs through the egress relay (C6); the fake answers what the relay would.
      if (spec !== undefined) {
        return { stdout: [`added ${spec} in 1s\n`], stderr: [], exitCode: 0 };
      }
      return { stdout: ['added 12 packages in 2s\n'], stderr: [], exitCode: 0 };
    default:
      return { stdout: [], stderr: [], exitCode: null, rejection: 'argumento-invalido' };
  }
}
