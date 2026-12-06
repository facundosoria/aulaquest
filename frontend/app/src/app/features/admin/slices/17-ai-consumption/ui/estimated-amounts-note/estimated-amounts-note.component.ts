import { ChangeDetectionStrategy, Component } from '@angular/core';

import { GenericStatusIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';

/**
 * Information every AI consumption screen shows: the costs are estimated from tokens and a price
 * table, so they may differ from the provider's invoice (the service marks every answer
 * `estimated`). It is a quiet line, not an alert: nothing is wrong and nothing is asked of the admin.
 */
@Component({
  selector: 'app-estimated-amounts-note',
  standalone: true,
  imports: [GenericStatusIcon, TPipe],
  template: `
    <p class="note">
      <span aria-hidden="true"><generic-status-icon tone="info" [size]="18" /></span>
      <span>
        <strong>{{ 'admin.aiConsumption.estimated.title' | t }}.</strong>
        {{ 'admin.aiConsumption.estimated.body' | t }}
      </span>
    </p>
  `,
  styleUrl: './estimated-amounts-note.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EstimatedAmountsNoteComponent {}
