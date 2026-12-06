import { computed, Injectable, signal } from '@angular/core';

/**
 * Which section cards of the page are still reading their files, so the student's loading screen
 * waits for all of them and the course opens complete instead of card by card.
 */
@Injectable()
export class SectionLoadTracker {
  private readonly loading = signal<ReadonlySet<object>>(new Set());
  readonly settled = signal(false);
  readonly busy = computed(() => this.loading().size > 0);

  markSettled(): void {
    this.settled.set(true);
  }

  set(card: object, isLoading: boolean): void {
    if (this.loading().has(card) === isLoading) return;
    const next = new Set(this.loading());
    if (isLoading) next.add(card);
    else next.delete(card);
    this.loading.set(next);
  }
}
