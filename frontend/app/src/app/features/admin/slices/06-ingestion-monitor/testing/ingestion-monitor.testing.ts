import { HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';

import { IngestedEvent } from '../data-access/ingestion-event.model';
import {
  IngestedEventDetail,
  IngestionFailure,
  IngestionOverview,
  IngestionPage,
  IngestionSourceOverview,
} from '../data-access/ingestion-monitor.model';

/** State a fake resource is in. */
export interface FakeResourceState<T> {
  value?: T;
  isLoading?: boolean;
  error?: unknown;
}

/** Signal-backed fake of an httpResource, with the calls to reload counted. */
export interface FakeResource<T> {
  value: () => T | undefined;
  hasValue: () => boolean;
  isLoading: () => boolean;
  error: () => unknown;
  reload: () => boolean;
  set: (next: FakeResourceState<T>) => void;
  reloadCalls: number;
}

/** Like the real one, value() throws while the resource is in error, so unsafe reads fail. */
export function stubResource<T>(initial: FakeResourceState<T>): FakeResource<T> {
  const state = signal(initial);
  const fake: FakeResource<T> = {
    value: (): T | undefined => {
      const current = state();
      if (current.error) {
        throw new Error('Resource is currently in an error state');
      }
      return current.value;
    },
    hasValue: (): boolean => !state().error && state().value !== undefined,
    isLoading: (): boolean => state().isLoading ?? false,
    error: (): unknown => state().error,
    reload: (): boolean => {
      fake.reloadCalls++;
      return true;
    },
    set: (next: FakeResourceState<T>): void => state.set(next),
    reloadCalls: 0,
  };
  return fake;
}

/** Casts a fake to the resource type the service returns. */
export function asResource<T>(fake: FakeResource<T>): HttpResourceRef<T | undefined> {
  return fake as unknown as HttpResourceRef<T | undefined>;
}

/** A source of the overview, connected and quiet unless told otherwise. */
export function sourceOverview(
  overrides: Partial<IngestionSourceOverview> = {},
): IngestionSourceOverview {
  return {
    sourceTeam: 'T03',
    topic: 'challenges.events',
    consumer: 'challenges-results-consumer',
    enabled: true,
    disabledReason: null,
    status: 'IDLE',
    connection: 'CONNECTED',
    assignedPartitions: 3,
    lastEventAt: '2026-10-28T11:57:00Z',
    lastFailureAt: null,
    eventsProcessed: 0,
    failures: 0,
    openFailures: 0,
    recoveredFailures: 0,
    eventTypes: [],
    totalProcessed: 816,
    totalDuplicates: 17,
    totalDeadLettered: 62,
    deadLetteredWithoutDetail: 0,
    ...overrides,
  };
}

/** An overview of the last 24 h, with the given sources. */
export function overview(
  sources: IngestionSourceOverview[],
  overrides: Partial<IngestionOverview> = {},
): IngestionOverview {
  return {
    from: '2026-10-27T12:00:00Z',
    to: '2026-10-28T12:00:00Z',
    generatedAt: '2026-10-28T12:00:00Z',
    sourcesTotal: sources.length,
    sourcesActive: sources.filter(source => source.status === 'ACTIVE').length,
    sourcesIdle: sources.filter(source => source.status === 'IDLE').length,
    sourcesFailing: sources.filter(source => source.status === 'FAILING').length,
    sourcesDisconnected: sources.filter(source => source.status === 'DISCONNECTED').length,
    sourcesDisabled: sources.filter(source => source.status === 'DISABLED').length,
    eventsProcessed: sources.reduce((sum, source) => sum + source.eventsProcessed, 0),
    failures: sources.reduce((sum, source) => sum + source.failures, 0),
    openFailures: sources.reduce((sum, source) => sum + source.openFailures, 0),
    recoveredFailures: sources.reduce((sum, source) => sum + source.recoveredFailures, 0),
    errorRate: null,
    lastProcessedAt: '2026-10-28T11:57:00Z',
    sources,
    ...overrides,
  };
}

/** A failure of T03, open unless told otherwise. */
export function failure(overrides: Partial<IngestionFailure> = {}): IngestionFailure {
  return {
    id: 'f-1',
    sourceTeam: 'T03',
    topic: 'challenges.events',
    partition: 1,
    offset: 42,
    recordKey: 'user-9',
    eventId: 'evt-1',
    eventType: 'CHALLENGE_COMPLETED',
    producer: 'tema-03-desafios',
    consumer: 'challenges-results-consumer',
    stage: 'PAYLOAD',
    reasonCode: 'INVALID_PAYLOAD',
    detail: 'Cannot deserialize course_id',
    deadLettered: true,
    attempts: 1,
    status: 'FAILED',
    failedAt: '2026-10-28T11:00:00Z',
    recoveredAt: null,
    ...overrides,
  };
}

/** An accepted event of T03. */
export function acceptedEvent(overrides: Partial<IngestedEvent> = {}): IngestedEvent {
  return {
    id: '5b0e7c1a-uuid',
    eventId: 'evt-1',
    sourceTeam: 'T03',
    topic: 'challenges.events',
    eventType: 'CHALLENGE_COMPLETED',
    producer: 'tema-03-desafios',
    occurredAt: '2026-10-28T10:59:58Z',
    receivedAt: '2026-10-28T11:00:00Z',
    scope: 'PLATFORM',
    courseId: null,
    ...overrides,
  };
}

/** One page holding the given rows. */
export function page<T>(content: T[], totalElements = content.length): IngestionPage<T> {
  return { content, page: 0, size: 20, totalElements, totalPages: Math.ceil(totalElements / 20) };
}

/** Fakes of every resource of the monitor, and a service stub that hands them out. */
export interface MonitorFakes {
  overview: FakeResource<IngestionOverview>;
  failures: FakeResource<IngestionPage<IngestionFailure>>;
  history: FakeResource<IngestionPage<IngestedEvent>>;
  detail: FakeResource<IngestedEventDetail>;
  overviewFrom: (() => string)[];
  overviewTo: (() => string | undefined)[];
  failuresQuery: (() => unknown)[];
  historyQuery: (() => unknown)[];
  detailId: (() => string)[];
  service: Record<string, unknown>;
}

/** Builds the fakes and a stub of `IngestionMonitorService` that captures every request. */
export function monitorFakes(): MonitorFakes {
  const fakes = {
    overview: stubResource<IngestionOverview>({}),
    failures: stubResource<IngestionPage<IngestionFailure>>({}),
    history: stubResource<IngestionPage<IngestedEvent>>({}),
    detail: stubResource<IngestedEventDetail>({}),
    overviewFrom: [] as (() => string)[],
    overviewTo: [] as (() => string | undefined)[],
    failuresQuery: [] as (() => unknown)[],
    historyQuery: [] as (() => unknown)[],
    detailId: [] as (() => string)[],
  };
  const service = {
    overviewResource: (
      from: () => string,
      to?: () => string | undefined,
    ): HttpResourceRef<IngestionOverview | undefined> => {
      fakes.overviewFrom.push(from);
      fakes.overviewTo.push(to ?? ((): undefined => undefined));
      return asResource(fakes.overview);
    },
    failuresResource: (
      query: () => unknown,
    ): HttpResourceRef<IngestionPage<IngestionFailure> | undefined> => {
      fakes.failuresQuery.push(query);
      return asResource(fakes.failures);
    },
    historyResource: (
      query: () => unknown,
    ): HttpResourceRef<IngestionPage<IngestedEvent> | undefined> => {
      fakes.historyQuery.push(query);
      return asResource(fakes.history);
    },
    eventDetailResource: (id: () => string): HttpResourceRef<IngestedEventDetail | undefined> => {
      fakes.detailId.push(id);
      return asResource(fakes.detail);
    },
  };
  return { ...fakes, service };
}
