import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { GenericButton, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Lists the allowed email domains of an organization. When `editable`, each domain gets a compact
 * icon-only remove button whose full "Remove <domain>" text lives only in its accessible name.
 */
@Component({
  selector: 'app-allowed-domain-list',
  standalone: true,
  imports: [GenericButton, GenericIcon, TPipe],
  templateUrl: './allowed-domain-list.component.html',
  styleUrl: './allowed-domain-list.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AllowedDomainListComponent {
  readonly domains = input.required<readonly string[]>();
  readonly listLabel = input.required<string>();
  readonly editable = input(false);
  readonly disabled = input(false);
  readonly removed = output<string>();
}
