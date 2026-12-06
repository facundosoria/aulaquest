import { ChangeDetectionStrategy, Component, input } from '@angular/core';

export interface ArcadeSealView {
  readonly itemVersionId: number;
  readonly lit: boolean;
  readonly image: string | null;
  readonly imageWidth: string;
}

@Component({
  selector: 'div[arcadeSeals]',
  templateUrl: './arcade-seals.component.html',
  styleUrl: './arcade-seals.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeSealsComponent {
  readonly seals = input.required<readonly ArcadeSealView[]>();
}
