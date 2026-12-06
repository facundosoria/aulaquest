import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { TPipe } from '../../../../core/i18n';
import { hasPresenceIndicator } from '../../data-access/presence.logic';
import type { PresenceStatus } from '../../data-access/presence.models';

/**
 * Presence of one person next to their name (HU3/18 T07).
 *
 * Renders nothing at all when the status is `UNKNOWN`: that value means the
 * presence could not be determined — the viewer may not share an active course
 * with the person, or the presence store could not be read — and showing a grey
 * dot there would tell the user the person is offline, which is not known.
 *
 * Accessibility: the dot never carries the meaning on its own. `ONLINE` is a
 * filled dot and `OFFLINE` a hollow ring, so the two differ in shape and not
 * only in colour, and both are accompanied by the translated text "en línea" /
 * "desconectado" — visible when `showLabel` is set, and read by screen readers
 * either way.
 */
@Component({
  selector: 'app-presence-dot',
  standalone: true,
  imports: [TPipe],
  templateUrl: './presence-dot.component.html',
  styleUrl: './presence-dot.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PresenceDotComponent {
  /** Presence of the person. Defaults to `UNKNOWN`, which renders nothing. */
  readonly status = input<PresenceStatus>('UNKNOWN');

  /**
   * Whether the state text is shown on screen next to the dot. Screen readers
   * always get it; a compact row keeps it hidden, a header shows it.
   */
  readonly showLabel = input(false);

  /** Whether there is anything to render: `UNKNOWN` shows no indicator. */
  readonly visible = computed(() => hasPresenceIndicator(this.status()));

  readonly isOnline = computed(() => this.status() === 'ONLINE');

  /** Dictionary key of the state text. */
  readonly labelKey = computed(() =>
    this.isOnline() ? 'chat.presence.online' : 'chat.presence.offline',
  );
}
