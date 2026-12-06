import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import {
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import {
  IntegrityFlagTarget,
  IntegrityResolutionAction,
  MAX_RESOLUTION_REASON_LENGTH,
  MIN_ANNUL_REASON_LENGTH,
  annulsGrade,
  isResolvable,
} from '../../data-access/integrity-resolution.models';
import { TPipe } from '../../../../../core/i18n';

/** The dialog copy of each decision. */
const DIALOG_KEYS: Readonly<Record<IntegrityResolutionAction, { title: string; message: string }>> =
  {
    DISMISS: {
      title: 'integrityResolution.dialog.dismissTitle',
      message: 'integrityResolution.dialog.dismissMessage',
    },
    ANNUL_ITEM: {
      title: 'integrityResolution.dialog.annulItemTitle',
      message: 'integrityResolution.dialog.annulItemMessage',
    },
    ANNUL_ATTEMPT: {
      title: 'integrityResolution.dialog.annulAttemptTitle',
      message: 'integrityResolution.dialog.annulAttemptMessage',
    },
  };

/** Every decision, in the order the buttons show them. */
const ALL_ACTIONS: readonly IntegrityResolutionAction[] = [
  'DISMISS',
  'ANNUL_ITEM',
  'ANNUL_ATTEMPT',
];

/** The button label of each decision. */
const ACTION_LABEL_KEYS: Readonly<Record<IntegrityResolutionAction, string>> = {
  DISMISS: 'integrityResolution.dismiss',
  ANNUL_ITEM: 'integrityResolution.annulItem',
  ANNUL_ATTEMPT: 'integrityResolution.annulAttempt',
};

/**
 * HU116: the professor's three decisions about one integrity alert, Discard, Void question and Void attempt.
 * The page picks which ones a host shows with `decisions`: the detail offers Discard on each alert and the
 * two annulments once per question and once per attempt, because the back resolves the other open alerts
 * of that scope with them.
 * Every decision asks for confirmation in an accessible `GenericConfirmModal`; annulling also asks for a
 * reason of 10 to 500 characters, and the reason is optional when discarding.
 *
 * Presentational (AGENTS.md §2): it does not call the back. It emits `resolveRequested` with the decision
 * and the reason, and the page sends it. The page reports the outcome through `busy` and `errorKey`: the
 * dialog closes when a call that was in flight ends without an error, and a failure is shown as a callout
 * with the i18n key the page chose.
 */
@Component({
  selector: 'app-integrity-flag-actions',
  imports: [GenericButtonStyle, GenericCallout, GenericConfirmModal, GenericTextarea, TPipe],
  templateUrl: './integrity-flag-actions.component.html',
  styleUrl: './integrity-flag-actions.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IntegrityFlagActionsComponent {
  private readonly injector = inject(Injector);

  /** The alert to resolve. */
  readonly flag = input.required<IntegrityFlagTarget>();
  /** The decisions this host offers, in display order. */
  readonly decisions = input<readonly IntegrityResolutionAction[]>(ALL_ACTIONS);
  /**
   * What the decisions act on, already translated ("Pegado desde afuera", "Pregunta 1"). Added to each
   * button's accessible name, so repeated buttons on one screen are told apart.
   */
  readonly subject = input<string | null>(null);
  /** Accessible name of the group, already translated; the generic one when left out. */
  readonly groupLabel = input<string | null>(null);
  /** A decision for this alert is on its way to the back. */
  readonly busy = input(false);
  /** The i18n key of the message to show when the last decision failed, or `null`. */
  readonly errorKey = input<string | null>(null);

  /** The professor confirmed a decision. `reason` is `null` when discarding with no text. */
  readonly resolveRequested = output<{
    action: IntegrityResolutionAction;
    reason: string | null;
  }>();

  readonly maxReasonLength = MAX_RESOLUTION_REASON_LENGTH;
  readonly actionLabelKeys = ACTION_LABEL_KEYS;

  /** Whether the confirmation dialog is open. Two-way with `GenericConfirmModal`. */
  readonly open = signal(false);
  /** The decision waiting for confirmation, or `null`. */
  readonly pending = signal<IntegrityResolutionAction | null>(null);
  /** The reason typed in the dialog. */
  readonly reason = signal('');
  /** Set when an annulment is confirmed without a valid reason. */
  readonly reasonInvalid = signal(false);

  /** Whether the alert still accepts a decision (`OPEN` or `CONTACTED`). */
  readonly canResolve = computed(() => isResolvable(this.flag().status));
  /**
   * Stores the reason as the professor types it. A reason that is valid now clears the error it was shown
   * with (H-58), so the message does not stay on a field that is already right.
   * @param text the reason as typed
   */
  onReasonChange(text: string): void {
    this.reason.set(text);
    const length = text.trim().length;
    if (length >= MIN_ANNUL_REASON_LENGTH && length <= MAX_RESOLUTION_REASON_LENGTH) {
      this.reasonInvalid.set(false);
    }
  }

  /** Whether the pending decision annuls, which makes the reason required. */
  readonly isAnnul = computed(() => {
    const action = this.pending();
    return action !== null && annulsGrade(action);
  });
  readonly dialogTitleKey = computed(() => DIALOG_KEYS[this.pending() ?? 'DISMISS'].title);
  readonly dialogMessageKey = computed(() => DIALOG_KEYS[this.pending() ?? 'DISMISS'].message);
  readonly reasonHintKey = computed(() =>
    this.isAnnul()
      ? 'integrityResolution.reason.requiredHint'
      : 'integrityResolution.reason.optionalHint',
  );

  /** Whether a decision was sent and its outcome has not come back yet. */
  private awaitingOutcome = false;

  constructor() {
    // When the page finishes the call without an error, the decision is over: close the dialog. A failed
    // call keeps the dialog closed too, and the page's `errorKey` explains it below the actions.
    effect(() => {
      if (this.busy()) {
        this.awaitingOutcome = true;
        return;
      }
      if (this.awaitingOutcome) {
        this.awaitingOutcome = false;
        if (!this.errorKey()) {
          this.pending.set(null);
          this.reason.set('');
        }
        this.open.set(false);
      }
    });
  }

  /**
   * Opens the confirmation for one decision, with an empty reason.
   * @param action the decision the professor picked
   */
  ask(action: IntegrityResolutionAction): void {
    if (this.pending() !== action || !this.errorKey()) this.reason.set('');
    this.pending.set(action);
    this.reasonInvalid.set(false);
    this.open.set(true);
  }

  /**
   * The professor confirmed. An annulment with a reason outside 10 to 500 characters is not emitted: the
   * dialog opens again with the error, because `GenericConfirmModal` closes itself on confirm.
   */
  onConfirm(): void {
    const action = this.pending();
    if (action === null) {
      return;
    }
    const reason = this.reason().trim();
    if (
      annulsGrade(action) &&
      (reason.length < MIN_ANNUL_REASON_LENGTH || reason.length > MAX_RESOLUTION_REASON_LENGTH)
    ) {
      this.reasonInvalid.set(true);
      // The modal writes `open` back as false when it confirms. Reopening in the same turn would match the
      // last bound value and Angular would not push it, so the dialog reopens after the next render.
      afterNextRender(() => this.open.set(true), { injector: this.injector });
      return;
    }
    this.reasonInvalid.set(false);
    this.resolveRequested.emit({ action, reason: reason.length > 0 ? reason : null });
  }

  /** The professor cancelled with the button or Esc: nothing is emitted. */
  onCancel(): void {
    this.pending.set(null);
    this.reasonInvalid.set(false);
  }
}
