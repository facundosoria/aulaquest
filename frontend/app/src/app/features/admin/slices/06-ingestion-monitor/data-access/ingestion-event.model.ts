/** Maximum number of recent events requested from `GET /backoffice/reports/ingestion/events`. */
export const INGESTION_EVENTS_LIMIT = 50;

/**
 * Health of a source (HU21) as the backend computes it: `STALE` when it is late or never
 * published; otherwise `DEGRADED` when more than 5 % of its events failed; otherwise `HEALTHY`.
 */
export type SourceHealthStatus = 'HEALTHY' | 'DEGRADED' | 'STALE';

/**
 * Ingestion counters and freshness (HU10) of a single source team, as
 * returned by `GET /backoffice/reports/health/freshness` (backed by `IngestionStatsQuery`).
 *
 * `stale` is computed by the backend at read time:
 * `now - lastEventAt > thresholdMinutes` (PAR-23, 15 minutes by default).
 *
 * The health fields (HU21) are optional: an older backend does not send them, and other
 * screens build this type from reports that do not carry them.
 */
export interface SourceIngestionStats {
  sourceTeam: string;
  /** ISO-8601 timestamp of the last ingested event; `null` if the source never published. */
  lastEventAt: string | null;
  eventsProcessed: number;
  duplicatesDiscarded: number;
  deadLettered: number;
  stale: boolean;
  /** Minutes elapsed since `lastEventAt`; `null` if the source never published. */
  minutesSinceLastEvent: number | null;
  thresholdMinutes: number;
  /** Events accepted in the last hour. */
  eventsLastHour?: number;
  /** Failed events over every event received, from 0 to 1; cumulative, not of the last hour. */
  errorRatio?: number;
  healthStatus?: SourceHealthStatus;
}

/**
 * Reach of an ingested event (HU21): `COURSE` when it belongs to a course (cohort), `PLATFORM`
 * when it carries none and so concerns the whole platform.
 */
export type IngestedEventScope = 'COURSE' | 'PLATFORM';

/**
 * A single event persisted in the append-only `reporting.ingested_event`
 * table, as returned by `GET /backoffice/reports/ingestion/events` and `/ingestion/history`.
 *
 * Only accepted events are stored, so it has no status: the failures are their own list. The
 * course and scope (S3-19), the challenge (#223) and the row `id` (V57) are optional: an older
 * backend does not send them.
 */
export interface IngestedEvent {
  /** Row of the event in `ingested_event`: what its detail is asked by. */
  id?: string;
  eventId: string;
  sourceTeam: string;
  topic: string;
  eventType: string;
  producer: string;
  /** ISO-8601 timestamp set by the producer. */
  occurredAt: string;
  /** ISO-8601 timestamp set by the Backoffice consumer. */
  receivedAt: string;
  /** Course (cohort) the event belongs to; `null` when it carries none. */
  courseId?: string | null;
  /** `COURSE` when the event has a course, `PLATFORM` when it has none. */
  scope?: IngestedEventScope;
  /** Challenge the event names (#223); `null` when it names none. An older backend does not send it. */
  challengeId?: string | null;
}

/**
 * Scope of an event as the screens read it: the backend value when it is one of the known ones,
 * otherwise `null` (not sent, or a value this front does not know).
 */
export function eventScope(event: IngestedEvent): IngestedEventScope | null {
  const scope: unknown = event.scope;
  return scope === 'COURSE' || scope === 'PLATFORM' ? scope : null;
}
