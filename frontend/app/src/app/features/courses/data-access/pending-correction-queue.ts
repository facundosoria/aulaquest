import { Injectable, Signal, computed, inject, signal } from '@angular/core';

import { Observable, Subscription, map, of, tap } from 'rxjs';

import {
  PendingCorrection,
  PendingCorrectionsService,
  PendingQueuePage,
  PendingQueueQuery,
  PendingScope,
} from './pending-corrections.service';

/**
 * The attempts a professor chose to correct one after another. The Entregas page starts it with the
 * page of the queue on screen, and each review screen shows where the attempt stands in the whole
 * queue with the arrows to move between them, reading the neighbour page when the walk leaves the
 * one it started on. It lives in memory only: a page reload ends the walk and the review screens
 * simply show no bar.
 */
@Injectable({ providedIn: 'root' })
export class PendingCorrectionQueue {
  private readonly service = inject(PendingCorrectionsService);
  private readonly scope = signal<PendingScope | null>(null);
  private readonly query = signal<PendingQueueQuery | null>(null);
  /** What is still pending in the page of the walk; shrinks when a refresh finds one corrected. */
  private readonly pending = signal<readonly PendingCorrection[]>([]);
  private readonly totalPending = signal(0);
  /**
   * Every attempt of the walk, so a corrected one still shows the bar. A pending attempt that shows up
   * while walking (a student delivers meanwhile) joins it, instead of opening without the bar.
   */
  private readonly members = signal<ReadonlySet<string>>(new Set());
  private refreshing: Subscription | null = null;

  /** The attempts of the page the walk is on. */
  readonly items: Signal<readonly PendingCorrection[]> = this.pending.asReadonly();
  /** Attempts waiting in the whole queue, not only in the page the walk is on. */
  readonly total: Signal<number> = this.totalPending.asReadonly();
  readonly cohortId = computed(() => this.scope()?.cohortId ?? null);
  /** Attempts of the queue that come before the first one of the page. */
  readonly offset = computed(() => {
    const query = this.query();
    return query ? query.page * query.size : 0;
  });
  readonly hasNextPage = computed(() => {
    const query = this.query();
    return !!query && (query.page + 1) * query.size < this.totalPending();
  });
  readonly hasPreviousPage = computed(() => (this.query()?.page ?? 0) > 0);

  /** Whether the attempt belongs to the walk in progress. */
  isMember(attemptId: string | null | undefined): boolean {
    return !!attemptId && this.members().has(attemptId);
  }

  start(
    scope: PendingScope,
    query: PendingQueueQuery,
    items: readonly PendingCorrection[],
    total: number,
  ): void {
    this.refreshing?.unsubscribe();
    this.scope.set(scope);
    this.query.set(query);
    this.pending.set(items);
    this.totalPending.set(total);
    this.members.set(new Set(items.map(item => item.attemptId)));
  }

  clear(): void {
    this.refreshing?.unsubscribe();
    this.scope.set(null);
    this.query.set(null);
    this.pending.set([]);
    this.totalPending.set(0);
    this.members.set(new Set());
  }

  /**
   * Moves the walk into the next page of the queue.
   * @returns the first attempt of that page, or null when there is none
   */
  next(): Observable<PendingCorrection | null> {
    return this.moveTo(1).pipe(map(items => items[0] ?? null));
  }

  /**
   * Moves the walk back into the previous page of the queue.
   * @returns the last attempt of that page, or null when there is none
   */
  previous(): Observable<PendingCorrection | null> {
    return this.moveTo(-1).pipe(map(items => items[items.length - 1] ?? null));
  }

  /** Reads the page of the walk again, silently: a failed read keeps the list that was on screen. */
  refresh(): void {
    const scope = this.scope();
    const query = this.query();
    if (!scope || !query) return;
    this.refreshing?.unsubscribe();
    // error-toast-exempt: a silent refresh; the bar keeps its last known list.
    this.refreshing = this.service.page(query, scope).subscribe({
      next: result => this.apply(result),
      error: () => undefined,
    });
  }

  private moveTo(step: 1 | -1): Observable<readonly PendingCorrection[]> {
    const scope = this.scope();
    const query = this.query();
    if (!scope || !query || query.page + step < 0) {
      return of([]);
    }
    this.refreshing?.unsubscribe();
    const target = { ...query, page: query.page + step };
    return this.service.page(target, scope).pipe(
      tap(result => {
        this.query.set(target);
        this.apply(result);
      }),
      map(result => result.items),
    );
  }

  private apply(result: PendingQueuePage): void {
    this.pending.set(result.items);
    this.totalPending.set(result.total);
    this.members.update(
      current => new Set([...current, ...result.items.map(item => item.attemptId)]),
    );
  }
}
