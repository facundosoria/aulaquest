import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import {
  GenericCallout,
  GenericIcon,
  GenericIconName,
  GenericSectionCard,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { humanDuration } from '../../../../core/utils/human-duration';
import { CommunityActivity } from '../../data-access/community-side.store';
import { COMMUNITY_HELP_TOPICS } from '../../help-topics';

/** One stat row: icon, value and the key of its label. */
interface AboutRow {
  key: string;
  icon: GenericIconName;
  value: string;
}

/**
 * «Acerca de la comunidad»: the community name, the activity
 * numbers (icon + value + label) and the purpose and rules of the forum when defined. The
 * numbers have their own loading and error state, so the rest of the block always shows.
 */
@Component({
  selector: 'app-community-about',
  imports: [
    GenericCallout,
    GenericIcon,
    GenericSectionCard,
    GenericSkeleton,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './community-about.component.html',
  styleUrl: './community-about.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityAboutComponent {
  readonly name = input<string | null>(null);
  /** Description / purpose and rules of the selected forum, or empty. */
  readonly description = input<string | null>(null);
  readonly stats = input<CommunityActivity | null>(null);
  readonly statsLoading = input(false);
  readonly statsFailed = input(false);

  protected readonly help = COMMUNITY_HELP_TOPICS;

  /** The template adds the translated unit, so only the unit key and the amount are computed. */
  protected readonly median = computed(() =>
    humanDuration(this.stats()?.medianFirstResponseSeconds ?? null),
  );

  protected readonly rows = computed<AboutRow[]>(() => {
    const stats = this.stats();
    if (!stats) return [];
    return [
      { key: 'posts', icon: 'chat', value: String(stats.posts) },
      { key: 'unanswered', icon: 'inbox', value: String(stats.questionsUnanswered) },
      { key: 'active', icon: 'users', value: String(stats.activeParticipants) },
    ];
  });
}
