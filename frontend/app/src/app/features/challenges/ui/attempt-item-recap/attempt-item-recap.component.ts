import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericIcon, GenericItemIcon, GenericStatusIcon, GenericTitle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  ITEM_RECAP_KINDS,
  type AttemptItemRecapItem,
} from '../../data-access/node-feedback.service';

/** Shared result interstitial for consumed and retained challenge items. */
@Component({
  selector: 'app-attempt-item-recap',
  imports: [GenericIcon, GenericItemIcon, GenericStatusIcon, GenericTitle, TPipe],
  templateUrl: './attempt-item-recap.component.html',
  styleUrl: './attempt-item-recap.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptItemRecapComponent {
  readonly items = input.required<readonly AttemptItemRecapItem[]>();
  readonly showHeading = input(true);

  itemNameKey(effect: string): string {
    return Object.hasOwn(ITEM_RECAP_KINDS, effect)
      ? `challengeItemRecap.itemNames.${effect}`
      : 'challengeItemRecap.itemUsed';
  }

  /**
   * The sentence of what the item did.
   * @param effect the item's effect
   * @param used   whether it was spent in the attempt
   * @param noGain a boost that had nothing to multiply: it says so instead of "applied"
   */
  itemStatusKey(effect: string, used: boolean, noGain = false): string {
    if (!Object.hasOwn(ITEM_RECAP_KINDS, effect)) {
      return used ? 'challengeItemRecap.itemUsed' : 'challengeItemRecap.itemKept';
    }
    if (used && noGain && effect !== 'ABSORB_FAILURE') {
      return `challengeItemRecap.itemStatus.${effect}.noGain`;
    }
    return `challengeItemRecap.itemStatus.${effect}.${used ? 'used' : 'kept'}`;
  }
}
