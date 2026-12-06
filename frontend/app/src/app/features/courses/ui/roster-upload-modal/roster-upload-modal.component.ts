import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericModal,
  GenericSpinner,
  GenericTabItem,
  GenericTabs,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ExportService } from '../../../../core/services/export.service';

import {
  buildRosterTemplateCsv,
  CSV_FILE_EXTENSION,
  CSV_MAX_SIZE_BYTES,
  CSV_MIME_TYPES,
  CSV_TEMPLATE_FILE_NAME,
  CSV_TEMPLATE_HEADER,
  CsvImportResult,
} from '../../data-access/csv-import.models';
import { csvRowErrorKey } from '../../data-access/csv-row-error';
import {
  ManualEnrollmentResult,
  RosterUploadChannel,
  isValidInstitutionalEmail,
} from '../../data-access/roster-upload.models';
import { CsvImportSummaryComponent } from '../csv-import-summary/csv-import-summary.component';

/**
 * Shared roster upload modal: lets the professor alternate between manual
 * enrollment (one institutional email at a time) and CSV import (whole file),
 * keeping the two channels' validation and feedback independent.
 *
 * Presentational only: it validates the form and the file, then emits what the
 * professor submitted. The owning page performs the request and passes the
 * busy flag, the error and the result back down as inputs.
 */
@Component({
  selector: 'app-roster-upload-modal',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    CsvImportSummaryComponent,
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericModal,
    GenericSpinner,
    GenericTabs,
    TPipe,
  ],
  template: `
    <generic-modal
      [closeLabel]="'common.actions.close' | t"
      [open]="true"
      [title]="'courses.rosterUpload.title' | t"
      [subtitle]="'courses.rosterUpload.subtitle' | t"
      size="lg"
      [dismissable]="!isAnySubmitting()"
      (closed)="cancelled.emit()"
    >
      <div class="upload-body">
        <generic-tabs
          [tabs]="tabs()"
          [activeId]="channel()"
          (activeIdChange)="setChannel($event)"
        />

        @switch (channel()) {
          @case ('MANUAL') {
            <form class="panel" (submit)="submitManual($event)" novalidate>
              @if (manualError() || manualBlocked()) {
                <generic-callout
                  tone="danger"
                  [title]="'courses.rosterUpload.manualErrorTitle' | t"
                >
                  <p>
                    {{
                      manualBlocked() ? ('courses.rosterUpload.noPermission' | t) : manualError()
                    }}
                  </p>
                </generic-callout>
              }
              @if (manualResult(); as result) {
                <generic-callout [tone]="manualCalloutTone()" [title]="manualCalloutTitle() | t">
                  <p>{{ manualSuccess() }}</p>
                  @if (result.errors.length > 0) {
                    <ul class="detail-list">
                      @for (error of result.errors; track error.rowNumber) {
                        <li>{{ rowErrorKey(error) | t }}</li>
                      }
                    </ul>
                  }
                </generic-callout>
              }

              <generic-input
                [label]="'courses.rosterUpload.email' | t"
                type="email"
                [placeholder]="'courses.rosterUpload.emailPlaceholder' | t"
                [value]="email()"
                [error]="emailError()"
                [disabled]="manualSubmitting()"
                (valueChange)="setEmail($event)"
              />

              <div class="actions">
                <generic-button
                  type="button"
                  variant="ghost"
                  [disabled]="isAnySubmitting()"
                  (click)="cancelled.emit()"
                >
                  {{ 'courses.common.cancel' | t }}
                </generic-button>
                <generic-button type="submit" variant="primary" [disabled]="manualSubmitting()">
                  {{
                    (manualSubmitting()
                      ? 'courses.rosterUpload.adding'
                      : 'courses.rosterUpload.add'
                    ) | t
                  }}
                </generic-button>
              </div>
            </form>
          }

          @case ('CSV') {
            <div class="panel">
              @if (csvError() || csvBlocked()) {
                <generic-callout tone="danger" [title]="'courses.rosterUpload.csvErrorTitle' | t">
                  <p>{{ csvBlocked() ? ('courses.rosterUpload.noPermission' | t) : csvError() }}</p>
                </generic-callout>
              }
              @if (csvSuccess() && !csvSummary()) {
                <generic-callout
                  tone="success"
                  [title]="'courses.rosterUpload.csvSuccessTitle' | t"
                >
                  <p>{{ csvSuccess() }}</p>
                </generic-callout>
              }

              <div class="template-row">
                <p class="template-hint">
                  {{ 'courses.rosterUpload.templateHint' | t }}
                  <code>{{ templateHeader }}</code>
                </p>
                <generic-button
                  type="button"
                  variant="secondary"
                  size="sm"
                  [disabled]="csvSubmitting()"
                  (click)="downloadTemplate()"
                >
                  {{ 'courses.rosterUpload.templateDownload' | t }}
                </generic-button>
              </div>

              <label
                class="dropzone"
                [class.dragging]="isDragging()"
                [class.has-file]="selectedFile() !== null"
                (dragover)="onDragOver($event)"
                (dragleave)="isDragging.set(false)"
                (drop)="onDropped($event)"
              >
                <input
                  class="sr-only"
                  type="file"
                  [accept]="csvAccept"
                  [disabled]="csvSubmitting()"
                  (change)="onFilePicked($event)"
                />
                @if (selectedFile(); as file) {
                  <strong>{{ file.name }}</strong>
                  <span>{{ fileSizeLabel(file) }}</span>
                } @else {
                  <strong>{{ 'courses.rosterUpload.dropTitle' | t }}</strong>
                  <span>{{ 'courses.rosterUpload.dropHint' | t }}</span>
                }
              </label>

              @if (fileError()) {
                <generic-callout tone="danger" [title]="'courses.rosterUpload.fileErrorTitle' | t">
                  <p>{{ fileError() }}</p>
                </generic-callout>
              }

              <div class="actions">
                <generic-button
                  type="button"
                  variant="ghost"
                  [disabled]="isAnySubmitting()"
                  (click)="cancelled.emit()"
                >
                  {{ 'courses.common.cancel' | t }}
                </generic-button>
                <generic-button
                  variant="primary"
                  [disabled]="csvSubmitting() || !selectedFile()"
                  (click)="submitCsv()"
                >
                  {{
                    (csvSubmitting()
                      ? 'courses.rosterUpload.processing'
                      : 'courses.rosterUpload.upload'
                    ) | t
                  }}
                </generic-button>
              </div>
            </div>
          }
        }

        @if (channel() === 'CSV' && csvSubmitting()) {
          <div class="busy" aria-live="polite">
            <generic-spinner size="sm" [label]="'courses.rosterUpload.processingCsv' | t" />
          </div>
        }
      </div>
    </generic-modal>

    @if (csvSummary(); as result) {
      <app-csv-import-summary [result]="result" [open]="true" (closed)="summaryDismissed.emit()" />
    }
  `,
  styles: `
    .upload-body {
      display: grid;
      gap: 1rem;
    }
    .panel {
      display: grid;
      gap: 1rem;
    }
    .template-row {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 0.6rem;
    }
    .template-hint {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: 0.85rem;
    }
    .dropzone {
      position: relative;
      display: grid;
      justify-items: center;
      gap: 0.35rem;
      padding: 1.5rem 1rem;
      border: 2px dashed var(--tpi-border);
      border-radius: 8px;
      background: var(--tpi-surface-alt);
      text-align: center;
      cursor: pointer;
    }
    .dropzone.dragging {
      border-color: var(--tpi-primary);
    }
    .dropzone.has-file {
      border-style: solid;
      border-color: var(--tpi-primary);
    }
    .dropzone:focus-within {
      outline: 2px solid var(--tpi-primary);
      outline-offset: 2px;
    }
    .dropzone input.sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      padding: 0;
      margin: -1px;
      overflow: hidden;
      clip: rect(0, 0, 0, 0);
      white-space: nowrap;
      border: 0;
    }
    .dropzone span {
      color: var(--tpi-text-secondary);
      font-size: 0.82rem;
    }
    .actions {
      display: flex;
      justify-content: flex-end;
      gap: 0.6rem;
    }
    .detail-list {
      margin: 0.5rem 0 0;
      padding-left: 1.25rem;
      font-size: 0.85rem;
    }
    .busy {
      display: flex;
      justify-content: center;
      padding: 0.5rem;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RosterUploadModalComponent {
  private readonly i18n = inject(I18nPort);
  private readonly exportService = inject(ExportService);

  /** Column the roster file must carry, shown next to the template download. */
  protected readonly templateHeader = CSV_TEMPLATE_HEADER;

  /**
   * Whether the professor may write in this cohort.
   *
   * The page resolves the permission; the modal only renders the refusal
   * instead of emitting a request the backend would reject.
   */
  readonly readOnly = input(false);

  /** The translated reason of a skipped row; the backend text is never shown. */
  protected readonly rowErrorKey = csvRowErrorKey;

  /** Whether the page has a manual enrollment in flight. */
  readonly manualSubmitting = input(false);

  /** Message the page received when the manual enrollment failed. */
  readonly manualError = input('');

  /** Confirmation the page wrote once the manual enrollment was stored or skipped. */
  readonly manualSuccess = input('');

  /** Metrics of the last manual enrollment; null until the page reports one. */
  readonly manualResult = input<ManualEnrollmentResult | null>(null);

  /** Whether the page has a CSV import in flight. */
  readonly csvSubmitting = input(false);

  /** Message the page received when the CSV import failed. */
  readonly csvError = input('');

  /** Confirmation the page wrote once the CSV import completed. */
  readonly csvSuccess = input('');

  /** Metrics of the last CSV import; also gates the summary modal. */
  readonly csvSummary = input<CsvImportResult | null>(null);

  /** Emitted with the validated email; the page owns the enrollment call. */
  readonly manualSubmitted = output<string>();

  /** Emitted with the validated file; the page owns the import call. */
  readonly csvSubmitted = output<File>();

  /** Emitted when the professor dismisses the metrics summary. */
  readonly summaryDismissed = output<void>();

  /** Emitted when the professor picks a new file; the page clears the CSV feedback. */
  readonly fileChanged = output<void>();

  /** Emitted when the professor dismisses the modal. */
  readonly cancelled = output<void>();

  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'CSV', label: this.i18n.t('courses.rosterUpload.tabs.CSV'), icon: 'upload' },
      { id: 'MANUAL', label: this.i18n.t('courses.rosterUpload.tabs.MANUAL'), icon: 'user' },
    ];
  });

  readonly channel = signal<RosterUploadChannel>('CSV');
  readonly email = signal('');
  readonly emailError = signal('');
  readonly selectedFile = signal<File | null>(null);
  readonly fileError = signal('');
  readonly isDragging = signal(false);

  /**
   * Whether a submit was attempted while the cohort is read-only, so the
   * refusal appears on the same channel the professor was using.
   */
  readonly manualBlocked = signal(false);
  readonly csvBlocked = signal(false);

  readonly isAnySubmitting = computed(() => this.manualSubmitting() || this.csvSubmitting());

  /** Restricts the picker to CSV files, as the DoD requires. */
  readonly csvAccept = CSV_MIME_TYPES;

  /** Whether the last manual enrollment was skipped as a duplicate. */
  readonly wasManualDuplicate = computed(() => (this.manualResult()?.duplicateCount ?? 0) > 0);

  /** A duplicate is informative rather than successful, so it warns instead. */
  readonly manualCalloutTone = computed<'success' | 'gold'>(() =>
    this.wasManualDuplicate() ? 'gold' : 'success',
  );

  /** i18n key of the manual result callout title. */
  readonly manualCalloutTitle = computed(() =>
    this.wasManualDuplicate()
      ? 'courses.rosterUpload.duplicateTitle'
      : 'courses.rosterUpload.addedTitle',
  );

  constructor() {
    // The input is cleared only once the page reports the backend stored the student.
    effect(() => {
      if (this.manualResult()) this.email.set('');
    });
  }

  setChannel(channel: string): void {
    if (channel !== 'MANUAL' && channel !== 'CSV') return;
    this.manualBlocked.set(false);
    this.csvBlocked.set(false);
    this.channel.set(channel);
  }

  setEmail(value: string): void {
    this.email.set(value);
    if (this.emailError()) this.emailError.set('');
    if (this.manualBlocked()) this.manualBlocked.set(false);
  }

  /** Client-side guard so an obvious typo never becomes a request. */
  submitManual(event: Event): void {
    event.preventDefault();
    if (this.manualSubmitting()) return;

    const email = this.email().trim();
    if (!email) {
      this.emailError.set(this.i18n.t('courses.rosterUpload.emailRequired'));
      return;
    }
    if (!isValidInstitutionalEmail(email)) {
      this.emailError.set(this.i18n.t('courses.rosterUpload.emailInvalid'));
      return;
    }
    if (this.readOnly()) {
      this.manualBlocked.set(true);
      return;
    }

    this.emailError.set('');
    this.manualBlocked.set(false);
    this.manualSubmitted.emit(email);
  }

  onFilePicked(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0] ?? null;
    if (file) this.acceptFile(file);
    input.value = '';
  }

  onDragOver(event: DragEvent): void {
    event.preventDefault();
    this.isDragging.set(true);
  }

  onDropped(event: DragEvent): void {
    event.preventDefault();
    this.isDragging.set(false);
    const file = event.dataTransfer?.files?.[0] ?? null;
    if (file) this.acceptFile(file);
  }

  /**
   * Validates the dropped or picked file before it can be submitted.
   *
   * The picker already restricts the extension, but a drag & drop bypasses
   * `accept`, so the check is repeated here.
   */
  acceptFile(file: File): void {
    this.fileError.set('');
    this.csvBlocked.set(false);
    this.fileChanged.emit();

    if (!file.name.toLowerCase().endsWith(CSV_FILE_EXTENSION)) {
      this.selectedFile.set(null);
      this.fileError.set(this.i18n.t('courses.rosterUpload.extension'));
      return;
    }
    if (file.size > CSV_MAX_SIZE_BYTES) {
      this.selectedFile.set(null);
      this.fileError.set(this.i18n.t('courses.rosterUpload.tooLarge'));
      return;
    }
    this.selectedFile.set(file);
  }

  submitCsv(): void {
    const file = this.selectedFile();
    if (!file || this.csvSubmitting()) return;

    if (this.readOnly()) {
      this.csvBlocked.set(true);
      return;
    }

    this.csvBlocked.set(false);
    this.csvSubmitted.emit(file);
  }

  /** Saves the one-column roster template, built in the browser with no request. */
  downloadTemplate(): void {
    this.exportService.saveBlob(buildRosterTemplateCsv(), CSV_TEMPLATE_FILE_NAME);
  }

  fileSizeLabel(file: File): string {
    return `${(file.size / 1024).toFixed(1)} KB`;
  }
}
