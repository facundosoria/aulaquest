import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericIcon, GenericIconButton } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { NotificationMuteService } from '../../data-access/notification-mute.service';

/**
 * Speaker beside a notification title. Pressed, it shows the muted speaker and that
 * category no longer plays its arrival sound.
 */
@Component({
  selector: 'app-notification-mute',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, GenericIconButton],
  template: `
    <button
      genericIconButton
      type="button"
      class="mute"
      [class.is-muted]="muted()"
      [attr.aria-pressed]="muted()"
      [attr.aria-label]="label()"
      (click)="toggle($event)"
    >
      <generic-icon [name]="muted() ? 'volume-off' : 'volume-high'" [size]="16" />
    </button>
  `,
  styles: `
    :host {
      display: inline-flex;
      flex: none;
    }

    .mute {
      display: inline-grid;
      place-items: center;
      width: 1.75rem;
      height: 1.75rem;
      padding: 0;
      border: 0;
      border-radius: var(--radius-control);
      background: transparent;
      color: var(--tpi-text-secondary);
      cursor: pointer;
    }

    .mute:hover,
    .mute:focus-visible {
      color: var(--tpi-text);
      background: color-mix(in srgb, var(--tpi-text) 8%, transparent);
    }

    .mute:focus-visible {
      outline: 2px solid var(--tpi-primary);
      outline-offset: 2px;
    }

    .mute.is-muted {
      color: var(--tpi-text-secondary);
    }
  `,
})
export class NotificationMuteComponent {
  private readonly mute = inject(NotificationMuteService);
  private readonly i18n = inject(I18nPort);

  /** Category code of the notice or of the preference row. */
  readonly category = input<string | null>(null);

  readonly muted = computed(() => this.mute.isMuted(this.category()));

  readonly label = computed(() => {
    const key = this.muted() ? 'notifications.mute.unmute' : 'notifications.mute.mute';
    return this.i18n.t(key);
  });

  protected toggle(event: Event): void {
    event.stopPropagation();
    event.preventDefault();
    this.mute.toggle(this.category());
  }
}
