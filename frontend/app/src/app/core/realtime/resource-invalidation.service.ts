import { DestroyRef, Injectable, Injector, assertInInjectionContext, inject } from '@angular/core';

import { snakeToCamel, transformKeys } from '../utils/case-converter.util';
import { NotificationStreamService } from './notification-stream.service';

export const RESOURCE_CHANGED_EVENT = 'RESOURCE_CHANGED';
export const INVALIDATION_DEBOUNCE_MS = 500;

export type InvalidationResource = 'course-attempts';
/** Scope of a change, with camelCase keys, e.g. `{ courseId, challengeId }`. */
export type InvalidationScope = Readonly<Record<string, string>>;

export interface WatchOptions {
  /** Injector whose lifetime bounds the watch, for a watch started outside an injection context. */
  readonly injector?: Injector;
}

interface Watcher {
  readonly resource: InvalidationResource;
  readonly scope: InvalidationScope | (() => InvalidationScope | null);
  readonly onChange: () => void;
  timer: ReturnType<typeof setTimeout> | null;
}

interface ChangedPayload {
  resource: string;
  scope: Record<string, unknown>;
}

/**
 * Tells a page to reload when the backend says a resource changed, over the shared notification
 * stream. A burst of events produces one reload per watcher, and every watcher reloads once when
 * the stream reconnects, since events may have been missed meanwhile.
 */
@Injectable({ providedIn: 'root' })
export class ResourceInvalidationService {
  private readonly stream = inject(NotificationStreamService);
  private readonly watchers = new Set<Watcher>();
  private stopListening: (() => void)[] = [];

  /**
   * Calls `onChange` (debounced) when `resource` changes within `scope`. A scope function may
   * return `null` while its ids are not ready, which ignores events. Call it in an injection
   * context, or pass an `injector`.
   *
   * @returns stops watching; calling it again does nothing.
   */
  watch(
    resource: InvalidationResource,
    scope: InvalidationScope | (() => InvalidationScope | null),
    onChange: () => void,
    options: WatchOptions = {},
  ): () => void {
    if (!options.injector) assertInInjectionContext(ResourceInvalidationService);
    const injector = options.injector ?? inject(Injector);
    const destroyRef = injector.get(DestroyRef);

    const watcher: Watcher = { resource, scope, onChange, timer: null };
    this.add(watcher);

    let stopped = false;
    const stop = (): void => {
      if (stopped) return;
      stopped = true;
      if (watcher.timer !== null) {
        clearTimeout(watcher.timer);
        watcher.timer = null;
      }
      this.remove(watcher);
    };
    const unregister = destroyRef.onDestroy(stop);

    return () => {
      unregister();
      stop();
    };
  }

  private add(watcher: Watcher): void {
    this.watchers.add(watcher);
    if (this.watchers.size === 1) {
      this.stream.connect();
      this.stopListening = [
        this.stream.on(RESOURCE_CHANGED_EVENT, data => this.handleChanged(data)),
        this.stream.onOpen((_count, reconnect) => {
          if (reconnect) {
            for (const each of this.watchers) this.schedule(each);
          }
        }),
      ];
    }
  }

  private remove(watcher: Watcher): void {
    this.watchers.delete(watcher);
    if (this.watchers.size === 0) {
      for (const stop of this.stopListening) stop();
      this.stopListening = [];
      this.stream.disconnect();
    }
  }

  private handleChanged(data: string): void {
    const payload = parsePayload(data);
    if (!payload) return;
    for (const watcher of this.watchers) {
      if (watcher.resource === payload.resource && matches(watcher, payload.scope)) {
        this.schedule(watcher);
      }
    }
  }

  private schedule(watcher: Watcher): void {
    if (watcher.timer !== null) clearTimeout(watcher.timer);
    watcher.timer = setTimeout(() => {
      watcher.timer = null;
      watcher.onChange();
    }, INVALIDATION_DEBOUNCE_MS);
  }
}

function matches(watcher: Watcher, eventScope: Record<string, unknown>): boolean {
  const scope = typeof watcher.scope === 'function' ? watcher.scope() : watcher.scope;
  if (scope === null) return false;
  return Object.entries(scope).every(([key, value]) => scopeValue(eventScope[key]) === value);
}

/** Ids may arrive as strings or numbers; anything else never matches. */
function scopeValue(raw: unknown): string | null {
  if (typeof raw === 'string') return raw;
  if (typeof raw === 'number') return String(raw);
  return null;
}

function parsePayload(data: string): ChangedPayload | null {
  try {
    const parsed: unknown = transformKeys(JSON.parse(data), snakeToCamel);
    if (typeof parsed !== 'object' || parsed === null) return null;
    const { resource, scope } = parsed as { resource?: unknown; scope?: unknown };
    if (typeof resource !== 'string') return null;
    const eventScope =
      typeof scope === 'object' && scope !== null ? (scope as Record<string, unknown>) : {};
    return { resource, scope: eventScope };
  } catch {
    return null;
  }
}
