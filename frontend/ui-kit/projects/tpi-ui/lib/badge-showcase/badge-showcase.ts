import { NgTemplateOutlet } from '@angular/common';
import { booleanAttribute, ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { GenericIcon } from '../icon/icon';
import { GenericInsigniaIcon } from '../insignia-icon/insignia-icon';
import { GenericAchievementBadge } from './badge-showcase.models';

@Component({
  selector: 'generic-badge-showcase',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericInsigniaIcon, GenericIcon, NgTemplateOutlet],
  templateUrl: './badge-showcase.html',
  styleUrl: './badge-showcase.css',
})
/** Grid of achievement badges (insignias), earned or locked, as in the mock's badge catalogue. */
export class GenericBadgeShowcase {
  /** Badges to render, in order. */
  readonly badges = input<GenericAchievementBadge[]>([]);
  /**
   * Renders each badge as a button that emits `badgeClick`. `false` renders a read-only list
   * (`ul`/`li`) with no tab stops and no `badgeClick` emission.
   */
  readonly interactive = input(true, { transform: booleanAttribute });
  /** Visible text of the status chip of an earned badge. */
  readonly earnedLabel = input('Obtenida');
  /** Visible text of the status chip of a locked badge. */
  readonly lockedLabel = input('Bloqueada');
  /** Accessible name prefix of each badge, e.g. "Insignia" gives "Insignia: Pionero, obtenida". */
  readonly badgeLabel = input('Insignia');
  /** Emits the clicked badge, earned or not. Never emits when `interactive` is `false`. */
  readonly badgeClick = output<GenericAchievementBadge>();

  private readonly idBase = uniqueId('generic-badge-showcase');

  /** Status chip text for a badge. */
  statusFor(badge: GenericAchievementBadge): string {
    return badge.earned ? this.earnedLabel() : this.lockedLabel();
  }

  /** Accessible name of an interactive badge: prefix, label and status (description is described-by). */
  ariaLabelFor(badge: GenericAchievementBadge): string {
    const prefix = this.badgeLabel() ? `${this.badgeLabel()}: ` : '';
    return `${prefix}${badge.label}, ${this.statusFor(badge).toLowerCase()}`;
  }

  /** Stable id of the description element of a badge. */
  descriptionId(badge: GenericAchievementBadge): string {
    return `${this.idBase}-${badge.id}-desc`;
  }

  onClick(badge: GenericAchievementBadge): void {
    if (this.interactive()) {
      this.badgeClick.emit(badge);
    }
  }
}
