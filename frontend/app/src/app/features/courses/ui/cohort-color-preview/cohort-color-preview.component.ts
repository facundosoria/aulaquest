import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericBadge, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/** Small mock of a course card tinted with the color being picked. */
@Component({
  selector: 'app-cohort-color-preview',
  standalone: true,
  imports: [GenericBadge, GenericIcon, TPipe],
  templateUrl: './cohort-color-preview.component.html',
  styleUrl: './cohort-color-preview.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortColorPreviewComponent {
  /** Hex color, or `''` while the course has none. */
  readonly color = input('');
  /** Name shown on the mock; a placeholder name is used when empty. */
  readonly courseName = input('');
}
