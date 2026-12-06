import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import {
  GenericBadge,
  GenericButton,
  GenericCard,
  GenericContentCard,
  GenericDataList,
  GenericDisclosure,
  GenericListItem,
  GenericEmptyState,
  GenericIcon,
  GenericItemIcon,
  GenericProgress,
  GenericStat,
  GenericText,
} from '@2026-p4-fe/ui/public-api';

/** Showcase page: Contenedores. */
import { KitUses } from '../kit-uses';

import { EventLine } from '../event-line';

@Component({
  selector: 'tpi-showcase-containers',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EventLine,
    KitUses,
    GenericBadge,
    GenericButton,
    GenericCard,
    GenericContentCard,
    GenericDataList,
    GenericDisclosure,
    GenericListItem,
    GenericEmptyState,
    GenericIcon,
    GenericItemIcon,
    GenericProgress,
    GenericStat,
    GenericText,
  ],
  templateUrl: './containers.page.html',
})
export class ContainersPage {
  readonly containersEvent = signal('');
  readonly statCoins = signal(true);

  readonly disclosureOpen = signal(true);
}
