import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';

/**
 * First line of each tab of the moderation screen: a short sentence on what the tab is for,
 * the help button that opens the longer explanation, and on the right the main action of the
 * tab when it has one (projected). The three tabs share it so they read the same way.
 */
@Component({
  selector: 'app-community-moderation-intro',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [HelpHintComponent],
  template: `
    <div class="intro">
      <p class="intro-text">
        {{ text() }}
        <app-help-hint [topic]="topic()" />
      </p>
      <ng-content />
    </div>
  `,
  styleUrl: './moderation-intro.component.css',
})
export class ModerationIntroComponent {
  /** What the tab is for, in one sentence (already translated). */
  readonly text = input.required<string>();

  /** Help with the longer explanation, opened from the button next to the text. */
  readonly topic = input.required<HelpTopic>();
}
