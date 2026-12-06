import {
  ChangeDetectionStrategy,
  Component,
  booleanAttribute,
  computed,
  input,
  output,
} from '@angular/core';
import { GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { UserVote, VoteValue } from '../../data-access/community.models';

/**
 * Pure presentational (dumb) vote control: a horizontal pill, or a column (▲ score ▼) for the
 * vote rail of a feed card or a thread post.
 * Delegates voting actions and state mutations to the parent smart container.
 */
@Component({
  selector: 'app-vote-buttons',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TPipe, GenericIcon, GenericButtonStyle],
  templateUrl: './vote-buttons.component.html',
  styleUrl: './vote-buttons.component.css',
})
export class VoteButtonsComponent {
  /** Net vote score. */
  readonly score = input.required<number>();

  /** Current active vote of the signed-in user (1, -1, or 0). */
  readonly myVote = input<UserVote>(0);

  /** Disables voting (e.g. author's own content, locked post, or read-only mode). */
  readonly disabled = input(false, { transform: booleanAttribute });

  /** Buttons stacked above and below the score (default), or a horizontal pill. */
  readonly orientation = input<'horizontal' | 'vertical'>('vertical');
  /** The viewer wrote this content: the buttons stay disabled and hidden text tells screen readers why (no hover tooltip). */
  readonly ownContent = input(false, { transform: booleanAttribute });

  /** Indicates an in-flight voting request (disables buttons). */
  readonly isVoting = input(false, { transform: booleanAttribute });

  /** Emitted when the user clicks upvote (+1) or downvote (-1). */
  readonly vote = output<VoteValue>();

  protected readonly isBlocked = computed(
    () => this.disabled() || this.ownContent() || this.isVoting(),
  );

  onUpvote(): void {
    if (this.isBlocked()) {
      return;
    }
    this.vote.emit(1);
  }

  onDownvote(): void {
    if (this.isBlocked()) {
      return;
    }
    this.vote.emit(-1);
  }
}
