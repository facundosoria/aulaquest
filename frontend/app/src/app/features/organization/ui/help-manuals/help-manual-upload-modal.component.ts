import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  InjectionToken,
  input,
  model,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericDisclosure,
  GenericImportButton,
  GenericModal,
  GenericProgress,
  GenericSelect,
} from '@2026-p4-fe/ui';
import type { GenericSelectOption } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { importHelpManualZip } from '../../data-access/help-manual-import/help-manual-import';
import type {
  HelpManualImportPackage,
  HelpManualImportProblem,
  HelpManualImportResult,
} from '../../data-access/help-manual-import/help-manual-import.models';
import {
  HelpManual,
  HelpManualAudience,
  HelpManualFileRejection,
  HELP_MANUAL_ACCEPT,
  HELP_MANUAL_AUDIENCES,
  HELP_MANUAL_MAX_FILE_SIZE_BYTES,
  formatFileSize,
  helpManualFileKind,
  UploadHelpManualRequest,
  validateHelpManualFile,
} from '../../data-access/help-manuals.models';

/**
 * Converts the ZIP exported from Google Docs into the manual package. It is a token so a spec can
 * replace the conversion (it needs a browser that encodes WebP) without touching the importer.
 */
type ZipImporter = (file: Blob) => Promise<HelpManualImportResult>;

const defaultImporter: ZipImporter = file => importHelpManualZip(file);

export const HELP_MANUAL_ZIP_IMPORTER = new InjectionToken<ZipImporter>(
  'HELP_MANUAL_ZIP_IMPORTER',
  { providedIn: 'root', factory: (): ZipImporter => defaultImporter },
);

/**
 * "Upload new version" dialog of a help manual.
 *
 * It takes the preselected audience (the one of the row it was opened from; locked when it updates
 * an existing manual), the current manual of that audience for the informative text, and the upload state and error (if any), which the
 * screen manages. It validates the type, size and content of the file on the client before
 * emitting the upload; while it uploads and indexes, the upload button is disabled and the
 * dialog cannot be dismissed. A chosen PDF can be previewed before uploading, or replaced.
 *
 * A chosen ZIP (the «Web page (.zip)» export of Google Docs) is converted in the browser into the
 * manual package: while it converts the dialog says so, then it shows what will be published
 * (areas, features, images, problems) and only then lets the operator confirm. A ZIP that is not
 * from Docs, a browser that cannot convert it, or a package over the size limit is refused with a
 * clear message and nothing is sent. While the upload runs, a progress bar shows the bytes sent.
 *
 * The focus stays trapped while it is open and goes back to the button that opened it
 * (`OverlayFocusDirective`, which applies by its
 * `generic-modal` selector to the modal of the template, so importing it is what turns it on).
 */
@Component({
  selector: 'app-help-manual-upload-modal',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericDisclosure,
    GenericImportButton,
    GenericModal,
    GenericProgress,
    GenericSelect,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './help-manual-upload-modal.component.html',
  styleUrl: './help-manual-upload-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HelpManualUploadModalComponent {
  private readonly i18n = inject(I18nPort);
  private readonly importZip = inject(HELP_MANUAL_ZIP_IMPORTER);

  /** Open/closed state of the dialog (bound from the screen). */
  readonly open = model<boolean>(false);
  /** Audience the dialog opens with; the operator can change it unless it is locked. */
  readonly audience = input.required<HelpManualAudience>();
  /**
   * Updating an existing manual: the audience is the one of that manual and cannot be changed,
   * so the selector shows it disabled and the upload always goes to that audience.
   */
  readonly audienceLocked = input<boolean>(false);
  /** Current manual of that audience, for the informative text. */
  readonly manual = input<HelpManual | null>(null);
  /** While uploading and indexing: button disabled and no way out of the dialog. */
  readonly uploading = input<boolean>(false);
  /** Upload error already mapped to user text, or null. */
  readonly uploadError = input<string | null>(null);
  /** Percentage of the file sent while uploading, or null before the first measure. */
  readonly uploadProgress = input<number | null>(null);

  /** Emits the upload request (file to send + audience). */
  readonly uploadRequested = output<UploadHelpManualRequest>();
  /** Emits the chosen file so the screen previews it with its viewer. */
  readonly previewRequested = output<UploadHelpManualRequest>();

  readonly selectedAudience = signal<HelpManualAudience>('STUDENT');
  /** Audience the upload goes to: the received one when locked, the chosen one otherwise. */
  private readonly targetAudience = computed<HelpManualAudience>(() =>
    this.audienceLocked() ? this.audience() : this.selectedAudience(),
  );
  readonly selectedFile = signal<File | null>(null);
  readonly fileError = signal<string | null>(null);
  readonly dragging = signal(false);
  /** The chosen ZIP is being converted into the manual package. */
  readonly converting = signal(false);
  /** Package built from the chosen ZIP; null for a PDF or while there is none. */
  readonly zipPackage = signal<HelpManualImportPackage | null>(null);
  /** Identifies the last conversion: a late answer for a file already replaced is dropped. */
  private conversionId = 0;

  /** Extensions the file picker offers. */
  protected readonly accept = HELP_MANUAL_ACCEPT;

  readonly audienceOptions = computed<GenericSelectOption[]>(() =>
    HELP_MANUAL_AUDIENCES.map(audience => ({
      value: audience,
      label: this.audienceDisplayName(audience),
    })),
  );

  /** What is sent: the package of a ZIP, or the PDF as chosen. Null until it is ready. */
  readonly fileToSend = computed<File | null>(() => {
    const file = this.selectedFile();
    if (!file) return null;
    return helpManualFileKind(file) === 'zip' ? (this.zipPackage()?.file ?? null) : file;
  });

  /** A PDF can be previewed with the viewer; a ZIP shows its summary instead. */
  readonly canPreviewPdf = computed(() => {
    const file = this.selectedFile();
    return !!file && helpManualFileKind(file) === 'pdf';
  });

  /** The upload can be confirmed: something ready to send, no error, nothing in progress. */
  readonly canUpload = computed(
    () => !!this.fileToSend() && !this.fileError() && !this.converting() && !this.uploading(),
  );

  /** What the conversion found, as lines for the summary. */
  readonly zipSummary = computed(() => {
    const zipPackage = this.zipPackage();
    if (!zipPackage) return null;
    const preview = zipPackage.preview;
    const line = (key: string, count: number): string =>
      this.i18n.t(`organization.helpManuals.upload.zip.preview.${key}`, { count });
    return {
      lines: [
        line('areas', preview.areas),
        line('features', preview.features),
        line('images', preview.images),
        ...(preview.featuresWithoutNumber > 0
          ? [line('withoutNumber', preview.featuresWithoutNumber)]
          : []),
      ],
      problems: preview.problems.map(problem => this.problemText(problem)),
      size: this.i18n.t('organization.helpManuals.upload.zip.packageSize', {
        size: formatFileSize(zipPackage.sizeBytes),
      }),
    };
  });

  /** Text of the progress bar: bytes sent, or the server validating once all was sent. */
  readonly progressText = computed(() => {
    const percent = this.uploadProgress() ?? 0;
    return percent >= 100
      ? this.i18n.t('organization.helpManuals.upload.progress.processing')
      : this.i18n.t('organization.helpManuals.upload.progress.sending', { percent });
  });

  constructor() {
    // Each time the dialog opens for another audience, the selector reflects it.
    effect(() => {
      this.selectedAudience.set(this.audience());
    });
  }

  /** Translated label of an audience, for the selector and the notices. */
  audienceDisplayName(audience: HelpManualAudience): string {
    return this.i18n.t(`organization.helpManuals.audience.${audience}.name`);
  }

  /** Dragging over the drop zone. */
  onDragOver(event: Event): void {
    event.preventDefault();
    this.dragging.set(true);
  }

  /** Leaving the drop zone. */
  onDragLeave(): void {
    this.dragging.set(false);
  }

  /** Dropping one or more files: the first is taken and validated. */
  onDrop(event: DragEvent): void {
    event.preventDefault();
    this.dragging.set(false);
    const files = event.dataTransfer?.files;
    if (files?.length) this.pickFile(files[0]);
  }

  /** Picks a file from the native picker. */
  pickFiles(files: File[]): void {
    if (files.length) this.pickFile(files[0]);
  }

  /** Validates and keeps the chosen file, clearing previous errors; a ZIP is converted. */
  private pickFile(file: File): void {
    const conversion = ++this.conversionId;
    this.zipPackage.set(null);
    this.converting.set(false);
    const validation = validateHelpManualFile(file);
    this.selectedFile.set(validation.ok ? file : null);
    this.fileError.set(validation.ok ? null : this.rejectionText(validation.reason));
    if (validation.ok && helpManualFileKind(file) === 'zip') void this.convert(file, conversion);
  }

  /** Builds the package from the ZIP; on any refusal nothing stays chosen and nothing is sent. */
  private async convert(file: File, conversion: number): Promise<void> {
    this.converting.set(true);
    let result: HelpManualImportResult;
    try {
      result = await this.importZip(file);
    } catch {
      result = { ok: false, error: { code: 'ZIP_UNREADABLE' } };
    }
    if (conversion !== this.conversionId) return;
    this.converting.set(false);
    if (!result.ok) {
      this.selectedFile.set(null);
      this.fileError.set(this.zipErrorText(result.error.code));
    } else if (result.package.sizeBytes > HELP_MANUAL_MAX_FILE_SIZE_BYTES) {
      this.selectedFile.set(null);
      this.fileError.set(
        this.i18n.t('organization.helpManuals.upload.zip.errors.packageTooLarge', {
          size: formatFileSize(result.package.sizeBytes),
        }),
      );
    } else {
      this.zipPackage.set(result.package);
    }
  }

  private zipErrorText(code: string): string {
    const key = `organization.helpManuals.upload.zip.errors.${code}`;
    return this.i18n.has(key)
      ? this.i18n.t(key)
      : this.i18n.t('organization.helpManuals.upload.zip.errors.unknown');
  }

  private problemText(problem: HelpManualImportProblem): string {
    const key = `organization.helpManuals.upload.zip.problems.${problem.code}`;
    return this.i18n.has(key)
      ? this.i18n.t(key, { detail: problem.detail ?? '' })
      : this.i18n.t('organization.helpManuals.upload.zip.problems.unknown');
  }

  private rejectionText(reason: HelpManualFileRejection): string {
    const key = { size: 'tooLarge', type: 'invalidType', empty: 'empty' }[reason];
    return this.i18n.t(`organization.helpManuals.upload.file.errors.${key}`);
  }

  /** Drops the chosen file and goes back to the initial state. */
  chooseAnother(): void {
    this.conversionId++;
    this.converting.set(false);
    this.zipPackage.set(null);
    this.selectedFile.set(null);
    this.fileError.set(null);
  }

  /** Opens the preview of the chosen file with the screen's viewer. */
  previewSelected(): void {
    const file = this.selectedFile();
    if (file) this.previewRequested.emit({ file, audience: this.targetAudience() });
  }

  /** Name and size of the chosen file, or null when there is none. */
  readonly chosenFile = computed(() => {
    const file = this.selectedFile();
    return file ? { name: file.name, size: formatFileSize(file.size) } : null;
  });

  /** Label of the choose-file button. */
  readonly chooseLabel = computed(() =>
    this.selectedFile()
      ? this.i18n.t('organization.helpManuals.upload.file.chooseAnother')
      : this.i18n.t('organization.helpManuals.upload.file.dropzone'),
  );

  /** Informative text: the system assigns the version and the current one keeps answering. */
  readonly currentKeepsWorking = computed(() =>
    this.i18n.t('organization.helpManuals.upload.info.currentKeepsWorking', {
      audience: this.audienceDisplayName(this.targetAudience()),
    }),
  );

  /** Validates the file and emits the upload request (PDF or package) to the screen. */
  upload(): void {
    const chosen = this.selectedFile();
    const file = this.fileToSend();
    if (!chosen || !file) return;
    const validation = validateHelpManualFile(chosen);
    if (!validation.ok) {
      this.fileError.set(this.rejectionText(validation.reason));
      return;
    }
    this.fileError.set(null);
    this.uploadRequested.emit({ file, audience: this.targetAudience() });
  }
}
