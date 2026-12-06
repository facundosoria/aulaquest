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
import { Router } from '@angular/router';
import { finalize } from 'rxjs';

import {
  ArcadeTone,
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCellName,
  GenericDropdown,
  GenericEmptyState,
  GenericIcon,
  type GenericMenuItem,
  GenericModal,
  GenericPagination,
  GenericPopover,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { valueOr } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../core/pagination';
import { ApiError, hasAgreedMessage } from '../../../../core/models/problem-details.model';
import { ExportService } from '../../../../core/services/export.service';
import { ToastService } from '../../../../core/services/toast.service';
import { pollEvery } from '../../../../core/utils/poll-every';
import { cohortExportFileName } from '../../data-access/cohort-export-file-name';
import { COURSES_POLL_FAST_MS } from '../../data-access/courses-poll';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { cohortDisplayName } from '../../data-access/cohort-settings.models';
import {
  canResendInvitation,
  InvitationRosterEntry,
  InvitationStatus,
  INVITATION_STATUS_FILTER_VALUES,
  INVITATION_STATUS_LABEL_KEYS,
  INVITATION_STATUS_TONES,
  invitationEntryName,
  invitationSentLabel,
  statusCount,
} from '../../data-access/cohort-invitations.models';
import { cohortSearchTerm } from '../../data-access/cohort-participant.models';
import { CoursesService } from '../../data-access/courses.service';

/** Pause after the last keystroke before the roster is queried. */
const SEARCH_DEBOUNCE_MS = 300;

/** Presentational row of the panel table. */
interface InvitationRow {
  entry: InvitationRosterEntry;
  studentNumber: string;
  name: string;
  email: string;
  sentLabel: string;
  statusLabel: string;
  statusTone: ArcadeTone;
  reason: string;
  attempts: string;
  canResend: boolean;
}

/**
 * Professor panel of the cohort invitations: summary counters, status filter,
 * "sent X ago" with the unconfirmed queue rule, per-row resend, bulk send for
 * the not-invited yet and the CSV export of the mails that did not arrive.
 *
 * Courses is the source of truth of every status; the panel only mirrors it.
 */
@Component({
  selector: 'app-cohort-invitations-page',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCellName,
    GenericDropdown,
    GenericEmptyState,
    GenericIcon,
    GenericModal,
    GenericPagination,
    GenericPopover,
    GenericSearchField,
    GenericSelect,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    TPipe,
    OverlayFocusDirective,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './cohort-invitations-page.component.html',
  styleUrl: './cohort-invitations-page.component.css',
})
export class CohortInvitationsPageComponent {
  private readonly facade = inject(CohortContextFacade);
  private readonly service = inject(CoursesService);
  /** Saves the generated files: the shared download of core (audit #1314, B-02). */
  private readonly exportService = inject(ExportService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);

  /** Cohort identifier taken from the `:cohortId` route parameter. */
  readonly cohortId = input<string>();

  readonly canWrite = this.facade.canInviteProfessors;

  readonly search = signal('');
  /** `search` once typing paused; only this one reaches the roster request. */
  private readonly appliedSearch = signal('');
  private searchTimer: ReturnType<typeof setTimeout> | undefined;
  readonly page = signal(0);
  readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;
  readonly statusFilter = signal<InvitationStatus | 'ALL'>('ALL');

  readonly statusOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'ALL', label: this.i18n.t('cohort.invitations.status.all') },
      ...INVITATION_STATUS_FILTER_VALUES.map(status => ({
        value: status,
        label: this.i18n.t(INVITATION_STATUS_LABEL_KEYS[status]),
      })),
    ];
  });

  private readonly effectiveCohortId = computed(
    () => this.cohortId() ?? this.facade.cohort()?.id ?? '',
  );

  private readonly rosterResource = this.service.getCohortInvitationRosterResource(
    () => this.effectiveCohortId(),
    () => this.appliedSearch(),
    () => this.page(),
    () => this.pageSize(),
    () => this.statusFilter(),
  );

  private readonly summaryResource = this.service.getInvitationSummaryResource(() =>
    this.effectiveCohortId(),
  );

  // `value()` throws while a resource is in error: every read goes through `valueOr`.
  readonly entries = computed<InvitationRosterEntry[]>(
    () => valueOr(this.rosterResource, undefined)?.content ?? [],
  );
  readonly totalElements = computed(
    () => valueOr(this.rosterResource, undefined)?.totalElements ?? 0,
  );
  readonly totalPages = computed(() => valueOr(this.rosterResource, undefined)?.totalPages ?? 0);
  readonly isLoading = computed(
    () => this.rosterResource.isLoading() || this.summaryResource.isLoading(),
  );
  /** Nothing to show yet: a background read keeps the list on screen instead. */
  readonly isFirstLoad = computed(
    () => this.rosterResource.isLoading() && !this.rosterResource.hasValue(),
  );

  /**
   * Students accepting or bouncing an invitation change the list while it is open: it is read again
   * in the background, keeping the rows on screen, except while a send is being confirmed or runs.
   */
  private readonly keepFresh = pollEvery(() => this.reload(), {
    intervalMs: COURSES_POLL_FAST_MS,
    isBusy: () =>
      this.isLoading() || this.confirmSendOpen() || this.isLoadingActions() || this.isResending(),
  });
  /** The list failed: the region shows the error. A failed summary alone keeps the list. */
  readonly error = computed(() => this.rosterResource.error());
  /** Only the summary line failed: a callout in its place, with the list still visible. */
  readonly summaryFailed = computed(
    () => !this.summaryResource.isLoading() && this.summaryResource.error() !== undefined,
  );
  readonly hasActiveSearch = computed(
    () => cohortSearchTerm(this.search()).trim().length > 0 || this.statusFilter() !== 'ALL',
  );
  readonly isEmpty = computed(
    () => !this.isLoading() && !this.error() && this.entries().length === 0,
  );

  readonly summary = computed(() => valueOr(this.summaryResource, undefined));

  readonly errorMessage = computed(() => {
    this.i18n.lang();
    return backendErrorMessage(this.error(), this.i18n.t('cohort.invitations.errors.loadFailed'));
  });

  /**
   * Compact summary band: everyone on the roster, the enrolled ones, the ones with an invitation
   * on its way or already used to register, and the expired links.
   */
  readonly summaryStats = computed(() => {
    this.i18n.lang();
    const current = this.summary();
    const label = (key: string): string => this.i18n.t(`cohort.invitations.summary.stats.${key}`);
    return [
      { id: 'total', label: label('total'), value: current?.total ?? 0 },
      { id: 'enrolled', label: label('enrolled'), value: statusCount(current, 'ENROLLED') },
      {
        id: 'invited',
        label: label('invited'),
        value:
          statusCount(current, 'PENDING_SEND') +
          statusCount(current, 'QUEUED') +
          statusCount(current, 'SENT') +
          statusCount(current, 'REGISTERED'),
      },
      { id: 'expired', label: label('expired'), value: current?.expiredCount ?? 0 },
    ];
  });

  /** Whether the filters panel is open. */
  readonly filtersOpen = signal(false);

  /** Accessible name of the filters button, saying when the status filter is on. */
  readonly filtersButtonLabel = computed(() => {
    this.i18n.lang();
    return this.statusFilter() === 'ALL'
      ? this.i18n.t('cohort.invitations.filtersButton')
      : this.i18n.t('cohort.invitations.filtersButtonActive', { count: 1 });
  });

  /** Wall clock for the "sent X ago" labels, refreshed so they never freeze. */
  private readonly now = signal(Date.now());

  readonly rows = computed<InvitationRow[]>(() => {
    const now = this.now();
    const lang = this.i18n.lang();
    const locale = lang === 'es' ? 'es-AR' : lang === 'pt' ? 'pt-BR' : 'en';
    return this.entries().map(entry => ({
      entry,
      studentNumber: entry.studentNumber ?? '—',
      name: invitationEntryName(entry),
      email: entry.institutionalEmail,
      sentLabel: invitationSentLabel(
        entry,
        now,
        locale,
        this.i18n.t('cohort.invitations.sent.unconfirmed'),
      ),
      statusLabel: entry.invitationStatus
        ? this.i18n.t(INVITATION_STATUS_LABEL_KEYS[entry.invitationStatus])
        : this.i18n.t(INVITATION_STATUS_LABEL_KEYS.NOT_INVITED),
      statusTone: entry.invitationStatus
        ? INVITATION_STATUS_TONES[entry.invitationStatus]
        : INVITATION_STATUS_TONES.NOT_INVITED,
      reason: entry.bounceReason ?? entry.skipReason ?? '—',
      attempts:
        entry.sendAttempts === null || entry.sendAttempts === undefined
          ? '—'
          : String(entry.sendAttempts),
      canResend: canResendInvitation(entry),
    }));
  });

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string => this.i18n.t(`cohort.invitations.columns.${key}`);
    return [
      // Name, student number and email identify the person together: one column.
      { key: 'participant', header: header('participant') },
      { key: 'status', header: header('status') },
      { key: 'sent', header: header('sent'), priority: 'secondary' },
      { key: 'attempts', header: header('attempts'), align: 'right', priority: 'secondary' },
      { key: 'reason', header: header('reason'), priority: 'secondary' },
      { key: 'actions', header: header('actions'), align: 'right' },
    ];
  });

  /** Flat rows for the table with presentation strings, status tone and resend permission. */
  readonly tableRows = computed<GenericTableRow[]>(() =>
    this.rows().map(row => ({
      id: row.entry.id,
      studentNumber: row.studentNumber,
      name: row.name,
      email: row.email,
      identity: [row.studentNumber, row.email].filter(part => part && part !== '—').join(' · '),
      sent: row.sentLabel,
      status: row.statusLabel,
      tone: row.statusTone,
      reason: row.reason,
      attempts: row.attempts,
      canResend: row.canResend,
    })),
  );

  readonly isLoadingActions = signal(false);
  /** A single-entry resend is in flight: the row menu says so instead of looking idle. */
  readonly isResending = signal(false);

  /** "Más acciones" of the header: the export of the mails that did not arrive. */
  readonly headerMenuItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [
      {
        id: 'export',
        label: this.i18n.t(
          this.isExporting() ? 'cohort.invitations.exporting' : 'cohort.invitations.export',
        ),
        disabled: this.isExporting(),
      },
    ];
  });

  /** ⋮ menu of a row that can be resent. */
  readonly rowMenuItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    return [
      {
        id: 'resend',
        label: this.i18n.t(
          this.isResending() ? 'cohort.invitations.resending' : 'cohort.invitations.resend',
        ),
        disabled: this.isLoadingActions() || this.isResending(),
      },
    ];
  });

  onHeaderAction(item: GenericMenuItem): void {
    if (item.id === 'export') this.exportReport();
  }
  readonly isExporting = signal(false);
  readonly confirmSendOpen = signal(false);
  private readonly toast = inject(ToastService);

  constructor() {
    const clock = setInterval(() => this.now.set(Date.now()), 30_000);
    inject(DestroyRef).onDestroy(() => {
      clearInterval(clock);
      clearTimeout(this.searchTimer);
    });
    // A different cohort means a different roster: restart at page zero.
    effect(() => {
      this.effectiveCohortId();
      this.page.set(0);
    });
  }

  onSearchChange(term: string): void {
    this.search.set(term);
    clearTimeout(this.searchTimer);
    // Below the minimum the roster is not searched; leaving the term unchanged keeps the page.
    const applied = cohortSearchTerm(term);
    if (applied === this.appliedSearch()) return;
    this.page.set(0);
    this.searchTimer = setTimeout(() => this.appliedSearch.set(applied), SEARCH_DEBOUNCE_MS);
  }

  onStatusChange(value: string): void {
    this.statusFilter.set(value as InvitationStatus | 'ALL');
    this.page.set(0);
  }

  /** Strictly typed tone of the status badge from the flat row property. */
  toneOfRow(row: GenericTableRow): ArcadeTone {
    return (row['tone'] as ArcadeTone) ?? INVITATION_STATUS_TONES.NOT_INVITED;
  }

  reload(): void {
    this.rosterResource.reload();
    this.summaryResource.reload();
  }

  openSendConfirmation(): void {
    if (!this.canWrite() || this.isLoadingActions() || this.isResending()) return;
    this.confirmSendOpen.set(true);
  }

  closeSendConfirmation(): void {
    this.confirmSendOpen.set(false);
  }

  /**
   * Invites every roster entry nobody invited yet (backfill). Sending, resending and exporting
   * are one-off actions: each outcome is one toast, and the requests skip the global one.
   */
  sendPending(): void {
    const cohortId = this.effectiveCohortId();
    if (!cohortId || !this.canWrite() || this.isLoadingActions() || this.isResending()) return;

    this.confirmSendOpen.set(false);
    this.isLoadingActions.set(true);
    this.service
      .sendPendingInvitations(cohortId)
      .pipe(finalize(() => this.isLoadingActions.set(false)))
      .subscribe({
        next: response => {
          this.toast.success(
            this.i18n.t('cohort.invitations.actions.sendSuccessTitle'),
            this.i18n.t('cohort.invitations.actions.sendSuccess', { count: response.invited }),
          );
          this.reload();
        },
        // A failed request is the global toast; finalize frees the actions.
        error: () => undefined,
      });
  }

  /** Replaces the link of one entry. */
  resend(row: GenericTableRow): void {
    const cohortId = this.effectiveCohortId();
    const entryId = typeof row['id'] === 'string' ? row['id'] : String(row['id'] ?? '');
    const email = typeof row['email'] === 'string' ? row['email'] : String(row['email'] ?? '');
    const canResend = Boolean(row['canResend']);
    if (!cohortId || !this.canWrite() || !canResend) return;
    if (this.isLoadingActions() || this.isResending()) {
      // A bulk send or another resend is running: say so instead of ignoring the pick.
      this.toast.warning(
        this.i18n.t('cohort.invitations.actions.busyTitle'),
        this.i18n.t('cohort.invitations.actions.busy'),
      );
      return;
    }

    this.isResending.set(true);
    this.service
      .resendInvitations(cohortId, [entryId])
      .pipe(finalize(() => this.isResending.set(false)))
      .subscribe({
        next: response => {
          if (response.resent > 0) {
            this.toast.success(
              this.i18n.t('cohort.invitations.actions.resendSuccessTitle'),
              this.i18n.t('cohort.invitations.actions.resendSuccess', { email }),
            );
          } else {
            this.toast.error(
              this.i18n.t('cohort.invitations.actions.resendRejectedTitle'),
              this.rejectedReason(response.rejected[0]?.invitationStatus),
            );
          }
          this.reload();
        },
        // A failed request is the global toast; finalize frees the actions.
        error: () => undefined,
      });
  }

  /** Downloads the CSV of the mails that did not arrive ("no entregadas"). */
  exportReport(): void {
    const cohortId = this.effectiveCohortId();
    if (!cohortId || this.isExporting()) return;

    const cohort = this.facade.cohort();
    const courseName = cohort ? cohortDisplayName(cohort) : undefined;

    this.isExporting.set(true);
    this.service
      .exportInvitationReportCsv(cohortId)
      .pipe(finalize(() => this.isExporting.set(false)))
      .subscribe({
        next: blob =>
          this.exportService.saveBlob(
            blob,
            cohortExportFileName(this.i18n.t('cohort.invitations.exportFileName'), courseName),
          ),
        error: (error: unknown) => {
          this.toast.error(
            this.i18n.t('cohort.invitations.actions.exportFailedTitle'),
            backendErrorMessage(error, this.i18n.t('cohort.invitations.actions.exportFailed')),
          );
        },
      });
  }

  /**
   * Why an entry was not invited again. The backend's `reason` is an English sentence, so the
   * text is built from the status it reports instead.
   */
  private rejectedReason(status: InvitationStatus | null | undefined): string {
    return status
      ? this.i18n.t('cohort.invitations.actions.cannotResendStatus', {
          status: this.i18n.t(INVITATION_STATUS_LABEL_KEYS[status]),
        })
      : this.i18n.t('cohort.invitations.actions.cannotResend');
  }

  goToRoster(): void {
    const cohortId = this.effectiveCohortId();
    if (cohortId) {
      void this.router.navigate(['/courses', cohortId, 'roster']);
    }
  }
}

/**
 * Message of a failed action: the shared copy for its error type, already translated by the
 * interceptor, else the fallback.
 */
function backendErrorMessage(error: unknown, fallback: string): string {
  return error instanceof ApiError && hasAgreedMessage(error.slug) ? error.message : fallback;
}
