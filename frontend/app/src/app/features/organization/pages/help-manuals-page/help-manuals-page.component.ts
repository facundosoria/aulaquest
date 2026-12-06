import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
  untracked,
  DestroyRef,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericDrawer,
  GenericDropdown,
  GenericIcon,
  GenericCard,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTooltip,
  GenericViewToggle,
} from '@2026-p4-fe/ui';
import type { GenericIconName, ViewMode } from '@2026-p4-fe/ui';
import type { GenericMenuItem, GenericTableColumn, GenericTableRow } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { AppDateTimePipe } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { errorCodeMessage, userErrorMessage } from '../../../../core/http';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { ExportService } from '../../../../core/services/export.service';
import { ToastService } from '../../../../core/services/toast.service';
import {
  HelpManual,
  HelpManualAudience,
  HelpManualReport,
  HELP_MANUAL_AUDIENCES,
  formatFileSize,
} from '../../data-access/help-manuals.models';
import { HelpManualsService } from '../../data-access/help-manuals.service';
import { HelpManualReportComponent } from '../../ui/help-manuals/help-manual-report/help-manual-report.component';
import { HelpManualUploadModalComponent } from '../../ui/help-manuals/help-manual-upload-modal.component';
import { HelpManualPreviewModalComponent } from '../../ui/help-manuals/help-manual-preview-modal.component';

const VIEW_KEY = 'tpi.view.organization.helpManuals';

/** Polling of the list while a manual indexes: first delay, longest delay and attempts allowed. */
const POLL_BASE_MS = 3000;
const POLL_MAX_MS = 15000;
const POLL_MAX_ATTEMPTS = 40;

/**
 * Admin screen of the help chatbot manuals (`/platform/help-manuals`).
 * Global catalog: one manual per audience (students, teachers, managers, administrators), owned
 * by no organization. Only PLATFORM_SUPER_ADMIN uses it.
 *
 * It always shows the four fixed rows, one per audience, with their version, status and file.
 * A Markdown manual (built from a Google Docs ZIP) shows its publish report and the date of its
 * active version, and offers «Download Markdown» instead of the PDF preview.
 * The actions per row are preview, update and delete (only a failed attempt). While some row is
 * indexing, the list is refreshed periodically (with backoff, paused on a hidden tab and with a
 * limit) until it finishes.
 */
// ui-review: there are 4 fixed rows, one per audience: no view switch (UI-070) nor list to center (UI-071)
@Component({
  selector: 'app-help-manuals-page',
  standalone: true,
  imports: [
    AppDateTimePipe,
    ErrorStateComponent,
    NgTemplateOutlet,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericDrawer,
    GenericIcon,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    GenericTooltip,
    GenericViewToggle,
    GenericDropdown,
    GenericBadge,
    HelpManualPreviewModalComponent,
    HelpManualReportComponent,
    HelpManualUploadModalComponent,
    OverlayFocusDirective,
    PageComponent,
    TPipe,
  ],
  templateUrl: './help-manuals-page.component.html',
  styleUrl: './help-manuals-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HelpManualsPageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly service = inject(HelpManualsService);
  private readonly toast = inject(ToastService);
  private readonly exporter = inject(ExportService);
  private readonly destroyRef = inject(DestroyRef);

  /** Declarative read of the catalog; the screen shows its failures, so it is silent. */
  protected readonly manualsResource = this.service.manuals();
  protected readonly manuals = computed(() =>
    this.manualsResource.hasValue() ? this.manualsResource.value() : [],
  );

  /** Translated message of the read failure; the screen shows it in its error state. */
  protected readonly listErrorMessage = computed(() => {
    const error = this.manualsResource.error();
    if (!error) return '';
    return userErrorMessage(
      error,
      this.i18n,
      this.i18n.t('organization.helpManuals.empty.description'),
    );
  });

  protected readonly columns = computed<GenericTableColumn[]>(() => [
    { key: 'audience', header: this.i18n.t('organization.helpManuals.table.audience') },
    {
      key: 'version',
      header: this.i18n.t('organization.helpManuals.table.version'),
      align: 'center',
    },
    {
      key: 'status',
      header: this.i18n.t('organization.helpManuals.table.status'),
      align: 'center',
    },
    { key: 'file', header: this.i18n.t('organization.helpManuals.table.file') },
    {
      key: 'actions',
      header: this.i18n.t('organization.helpManuals.table.actions'),
      align: 'right',
    },
  ]);

  /** Four fixed rows, one per audience, always in the same order. */
  protected readonly rows = computed<GenericTableRow[]>(() =>
    HELP_MANUAL_AUDIENCES.map(audience => this.rowFor(audience)),
  );

  /** Layout of the catalog (table or cards), remembered between visits. */
  protected readonly view = signal<ViewMode>(readPersistedViewMode(VIEW_KEY, 'list'));

  protected onViewChange(mode: ViewMode): void {
    this.view.set(mode);
    persistViewMode(VIEW_KEY, mode);
  }

  /** While at least one row indexes, the list is read again: see `ensurePolling`. */
  private pollTimer: ReturnType<typeof setTimeout> | null = null;
  private pollAttempts = 0;
  /** The polling gave up: the list no longer refreshes by itself until the operator retries. */
  protected readonly pollingStalled = signal(false);

  constructor() {
    effect(() => {
      if (this.rows().some(row => row['indexing'] === true)) this.ensurePolling();
      else this.stopPolling();
    });
    // A manual that is no longer shown (preview closed) must not keep its dead object URL.
    effect(() => {
      if (!this.previewOpen()) this.previewSource.set(null);
    });
    this.destroyRef.onDestroy(() => this.stopPolling());
  }

  /** Detail drawer: the load error or the publish report of one audience. */
  protected readonly detail = signal<{
    audience: HelpManualAudience;
    kind: 'error' | 'report';
  } | null>(null);

  protected readonly detailRow = computed(() => {
    const detail = this.detail();
    return detail ? (this.rows().find(row => row['audience'] === detail.audience) ?? null) : null;
  });

  /** Visible name of the audience whose detail is open. */
  protected readonly detailName = computed(() => {
    const detail = this.detail();
    return detail ? this.audienceName(detail.audience) : '';
  });

  protected openDetail(row: GenericTableRow, kind: 'error' | 'report'): void {
    this.detail.set({ audience: row['audience'] as HelpManualAudience, kind });
  }

  protected onDetailOpenChange(open: boolean): void {
    if (!open) this.detail.set(null);
  }

  /** Closes the detail and opens the upload of a new version for that audience. */
  protected uploadFromDetail(row: GenericTableRow): void {
    this.detail.set(null);
    this.openUpload(this.manualForRow(row));
  }

  /** Decorative icon of the audience strip on each card. */
  audienceIcon(audience: unknown): GenericIconName {
    switch (audience) {
      case 'STUDENT':
        return 'backpack';
      case 'PROFESSOR':
        return 'book';
      case 'GESTOR':
        return 'sliders';
      default:
        return 'key';
    }
  }

  /** Visible name of an audience, for cells, menus and notices. */
  audienceName(audience: HelpManualAudience): string {
    return this.i18n.t(`organization.helpManuals.audience.${audience}.name`);
  }

  /** The manual of a row, when it has one (any state). */
  manualForRow(row: GenericTableRow): HelpManual | null {
    const audience = row['audience'] as HelpManualAudience;
    const ofAudience = this.manuals().filter(manual => manual.audience === audience);
    return (
      ofAudience.find(manual => manual.status === 'ACTIVE') ??
      ofAudience.find(manual => manual.status === 'INDEXING') ??
      ofAudience.find(manual => manual.status === 'FAILED') ??
      null
    );
  }

  /** Publish report of a row: the version that answers, or the one being published right now. */
  reportFor(row: GenericTableRow): HelpManualReport | null {
    const audience = row['audience'] as HelpManualAudience;
    const ofAudience = this.manuals().filter(manual => manual.audience === audience);
    const shown =
      ofAudience.find(manual => manual.status === 'ACTIVE') ??
      ofAudience.find(manual => manual.status === 'INDEXING');
    return shown?.report ?? null;
  }

  /** Date the active version of a row became active, or null when the row has none. */
  activatedAtFor(row: GenericTableRow): string | null {
    const audience = row['audience'] as HelpManualAudience;
    const active = this.manuals().find(m => m.audience === audience && m.status === 'ACTIVE');
    return active?.activatedAt ?? null;
  }

  /** The failed attempt of a row: the only manual the backend lets be deleted. */
  failedForRow(row: GenericTableRow): HelpManual | null {
    const audience = row['audience'] as HelpManualAudience;
    return this.manuals().find(m => m.audience === audience && m.status === 'FAILED') ?? null;
  }

  /** Accessible label of the actions menu of a row. */
  menuLabel(row: GenericTableRow): string {
    return this.i18n.t('organization.helpManuals.actions.menu', {
      audience: this.audienceName(row['audience'] as HelpManualAudience),
    });
  }

  /** Options of the three-dots menu of a row. */
  menuItems(row: GenericTableRow): GenericMenuItem[] {
    const disabled = row['indexing'] === true;
    const items: GenericMenuItem[] = [];
    if (row['hasFile'] && row['isMarkdown']) {
      items.push({
        id: 'downloadMarkdown',
        label: this.i18n.t('organization.helpManuals.actions.downloadMarkdown'),
        disabled: this.downloading(),
      });
    }
    if (row['failureHint']) {
      items.push({
        id: 'viewError',
        label: this.i18n.t('organization.helpManuals.actions.viewError'),
      });
    }
    if (this.reportFor(row)) {
      items.push({
        id: 'viewReport',
        label: this.i18n.t('organization.helpManuals.actions.viewReport'),
      });
    }
    if (this.manualForRow(row)) {
      items.push({
        id: 'update',
        label: this.i18n.t('organization.helpManuals.actions.update'),
        disabled,
      });
    }
    const failed = this.failedForRow(row);
    if (failed) {
      items.push({
        id: 'discard',
        label: this.i18n.t('organization.helpManuals.actions.discard'),
        danger: true,
        disabled,
      });
    }
    return items;
  }

  /** Runs an action chosen in the menu of a row. */
  runMenu(row: GenericTableRow, item: GenericMenuItem): void {
    const manual = this.manualForRow(row);
    if (item.id === 'downloadMarkdown') {
      this.downloadMarkdown(row);
    } else if (item.id === 'viewError') {
      this.openDetail(row, 'error');
    } else if (item.id === 'viewReport') {
      this.openDetail(row, 'report');
    } else if (item.id === 'update') {
      this.openUpload(manual);
    } else if (item.id === 'discard') {
      const failed = this.failedForRow(row);
      if (failed) this.discard(failed);
    }
  }

  private rowFor(audience: HelpManualAudience): GenericTableRow {
    const ofAudience = this.manuals().filter(m => m.audience === audience);
    const active = ofAudience.find(m => m.status === 'ACTIVE') ?? null;
    const indexing = ofAudience.find(m => m.status === 'INDEXING') ?? null;
    const failed = ofAudience.find(m => m.status === 'FAILED') ?? null;
    const manual = active ?? indexing ?? failed;
    const file = active?.file ?? indexing?.file ?? failed?.file ?? null;
    const status = active
      ? {
          // A new version indexing next to the active one is shown, not hidden behind "Active".
          label: this.i18n.t(
            indexing
              ? 'organization.helpManuals.status.activeIndexing'
              : 'organization.helpManuals.status.active',
          ),
          tone: 'success',
          // The active version keeps answering: the reason says so, not only what failed.
          hint: failed?.failureReason
            ? this.i18n.t('organization.helpManuals.status.failedTooltip', {
                reason: failed.failureReason,
              })
            : null,
        }
      : indexing
        ? {
            label: this.i18n.t('organization.helpManuals.status.indexing'),
            tone: 'secondary',
            hint: null,
          }
        : {
            label: this.i18n.t(
              failed
                ? 'organization.helpManuals.status.failed'
                : 'organization.helpManuals.status.none',
            ),
            tone: failed ? 'danger' : 'neutral',
            hint: failed?.failureReason ?? null,
          };

    return {
      audience,
      audienceName: this.audienceName(audience),
      audienceCode: audience,
      version: active?.version ?? '—',
      statusLabel: status.label,
      statusTone: status.tone,
      failureHint: status.hint,
      fileName: file ? file.name : this.i18n.t('organization.helpManuals.file.none'),
      fileSizeBytes: file ? file.size : null,
      fileSize: file ? formatFileSize(file.size) : null,
      hasFile: !!file,
      failed: !!failed,
      fileManualId: (active ?? indexing ?? failed)?.id ?? null,
      indexing: !!indexing,
      isMarkdown: manual?.sourceFormat === 'MARKDOWN',
      // Only a PDF can be previewed: any other format says so in the tooltip of the button.
      previewable: (manual?.sourceFormat ?? 'PDF') === 'PDF',
      formatName: this.i18n.t(
        `organization.helpManuals.file.formatName.${manual?.sourceFormat ?? 'PDF'}`,
      ),
      id: manual?.id ?? audience,
    };
  }

  /** Why the preview of a row is not available, in the words of its format. */
  previewUnavailableText(row: GenericTableRow): string {
    return this.i18n.t('organization.helpManuals.actions.previewUnavailable', {
      format: String(row['formatName']),
    });
  }

  /** Opens the preview of the saved PDF of a row, requesting it from the backend as a blob. */
  openPreview(row: GenericTableRow): void {
    this.previewUploadRequest.set(null);
    this.previewRowAudience.set(row['audience'] as HelpManualAudience);
    const id = row['fileManualId'] as string | null;
    this.previewFileName.set(row['fileName'] as string);
    this.previewAudience.set(row['audienceName'] as string);
    this.previewFileSize.set(row['fileSizeBytes'] as number | null);
    this.previewSource.set(null);
    this.previewError.set('');
    this.previewOpen.set(true);
    if (!id) return;

    const request = ++this.previewRequest;
    this.previewLoading.set(true);
    this.service.file(id).subscribe({
      next: blob => {
        if (request !== this.previewRequest) return;
        this.previewLoading.set(false);
        // If the dialog is already closed nobody is left to revoke the URL: it is not created.
        if (this.previewOpen()) this.previewSource.set(URL.createObjectURL(blob));
      },
      error: error => {
        if (request !== this.previewRequest) return;
        this.previewLoading.set(false);
        this.previewError.set(this.mapPreviewError(error));
        if (httpStatusOf(error) === 404) this.manualsResource.reload();
      },
    });
  }

  /** `true` while the Markdown of a row downloads, so the button cannot be pressed twice. */
  protected readonly downloading = signal(false);

  /**
   * Downloads `manual.md` of a Markdown manual and saves it as `<uploaded name>.md`. It goes
   * through the HTTP client (it carries the session) and is saved with `ExportService.saveBlob`.
   */
  downloadMarkdown(row: GenericTableRow): void {
    const id = row['fileManualId'] as string | null;
    if (!id || this.downloading()) return;
    const fileName = (row['fileName'] as string).replace(/\.[^./\\]+$/, '') + '.md';
    this.downloading.set(true);
    this.service.file(id).subscribe({
      next: blob => {
        this.downloading.set(false);
        this.exporter.saveBlob(blob, fileName);
      },
      error: error => {
        this.downloading.set(false);
        const gone = httpStatusOf(error) === 404;
        this.toast.error(
          this.i18n.t(
            gone
              ? 'organization.helpManuals.download.notFound'
              : 'organization.helpManuals.download.error',
          ),
        );
        if (gone) this.manualsResource.reload();
      },
    });
  }

  /** Opens the upload dialog with the audience of the row preselected. */
  openUpload(manual: HelpManual | null): void {
    this.uploadAudience.set(manual ? manual.audience : 'STUDENT');
    this.uploadManual.set(manual ?? null);
    this.uploadError.set(null);
    this.uploadOpen.set(true);
  }

  /** Asks to discard a failed attempt, with its confirmation dialog. */
  discard(manual: HelpManual): void {
    this.discardTarget.set(manual);
    this.discardOpen.set(true);
  }

  /** Tries to read the list again after a failure. */
  retry(): void {
    this.manualsResource.reload();
  }

  // ── Upload dialog ──────────────────────────────────────────────────

  protected readonly uploadOpen = signal(false);
  protected readonly uploadAudience = signal<HelpManualAudience>('STUDENT');
  protected readonly uploadManual = signal<HelpManual | null>(null);
  protected readonly uploading = signal(false);
  protected readonly uploadError = signal<string | null>(null);
  /** Percentage of the file sent during the upload; null when none is running. */
  protected readonly uploadProgress = signal<number | null>(null);

  protected readonly discardTitle = computed(() => {
    const manual = this.discardTarget();
    return manual
      ? this.i18n.t('organization.helpManuals.discard.title', {
          audience: this.audienceName(manual.audience),
        })
      : '';
  });

  /** File and audience are confirmed before publishing: the service cannot validate them. */
  protected readonly confirmUploadOpen = signal(false);
  protected readonly pendingUpload = signal<{ file: File; audience: HelpManualAudience } | null>(
    null,
  );
  protected readonly confirmUploadMessage = computed(() => {
    const pending = this.pendingUpload();
    if (!pending) return '';
    const replaces = this.manuals().some(
      m => m.audience === pending.audience && m.status === 'ACTIVE',
    );
    return this.i18n.t(
      replaces
        ? 'organization.helpManuals.upload.confirm.messageReplace'
        : 'organization.helpManuals.upload.confirm.messageNew',
      { file: pending.file.name, audience: this.audienceName(pending.audience) },
    );
  });

  /** Updates the saved manual being previewed: closes the preview and opens the upload dialog. */
  protected onUpdateFromPreview(): void {
    const row = this.previewRow();
    if (!row) return;
    this.previewOpen.set(false);
    this.runMenu(row, { id: 'update', label: '' });
  }

  /** Deletes the failed manual being previewed: closes the preview and asks to confirm. */
  protected onDeleteFromPreview(): void {
    const row = this.previewRow();
    if (!row) return;
    this.previewOpen.set(false);
    this.runMenu(row, { id: 'discard', label: '' });
  }

  /** Uploads the file being previewed: closes the preview and goes through the confirmation. */
  protected onUploadFromPreview(): void {
    const pending = this.previewUploadRequest();
    if (!pending) return;
    this.previewOpen.set(false);
    this.onUploadRequested(pending);
  }

  protected onUploadRequested(request: { file: File; audience: HelpManualAudience }): void {
    this.pendingUpload.set(request);
    this.confirmUploadOpen.set(true);
  }

  protected confirmUpload(): void {
    const request = this.pendingUpload();
    this.confirmUploadOpen.set(false);
    this.pendingUpload.set(null);
    if (request) this.upload(request);
  }

  private upload(request: { file: File; audience: HelpManualAudience }): void {
    this.uploading.set(true);
    this.uploadError.set(null);
    this.uploadProgress.set(0);
    this.service
      .upload(request, percent => this.uploadProgress.set(percent))
      .subscribe({
        next: () => {
          this.uploading.set(false);
          this.uploadProgress.set(null);
          this.uploadOpen.set(false);
          this.uploadAudience.set('STUDENT');
          this.uploadManual.set(null);
          this.toast.success(
            this.i18n.t('organization.helpManuals.upload.toast.success', {
              audience: this.audienceName(request.audience),
            }),
          );
          this.manualsResource.reload();
        },
        error: error => {
          this.uploading.set(false);
          this.uploadProgress.set(null);
          this.uploadError.set(this.mapError(error));
        },
      });
  }

  /** Previews the chosen file with the screen's viewer (object URL). */
  protected onPreviewFile(request: { file: File; audience: HelpManualAudience }): void {
    const file = request.file;
    this.previewUploadRequest.set(request);
    this.previewRowAudience.set(null);
    this.previewAudience.set(this.audienceName(request.audience));
    this.previewRequest++;
    this.previewLoading.set(false);
    this.previewError.set('');
    this.previewFileName.set(file.name);
    this.previewFileSize.set(file.size);
    this.previewSource.set(URL.createObjectURL(file));
    this.previewOpen.set(true);
  }

  // ── Preview dialog ─────────────────────────────────────────────────

  protected readonly previewOpen = signal(false);
  /** The chosen file being previewed before upload; null when previewing a saved manual. */
  protected readonly previewUploadRequest = signal<{
    file: File;
    audience: HelpManualAudience;
  } | null>(null);
  /** Row of the saved manual being previewed; null while previewing a chosen file. */
  protected readonly previewRowAudience = signal<HelpManualAudience | null>(null);
  /** The live row of that audience, so polling keeps its flags (indexing, failed) current. */
  protected readonly previewRow = computed<GenericTableRow | null>(() => {
    const audience = this.previewRowAudience();
    return audience ? (this.rows().find(row => row['audience'] === audience) ?? null) : null;
  });
  protected readonly previewCanUpdate = computed(() => {
    const row = this.previewRow();
    return !!row && !!this.manualForRow(row);
  });
  protected readonly previewCanDelete = computed(() => {
    const row = this.previewRow();
    return !!row && !!this.failedForRow(row);
  });
  protected readonly previewActionsDisabled = computed(
    () => this.previewRow()?.['indexing'] === true,
  );
  protected readonly previewSource = signal<string | null>(null);
  protected readonly previewFileName = signal<string>('');
  protected readonly previewAudience = signal<string>('');
  protected readonly previewFileSize = signal<number | null>(null);
  protected readonly previewLoading = signal(false);
  protected readonly previewError = signal('');
  /** Identifies the last file request: a late answer of another one does not overwrite it. */
  private previewRequest = 0;

  // ── Discard dialog ─────────────────────────────────────────────────

  protected readonly discardOpen = signal(false);
  protected readonly discardTarget = signal<HelpManual | null>(null);
  protected readonly discarding = signal(false);

  /** The dialog stays open (buttons disabled) until the backend answers. */
  protected confirmDiscard(): void {
    const manual = this.discardTarget();
    if (!manual || this.discarding()) return;
    this.discarding.set(true);
    this.service.discard(manual.id).subscribe({
      next: () => {
        this.closeDiscard();
        this.toast.success(
          this.i18n.t('organization.helpManuals.discard.toast.success', {
            audience: this.audienceName(manual.audience),
          }),
        );
        this.manualsResource.reload();
      },
      error: error => {
        this.closeDiscard();
        this.toast.error(this.mapError(error));
      },
    });
  }

  private closeDiscard(): void {
    this.discarding.set(false);
    this.discardOpen.set(false);
    this.discardTarget.set(null);
  }

  // ── Errors ─────────────────────────────────────────────────────────

  private mapPreviewError(error: unknown): string {
    switch (httpStatusOf(error)) {
      case 404:
        return this.i18n.t('organization.helpManuals.preview.notFound');
      case 401:
      case 403:
        return this.i18n.t('organization.helpManuals.preview.forbidden');
      default:
        return this.i18n.t('organization.helpManuals.preview.error');
    }
  }

  /**
   * The text of a failed upload or discard, always from the dictionary: the backend `detail` is
   * never shown. The concrete reasons a Docs ZIP is unusable are told by the importer before
   * anything is sent, so a 400 here gets a general text that sends the operator back to the ZIP.
   */
  private mapError(error: unknown): string {
    const codeMessage = errorCodeMessage(error, this.i18n);
    if (codeMessage) return codeMessage;
    const status = httpStatusOf(error);
    switch (status) {
      case 400:
        return this.i18n.t('organization.helpManuals.upload.toast.rejected');
      case 401:
        return this.i18n.t('organization.helpManuals.upload.toast.sessionExpired');
      case 403:
        return this.i18n.t('organization.helpManuals.upload.toast.forbidden');
      case 409:
        return this.i18n.t('organization.helpManuals.upload.toast.conflict');
      case 413:
        return this.i18n.t('organization.helpManuals.upload.toast.tooLarge');
      case 422:
        return this.i18n.t('organization.helpManuals.upload.toast.unprocessable');
      default:
        return this.i18n.t('organization.helpManuals.upload.toast.serverError');
    }
  }

  /**
   * Reads the list again while something indexes: every 3 s at first, backing off to 15 s, and
   * giving up after `POLL_MAX_ATTEMPTS` (a manual stuck in INDEXING must not be polled forever).
   * A hidden tab does not ask: the timer keeps ticking but sends nothing and spends no attempt.
   */
  private ensurePolling(): void {
    if (this.pollTimer || untracked(() => this.pollingStalled())) return;
    this.schedulePoll();
  }

  private schedulePoll(): void {
    const delay = Math.min(POLL_BASE_MS * 1.5 ** this.pollAttempts, POLL_MAX_MS);
    this.pollTimer = setTimeout(() => {
      this.pollTimer = null;
      if (document.hidden) return this.schedulePoll();
      if (++this.pollAttempts > POLL_MAX_ATTEMPTS) {
        this.pollingStalled.set(true);
        return;
      }
      this.manualsResource.reload();
      this.schedulePoll();
    }, delay);
  }

  /** The operator asks to keep watching after the polling gave up. */
  protected retryPolling(): void {
    this.pollingStalled.set(false);
    this.pollAttempts = 0;
    this.manualsResource.reload();
    this.ensurePolling();
  }

  private stopPolling(): void {
    if (this.pollTimer) clearTimeout(this.pollTimer);
    this.pollTimer = null;
    this.pollAttempts = 0;
    if (untracked(() => this.pollingStalled())) this.pollingStalled.set(false);
  }
}
