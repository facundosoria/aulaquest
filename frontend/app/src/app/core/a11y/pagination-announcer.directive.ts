import { LiveAnnouncer } from '@angular/cdk/a11y';
import { DestroyRef, Directive, inject } from '@angular/core';
import { GenericPagination } from '@2026-p4-fe/ui';

/** Wait before speaking, so the total of the new page can arrive and quick clicks count as one. */
const ANNOUNCE_DELAY_MS = 300;

/**
 * Announces the range a `GenericPagination` shows ("Mostrando 13–24 de 87 desafíos") after the
 * person changes the page or the page size.
 *
 * The summary of the kit's paginator is not a live region, so a screen reader user who activates
 * "next" gets no sign that the list changed. This says the same text that is on screen, built from
 * the labels the page already passes to the paginator (so it is translated and needs no keys of
 * its own), politely.
 *
 * It listens to `pageChange` and `pageSizeChange`, which the kit emits only when the person acts
 * (`go()` and `setPageSize()`). A page that comes from the URL, a stored view, a filter reset or
 * the data arriving is written by the parent and never emits, so it never speaks without a user
 * action. The text is built after a short delay, from the values at that moment, and quick
 * clicks become one announcement.
 *
 * Use it as `<generic-pagination appAnnouncePagination ...>`.
 */
@Directive({ selector: 'generic-pagination[appAnnouncePagination]' })
export class AnnouncePaginationDirective {
  private readonly pagination = inject(GenericPagination, { self: true });
  private readonly announcer = inject(LiveAnnouncer);
  private timer: ReturnType<typeof setTimeout> | undefined;

  constructor() {
    const changes = [
      this.pagination.page.subscribe(() => this.schedule()),
      this.pagination.pageSize.subscribe(() => this.schedule()),
    ];
    inject(DestroyRef).onDestroy(() => {
      changes.forEach(change => change.unsubscribe());
      this.cancel();
    });
  }

  private schedule(): void {
    this.cancel();
    this.timer = setTimeout(() => {
      this.timer = undefined;
      if (this.pagination.total() > 0) void this.announcer.announce(this.summary(), 'polite');
    }, ANNOUNCE_DELAY_MS);
  }

  private cancel(): void {
    clearTimeout(this.timer);
    this.timer = undefined;
  }

  /** The same summary the paginator draws, as plain text. */
  private summary(): string {
    const pagination = this.pagination;
    const custom = pagination.summaryText();
    if (custom) return custom;
    return [
      pagination.showingLabel(),
      `${pagination.from()}–${pagination.to()}`,
      pagination.ofLabel(),
      pagination.total(),
      pagination.noun(),
    ]
      .filter(part => part !== '')
      .join(' ');
  }
}
