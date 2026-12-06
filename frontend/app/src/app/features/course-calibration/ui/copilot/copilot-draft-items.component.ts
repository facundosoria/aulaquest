import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButtonStyle, GenericInput, GenericTextarea } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { DOUBT_GAP } from '../../data-access/bundle-review';
import {
  CaseRehearsal,
  CopilotLevelName,
  levelFocusPath,
} from '../../data-access/copilot/copilot.models';
import {
  CopilotCaseRow,
  CopilotDimensionRow,
  CopilotItemEvent,
  CopilotItemsView,
  CopilotLevelRow,
  CopilotScopeView,
  CopilotScoreRow,
  CopilotSkillsView,
  LEVEL_TEXT_MAX,
  SCORE_MAX,
  SCORE_MIN,
  WEIGHT_MAX,
  WEIGHT_MIN,
} from './copilot-items.models';
import { CopilotSkillsTaskComponent } from './copilot-skills-task.component';

/** Translation keys of the labels that depend on the state (kept here, next to their use). */
const SOURCE_KEY: Readonly<Record<'teacher' | 'copilot', string>> = {
  teacher: 'calibrationCopilot.edit.editedByYou',
  copilot: 'calibrationCopilot.edit.changedByAssistant',
};

/** Translation keys of the three grades of a criterion. */
const LEVEL_KEY: Readonly<Record<CopilotLevelName, string>> = {
  low: 'calibrationCopilot.levels.low',
  medium: 'calibrationCopilot.levels.medium',
  high: 'calibrationCopilot.levels.high',
};

const REHEARSAL_KEY: Readonly<Record<CaseRehearsal, string>> = {
  NONE: 'calibrationCopilot.edit.noRehearsal',
  DONE: 'calibrationCopilot.rehearsal.done',
  STALE: 'calibrationCopilot.rehearsal.stale',
  SKIPPED: 'calibrationCopilot.rehearsal.skipped',
};

/**
 * The sublist of the current task of the guide: dimensions (name and weight), criteria, trial
 * conversations (notes, confirmation, generation, rehearsal) or the skills task. Every row can be
 * edited in place and can ask the assistant for a change. It only emits: the page owns the store.
 */
@Component({
  selector: 'app-copilot-draft-items',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CopilotSkillsTaskComponent, GenericButtonStyle, GenericInput, GenericTextarea, TPipe],
  templateUrl: './copilot-draft-items.component.html',
  styleUrl: './copilot-draft-items.component.scss',
})
export class CopilotDraftItemsComponent {
  /** What to show; the page builds it from the draft and the case status. */
  private readonly i18n = inject(I18nPort);
  readonly view = input.required<CopilotItemsView>();
  readonly saving = input(false);
  readonly itemEvent = output<CopilotItemEvent>();

  /** Row being edited: `dim:<key>`, `crit:<key>`, `lvl:<key>:<level>` or `case:<index>`. */
  readonly editing = signal<string | null>(null);
  /** The values of the open edit. */
  readonly editName = signal('');
  readonly caseCount = signal('6');
  readonly validCaseCount = computed(() => {
    const count = Number(this.caseCount());
    const view = this.view();
    return (
      view.kind === 'cases' &&
      view.canGenerate &&
      Number.isInteger(count) &&
      count >= 1 &&
      count <= 12 - view.rows.length
    );
  });
  readonly editWeight = signal('');
  readonly editText = signal('');
  readonly editBehavior = signal('');
  readonly editExample = signal('');
  /** Criteria whose grades (low, medium, high) are unfolded, by dimension key. */
  readonly openLevels = signal<ReadonlySet<string>>(new Set());
  readonly editScores = signal<Readonly<Record<string, string>>>({});
  /** A translation key with the reason the edit cannot be saved; null when it can. */
  readonly editError = signal<string | null>(null);

  readonly weightMin = WEIGHT_MIN;
  readonly weightMax = WEIGHT_MAX;
  readonly scoreMin = SCORE_MIN;
  readonly scoreMax = SCORE_MAX;

  /**
   * The sum of the weights as it stands, with the value being typed in the open edit: "95 de 100"
   * updates while the teacher types.
   */
  readonly weightSum = computed(() => {
    const view = this.view();
    if (view.kind !== 'dimensions') return 0;
    const open = this.editing();
    return view.rows.reduce((total, row) => {
      const weight = open === `dim:${row.key}` ? Number(this.editWeight()) || 0 : row.weight;
      return total + weight;
    }, 0);
  });

  readonly sourceKey = SOURCE_KEY;
  readonly rehearsalKey = REHEARSAL_KEY;
  /** The gap, in points, from which a rehearsal is flagged: the same one of the review. */
  readonly doubtGap = DOUBT_GAP;
  readonly levelKey = LEVEL_KEY;

  /**
   * The weights as they stand, with the value being typed in the open edit. They do not have to
   * add up to anything: by default all criteria weigh the same, and each one counts in proportion.
   */
  readonly liveWeights = computed(() => {
    const view = this.view();
    if (view.kind !== 'dimensions') return [];
    const open = this.editing();
    return view.rows.map(row => ({
      name: row.name,
      weight: open === `dim:${row.key}` ? Number(this.editWeight()) || 0 : row.weight,
    }));
  });

  /** Every criterion has a weight above zero: the rule that unlocks "Continuar" (the server decides; this is the hint). */
  readonly weightsOk = computed(() => {
    const weights = this.liveWeights();
    return weights.length > 0 && weights.every(row => row.weight > 0);
  });

  /** How much each criterion counts, in percent of the grade, e.g. "Claridad 63 %, Autonomía 37 %". */
  readonly shares = computed(() => {
    const total = this.weightSum();
    if (total <= 0) return '';
    return this.liveWeights()
      .map(row => `${row.name} ${Math.round((row.weight * 100) / total)} %`)
      .join(', ');
  });

  rowsAsDimensions(): readonly CopilotDimensionRow[] {
    const view = this.view();
    return view.kind === 'dimensions' || view.kind === 'criteria' ? view.rows : [];
  }

  rowsAsCases(): readonly CopilotCaseRow[] {
    const view = this.view();
    return view.kind === 'cases' || view.kind === 'rehearsal' ? view.rows : [];
  }

  /** Whether the rehearsal of the conversations can run now (the page says so from the stage). */
  canRehearse(): boolean {
    const view = this.view();
    return view.kind === 'rehearsal' && view.canRehearse;
  }

  /** The evaluator's score of one dimension in a rehearsal, or null when there is none. */
  scoreOf(scores: readonly CopilotScoreRow[] | null, key: string): number | null {
    return scores?.find(score => score.key === key)?.score ?? null;
  }

  /** The scope task of a challenge, when that is the current one. */
  scopeView(): CopilotScopeView | null {
    const view = this.view();
    return view.kind === 'scope' ? view : null;
  }

  /** The skills task, when that is the current one. */
  skillsView(): CopilotSkillsView | null {
    const view = this.view();
    return view.kind === 'skills' ? view : null;
  }

  /** Opens the edit of a dimension: name and weight. */
  editDimension(row: CopilotDimensionRow): void {
    this.open(`dim:${row.key}`);
    this.editName.set(row.name);
    this.editWeight.set(String(row.weight));
  }

  /** Opens the edit of a criterion: the text of the dimension. */
  editCriterion(row: CopilotDimensionRow): void {
    this.open(`crit:${row.key}`);
    this.editText.set(row.description);
  }

  /** Unfolds or folds the grades of a criterion. */
  toggleLevels(row: CopilotDimensionRow): void {
    this.openLevels.update(open => {
      const next = new Set(open);
      if (next.has(row.key)) next.delete(row.key);
      else next.add(row.key);
      return next;
    });
  }

  /** Whether a grade of the criterion has no text yet (the fold says so while it is shut). */
  hasPendingLevels(row: CopilotDimensionRow): boolean {
    return row.levels.some(level => level.pending);
  }

  /** Whether the grades of a criterion are unfolded. */
  levelsOpen(row: CopilotDimensionRow): boolean {
    return this.openLevels().has(row.key);
  }

  /** The edit key of one grade (`lvl:<key>:<level>`). */
  levelRowKey(row: CopilotDimensionRow, level: CopilotLevelRow): string {
    return `lvl:${row.key}:${level.level}`;
  }

  /** Opens the edit of one grade: its behavior and its example. */
  editLevel(row: CopilotDimensionRow, level: CopilotLevelRow): void {
    this.open(this.levelRowKey(row, level));
    this.editBehavior.set(level.behavior);
    this.editExample.set(level.example);
  }

  /** Saves one grade (both texts are needed) as one event; the page sends it as `set_levels`. */
  saveLevel(row: CopilotDimensionRow, level: CopilotLevelRow): void {
    if (this.saving()) return;
    const behavior = this.editBehavior().trim();
    const example = this.editExample().trim();
    if (behavior === '' || example === '') {
      return this.editError.set('calibrationCopilot.edit.emptyLevel');
    }
    if (behavior.length > LEVEL_TEXT_MAX || example.length > LEVEL_TEXT_MAX) {
      return this.editError.set('calibrationCopilot.edit.tooLong');
    }
    this.itemEvent.emit({
      type: 'saveLevel',
      key: row.key,
      level: level.level,
      behavior,
      example,
      onSuccess: () => {
        if (
          this.editing() === this.levelRowKey(row, level) &&
          this.editBehavior().trim() === behavior &&
          this.editExample().trim() === example
        )
          this.cancel();
      },
    });
  }

  /**
   * Asks the assistant about one grade of a criterion. The label reads "Nota baja de Claridad" and
   * the path is `dimensions[<key>].levels.<level>`.
   */
  askLevel(row: CopilotDimensionRow, level: CopilotLevelRow): void {
    const label = this.i18n.t('calibrationCopilot.levels.askLabel', {
      level: this.i18n.t(LEVEL_KEY[level.level]),
      name: row.name,
    });
    this.ask(levelFocusPath(row.key, level.level), label);
  }

  /** Opens the edit of the notes of one conversation: one score per dimension. */
  editCase(row: CopilotCaseRow): void {
    this.open(`case:${row.index}`);
    const scores: Record<string, string> = {};
    for (const note of row.notes) scores[note.key] = String(note.score);
    this.editScores.set(scores);
  }

  cancel(): void {
    this.editing.set(null);
    this.editError.set(null);
  }

  saveDimension(row: CopilotDimensionRow): void {
    if (this.saving()) return;
    const name = this.editName().trim();
    const weight = Number(this.editWeight());
    if (name === '') return this.editError.set('calibrationCopilot.edit.emptyName');
    if (!Number.isInteger(weight) || weight < WEIGHT_MIN || weight > WEIGHT_MAX) {
      return this.editError.set('calibrationCopilot.edit.invalidWeight');
    }
    this.itemEvent.emit({
      type: 'saveDimension',
      key: row.key,
      name,
      weight,
      onSuccess: () => {
        if (
          this.editing() === `dim:${row.key}` &&
          this.editName().trim() === name &&
          Number(this.editWeight()) === weight
        )
          this.cancel();
      },
    });
  }

  saveCriterion(row: CopilotDimensionRow): void {
    if (this.saving()) return;
    const description = this.editText().trim();
    if (description === '') return this.editError.set('calibrationCopilot.edit.emptyCriterion');
    this.itemEvent.emit({
      type: 'saveCriterion',
      key: row.key,
      description,
      onSuccess: () => {
        if (this.editing() === `crit:${row.key}` && this.editText().trim() === description)
          this.cancel();
      },
    });
  }

  saveCase(row: CopilotCaseRow): void {
    if (this.saving()) return;
    const scores: Record<string, number> = {};
    for (const note of row.notes) {
      const raw = this.editScores()[note.key] ?? '';
      const score = Number(raw);
      if (raw.trim() === '' || !Number.isInteger(score) || score < SCORE_MIN || score > SCORE_MAX) {
        return this.editError.set('calibrationCopilot.edit.invalidScore');
      }
      if (score !== note.score) scores[note.key] = score;
    }
    if (Object.keys(scores).length > 0) {
      const sentScores = this.editScores();
      this.itemEvent.emit({
        type: 'saveNotes',
        index: row.index,
        scores,
        onSuccess: () => {
          if (this.editing() === `case:${row.index}` && this.editScores() === sentScores)
            this.cancel();
        },
      });
    } else {
      this.cancel();
    }
  }

  /** Writes one score of the open edit. */
  setScore(key: string, value: string): void {
    this.editScores.update(scores => ({ ...scores, [key]: value }));
  }

  /** Asks the assistant about the criterion of a dimension (the label reads "Criterio · Claridad"). */
  askCriterion(row: CopilotDimensionRow): void {
    const label = `${this.i18n.t('calibrationCopilot.edit.criterion')} · ${row.name}`;
    this.ask(`dimensions[${row.key}].description`, label);
  }

  /** Asks the assistant about this row: the chat gets the focus and a label that can be removed. */
  ask(path: string, label: string): void {
    this.itemEvent.emit({ type: 'ask', path, label });
  }

  emit(event: CopilotItemEvent): void {
    this.itemEvent.emit(event);
  }

  /** Whether a row is the one open for edit. */
  isEditing(key: string): boolean {
    return this.editing() === key;
  }

  /** Whether a conversation score is visible as a number next to its dimension name. */
  scoreText(row: CopilotScoreRow): string {
    return `${row.name}: ${row.score}`;
  }

  private open(key: string): void {
    this.editing.set(key);
    this.editError.set(null);
  }
}
