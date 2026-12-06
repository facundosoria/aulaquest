import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { imageFallback } from '../image-fallback';
import { ArcadeTone, Tone, toTone } from '../types';

/** Ring colour of the avatar; legacy tone names (`cyan`...) are still accepted. */
export type GenericAvatarRing = ArcadeTone | 'none';

/**
 * Rendered box of the avatar: `xs` 24px, `sm` 28px, `md` 34px, `lg` 56px, `xl` 72px and
 * `2xl` 112px, the size the redesign mock draws the profile hero photo at.
 */
export type GenericAvatarSize = 'xs' | 'sm' | 'md' | 'lg' | 'xl' | '2xl';

function toRing(value: GenericAvatarRing): Tone | 'none' {
  return value === 'none' ? value : toTone(value);
}

@Component({
  selector: 'generic-avatar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './avatar.html',
  styleUrl: './avatar.css',
})
export class GenericAvatar {
  readonly src = input<string | undefined>(undefined);
  readonly name = input.required<string>();
  /** Rendered box of the avatar. See {@link GenericAvatarSize}. */
  readonly size = input<GenericAvatarSize>('md');
  readonly level = input<number | undefined>(undefined);
  readonly ring = input<Tone | 'none', GenericAvatarRing>('none', { transform: toRing });

  readonly initials = computed(() => this.getInitials(this.name()));

  /** Image to draw, or `null` to fall back to the initials (no `src`, or it failed to load). */
  protected readonly photo = imageFallback(this.src);

  private getInitials(name: string): string {
    return name
      .trim()
      .split(/\s+/)
      .slice(0, 2)
      .map(word => word.charAt(0).toUpperCase())
      .join('');
  }
}
