import { ChangeDetectionStrategy, Component, ViewEncapsulation } from '@angular/core';

/**
 * Stylesheet host of the look of the roadmap feature (tokens, fonts, page chrome). Render it once in
 * the root of every view that uses the roadmap components and give that root the `rm-scope` class.
 */
@Component({
  selector: 'app-roadmap-theme',
  template: '',
  styleUrl: './roadmap-theme.component.css',
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RoadmapThemeComponent {}
