import { ChangeDetectionStrategy, Component, inject, input, output, signal } from '@angular/core';

import { GenericButton, GenericCallout, GenericImportButton, GenericInput } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

import {
  CSV_FILE_EXTENSION,
  CSV_MAX_SIZE_BYTES,
  CSV_MIME_TYPES,
} from '../../data-access/csv-import.models';

/** Whether the picked file is a CSV file (case-insensitive extension check). */
export function isCsvFile(file: File): boolean {
  return file.name.trim().toLowerCase().endsWith(CSV_FILE_EXTENSION);
}

/** Whether the picked file is within the accepted upload size. */
export function isWithinSizeLimit(file: File): boolean {
  return file.size <= CSV_MAX_SIZE_BYTES;
}

/** Basic shape check of an institutional email typed by hand. */
export function isInstitutionalEmail(value: string): boolean {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value.trim());
}

/**
 * Presentational panel that lets the user download the CSV roster template,
 * pick the completed CSV file and confirm its submission to the backend.
 *
 * Accessibility notes:
 * - The download button and the import trigger are native, focusable buttons,
 *   so Tab + Enter/Space work without any JavaScript glue.
 * - The staging step surfaces a labelled "Enviar" button instead of submitting
 *   on drag-and-drop, keeping the whole flow keyboard operable.
 * - Messages use an `aria-live` region so assistive technologies announce them.
 */
@Component({
  selector: 'app-csv-import-panel',
  standalone: true,
  imports: [GenericButton, GenericCallout, GenericImportButton, GenericInput, TPipe],
  template: `
    <section class="import-panel" aria-labelledby="import-panel-title">
      <h2 id="import-panel-title">{{ 'courses.csvPanel.title' | t }}</h2>
      <p class="intro" id="import-panel-intro">
        {{ 'courses.csvPanel.intro' | t }}
        {{ 'csvImport.intro.newTemplate' | t }}
        <code>institutional_email</code>
        {{ 'csvImport.intro.legacyTemplate' | t }}
        <code>student_number,institutional_email,first_name,last_name</code>
        {{ 'csvImport.intro.legacyTemplateSuffix' | t }}
      </p>

      <div class="controls" role="group" aria-labelledby="import-panel-title">
        <div class="control">
          <span class="control-label" id="template-download-label">
            {{ 'courses.csvPanel.template' | t }}
          </span>
          <generic-button
            type="button"
            variant="primary"
            [disabled]="submitting()"
            aria-labelledby="template-download-label"
            (click)="requestDownload()"
          >
            {{ (submitting() ? 'courses.csvPanel.downloading' : 'courses.csvPanel.download') | t }}
          </generic-button>
        </div>

        <div class="control">
          <span class="control-label" id="roster-upload-label">
            {{ 'courses.csvPanel.completedRoster' | t }}
          </span>
          <generic-import-button
            [accept]="CSV_MIME_TYPES"
            [multiple]="false"
            [label]="'courses.csvPanel.chooseFile' | t"
            [disabled]="submitting()"
            aria-labelledby="roster-upload-label"
            (filesSelected)="onFilesSelected($event)"
          />
          <p class="hint">{{ 'courses.csvPanel.hint' | t: { extension: CSV_FILE_EXTENSION } }}</p>
        </div>
      </div>

      <div class="single-entry" role="group" aria-labelledby="single-email-label">
        <span class="control-label" id="single-email-label">
          {{ 'csvImport.singleEmail.title' | t }}
        </span>
        <div class="single-email-row" [class.has-error]="!!singleEmailError()">
          <generic-input
            [label]="'csvImport.singleEmail.label' | t"
            [placeholder]="'csvImport.singleEmail.placeholder' | t"
            [value]="singleEmail()"
            [error]="singleEmailError()"
            [disabled]="submitting() || addingEmail()"
            (valueChange)="onSingleEmailChange($event)"
          />
          <generic-button
            type="button"
            variant="primary"
            [disabled]="submitting() || addingEmail()"
            (click)="submitSingleEmail()"
          >
            {{ (addingEmail() ? 'csvImport.singleEmail.adding' : 'csvImport.singleEmail.add') | t }}
          </generic-button>
        </div>
        <p class="hint">
          {{ 'csvImport.singleEmail.hint' | t }}
        </p>
      </div>

      <div aria-live="polite" class="status-region">
        @if (selectionError()) {
          <generic-callout tone="danger" [title]="'courses.csvPanel.invalidFileTitle' | t">
            <p>{{ selectionError() }}</p>
          </generic-callout>
        }

        @if (errorMessage()) {
          <generic-callout tone="danger" [title]="'courses.csvPanel.importErrorTitle' | t">
            <p>{{ errorMessage() }}</p>
          </generic-callout>
        }

        @if (successMessage()) {
          <generic-callout
            tone="success"
            [title]="successTitle() ?? ('csvImport.importedTitle' | t)"
          >
            <p>{{ successMessage() }}</p>
          </generic-callout>
        }
      </div>

      @if (selectedFile(); as file) {
        <div class="staged">
          <p>
            {{ 'courses.csvPanel.selectedFile' | t }}
            <strong>{{ file.name }}</strong>
          </p>
          <generic-button
            type="button"
            variant="ghost"
            destructive
            size="sm"
            class="clear-button"
            [disabled]="submitting()"
            (click)="clearSelection()"
          >
            {{ 'courses.csvPanel.remove' | t }}
          </generic-button>

          <generic-button
            type="button"
            variant="primary"
            [disabled]="submitting()"
            (click)="submitFile()"
          >
            {{ (submitting() ? 'courses.csvPanel.sending' : 'courses.csvPanel.send') | t }}
          </generic-button>
        </div>
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
    }

    .import-panel {
      display: grid;
      gap: 1.25rem;
      padding: 1.5rem;
      border: 1px solid var(--border-subtle);
      border-radius: 6px;
      background: var(--bg-surface);
    }

    h2 {
      margin: 0;
      color: var(--text-primary);
      font-family: var(--font-retro);
      font-size: 1.25rem;
    }

    .intro {
      margin: 0;
      color: var(--text-muted);
    }

    .controls {
      display: grid;
      gap: 1rem;
    }

    .control {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: 0.75rem;
    }

    .control-label {
      min-width: 8rem;
      font-weight: 700;
      color: var(--text-primary);
    }

    .hint {
      margin: 0;
      flex-basis: 100%;
      color: var(--text-muted);
      font-size: 0.75rem;
    }

    .status-region {
      display: grid;
      gap: 0.75rem;
    }

    .single-entry {
      display: grid;
      gap: 0.5rem;
      padding-top: 1rem;
      border-top: 1px solid var(--border-subtle);
    }

    /* The button lines up with the input box, not with its label: the label sits above the box,
       so the row aligns to the bottom. An error adds a line below the box, about as tall as the
       label above it, so the row then centers instead. */
    .single-email-row {
      display: flex;
      align-items: flex-end;
      gap: 0.75rem;
    }

    .single-email-row.has-error {
      align-items: center;
    }

    .single-email-row generic-input {
      flex: 1;
    }

    .staged {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 0.75rem;
      padding: 0.75rem 1rem;
      border: 1px solid var(--tpi-primary);
      border-radius: 4px;
      background: color-mix(in srgb, var(--tpi-primary) 8%, transparent);
    }

    .staged p {
      margin: 0;
      color: var(--text-primary);
    }

    .clear-button {
      margin-left: 0.5rem;
    }

    @media (max-width: 40rem) {
      .control {
        flex-direction: column;
        align-items: flex-start;
      }

      .single-email-row,
      .single-email-row.has-error {
        flex-direction: column;
        align-items: stretch;
        width: 100%;
      }

      .staged {
        flex-direction: column;
        align-items: stretch;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CsvImportPanelComponent {
  protected readonly i18n = inject(I18nPort);
  /** Whether a download or an upload is currently in flight. */
  readonly submitting = input(false);

  /** Whether a single-email addition is currently in flight. */
  readonly addingEmail = input(false);

  /** Backend error message shown after a failed import or download. */
  readonly errorMessage = input('');

  /** Success message shown after a completed import. */
  readonly successMessage = input('');

  /** Title of the success callout; a single-email addition replaces the import one. */
  readonly successTitle = input<string>();

  /** Emitted when the user requests the CSV template download. */
  readonly downloadTemplate = output<void>();

  /** Emitted with the confirmed CSV file that must be sent to the backend. */
  readonly uploadFile = output<File>();

  /** Emitted with the email typed in the single-entry form. */
  readonly addEmail = output<string>();

  /** File staged by the user and waiting for confirmation. */
  readonly selectedFile = signal<File | null>(null);

  /** Local validation error for the picked file. */
  readonly selectionError = signal('');

  /** Email typed in the single-entry form. */
  readonly singleEmail = signal('');

  /** Local validation error of the single-entry form. */
  readonly singleEmailError = signal('');

  /** Accesible constant used by the template hint. */
  readonly CSV_FILE_EXTENSION = CSV_FILE_EXTENSION;

  /** Accepted MIME types, bound to the import button's native `accept` attribute. */
  readonly CSV_MIME_TYPES = CSV_MIME_TYPES;

  requestDownload(): void {
    if (this.submitting()) return;
    this.downloadTemplate.emit();
  }

  onFilesSelected(files: File[]): void {
    const file = files[0];
    if (!file) return;

    if (!isCsvFile(file)) {
      this.selectionError.set(
        this.i18n.t('courses.csvPanel.mustBeCsv', { extension: CSV_FILE_EXTENSION }),
      );
      return;
    }
    if (!isWithinSizeLimit(file)) {
      this.selectionError.set(this.i18n.t('courses.csvPanel.tooLarge'));
      return;
    }

    this.selectionError.set('');
    this.selectedFile.set(file);
  }

  clearSelection(): void {
    this.selectedFile.set(null);
  }

  submitFile(): void {
    const file = this.selectedFile();
    if (!file || this.submitting()) return;
    this.uploadFile.emit(file);
  }

  onSingleEmailChange(value: string): void {
    this.singleEmail.set(value);
    if (this.singleEmailError()) {
      this.singleEmailError.set('');
    }
  }

  /** Validates the typed email and asks the page to add it to the roster. */
  submitSingleEmail(): void {
    if (this.submitting() || this.addingEmail()) return;
    const email = this.singleEmail().trim();
    if (!email) {
      this.singleEmailError.set(this.i18n.t('csvImport.singleEmail.required'));
      return;
    }
    if (!isInstitutionalEmail(email)) {
      this.singleEmailError.set(this.i18n.t('csvImport.singleEmail.invalid'));
      return;
    }
    this.singleEmailError.set('');
    this.addEmail.emit(email);
  }
}
