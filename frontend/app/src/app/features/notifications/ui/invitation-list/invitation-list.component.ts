import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericIconButton,
  GenericSkeleton,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  type ExternalInvitation,
  invitationKey,
} from '../../data-access/models/external-invitations.model';
import { absoluteTime, relativeTime } from '../../data-access/notification-time';
import { DiscordMarkComponent } from '../discord-mark/discord-mark.component';
import { TelegramMarkComponent } from '../telegram-mark/telegram-mark.component';

/**
 * Pending invitations of a student, one card per course group: the Telegram group and the
 * Discord server of a course are answered apart. Accepting opens the group; declining only
 * hides the invitation. The owner talks to the backend.
 */
@Component({
  selector: 'app-invitation-list',
  imports: [
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericIconButton,
    GenericSkeleton,
    GenericTooltip,
    DiscordMarkComponent,
    TelegramMarkComponent,
    TPipe,
  ],
  template: `
    @if (loading() && invitations().length === 0) {
      <div class="invitations" aria-busy="true">
        @for (placeholder of placeholders; track placeholder) {
          <generic-skeleton variant="card" [lines]="2" />
        }
      </div>
    } @else if (failed()) {
      <generic-callout tone="danger" [title]="'notifications.invitations.loadError' | t">
        <generic-button action variant="ghost" size="sm" type="button" (click)="retry.emit()">
          {{ 'common.actions.retry' | t }}
        </generic-button>
      </generic-callout>
    } @else if (invitations().length === 0) {
      <generic-empty-state
        [title]="'notifications.invitations.empty.title' | t"
        [description]="'notifications.invitations.empty.description' | t"
      />
    } @else {
      <ul class="invitations">
        @for (invitation of invitations(); track key(invitation)) {
          <li>
            <article class="invitation" [attr.aria-label]="title(invitation)">
              <span
                class="invitation-icon"
                [class.invitation-icon-discord]="invitation.channel === 'DISCORD'"
                aria-hidden="true"
              >
                @if (invitation.channel === 'TELEGRAM') {
                  <app-telegram-mark />
                } @else {
                  <app-discord-mark />
                }
              </span>
              <div class="invitation-text">
                <p class="invitation-eyebrow">{{ courseName(invitation) }}</p>
                <h3 class="invitation-title">
                  {{ title(invitation) }}
                  <generic-tooltip [text]="help(invitation)">
                    <button
                      genericIconButton
                      type="button"
                      class="help-mark"
                      [attr.aria-label]="help(invitation)"
                    >
                      ?
                    </button>
                  </generic-tooltip>
                </h3>
                @if (invitation.invited_at; as invitedAt) {
                  <time class="invitation-time" [attr.datetime]="invitedAt">
                    {{ when(invitedAt) }}
                    <span class="tpi-sr-only">{{ fullDate(invitedAt) }}</span>
                  </time>
                }
              </div>
              <div class="invitation-actions">
                <generic-button
                  variant="ghost"
                  size="sm"
                  type="button"
                  [disabled]="busyKey() === key(invitation)"
                  (click)="declined.emit(invitation)"
                >
                  {{ 'notifications.invitations.decline' | t }}
                </generic-button>
                <generic-button
                  variant="primary"
                  size="sm"
                  type="button"
                  [disabled]="busyKey() === key(invitation)"
                  (click)="accepted.emit(invitation)"
                >
                  {{ 'notifications.invitations.accept' | t }}
                </generic-button>
              </div>
            </article>
          </li>
        }
      </ul>
    }
  `,
  styles: `
    :host {
      display: block;
    }

    .invitations {
      display: grid;
      gap: var(--space-3);
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .invitation {
      display: grid;
      grid-template-columns: auto minmax(0, 1fr) auto;
      align-items: center;
      gap: var(--space-4);
      padding: var(--space-4) var(--space-5);
      border: 1px solid var(--border-subtle);
      border-inline-start: 3px solid var(--accent-primary);
      border-radius: var(--radius-card);
      background: var(--bg-surface);
    }

    .invitation-icon {
      display: inline-grid;
      place-items: center;
      width: 3rem;
      height: 3rem;
      border-radius: var(--radius-control);
      background: color-mix(in srgb, var(--tpi-primary) 14%, transparent);
      color: var(--tpi-primary);
    }

    .invitation-icon-discord {
      background: color-mix(in srgb, var(--accent-secondary) 14%, transparent);
      color: var(--accent-secondary);
    }

    .invitation-text {
      display: grid;
      gap: var(--space-1);
      min-width: 0;
    }

    .invitation-eyebrow,
    .invitation-title,
    .invitation-help {
      margin: 0;
      overflow-wrap: anywhere;
    }

    .invitation-eyebrow {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-micro);
      font-weight: 700;
      letter-spacing: 0.08em;
      text-transform: uppercase;
    }

    .invitation-title {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      font-size: var(--fs-ui);
      font-weight: 700;
    }

    .help-mark {
      display: inline-grid;
      place-items: center;
      flex: none;
      width: 1.25rem;
      height: 1.25rem;
      padding: 0;
      border: 1px solid var(--tpi-border);
      border-radius: 50%;
      background: transparent;
      color: var(--tpi-text-secondary);
      font: inherit;
      font-size: var(--fs-micro);
      font-weight: 700;
      line-height: 1;
      cursor: pointer;
    }

    .invitation-help {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }

    .invitation-time {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-micro);
    }

    .invitation-actions {
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: var(--space-2);
    }

    @media (width <= 40rem) {
      .invitation {
        grid-template-columns: auto minmax(0, 1fr);
      }

      .invitation-actions {
        grid-column: 1 / -1;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InvitationListComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly invitations = input<readonly ExternalInvitation[]>([]);
  readonly loading = input(false);
  readonly failed = input(false);
  /** Invitation being answered; its buttons wait for the backend. */
  readonly busyKey = input<string | null>(null);
  /** Moment the relative times are counted from. */
  readonly now = input<Date>(new Date());

  readonly accepted = output<ExternalInvitation>();
  readonly declined = output<ExternalInvitation>();
  readonly retry = output<void>();

  protected readonly placeholders = [0, 1];
  private readonly locale = computed(() => this.i18n.locale());

  protected key(invitation: ExternalInvitation): string {
    return invitationKey(invitation);
  }

  protected courseName(invitation: ExternalInvitation): string {
    const name = invitation.course_name?.trim();
    return name !== undefined && name.length > 0
      ? name
      : this.i18n.t('notifications.invitations.unnamedCourse');
  }

  protected title(invitation: ExternalInvitation): string {
    return this.i18n.t(
      invitation.channel === 'TELEGRAM'
        ? 'notifications.invitations.telegramTitle'
        : 'notifications.invitations.discordTitle',
      { course: this.courseName(invitation) },
    );
  }

  protected help(invitation: ExternalInvitation): string {
    return this.i18n.t(
      invitation.channel === 'TELEGRAM'
        ? 'notifications.invitations.telegramHelp'
        : 'notifications.invitations.discordHelp',
    );
  }

  protected when(value: string): string {
    return relativeTime(value, this.now(), this.locale(), this.format);
  }

  protected fullDate(value: string): string {
    return absoluteTime(value, this.format);
  }
}
