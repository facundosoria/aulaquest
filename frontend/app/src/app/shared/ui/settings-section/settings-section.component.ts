import { ChangeDetectionStrategy, Component, input, signal } from '@angular/core';

import { GenericCard, GenericText, GenericTitle } from '@2026-p4-fe/ui';

/**
 * Settings section: a title, an optional description and a card that holds
 * `app-settings-row` rows. Only one row can be open for editing at a time.
 */
@Component({
  selector: 'app-settings-section',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericCard, GenericText, GenericTitle],
  template: `
    <section class="section" [attr.aria-label]="title()">
      <generic-title [level]="2">{{ title() }}</generic-title>
      @if (description()) {
        <generic-text [muted]="true">{{ description() }}</generic-text>
      }
      <generic-card padding="none">
        <ng-content />
      </generic-card>
    </section>
  `,
  styles: `
    :host {
      display: block;
    }

    .section {
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
    }
  `,
})
export class SettingsSectionComponent {
  /** Section heading. */
  readonly title = input.required<string>();
  /** One line under the heading. */
  readonly description = input('');

  /** Id of the row open for editing; rows read it so that opening one closes the others. */
  readonly openRow = signal<string | null>(null);
}
