import { HttpInterceptorFn } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, finalize, mergeMap } from 'rxjs';

/**
 * Reads that the course overview fires once per section. With 66 sections each one becomes 66
 * requests in flight at once, which saturates Courses and comes back as 503s (and one error
 * callout per section). They share a small budget instead.
 */
const CONTENTS_PATH = /\/course\/course-cohorts\/[^/]+\/contents(?:\?|$)/;
const RESTRICTIONS_PATH = /\/course\/course-sections\/[^/]+\/restrictions(?:\?|$)/;

/** Per endpoint, not global: contents and restrictions do not starve each other. */
const MAX_CONCURRENT_PER_ENDPOINT = 6;

/** The queue key of a request, or `null` when it must not be delayed. */
export function limitedRequestKey(url: string, method: string): string | null {
  if (method !== 'GET') return null;
  if (CONTENTS_PATH.test(url)) return 'contents';
  if (RESTRICTIONS_PATH.test(url)) return 'restrictions';
  return null;
}

/**
 * FIFO concurrency limiter. A queued request that is cancelled (a signal changes, the page is
 * left) gives its place back without consuming a slot; a started one releases it in `finalize`.
 */
@Injectable({ providedIn: 'root' })
export class RequestConcurrencyLimiter {
  private readonly active = new Map<string, number>();
  private readonly queues = new Map<string, (() => void)[]>();

  acquire(key: string, limit: number): Observable<void> {
    return new Observable<void>(subscriber => {
      const grant = (): void => {
        this.active.set(key, (this.active.get(key) ?? 0) + 1);
        subscriber.next();
        subscriber.complete();
      };

      if ((this.active.get(key) ?? 0) < limit) {
        grant();
        return;
      }

      const queue = this.queues.get(key) ?? [];
      queue.push(grant);
      this.queues.set(key, queue);

      return () => {
        const index = queue.indexOf(grant);
        if (index >= 0) queue.splice(index, 1);
      };
    });
  }

  release(key: string): void {
    this.active.set(key, Math.max(0, (this.active.get(key) ?? 0) - 1));
    this.queues.get(key)?.shift()?.();
  }
}

/**
 * Caps the per-section reads of the course overview so opening a 66-section course no longer
 * fires 132 requests at once. Everything else passes through untouched.
 */
export const requestConcurrencyInterceptor: HttpInterceptorFn = (request, next) => {
  const key = limitedRequestKey(request.url, request.method);
  if (!key) return next(request);

  const limiter = inject(RequestConcurrencyLimiter);
  return limiter
    .acquire(key, MAX_CONCURRENT_PER_ENDPOINT)
    .pipe(mergeMap(() => next(request).pipe(finalize(() => limiter.release(key)))));
};
