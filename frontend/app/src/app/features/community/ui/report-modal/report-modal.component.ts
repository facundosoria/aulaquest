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
  GenericRadioGroup,
  GenericTextarea,
  type GenericRadioOption,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { resetFormOnOpenChange } from '../modal-form-reset/modal-form-reset';
import {
  MAX_REPORT_DESCRIPTION_LENGTH,
  type ReportReason,
  type ReportTargetType,
} from '../../data-access/community.models';
import {
  REPORT_REASONS,
  kindLabelKey,
  reasonLabelKey,
  reasonRequiresDescription,
} from '../../data-access/community.view';

/** Reason and description a report is filed with. */
export interface ReportDraft {
  readonly reason: ReportReason;
  /** Trimmed description, or `null` when the reason does not need one. */
  readonly description: string | null;
}

/**
 * Dialog the reader files a report from: reason picker, description and the duplicate
 * warning. It holds the form state and answers the copy, but never talks to the
 * backend: the host subscribes `submitted` and passes `submitting`, `duplicate` and
 * `errorKey` back in.
 */
@Component({
  selector: 'app-community-report-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericModal,
    GenericRadioGroup,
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
      size="sm"
      [title]="'community.report.title' | t"
      [subtitle]="subtitle()"
    >
      <div class="report-form">
        @if (duplicate()) {
          <generic-callout tone="warning" [title]="'community.report.duplicate.title' | t">
            {{ 'community.report.duplicate.description' | t }}
          </generic-callout>
        } @else if (errorMessageKey()) {
          <generic-callout tone="danger">{{ errorMessageKey() | t }}</generic-callout>
        }

        <generic-radio-group
          name="report-reason"
          [label]="'community.report.reasonLabel' | t"
          [options]="reasonOptions()"
          [required]="true"
          [error]="reasonError()"
          [(value)]="reason"
        />

        <generic-textarea
          [label]="'community.report.descriptionLabel' | t"
          [hint]="'community.report.descriptionHint' | t"
          [placeholder]="'community.report.descriptionPlaceholder' | t"
          [required]="descriptionRequired()"
          [maxLength]="maxDescriptionLength"
          [showCount]="true"
          [rows]="3"
          [disabled]="submitting()"
          [error]="descriptionError()"
          [(value)]="description"
        />
      </div>

      <div footer class="report-actions">
        <button genericButton type="button" variant="secondary" (click)="open.set(false)">
          {{ 'community.report.cancel' | t }}
        </button>
        <button
          genericButton
          type="button"
          variant="primary"
          [disabled]="submitting() || duplicate()"
          (click)="submit()"
        >
          {{ 'community.report.submit' | t }}
        </button>
      </div>
    </generic-modal>
  `,
  styleUrl: './report-modal.component.css',
})
export class ReportModalComponent {
  private readonly i18n = inject(I18nPort);

  /** Whether the dialog is on screen. */
  readonly open = model(false);

  /** Kind of the reported content, for the subtitle. */
  readonly kind = input.required<ReportTargetType>();

  /** Author of the reported content, when the host knows it. */
  readonly author = input<string | null>(null);

  /** Whether the report is being filed. */
  readonly submitting = input(false);

  /** Whether the backend refused the report because the reader already filed it. */
  readonly duplicate = input(false);

  /** i18n key of a failure the backend answered, or `null` when there is none. */
  readonly errorKey = input<string | null>(null);

  /** A report the reader confirmed. */
  readonly submitted = output<ReportDraft>();

  protected readonly maxDescriptionLength = MAX_REPORT_DESCRIPTION_LENGTH;
  protected readonly reason = signal<string | undefined>(undefined);
  protected readonly description = signal('');

  /** Set on the first submit; from then on the errors follow the values in the form. */
  private readonly attempted = signal(false);

  constructor() {
    resetFormOnOpenChange(this.open, () => this.reset(), this.submitting);
  }

  protected readonly reasonOptions = computed<GenericRadioOption[]>(() =>
    REPORT_REASONS.map(value => ({ value, label: this.message(reasonLabelKey(value)) })),
  );

  protected readonly subtitle = computed(() => {
    const author = this.author();
    const kind = this.message(kindLabelKey(this.kind()));
    return author ? this.message('community.report.subtitle', { kind, author }) : kind;
  });

  protected readonly errorMessageKey = computed(() => this.errorKey() ?? '');

  /** Reason the reader picked, or `null` while the picker is empty. */
  private readonly pickedReason = computed<ReportReason | null>(
    () => REPORT_REASONS.find(reason => reason === this.reason()) ?? null,
  );

  protected readonly descriptionRequired = computed(() => {
    const reason = this.pickedReason();
    return reason !== null && reasonRequiresDescription(reason);
  });

  protected readonly reasonError = computed(() =>
    this.attempted() && this.pickedReason() === null
      ? this.message('community.report.reasonRequired')
      : '',
  );

  protected readonly descriptionError = computed(() =>
    this.attempted() && this.descriptionRequired() && !this.description().trim()
      ? this.message('community.report.descriptionRequired')
      : '',
  );

  /** Validates the form and hands the draft to the host. */
  protected submit(): void {
    this.attempted.set(true);
    const reason = this.pickedReason();
    if (reason === null || this.reasonError() || this.descriptionError()) return;

    const description = this.description().trim();
    this.submitted.emit({ reason, description: description || null });
  }

  /** Clears the form so the next opening starts empty. */
  protected reset(): void {
    this.attempted.set(false);
    this.reason.set(undefined);
    this.description.set('');
  }

  /** Translates with the active language as the reactivity anchor of the computed. */
  private message(key: string, params?: Record<string, string>): string {
    this.i18n.lang();
    return this.i18n.t(key, params);
  }
}
