import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericCallout } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { MandatoryConditionKind } from '../../data-access/mandatory-conditions';

/**
 * What a student must meet to pass a bug-fixing or refactoring challenge, whatever the score, in the words of a
 * student. It carries no test name, threshold or hidden detail, only the requirement itself.
 *
 * Before an attempt starts it states the current requirement. Once the attempt exists it states the one pinned to
 * that attempt: a bug-fixing attempt that follows the historical rule (no pinned version) is only asked to make the
 * originally failing tests pass, so the text never promises a stricter check than the one that will be applied.
 */
@Component({
  selector: 'app-attempt-requirement-notice',
  imports: [GenericCallout, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-callout tone="info" [live]="false" [title]="'practicalUi.requirement.title' | t">
      <p>{{ 'practicalUi.requirement.lead' | t }}</p>
      <ul class="requirements">
        @if (kind() === 'BUG_FIXING') {
          <li>{{ 'practicalUi.requirement.BUG_FIXING.fix' | t }}</li>
          @if (keepsPassingTests()) {
            <li>{{ 'practicalUi.requirement.BUG_FIXING.keep' | t }}</li>
          }
        } @else {
          <li>{{ 'practicalUi.requirement.REFACTORING.behavior' | t }}</li>
          <li>{{ 'practicalUi.requirement.REFACTORING.quality' | t }}</li>
        }
      </ul>
    </generic-callout>
  `,
  styleUrl: './attempt-requirement-notice.component.css',
})
export class AttemptRequirementNoticeComponent {
  /** Which requirement applies. */
  readonly kind = input.required<MandatoryConditionKind>();
  /**
   * Whether the tests that already passed must keep passing. True for a new attempt and for one pinned to the
   * no-regression rule; false for a bug-fixing attempt that follows the historical rule. Ignored for refactoring.
   */
  readonly keepsPassingTests = input(true);
}
