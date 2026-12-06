import { ChangeDetectionStrategy, Component } from '@angular/core';

import { GenericBadge } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * "Mensaje Institucional Docente" chip for teacher messages (HU3/4 T07).
 * It carries visible text and an accessible name, so the institutional origin
 * is never conveyed by colour alone (WCAG 2.2 AA).
 */
@Component({
  selector: 'app-institutional-message-badge',
  standalone: true,
  imports: [GenericBadge, TPipe],
  template: `
    <generic-badge
      tone="gold"
      appearance="outline"
      size="sm"
      [attr.aria-label]="'chat.teacherDirect.institutionalAria' | t"
    >
      {{ 'chat.teacherDirect.institutionalLabel' | t }}
    </generic-badge>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InstitutionalMessageBadgeComponent {}
