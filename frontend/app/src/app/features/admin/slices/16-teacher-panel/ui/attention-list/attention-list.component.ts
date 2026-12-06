import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericEmptyState,
  GenericListItem,
  GenericSectionCard,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';

import {
  AttentionRowView,
  YELLOW_INACTIVITY_DAYS,
} from '../../data-access/teacher-panel.attention';

/**
 * Short, prioritized list of the students who need attention (teacher panel, HU12): who they are
 * and why, in one sentence each. A row opens the detail of the student. It only draws what the
 * page worked out.
 */
@Component({
  selector: 'app-teacher-panel-attention-list',
  imports: [
    GenericBadge,
    GenericEmptyState,
    GenericListItem,
    GenericSectionCard,
    GenericSkeleton,
    TPipe,
  ],
  templateUrl: './attention-list.component.html',
  styleUrl: './attention-list.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherPanelAttentionListComponent {
  /** The most urgent students, in order; the page cuts the list. */
  readonly rows = input.required<readonly AttentionRowView[]>();

  /** Every student who needs attention, listed here or not. */
  readonly total = input.required<number>();

  /**
   * True while the names of the students listed are still being looked up: the block shows a
   * skeleton instead of rows that would read "no account data" until the answer arrives.
   */
  readonly loading = input(false);

  /** A row was activated: the id of the table row whose detail to open. */
  readonly opened = output<string>();

  /** Days without activity the note names, so the text and the rule never disagree. */
  protected readonly inactivityDays = YELLOW_INACTIVITY_DAYS;

  /** True when there are more students than rows: the note under the list says so. */
  protected readonly truncated = computed(() => this.total() > this.rows().length);
}
