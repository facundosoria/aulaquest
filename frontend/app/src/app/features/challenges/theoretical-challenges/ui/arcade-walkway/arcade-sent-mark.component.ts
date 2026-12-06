import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { TPipe } from '../../../../../core/i18n';
import { SentCheckComponent } from '../sent-check/sent-check.component';

@Component({
  selector: 'div[arcadeSentMark]',
  imports: [SentCheckComponent, TPipe],
  templateUrl: './arcade-sent-mark.component.html',
  styleUrl: './arcade-sent-mark.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeSentMarkComponent {
  readonly shown = input(false);
}
