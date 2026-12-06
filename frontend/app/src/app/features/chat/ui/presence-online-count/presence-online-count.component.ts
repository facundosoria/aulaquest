import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { TPipe } from '../../../../core/i18n';
import type { ChannelPresenceCount } from '../../data-access/presence.models';
import { PRESENCE_COUNT_UNAVAILABLE } from '../../data-access/presence.models';

/**
 * How many people are online in a group channel (HU3/18 T07).
 *
 * Renders nothing when the count is unavailable. `available: false` means the
 * backend could not determine the count — the viewer may not be allowed to see
 * it, or the presence store could not be read — so "0 personas en línea" would
 * be a lie. An available count of zero is a real answer and is stated as such.
 *
 * Accessibility: the number is always read as a sentence ("3 personas en
 * línea"), never as a bare figure, and the line is a polite live region so a
 * change is announced without stealing focus.
 */
@Component({
  selector: 'app-presence-online-count',
  standalone: true,
  imports: [TPipe],
  templateUrl: './presence-online-count.component.html',
  styleUrl: './presence-online-count.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PresenceOnlineCountComponent {
  /** Count as the backend reported it. Unavailable by default, so nothing shows. */
  readonly count = input<ChannelPresenceCount>(PRESENCE_COUNT_UNAVAILABLE);

  /** Whether there is a count to state at all. */
  readonly visible = computed(() => this.count().available);

  /** People online; zero while the count is unavailable (and then not rendered). */
  readonly online = computed(() => {
    const count = this.count();
    return count.available ? count.online : 0;
  });

  /**
   * Dictionary key of the sentence. Singular and plural are separate keys
   * because the dictionaries carry no plural rules, and "1 personas en línea"
   * would be wrong.
   */
  readonly labelKey = computed(() => {
    const online = this.online();
    if (online === 0) {
      return 'chat.presence.count.none';
    }
    return online === 1 ? 'chat.presence.count.one' : 'chat.presence.count.many';
  });
}
