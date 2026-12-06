import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import {
  GenericAvatar,
  GenericButtonStyle,
  GenericEmptyState,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { PanelSearchResult } from '../../data-access/chat-panel.models';
import { chatRoleLabelKey } from '../../data-access/course-people.logic';

/**
 * Results of the people search of the floating chat panel.
 * The search is scoped to the roster of the selected course, so every row is a
 * person of that course the panel may open a direct room with. Dumb body: it
 * renders the results the container fed it and bubbles the selection up. It owns
 * no search logic and injects no service.
 */
@Component({
  selector: 'app-chat-panel-search-results',
  standalone: true,
  imports: [GenericAvatar, GenericButtonStyle, GenericEmptyState, GenericSkeleton, TPipe],
  templateUrl: './chat-panel-search-results.component.html',
  styleUrl: './chat-panel-search-results.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatPanelSearchResultsComponent {
  readonly results = input.required<readonly PanelSearchResult[]>();
  readonly loading = input(false);

  /** Placeholder rows shown while the search loads. */
  protected readonly skeletonRows: readonly number[] = [0, 1, 2];
  /** A room is being opened: the rows stay visible but cannot be selected again. */
  readonly busy = input(false);

  readonly personSelect = output<PanelSearchResult>();

  /** Screen-reader label of a role. The row keeps the colour cue and the name. */
  protected readonly roleLabelKey = chatRoleLabelKey;

  /**
   * Dictionary key of the secondary line of a row: a closed room is read-only and
   * that dominates the message, then a request that waits for the caller's answer, a
   * request of theirs still waiting or declined, an existing room is named as such, and
   * the rest invite to start a new chat.
   */
  hintKey(result: PanelSearchResult): string {
    if (result.access === 'CLOSED') {
      return 'chat.panel.search.readOnly';
    }
    if (result.incomingRequestFolder) {
      return 'chat.panel.search.incoming';
    }
    if (result.requestStatus === 'PENDING') {
      return 'chat.panel.search.pending';
    }
    if (result.requestStatus === 'DECLINED') {
      return 'chat.panel.search.declined';
    }
    return result.existingConversationId === null
      ? 'chat.panel.search.new'
      : 'chat.panel.search.existing';
  }
}
