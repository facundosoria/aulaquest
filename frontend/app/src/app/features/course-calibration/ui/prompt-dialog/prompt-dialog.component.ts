import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericModal,
  GenericSpinner,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import {
  RequestFailure,
  RequestPhase,
  WeightsWarning,
} from '../../data-access/platform-ai-request';
import { AUTHORING_LIMITS } from '../../data-access/rubric-authoring.models';
import { CALIBRATION_HELP } from '../../help-topics';

/**
 * The request to the platform AI: the editable prompt, the wait (which cannot be closed), what is
 * missing per criterion, the block after three insufficient tries with its countdown, and the
 * ready proposal. Its buttons sit on the right.
 */
@Component({
  selector: 'app-prompt-dialog',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericModal,
    GenericSpinner,
    GenericTextarea,
    HelpHintComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './prompt-dialog.component.html',
  styleUrl: './prompt-dialog.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PromptDialogComponent {
  readonly phase = input.required<RequestPhase>();
  readonly prompt = input('');
  readonly attemptsUsed = input(0);
  /** What the AI found missing, with the criterion's name already resolved. */
  readonly missing = input<readonly { name: string; reason: string }[]>([]);
  readonly blockedUntil = input<number | null>(null);
  /** The current time, ticking every second while the dialog is open. */
  readonly now = input(Date.now());
  readonly sentAt = input<number | null>(null);
  readonly failure = input<RequestFailure | null>(null);
  readonly caseCount = input<number>(AUTHORING_LIMITS.defaultCases);
  /**
   * The text names weights that are not those of the criteria: `loaded` when the saved prompt was
   * opened, `send` when the teacher sent it. Nothing is replaced without the teacher's choice.
   */
  readonly weightsWarning = input<WeightsWarning | null>(null);
  /** The text is the last prompt saved for the rubric this one starts from. */
  readonly preloaded = input(false);
  /** The saved prompt could not be read: the text is a suggestion, not the previous request. */
  readonly savedFailed = input(false);
  readonly regenerating = input(false);
  readonly regenerateFailed = input(false);

  readonly promptChange = output<string>();
  readonly send = output<void>();
  /** Replace the text with the one suggested for the current weights. */
  readonly regenerate = output<void>();
  /** Send the text as it is, with its weights. */
  readonly sendAnyway = output<void>();
  /** Keep the saved text and hide the warning. */
  readonly keepText = output<void>();
  readonly closed = output<void>();
  readonly backToEdit = output<void>();
  readonly fixCriteria = output<void>();
  readonly review = output<void>();
  readonly keepWaiting = output<void>();

  protected readonly help = CALIBRATION_HELP;
  protected readonly limits = AUTHORING_LIMITS;
  protected readonly open = computed(() => this.phase() !== 'closed');
  /** The AI is working or its proposal waits for review: the dialog cannot be dismissed. */
  protected readonly held = computed(() =>
    ['checking', 'proposing', 'ready'].includes(this.phase()),
  );
  protected readonly titleKey = computed(() => `calibrationFlow.prompt.title.${this.phase()}`);

  /** mm:ss until the block ends. */
  protected readonly countdown = computed(() =>
    clock(Math.max(0, (this.blockedUntil() ?? 0) - this.now())),
  );
  /** mm:ss since the prompt was sent. */
  protected readonly elapsed = computed(() =>
    clock(Math.max(0, this.now() - (this.sentAt() ?? this.now()))),
  );
  protected readonly canRetry = computed(() => (this.blockedUntil() ?? 0) <= this.now());

  protected onOpenChange(open: boolean): void {
    if (!open) this.closed.emit();
  }
}

function clock(milliseconds: number): string {
  const seconds = Math.ceil(milliseconds / 1000);
  return `${String(Math.floor(seconds / 60)).padStart(2, '0')}:${String(seconds % 60).padStart(2, '0')}`;
}
