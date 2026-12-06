// Reviewer mode, presentation only: given the state the main process reports, what the screen says
// and which controls it enables. Pure (no DOM, no bridge) so it is tested without a browser.
import { shortCommitSha } from '@tpi/contracts';
import type { ReviewComponentView, ReviewLogsView, ReviewView } from '../shared/ipc';
import { t } from './i18n';
import type { StatusTone } from './ide-status';

/** Same tones as the rest of the shell, plus `warn` for the standing advisories. */
export type ReviewTone = StatusTone | 'warn';

/** One component line of the composition. */
export interface ReviewComponentRow {
  readonly alias: string;
  readonly mode: string;
  readonly outcome: string;
  /** The Runner's reason, when the component did not become ready. */
  readonly reason?: string;
}

export interface ReviewScreenView {
  readonly tone: ReviewTone;
  readonly title: string;
  readonly detail: string;
  readonly items: readonly string[];
  readonly components: readonly ReviewComponentRow[];
  readonly canStop: boolean;
  readonly canPreview: boolean;
  /** The workspace is ready: the code and test windows can be opened. */
  readonly canInspect: boolean;
  /** Present while the review is open: the whole seconds left before its TTL. */
  readonly expiresInSeconds?: number;
}

const MB = 1024 * 1024;
const kb = (bytes: number): number => Math.round(bytes / 1024);

/** `12.4 MB`, `640 KB`: what the screen shows about sizes. */
export function describeBytes(bytes: number): string {
  return bytes >= MB ? `${(bytes / MB).toFixed(1)} MB` : `${String(kb(bytes))} KB`;
}

/** One row per component, in the order the composition reported them. */
export function describeComponents(
  components: readonly ReviewComponentView[],
): readonly ReviewComponentRow[] {
  return components.map((component) => ({
    alias: component.alias,
    mode: component.mode,
    outcome: component.outcome,
    ...(component.reason === undefined ? {} : { reason: component.reason }),
  }));
}

/** What the header of the review screen says for the current state. */
export function describeReview(view: ReviewView): ReviewScreenView {
  const base = {
    items: [] as readonly string[],
    components: [] as readonly ReviewComponentRow[],
    canStop: false,
    canPreview: false,
    canInspect: false,
  };
  switch (view.kind) {
    case 'idle':
      return {
        ...base,
        tone: 'neutral',
        title: t('review.state.idle.title'),
        detail: t('review.state.idle.detail'),
      };
    case 'launching':
      return {
        ...base,
        tone: 'busy',
        title: t('review.state.launching.title'),
        detail: t('review.state.launching.detail'),
      };
    case 'preparing':
      return {
        ...base,
        tone: 'busy',
        title: t('review.state.preparing.title'),
        detail: t('review.state.preparing.detail'),
        items: [
          t('review.commit', { sha: shortCommitSha(view.submittedSha) }),
          t('review.archive', { size: describeBytes(view.archiveBytes) }),
        ],
      };
    case 'starting':
      return {
        ...base,
        tone: 'busy',
        title: t('review.state.starting.title'),
        detail: t('review.state.starting.detail', {
          sha: shortCommitSha(view.submittedSha),
        }),
        components: describeComponents(view.components),
      };
    case 'ready': {
      return {
        ...base,
        tone: 'ok',
        title: t('review.state.ready.title'),
        detail: t('review.state.ready.detail', {
          sha: shortCommitSha(view.submittedSha),
          files: view.files,
          size: describeBytes(view.bytes),
        }),
        items:
          view.notice === undefined
            ? []
            : [view.notice.includes('runs rootful') ? t('review.notice.rootful') : view.notice],
        components: describeComponents(view.components),
        canStop: true,
        canPreview: view.previewAvailable,
        canInspect: true,
      };
    }
    case 'stopping':
      return {
        ...base,
        tone: 'busy',
        title: t('review.state.stopping.title'),
        detail: t('review.state.stopping.detail'),
      };
    case 'stopped':
      return {
        ...base,
        tone: 'neutral',
        title: t('review.state.stopped.title'),
        detail:
          view.reason === 'ttl'
            ? t('review.state.stopped.detail.ttl')
            : t('review.state.stopped.detail.user'),
      };
    case 'failed':
      return {
        ...base,
        tone: 'fail',
        title: titleOfFailure(view.reason),
        detail: view.message,
        components: describeComponents(view.components ?? []),
      };
  }
}

function titleOfFailure(reason: Extract<ReviewView, { kind: 'failed' }>['reason']): string {
  switch (reason) {
    case 'invalid-code':
      return t('review.failure.invalid-code');
    case 'code-used':
      return t('review.failure.code-used');
    case 'docker-unavailable':
      return t('review.failure.docker-unavailable');
    case 'network':
      return t('review.failure.network');
    case 'unsupported-stack':
      return t('review.failure.unsupported-stack');
    case 'workspace':
      return t('review.failure.workspace');
    case 'composition':
      return t('review.failure.composition');
    case 'exchange':
      return t('review.failure.exchange');
    case 'internal':
      return t('review.failure.internal');
  }
}

/** `2026-11-15T18:00:00Z` -> `2026-11-15 18:00 UTC`, independent of the system locale. */
export function formatExpiry(iso: string): string {
  const ms = Date.parse(iso);
  return Number.isNaN(ms)
    ? iso
    : `${new Date(ms).toISOString().slice(0, 16).replace('T', ' ')} UTC`;
}

/** Whole seconds left, or `undefined` when the timestamp cannot be read. */
export function expiresInSecondsOf(expiresAt: string, nowMs: number): number | undefined {
  const ms = Date.parse(expiresAt);
  if (Number.isNaN(ms)) return undefined;
  return Math.max(0, Math.floor((ms - nowMs) / 1000));
}

/** `24 min 10 s left`, `40 s left`, `less than a second left`. */
export function describeRemaining(seconds: number): string {
  if (seconds <= 0) return 'closing now';
  if (seconds < 60) return `${String(seconds)} s left`;
  const minutes = Math.floor(seconds / 60);
  const rest = seconds % 60;
  return `${String(minutes)} min ${String(rest)} s left`;
}

/** The log panel: the controller's lines first, then one line per run. */
export function describeLogs(logs: ReviewLogsView): readonly string[] {
  const runs = logs.runs.map((run) => {
    const exit = run.exitCode === undefined ? '' : ` exit ${String(run.exitCode)}`;
    const ended = run.terminatedBy === undefined ? '' : ` (${run.terminatedBy})`;
    return `run ${run.runId} ${run.alias}: ${run.command} — ${run.status}${exit}${ended}`;
  });
  return [...logs.lines, ...runs];
}
