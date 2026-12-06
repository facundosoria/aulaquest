import { ChangeDetectionStrategy, Component } from '@angular/core';
import { BadgeCategory, GenericBadge, GenericIcon } from '@2026-p4-fe/ui/public-api';

/** Showcase page: Etiquetas. */
import { KitUses } from '../kit-uses';

@Component({
  selector: 'tpi-showcase-status',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [KitUses, GenericBadge, GenericIcon],
  templateUrl: './status.page.html',
})
export class StatusPage {
  protected readonly categories: readonly BadgeCategory[] = [1, 2, 3, 4, 5, 6, 7, 8];
}
