import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericCallout, GenericSectionCard } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { SidePost } from '../../data-access/community-side.store';
import { FeedTag } from '../../data-access/feed.models';
import { CommunityAuthorComponent } from '../community-author/community-author.component';
import { CommunityTagExplorerComponent } from '../community-tag-explorer/community-tag-explorer.component';

/**
 * Presentational blocks of the side column: popular tags (the top few, the rest in a drawer),
 * «Ayudá a un compañero» (unanswered posts) and «Destacadas» (featured posts), each a titled
 * section that is left out when it has nothing to show and says so when it could not load.
 */
@Component({
  selector: 'app-community-side-blocks',
  imports: [
    CommunityAuthorComponent,
    CommunityTagExplorerComponent,
    GenericCallout,
    GenericSectionCard,
    NgTemplateOutlet,
    RouterLink,
    TPipe,
  ],
  templateUrl: './community-side-blocks.component.html',
  styleUrl: './community-side-blocks.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunitySideBlocksComponent {
  readonly cohortId = input.required<string>();
  /** Popular tags with their usage, most used first. */
  readonly tags = input<FeedTag[]>([]);
  /** The popular tags live in the left column and the activity in the right one: each host picks. */
  readonly showTags = input(true);
  readonly showActivity = input(true);
  readonly unanswered = input<SidePost[]>([]);
  readonly featured = input<SidePost[]>([]);
  readonly tagsFailed = input(false);
  readonly unansweredFailed = input(false);
  readonly featuredFailed = input(false);

  /** The tag the person picked, to filter the feed (same path as a tag on a card). */
  readonly tagSelected = output<string>();

  protected threadLink(postId: string): string[] {
    return ['/courses', this.cohortId(), 'community', 'posts', postId];
  }
}
