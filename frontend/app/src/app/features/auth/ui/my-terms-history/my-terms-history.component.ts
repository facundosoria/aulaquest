import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericPagination,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { LocalDateTimePipe } from '../../../../core/format';
import { TPipe } from '../../../../core/i18n';
import { TermsAcceptanceEventType } from '../../../../core/models/auth.model';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { TermsNoticeSyncService } from '../../data-access/terms-notice-sync.service';
import { TermsService } from '../../data-access/terms.service';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';

/** The caller's own ACCEPTED/REVOKED terms acceptance log, newest first (DEC-T13/T14). */
@Component({
  selector: 'app-my-terms-history',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    LocalDateTimePipe,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericPagination,
    GenericSpinner,
    HelpHintComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './my-terms-history.component.html',
  styleUrls: ['./my-terms-history.component.css', '../../../../shared/ui/security-row.css'],
})
export class MyTermsHistoryComponent {
  private readonly termsService = inject(TermsService);
  private readonly termsSync = inject(TermsNoticeSyncService);

  protected readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  protected readonly page = signal(0);
  /** Badge colour of an event: accepted is good, withdrawn is not, and a voided one is neither. */
  protected tone(type: TermsAcceptanceEventType): 'success' | 'danger' | 'neutral' {
    if (type === 'ACCEPTED') return 'success';
    return type === 'REVOKED' ? 'danger' : 'neutral';
  }

  /** First event on the page being shown, 1-based. */
  protected setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }

  protected rangeFrom(): number {
    return this.page() * this.pageSize() + 1;
  }

  /** Last event on the page being shown, 1-based. */
  protected rangeTo(total: number): number {
    return Math.min((this.page() + 1) * this.pageSize(), total);
  }

  protected readonly historyResource = this.termsService.myHistoryResource(
    this.page,
    this.pageSize,
  );

  /** With events to list, the title goes on top and the list runs under it at full width. */
  protected readonly stacked = computed(
    () => !this.historyResource.error() && (this.historyResource.value()?.content.length ?? 0) > 0,
  );

  constructor() {
    // Accepting early, withdrawing or an admin pulling a launch back all add an entry to this log:
    // read it again so the entry shows without reloading the page. Newest first, so the entry lands
    // on the first page: a reader on a later page is taken there (changing the page reads it), one
    // already there gets it read again. The first run only records.
    let seen: string | null = null;
    effect(() => {
      const ticks = `${this.termsService.ownAcceptanceChanges()}:${this.termsSync.serverChanges()}`;
      if (seen !== null && ticks !== seen) {
        untracked(() => {
          if (this.page() === 0) this.historyResource.reload();
          else this.page.set(0);
        });
      }
      seen = ticks;
    });
  }
}
