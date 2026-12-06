import { signal } from '@angular/core';

import { vi } from 'vitest';

import { TimelineItem, TimelinePage } from '../evidence-panel.models';

/** Metadata-only stand-in for container tests that stub the authorized reader. */
export class EvidenceTimelineSnapshotStub {
  readonly items = signal<readonly TimelineItem[]>([]);
  readonly loading = signal(false);
  readonly complete = signal(false);
  readonly error = signal<unknown>(undefined);
  readonly cursorError = signal(false);
  private attemptId: string | undefined;

  readonly select = vi.fn((id: string | undefined) => {
    if (id === this.attemptId) return;
    this.attemptId = id;
    this.items.set([]);
    this.complete.set(false);
  });
  readonly retry = vi.fn();

  append(page: TimelinePage): void {
    this.items.update(items => [...items, ...page.items]);
    this.complete.set(page.nextCursor === null);
  }
}
