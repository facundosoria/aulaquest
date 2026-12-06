import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';

import { GenericButton, GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { PendingCorrectionQueue } from '../../data-access/pending-correction-queue';
import {
  PendingCorrection,
  pendingReviewCommands,
} from '../../data-access/pending-corrections.service';

/**
 * Where the attempt on screen stands in the professor's queue of corrections: "Pendiente 2 de 7"
 * with the arrows to the neighbours and a way out. It shows only for an attempt that the queue
 * started with, so a review opened any other way looks as before. When the attempt was just
 * corrected it drops out of the pending list; the bar then says so and "next" goes to the one that
 * followed it.
 */
@Component({
  selector: 'app-pending-correction-bar',
  imports: [GenericButton, GenericButtonStyle, GenericIcon, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (visible()) {
      <nav class="bar" [attr.aria-label]="'courses.submissions.queue.nav' | t">
        <div class="attempt-walk">
          <button
            genericButton
            variant="quiet"
            size="sm"
            iconOnly
            type="button"
            [attr.aria-disabled]="canGoPrevious() ? null : 'true'"
            [attr.aria-label]="'courses.submissions.queue.previous' | t"
            (click)="goPrevious()"
          >
            <generic-icon class="previous-icon" name="chevron" [size]="16" label="" />
          </button>
          <span class="position" role="status" aria-atomic="true">
            @if (total() === 0) {
              {{ 'courses.submissions.queue.none' | t }}
            } @else if (isPending()) {
              {{ 'courses.submissions.queue.position' | t: { number: position(), total: total() } }}
            } @else {
              {{ 'courses.submissions.queue.corrected' | t: { count: total() } }}
            }
          </span>
          <button
            genericButton
            variant="quiet"
            size="sm"
            iconOnly
            type="button"
            [attr.aria-disabled]="canGoNext() ? null : 'true'"
            [attr.aria-label]="'courses.submissions.queue.next' | t"
            (click)="goNext()"
          >
            <generic-icon name="chevron" [size]="16" label="" />
          </button>
        </div>
        <generic-button variant="ghost" size="sm" (click)="leave()">
          {{ 'courses.submissions.queue.leave' | t }}
        </generic-button>
      </nav>
    }
  `,
  styleUrl: './pending-correction-bar.component.css',
})
export class PendingCorrectionBarComponent {
  private readonly queue = inject(PendingCorrectionQueue);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  /** The attempt the review screen shows. */
  readonly attemptId = input<string | null | undefined>();

  readonly visible = computed(() => this.queue.isMember(this.attemptId()));
  /** Attempts of the whole queue, not only of the page the walk is on. */
  readonly total = this.queue.total;
  private readonly index = computed(() =>
    this.queue.items().findIndex(item => item.attemptId === this.attemptId()),
  );
  readonly isPending = computed(() => this.index() >= 0);
  readonly position = computed(() => this.queue.offset() + this.index() + 1);

  /** Last place the attempt held in the list: where its neighbours are once it is corrected. */
  private readonly lastIndex = signal(0);

  readonly previous = computed<PendingCorrection | null>(() => {
    const items = this.queue.items();
    const at = this.isPending() ? this.index() : this.lastIndex();
    return items[at - 1] ?? null;
  });

  readonly next = computed<PendingCorrection | null>(() => {
    const items = this.queue.items();
    // A corrected attempt left the list, so the one that followed it now sits where it was.
    return (this.isPending() ? items[this.index() + 1] : items[this.lastIndex()]) ?? null;
  });

  /** A neighbour in the page on screen, or in the page before it. */
  readonly canGoPrevious = computed(() => !!this.previous() || this.queue.hasPreviousPage());
  readonly canGoNext = computed(() => !!this.next() || this.queue.hasNextPage());

  constructor() {
    // Each attempt of the walk re-reads what is pending, so the ones corrected meanwhile drop out.
    effect(() => {
      if (this.visible()) {
        this.attemptId();
        untracked(() => this.queue.refresh());
      }
    });
    effect(() => {
      const index = this.index();
      if (index >= 0) this.lastIndex.set(index);
    });
  }

  /** Opens the attempt before this one, reading the previous page of the queue when it is the first. */
  goPrevious(): void {
    const neighbour = this.previous();
    if (neighbour) {
      this.open(neighbour);
    } else if (this.queue.hasPreviousPage()) {
      // error-toast-exempt: a failed page read leaves the bar where it was; the button stays usable.
      this.queue
        .previous()
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: item => this.open(item),
          error: () => undefined,
        });
    }
  }

  /** Opens the attempt after this one, reading the next page of the queue when it is the last. */
  goNext(): void {
    const neighbour = this.next();
    if (neighbour) {
      this.open(neighbour);
    } else if (this.queue.hasNextPage()) {
      // error-toast-exempt: a failed page read leaves the bar where it was; the button stays usable.
      this.queue
        .next()
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: item => this.open(item),
          error: () => undefined,
        });
    }
  }

  open(item: PendingCorrection | null): void {
    if (!item) return;
    const cohortId = this.queue.cohortId();
    void this.router.navigate(pendingReviewCommands(item), {
      queryParams: cohortId ? { cohortId } : {},
      state: { studentName: item.studentName },
    });
  }

  leave(): void {
    const cohortId = this.queue.cohortId();
    this.queue.clear();
    void this.router.navigate(cohortId ? ['/courses', cohortId, 'submissions'] : ['/courses']);
  }
}
