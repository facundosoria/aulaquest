import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { catchError, map, Observable, of, switchMap, throwError } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericImportButton,
  GenericModal,
  GenericSegmented,
  GenericSegmentedOption,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { failureAnswer, MAX_CASES } from '../../data-access/calibration.models';
import {
  CourseGoldenSetImportsService,
  IdempotencyKeys,
} from '../../data-access/course-calibration-api';
import {
  CheckedRow,
  csvTemplate,
  ImportFormat,
  ImportRow,
  rowsFromCsv,
  rowsFromJson,
} from '../../data-access/golden-set-import';

/**
 * Imports cases into a Golden Set draft from a CSV or JSON text (pasted or read from a file).
 * Every row is checked here with the rules llm-service applies, so the teacher sees which row
 * fails and why before anything is sent; then the batch is created, validated and committed.
 */
@Component({
  selector: 'app-golden-set-import-modal',
  imports: [
    GenericButton,
    GenericCallout,
    GenericImportButton,
    GenericModal,
    GenericSegmented,
    GenericTable,
    GenericTableCell,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './golden-set-import-modal.component.html',
  styleUrl: './golden-set-import-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoldenSetImportModalComponent {
  private readonly imports = inject(CourseGoldenSetImportsService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly open = model(false);
  readonly courseId = input.required<string>();
  readonly versionId = input.required<string>();
  /** Cases the draft already has: the batch may only fill up to the maximum. */
  readonly existingCases = input(0);
  /** Emits how many cases were added once the batch is committed. */
  readonly imported = output<number>();

  readonly format = signal<ImportFormat>('CSV');
  readonly text = signal('');
  /** The rows of the last check; null until the teacher checks the text. */
  readonly checked = signal<CheckedRow[] | null>(null);
  readonly busy = signal(false);
  readonly problem = signal<string | null>(null);
  /** Creating the batch keeps its Idempotency-Key while a retry may repeat it. */
  private readonly createKeys = new IdempotencyKeys();
  /**
   * The batch created for the rows being imported, kept until it is committed: a retry after a
   * lost answer goes on with it instead of creating another one, which would add the cases twice.
   */
  private created: { intent: string; batchId: string } | null = null;

  readonly formatOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'CSV', label: 'CSV' },
      { value: 'JSON', label: 'JSON' },
    ];
  });
  readonly room = computed(() => Math.max(0, MAX_CASES - this.existingCases()));
  readonly rowsWithIssues = computed(
    () => (this.checked() ?? []).filter(item => item.issues.length > 0).length,
  );
  readonly tooMany = computed(() => (this.checked()?.length ?? 0) > this.room());
  readonly canImport = computed(() => {
    const rows = this.checked();
    return (
      !!rows && rows.length > 0 && this.rowsWithIssues() === 0 && !this.tooMany() && !this.busy()
    );
  });

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string =>
      this.i18n.t(`courses.calibration.import.columns.${key}`);
    return [
      { key: 'number', header: header('number'), align: 'right' },
      { key: 'author', header: header('author') },
      { key: 'statement', header: header('statement') },
      { key: 'messages', header: header('messages'), align: 'right' },
      { key: 'result', header: header('result') },
    ];
  });

  readonly rows = computed<GenericTableRow[]>(() =>
    (this.checked() ?? []).map(item => ({
      id: item.number,
      number: item.number,
      author: item.row?.author?.trim() ? item.row.author : '—',
      statement: item.row?.challengeContext?.statement?.trim()
        ? item.row.challengeContext.statement
        : '—',
      messages: Array.isArray(item.row?.transcript) ? item.row.transcript.length : 0,
      ok: item.issues.length === 0,
      result:
        item.issues.length === 0
          ? this.i18n.t('courses.calibration.import.rowOk')
          : item.issues
              .map(issue => this.i18n.t(`courses.calibration.import.issues.${issue}`))
              .join(' · '),
    })),
  );

  /** @param value the format the segmented control emitted */
  setFormat(value: string): void {
    if (value === 'CSV' || value === 'JSON') {
      this.format.set(value);
      this.checked.set(null);
    }
  }

  /** @param value the pasted or typed text */
  setText(value: string): void {
    this.text.set(value);
    this.checked.set(null);
  }

  useTemplate(): void {
    this.format.set('CSV');
    this.setText(csvTemplate());
  }

  /** Reads the picked file as text; its extension picks the format. */
  readFile(files: File[]): void {
    const file = files[0];
    if (!file) {
      return;
    }
    this.problem.set(null);
    file
      .text()
      .then(content => {
        this.format.set(file.name.toLowerCase().endsWith('.json') ? 'JSON' : 'CSV');
        this.setText(content);
        this.check();
      })
      .catch(() => this.problem.set(this.i18n.t('courses.calibration.import.readError')));
  }

  check(): void {
    const text = this.text().trim();
    this.problem.set(null);
    this.checked.set(
      text ? (this.format() === 'CSV' ? rowsFromCsv(text) : rowsFromJson(text)) : [],
    );
  }

  /** Creates the batch, has the service validate it and, when READY, commits it into the draft. */
  importRows(): void {
    const rows = (this.checked() ?? [])
      .map(item => item.row)
      .filter((row): row is ImportRow => row !== null);
    if (!this.canImport()) {
      return;
    }
    const courseId = this.courseId();
    const versionId = this.versionId();
    const format = this.format();
    const intent = `${versionId}|${format}|${JSON.stringify(rows)}`;
    const resumed = this.created?.intent === intent ? this.created.batchId : null;
    this.busy.set(true);
    this.problem.set(null);
    const batchId$: Observable<string> = resumed
      ? of(resumed)
      : this.createKeys
          .send(intent, key => this.imports.create(courseId, versionId, format, rows, key))
          .pipe(
            map(batch => {
              this.created = { intent, batchId: batch.id };
              return batch.id;
            }),
          );
    batchId$
      .pipe(
        switchMap(batchId => this.commitBatch(courseId, batchId, resumed !== null)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.created = null;
          this.imported.emit(rows.length);
          this.reset();
          this.open.set(false);
        },
        error: (failure: unknown) => {
          this.busy.set(false);
          const rejected = failure instanceof Error && failure.message === 'FAILED';
          if (rejected) {
            // A rejected batch never becomes READY: the next try creates a new one.
            this.created = null;
          }
          this.problem.set(
            this.i18n.t(
              rejected
                ? 'courses.calibration.import.rejected'
                : 'courses.calibration.import.failed',
            ),
          );
        },
      });
  }

  cancel(): void {
    this.reset();
    this.open.set(false);
  }

  /**
   * Validates the batch and commits it when READY. A batch resumed after a lost answer may already
   * be READY, or even committed: the commit goes first, and when the batch state refuses it (409)
   * the batch is validated again; one that cannot be validated either was already committed.
   */
  private commitBatch(courseId: string, batchId: string, resumed: boolean): Observable<void> {
    const conflict = (failure: unknown): boolean => failureAnswer(failure)?.status === 409;
    const commit = (): Observable<void> => this.imports.commit(courseId, batchId);
    const ensureReady = this.imports.validate(courseId, batchId).pipe(
      map(batch => {
        if (batch.state !== 'READY') {
          throw new Error(batch.state);
        }
      }),
    );
    if (!resumed) {
      return ensureReady.pipe(switchMap(commit));
    }
    return commit().pipe(
      catchError((failure: unknown) =>
        conflict(failure)
          ? // Only the validation's 409 means "already committed"; a 409 from the second commit
            // (draft full or published meanwhile) is a real failure and must surface.
            ensureReady.pipe(
              map(() => true),
              catchError((again: unknown) =>
                conflict(again) ? of(false) : throwError(() => again),
              ),
              switchMap(ready => (ready ? commit() : of(undefined))),
            )
          : throwError(() => failure),
      ),
    );
  }

  private reset(): void {
    this.text.set('');
    this.checked.set(null);
    this.problem.set(null);
  }
}
