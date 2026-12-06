import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { SocialNetwork, describeSocialLink } from '../../../../core/utils/social-link.util';
import { SocialNetworkIconComponent } from '../../../../shared/ui/social-network-icon/social-network-icon.component';
import {
  PROFILE_NETWORKS,
  ProfileDetails,
  assignLinkSlots,
} from '../../data-access/profile-details.models';
import {
  countryLabel,
  placeLabelKey,
  timeZoneLabel,
} from '../../data-access/profile-details.options';

/** A cleared text field is stored blank, so empty counts as not set too. */
function textOrNull(value: string | null): string | null {
  return value !== null && value.trim() !== '' ? value : null;
}

interface SocialRow {
  network: SocialNetwork;
  visible: string;
  href: string | null;
}

/** One row per network. A missing address has no href; the template shows "not set". */
function networkRows(links: readonly string[] | null | undefined): SocialRow[] {
  const slots = assignLinkSlots(links);
  return PROFILE_NETWORKS.map(network => {
    const stored = slots[network] ? describeSocialLink(slots[network]) : null;
    return stored
      ? { network, visible: stored.visible, href: stored.href }
      : { network, visible: '', href: null };
  });
}

/**
 * Read-only view of an extended profile: country, city, time zone, workplace, whether the e-mail
 * is visible to the course, and the personal links. It has no edit control of any kind, so it
 * serves both the caller's own profile card (which adds its own button and form around it) and
 * the profile of another account.
 */
@Component({
  selector: 'app-profile-details-view',
  standalone: true,
  imports: [TPipe, SocialNetworkIconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './profile-details-view.component.html',
  styleUrl: './profile-details-view.component.css',
})
export class ProfileDetailsViewComponent {
  private readonly i18n = inject(I18nPort);

  readonly details = input.required<ProfileDetails>();
  /**
   * Translation key of the e-mail visibility row. The default speaks in the first person, as the
   * caller's own profile does; the profile of another account passes a neutral one.
   */
  readonly emailVisibleLabel = input('profile.details.emailVisible');

  /**
   * The date every GMT offset is read at. It is taken again whenever the details change, so a tab
   * left open across a daylight saving change shows the right offset the next time it is used.
   */
  private readonly offsetDate = computed(() => {
    this.details();
    return new Date();
  });

  /** Read view rows; `value: null` renders as "not set". */
  protected readonly rows = computed(() => {
    const details = this.details();
    return [
      {
        key: 'country',
        label: 'profile.details.country',
        // Named on its own: the read view does not need the whole list, only this country.
        value: details.country ? countryLabel(details.country, this.i18n.locale()) : null,
        wide: false,
      },
      {
        key: 'city',
        label: placeLabelKey(details.country, details.city),
        value: textOrNull(details.city),
        wide: false,
      },
      {
        key: 'timeZone',
        label: 'profile.details.timeZone',
        value: details.timeZone
          ? timeZoneLabel(details.timeZone, this.i18n, this.offsetDate())
          : null,
        wide: false,
      },
      {
        key: 'workplace',
        label: 'profile.details.workplace',
        value: textOrNull(details.workplace),
        wide: false,
      },
      {
        key: 'emailVisibleToCourse',
        label: this.emailVisibleLabel(),
        value: this.i18n.t(
          details.emailVisibleToCourse ? 'profile.details.yes' : 'profile.details.no',
        ),
        wide: true,
      },
    ];
  });

  protected readonly socialRows = computed(() => networkRows(this.details().socialLinks));
}
