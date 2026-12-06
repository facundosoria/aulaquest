import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { BADGE_ICON_TIERS, type BadgeIconTier } from '../../data-access/badges/badges.models';
import { TIER_COLORS } from '../badge-icons/badge-icon-tier';

/**
 * Color of the badge: the original one of the icon or one of the metals. Each option is a kit
 * button that shows its color and its name, so it reads without guessing what a bare circle means.
 */
@Component({
  selector: 'app-badge-tier-picker',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, TPipe],
  templateUrl: './badge-tier-picker.component.html',
  styleUrl: './badge-tier-picker.component.css',
})
export class BadgeTierPickerComponent {
  /** Chosen metal, or null for the icon's own colors. */
  readonly tier = input<BadgeIconTier | null>(null);

  /** The teacher picked a metal, or null to go back to the icon's own colors. */
  readonly tierChange = output<BadgeIconTier | null>();

  protected readonly tiers = BADGE_ICON_TIERS;
  protected readonly swatch = (tier: BadgeIconTier): string => TIER_COLORS[tier].main;
}
