import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericInput,
  GenericPagination,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE_OPTIONS } from '../../../../core/pagination';
import { ToastService } from '../../../../core/services/toast.service';
import { ExportService } from '../../../../core/services/export.service';
import { pollEvery } from '../../../../core/utils/poll-every';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { COURSES_POLL_FAST_MS } from '../../data-access/courses-poll';
import { CoursesService } from '../../data-access/courses.service';
import { userErrorMessage } from '../../data-access/http-error.utils';
import { RosterFacade } from '../../data-access/roster.facade';
import { RosterUploadFacade } from '../../data-access/roster-upload.facade';
import { RosterUploadOutcome } from '../../data-access/roster-upload.models';
import { RosterTableComponent } from '../../ui/roster-table/roster-table.component';
import { RosterUploadModalComponent } from '../../ui/roster-upload-modal/roster-upload-modal.component';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';

/**
 * Container page to consult the official roster of a cohort.
 * Orchestrates the real-time search, pagination and async UI states
 * (loading / error / empty) through the RosterFacade, delegating the table
 * rendering to the presentational RosterTableComponent.
 */
@Component({
  selector: 'app-cohort-roster-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericInput,
    GenericPagination,
    GenericSpinner,
    RosterTableComponent,
    RosterUploadModalComponent,
    TPipe,
  ],
  providers: [RosterUploadFacade],
  template: `
    <section class="roster-page">
      <header class="page-header">
        <div class="page-titles">
          <h1>{{ 'courses.roster.title' | t }}</h1>
          <p class="page-subtitle">{{ 'courses.roster.subtitle' | t }}</p>
        </div>
      </header>

      <div class="search-bar">
        <generic-input
          [label]="'courses.roster.searchLabel' | t"
          [placeholder]="'courses.roster.searchPlaceholder' | t"
          [value]="searchTerm()"
          (valueChange)="onSearchChange($event)"
        />
        <p class="search-hint">{{ 'courses.roster.searchHint' | t }}</p>
      </div>

      <main class="roster-section" aria-live="polite">
        @if (facade.isFirstLoad()) {
          <div
            class="state-container"
            [attr.aria-label]="'courses.roster.loadingAria' | t"
            aria-busy="true"
          >
            <generic-spinner [label]="'courses.roster.loading' | t" />
          </div>
        } @else if (error()) {
          <generic-callout tone="danger" [title]="'courses.roster.errorTitle' | t">
            <p>
              {{ errorMessage() }}
            </p>
            <div class="retry-action">
              <generic-button variant="ghost" size="sm" (click)="reloadRoster()">
                {{ 'common.actions.retry' | t }}
              </generic-button>
            </div>
          </generic-callout>
        } @else if (isEmpty()) {
          <generic-empty-state
            [title]="
              (hasActiveSearch() ? 'courses.roster.noResultsTitle' : 'courses.roster.emptyTitle')
                | t
            "
            [description]="emptyStateDescription()"
          />
          @if (!hasActiveSearch() && canWrite()) {
            <div class="empty-action">
              <generic-button variant="primary" size="sm" (click)="openUploadModal()">
                {{ 'courses.roster.import' | t }}
              </generic-button>
              <generic-button
                variant="ghost"
                size="sm"
                [disabled]="isExporting()"
                (click)="exportRoster()"
              >
                {{ (isExporting() ? 'courses.roster.exporting' : 'courses.roster.export') | t }}
              </generic-button>
            </div>
          }
        } @else {
          <div class="roster-toolbar">
            <p class="table-summary">
              {{ 'courses.roster.summary' | t: { count: totalElements() } }}
            </p>
            <div class="toolbar-actions">
              @if (canWrite()) {
                <generic-button
                  type="button"
                  variant="primary"
                  size="sm"
                  (click)="openUploadModal()"
                >
                  {{ 'courses.roster.import' | t }}
                </generic-button>
                <generic-button
                  type="button"
                  variant="ghost"
                  size="sm"
                  [disabled]="isExporting()"
                  (click)="exportRoster()"
                >
                  {{ (isExporting() ? 'courses.roster.exporting' : 'courses.roster.export') | t }}
                </generic-button>
              }
            </div>
          </div>

          <app-roster-table [students]="students()" />

          @if (totalElements() > pageSizeOptions[0]) {
            <generic-pagination
              appAnnouncePagination
              class="pagination"
              [page]="page()"
              (pageChange)="goToPage($event)"
              [(pageSize)]="pageSize"
              (pageSizeChange)="goToPage(0)"
              [pageSizeOptions]="pageSizeOptions"
              allowCustomPageSize
              [total]="totalElements()"
              [noun]="'courses.roster.paginationNoun' | t"
              [showingLabel]="'common.pagination.showing' | t"
              [ofLabel]="'common.pagination.of' | t"
              [pageSizeLabel]="'common.pagination.pageSize' | t"
              [navLabel]="'common.pagination.nav' | t"
              [previousLabel]="'common.pagination.previous' | t"
              [nextLabel]="'common.pagination.next' | t"
              [pageLabel]="'common.pagination.page' | t"
            />
          }
        }
      </main>

      @if (isUploadModalOpen()) {
        <app-roster-upload-modal
          [readOnly]="!canWrite()"
          [manualSubmitting]="upload.isManualSubmitting()"
          [manualError]="upload.manualError()"
          [manualSuccess]="upload.manualSuccess()"
          [manualResult]="upload.manualResult()"
          [csvSubmitting]="upload.isCsvSubmitting()"
          [csvError]="upload.csvError()"
          [csvSuccess]="upload.csvSuccess()"
          [csvSummary]="upload.csvSummary()"
          (manualSubmitted)="submitManual($event)"
          (csvSubmitted)="submitCsv($event)"
          (summaryDismissed)="upload.clearCsvSummary()"
          (fileChanged)="upload.clearCsvMessages()"
          (cancelled)="closeUploadModal()"
        />
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
      padding: 1.5rem;
      background-color: var(--bg-app);
      min-height: 100vh;
    }

    .roster-page {
      display: grid;
      gap: 1.5rem;
      max-width: 68rem;
      margin: 0 auto;
    }

    .page-header {
      display: flex;
      align-items: flex-start;
      justify-content: space-between;
      gap: 1.5rem;
      padding-bottom: 1.25rem;
      border-bottom: 1px solid var(--border-subtle, #c4b396);
    }

    .page-titles h1 {
      margin: 0 0 0.35rem;
      font-size: 1.5rem;
      color: var(--text-primary, #1e1913);
    }

    .page-subtitle {
      margin: 0;
      font-size: 0.9375rem;
      color: var(--text-muted, #3a342c);
    }

    .search-bar {
      display: grid;
      gap: 0.375rem;
    }

    .search-hint {
      font-size: 0.8125rem;
      color: var(--text-muted, #3a342c);
    }

    .roster-section {
      min-height: 16rem;
    }

    .state-container {
      display: flex;
      justify-content: center;
      align-items: center;
      padding: 4rem 1rem;
    }

    .roster-toolbar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
      margin-bottom: 0.75rem;
    }

    .toolbar-actions {
      display: flex;
      gap: 0.5rem;
      align-items: center;
    }

    .empty-action {
      display: flex;
      justify-content: center;
      gap: 0.6rem;
      margin-top: 1rem;
    }

    .table-summary {
      margin: 0;
      font-size: 0.875rem;
      color: var(--text-muted, #3a342c);
    }

    .retry-action {
      margin-top: 0.75rem;
    }

    .pagination {
      display: flex;
      justify-content: center;
      padding-block: var(--space-4);
    }

    @media (max-width: 40rem) {
      .page-header {
        align-items: stretch;
        flex-direction: column;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortRosterPageComponent {
  readonly facade = inject(RosterFacade);
  /** State and mutations of the shared manual/CSV upload modal. */
  readonly upload = inject(RosterUploadFacade);
  private readonly coursesService = inject(CoursesService);
  /** Saves the generated files: the shared download of core (audit #1314, B-02). */
  private readonly exportService = inject(ExportService);
  private readonly cohortFacade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);

  /**
   * Cohort identifier taken from the route parameter. The cohort layout nests
   * this page under `:cohortId`, so that is the name `withComponentInputBinding`
   * resolves; `courseId` is retained as an alias for the former top-level
   * `:courseId/roster` route shape.
   */
  readonly cohortId = input<string>();
  readonly courseId = input<string>();

  /** Whether the user has write permissions in the active cohort. */
  readonly canWrite = this.cohortFacade.canWrite;

  /** True while the CSV export request is in flight. */
  readonly isExporting = signal(false);

  /** Whether the shared manual/CSV upload modal is visible. */
  readonly isUploadModalOpen = signal(false);

  /**
   * How many times the roster was refetched after an upload; asserted by the specs.
   */
  readonly rosterReloadCount = signal(0);

  /**
   * Students enrolled by other professors or by an invitation show up without F5: the roster is
   * read again in the background, keeping the rows on screen, except while an upload is open.
   */
  private readonly keepFresh = pollEvery(() => this.facade.reload(), {
    intervalMs: COURSES_POLL_FAST_MS,
    isBusy: () => this.isLoading() || this.isUploadModalOpen(),
  });

  constructor() {
    effect(() =>
      this.facade.setCohortId(
        this.cohortId() ?? this.courseId() ?? this.cohortFacade.cohort()?.id ?? '',
      ),
    );
  }

  readonly students = this.facade.students;
  readonly searchTerm = this.facade.searchTerm;
  readonly page = this.facade.page;
  readonly totalPages = this.facade.totalPages;
  readonly totalElements = this.facade.totalElements;
  readonly pageSize = this.facade.pageSize;
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  readonly isLoading = this.facade.isLoading;
  readonly error = this.facade.error;
  readonly isEmpty = this.facade.isEmpty;
  readonly hasActiveSearch = this.facade.hasActiveSearch;

  /** Never the backend `detail` or `title`: the code text, the agreed type text, or the screen's. */
  readonly errorMessage = computed<string>(() => {
    this.i18n.lang();
    return userErrorMessage(this.error(), this.i18n, this.i18n.t('courses.roster.loadError'));
  });

  readonly emptyStateDescription = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.facade.hasActiveSearch()
        ? 'courses.roster.noResultsDescription'
        : 'courses.roster.emptyDescription',
    );
  });

  onSearchChange(term: string): void {
    this.facade.setSearch(term);
  }

  goToPage(page: number): void {
    this.facade.goToPage(page);
  }

  reloadRoster(): void {
    this.facade.reload();
  }

  /**
   * Downloads the full official roster as a CSV file. A one-off action: a failure is one toast
   * with this screen's text, and the request skips the global one.
   */
  exportRoster(): void {
    const cohortId = this.facade.cohortId();
    if (!cohortId || this.isExporting()) {
      return;
    }
    this.isExporting.set(true);

    this.coursesService
      .exportCohortRosterCsv(cohortId)
      .pipe(finalize(() => this.isExporting.set(false)))
      .subscribe({
        next: blob => {
          this.exportService.saveBlob(blob, `padron-${cohortId}.csv`);
        },
        error: (err: unknown) => {
          this.toast.error(
            this.i18n.t('courses.roster.exportErrorTitle'),
            userErrorMessage(err, this.i18n, this.i18n.t('courses.roster.exportError')),
          );
        },
      });
  }

  /** Opens the shared upload modal so the professor can import students. */
  openUploadModal(): void {
    if (this.canWrite()) {
      // A previous attempt must not colour a fresh one.
      this.upload.reset();
      this.isUploadModalOpen.set(true);
    }
  }

  /** Enrolls one student through the manual channel of the upload modal. */
  submitManual(email: string): void {
    this.upload
      .enrollManually(this.facade.cohortId(), email)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(outcome => {
        if (outcome) this.onUploadCompleted(outcome);
      });
  }

  /** Imports a roster file through the CSV channel of the upload modal. */
  submitCsv(file: File): void {
    this.upload
      .importCsv(this.facade.cohortId(), file)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(outcome => {
        if (outcome) this.onUploadCompleted(outcome);
      });
  }

  /**
   * Refreshes the roster listing after a successful upload.
   *
   * Only refetches when the channel actually added students: a CSV made of
   * duplicates or invalid rows leaves the listing untouched, and an extra
   * request would only cost the professor a loading flash.
   */
  onUploadCompleted(outcome: RosterUploadOutcome): void {
    this.closeUploadModal();
    const addedCount = outcome.result.addedCount;
    if (addedCount > 0) {
      this.rosterReloadCount.update(count => count + 1);
      const msg =
        outcome.channel === 'CSV'
          ? this.i18n.t('courses.roster.addedCsv', { count: addedCount })
          : this.i18n.t('courses.roster.addedManual', { email: outcome.email });
      this.toast.success(msg);
      this.facade.reload();
      return;
    }
    // Both channels report 0 additions for the same reason: the email was
    // already held by the cohort, so nothing was written and the listing is
    // still accurate.
    const noneMsg =
      outcome.channel === 'CSV'
        ? this.i18n.t('courses.roster.noneAddedCsv')
        : this.i18n.t('courses.roster.noneAddedManual', { email: outcome.email });
    this.toast.info(noneMsg);
  }

  /** Closes the upload modal, resetting the upload state first. */
  closeUploadModal(): void {
    this.upload.reset();
    this.isUploadModalOpen.set(false);
  }
}
