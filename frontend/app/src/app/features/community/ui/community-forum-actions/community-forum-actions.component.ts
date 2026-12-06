import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { FORUM_MAX_PER_COHORT } from '../../data-access/community-forum-form.models';

let nextInstanceId = 0;

/**
 * Presentational «Nuevo foro» control, with the explanation of why it is disabled (the community is
 * read-only, or the cohort already has the most forums it can hold). It only reports intent; the
 * page owns what happens next. The menus that act on one forum live in each row of the forum
 * selector, which knows which forum it is about.
 */
@Component({
  selector: 'app-community-forum-actions',
  standalone: true,
  imports: [GenericButtonStyle, TPipe],
  templateUrl: './community-forum-actions.component.html',
  styleUrl: './community-forum-actions.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityForumActionsComponent {
  /** Id of the explanation, referenced by `aria-describedby` on the disabled control. */
  protected readonly hintId = `community-forum-actions-hint-${nextInstanceId++}`;

  protected readonly maxForums = FORUM_MAX_PER_COHORT;

  /** Caller holds `canCreateForums`. When false nothing of the management UI is rendered. */
  readonly canManage = input<boolean>(false);

  /** The community is archived: the button stays visible but disabled, with an explanation. */
  readonly readOnly = input<boolean>(false);

  /** The cohort already has the most forums it can hold: the button is disabled, with a hint. */
  readonly limitReached = input<boolean>(false);

  /** Why the button does nothing, if it does not: read-only wins over the limit. */
  protected readonly blocked = computed(() => this.readOnly() || this.limitReached());

  readonly createRequested = output<void>();

  protected onCreate(): void {
    // aria-disabled (not `disabled`) keeps the button focusable, so the click is guarded here.
    if (this.blocked()) {
      return;
    }
    this.createRequested.emit();
  }
}
