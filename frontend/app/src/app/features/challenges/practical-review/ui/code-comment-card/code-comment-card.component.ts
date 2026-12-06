import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

/**
 * A linked inline comment shown as a card: the file, the line and a hint that it opens the comment.
 * Local stand-in for the kit's link card (ui-kit#564).
 */
@Component({
  selector: 'app-code-comment-card',
  imports: [GenericIcon, TPipe],
  templateUrl: './code-comment-card.component.html',
  styleUrl: './code-comment-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CodeCommentCardComponent {
  /** Path of the commented file; only its name is shown. */
  readonly path = input.required<string>();
  readonly line = input.required<number>();
  readonly activate = output<void>();

  protected readonly fileName = computed(() => this.path().split('/').at(-1) ?? this.path());
}
