import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
} from '@angular/core';

import { GenericButton, GenericIcon, GenericTextarea } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { Criterion } from '../../data-access/authoring-criteria';
import { LevelDraft } from '../../data-access/bundle-draft';
import { AUTHORING_LIMITS, BUNDLE_LEVELS } from '../../data-access/rubric-authoring.models';
import { CALIBRATION_HELP } from '../../help-topics';
import { ScoreBarComponent } from '../score-bar/score-bar.component';

/** A change to one level of the criterion on display. */
export interface LevelEdit {
  level: number;
  patch: Partial<LevelDraft>;
}

/** One level as the editor shows it; the score is null while it has none. */
export interface LevelView {
  behavior: string;
  example: string;
  score: number | null;
}

/**
 * The three levels of one criterion in rows (low, medium, high): what the student does, an
 * example and the score on a straight bar. The score has to go up from low to high. The admin's
 * template uses it too, with the example optional and read-only once published.
 */
@Component({
  selector: 'app-levels-editor',
  imports: [
    GenericButton,
    GenericIcon,
    GenericTextarea,
    HelpHintComponent,
    ScoreBarComponent,
    TPipe,
  ],
  templateUrl: './levels-editor.component.html',
  styleUrl: './levels-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LevelsEditorComponent {
  readonly criteria = input.required<readonly Criterion[]>();
  readonly dimension = input.required<{ levels: readonly LevelView[] }>();
  readonly index = input.required<number>();
  readonly disabled = input(false);
  /** The example may stay empty (the admin's template). */
  readonly exampleOptional = input(false, { transform: booleanAttribute });
  /** Only the score of each level changes: what the student does and the example are read only. */
  readonly scoresOnly = input(false, { transform: booleanAttribute });
  /** Errors the host found, by `<level>.behavior` or `<level>.reference_score`, translated. */
  readonly errors = input<Readonly<Record<string, string>>>({});
  readonly levelChange = output<LevelEdit>();
  readonly move = output<number>();

  protected readonly help = CALIBRATION_HELP;
  protected readonly levels = BUNDLE_LEVELS;
  protected readonly maxText = AUTHORING_LIMITS.levelTextMax;
  protected readonly criterion = computed(() => this.criteria()[this.index()]);

  /** @returns whether the level's score is not above the previous one */
  protected outOfOrder(position: number): boolean {
    const levels = this.dimension().levels;
    const score = levels[position]?.score ?? null;
    const previous = levels[position - 1]?.score ?? null;
    return position > 0 && score !== null && previous !== null && score <= previous;
  }

  /** @returns the error the host found for a field of a level, or '' */
  protected errorOf(position: number, field: 'behavior' | 'reference_score'): string {
    return this.errors()[`${this.levels[position]}.${field}`] ?? '';
  }

  protected change(level: number, patch: Partial<LevelDraft>): void {
    this.levelChange.emit({ level, patch });
  }
}
