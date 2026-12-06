import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericIconButton } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';

/**
 * Control that silences or unsilences a chat room (HU3/17 T06).
 *
 * It is an icon-only toggle in the room title row: a speaker with waves while the room
 * gives notices, a crossed-out speaker filled in amber while it is silenced.
 *
 * Accessibility:
 *  - A native `<button>` carrying the kit's `genericIconButton`, so `Tab` reaches it and
 *    `Enter` / `Space` activate it with no extra handlers.
 *  - Its accessible name is the action it performs ("Silenciar chat" / "Activar el sonido
 *    del chat"), translated, and repeated as the `title` tooltip; `aria-pressed` carries
 *    the state, as the project's accessibility skill asks for a toggle.
 *  - The state is also announced as text in a polite live region that is placed out of
 *    sight, so nothing is written on screen.
 *  - The state never rests on colour alone: the icon shape changes with it, and the fill
 *    changes on top of that.
 *
 * It owns no domain logic and no state: the container answers `mutedChange` and feeds the
 * result back through `muted`.
 */
@Component({
  selector: 'app-chat-mute-toggle',
  standalone: true,
  imports: [GenericIconButton],
  template: `
    <!-- ui-review: the native tooltip repeats the accessible name, so a GenericTooltip would add
         an overlay without telling a keyboard user anything new -->
    <button
      genericIconButton
      size="sm"
      type="button"
      class="chat-mute"
      [class.chat-mute-on]="muted()"
      [disabled]="busy()"
      [attr.aria-label]="actionLabel()"
      [attr.title]="actionLabel()"
      [attr.aria-pressed]="muted()"
      (click)="mutedChange.emit(!muted())"
    >
      @if (muted()) {
        <!-- ui-kit#149: GenericIcon has no crossed-out speaker yet -->
        <svg
          data-icon="muted"
          width="18"
          height="18"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="2"
          stroke-linecap="round"
          stroke-linejoin="round"
          aria-hidden="true"
          focusable="false"
        >
          <path d="M4 9.3h3.1L11.7 5.6v12.8L7.1 14.7H4z" />
          <path d="M16.1 9.6l4.9 4.8" />
          <path d="M21 9.6l-4.9 4.8" />
        </svg>
      } @else {
        <!-- ui-kit#149: GenericIcon has no speaker-with-waves yet -->
        <svg
          data-icon="active"
          width="18"
          height="18"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="2"
          stroke-linecap="round"
          stroke-linejoin="round"
          aria-hidden="true"
          focusable="false"
        >
          <path d="M4 9.3h3.1L11.7 5.6v12.8L7.1 14.7H4z" />
          <path d="M15.6 9.4a3.8 3.8 0 0 1 0 5.2" />
          <path d="M18.3 6.8a7.4 7.4 0 0 1 0 10.4" />
        </svg>
      }
    </button>
    <p class="chat-mute-sr" role="status">{{ stateLabel() }}</p>
  `,
  styleUrl: './chat-mute-toggle.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatMuteToggleComponent {
  /** Whether the room is silenced right now. */
  readonly muted = input.required<boolean>();
  /** True while a change is in flight: the button cannot be pressed again. */
  readonly busy = input(false);

  /** The state the person asked for. */
  readonly mutedChange = output<boolean>();

  private readonly i18n = inject(I18nPort);

  private readonly muteAction = this.i18n.translate('chat.mute.actionMute');
  private readonly unmuteAction = this.i18n.translate('chat.mute.actionUnmute');
  private readonly mutedState = this.i18n.translate('chat.mute.stateMuted');
  private readonly activeState = this.i18n.translate('chat.mute.stateActive');

  /** Accessible name and tooltip: the action the press performs, not the current state. */
  readonly actionLabel = computed(() => (this.muted() ? this.unmuteAction() : this.muteAction()));

  /** Text the live region announces whenever the state changes. */
  readonly stateLabel = computed(() => (this.muted() ? this.mutedState() : this.activeState()));
}
