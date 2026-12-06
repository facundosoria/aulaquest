import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCard,
  GenericConfirmModal,
  GenericInput,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  acceptedScores,
  changedRows,
  draftDiffers,
  initialDraft,
  isBlockedScoreKey,
  rowErrors,
  SCORE_RANGE,
  ScoreEditRow,
} from '../../data-access/score-edits';

/** Rows of the table are never paged: an editor lists every score of the last run. */
const ALL_ROWS = 100;

/**
 * "Modificar puntaje": the teacher's score of each case and criterion beside the evaluator's of
 * the last finished run. The scores are typed as whole numbers from 0 to 100 (no sign, no
 * decimals); a row that goes back to its original value is not a change; "Aceptar" is enabled only
 * when the draft differs from what the editor opened with and every score is valid. Leaving with
 * a different draft asks first. It keeps its own draft and never calls a service: the page decides
 * what accepted scores do.
 */
@Component({
  selector: 'app-score-editor',
  imports: [
    GenericButton,
    GenericCard,
    GenericConfirmModal,
    GenericInput,
    GenericTable,
    GenericTableCell,
    TPipe,
  ],
  templateUrl: './score-editor.component.html',
  styleUrl: './score-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  // Escape anywhere in the editor is "Cancelar": the drawer must not also close under it.
  host: { '(keydown.escape)': 'onEscape($event)' },
})
export class ScoreEditorComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Each case and criterion of the last finished run. */
  readonly rows = input.required<readonly ScoreEditRow[]>();
  /** The scores accepted before, by row key; the editor opens on them. */
  readonly current = input<Readonly<Record<string, number>>>({});
  /** Which run the evaluator's scores come from, "run 3 of 3". */
  readonly position = input(1);
  readonly total = input(1);
  /** The person accepted the draft: the scores of every row, by row key. */
  readonly accepted = output<Record<string, number>>();
  /** The editor is done (cancelled, or its changes were discarded): the page closes it. */
  readonly closed = output<void>();
  /** The person chose to keep editing instead of discarding the changes. */
  readonly kept = output<void>();
  /** Whether the draft differs from what the editor opened with. */
  readonly dirtyChange = output<boolean>();

  protected readonly range = SCORE_RANGE;
  protected readonly allRows = ALL_ROWS;
  protected readonly discardOpen = signal(false);

  /** What the editor opened with. */
  private readonly opened = computed(() => initialDraft(this.rows(), this.current()));
  /** What is typed now, by row key; text until it is accepted. */
  protected readonly draft = linkedSignal(() => this.opened());

  private readonly errors = computed(() => rowErrors(this.rows(), this.draft()));
  private readonly changed = computed(() => changedRows(this.rows(), this.draft()));
  private readonly changedKeys = computed(() => new Set(this.changed().map(row => row.key)));
  /** The draft is not what the editor opened with. */
  readonly dirty = computed(() => draftDiffers(this.opened(), this.draft()));
  protected readonly canAccept = computed(() => this.errors().size === 0 && this.dirty());
  protected readonly acceptHint = computed(() => {
    if (this.canAccept()) return '';
    return this.errors().size
      ? 'calibrationFlow.scoreEditor.fixErrors'
      : 'calibrationFlow.scoreEditor.changeOne';
  });
  protected readonly changedText = computed(() => {
    this.i18n.lang();
    const count = this.changed().length;
    if (count === 0) return this.i18n.t('calibrationFlow.scoreEditor.noChanges');
    return this.i18n.t(`calibrationFlow.scoreEditor.changed.${count === 1 ? 'one' : 'many'}`, {
      count,
    });
  });

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'case', header: this.i18n.t('calibrationFlow.history.case') },
      { key: 'criterion', header: this.i18n.t('calibrationFlow.history.criterion') },
      { key: 'ai', header: this.i18n.t('calibrationFlow.scoreEditor.ai'), align: 'right' },
      { key: 'mine', header: this.i18n.t('calibrationFlow.scoreEditor.mine'), minWidth: '9rem' },
      { key: 'action', header: this.i18n.t('calibrationFlow.scoreEditor.actions') },
    ];
  });

  protected readonly tableRows = computed<GenericTableRow[]>(() =>
    this.rows().map(row => ({
      id: row.key,
      case: row.caseLabel,
      criterion: row.criterion,
      ai: row.evaluator,
      mine: '',
      action: '',
    })),
  );

  constructor() {
    effect(() => this.dirtyChange.emit(this.dirty()));
    // The first score takes the focus when the editor opens.
    afterNextRender(() => {
      setTimeout(() => this.host.nativeElement.querySelector<HTMLInputElement>('input')?.focus());
    });
  }

  /** @returns the row of a key of the table */
  private rowOf(key: unknown): ScoreEditRow | undefined {
    return this.rows().find(row => row.key === key);
  }

  /** @returns the typed text of a row */
  protected valueOf(key: unknown): string {
    return this.draft()[String(key)] ?? '';
  }

  /** @returns the translated error of a row, or '' */
  protected errorOf(key: unknown): string {
    const error = this.errors().get(String(key));
    return error ? this.i18n.t(`calibrationFlow.scoreEditor.${error}`) : '';
  }

  /** @returns the label that names the score input of a row for a screen reader */
  protected inputLabel(key: unknown): string {
    const row = this.rowOf(key);
    return this.i18n.t('calibrationFlow.scoreEditor.inputLabel', {
      case: row?.caseLabel ?? '',
      criterion: row?.criterion ?? '',
    });
  }

  /** @returns the label of "Usar IA" for a row, with the value it takes */
  protected useAiLabel(key: unknown): string {
    const row = this.rowOf(key);
    return this.i18n.t('calibrationFlow.scoreEditor.useAiLabel', {
      case: row?.caseLabel ?? '',
      criterion: row?.criterion ?? '',
      value: row?.evaluator ?? '',
    });
  }

  /** @returns the teacher's original score of a row when the draft changes it, else null */
  protected wasOf(key: unknown): number | null {
    const row = this.rowOf(key);
    return row && this.changedKeys().has(row.key) ? row.original : null;
  }

  protected setValue(key: unknown, value: string): void {
    this.draft.update(draft => ({ ...draft, [String(key)]: value }));
  }

  /** Keeps the keys that would write a sign, an exponent or a decimal out of a score. */
  protected blockKey(event: KeyboardEvent): void {
    if (isBlockedScoreKey(event.key) && !event.ctrlKey && !event.metaKey && !event.altKey) {
      event.preventDefault();
    }
  }

  protected useAi(key: unknown): void {
    const row = this.rowOf(key);
    if (row) this.setValue(row.key, String(row.evaluator));
  }

  protected useAllAi(): void {
    this.draft.set(Object.fromEntries(this.rows().map(row => [row.key, String(row.evaluator)])));
  }

  protected accept(): void {
    if (this.canAccept()) this.accepted.emit(acceptedScores(this.rows(), this.draft()));
  }

  /** Cancel, Escape and closing the drawer: with a different draft it asks before losing it. */
  leave(): void {
    if (this.dirty()) this.discardOpen.set(true);
    else this.closed.emit();
  }

  protected onEscape(event: Event): void {
    event.stopPropagation();
    this.leave();
  }

  protected discard(): void {
    this.discardOpen.set(false);
    this.closed.emit();
  }
}
