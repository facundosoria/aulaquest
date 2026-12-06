import { spawn, type ChildProcess } from 'node:child_process';
import type { RunTermination } from '@tpi/contracts';
import type { JobRequest } from '@tpi/guest-protocol';

export interface ProcessExecution {
  cancel(): void;
  readonly completion: Promise<{
    exitCode: number;
    durationMs: number;
    terminatedBy: RunTermination;
    stdoutChunks: string[];
    stderrChunks: string[];
  }>;
  onStdout(handler: (chunk: string) => void): void;
  onStderr(handler: (chunk: string) => void): void;
}

export type ProcessSpawner = (
  command: string,
  args: string[],
  options: {
    cwd: string;
    env?: Record<string, string> | undefined;
    timeoutMs?: number | undefined;
    runId: string;
  },
) => ProcessExecution;

/**
 * Creates a real process runner backed by child_process.spawn.
 */
export function createSpawnProcessRunner(): ProcessSpawner {
  return (command, args, options): ProcessExecution => {
    const startedAt = Date.now();
    let cancelled = false;
    let timedOut = false;
    let timer: NodeJS.Timeout | undefined;

    const stdoutHandlers: Array<(chunk: string) => void> = [];
    const stderrHandlers: Array<(chunk: string) => void> = [];
    const stdoutChunks: string[] = [];
    const stderrChunks: string[] = [];

    let child: ChildProcess | undefined;

    const completion = new Promise<{
      exitCode: number;
      durationMs: number;
      terminatedBy: RunTermination;
      stdoutChunks: string[];
      stderrChunks: string[];
    }>((resolve) => {
      try {
        child = spawn(command, args, {
          cwd: options.cwd,
          env: options.env ? { ...process.env, ...options.env } : process.env,
          stdio: ['ignore', 'pipe', 'pipe'],
        });

        if (options.timeoutMs !== undefined && options.timeoutMs > 0) {
          timer = setTimeout(() => {
            timedOut = true;
            child?.kill('SIGTERM');
          }, options.timeoutMs);
        }

        child.stdout?.setEncoding('utf8');
        child.stdout?.on('data', (text: string) => {
          stdoutChunks.push(text);
          for (const handler of stdoutHandlers) handler(text);
        });

        child.stderr?.setEncoding('utf8');
        child.stderr?.on('data', (text: string) => {
          stderrChunks.push(text);
          for (const handler of stderrHandlers) handler(text);
        });

        child.on('error', (err) => {
          clearTimeout(timer);
          const durationMs = Date.now() - startedAt;
          const msg = `[ERROR] Process spawn failed: ${err.message}\n`;
          stderrChunks.push(msg);
          resolve({
            exitCode: 125,
            durationMs,
            terminatedBy: 'DAEMON_ERROR',
            stdoutChunks,
            stderrChunks,
          });
        });

        child.on('close', (code) => {
          clearTimeout(timer);
          const durationMs = Date.now() - startedAt;
          let terminatedBy: RunTermination = 'EXIT';
          let finalExitCode = code ?? 0;

          if (cancelled) {
            terminatedBy = 'CANCELLED';
            finalExitCode = 130;
          } else if (timedOut) {
            terminatedBy = 'TIMEOUT';
            finalExitCode = 124;
          }

          resolve({
            exitCode: finalExitCode,
            durationMs,
            terminatedBy,
            stdoutChunks,
            stderrChunks,
          });
        });
      } catch (e) {
        clearTimeout(timer);
        const durationMs = Date.now() - startedAt;
        const msg = `[ERROR] Failed to start process: ${e instanceof Error ? e.message : String(e)}\n`;
        stderrChunks.push(msg);
        resolve({
          exitCode: 125,
          durationMs,
          terminatedBy: 'DAEMON_ERROR',
          stdoutChunks,
          stderrChunks,
        });
      }
    });

    return {
      cancel() {
        if (cancelled) return;
        cancelled = true;
        child?.kill('SIGTERM');
        setTimeout(() => {
          if (!child?.killed) child?.kill('SIGKILL');
        }, 2000).unref();
      },
      completion,
      onStdout(handler) {
        stdoutHandlers.push(handler);
      },
      onStderr(handler) {
        stderrHandlers.push(handler);
      },
    };
  };
}

export interface DeterministicMockConfig {
  stdoutChunks?: string[] | undefined;
  stderrChunks?: string[] | undefined;
  exitCode?: number | undefined;
  durationMs?: number | undefined;
  delayMs?: number | undefined;
}

/**
 * Creates a deterministic mock process spawner for tests and simulation.
 */
export function createMockProcessRunner(
  behavior?: (request: JobRequest) => DeterministicMockConfig,
): ProcessSpawner {
  return (_command, _args, options): ProcessExecution => {
    let cancelled = false;
    const stdoutHandlers: Array<(chunk: string) => void> = [];
    const stderrHandlers: Array<(chunk: string) => void> = [];

    const req: JobRequest = {
      runId: options.runId,
      kind: 'TEST',
      cwd: options.cwd,
      command: `${_command} ${_args.join(' ')}`.trim(),
    };

    const config = behavior?.(req) ?? {};
    const stdoutChunks = config.stdoutChunks ?? [
      '[INFO] Scanning for projects...\n',
      '[INFO] Compiling 2 source files with javac\n',
      '[INFO] Running utn.frc.tpi.AppTest\n',
      '[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.125 s\n',
      '[INFO] BUILD SUCCESS\n',
    ];
    const stderrChunks = config.stderrChunks ?? [];
    const durationMs = config.durationMs ?? 150;
    const exitCode = config.exitCode ?? 0;

    const completion = new Promise<{
      exitCode: number;
      durationMs: number;
      terminatedBy: RunTermination;
      stdoutChunks: string[];
      stderrChunks: string[];
    }>((resolve) => {
      setTimeout(() => {
        if (!cancelled) {
          for (const chunk of stdoutChunks) {
            for (const h of stdoutHandlers) h(chunk);
          }
          for (const chunk of stderrChunks) {
            for (const h of stderrHandlers) h(chunk);
          }
        }
        resolve({
          exitCode: cancelled ? 130 : exitCode,
          durationMs,
          terminatedBy: cancelled ? 'CANCELLED' : 'EXIT',
          stdoutChunks: cancelled ? [] : stdoutChunks,
          stderrChunks: cancelled ? [] : stderrChunks,
        });
      }, config.delayMs ?? 10);
    });

    return {
      cancel() {
        cancelled = true;
      },
      completion,
      onStdout(handler) {
        stdoutHandlers.push(handler);
      },
      onStderr(handler) {
        stderrHandlers.push(handler);
      },
    };
  };
}
