import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';

import { I18nPort } from '../../../../core/i18n';
import { MiniProfileService } from '../../../../core/services/mini-profile.service';
import {
  isPlaceholderPersonName,
  joinedPersonName,
  unresolvedPersonLabel,
} from '../../data-access/person-name';
import { ChatPeopleNamesService } from '../../data-access/chat-people-names.service';

/**
 * Shows a person's name. When the text handed in is missing or built from an id, it asks the chat
 * directory (which answers students too) and the public profile (which also knows admins). While
 * those load, and if both fail, the text already there stays on screen, so a failed lookup never
 * leaves the name empty.
 */
@Component({
  selector: 'app-resolved-person-name',
  standalone: true,
  template: `
    <span>{{ label() }}</span>
  `,
  styles: `
    :host {
      display: inline;
      min-width: 0;
      font-weight: 700;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ResolvedPersonNameComponent {
  private readonly profiles = inject(MiniProfileService);
  private readonly directory = inject(ChatPeopleNamesService);
  private readonly neutral = inject(I18nPort).translate('chat.panel.unknownPerson');

  readonly userId = input.required<string>();
  readonly fallback = input('');

  /** Name read from the public profile, for the people the chat directory does not list. */
  private readonly profileName = signal<string | null>(null);

  protected readonly label = computed(() => {
    const given = this.fallback().trim();
    if (!isPlaceholderPersonName(given)) return given;
    return (
      this.directory.nameOf(this.userId()) ??
      this.profileName() ??
      unresolvedPersonLabel(given, this.neutral())
    );
  });

  constructor() {
    effect(onCleanup => {
      const id = this.userId();
      this.profileName.set(null);
      if (!isPlaceholderPersonName(this.fallback().trim())) return;
      this.directory.request([id]);
      const request = this.profiles.get(id).subscribe({
        next: card => this.profileName.set(joinedPersonName(card.firstNames, card.lastNames)),
        error: () => undefined,
      });
      onCleanup(() => request.unsubscribe());
    });
  }
}
