import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * Head shared by the screens of the "Consumo de IA" tab: the heading (with its help beside it) on
 * the left and the controls of the screen (period, search, view switch) on the right, on one row
 * and not in a bar of their own. When the row runs out of width the controls wrap under the
 * heading, still right-aligned.
 *
 * The heading and its help go in the default slot; the controls go in the slot marked `filters`.
 * The page keeps its own `h1`, `fieldset` or `role="search"` wrapper: this only lays them out.
 */
@Component({
  selector: 'app-consumption-page-head',
  standalone: true,
  template: `
    <header class="head">
      <div class="title"><ng-content /></div>
      <div class="controls"><ng-content select="[filters]" /></div>
    </header>
  `,
  styleUrl: './consumption-page-head.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConsumptionPageHeadComponent {}
