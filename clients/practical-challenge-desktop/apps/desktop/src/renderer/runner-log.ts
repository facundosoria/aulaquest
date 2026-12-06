import type { EgressBlockedPayload } from '@tpi/contracts';
import type { RunSummary } from '@tpi/core';
import { t, type MessageKey } from './i18n';

export type RunTone = 'busy' | 'ok' | 'fail' | 'neutral';

export interface RunRow {
  readonly id: string;
  readonly toolchain: string;
  readonly kind: string;
  readonly command: string;
  readonly status: string;
  readonly exitCode: string;
  readonly duration: string;
  readonly terminatedBy: string;
  readonly tone: RunTone;
}

const STATUS_KEYS = {
  starting: 'runner.status.starting',
  running: 'runner.status.running',
  finished: 'runner.status.finished',
} as const satisfies Record<string, MessageKey>;

const ENDED_BY_KEYS = {
  EXIT: 'runner.ended.EXIT',
  TIMEOUT: 'runner.ended.TIMEOUT',
  OOM: 'runner.ended.OOM',
  CANCELLED: 'runner.ended.CANCELLED',
  DAEMON_ERROR: 'runner.ended.DAEMON_ERROR',
} as const satisfies Record<string, MessageKey>;

const endedBy = (code: string): string =>
  code in ENDED_BY_KEYS ? t(ENDED_BY_KEYS[code as keyof typeof ENDED_BY_KEYS]) : code;

function formatDuration(ms: number | undefined): string {
  if (ms === undefined) return '';
  if (ms < 1000) return `${String(Math.round(ms))} ms`;
  const seconds = ms / 1000;
  if (seconds < 60) return `${seconds.toFixed(1)} s`;
  return `${String(Math.floor(seconds / 60))} min ${String(Math.round(seconds % 60))} s`;
}

/** Pure mapping from a run summary to the cells of its row in the Runner panel. */
export function describeRun(run: RunSummary): RunRow {
  const finished = run.status === 'finished';
  const clean = run.terminatedBy === 'EXIT' && run.exitCode === 0;
  return {
    id: run.runId,
    toolchain: run.alias,
    kind: run.kind,
    command: run.command,
    status: t(STATUS_KEYS[run.status]),
    exitCode: run.exitCode === undefined || run.exitCode === null ? '' : String(run.exitCode),
    duration: formatDuration(run.durationMs),
    terminatedBy: run.terminatedBy === undefined ? '' : endedBy(run.terminatedBy),
    tone: !finished ? 'busy' : clean ? 'ok' : run.terminatedBy === 'CANCELLED' ? 'neutral' : 'fail',
  };
}

export interface BlockedRow {
  /** `host:port`, as the student typed it. */
  readonly destination: string;
  /** `IDE` for the editor's terminal, the run for a toolchain, empty when it could not be attributed. */
  readonly run: string;
  readonly protocol: string;
  readonly count: string;
}

/** Pure mapping from a blocked destination to the cells of its row in the Runner panel (RUN-015). */
export function describeBlocked(blocked: EgressBlockedPayload): BlockedRow {
  return {
    destination: `${blocked.destinationHost}:${String(blocked.destinationPort)}`,
    run: blocked.origin === 'IDE' ? 'IDE' : (blocked.runId ?? ''),
    protocol: blocked.protocol === 'http' ? 'HTTP' : 'TCP',
    count: String(blocked.count),
  };
}

/** Most recent first, at most `limit` rows. */
export function latestRuns(runs: readonly RunSummary[], limit = 20): readonly RunSummary[] {
  return [...runs].reverse().slice(0, limit);
}
