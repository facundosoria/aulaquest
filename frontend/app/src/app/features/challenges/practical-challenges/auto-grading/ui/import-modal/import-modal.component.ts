import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericIcon,
  GenericImportButton,
  GenericModal,
  GenericTable,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort } from '../../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { AUTO_GRADING_HELP_TOPICS } from '../../help-topics';
import { TestCard } from '../../data-access/cards/test-card.model';
import {
  ImportMessage,
  ImportParseResult,
  ImportRow,
  MAX_IMPORT_SIZE_BYTES,
  freeMethodsByClass,
  generateSampleCsv,
  generateSampleJson,
  parseImportText,
} from '../../data-access/import/parse-import';

type TemplateKind = 'json' | 'csv';

/**
 * Modal "Importar desde archivo": the teacher picks or drops a .json or .csv, sees a row per test
 * with what would happen to it (new, update, error) and imports the valid rows. Files over 1 MB and
 * binary files are refused before they are parsed; every text goes through the dictionary, so the
 * preview reads in the language of the app. The page applies the rows as one undoable step.
 */
@Component({
  selector: 'app-import-modal',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericIcon,
    GenericImportButton,
    GenericModal,
    GenericTable,
    HelpHintComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './import-modal.component.html',
  styleUrl: './import-modal.component.css',
})
export class ImportModalComponent {
  private readonly i18n = inject(I18nPort);

  readonly open = model<boolean>(false);

  /** Test classes (or files) of the repo with their methods, to check each row against. */
  readonly availableClasses = input<Readonly<Record<string, readonly string[]>>>({});

  /** Tests already in the list: rows with their `ref` update them, the others may not overlap them. */
  readonly existingCards = input<readonly TestCard[]>([]);

  /** Name of the class selector in the profile ("Clase de test" or "Archivo de tests"). */
  readonly classLabel = input.required<string>();

  /** Plural noun of what a class holds ("métodos" or "tests"). */
  readonly methodsLabel = input.required<string>();

  /** The valid rows to turn into tests, when the user confirms. */
  readonly imported = output<readonly ImportRow[]>();

  protected readonly result = signal<ImportParseResult | null>(null);
  protected readonly fileError = signal<ImportMessage | null>(null);
  protected readonly dragging = signal(false);
  private submitted = false;
  /** Counts the reads: one that finishes after a newer one, or after the dialog reopened, is dropped. */
  private readSeq = 0;

  protected readonly acceptedTypes = '.json,.csv,application/json,text/csv';

  /** Error of the file or of the whole import, already translated; empty when there is none. */
  protected readonly errorText = computed(() => {
    this.i18n.lang();
    const error = this.fileError() ?? this.result()?.parseError ?? null;
    return error === null ? '' : this.translate(error);
  });

  /** Whether every method of the repo is already in a test: the template is only a format example. */
  protected readonly noFreeMethods = computed(
    () =>
      Object.keys(freeMethodsByClass(this.availableClasses(), this.existingCards())).length === 0,
  );

  protected readonly validRows = computed(() =>
    (this.result()?.rows ?? []).filter(item => item.errors.length === 0),
  );

  protected readonly canImport = computed(
    () => this.errorText() === '' && this.validRows().length > 0,
  );

  protected readonly summary = computed(() => {
    this.i18n.lang();
    const result = this.result();
    if (result === null || this.errorText() !== '' || result.rows.length === 0) {
      return '';
    }
    const ready = this.i18n.t('autoGrading.listTools.importModal.summaryReady', {
      count: result.validCount,
      testLabel: this.testLabel(result.validCount),
      added: result.newCount,
      updated: result.updateCount,
    });
    const omitted =
      result.errorCount > 0
        ? this.i18n.t('autoGrading.listTools.importModal.summaryOmitted', {
            count: result.errorCount,
          })
        : '';
    return ready + omitted;
  });

  protected readonly replaceWarning = computed(() => {
    this.i18n.lang();
    const updates = this.result()?.updateCount ?? 0;
    if (this.errorText() !== '' || updates === 0) {
      return '';
    }
    return this.i18n.t('autoGrading.listTools.importModal.replaceWarning', {
      count: updates,
      testLabel: this.i18n.t(
        updates === 1
          ? 'autoGrading.listTools.importModal.existingSingular'
          : 'autoGrading.listTools.importModal.existingPlural',
      ),
    });
  });

  protected readonly confirmLabel = computed(() => {
    this.i18n.lang();
    const count = this.validRows().length;
    return count === 0 || !this.canImport()
      ? this.i18n.t('autoGrading.listTools.importModal.okButtonEmpty')
      : this.i18n.t('autoGrading.listTools.importModal.okButton', {
          count,
          testLabel: this.testLabel(count),
        });
  });

  protected readonly helpText = computed(() => {
    this.i18n.lang();
    return this.i18n.t('autoGrading.listTools.importModal.help');
  });

  /** The details of the file (fields per row, no ID needed, re-import) live in this help hint. */
  protected readonly helpTopic = AUTO_GRADING_HELP_TOPICS.importFile;

  protected readonly helpParams = computed(() => ({
    classLabel: this.classLabel().toLowerCase(),
    methodsLabel: this.methodsLabel(),
  }));

  /** Whether the preview table is shown; the modal widens to hold it. */
  protected readonly hasPreview = computed(() => this.tableRows().length > 0 && !this.errorText());

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string => this.i18n.t('autoGrading.listTools.importModal.' + key);
    return [
      { key: 'number', header: header('tableNumber'), width: '3rem' },
      { key: 'name', header: header('tableName') },
      { key: 'className', header: header('tableClass'), priority: 'secondary' },
      { key: 'methods', header: header('tableMethods'), priority: 'secondary' },
      { key: 'points', header: header('tablePoints'), align: 'right', priority: 'secondary' },
      { key: 'status', header: header('tableStatus') },
    ];
  });

  protected readonly tableRows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    return (this.result()?.rows ?? []).map(item => ({
      number: item.rowNumber,
      name: item.name || '—',
      className: item.className || '—',
      methods: item.methods.join(', ') || '—',
      points: item.points,
      status: this.statusText(item),
    }));
  });

  constructor() {
    // Every time the dialog opens it starts clean, with nothing loaded from the last time.
    effect(() => {
      if (this.open()) {
        untracked(() => {
          this.result.set(null);
          this.fileError.set(null);
          this.dragging.set(false);
          this.submitted = false;
          this.readSeq++;
        });
      }
    });
  }

  /**
   * Reads and parses one file. A file over 1 MB or one that is not text is refused before parsing.
   * @param file picked or dropped file
   */
  async readFile(file: File): Promise<void> {
    const seq = ++this.readSeq;
    this.result.set(null);
    this.fileError.set(null);
    if (!/\.(json|csv)$/i.test(file.name)) {
      this.fileError.set(this.message('badExtension'));
      return;
    }
    if (file.size > MAX_IMPORT_SIZE_BYTES) {
      this.fileError.set(this.message('tooLarge'));
      return;
    }
    try {
      const content = await this.readText(file);
      if (seq !== this.readSeq) {
        return;
      }
      if (content.includes('\u0000')) {
        this.fileError.set(this.message('notText'));
        return;
      }
      this.result.set(
        parseImportText(content, this.availableClasses(), this.existingCards(), this.classLabel()),
      );
    } catch {
      if (seq === this.readSeq) {
        this.fileError.set(this.message('unreadable'));
      }
    }
  }

  protected onFilesSelected(files: File[]): void {
    if (files.length > 0) {
      void this.readFile(files[0]);
    }
  }

  protected onDragEnter(event: Event): void {
    event.preventDefault();
    this.dragging.set(true);
  }

  protected onDragOver(event: Event): void {
    event.preventDefault();
  }

  protected onDragLeave(event: Event): void {
    event.preventDefault();
    this.dragging.set(false);
  }

  protected onDrop(event: Event): void {
    event.preventDefault();
    this.dragging.set(false);
    const files = Array.from((event as DragEvent).dataTransfer?.files ?? []);
    if (files.length === 0) {
      return;
    }
    if (files.length > 1) {
      this.refuseDrop('multipleFiles');
    } else {
      void this.readFile(files[0]);
    }
  }

  /**
   * Downloads a template with the format the importer reads, filled with classes of this repo.
   * @param kind JSON or CSV
   */
  downloadTemplate(kind: TemplateKind): void {
    const classes = this.availableClasses();
    const existing = this.existingCards();
    const content =
      kind === 'json'
        ? generateSampleJson(classes, existing)
        : generateSampleCsv(classes, existing);
    const type = kind === 'json' ? 'application/json' : 'text/csv';
    const url = URL.createObjectURL(new Blob([content], { type }));
    const link = document.createElement('a');
    link.href = url;
    link.download = `${this.i18n.t('autoGrading.listTools.importTemplateFile')}.${kind}`;
    link.click();
    URL.revokeObjectURL(url);
  }

  protected onConfirm(): void {
    if (this.submitted || !this.canImport()) {
      return;
    }
    this.submitted = true;
    this.imported.emit(this.validRows());
    this.open.set(false);
  }

  protected onCancel(): void {
    this.open.set(false);
  }

  /** Shows why a dropped file was not read, and drops what an earlier read was about to show. */
  private refuseDrop(name: string): void {
    this.readSeq++;
    this.result.set(null);
    this.fileError.set(this.message(name));
  }

  private readText(file: File): Promise<string> {
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = (): void => resolve(typeof reader.result === 'string' ? reader.result : '');
      reader.onerror = (): void => reject(reader.error ?? new Error('The file could not be read'));
      reader.readAsText(file);
    });
  }

  private message(name: string): ImportMessage {
    return { key: 'autoGrading.listTools.importErrors.' + name };
  }

  private translate(message: ImportMessage): string {
    return this.i18n.t(message.key, message.params ?? {});
  }

  private testLabel(count: number): string {
    return this.i18n.t(
      count === 1
        ? 'autoGrading.listTools.bulkDialog.testSingular'
        : 'autoGrading.listTools.bulkDialog.testPlural',
    );
  }

  /** What happens to a row, as words (never only a color): new, update, or its errors. */
  private statusText(item: ImportRow): string {
    const prefix = 'autoGrading.listTools.importModal.';
    if (item.errors.length > 0) {
      return `${this.i18n.t(prefix + 'badgeError')}: ${item.errors
        .map(error => this.translate(error))
        .join(' ')}`;
    }
    return this.i18n.t(item.existingCardUid ? prefix + 'badgeUpdate' : prefix + 'badgeNew');
  }
}
