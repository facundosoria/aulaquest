import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { ChecklistCode, CopilotStage } from '../../data-access/copilot/copilot.models';
import { CopilotDraftItemsComponent } from './copilot-draft-items.component';
import { CopilotItemEvent, CopilotItemsView } from './copilot-items.models';
import { CopilotTaskView, STAGE_KEY } from './copilot-journey';

/**
 * The tasks of the current phase, in the guide: the done ones in one line, the current one open with
 * its checklist and its sublist, the pending ones as pending. The footer stays in place (Back, what
 * is missing, Continue) while the list scrolls. Presentational: the page owns the store.
 */
@Component({
  selector: 'app-copilot-task-list',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CopilotDraftItemsComponent, GenericButtonStyle, GenericIcon, TPipe],
  templateUrl: './copilot-task-list.component.html',
  styleUrl: './copilot-task-list.component.scss',
})
export class CopilotTaskListComponent {
  /** The tasks of the phase the current task belongs to. */
  readonly tasks = input.required<readonly CopilotTaskView[]>();
  /** One-line summary of each done task, translated by the page (`stage` → text). */
  readonly summaries = input<Readonly<Partial<Record<CopilotStage, string>>>>({});
  /** The checklist of the current stage, from the server. */
  readonly checklist = input<readonly { readonly code: ChecklistCode; readonly done: boolean }[]>(
    [],
  );
  /** The sublist of the current stage, or null when the stage has none. */
  readonly items = input<CopilotItemsView | null>(null);
  readonly saving = input(false);
  /** Whether the current stage is complete (the server's checklist). */
  readonly complete = input(false);
  /** Whether there is a previous stage to go back to. */
  readonly canBack = input(false);
  /** Translation key of the line that says what is missing, or null when nothing is. */
  readonly missingKey = input<string | null>(null);

  readonly back = output<void>();
  readonly next = output<void>();
  readonly itemEvent = output<CopilotItemEvent>();

  /** Stage key of a task, for its translations. */
  readonly stageKey = STAGE_KEY;
}
