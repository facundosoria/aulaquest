import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  input,
  output,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericSectionCard,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';

import { InsightStatus } from '../../data-access/course-insights';

/**
 * Frame of one insight block of the teacher panel: a `GenericSectionCard` with its heading and a
 * one-line explanation, and the state of its data. While the data loads, is empty, is denied or
 * failed, the block says so on its own and the content projected is not drawn, so one block that
 * fails never hides another.
 */
@Component({
  selector: 'app-teacher-panel-insight-block',
  imports: [
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericSectionCard,
    GenericSkeleton,
    TPipe,
  ],
  templateUrl: './insight-block.component.html',
  styleUrl: './insight-block.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherPanelInsightBlockComponent {
  /** Heading of the block. */
  readonly heading = input.required<string>();

  /** What the block shows, in one line. */
  readonly note = input('');

  /** Whether the block has data to draw, or why it has none. */
  readonly status = input.required<InsightStatus>();

  /** Title of the empty state, when the block has its own words for it; the generic one otherwise. */
  readonly emptyTitle = input('');

  /** Text of the empty state, when the block has its own words for it; the generic one otherwise. */
  readonly emptyBody = input('');

  /** The teacher asked to read the block again after a failure. */
  readonly retry = output<void>();

  private readonly body = viewChild.required<ElementRef<HTMLElement>>('body');

  /**
   * The retry button goes away with the failure it belongs to, as soon as the block loads again,
   * and the focus would fall to the page. It is moved first to the body of the block, which stays,
   * so the keyboard goes on from the same block and a screen reader stays in it.
   */
  protected onRetry(): void {
    this.body().nativeElement.focus();
    this.retry.emit();
  }
}
