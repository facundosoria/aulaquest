import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericDisclosure,
  GenericInput,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { Level, LEVELS, RubricAnchor } from '../../data-access/calibration.models';
import { PACK_KEY_MAX, PACK_LABEL_MAX, PackDimension } from '../../data-access/catalogs.models';
import { anchorOf, newDimension, parseNumber } from '../../data-access/custom-dimensions';
import { weightTotal } from '../../data-access/rubric-weights';

/**
 * The list of free dimensions of a modular rubric: add, remove and edit each one's name, key,
 * criterion, weight and three anchors. The page that owns the rubric holds the dimensions and
 * their errors (addressed as `index.field`); this component shows them and reports every change
 * as the whole new list.
 */
@Component({
  selector: 'app-custom-dimensions-editor',
  imports: [GenericButton, GenericCallout, GenericDisclosure, GenericInput, GenericTextarea, TPipe],
  templateUrl: './custom-dimensions-editor.component.html',
  styleUrl: './custom-dimensions-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CustomDimensionsEditorComponent {
  private readonly i18n = inject(I18nPort);

  /** The dimensions being edited. */
  readonly dimensions = input.required<readonly PackDimension[]>();
  /** Whether the fields can be changed. */
  readonly editable = input(false);
  /** Whether adding and removing are blocked (a save or a publish is running). */
  readonly busy = input(false);
  /** Field errors addressed as `index.field`, and `dimensions` for the whole list. */
  readonly errors = input<Readonly<Record<string, string>>>({});

  /** The whole list after a change. */
  readonly dimensionsChange = output<PackDimension[]>();

  readonly levels = LEVELS;
  readonly keyMax = PACK_KEY_MAX;
  readonly labelMax = PACK_LABEL_MAX;
  readonly totalWeight = computed(() => weightTotal(this.dimensions()).total);

  private lastId = 0;
  /** Where the last removal was, so the ids of the dimensions after it move up with them. */
  private removedAt: number | null = null;
  /**
   * A stable id per dimension for the `@for` track: every edit replaces the dimension object and
   * its key can be typed, so neither identifies it; an index would hand a removed dimension's
   * disclosure and focus to the one after it.
   */
  private readonly ids = linkedSignal<readonly PackDimension[], number[]>({
    source: this.dimensions,
    computation: (dimensions, previous) => {
      const removedAt = this.removedAt;
      this.removedAt = null;
      const before = previous?.value ?? [];
      if (before.length === dimensions.length) {
        return before;
      }
      if (removedAt !== null && before.length === dimensions.length + 1) {
        return before.filter((_, i) => i !== removedAt);
      }
      if (before.length > 0 && before.length + 1 === dimensions.length) {
        return [...before, this.newId()];
      }
      return dimensions.map(() => this.newId());
    },
  });

  /** @param index a dimension's position @returns its id for the track */
  idAt(index: number): number {
    return this.ids()[index] ?? -index - 1;
  }

  /** @param level anchor level @returns the i18n key of its heading */
  levelKey(level: string): string {
    return `courses.calibration.rubricEditor.levels.${level}`;
  }

  /** @returns the text of a number field (empty when unset) */
  numberText(value: number | null | undefined): string {
    return value === null || value === undefined ? '' : String(value);
  }

  errorOf(field: string): string {
    return this.errors()[field] ?? '';
  }

  /** @returns the dimension's anchor of a level, never null while editing */
  anchorAt(dimension: PackDimension, level: Level): RubricAnchor {
    return anchorOf(dimension, level);
  }

  /** @returns the disclosure title of a dimension */
  titleOf(dimension: PackDimension, index: number): string {
    return (
      dimension.label.trim() ||
      this.i18n.t('courses.calibration.packs.editor.untitled', { n: index + 1 })
    );
  }

  /** @returns the disclosure summary of a dimension: its key and weight */
  summaryOf(dimension: PackDimension): string {
    const key = dimension.key.trim() || '—';
    const weight = dimension.weight === null ? '—' : `${dimension.weight} %`;
    return `${key} · ${weight}`;
  }

  add(): void {
    this.dimensionsChange.emit([...this.dimensions(), newDimension(this.dimensions())]);
  }

  remove(index: number): void {
    this.removedAt = index;
    this.dimensionsChange.emit(this.dimensions().filter((_, i) => i !== index));
  }

  setField(index: number, field: 'key' | 'label' | 'criterion', value: string): void {
    this.patch(index, dimension => ({ ...dimension, [field]: value }));
  }

  setWeight(index: number, value: string): void {
    this.patch(index, dimension => ({ ...dimension, weight: parseNumber(value) }));
  }

  setAnchor(index: number, level: Level, field: keyof RubricAnchor, value: string): void {
    this.patch(index, dimension => {
      const next = field === 'reference_score' ? parseNumber(value) : value;
      return {
        ...dimension,
        anchors: {
          ...dimension.anchors,
          [level]: { ...anchorOf(dimension, level), [field]: next },
        },
      };
    });
  }

  private newId(): number {
    this.lastId += 1;
    return this.lastId;
  }

  private patch(index: number, change: (dimension: PackDimension) => PackDimension): void {
    this.dimensionsChange.emit(
      this.dimensions().map((item, i) => (i === index ? change(item) : item)),
    );
  }
}
