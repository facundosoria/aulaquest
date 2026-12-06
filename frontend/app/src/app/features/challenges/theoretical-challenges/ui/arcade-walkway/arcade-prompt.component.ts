import { ChangeDetectionStrategy, Component, input } from '@angular/core';

@Component({
  selector: 'div[arcadePrompt]',
  template: '{{ label() }}',
  styleUrl: './arcade-prompt.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadePromptComponent {
  readonly label = input.required<string>();
}
