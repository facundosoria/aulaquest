import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { GenericButton, GenericIcon } from '@2026-p4-fe/ui/public-api';

/** Showcase page: Acciones. */
import { KitUses } from '../kit-uses';

@Component({
  selector: 'tpi-showcase-actions',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [KitUses, GenericButton, GenericIcon],
  templateUrl: './actions.page.html',
})
export class ActionsPage {
  readonly buttonDetailOpen = signal(false);
}
