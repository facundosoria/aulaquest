import { computed, effect, inject, Injectable, signal, untracked } from '@angular/core';

import { HttpGenericService, skipErrorToast } from '../../../../../core/http';

import { TimelineItem, TimelinePage } from '../evidence-panel.models';
import { EVIDENCE_MAX_LIMIT, evidenceTimelineEndpoint } from '../evidence-panel.service';

/** Route-scoped metadata only: hydrate each page once, then filter without HTTP or payload reads. */
@Injectable()
export class EvidenceTimelineSnapshot {
  private readonly http = inject(HttpGenericService);
  private readonly request = signal<{ attemptId: string; cursor: string | null } | undefined>(
    undefined,
  );
  private readonly page = this.http.resource<TimelinePage>(() => {
    const request = this.request();
    return request
      ? {
          url: evidenceTimelineEndpoint(request.attemptId),
          params: {
            limit: EVIDENCE_MAX_LIMIT,
            include_registrations: 'true',
            ...(request.cursor ? { cursor: request.cursor } : {}),
          },
          // A failed page is explained by the timeline callout with Retry, not by a toast.
          context: skipErrorToast(),
        }
      : undefined;
  });
  readonly items = signal<readonly TimelineItem[]>([]);
  readonly complete = signal(false);
  readonly error = computed(() => this.page.error());
  readonly loading = computed(
    () => Boolean(this.request()) && !this.complete() && !this.error() && !this.cursorError(),
  );
  private readonly seenIds = new Set<string>();
  private readonly seenCursors = new Set<string>();
  readonly cursorError = signal(false);
  private consumedPage: TimelinePage | undefined;

  constructor() {
    effect(() => {
      // Only completed responses can advance hydration. Cache writes must not subscribe this effect.
      if (this.page.status() !== 'resolved') return;
      const page = this.page.value();
      if (!page || page === this.consumedPage) return;
      untracked(() => {
        const request = this.request();
        if (!request) return;
        this.consumedPage = page;
        const additions = page.items.filter(item => {
          if (this.seenIds.has(item.eventId)) return false;
          this.seenIds.add(item.eventId);
          return true;
        });
        this.items.update(items => [...items, ...additions]);
        if (page.nextCursor === null) {
          this.complete.set(true);
        } else if (this.seenCursors.has(page.nextCursor)) {
          this.cursorError.set(true);
        } else {
          this.seenCursors.add(page.nextCursor);
          this.request.set({ attemptId: request.attemptId, cursor: page.nextCursor });
        }
      });
    });
  }

  select(attemptId: string | undefined): void {
    if (attemptId === this.request()?.attemptId) return;
    this.items.set([]);
    this.complete.set(false);
    this.cursorError.set(false);
    this.seenIds.clear();
    this.seenCursors.clear();
    this.request.set(attemptId ? { attemptId, cursor: null } : undefined);
  }

  retry(): void {
    if (this.cursorError()) {
      this.reload(this.request()?.attemptId);
    } else {
      this.page.reload();
    }
  }

  reload(attemptId: string | undefined): void {
    this.select(undefined);
    this.select(attemptId);
    // The same first-page URL can otherwise retain its old resolved resource value.
    this.page.reload();
  }
}
