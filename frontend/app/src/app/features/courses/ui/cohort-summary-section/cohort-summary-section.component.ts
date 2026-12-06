import { ChangeDetectionStrategy, Component, input, model } from '@angular/core';

import { GenericDisclosure, GenericIconName } from '@2026-p4-fe/ui';

/**
 * One closed-by-default section of the cohort summary, drawn like the sections of the course
 * settings: an icon, the title, a one-line summary while it is closed, and a chevron. It wraps
 * GenericDisclosure so the whole header opens and closes it, the arrow included.
 */
@Component({
  selector: 'app-cohort-summary-section',
  imports: [GenericDisclosure],
  template: `
    <generic-disclosure
      [icon]="icon()"
      [title]="title()"
      [summary]="summary()"
      [open]="open()"
      (openChange)="open.set($event)"
    >
      <ng-content select="[disclosureActions]" disclosureActions />
      <ng-content />
    </generic-disclosure>
  `,
  styleUrl: './cohort-summary-section.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortSummarySectionComponent {
  readonly title = input.required<string>();
  readonly icon = input<GenericIconName | null>(null);
  /** One-line description shown while the section is closed. */
  readonly summary = input('');
  readonly open = model(false);
}
