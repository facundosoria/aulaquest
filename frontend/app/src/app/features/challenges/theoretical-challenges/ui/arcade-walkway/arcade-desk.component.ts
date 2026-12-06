import { ChangeDetectionStrategy, Component, input } from '@angular/core';

@Component({
  selector: 'div[arcadeDesk]',
  templateUrl: './arcade-desk.component.html',
  styleUrl: './arcade-desk.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeDeskComponent {
  readonly gapLabel = input<string | null>(null);
}
