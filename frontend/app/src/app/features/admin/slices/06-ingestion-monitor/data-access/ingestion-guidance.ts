import type { GenericStatusTone, Tone } from '@2026-p4-fe/ui';

import {
  IngestionConnectionState,
  IngestionDisabledReason,
  IngestionFailureReason,
  IngestionFailureStage,
  IngestionFailureStatus,
  IngestionSourceStatus,
} from './ingestion-monitor.model';

/** Dictionary of the monitor texts. */
export const MONITOR_KEY = 'admin.backoffice.ingestion.monitor';

/** Tone of a status label; `neutral` draws no alarm. */
export type MonitorTone = 'neutral' | GenericStatusTone;

/** How a source state reads: its words, its tone and what it means. */
export interface StatusGuide {
  labelKey: string;
  descriptionKey: string;
  tone: MonitorTone;
}

/**
 * Words and tone of each source state. `IDLE` is neutral on purpose: no expected frequency is
 * configured per source, so nothing arriving is not a problem by itself.
 */
export const SOURCE_STATUS_GUIDE: Readonly<Record<IngestionSourceStatus, StatusGuide>> = {
  ACTIVE: {
    labelKey: `${MONITOR_KEY}.status.ACTIVE`,
    descriptionKey: `${MONITOR_KEY}.status.ACTIVE_description`,
    tone: 'success',
  },
  IDLE: {
    labelKey: `${MONITOR_KEY}.status.IDLE`,
    descriptionKey: `${MONITOR_KEY}.status.IDLE_description`,
    tone: 'neutral',
  },
  FAILING: {
    labelKey: `${MONITOR_KEY}.status.FAILING`,
    descriptionKey: `${MONITOR_KEY}.status.FAILING_description`,
    tone: 'danger',
  },
  DISCONNECTED: {
    labelKey: `${MONITOR_KEY}.status.DISCONNECTED`,
    descriptionKey: `${MONITOR_KEY}.status.DISCONNECTED_description`,
    tone: 'warning',
  },
  DISABLED: {
    labelKey: `${MONITOR_KEY}.status.DISABLED`,
    descriptionKey: `${MONITOR_KEY}.status.DISABLED_description`,
    tone: 'neutral',
  },
};

/** Tone of the state badge of a source, on the monitor and on the Backoffice overview. */
export const SOURCE_STATUS_BADGE_TONE: Readonly<Record<IngestionSourceStatus, Tone>> = {
  FAILING: 'danger',
  DISCONNECTED: 'gold',
  ACTIVE: 'success',
  IDLE: 'neutral',
  DISABLED: 'neutral',
};

/**
 * Whether a source needs the admin: failures nothing recovered (`FAILING`) or a listener that is
 * not receiving (`DISCONNECTED`). `IDLE` and `DISABLED` do not: nothing arriving is not a problem
 * by itself, and a disabled source is not ingested on purpose. The overview counts and lists the
 * same sources the monitor flags, so the two screens never disagree.
 *
 * @param source a source of the ingestion overview.
 * @returns true when the monitor shows it as needing attention.
 */
export function sourceNeedsAttention(source: { status: IngestionSourceStatus }): boolean {
  return source.status === 'FAILING' || source.status === 'DISCONNECTED';
}

/** Order of the sources table: what needs attention first. */
export const SOURCE_STATUS_ORDER: Readonly<Record<IngestionSourceStatus, number>> = {
  FAILING: 0,
  DISCONNECTED: 1,
  ACTIVE: 2,
  IDLE: 3,
  DISABLED: 4,
};

/** Key of why nothing arrives from a source whose listener is not connected. */
export function connectionKey(state: Exclude<IngestionConnectionState, 'CONNECTED'>): string {
  return `${MONITOR_KEY}.connection.${state}`;
}

/** Key of why a source is not ingested. */
export function disabledReasonKey(reason: IngestionDisabledReason): string {
  return `${MONITOR_KEY}.disabledReason.${reason}`;
}

/** Key of the words of a failure stage. */
export function stageKey(stage: IngestionFailureStage): string {
  return `${MONITOR_KEY}.stage.${stage}`;
}

/**
 * What the screen says of a failure reason. `causeKey` explains what the consumer saw: the reason is
 * set by the code path that rejected the record, so it is a fact, not a guess. A processing error
 * has no known cause: its text says so, and the exception detail is the only evidence.
 */
export interface ReasonGuide {
  labelKey: string;
  causeKey: string;
  actionKey: string;
  /** False when the cause could not be determined from what the backend kept. */
  causeKnown: boolean;
}

/** Guide of each failure reason. */
export function reasonGuide(reason: IngestionFailureReason): ReasonGuide {
  return {
    labelKey: `${MONITOR_KEY}.reason.${reason}.label`,
    causeKey: `${MONITOR_KEY}.reason.${reason}.cause`,
    actionKey: `${MONITOR_KEY}.reason.${reason}.action`,
    causeKnown: reason !== 'PROCESSING_ERROR',
  };
}

/** Words and tone of a failure status: an open one needs attention, a recovered one does not. */
export const FAILURE_STATUS_GUIDE: Readonly<
  Record<IngestionFailureStatus, { labelKey: string; tone: MonitorTone }>
> = {
  FAILED: { labelKey: `${MONITOR_KEY}.failureStatus.FAILED`, tone: 'danger' },
  RECOVERED: { labelKey: `${MONITOR_KEY}.failureStatus.RECOVERED`, tone: 'success' },
};

/**
 * Error rate as a percentage with two decimals, or `null` when the backend could not compute one
 * (no record in the period): the screen then says "no data", never "0 %".
 */
export function errorRatePercent(rate: number | null | undefined): number | null {
  if (typeof rate !== 'number' || !Number.isFinite(rate)) {
    return null;
  }
  return Math.round(rate * 10_000) / 100;
}
