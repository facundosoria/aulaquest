import type {
  BuildObservation,
  Result,
  RunKind,
  RunTermination,
  TestSummary,
  VmEnvelope,
  VmPortFrame,
  VmStream,
} from '@tpi/contracts';

export type {
  BuildObservation,
  Result,
  RunKind,
  RunTermination,
  TestSummary,
  VmEnvelope,
  VmPortFrame,
  VmStream,
};

// -------------------------------------------------------------------------------------------------
// Runner Stream Wire Protocol Types (Host <-> Guest)
// -------------------------------------------------------------------------------------------------

/** App to Bridge/Runner frames. */
export type HostFrame =
  | { readonly t: 'hello'; readonly v: number; readonly secret: string }
  | { readonly t: 'to'; readonly conn: number; readonly frame: ServerFrame }
  | { readonly t: 'close'; readonly conn: number }
  | { readonly t: 'shutdown' };

/** Bridge/Runner to App frames before HMAC signing. */
export type BridgeFrame =
  | { readonly t: 'ready' }
  | { readonly t: 'req'; readonly conn: number; readonly op: 'run'; readonly request: unknown }
  | { readonly t: 'req'; readonly conn: number; readonly op: 'tutor'; readonly request: unknown }
  | { readonly t: 'req'; readonly conn: number; readonly op: 'attach'; readonly runId: unknown }
  | { readonly t: 'to'; readonly conn: number; readonly frame: ServerFrame }
  | { readonly t: 'cancel'; readonly conn: number }
  | { readonly t: 'gone'; readonly conn: number };

/** Signed bridge frame with monotonic counter n and HMAC-SHA256 hex signature. */
export type SignedBridgeFrame = BridgeFrame & {
  readonly n: number;
  readonly mac: string;
};

/** Frames relayed to/from runner client (e.g. tpi-run or internal runner). */
export type ServerFrame =
  | {
      readonly t: 'accepted';
      readonly runId: string;
      readonly alias: string;
      readonly kind: string;
    }
  | { readonly t: 'out'; readonly stream: 'stdout' | 'stderr'; readonly data: string }
  | {
      readonly t: 'done';
      readonly runId: string;
      readonly exitCode: number | null;
      readonly terminatedBy: RunTermination;
      readonly durationMs: number;
      readonly message?: string | undefined;
    }
  | { readonly t: 'error'; readonly code: string; readonly message: string }
  | { readonly t: 'tutor-state'; readonly state: unknown }
  | ExecOutputFrame
  | ExecDoneFrame;

// -------------------------------------------------------------------------------------------------
// Terminal Exec Frames (Runner Stream)
// -------------------------------------------------------------------------------------------------

export type ExecTermination = 'EXIT' | 'SIGNAL' | 'TIMEOUT' | 'REJECTED';

export interface ExecRequestFrame {
  readonly t: 'exec';
  readonly line: string;
  /** Optional host correlation id; ordinary terminal requests leave this unset. */
  readonly execId?: string | undefined;
  readonly toolchain?: 'maven' | 'node' | undefined;
  /** The stack limits of the toolchain, used by a session server (node RUN with a declared port). */
  readonly limits?: ExecLimits | undefined;
}

export interface ExecLimits {
  readonly cpus: number;
  readonly memoryMb: number;
  readonly pids: number;
}

export interface ExecCancelFrame {
  readonly t: 'cancel';
  readonly execId: string;
}

export interface ExecOutputFrame {
  readonly t: 'exec-output';
  readonly execId: string;
  readonly stream: 'stdout' | 'stderr';
  readonly data: string;
}

export interface ExecDoneFrame {
  readonly t: 'exec-done';
  readonly execId: string;
  readonly exitCode: number | null;
  readonly terminatedBy: ExecTermination;
  readonly truncated: boolean;
  readonly reason?: string | undefined;
}

export type ExecFrame = ExecRequestFrame | ExecCancelFrame | ExecOutputFrame | ExecDoneFrame;

// -------------------------------------------------------------------------------------------------
// Job Execution Request & Outcome
// -------------------------------------------------------------------------------------------------

export interface JobRequest {
  readonly runId: string;
  readonly kind: RunKind;
  readonly alias?: string | undefined;
  readonly command?: string | undefined;
  readonly cwd?: string | undefined;
}

export interface JobOutcome {
  readonly runId: string;
  readonly exitCode: number;
  readonly durationMs: number;
  readonly stdout: readonly string[];
  readonly stderr: readonly string[];
  readonly ptyChunks: readonly string[];
  readonly testSummary?: TestSummary | undefined;
  readonly buildObservation?: BuildObservation | undefined;
}

// -------------------------------------------------------------------------------------------------
// Telemetry PTY Frames (Local Capture / Control Agent Ingress)
// -------------------------------------------------------------------------------------------------

/**
 * PTY command frame emitted at job execution start.
 * Ingested by the telemetry agent to produce PTY_COMMAND (source AGENT).
 */
export interface PtyCommandFrame {
  readonly t: 'pty-command';
  readonly requestId?: string | undefined;
  readonly command: string;
  readonly cwd: string;
  readonly startedAt: string;
}

/**
 * PTY output chunk frame emitted during job execution.
 * Ingested by the telemetry agent to produce PTY_OUTPUT (source AGENT).
 */
export interface PtyOutputFrame {
  readonly t: 'pty-output';
  readonly requestId?: string | undefined;
  readonly commandEventId: string;
  readonly chunk: string;
  readonly truncated: boolean;
  readonly final?: boolean | undefined;
}

export type PtyFrame = PtyCommandFrame | PtyOutputFrame;
