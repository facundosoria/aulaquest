import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';

import { GenericAvatar, GenericText } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';

const IDENTIFIER_NAME = /^[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/iu;

/**
 * Shows a person's public name and, when asked, their avatar, always the ones the API sent for that
 * content (never the signed-in user's). The initials take over when there is no avatar or its image
 * cannot be loaded. The internal user identifier is never shown.
 */
@Component({
  selector: 'app-community-author',
  imports: [GenericAvatar, GenericText],
  templateUrl: './community-author.component.html',
  styleUrl: './community-author.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityAuthorComponent {
  private readonly unknownName = inject(I18nPort).translate('community.author.unknown');

  /** Avatar address whose image failed to load; a different address is tried again. */
  private readonly failedAvatarUrl = signal<string | null>(null);

  readonly name = input<string | null | undefined>(undefined);
  readonly avatarUrl = input<string | null | undefined>(undefined);
  readonly showAvatar = input(false);
  /** False draws the avatar alone (the name is kept for screen readers). */
  readonly showName = input(true);
  readonly displayName = computed(() => {
    const name = this.name()?.trim();
    return name && !IDENTIFIER_NAME.test(name) ? name : this.unknownName();
  });

  /** Avatar address to draw, or `undefined` for the initials. */
  readonly avatarSrc = computed(() => {
    const url = this.avatarUrl()?.trim();
    return url && url !== this.failedAvatarUrl() ? url : undefined;
  });

  constructor() {
    // The kit avatar has no fallback for a broken image. Error events do not bubble, but a capture
    // listener on the host sees the one of the inner <img>.
    const host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    const onError = (event: Event): void => {
      if (event.target instanceof HTMLImageElement) {
        this.failedAvatarUrl.set(this.avatarUrl()?.trim() ?? null);
      }
    };
    host.addEventListener('error', onError, true);
    inject(DestroyRef).onDestroy(() => host.removeEventListener('error', onError, true));
  }
}
