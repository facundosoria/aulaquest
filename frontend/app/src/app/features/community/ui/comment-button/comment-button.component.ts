import { ChangeDetectionStrategy, Component, booleanAttribute, input, output } from '@angular/core';

import { GenericButtonStyle, GenericIcon, GenericTooltip } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Pure presentational "Comment" action of the thread action row: an icon button with the
 * comment counter and a tooltip. When the viewer cannot comment (locked thread, read-only
 * community, missing permission) it degrades to a plain counter so the number stays visible.
 */
@Component({
  selector: 'app-comment-button',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TPipe, GenericButtonStyle, GenericIcon, GenericTooltip],
  templateUrl: './comment-button.component.html',
  styleUrl: './comment-button.component.css',
})
export class CommentButtonComponent {
  /** Comments that are still visible under the content. */
  readonly count = input.required<number>();

  /** Whether the comment composer below the content is open. */
  readonly expanded = input(false, { transform: booleanAttribute });

  /** Whether the viewer can open the composer; otherwise only the counter is shown. */
  readonly interactive = input(true, { transform: booleanAttribute });

  /**
   * Wording of the accessible label: `comments` counts only comments; `conversation` is the
   * post's button, whose number is answers plus comments.
   */
  readonly label = input<'comments' | 'conversation'>('comments');

  /** Emitted when the viewer asks to open or close the composer. */
  readonly toggled = output<void>();
}
