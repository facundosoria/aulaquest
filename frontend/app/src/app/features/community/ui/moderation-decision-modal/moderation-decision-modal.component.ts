import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericModal,
  GenericTextarea,
  type CurrentButtonVariant,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { resetFormOnOpenChange } from '../modal-form-reset/modal-form-reset';
import { MAX_MODERATION_REASON_LENGTH } from '../../data-access/community.models';
import { reasonIsOptional, type ModerationDecision } from '../../data-access/community.view';

/**
 * Confirmation dialog of a moderation decision: the content at stake, the reason the
 * moderator has to justify it with, and the button that runs it. Hiding and restoring
 * are destructive enough to deserve the dialog; dismissing a report goes through the
 * same one so every decision leaves a reason in the log. The backend applies each decision
 * to every pending report of the same content, and the dialog says so.
 */
@Component({
  selector: 'app-community-moderation-decision-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericModal,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <generic-modal
      [closeLabel]="'common.actions.close' | t"
      [open]="open()"
      (openChange)="open.set($event)"
      (closed)="reset()"
      class="decision-modal"
      size="lg"
      [title]="titleKey() | t"
      [subtitle]="subtitle()"
    >
      <div class="decision">
        <p class="decision-body">{{ bodyMessageKey() | t }}</p>

        @if (quoted()) {
          <blockquote class="decision-quote">{{ quoted() }}</blockquote>
        }

        @if (errorMessageKey()) {
          <generic-callout tone="danger">{{ errorMessageKey() | t }}</generic-callout>
        }

        <generic-textarea
          [label]="'community.decision.reasonLabel' | t"
          [hint]="
            (reasonOptional()
              ? 'community.decision.reasonOptionalHint'
              : 'community.decision.reasonHint'
            ) | t
          "
          [placeholder]="reasonPlaceholderKey() | t"
          [required]="!reasonOptional()"
          [maxLength]="maxReasonLength"
          [showCount]="true"
          [rows]="3"
          [disabled]="submitting()"
          [error]="reasonError()"
          [(value)]="reason"
        />
      </div>

      <div footer class="decision-actions">
        <button genericButton type="button" variant="ghost" (click)="open.set(false)">
          {{ 'community.decision.cancel' | t }}
        </button>
        <button
          genericButton
          type="button"
          [variant]="confirmVariant()"
          [disabled]="submitting()"
          (click)="confirm()"
        >
          {{ confirmKey() | t }}
        </button>
      </div>
    </generic-modal>
  `,
  styleUrl: './moderation-decision-modal.component.css',
})
export class ModerationDecisionModalComponent {
  private readonly i18n = inject(I18nPort);

  /** Whether the dialog is on screen. */
  readonly open = model(false);

  /** Decision the moderator is confirming. */
  readonly decision = input.required<ModerationDecision>();

  /** Author of the reported content, when the host knows it. */
  readonly author = input<string | null>(null);

  /** Reader who filed the report, when the host knows it. */
  readonly reporter = input<string | null>(null);

  /** Reported content, quoted so the moderator confirms what is at stake. */
  readonly quoted = input<string | null>(null);

  /** Whether the decision is being sent. */
  readonly submitting = input(false);

  /** i18n key of a failure the backend answered, or `null` when there is none. */
  readonly errorKey = input<string | null>(null);

  /** Reason the moderator wrote; the host runs the decision with it. */
  readonly confirmed = output<string>();

  protected readonly maxReasonLength = MAX_MODERATION_REASON_LENGTH;
  protected readonly reason = signal('');

  /** Set on the first confirm; from then on the error follows what is in the box. */
  private readonly attempted = signal(false);

  constructor() {
    resetFormOnOpenChange(this.open, () => this.reset(), this.submitting);
  }

  protected readonly titleKey = computed(() => `community.decision.title.${this.decision()}`);

  protected readonly confirmKey = computed(() => `community.decision.confirm.${this.decision()}`);

  protected readonly reasonPlaceholderKey = computed(
    () => `community.decision.reasonPlaceholder.${this.decision()}`,
  );

  /** Explanation of the decision, including that it closes every report of the same content. */
  protected readonly bodyMessageKey = computed(() => `community.decision.body.${this.decision()}`);

  protected readonly confirmVariant = computed<CurrentButtonVariant>(() =>
    this.decision() === 'hide' ? 'danger' : 'primary',
  );

  protected readonly subtitle = computed(() => {
    const author = this.author();
    const reporter = this.reporter();
    if (author && reporter) {
      return this.message('community.decision.subtitle', { author, reporter });
    }
    if (author) return this.message('community.decision.subtitleAuthorOnly', { author });
    if (reporter) return this.message('community.decision.subtitleReporterOnly', { reporter });
    return '';
  });

  protected readonly errorMessageKey = computed(() => this.errorKey() ?? '');

  /** Restoring undoes a hide, so it goes without a reason; hiding and rejecting need one. */
  protected readonly reasonOptional = computed(() => reasonIsOptional(this.decision()));

  protected readonly reasonError = computed(() =>
    this.attempted() && !this.reasonOptional() && !this.reason().trim()
      ? this.message('community.decision.reasonRequired')
      : '',
  );

  /** Validates the reason and hands it to the host. */
  protected confirm(): void {
    this.attempted.set(true);
    if (this.reasonError()) return;
    this.confirmed.emit(this.reason().trim());
  }

  /** Clears the reason so the next decision starts empty. */
  protected reset(): void {
    this.attempted.set(false);
    this.reason.set('');
  }

  /** Translates with the active language as the reactivity anchor of the computed. */
  private message(key: string, params?: Record<string, string>): string {
    this.i18n.lang();
    return this.i18n.t(key, params);
  }
}
