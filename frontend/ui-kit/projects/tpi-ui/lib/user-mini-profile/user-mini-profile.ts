import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';
import { GenericAvatar } from '../avatar/avatar';
import { GenericBadge } from '../badge/badge';
import { GenericButton } from '../button/button';
import { GenericIcon } from '../icon/icon';
import { GenericStreakFlame } from '../streak-flame/streak-flame';

let nextProfileId = 0;

/** Structured profile information for GenericUserMiniProfile. */
export interface GenericUserProfileData {
  readonly id: string;
  readonly name: string;
  readonly username?: string;
  readonly avatarUrl?: string;
  readonly role?: string;
  readonly level?: number;
  readonly streak?: number;
  readonly insignia?: string;
  readonly statusText?: string;
  readonly bio?: string;
  readonly location?: string;
  readonly githubUsername?: string;
}

/**
 * GenericUserMiniProfile
 *
 * Displays a cohesive, accessible composite user profile summary with avatar,
 * gamification indicators (level, streak, badges), identity details, and action buttons.
 * Supports standalone card, floating popover, and compact row presentation modes.
 */
@Component({
  selector: 'generic-user-mini-profile',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericAvatar, GenericBadge, GenericButton, GenericIcon, GenericStreakFlame],
  templateUrl: './user-mini-profile.html',
  styleUrl: './user-mini-profile.css',
})
export class GenericUserMiniProfile {
  private readonly document = inject(DOCUMENT);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly destroyRef = inject(DestroyRef);

  /** User details and gamification stats. */
  readonly user = input.required<GenericUserProfileData>();

  /** Presentation mode: 'popover' (transient overlay) | 'card' (standalone surface) | 'compact'. Default 'card'. */
  readonly mode = input<'popover' | 'card' | 'compact'>('card');

  /** Optional primary action button label (e.g., 'Ver perfil', 'Enviar mensaje'). */
  readonly actionLabel = input<string>();

  /** Accessible name of the close button (popover mode). */
  readonly closeLabel = input('Cerrar perfil');

  /** Accessible name of the gamification stats group. */
  readonly statsLabel = input('Estadísticas de gamificación');

  /** Action button click emitter. */
  readonly actionClick = output<GenericUserProfileData>();

  /** Emitted when closed (in popover mode). */
  readonly dismiss = output<void>();

  private readonly cardContainer = viewChild<ElementRef<HTMLElement>>('profileCard');

  protected readonly headingId = `generic-user-mini-profile-heading-${++nextProfileId}`;

  constructor() {
    effect(onCleanup => {
      if (this.mode() !== 'popover') return;

      const onKeydown = (event: KeyboardEvent): void => {
        // Only Escape typed inside the popover closes it, so an open modal or drawer elsewhere
        // keeps receiving the key.
        if (event.key === 'Escape' && this.host.nativeElement.contains(event.target as Node)) {
          this.close();
        }
      };

      this.document.addEventListener('keydown', onKeydown);
      onCleanup(() => this.document.removeEventListener('keydown', onKeydown));
    });
  }

  protected readonly streakLabel = computed(() => {
    const s = this.user().streak;
    return s !== undefined ? `Racha de ${s} días` : '';
  });

  protected readonly levelLabel = computed(() => {
    const l = this.user().level;
    return l !== undefined ? `Nivel ${l}` : '';
  });

  /** Emits `actionClick` with the current user. */
  onAction(): void {
    this.actionClick.emit(this.user());
  }

  /** Emits `dismiss` (popover mode). */
  close(): void {
    this.dismiss.emit();
  }
}
