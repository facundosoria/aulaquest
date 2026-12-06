import { ChangeDetectionStrategy, Component, input, model } from '@angular/core';

import { GenericDisclosure, GenericIconName } from '@2026-p4-fe/ui';

/** Whether a settings section is untouched, holds unsaved changes or holds an invalid field. */
export type CohortSettingsSectionState = 'idle' | 'modified' | 'invalid';

/**
 * One collapsible section of the course settings. It wraps GenericDisclosure to show
 * its title in the interface font, a colored dot when it is modified or invalid, and a
 * danger tone for destructive actions. The whole header opens and closes it.
 */
@Component({
  selector: 'app-cohort-settings-section',
  standalone: true,
  imports: [GenericDisclosure],
  template: `
    <generic-disclosure
      [icon]="icon()"
      [title]="title()"
      [summary]="summary()"
      [open]="open()"
      (openChange)="open.set($event)"
    >
      <ng-content />
    </generic-disclosure>
  `,
  styleUrl: './cohort-settings-section.component.css',
  host: {
    '[class.is-modified]': "state() === 'modified'",
    '[class.is-invalid]': "state() === 'invalid'",
    '[class.is-danger]': "tone() === 'danger'",
    '[class.red-state-dot]': 'redStateDot()',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortSettingsSectionComponent {
  readonly title = input.required<string>();
  readonly icon = input<GenericIconName | null>(null);
  /** One-line description shown while the section is closed. */
  readonly summary = input('');
  readonly state = input<CohortSettingsSectionState>('idle');
  readonly tone = input<'default' | 'danger'>('default');
  readonly redStateDot = input(false);
  readonly open = model(false);
}
