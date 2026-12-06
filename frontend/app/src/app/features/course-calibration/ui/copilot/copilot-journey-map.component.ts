import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButtonStyle, GenericModal } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import { CopilotPhaseKey, CopilotTaskView, STAGE_KEY } from './copilot-journey';

/**
 * "Ver todo el recorrido": every task by phase, to jump to one already reached (never a pending one).
 * A kit dialog; the page decides what the jump does (`goToStage`).
 */
@Component({
  selector: 'app-copilot-journey-map',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, GenericModal, OverlayFocusDirective, TPipe],
  templateUrl: './copilot-journey-map.component.html',
  styleUrl: './copilot-journey-map.component.scss',
})
export class CopilotJourneyMapComponent {
  readonly open = input(false);
  readonly tasks = input.required<readonly CopilotTaskView[]>();
  /** Translation keys of the three phase names. */
  readonly stageGroups: Readonly<Record<CopilotPhaseKey, string>> = {
    define: 'calibrationCopilot.phaseGroups.define',
    trials: 'calibrationCopilot.phaseGroups.trials',
    review: 'calibrationCopilot.phaseGroups.review',
  };
  readonly phaseOrder: readonly CopilotPhaseKey[] = ['define', 'trials', 'review'];

  /** A reached task is picked: the page moves the session there. */
  readonly goTo = output<CopilotTaskView['stage']>();
  readonly closed = output<void>();

  readonly stageKey = STAGE_KEY;

  tasksOf(phase: CopilotPhaseKey): readonly CopilotTaskView[] {
    return this.tasks().filter(task => task.phase === phase);
  }
}
