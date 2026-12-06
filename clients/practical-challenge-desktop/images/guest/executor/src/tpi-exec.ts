import { randomUUID } from 'node:crypto';
import type { Duplex } from 'node:stream';
import type { VmEnvelope } from '@tpi/contracts';
import {
  MAX_PTY_CHUNK_BYTES,
  MAX_VM_FRAME_BYTES,
  createLineSplitter,
  parseJsonLine,
  serializeJsonLine,
  signBridgeFrame,
  utf8ByteLength,
  validateCommand,
  validateCwd,
  validateEnvelope,
  validateJobRequest,
  type BridgeFrame,
  type JobRequest,
  type JobOutcome,
  type PtyCommandFrame,
  type PtyFrame,
  type PtyOutputFrame,
  type SignedBridgeFrame,
} from '@tpi/guest-protocol';

import { classifyBuildOutcome, parseTestSummary } from './maven-parser';
import {
  createSpawnProcessRunner,
  type ProcessExecution,
  type ProcessSpawner,
} from './process-runner';

export interface TpiExecutorConfig {
  /** Per-boot or session HMAC secret handed in hello. */
  readonly secret?: string | undefined;
  /** Default workspace root inside the guest, defaults to '.'. */
  readonly defaultCwd?: string | undefined;
  /** Hook called whenever a pty-command or pty-output frame is emitted. */
  readonly onPtyFrame?: ((frame: PtyFrame) => void) | undefined;
  /** Hook called whenever a signed bridge frame is emitted. */
  readonly onBridgeFrame?: ((signedFrame: SignedBridgeFrame) => void) | undefined;
  /** Process spawner implementation. Defaults to child_process.spawn. */
  readonly processSpawner?: ProcessSpawner | undefined;
  /** Maximum chunk size for PTY emissions (default 128 KiB). */
  readonly maxChunkBytes?: number | undefined;
}

interface InFlightJob {
  readonly execution: ProcessExecution;
  readonly conn?: number | undefined;
  cancelled: boolean;
}

export class TpiExecutor {
  private secret: string;
  private bridgeN: number = 0;
  private isAlive: boolean = true;
  private readonly defaultCwd: string;
  private readonly onPtyFrame?: ((frame: PtyFrame) => void) | undefined;
  private readonly onBridgeFrame?: ((signedFrame: SignedBridgeFrame) => void) | undefined;
  private readonly processSpawner: ProcessSpawner;
  private readonly maxChunkBytes: number;
  private readonly inFlightJobs = new Map<string, InFlightJob>();
  private stream?: Duplex | undefined;

  constructor(config: TpiExecutorConfig = {}) {
    this.secret = config.secret ?? 'default-tpi-exec-secret-123456';
    this.defaultCwd = config.defaultCwd ?? '.';
    this.onPtyFrame = config.onPtyFrame;
    this.onBridgeFrame = config.onBridgeFrame;
    this.processSpawner = config.processSpawner ?? createSpawnProcessRunner();
    this.maxChunkBytes = config.maxChunkBytes ?? MAX_PTY_CHUNK_BYTES;
  }

  get alive(): boolean {
    return this.isAlive;
  }

  get sequence(): number {
    return this.bridgeN;
  }

  get activeJobCount(): number {
    return this.inFlightJobs.size;
  }

  /**
   * Executes a job (BUILD, TEST, or RUN) according to the protocol.
   * Emits pty-command before execution, streams pty-output and runner out frames,
   * classifies build results, and returns the JobOutcome.
   */
  async runJob(request: JobRequest, conn?: number): Promise<JobOutcome> {
    const validatedReq = validateJobRequest(request);
    if (!validatedReq.ok) {
      throw new Error(`Invalid JobRequest: ${validatedReq.error}`);
    }

    const { runId, kind } = validatedReq.value;
    const cwd = validatedReq.value.cwd ?? this.defaultCwd;
    const validatedCwd = validateCwd(cwd);
    if (!validatedCwd.ok) {
      throw new Error(`Invalid cwd: ${validatedCwd.error}`);
    }

    const defaultCmd =
      kind === 'TEST' ? 'mvn test -B' : kind === 'BUILD' ? 'mvn compile -B' : 'mvn exec:java';
    const rawCmd = validatedReq.value.command ?? defaultCmd;
    const validatedCmd = validateCommand(rawCmd);
    if (!validatedCmd.ok) {
      throw new Error(`Invalid command: ${validatedCmd.error}`);
    }
    const command = validatedCmd.value;

    const commandEventId = randomUUID();
    const startedAt = new Date().toISOString();

    // 1. Emit PTY command frame
    const ptyCommand: PtyCommandFrame = {
      t: 'pty-command',
      command,
      cwd: validatedCwd.value,
      startedAt,
    };
    this.onPtyFrame?.(ptyCommand);

    // Parse command argv
    const [execBin = 'mvn', ...args] = command.split(/\s+/);

    // 2. Spawn process
    const execution = this.processSpawner(execBin, args, {
      cwd: validatedCwd.value,
      runId,
    });

    const inFlight: InFlightJob = {
      execution,
      conn,
      cancelled: false,
    };
    this.inFlightJobs.set(runId, inFlight);

    const stdoutChunks: string[] = [];
    const stderrChunks: string[] = [];
    const ptyChunks: string[] = [];

    execution.onStdout((chunk) => {
      stdoutChunks.push(chunk);
      this.handleProcessOutput(commandEventId, chunk, false, conn, 'stdout', ptyChunks);
    });

    execution.onStderr((chunk) => {
      stderrChunks.push(chunk);
      this.handleProcessOutput(commandEventId, chunk, false, conn, 'stderr', ptyChunks);
    });

    try {
      const res = await execution.completion;
      const wasCancelled = inFlight.cancelled || res.terminatedBy === 'CANCELLED';

      // 3. Emit final PTY output frame
      const finalPty: PtyOutputFrame = {
        t: 'pty-output',
        commandEventId,
        chunk: '',
        truncated: false,
        final: true,
      };
      this.onPtyFrame?.(finalPty);

      this.inFlightJobs.delete(runId);

      const allOutputLines = [...stdoutChunks, ...stderrChunks];
      const testSummary =
        kind === 'TEST'
          ? (parseTestSummary(allOutputLines) ?? {
              passed: wasCancelled ? 0 : res.exitCode === 0 ? 1 : 0,
              failed: res.exitCode === 0 ? 0 : 1,
              skipped: 0,
            })
          : undefined;

      const buildObservation = classifyBuildOutcome(allOutputLines, res.exitCode, wasCancelled);

      const outcome: JobOutcome = {
        runId,
        exitCode: wasCancelled ? 130 : res.exitCode,
        durationMs: res.durationMs,
        stdout: stdoutChunks,
        stderr: stderrChunks,
        ptyChunks,
        testSummary,
        buildObservation,
      };

      // If connected to runner stream conn, emit signed done frame
      if (conn !== undefined) {
        this.emitSignedBridgeFrame({
          t: 'to',
          conn,
          frame: {
            t: 'done',
            runId,
            exitCode: outcome.exitCode,
            terminatedBy: wasCancelled ? 'CANCELLED' : res.terminatedBy,
            durationMs: outcome.durationMs,
          },
        });
      }

      return outcome;
    } catch (err) {
      this.inFlightJobs.delete(runId);
      throw err;
    }
  }

  /** Cancels an active in-flight job by runId. */
  cancelJob(runId: string): boolean {
    const job = this.inFlightJobs.get(runId);
    if (!job) return false;
    job.cancelled = true;
    job.execution.cancel();
    return true;
  }

  /** Attaches to a Duplex stream (vsock or socket). */
  attach(duplex: Duplex): void {
    this.stream = duplex;
    duplex.setEncoding('utf8');

    const splitter = createLineSplitter(
      (line: string) => {
        const responses = this.processLine(line);
        if (responses && this.stream && !this.stream.destroyed) {
          for (const resp of responses) {
            this.stream.write(resp);
          }
        }
      },
      () => {
        // Frame exceeded MAX_VM_FRAME_BYTES: fail-closed drop
        this.close();
      },
      MAX_VM_FRAME_BYTES,
    );

    duplex.on('data', (chunk: string | Buffer) => {
      const text = typeof chunk === 'string' ? chunk : chunk.toString('utf8');
      splitter.push(text);
    });

    duplex.on('close', () => {
      this.isAlive = false;
    });

    duplex.on('error', () => {
      this.close();
    });
  }

  /**
   * Processes a single raw protocol line.
   * Returns serialized response lines, or undefined on fail-closed drop.
   */
  processLine(line: string): string[] | undefined {
    if (!this.isAlive) return undefined;

    if (utf8ByteLength(line) > MAX_VM_FRAME_BYTES) {
      this.close();
      return undefined;
    }

    const parsed = parseJsonLine<Record<string, unknown>>(line);
    if (!parsed.ok) {
      this.close();
      return undefined;
    }

    const envRes = validateEnvelope(parsed.value);
    if (!envRes.ok) {
      this.close();
      return undefined;
    }

    const env = envRes.value;
    const outEnvelopes: VmEnvelope[] = [];

    if (env.s === 'runner') {
      this.handleRunnerStream(env, outEnvelopes);
    } else if (env.s === 'sys') {
      this.handleSysStream(env, outEnvelopes);
    } else {
      // Stream not handled by executor
    }

    const serialized: string[] = [];
    for (const out of outEnvelopes) {
      const res = serializeJsonLine(out);
      if (res.ok) {
        serialized.push(res.value);
      }
    }
    return serialized;
  }

  /** Emits a signed bridge frame on the runner stream. */
  emitSignedBridgeFrame(frame: BridgeFrame): SignedBridgeFrame {
    const n = this.bridgeN;
    this.bridgeN += 1;
    const signed = signBridgeFrame(this.secret, n, frame);
    this.onBridgeFrame?.(signed);

    if (this.stream && !this.stream.destroyed) {
      const env: VmEnvelope = {
        v: 1,
        s: 'runner',
        ...signed,
      };
      const ser = serializeJsonLine(env);
      if (ser.ok) {
        this.stream.write(ser.value);
      }
    }
    return signed;
  }

  private handleProcessOutput(
    commandEventId: string,
    chunk: string,
    final: boolean,
    conn: number | undefined,
    streamName: 'stdout' | 'stderr',
    accumulator: string[],
  ): void {
    // Break large chunk into bounds <= maxChunkBytes
    let remaining = chunk;
    while (remaining.length > 0) {
      const slice = remaining.slice(0, this.maxChunkBytes);
      remaining = remaining.slice(this.maxChunkBytes);
      accumulator.push(slice);

      const ptyOut: PtyOutputFrame = {
        t: 'pty-output',
        commandEventId,
        chunk: slice,
        truncated: false,
        ...(final && remaining.length === 0 ? { final: true } : {}),
      };
      this.onPtyFrame?.(ptyOut);

      if (conn !== undefined) {
        this.emitSignedBridgeFrame({
          t: 'to',
          conn,
          frame: { t: 'out', stream: streamName, data: slice },
        });
      }
    }
  }

  private handleRunnerStream(env: VmEnvelope, out: VmEnvelope[]): void {
    const t = env['t'];

    if (t === 'hello') {
      if (typeof env['secret'] === 'string' && env['secret'].length >= 16) {
        this.secret = env['secret'];
      }
      this.bridgeN = 0;
      const signedReady = this.emitSignedBridgeFrame({ t: 'ready' });
      out.push({
        v: 1,
        s: 'runner',
        ...signedReady,
      });
    } else if (t === 'to') {
      const conn = typeof env['conn'] === 'number' ? env['conn'] : 1;
      const frame = env['frame'] as Record<string, unknown> | undefined;
      const op = frame?.['t'];

      if (op === 'run') {
        const runId =
          typeof frame?.['runId'] === 'string' ? frame['runId'] : `run-${randomUUID().slice(0, 8)}`;
        const rawKind = frame?.['kind'];
        const kind =
          rawKind === 'BUILD' || rawKind === 'RUN' || rawKind === 'TEST' ? rawKind : 'TEST';
        const command = typeof frame?.['command'] === 'string' ? frame['command'] : undefined;
        const cwd = typeof frame?.['cwd'] === 'string' ? frame['cwd'] : undefined;

        // 1. Send signed accepted frame
        const acceptedSigned = this.emitSignedBridgeFrame({
          t: 'to',
          conn,
          frame: { t: 'accepted', runId, alias: 'maven', kind },
        });
        out.push({
          v: 1,
          s: 'runner',
          ...acceptedSigned,
        });

        // 2. Trigger asynchronous job execution
        void this.runJob({ runId, kind, command, cwd }, conn);
      }
    } else if (t === 'cancel') {
      const conn = typeof env['conn'] === 'number' ? env['conn'] : undefined;
      for (const [runId, job] of this.inFlightJobs.entries()) {
        if (job.conn === conn) {
          this.cancelJob(runId);
        }
      }
    } else if (t === 'close') {
      const conn = typeof env['conn'] === 'number' ? env['conn'] : 1;
      const goneSigned = this.emitSignedBridgeFrame({ t: 'gone', conn });
      out.push({
        v: 1,
        s: 'runner',
        ...goneSigned,
      });
    } else if (t === 'shutdown') {
      this.close();
    }
  }

  private handleSysStream(env: VmEnvelope, out: VmEnvelope[]): void {
    if (env.t === 'hello') {
      if (typeof env['secret'] === 'string' && env['secret'].length >= 16) {
        this.secret = env['secret'];
      }
      out.push({
        v: 1,
        s: 'sys',
        id: env.id,
        t: 'hello-ack',
        ok: true,
        version: 1,
        guestEngine: 'tpi-exec',
      });
    } else if (env.t === 'shutdown') {
      out.push({
        v: 1,
        s: 'sys',
        id: env.id,
        t: 'shutdown-ack',
        ok: true,
      });
      this.close();
    }
  }

  close(): void {
    if (!this.isAlive) return;
    this.isAlive = false;
    for (const job of this.inFlightJobs.values()) {
      job.execution.cancel();
    }
    this.inFlightJobs.clear();
    this.stream?.end();
  }
}
