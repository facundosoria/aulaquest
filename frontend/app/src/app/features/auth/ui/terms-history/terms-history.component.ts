import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericDrawer,
  GenericEmptyState,
  GenericListItem,
  GenericPagination,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { valueOr } from '../../../../core/http';
import { TPipe } from '../../../../core/i18n';
import { Role, TermsHistoryPageResponse } from '../../../../core/models/auth.model';
import { TermsSectionChangeComponent } from '../terms-section-change/terms-section-change.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { LegalTextComponent } from '../../../../core/ui/legal-text/legal-text.component';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { TermsService } from '../../data-access/terms.service';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';

/**
 * Collapsed-by-default list of every terms version: the current one first, then the retired
 * ones (DEC-T14). Each row is just its title and opens a drawer with its own full text, the
 * retired ones fetched lazily. The current version's drawer can also offer accepting it (when the
 * person has an older one accepted) and withdrawing the acceptance. Not a primary navigation
 * item — just a transparency section in the profile.
 */
@Component({
  selector: 'app-terms-history',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericButtonStyle,
    AnnouncePaginationDirective,
    GenericCallout,
    GenericDrawer,
    GenericEmptyState,
    GenericListItem,
    GenericPagination,
    GenericSpinner,
    HelpHintComponent,
    LegalTextComponent,
    TermsSectionChangeComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './terms-history.component.html',
  styleUrls: ['./terms-history.component.css', '../../../../shared/ui/security-row.css'],
})
export class TermsHistoryComponent {
  private readonly termsService = inject(TermsService);

  /** Section shown when a version is opened. */
  readonly role = input.required<Role>();
  /** Adds "withdraw my acceptance" to the footer of the current version's drawer. */
  readonly revocable = input(false);
  /** The person asked to withdraw their acceptance; the drawer is already closed by then. */
  readonly revokeRequested = output<void>();
  /** Adds "accept this version" to the footer of the current version's drawer. */
  readonly acceptable = input(false);
  /** The acceptance is on its way: the button waits. */
  readonly accepting = input(false);
  /** The person asked to accept the current version; the drawer is already closed by then. */
  readonly acceptRequested = output<void>();
  /** The current version's drawer was opened: reading it counts as having seen it. */
  readonly currentOpened = output<void>();

  protected readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  protected readonly page = signal(0);
  protected readonly historyResource = this.termsService.historyResource(this.page, this.pageSize);
  protected readonly currentTerms = this.termsService.currentTermsResource();
  /** The page of retired versions; undefined while it loads or when it failed (see its callout). */
  protected readonly historyPage = computed(() => valueOr(this.historyResource, undefined));
  /**
   * The rows of the page being shown. Only retired versions: the current one is listed apart, so
   * it shows once even if the history ever returned it too. Empty while a page loads, so rows of
   * another page are never shown (or opened) in its place.
   */
  protected readonly retiredRows = computed(() =>
    (this.historyPage()?.content ?? []).filter(entry => entry.status === 'RETIRED'),
  );
  /**
   * The last page that arrived, kept while another one loads. It only holds the layout and the
   * pager (with the focus on it) in place on a page change; the rows always come from the page
   * being shown.
   */
  protected readonly pagerPage = linkedSignal<
    { value: TermsHistoryPageResponse | undefined; loading: boolean },
    TermsHistoryPageResponse | undefined
  >({
    source: () => ({ value: this.historyPage(), loading: this.historyResource.isLoading() }),
    computation: (source, previous) =>
      source.value ?? (source.loading ? previous?.value : undefined),
  });
  /** The current version, listed first on the first page only. */
  protected readonly shownCurrent = computed(() =>
    this.page() === 0 ? this.currentTerms.value() : undefined,
  );
  /** With versions to list, the title goes on top and the list runs under it at full width. */
  protected readonly stacked = computed(
    () => !!this.shownCurrent() || (this.pagerPage()?.content.length ?? 0) > 0,
  );

  /** Every version the person can open: the retired ones plus the current one. */
  protected readonly totalVersions = computed(
    () => (this.historyPage()?.totalElements ?? 0) + (this.currentTerms.value() ? 1 : 0),
  );

  protected readonly currentOpen = signal(false);
  /** The newest retired version, the one the current one replaced; read when the current opens. */
  private readonly previousCode = computed(() =>
    this.page() === 0 ? (this.retiredRows()[0]?.versionCode ?? null) : null,
  );
  protected readonly previousResource = this.termsService.versionResource(() =>
    this.currentOpen() ? this.previousCode() : null,
  );
  /** What the current version is compared with; a failed read only leaves out the comparison. */
  protected readonly previousDoc = computed(() => valueOr(this.previousResource, undefined));
  protected readonly openVersionCode = signal<string | null>(null);
  protected readonly versionResource = this.termsService.versionResource(this.openVersionCode);

  /** First retired version on the page being shown, 1-based. */
  protected setPageSize(size: number): void {
    this.pageSize.set(size);
    this.page.set(0);
  }

  protected rangeFrom(): number {
    return this.page() * this.pageSize() + 1;
  }

  /** Last retired version on the page being shown, 1-based. */
  protected rangeTo(totalRetired: number): number {
    return Math.min((this.page() + 1) * this.pageSize(), totalRetired);
  }

  protected openCurrent(): void {
    this.currentOpen.set(true);
    this.currentOpened.emit();
  }

  /** Closes the drawer, like the withdrawal does: the outcome shows on the page, not over it. */
  protected accept(): void {
    this.currentOpen.set(false);
    this.acceptRequested.emit();
  }

  protected closeCurrent(): void {
    this.currentOpen.set(false);
  }

  /** Closes the drawer before asking: the confirmation opens over the page, not over the drawer. */
  protected revoke(): void {
    this.currentOpen.set(false);
    this.revokeRequested.emit();
  }

  protected openVersion(versionCode: string): void {
    this.openVersionCode.set(versionCode);
  }

  protected closeVersion(): void {
    this.openVersionCode.set(null);
  }
}
