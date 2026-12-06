import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { LEVELS, RubricVersion } from '../../data-access/calibration.models';
import { dimensionLabel, institutionalDimensions } from '../../data-access/rubric-editing';

/**
 * Read-only view of a published rubric template: each dimension with its weight, criterion and
 * anchors, so the teacher knows what the course rubric will start from before creating it.
 */
@Component({
  selector: 'app-rubric-template-preview',
  imports: [TPipe],
  templateUrl: './rubric-template-preview.component.html',
  styleUrl: './rubric-template-preview.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RubricTemplatePreviewComponent {
  private readonly i18n = inject(I18nPort);

  /** The template version to show. */
  readonly template = input.required<RubricVersion>();

  readonly levels = LEVELS;
  readonly dimensions = computed(() => {
    // Read so the default dimension names follow a language change.
    this.i18n.lang();
    return institutionalDimensions(this.template().dimensions).map(dimension => ({
      ...dimension,
      title: dimensionLabel(dimension, key => this.i18n.t(key)),
    }));
  });

  /** @param level anchor level @returns the i18n key of its heading */
  levelKey(level: string): string {
    return `courses.calibration.rubricEditor.levels.${level}`;
  }
}
