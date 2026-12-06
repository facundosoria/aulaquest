import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericAvatar, GenericBadge, GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { AssistantKeyItem } from '../../data-access/assistant-key.models';

/** How the person connects the provider: signing in with an account or pasting a key. */
export type AssistantKeyProviderMethod = 'account' | 'key';

/**
 * One provider of "Mi key de IA", as a card or as a row of the list: who it is, whether it is
 * connected, how many courses use it, and one button that opens the drawer to connect or manage it.
 * The key itself never reaches this piece, only its mask.
 */
@Component({
  selector: 'app-assistant-key-provider',
  imports: [GenericAvatar, GenericBadge, GenericButtonStyle, TPipe],
  templateUrl: './assistant-key-provider.component.html',
  styleUrl: './assistant-key-provider.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AssistantKeyProviderComponent {
  readonly provider = input.required<string>();
  readonly label = input.required<string>();
  readonly method = input<AssistantKeyProviderMethod>('key');
  /** The saved key of this provider, when the student connected it. */
  readonly storedKey = input<AssistantKeyItem | undefined>(undefined);
  /** How many of the student's courses use this provider right now. */
  readonly courseCount = input(0);
  readonly layout = input<'card' | 'row'>('card');
  /** Whether to say if the key is the primary or the backup (only when there are two). */
  readonly showPriority = input(false);
  readonly busy = input(false);

  readonly open = output<void>();

  protected readonly titleId = computed(() => `assistant-provider-${this.provider()}`);

  protected readonly badge = computed(() => {
    const key = this.storedKey();
    if (!key) return { tone: 'neutral', appearance: 'outline', label: 'idle' } as const;
    if (key.status === 'SUSPENDED') {
      return { tone: 'danger', appearance: 'soft', label: 'SUSPENDED' } as const;
    }
    if (key.status === 'FAILING')
      return { tone: 'gold', appearance: 'soft', label: 'FAILING' } as const;
    return { tone: 'success', appearance: 'soft', label: 'connected' } as const;
  });

  protected readonly usageKey = computed(() => {
    const count = this.courseCount();
    if (count === 0) return 'profile.assistantKey.item.usage.none';
    return count === 1
      ? 'profile.assistantKey.item.usage.one'
      : 'profile.assistantKey.item.usage.many';
  });
}
