import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';

import {
  GenericBadge,
  GenericButtonStyle,
  GenericEmptyState,
  GenericIcon,
  GenericSearchField,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { FeedTag } from '../../data-access/feed.models';
import { tagTone } from '../tag-tone/tag-tone';

/** Tags shown inline; the rest is one click away, expanded in place. */
export const TAG_EXPLORER_INLINE_COUNT = 6;

let nextInstanceId = 0;

/**
 * A short list of tags (the top {@link TAG_EXPLORER_INLINE_COUNT}) and, when there are more, a
 * «Ver todos (N)» button that expands the list downward, in place and like the forum list: every
 * tag, a name filter field and the usage count, scrolling inside the card. Every tag is the same
 * kit chip, with the same tone, as in the post cards (see {@link tagTone}). Picking a tag, in the
 * short or in the expanded list, emits it and collapses the list. Presentational.
 */
@Component({
  selector: 'app-community-tag-explorer',
  imports: [
    GenericBadge,
    GenericButtonStyle,
    GenericEmptyState,
    GenericIcon,
    GenericSearchField,
    TPipe,
  ],
  templateUrl: './community-tag-explorer.component.html',
  styleUrl: './community-tag-explorer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityTagExplorerComponent {
  /** Tags by total usage, most used first. */
  readonly tags = input<FeedTag[]>([]);
  /** Accessible name of the tag list (the block heading). */
  readonly heading = input.required<string>();
  /** Shows the position of each tag (trending); popular tags leave it out. */
  readonly ranked = input(false);

  /** The tag the person picked, to filter the feed. */
  readonly tagSelected = output<string>();

  protected readonly listId = `community-tag-list-${nextInstanceId++}`;
  protected readonly expanded = signal(false);
  /** Text of the filter field. */
  readonly query = signal('');

  protected readonly hasMore = computed(() => this.tags().length > TAG_EXPLORER_INLINE_COUNT);

  /** The short list, or every tag matching the filter once expanded. */
  protected readonly visible = computed(() => {
    if (!this.expanded()) return this.tags().slice(0, TAG_EXPLORER_INLINE_COUNT);
    const term = this.query().trim().toLowerCase();
    if (!term) return this.tags();
    return this.tags().filter(tag => tag.name.toLowerCase().includes(term));
  });

  protected readonly tone = tagTone;

  protected toggle(): void {
    this.query.set('');
    this.expanded.update(open => !open);
  }

  protected pick(tag: FeedTag): void {
    this.expanded.set(false);
    this.query.set('');
    this.tagSelected.emit(tag.name);
  }
}
