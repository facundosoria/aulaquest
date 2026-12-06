import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { gapColor } from './gap-colors';
import { ArcadeTerrainComponent } from './arcade-terrain.component';

@Component({
  selector: 'div[arcadeBridge]',
  imports: [ArcadeTerrainComponent],
  templateUrl: './arcade-bridge.component.html',
  styleUrl: './arcade-bridge.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeBridgeComponent {
  readonly first = input(false);
  readonly last = input(false);
  readonly hasPit = input(false);
  readonly skinned = input(false);
  readonly plank = input<string | null>(null);
  readonly gapNumber = input.required<number>();
  readonly plankLabel = input<string | null>(null);
  readonly tint = computed(() => gapColor(this.gapNumber()));
}
