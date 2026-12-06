import { GenericIconButton } from '@2026-p4-fe/ui';
import { ChangeDetectionStrategy, Component, input, output, signal } from '@angular/core';
import { TPipe } from '../../../../core/i18n';
import type { MapRect, RegionLayout } from '../../domain/map-layout/map-layout';
import type { LearningMapUnit } from './learning-map-canvas.component';

/** Overview of the map and the visible camera area. */
@Component({
  selector: 'app-learning-map-minimap',
  imports: [GenericIconButton, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './learning-map-minimap.component.html',
  styleUrl: './learning-map-minimap.component.css',
})
export class LearningMapMinimapComponent {
  readonly units = input.required<readonly LearningMapUnit[]>();
  readonly regions = input.required<ReadonlyMap<string, RegionLayout>>();
  readonly box = input.required<string>();
  readonly visibleArea = input.required<MapRect>();
  /** Folded by default: the overview only takes space when asked for. */
  protected readonly open = signal(false);
  readonly pointerStarted = output<PointerEvent>();
  readonly pointerMoved = output<PointerEvent>();
  readonly pointerEnded = output<PointerEvent>();

  protected regionRect(id: string): MapRect {
    return this.regions().get(id) ?? { x: 0, y: 0, width: 0, height: 0 };
  }
}
