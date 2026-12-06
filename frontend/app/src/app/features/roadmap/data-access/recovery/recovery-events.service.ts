import { ErrorHandler, InjectionToken, Injectable, computed, inject } from '@angular/core';

import { PermissionsService } from '../../../../core/services/permissions.service';

/** Opens the course event stream; tests replace the browser EventSource. */
export type RecoveryEventSourceFactory = (url: string, withCredentials: boolean) => EventSource;

export const RECOVERY_EVENT_SOURCE_FACTORY = new InjectionToken<RecoveryEventSourceFactory>(
  'RECOVERY_EVENT_SOURCE_FACTORY',
  {
    providedIn: 'root',
    factory: (): RecoveryEventSourceFactory => (url, withCredentials) => {
      if (typeof EventSource === 'undefined') throw new Error('EventSource is not available');
      return new EventSource(url, { withCredentials });
    },
  },
);

export type RecoveryStreamEvent =
  | 'recovery_job_updated'
  | 'recovery_review_required'
  | 'recovery_candidate_added'
  | 'recovery_node_created'
  | 'recovery_retry_exhausted'
  | 'roadmap_section_changed'
  | 'progress_changed'
  | 'roadmaps_changed'
  | 'badges_changed'
  | 'ranking_changed'
  | 'resync';

const EVENTS: readonly RecoveryStreamEvent[] = [
  'recovery_job_updated',
  'recovery_review_required',
  'recovery_candidate_added',
  'recovery_node_created',
  'recovery_retry_exhausted',
  'roadmap_section_changed',
  'progress_changed',
  'roadmaps_changed',
  'badges_changed',
  'ranking_changed',
];
const EVENT_SOURCE_CLOSED = 2;
/**
 * Consecutive failed connections after which a stream is given up until a consumer subscribes
 * again. A 401/403/404 (no permission, or a Roadmap without the student stream) closes the
 * source for good, so retrying it every 30 s while the tab stays open is pointless.
 */
const MAX_RECONNECT_ATTEMPTS = 5;

type CourseStream = 'events' | 'students/me/events';

/** Shared, credentialed Roadmap SSE connections, one per course and active consumer set. */
@Injectable({ providedIn: 'root' })
export class RecoveryEventsService {
  private readonly errorHandler = inject(ErrorHandler);
  private readonly createEventSource = inject(RECOVERY_EVENT_SOURCE_FACTORY);
  private readonly permissions = inject(PermissionsService);
  private readonly subscribers = new Map<
    string,
    Set<(type: RecoveryStreamEvent, payload: unknown) => void>
  >();
  private readonly sources = new Map<string, EventSource>();
  private readonly reconnectTimers = new Map<string, ReturnType<typeof setTimeout>>();
  private readonly reconnectAttempts = new Map<string, number>();

  /**
   * The stream this session may open: the staff stream asks `roadmap.graph.write`
   * (`editRoadmap`), the student one does not. Consumers read it inside their effects through
   * `subscribe()`, so a capability snapshot that arrives late moves them to the right stream; being
   * a `computed`, it only notifies when the choice itself changes, not on unrelated session state.
   */
  readonly stream = computed<CourseStream>(() =>
    this.permissions.can('editRoadmap') ? 'events' : 'students/me/events',
  );

  /** Adds a consumer and returns the teardown callback for its course stream subscription. */
  subscribe(
    courseCohortId: string,
    onEvent: (type: RecoveryStreamEvent, payload: unknown) => void,
  ): () => void {
    const stream = this.stream();
    const key = this.connectionKey(courseCohortId, stream);
    let listeners = this.subscribers.get(key);
    if (!listeners) {
      listeners = new Set();
      this.subscribers.set(key, listeners);
    }
    listeners.add(onEvent);
    if (!this.sources.has(key)) this.open(courseCohortId, stream, key);
    return () => this.unsubscribe(key, onEvent);
  }

  private connectionKey(courseCohortId: string, stream: CourseStream): string {
    return `${courseCohortId}:${stream}`;
  }

  private open(courseCohortId: string, stream: CourseStream, key: string): void {
    try {
      this.clearReconnectTimer(key);
      const source = this.createEventSource(
        `/api/roadmap/courses/${encodeURIComponent(courseCohortId)}/${stream}`,
        true,
      );
      let wasOpen = false;
      source.onopen = (): void => {
        if (this.sources.get(key) !== source) return;
        if (wasOpen || (this.reconnectAttempts.get(key) ?? 0) > 0) {
          this.dispatch(key, 'resync', null);
        }
        wasOpen = true;
        this.reconnectAttempts.delete(key);
      };
      source.onerror = (): void => {
        // A source replaced or released meanwhile must not touch the current one's state.
        if (source.readyState !== EVENT_SOURCE_CLOSED || this.sources.get(key) !== source) return;
        this.sources.delete(key);
        this.scheduleReconnect(courseCohortId, stream, key);
      };
      for (const type of EVENTS) {
        source.addEventListener(type, (event: Event) => this.dispatch(key, type, payloadOf(event)));
      }
      source.onmessage = (event: MessageEvent<string>): void =>
        this.dispatch(key, 'recovery_job_updated', parse(event.data));
      this.sources.set(key, source);
    } catch {
      this.sources.delete(key);
      this.scheduleReconnect(courseCohortId, stream, key);
    }
  }

  /** Reopens a closed stream with exponential backoff, up to `MAX_RECONNECT_ATTEMPTS` in a row. */
  private scheduleReconnect(courseCohortId: string, stream: CourseStream, key: string): void {
    this.clearReconnectTimer(key);
    if (!this.subscribers.get(key)?.size) return;
    const attempt = this.reconnectAttempts.get(key) ?? 0;
    if (attempt >= MAX_RECONNECT_ATTEMPTS) return;
    this.reconnectAttempts.set(key, attempt + 1);
    const delay = Math.min(30_000, 1000 * 2 ** attempt);
    this.reconnectTimers.set(
      key,
      setTimeout(() => this.open(courseCohortId, stream, key), delay),
    );
  }

  private clearReconnectTimer(key: string): void {
    const reconnectTimer = this.reconnectTimers.get(key);
    if (reconnectTimer !== undefined) clearTimeout(reconnectTimer);
    this.reconnectTimers.delete(key);
  }

  private dispatch(key: string, type: RecoveryStreamEvent, payload: unknown): void {
    for (const listener of this.subscribers.get(key) ?? []) {
      try {
        listener(type, payload);
      } catch (error: unknown) {
        this.errorHandler.handleError(error);
      }
    }
  }

  private unsubscribe(
    key: string,
    onEvent: (type: RecoveryStreamEvent, payload: unknown) => void,
  ): void {
    const listeners = this.subscribers.get(key);
    listeners?.delete(onEvent);
    if (listeners?.size) return;
    this.subscribers.delete(key);
    this.clearReconnectTimer(key);
    this.reconnectAttempts.delete(key);
    this.sources.get(key)?.close();
    this.sources.delete(key);
  }
}

function payloadOf(event: Event): unknown {
  return 'data' in event ? parse(String((event as MessageEvent<string>).data)) : null;
}

function parse(raw: string): unknown {
  try {
    return JSON.parse(raw) as unknown;
  } catch {
    return null;
  }
}
