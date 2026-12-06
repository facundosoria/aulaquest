import type { VmFsEntry } from '@tpi/contracts';

export interface FakeGuestConfig {
  /** Per-boot or session secret used for HMAC verification and handshake. */
  readonly secret?: string | undefined;
  /** Initial workspace files. */
  readonly initialFiles?: Record<string, string> | undefined;
  /** Guest VM engine identifier reported in sys handshake. */
  readonly engine?: string | undefined;
  /** Guest VM engine version. */
  readonly version?: string | undefined;
  /** Optional HTTP status to expose as a clone error for taxonomy tests. */
  readonly cloneErrorStatus?: number | undefined;
}

export interface FakeJobRequest {
  readonly runId: string;
  readonly kind: 'BUILD' | 'RUN' | 'TEST';
  readonly alias?: string | undefined;
  readonly command?: string | undefined;
  readonly cwd?: string | undefined;
}

export interface FakeJobOutcome {
  readonly runId: string;
  readonly exitCode: number;
  readonly durationMs: number;
  readonly stdout: readonly string[];
  readonly stderr: readonly string[];
  readonly ptyChunks: readonly string[];
  readonly testSummary?:
    | {
        readonly passed: number;
        readonly failed: number;
        readonly skipped: number;
      }
    | undefined;
  readonly buildObservation?:
    | {
        readonly outcome: 'SUCCESS' | 'COMPILE_ERROR' | 'TEST_FAILED';
        readonly evidence: readonly string[];
      }
    | undefined;
}

export interface FakeFsStore {
  list(path: string): VmFsEntry[];
  read(path: string): { content: string; sizeBytes: number } | undefined;
  write(path: string, content: string): { ok: boolean; bytesWritten: number };
  rename(oldPath: string, newPath: string): boolean;
  delete(path: string, recursive?: boolean): boolean;
  stat(path: string): VmFsEntry | undefined;
}
