import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericBadge, GenericTitle } from '@2026-p4-fe/ui';

/**
 * Data section: the same header as `app-settings-section` (title, count and an action
 * on the right) with a table or a list inside, following the listing pattern.
 * Project the action with `<... action>` and the body as plain content.
 */
@Component({
  selector: 'app-data-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge, GenericTitle],
  template: `
    <section class="section" [attr.aria-label]="title()">
      <header class="header">
        <generic-title [level]="2">{{ title() }}</generic-title>
        @if (count() !== null) {
          <generic-badge appearance="soft" size="sm" tone="neutral">{{ count() }}</generic-badge>
        }
        <div class="action"><ng-content select="[action]" /></div>
      </header>
      <ng-content />
    </section>
  `,
  styles: `
    :host {
      display: block;
    }

    .section {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
    }

    .header {
      display: flex;
      align-items: center;
      gap: 0.5rem;
    }

    .action {
      margin-inline-start: auto;
    }
  `,
})
export class DataSectionComponent {
  /** Section heading. */
  readonly title = input.required<string>();
  /** Number of items next to the title; hidden when `null`. */
  readonly count = input<number | null>(null);
}
