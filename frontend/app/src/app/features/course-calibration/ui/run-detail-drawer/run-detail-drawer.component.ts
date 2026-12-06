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
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDataItem,
  GenericDataList,
  GenericDataValue,
  GenericDisclosure,
  GenericDrawer,
  GenericSpinner,
  GenericTable,
  GenericTableColumn,
  GenericTableRow,
  GenericTableCell,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { EffectView } from '../../data-access/calibration-effect-view';
import { TeamAttemptView } from '../../data-access/calibration-team-view';
import {
  CriterionDifference,
  RUN_STATUS_TONE,
  RunStatus,
} from '../../data-access/calibration-history-view';
import {
  MAX_FINAL_MAE,
  MAX_INDIVIDUAL_ERROR,
  ScoreCorrection,
} from '../../data-access/calibration.models';
import { acceptedChanges, ScoreEditRow, toCorrections } from '../../data-access/score-edits';
import { CALIBRATION_HELP } from '../../help-topics';
import { EffectSummaryComponent } from '../effect-summary/effect-summary.component';
import { ScoreEditorComponent } from '../score-editor/score-editor.component';
import { TeamCasesComponent } from '../team-cases/team-cases.component';

/** What the drawer shows of one run, already resolved by the page. */
export interface RunDetail {
  id: string;
  status: RunStatus;
  rubric: string;
  date: string;
  /** Average distance to the teacher's scores, in points; null while there is none. */
  difference: number | null;
  progress: number | null;
  caseCount: number | null;
  criteria: string[];
  /** Each run of a start (a course runs every start 3 times), with its own difference. */
  runs?: RunAttempt[];
}

/** One of the runs of a start, as the drawer lists them. */
export interface RunAttempt {
  id: string;
  status: RunStatus;
  difference: number | null;
  /** The largest error of one case in one criterion, in points; null while there is none. */
  maxError: number | null;
  byCriterion: (CriterionDifference & { name: string })[];
  /** Case by case and criterion by criterion: the teacher's score, the AI's and the gap. */
  rows: AttemptRow[];
  /** What A, B and the arbiter chose case by case; absent when the run did not use the team. */
  team?: TeamAttemptView | null;
  /** What the package did to the evaluator (with and without it); absent when not measured. */
  effect?: EffectView | null;
}

/** One score of one case in one criterion, as a run of the detail lists it. */
export interface AttemptRow {
  key: string;
  caseLabel: string;
  criterion: string;
  teacher: number;
  evaluator: number;
  error: number;
  /** Beyond the error a single score may have. */
  over: boolean;
}

/** Why saving the changed scores or launching with them failed, as the page tells it. */
export interface ScoreEditsFailure {
  /** `publish`: nothing was saved. `launch`: the new test cases are saved, the run did not start. */
  kind: 'publish' | 'launch';
  /** The explanation, already in the person's words. */
  detail: string;
  /** The version of the test cases that was saved, when it was. */
  version?: number;
}

/**
 * The detail of a calibration of the history, beside the table: its state in plain words, how far
 * the evaluator was from the teacher overall, per criterion and case by case, and what to do next.
 * A failure of the server never reads as a failure of the rubric. A start that ended can have its
 * scores modified here ("Modificar puntaje") and be launched again with them.
 */
@Component({
  selector: 'app-run-detail-drawer',
  imports: [
    EffectSummaryComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDataList,
    GenericDataValue,
    GenericDisclosure,
    GenericDrawer,
    GenericSpinner,
    GenericTable,
    GenericTableCell,
    HelpHintComponent,
    OverlayFocusDirective,
    ScoreEditorComponent,
    TeamCasesComponent,
    TPipe,
  ],
  templateUrl: './run-detail-drawer.component.html',
  styleUrl: './run-detail-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RunDetailDrawerComponent {
  private readonly i18n = inject(I18nPort);

  readonly open = model(false);
  readonly detail = input<RunDetail | null>(null);
  readonly canRelaunch = input(false);
  readonly relaunching = input(false);
  /** What a passed platform run did to the model (the platform promotes it); empty to say nothing. */
  readonly activateNote = input('');
  /** The case by case numbers could not be read. */
  readonly metricsError = input(false);
  /** Whether "Modificar puntaje" is offered at all (the person may launch, the cases are theirs). */
  readonly canEditScores = input(false);
  /** The scores of the last finished run, case by case and criterion; empty while unknown. */
  readonly editRows = input<readonly ScoreEditRow[]>([]);
  /** Which run those scores come from: "run 3 of 3". */
  readonly editRun = input({ n: 1, total: 1 });
  /** Why "Modificar puntaje" is off, in words; empty to say nothing. */
  readonly editNote = input('');
  /** The scores are being saved as new test cases and launched. */
  readonly launchingEdits = input(false);
  readonly editsError = input<ScoreEditsFailure | null>(null);
  /** The scores the person accepted and has not launched yet, by row key. */
  readonly accepted = model<Readonly<Record<string, number>>>({});
  /** The corrections to save as the next version of the test cases before launching. */
  readonly launchEdits = output<ScoreCorrection[]>();
  /** The test cases were saved but the run did not start: try only the launch again. */
  readonly retryLaunch = output<void>();
  /** Whether the editor holds a draft that differs from what it opened with. */
  readonly dirtyChange = output<boolean>();
  readonly relaunch = output<void>();
  readonly retryMetrics = output<void>();

  protected readonly editing = signal(false);
  private readonly editor = viewChild(ScoreEditorComponent);
  /** A close was asked while editing: it goes on once the draft is discarded. */
  private closeAfterDiscard = false;

  /** How many accepted scores differ from the teacher's. */
  protected readonly acceptedCount = computed(() =>
    acceptedChanges(this.editRows(), this.accepted()),
  );
  /** Whether the run is of a kind whose scores can be modified. */
  protected readonly editable = computed(() => {
    const status = this.detail()?.status;
    return this.canEditScores() && (status === 'passed' || status === 'notPassed');
  });
  protected readonly editReady = computed(
    () =>
      this.editRows().length > 0 &&
      !this.metricsError() &&
      !this.editNote() &&
      !this.editing() &&
      !this.launchingEdits(),
  );
  protected readonly acceptedText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      `calibrationFlow.scoreEditor.changed.${this.acceptedCount() === 1 ? 'one' : 'many'}`,
      { count: this.acceptedCount() },
    );
  });

  protected readonly tone = RUN_STATUS_TONE;
  protected readonly help = CALIBRATION_HELP;
  protected readonly statuses: RunStatus[] = [
    'active',
    'running',
    'passed',
    'notPassed',
    'serverFailed',
    'cancelled',
  ];

  protected readonly facts = computed<GenericDataItem[]>(() => {
    this.i18n.lang();
    const detail = this.detail();
    if (!detail) return [];
    return [
      {
        label: this.i18n.t(
          (detail.runs?.length ?? 0) > 1
            ? 'calibrationFlow.history.averageDifference'
            : 'calibrationFlow.history.difference',
        ),
        value: this.pointsOrPending(detail.difference),
      },
      {
        key: 'maxToPass',
        label: this.i18n.t('calibrationFlow.history.maxToPass'),
        value: this.pointsText(MAX_FINAL_MAE),
      },
      {
        key: 'maxError',
        label: this.i18n.t('calibrationFlow.history.maxErrorAllowed'),
        value: this.pointsText(MAX_INDIVIDUAL_ERROR),
      },
      {
        label: this.i18n.t('calibrationFlow.history.cases'),
        value: detail.caseCount ?? '—',
      },
      {
        label: this.i18n.t('calibrationFlow.history.criteria'),
        value: detail.criteria.length ? detail.criteria.join(', ') : '—',
        wide: true,
      },
    ];
  });

  private readonly runId = computed(() => this.detail()?.id);

  constructor() {
    // Another run: the editor of the one before is gone.
    effect(() => {
      this.runId();
      untracked(() => this.editing.set(false));
    });
    // With the editor gone there is no draft to lose.
    effect(() => {
      if (!this.editing()) this.dirtyChange.emit(false);
    });
  }

  protected openEditor(): void {
    this.editing.set(true);
  }

  /** The editor is done: nothing is saved, and a close that was waiting goes on. */
  protected editorClosed(): void {
    this.editing.set(false);
    if (this.closeAfterDiscard) {
      this.closeAfterDiscard = false;
      this.open.set(false);
    }
  }

  /** The person chose to keep editing instead of discarding. */
  protected keptEditing(): void {
    this.closeAfterDiscard = false;
  }

  protected acceptScores(scores: Record<string, number>): void {
    this.accepted.set(scores);
    this.editing.set(false);
    this.closeAfterDiscard = false;
  }

  /** Closing while the editor holds a different draft asks first. */
  protected requestOpen(next: boolean): void {
    const editor = this.editor();
    if (next || !this.editing() || !editor) {
      this.open.set(next);
      return;
    }
    this.closeAfterDiscard = true;
    editor.leave();
  }

  protected launchAccepted(): void {
    if (this.launchingEdits()) return;
    const corrections = toCorrections(this.editRows(), this.accepted(), change =>
      this.i18n.t('calibrationFlow.scoreEditor.reason', {
        date: this.detail()?.date ?? '',
        from: change.from,
        to: change.to,
      }),
    );
    if (corrections.length) this.launchEdits.emit(corrections);
  }

  /** @returns "2,7 puntos": one decimal at most, in the active language */
  protected pointsText(value: number): string {
    const count = new Intl.NumberFormat(this.i18n.locale(), { maximumFractionDigits: 1 }).format(
      value,
    );
    return this.i18n.t(`calibrationFlow.history.points.${count === '1' ? 'one' : 'many'}`, {
      count,
    });
  }

  /** @returns the points, or why there are none yet */
  protected pointsOrPending(value: number | null): string {
    if (value !== null) return this.pointsText(value);
    return this.i18n.t(
      this.detail()?.status === 'running'
        ? 'calibrationFlow.history.noResultYet'
        : 'calibrationFlow.history.noResult',
    );
  }

  protected readonly rowColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'case', header: this.i18n.t('calibrationFlow.history.case') },
      { key: 'criterion', header: this.i18n.t('calibrationFlow.history.criterion') },
      { key: 'teacher', header: this.i18n.t('calibrationFlow.history.yourScore'), align: 'right' },
      {
        key: 'evaluator',
        header: this.i18n.t('calibrationFlow.history.evaluator'),
        align: 'right',
      },
      { key: 'error', header: this.i18n.t('calibrationFlow.history.gap'), align: 'right' },
    ];
  });

  /** @returns the rows of a run's table */
  protected attemptRows(attempt: RunAttempt): GenericTableRow[] {
    return attempt.rows.map(row => ({
      id: row.key,
      case: row.caseLabel,
      criterion: row.criterion,
      teacher: row.teacher,
      evaluator: row.evaluator,
      error: row.error,
      over: row.over,
    }));
  }
}
