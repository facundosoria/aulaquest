import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { Params, RouterLink } from '@angular/router';

import { GenericButton, GenericButtonStyle, GenericStatusIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { doneCountKey, missingCountKey } from '../../data-access/final-academic-status.models';
import { COURSES_HELP_TOPICS } from '../../help-topics';

/**
 * One line with how many validated students still lack a final academic status, and the way to
 * set it: a button (the grades page opens its panel) or a link (other pages send the professor to
 * the grades page). Presentational: the page counts.
 */
@Component({
  selector: 'app-final-status-summary',
  standalone: true,
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericStatusIcon,
    HelpHintComponent,
    RouterLink,
    TPipe,
  ],
  templateUrl: './final-status-summary.component.html',
  styleUrl: './final-status-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FinalStatusSummaryComponent {
  /** Help of the final academic status, beside the line that counts it. */
  protected readonly help = COURSES_HELP_TOPICS;

  /** Students without a final status; null while it is unknown (not read, or the read failed). */
  readonly missing = input<number | null>(null);
  /** Validated students of the cohort. */
  readonly total = input(0);
  /** Route to the place where the status is set; without it the action is a button. */
  readonly link = input<readonly unknown[] | null>(null);
  /** Query parameters of {@link link}. */
  readonly linkQueryParams = input<Params | null>(null);

  /** Emitted by the button form of the action. */
  readonly act = output<void>();

  /** Key of the "missing" line, singular for one missing student. */
  protected missingKey(missing: number, total: number): string {
    return missingCountKey('courses.finalStatus.summaryMissing', missing, total);
  }

  /** Key of the "all set" line, with its own text for a single student. */
  protected doneKey(total: number): string {
    return doneCountKey('courses.finalStatus.summaryDone', total);
  }
}
