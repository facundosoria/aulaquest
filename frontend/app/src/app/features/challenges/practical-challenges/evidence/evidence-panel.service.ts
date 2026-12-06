import { Injectable, computed, inject, signal } from '@angular/core';
import { HttpResourceRef } from '@angular/common/http';

import { Observable, map, of, switchMap } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';

import { PRACTICAL_CHALLENGE_API_PATH } from '../data-access/practical-challenges.service';
import { EvidenceDrilldown, EvidenceTutorPage } from './data-access/evidence-drilldown';
import { isErasedPayloadMarker, toEventDetail } from './evidence-event-detail.state';
import {
  ConfidenceLabel,
  ErasureAuditPayload,
  EvidenceSummary,
  TimelineItem,
  TimelinePage,
} from './evidence-panel.models';

/** CON-200: the teacher evidence read model of an attempt. */
export const evidenceSummaryEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${attemptId}/evidence/summary`;

/** CON-200: a page of the teacher evidence timeline of an attempt. */
export const evidenceTimelineEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${attemptId}/evidence/timeline`;

/** CON-200: the stored payload of one evidence event of an attempt. */
export const evidencePayloadEndpoint = (attemptId: string, eventId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/assessment/attempts/${attemptId}/evidence/events/${eventId}/payload`;

/** The largest page size the backend accepts (EvidenceProperties.maxLimit). */
export const EVIDENCE_MAX_LIMIT = 500;

/** The default page size. */
export const EVIDENCE_DEFAULT_LIMIT = 100;

/** The widest range the backend takes for a drilldown read. */
const DAY_MS = 24 * 60 * 60 * 1000;

/** A page request: cursor, limit and the two filters of CON-502. */
export interface EvidenceTimelineQuery extends Omit<EvidenceDrilldown, 'type'> {
  readonly cursor?: string | null;
  readonly limit?: number;
  readonly type?: string | null;
  readonly types?: readonly string[];
  readonly confidence?: ConfidenceLabel | null;
}

/**
 * Reads the teacher evidence read model of an attempt.
 *
 * The practical-challenge backend travels snake_case on the wire, so requests go
 * through the shared case-converter interceptor: this code keeps camelCase and
 * must NOT set SKIP_CASE_CONVERSION.
 *
 * No read raises the global toast: the panel shows each failure in its own state (not found,
 * disabled, the "could not load" callouts with Retry), and the review page reads the summary only
 * for the student's name.
 */
@Injectable({ providedIn: 'root' })
export class EvidencePanelService {
  private readonly http = inject(HttpGenericService);

  /** Attempt whose evidence is being read, or undefined while it is unknown. */
  private readonly attemptId = signal<string | undefined>(undefined);

  /**
   * The summary resource of the selected attempt, disabled while no attempt is
   * selected. It follows the repo pattern: created once, reloaded on demand.
   */
  private readonly summaryResource: HttpResourceRef<EvidenceSummary | undefined> =
    this.http.resource<EvidenceSummary>(() => {
      const id = this.attemptId();
      return id ? { url: evidenceSummaryEndpoint(id), context: skipErrorToast() } : undefined;
    });

  /**
   * The current summary value, or undefined when not loaded. Reading `value()`
   * throws while the resource is in an error state (see
   * `attempt-workspace-page.ts`), so the getter returns undefined there and the
   * forbidden / not-found / disabled / error states stay reachable instead of
   * crashing the panel.
   */
  get summaryValue(): EvidenceSummary | undefined {
    return this.summaryResource.status() === 'error' ? undefined : this.summaryResource.value();
  }

  /**
   * The summary error, if any.
   */
  get summaryError(): unknown {
    return this.summaryResource.error();
  }

  /**
   * The current timeline query. Changing this signal re-fetches the timeline
   * page automatically via `httpResource`.
   */
  private readonly timelineQuery = signal<EvidenceTimelineQuery | undefined>(undefined);

  /**
   * The timeline page resource. It re-fetches when `timelineQuery` changes.
   */
  private readonly timelinePageResource: HttpResourceRef<
    TimelinePage | EvidenceTutorPage | undefined
  > = this.http.resource<TimelinePage | EvidenceTutorPage>(() => {
    const query = this.timelineQuery();
    if (!query) {
      return undefined;
    }
    const id = this.attemptId();
    if (!id) {
      return undefined;
    }
    return {
      url:
        query.type === 'TUTOR_INTERACTION'
          ? evidenceTimelineEndpoint(id).replace(/timeline$/, 'tutor-interactions')
          : evidenceTimelineEndpoint(id),
      params: timelineParams(query),
      context: skipErrorToast(),
    };
  });

  /**
   * The current timeline page value, or undefined when not loaded. Reading
   * `value()` throws while the resource is in an error state, so the getter
   * returns undefined there and a failed page keeps its retry affordance
   * instead of crashing the panel.
   */
  get timelinePageValue(): TimelinePage | undefined {
    if (this.timelinePageResource.status() === 'error') return undefined;
    const page = this.timelinePageResource.value();
    if (!page || this.timelineQuery()?.type !== 'TUTOR_INTERACTION')
      return page as TimelinePage | undefined;
    return {
      nextCursor: page.nextCursor,
      items: (page as EvidenceTutorPage).items.map(item => ({
        eventId: item.id,
        sessionId: '',
        type: 'TUTOR_INTERACTION',
        serverTs: item.createdAt,
        clientTs: null,
        confidence: null,
        confidenceExplanation: '',
        confidenceReferences: [],
        source: 'TUTOR',
        summary: '',
        payloadAvailable: true,
        payloadErased: false,
        flagCodes: [],
        recordKind: 'TUTOR_INTERACTION',
        outcome: item.outcome,
      })),
    };
  }

  /**
   * The timeline page error, if any.
   */
  get timelinePageError(): unknown {
    return this.timelinePageResource.error();
  }

  /**
   * The event whose payload is open in the detail drawer, or undefined while the
   * drawer is closed. It is the only trigger of the payload read: with no
   * selection the request function returns undefined, so nothing is fetched on
   * page load, during timeline paging or while no detail is open.
   */
  private readonly detailSelection = signal<
    { attemptId: string; eventId: string; tutor?: boolean } | undefined
  >(undefined);

  /**
   * The detail payload read of the selected event. Created once and reused:
   * selecting another event changes the signal, which re-runs the request
   * function and replaces (cancels) the previous read.
   */
  private readonly payloadResource: HttpResourceRef<unknown> = this.http.resource<unknown>(() => {
    const selection = this.detailSelection();
    return selection
      ? {
          url: selection.tutor
            ? evidenceTimelineEndpoint(selection.attemptId).replace(
                /timeline$/,
                `tutor-interactions/${selection.eventId}`,
              )
            : evidencePayloadEndpoint(selection.attemptId, selection.eventId),
          context: skipErrorToast(),
        }
      : undefined;
  });

  /**
   * The CON-008 erasure marker of the current payload, or undefined. It feeds
   * the audit read, so a normal payload never touches the audit route.
   */
  private readonly erasedMarker = computed(() => {
    const payload = this.payloadValue;
    return isErasedPayloadMarker(payload) ? payload : undefined;
  });

  /**
   * The audit event id of the current erasure marker, or undefined. Reading it
   * defensively (a malformed marker has no usable id) and keeping it a plain
   * string means a payload reload with the same marker never re-fires the audit
   * read by object identity alone.
   */
  private readonly erasureEventId = computed(() => {
    const marker = this.erasedMarker();
    if (!marker) {
      return undefined;
    }
    const eventId: unknown = marker.erasureEventId;
    return typeof eventId === 'string' && eventId ? eventId : undefined;
  });

  /**
   * The audit payload of an erasure, read through the same authorized payload
   * route with the `erasureEventId` of the marker. Lazy: no marker (or a marker
   * without a usable id) means no request at all.
   */
  private readonly auditResource: HttpResourceRef<ErasureAuditPayload | undefined> =
    this.http.resource<ErasureAuditPayload>(() => {
      const selection = this.detailSelection();
      const erasureEventId = this.erasureEventId();
      if (!selection || !erasureEventId) {
        return undefined;
      }
      return {
        url: evidencePayloadEndpoint(selection.attemptId, erasureEventId),
        context: skipErrorToast(),
      };
    });

  /**
   * The current detail payload, or undefined when not loaded. Reading `value()`
   * throws while the resource is in an error state (see
   * `attempt-workspace-page.ts`), so the getter returns undefined there and
   * never breaks the error or erased states themselves.
   */
  get payloadValue(): unknown {
    return this.payloadResource.status() === 'error' ? undefined : this.payloadResource.value();
  }

  /**
   * The detail payload error, if any.
   */
  get payloadError(): unknown {
    return this.payloadResource.error();
  }

  /**
   * The current erasure audit, or undefined while it is loading or failed. When
   * the audit cannot be read, the notice stands alone without invented data.
   */
  get auditValue(): ErasureAuditPayload | undefined {
    return this.auditResource.status() === 'error' ? undefined : this.auditResource.value();
  }

  /**
   * The audit read error, if any.
   */
  get auditError(): unknown {
    return this.auditResource.error();
  }

  /**
   * Opens the detail of one event: the payload read fires on demand, exactly one
   * read per selection. Selecting another event replaces the previous request.
   * @param attemptId the attempt the event belongs to
   * @param eventId the event whose payload is read
   */
  selectDetailEvent(attemptId: string, eventId: string, tutor = false): void {
    this.detailSelection.set({ attemptId, eventId, ...(tutor ? { tutor } : {}) });
  }

  /**
   * Closes the detail: the selection is discarded and an in-flight read is no
   * longer rendered when it resolves. No new read fires and the timeline is not
   * touched.
   */
  clearDetailEvent(): void {
    this.detailSelection.set(undefined);
  }

  /**
   * Re-issues the failed detail read, used by the retry action. The audit read
   * is a no-op when the payload carries no erasure marker.
   */
  reloadDetail(): void {
    this.payloadResource.reload();
    this.auditResource.reload();
  }

  /**
   * Selects the attempt whose evidence is read.
   * @param attemptId the attempt id
   */
  select(attemptId: string | undefined): void {
    this.attemptId.set(attemptId);
  }

  /**
   * Reloads the summary, used by the retry action.
   */
  reload(): void {
    this.summaryResource.reload();
  }

  /**
   * Sets the timeline query. Changing this signal re-fetches the timeline page.
   * @param query cursor, limit and filters
   */
  setTimelineQuery(query: EvidenceTimelineQuery): void {
    this.timelineQuery.set(query);
  }

  /**
   * Clears the timeline query, stopping any pending fetch.
   */
  clearTimelineQuery(): void {
    this.timelineQuery.set(undefined);
  }

  /**
   * Reads one event of the timeline by its id, leaving the timeline query alone: a link of a detail
   * opens its event beside the list the professor is on, whatever that list filters.
   * @param attemptId the attempt of the event
   * @param eventId the event to read
   * @returns the event, or undefined when the attempt has no such event
   */
  readEvent(attemptId: string, eventId: string): Observable<TimelineItem | undefined> {
    return this.http
      .get<TimelinePage>(evidenceTimelineEndpoint(attemptId), {
        params: timelineParams({ eventId, limit: 1 }),
        context: skipErrorToast(),
      })
      .pipe(map(page => page.items.find(item => item.eventId === eventId)));
  }

  /**
   * Reads the first output chunk recorded from a command on, where "Ver la salida" lands. The chunk is
   * kept only when its payload names that command: a command that printed nothing must not show the
   * output of the next one. The backend only takes `from_ts` with a `to_ts`, a UTC range of at most a
   * day, so the read looks one day ahead of the command.
   * @param attemptId the attempt of the command
   * @param command the `PTY_COMMAND` event
   * @returns the chunk, or undefined when the command printed nothing that was recorded
   */
  readCommandOutput(
    attemptId: string,
    command: TimelineItem,
  ): Observable<TimelineItem | undefined> {
    const from = Date.parse(command.serverTs);
    if (!Number.isFinite(from)) return of(undefined);
    return this.http
      .get<TimelinePage>(evidenceTimelineEndpoint(attemptId), {
        params: timelineParams({
          types: ['PTY_OUTPUT'],
          fromTs: new Date(from).toISOString(),
          toTs: new Date(from + DAY_MS).toISOString(),
          limit: 1,
        }),
        context: skipErrorToast(),
      })
      .pipe(
        map(page => page.items.find(item => item.type === 'PTY_OUTPUT')),
        switchMap(chunk =>
          chunk
            ? this.http
                .get<unknown>(evidencePayloadEndpoint(attemptId, chunk.eventId), {
                  context: skipErrorToast(),
                })
                .pipe(map(payload => (ownsChunk(payload, command.eventId) ? chunk : undefined)))
            : of(undefined),
        ),
      );
  }
}

/**
 * Whether an output chunk belongs to a command, by the command its payload names.
 * @param payload the stored payload of the chunk
 * @param commandEventId the command
 * @returns true when the chunk is part of that command's output
 */
function ownsChunk(payload: unknown, commandEventId: string): boolean {
  const detail = toEventDetail('PTY_OUTPUT', payload);
  return detail.kind === 'terminal-output' && detail.commandEventId === commandEventId;
}

/**
 * Builds the query params of a timeline page request, clamping the limit to what
 * the backend accepts and dropping absent filters.
 * @param query cursor, limit and filters
 * @returns the params, without empty values
 */
const timelineParams = (query: EvidenceTimelineQuery): Record<string, string | number> => {
  const params: Record<string, string | number> = {};
  // Include source registrations as distinct envelopes, never as extra execution counts.
  params['include_registrations'] = 'true';
  if (query.cursor) {
    params['cursor'] = query.cursor;
  }
  params['limit'] = Math.min(query.limit ?? EVIDENCE_DEFAULT_LIMIT, EVIDENCE_MAX_LIMIT);
  if (query.types?.length) {
    params['type'] = [...new Set(query.types)].sort().join(',');
  } else if (query.type) {
    params['type'] = query.type;
  }
  if (query.confidence) {
    params['confidence'] = query.confidence;
  }
  for (const [field, name] of [
    ['fromTs', 'from_ts'],
    ['toTs', 'to_ts'],
    ['stream', 'stream'],
    ['origin', 'origin'],
    ['sessionId', 'session_id'],
    ['eventId', 'event_id'],
    ['outcome', 'outcome'],
  ] as const) {
    const value = query[field];
    if (value) params[name] = value;
  }
  if (query.type === 'TUTOR_INTERACTION') {
    params['metadata_only'] = 'true';
    delete params['stream'];
    delete params['origin'];
    delete params['type'];
    delete params['confidence'];
    delete params['include_registrations'];
  }
  return params;
};
