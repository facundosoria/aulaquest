import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { GenericButtonStyle, GenericSegmented, type GenericSegmentedOption } from '@2026-p4-fe/ui';
import { TPipe } from '../../../../core/i18n';

/** Camera and connection actions for the learning map. */
@Component({
  selector: 'app-learning-map-toolbar',
  imports: [GenericButtonStyle, GenericSegmented, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './learning-map-toolbar.component.html',
  styleUrl: './learning-map-toolbar.component.css',
})
export class LearningMapToolbarComponent {
  readonly hasSource = input(false);
  readonly hasTarget = input(false);
  readonly zoomPercent = input.required<number>();
  readonly shapeOptions = input.required<GenericSegmentedOption[]>();
  readonly nodeShape = input.required<string>();
  readonly manualEditing = input(false);
  readonly zoomRequested = output<number>();
  readonly fitRequested = output<void>();
  readonly shapeChanged = output<string>();
  readonly createRequested = output<void>();
  readonly cancelRequested = output<void>();
  readonly confirmRequested = output<void>();
  readonly resetLayoutRequested = output<void>();
}
