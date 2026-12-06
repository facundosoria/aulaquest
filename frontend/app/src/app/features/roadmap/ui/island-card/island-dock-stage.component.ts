import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericIcon } from '@2026-p4-fe/ui';

@Component({
  selector: 'app-island-dock-stage',
  imports: [GenericIcon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span class="island-aura"></span>
    <img class="island-emblem" [src]="image()" alt="" />
    @if (locked()) {
      <span class="island-stage-lock"><generic-icon name="lock" [size]="26" /></span>
    }
    @if (complete()) {
      <span class="island-medal"><generic-icon name="check" [size]="16" /></span>
    }
  `,
  host: {
    class: 'island-stage',
    '[class.complete]': 'complete()',
    '[class.locked]': 'locked()',
    'aria-hidden': 'true',
  },
  styleUrl: './island-dock-stage.component.css',
})
export class IslandDockStageComponent {
  readonly image = input.required<string>();
  readonly complete = input(false);
  readonly locked = input(false);
}
