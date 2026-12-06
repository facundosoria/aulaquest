import { PAGE_SIZE } from '../../../../../core/pagination';
import { IngestedEvent } from './ingestion-event.model';

/**
 * Wire model of the ingestion monitor over a period (backend V57), as read by
 * `GET /backoffice/reports/ingestion/{overview,failures,history}`. The case converter turns the
 * snake_case keys into these camelCase ones.
 */

/** Why the Backoffice does not ingest a source it knows. */
export type IngestionDisabledReason = 'FLAG_OFF' | 'NO_AGREED_EVENT_TYPES';

/** State of the Kafka listener of a source in the backend instance that answered. */
export type IngestionConnectionState = 'CONNECTED' | 'NO_PARTITIONS' | 'STOPPED' | 'NO_LISTENER';

/**
 * State of a source in the period, decided by the backend in this order: `DISABLED` (not ingested),
 * `DISCONNECTED` (enabled but its listener is missing, stopped or holds no partition), `FAILING`
 * (failures nothing recovered), `ACTIVE` (events accepted) or `IDLE` (nothing arrived).
 */
export type IngestionSourceStatus = 'DISABLED' | 'DISCONNECTED' | 'FAILING' | 'ACTIVE' | 'IDLE';

/** Step where a record failed. */
export type IngestionFailureStage = 'ENVELOPE' | 'PAYLOAD' | 'PROCESSING';

/** Why a record could not be ingested. */
export type IngestionFailureReason =
  | 'MALFORMED_ENVELOPE'
  | 'MISSING_IDENTIFIERS'
  | 'MISSING_PRODUCER'
  // The organization of the event does not match its trusted context or its course (BE #294).
  | 'ORGANIZATION_MISMATCH'
  | 'INVALID_PAYLOAD'
  | 'PROCESSING_ERROR';

/** `FAILED` until the same event of the same team is processed, then `RECOVERED`. */
export type IngestionFailureStatus = 'FAILED' | 'RECOVERED';

/** Accepted events of one type a source had in the period. */
export interface EventTypeCount {
  eventType: string;
  events: number;
}

/**
 * State of one source. The period fields count what happened between `from` and `to`; the
 * `total*` fields are running totals since the source first published.
 */
export interface IngestionSourceOverview {
  sourceTeam: string;
  topic: string;
  consumer: string;
  enabled: boolean;
  disabledReason: IngestionDisabledReason | null;
  status: IngestionSourceStatus;
  connection: IngestionConnectionState;
  assignedPartitions: number;
  /** Last accepted event ever; `null` when the source never published. */
  lastEventAt: string | null;
  /** Last failure of the period; `null` when there was none. */
  lastFailureAt: string | null;
  eventsProcessed: number;
  failures: number;
  openFailures: number;
  recoveredFailures: number;
  eventTypes: EventTypeCount[];
  totalProcessed: number;
  /** Redeliveries discarded since the source first published: not errors. */
  totalDuplicates: number;
  totalDeadLettered: number;
  /** DLT records counted before the backend kept each failure (V57): they have no detail. */
  deadLetteredWithoutDetail: number;
}

/** Summary of the period and the state of every known source. */
export interface IngestionOverview {
  from: string;
  to: string;
  generatedAt: string;
  sourcesTotal: number;
  sourcesActive: number;
  sourcesIdle: number;
  sourcesFailing: number;
  sourcesDisconnected: number;
  sourcesDisabled: number;
  eventsProcessed: number;
  failures: number;
  openFailures: number;
  recoveredFailures: number;
  /** `failures / (eventsProcessed + failures)` of the period; `null` when the period had neither. */
  errorRate: number | null;
  lastProcessedAt: string | null;
  sources: IngestionSourceOverview[];
}

/** A record a reporting consumer could not ingest. The payload is never sent: it is not stored. */
export interface IngestionFailure {
  id: string;
  sourceTeam: string;
  topic: string;
  partition: number;
  offset: number;
  recordKey: string | null;
  eventId: string | null;
  eventType: string | null;
  producer: string | null;
  consumer: string;
  stage: IngestionFailureStage;
  reasonCode: IngestionFailureReason;
  /** Parser or exception message, up to 500 characters. */
  detail: string | null;
  deadLettered: boolean;
  attempts: number;
  status: IngestionFailureStatus;
  failedAt: string;
  recoveredAt: string | null;
}

/** One page of a list of the monitor. */
export interface IngestionPage<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** An accepted event with the failures of the same event before it. */
export interface IngestedEventDetail {
  event: IngestedEvent;
  failures: IngestionFailure[];
}

/**
 * Periods the screen offers, as the length of the window that ends now; `all` is the whole history,
 * which the backend reads with `all=true` instead of a start.
 */
export const INGESTION_PERIODS = {
  all: null,
  '1h': 60 * 60 * 1000,
  '24h': 24 * 60 * 60 * 1000,
  '7d': 7 * 24 * 60 * 60 * 1000,
  '30d': 30 * 24 * 60 * 60 * 1000,
} as const;

/** Key of a period the screen offers. */
export type IngestionPeriodKey = keyof typeof INGESTION_PERIODS;

/** Period shown when the screen opens: everything the Backoffice ever received. */
export const DEFAULT_INGESTION_PERIOD: IngestionPeriodKey = 'all';

/** Start the screen gives the whole history; the requests send `all=true` in its place. */
export const ALL_HISTORY_FROM = '1970-01-01T00:00:00.000Z';

/** Rows of a page of the failures and the history when the admin chose none. */
export const INGESTION_PAGE_SIZE: number = PAGE_SIZE.dense;

/**
 * What the admin searched, resolved to codes: the text itself goes as `q` (the backend looks for it
 * in the event type), and the sources, events and reasons whose visible name contains it widen the
 * search. Never an identifier or a key.
 */
export interface IngestionSearch {
  text: string;
  sourceTeams: string[];
  eventTypes: string[];
  reasons: IngestionFailureReason[];
}

/** No search. */
export const NO_SEARCH: IngestionSearch = {
  text: '',
  sourceTeams: [],
  eventTypes: [],
  reasons: [],
};

/** Filters of the failures list; an empty text means "any". */
export interface IngestionFailureFilters {
  sourceTeam: string;
  status: '' | IngestionFailureStatus;
  stage: '' | IngestionFailureStage;
  search: IngestionSearch;
}

/** Filters of the history; an empty text means "any". */
export interface IngestionHistoryFilters {
  sourceTeam: string;
  eventType: string;
  search: IngestionSearch;
}

/**
 * Column a list is sorted by, as the backend names it (`failedAt`, `receivedAt`, `sourceTeam`,
 * `eventType`, `reasonCode`, `status`), and its direction. Without one the newest row comes first.
 */
export interface IngestionSort {
  column: string;
  direction: 'ASC' | 'DESC';
}
