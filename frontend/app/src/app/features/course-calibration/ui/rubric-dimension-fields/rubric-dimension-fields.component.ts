import { ChangeDetectionStrategy, Component, input, model, output } from '@angular/core';

import { GenericDisclosure, GenericInput, GenericTextarea } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { Level, LEVELS, RubricAnchor, RubricDimension } from '../../data-access/calibration.models';
import { MAX_WEIGHT, MIN_WEIGHT } from '../../data-access/rubric-weights';

/** A change to one anchor field of a dimension. */
export interface AnchorChange {
  readonly level: Level;
  readonly field: keyof RubricAnchor;
  readonly value: string;
}

const EMPTY_ANCHOR: RubricAnchor = { behavior: '', reference_score: null, example: '' };

/**
 * The editable fields of one institutional rubric dimension: criterion, weight and the
 * low/medium/high anchors, inside a disclosure. Used by the course rubric editor and the admin
 * template editor, which own the dimension and its errors; this component only shows them and
 * reports what the person types. Every field carries `data-field="KEY.field"`, so the page can
 * open the disclosure and focus the first invalid field.
 */
@Component({
  selector: 'app-rubric-dimension-fields',
  imports: [GenericDisclosure, GenericInput, GenericTextarea, TPipe],
  templateUrl: './rubric-dimension-fields.component.html',
  styleUrl: './rubric-dimension-fields.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RubricDimensionFieldsComponent {
  /** The dimension being edited. */
  readonly dimension = input.required<RubricDimension>();
  /** Disclosure title (the dimension's name). */
  readonly heading = input.required<string>();
  /** Disclosure summary while closed (weight and whether its anchors are complete). */
  readonly summary = input('');
  /** Whether the fields can be changed. */
  readonly editable = input(false);
  /** Field errors addressed as `KEY.field` (`AUTONOMY.weight`, `AUTONOMY.low.behavior`). */
  readonly errors = input<Readonly<Record<string, string>>>({});
  /** Whether the disclosure is open (two-way). */
  readonly open = model(false);

  readonly criterionChange = output<string>();
  readonly weightChange = output<string>();
  readonly anchorChange = output<AnchorChange>();

  readonly levels = LEVELS;
  readonly minWeight = MIN_WEIGHT;
  readonly maxWeight = MAX_WEIGHT;

  /** @param level anchor level @returns the i18n key of its heading */
  levelKey(level: Level): string {
    return `courses.calibration.rubricEditor.levels.${level}`;
  }

  /** @param field a field of this dimension (`weight`, `low.behavior`) @returns its address */
  fieldOf(field: string): string {
    return `${this.dimension().key}.${field}`;
  }

  /** @param field a field of this dimension @returns its error, or empty when it has none */
  errorOf(field: string): string {
    return this.errors()[this.fieldOf(field)] ?? '';
  }

  /** @param level anchor level @returns the anchor of that level, never null while editing */
  anchorOf(level: Level): RubricAnchor {
    return this.dimension().anchors?.[level] ?? EMPTY_ANCHOR;
  }

  /** @returns the text of a number field (empty when unset) */
  numberText(value: number | null | undefined): string {
    return value === null || value === undefined ? '' : String(value);
  }

  setAnchor(level: Level, field: keyof RubricAnchor, value: string): void {
    this.anchorChange.emit({ level, field, value });
  }
}
