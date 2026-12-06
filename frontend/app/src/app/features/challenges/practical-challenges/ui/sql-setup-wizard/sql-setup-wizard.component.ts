import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { BreakpointObserver } from '@angular/cdk/layout';

import { map } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericCodeBlock,
  GenericDisclosure,
  GenericIcon,
  GenericInput,
  GenericListItem,
  GenericModal,
  GenericRadioGroup,
  GenericSelect,
  GenericSwitch,
  GenericTextarea,
  GenericTitle,
  type GenericRadioOption,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';

import {
  SqlAnswerKeyDraft,
  SqlDatasetDraft,
  asksDatasetRows,
  asksVerifyQuery,
} from '../../data-access/sql-answer-key';
import {
  SQL_SETUP_STEPS,
  SQL_TITLE_MAX_LENGTH,
  SqlSetupField,
  SqlSetupIssue,
  sqlSetupProblems,
} from '../../data-access/sql-setup';
import { MarkdownViewerComponent } from '../markdown-viewer/markdown-viewer.component';
import { SqlCodeFieldComponent } from '../sql-code-field/sql-code-field.component';

/** Below this width the kinds of task stack instead of sitting in a row. */
const NARROW_QUERY = '(max-width: 40rem)';

/** A step of the list beside the card: its name and what it is about. */
interface SetupStepItem {
  readonly id: string;
  readonly label: string;
  readonly hint: string;
}

/**
 * Setup of an SQL challenge in three steps, as the mock lays it out: what the student has to solve
 * (name, statement, kind of task and the text the editor starts with), the tables and data it
 * works on (the rows only for a query), and how it is graded (reference solution, the verification
 * query that data and definition tasks need, and the comparison rules). The steps can be visited in any order from the list
 * beside the card; saving requires the fields of the selected backend exercise kind. "Vista del
 * alumno" shows what the student will read. It only emits changes: the page keeps the working copy
 * and saves it.
 */
@Component({
  selector: 'app-sql-setup-wizard',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericCodeBlock,
    GenericDisclosure,
    GenericIcon,
    GenericInput,
    GenericListItem,
    GenericModal,
    GenericRadioGroup,
    GenericSelect,
    GenericSwitch,
    GenericTextarea,
    GenericTitle,
    MarkdownViewerComponent,
    OverlayFocusDirective,
    SqlCodeFieldComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './sql-setup-wizard.component.html',
  styleUrl: './sql-setup-wizard.component.css',
})
export class SqlSetupWizardComponent {
  /** Name of the challenge. */
  readonly exerciseName = input.required<string>();

  /** Statement the student reads. */
  readonly statement = input.required<string>();

  /** The answer key being edited. */
  readonly keyDraft = input.required<SqlAnswerKeyDraft>();

  /** Text the student's editor starts with; empty when there is none. */
  readonly starter = input('');

  /** Whether the save is running. */
  readonly saving = input(false);

  /** Why the last save failed, empty when it did not. */
  readonly saveError = input('');
  readonly fieldIssues = input<readonly SqlSetupIssue[]>([]);
  protected readonly validationVisited = signal(false);
  protected readonly validationIssues = computed(() => [
    ...sqlSetupProblems(this.keyDraft(), this.statement(), this.exerciseName()),
    ...this.fieldIssues(),
  ]);

  protected fieldError(field: SqlSetupField): string {
    if (!this.validationVisited() && this.fieldIssues().length === 0) return '';
    return this.validationIssues()
      .filter(issue => issue.field === field)
      .map(issue => this.i18n.t(issue.key))
      .join(' ');
  }

  readonly exerciseNameChange = output<string>();
  readonly statementChange = output<string>();
  readonly keyChange = output<SqlAnswerKeyDraft>();
  readonly starterChange = output<string>();

  /** Asks to save everything as it is. */
  readonly save = output<void>();

  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  protected readonly titleMaxLength = SQL_TITLE_MAX_LENGTH;
  protected readonly totalSteps = SQL_SETUP_STEPS.length;

  /** Position of the step on the screen, from 0. */
  protected readonly step = signal(0);

  protected readonly previewOpen = signal(false);
  protected readonly starterOpen = signal(false);

  protected readonly narrow = toSignal(
    inject(BreakpointObserver)
      .observe(NARROW_QUERY)
      .pipe(map(state => state.matches)),
    { initialValue: false },
  );

  /** The steps of the list beside the card, with the line that says what each one is about. */
  protected readonly steps = computed<SetupStepItem[]>(() => {
    this.i18n.lang();
    return SQL_SETUP_STEPS.map(id => ({
      id,
      label: this.i18n.t(`sqlSetup.steps.${id}.label`),
      hint: this.i18n.t(`sqlSetup.steps.${id}.hint`),
    }));
  });

  protected readonly stepId = computed(() => SQL_SETUP_STEPS[this.step()]);

  protected readonly stepName = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`sqlSetup.steps.${this.stepId()}.label`);
  });

  protected readonly kindOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    return (['QUERY', 'DML', 'DDL'] as const).map(kind => ({
      value: kind,
      label: this.i18n.t(`sqlSetup.kind.${kind}.title`),
      description: this.i18n.t(`sqlSetup.kind.${kind}.description`),
    }));
  });

  protected readonly columnNameOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return (['MATCH', 'IGNORE'] as const).map(mode => ({
      value: mode,
      label: this.i18n.t(`sqlSetup.compare.columnModes.${mode}`),
    }));
  });

  /** Data and definition tasks are graded on the state they leave, read by a verification query. */
  protected readonly verifyAsked = computed(() => asksVerifyQuery(this.keyDraft().kind));

  /** The rows of the dataset are asked only for a query: INSERT and CREATE tasks do without. */
  protected readonly datasetsAsked = computed(() => asksDatasetRows(this.keyDraft().kind));

  /** The data of the visible dataset, the one the student sees and runs on. */
  protected readonly visibleSeed = computed(() => this.keyDraft().datasets[0]?.seed ?? '');

  protected readonly previewTitle = computed(() => {
    this.i18n.lang();
    return this.exerciseName().trim() || this.i18n.t('sqlSetup.preview.untitled');
  });

  /** Label of the main button of the footer: the next step, or the save on the last one. */
  protected readonly nextLabel = computed(() => {
    this.i18n.lang();
    if (this.step() < this.totalSteps - 1) {
      return this.i18n.t(`sqlSetup.next.${SQL_SETUP_STEPS[this.step() + 1]}`);
    }
    return this.i18n.t(this.saving() ? 'sqlSetup.saving' : 'sqlSetup.save');
  });

  protected readonly isLastStep = computed(() => this.step() === this.totalSteps - 1);

  /**
   * Shows a step and takes the focus to its title, so the keyboard and the screen reader start
   * at the top of what changed.
   * @param index position of the step
   */
  protected goTo(index: number): void {
    if (index < 0 || index >= this.totalSteps) return;
    this.step.set(index);
    if (index === this.totalSteps - 1) this.validationVisited.set(true);
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('#sql-setup-step-title')?.focus(),
      { injector: this.injector },
    );
  }

  /** The main button: the next step, or the save on the last one. */
  protected next(): void {
    if (this.isLastStep()) {
      if (!this.saving() && this.validationIssues().length === 0) this.save.emit();
      return;
    }
    this.goTo(this.step() + 1);
  }

  protected back(): void {
    this.goTo(this.step() - 1);
  }

  /**
   * Applies a partial change to the key.
   * @param change fields that change
   */
  protected patch(change: Partial<SqlAnswerKeyDraft>): void {
    this.keyChange.emit({ ...this.keyDraft(), ...change });
  }

  /**
   * Changes the kind of task, ignoring a value the options cannot offer.
   * @param value kind picked in the options
   */
  protected setKind(value: string | undefined): void {
    if (value === 'QUERY' || value === 'DML' || value === 'DDL') this.patch({ kind: value });
  }

  /**
   * Changes how the column labels are compared.
   * @param value mode picked in the select
   */
  protected setColumnNames(value: string): void {
    if (value === 'MATCH' || value === 'IGNORE') this.patch({ columnNames: value });
  }

  /**
   * Applies a partial change to one dataset. Hidden datasets of a key written before keep their
   * place: only the visible one is edited here.
   * @param index position of the dataset, 0 being the visible one
   * @param change fields that change
   */
  protected patchDataset(index: number, change: Partial<SqlDatasetDraft>): void {
    this.patch({
      datasets: this.keyDraft().datasets.map((dataset, position) =>
        position === index ? { ...dataset, ...change } : dataset,
      ),
    });
  }
}
