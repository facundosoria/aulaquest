import type { TelemetryStatus } from '../shared/ipc';
import { t, tn, type MessageKey } from './i18n';

export interface TelemetryStatusView {
  readonly title: string;
  readonly detail: string;
  readonly tone: 'neutral' | 'ok' | 'warn' | 'fail' | 'busy';
}

export function describeTelemetryStatus(status: TelemetryStatus): TelemetryStatusView {
  const view = baseStatus(status);
  const note = capturerNote(status);
  if (note === undefined) return view;
  return {
    title: view.title,
    detail: `${view.detail} ${note}.`,
    tone: view.tone === 'ok' || view.tone === 'neutral' ? 'warn' : view.tone,
  };
}

/** Names the capturers the agent reported as interrupted, with the reason when it observed one. */
function capturerNote(status: TelemetryStatus): string | undefined {
  const capturers = status.capturers ?? [];
  if (capturers.length === 0) return undefined;
  return capturers
    .map((capturer) =>
      capturer.reason === undefined
        ? t('telemetry.capturer', { component: capturer.component })
        : t('telemetry.capturerReason', { component: capturer.component, reason: capturer.reason }),
    )
    .join('; ');
}

function nearLimit(status: TelemetryStatus): boolean {
  return status.capacityBytes > 0 && status.queuedBytes >= status.capacityBytes * 0.9;
}

function baseStatus(status: TelemetryStatus): TelemetryStatusView {
  const queue = tn('telemetry.queue.one', 'telemetry.queue.many', status.queuedEvents, {
    bytes: formatBytes(status.queuedBytes),
  });
  const full = nearLimit(status);
  switch (status.state) {
    case 'starting':
      return { title: t('telemetry.starting'), detail: queue, tone: 'busy' };
    case 'online':
      if (full) {
        return {
          title: t('telemetry.nearFull'),
          detail: t('telemetry.nearFullDetail', { queue }),
          tone: 'warn',
        };
      }
      return { title: t('telemetry.online'), detail: queue, tone: 'ok' };
    case 'offline':
      return {
        title: t('telemetry.offline'),
        detail: `${queue}. ${full ? t('telemetry.offlineNearFull') : t('telemetry.offlineRetry')}`,
        tone: 'warn',
      };
    case 'blocked':
      return {
        title: t('telemetry.blocked'),
        detail: t('telemetry.blockedDetail', { queue }),
        tone: 'fail',
      };
    case 'stopped':
      return { title: t('telemetry.stopped'), detail: queue, tone: 'neutral' };
  }
}

function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  if (bytes < 1024) return `${String(Math.floor(bytes))} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1).replace('.', ',')} KiB`;
  return `${(bytes / (1024 * 1024)).toFixed(1).replace('.', ',')} MiB`;
}

// ---------------------------------------------------------------------------------------------
// The "Evidencia" chip of the header
// ---------------------------------------------------------------------------------------------

/** The two states of the evidence capture that deserve a sentence when they begin. */
export type EvidenceAlert = 'attention' | 'stopped';

/**
 * `attention` when the capture is blocked, `stopped` when it stopped after the student started
 * working; `undefined` otherwise. Used to announce CHANGES (never every status tick) and to show the
 * banner of the active step.
 */
export function evidenceAlert(
  status: TelemetryStatus | undefined,
  phase: 'before' | 'during' | 'submitted',
): EvidenceAlert | undefined {
  if (status === undefined || phase === 'submitted') return undefined;
  if (status.state === 'blocked') return 'attention';
  if (status.state === 'stopped' && phase === 'during') return 'stopped';
  return undefined;
}

/** The polite sentence for a change of alert; `undefined` alert after one means it recovered. */
export function evidenceAlertSentence(
  previous: EvidenceAlert | undefined,
  next: EvidenceAlert | undefined,
): string | undefined {
  if (previous === next) return undefined;
  if (next === 'attention') return t('evidence.alert.attention');
  if (next === 'stopped') return t('evidence.alert.stopped');
  return t('evidence.alert.recovered');
}

export type ChipTone = 'ok' | 'warn' | 'bad' | 'info' | 'neutral';

export interface EvidenceChip {
  readonly tone: ChipTone;
  readonly label: string;
}

const CHIP_KEYS = {
  idle: 'evidence.idle',
  starting: 'evidence.starting',
  online: 'evidence.online',
  nearFull: 'evidence.nearFull',
  offline: 'evidence.offline',
  interrupted: 'evidence.interrupted',
  blocked: 'evidence.blocked',
  stopped: 'evidence.stopped',
  done: 'evidence.done',
} as const satisfies Record<string, MessageKey>;

/**
 * The state of the evidence capture as one short chip (state in words, never by colour alone). The
 * detail stays in the technical drawer. `phase` says whether the student has not started yet
 * (`before`), is working (`during`) or already submitted (`submitted`).
 */
export function describeEvidenceChip(
  status: TelemetryStatus | undefined,
  phase: 'before' | 'during' | 'submitted',
): EvidenceChip {
  if (phase === 'submitted') return { tone: 'ok', label: t(CHIP_KEYS.done) };
  if (status === undefined) return { tone: 'neutral', label: t(CHIP_KEYS.idle) };
  switch (status.state) {
    case 'starting':
      return { tone: 'info', label: t(CHIP_KEYS.starting) };
    case 'online':
      if ((status.capturers ?? []).length > 0) {
        return { tone: 'warn', label: t(CHIP_KEYS.interrupted) };
      }
      return nearLimit(status)
        ? { tone: 'warn', label: t(CHIP_KEYS.nearFull) }
        : { tone: 'ok', label: t(CHIP_KEYS.online) };
    case 'offline':
      return { tone: 'warn', label: t(CHIP_KEYS.offline) };
    case 'blocked':
      return { tone: 'bad', label: t(CHIP_KEYS.blocked) };
    case 'stopped':
      return phase === 'before'
        ? { tone: 'neutral', label: t(CHIP_KEYS.idle) }
        : { tone: 'warn', label: t(CHIP_KEYS.stopped) };
  }
}
