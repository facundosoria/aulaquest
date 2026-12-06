import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { DOUBT_GAP } from '../../data-access/bundle-review';
import { TPipe } from '../../../../core/i18n';

/** One dimension as the summary shows it: its name and its weight. */
export interface CopilotSummaryDimension {
  readonly name: string;
  readonly weight: number;
}

/**
 * The last task of the guide: everything the draft holds, the sentence "vas a calibrar con N
 * conversaciones y M notas que revisaste", the conversations to look at again, the approval and
 * the handoff to the final review.
 */
@Component({
  selector: 'app-copilot-summary',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, TPipe],
  templateUrl: './copilot-summary.component.html',
  styleUrl: './copilot-summary.component.scss',
})
export class CopilotSummaryComponent {
  readonly dimensions = input<readonly CopilotSummaryDimension[]>([]);
  readonly criteriaCount = input(0);
  readonly caseCount = input(0);
  /** Conversations whose notes the teacher confirmed. */
  readonly notesReviewed = input(0);
  /** The summary is of a challenge: approving it makes it rule that challenge, from the next attempt. */
  readonly challenge = input(false);
  /** The challenge already has graded students: the new calibration is saved but does not replace theirs. */
  readonly frozen = input(false);
  readonly approved = input(false);
  /** Whether the summary can be approved now (the checklist of the stage says so). */
  readonly canApprove = input(false);
  readonly canBack = input(false);
  /** Names of the conversations whose rehearsal is far from the target: to review before handing over. */
  readonly doubtfulCases = input<readonly string[]>([]);
  /** The gap, in points, from which a rehearsal is flagged: the same one of the review. */
  protected readonly doubtGap = DOUBT_GAP;

  readonly approve = output<void>();
  readonly handoff = output<void>();
  /** The handoff is being sent: its button stays disabled until the answer. */
  readonly handingOff = input(false);
  readonly back = output<void>();
}
