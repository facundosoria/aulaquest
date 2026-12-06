import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  inject,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericModal,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';

/** What the teacher decided when publishing the rubric rectification. */
export interface RectificationPublishDecision {
  /** The reason of the score changes; `''` when only explanations change. */
  readonly reason: string;
  readonly minimumsWaived: boolean;
}

/**
 * Confirms the publication of the rubric rectification. When scores change it demands the reason
 * (it is not the summary of the review) and offers the waiver of the failed minimums; when only
 * explanations change it asks for nothing. A rectification that leaves a required minimum unmet
 * asks one more destructive confirmation.
 */
@Component({
  selector: 'app-rectification-publish-modal',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericModal,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './rectification-publish-modal.component.html',
  styleUrl: './rectification-publish-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RectificationPublishModalComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);

  readonly open = input(false);
  /** The saved edits change scores, so the reason is mandatory. */
  readonly hasScoreEdits = input(false);
  /** The published explanations link inline comments that are still drafts. */
  readonly linksDraftComments = input(false);
  /** Some required minimum stays unmet with the saved edits. */
  readonly belowMinimum = input(false);
  /** Whether the attempt met the required minimums of its plan; only `false` lets the teacher waive them. */
  readonly requiredMinimumsMet = input<boolean | null>(null);
  /** The grade in force waived the minimums, so the waiver starts checked. */
  readonly waivedBefore = input(false);

  /** Lines that sum up what is about to be published. */
  readonly summary = input<readonly string[]>([]);
  /** The grade the automatic correction gave, when the final grade was typed by hand. */
  readonly aiGrade = input<number | null>(null);

  readonly published = output<RectificationPublishDecision>();
  readonly cancelled = output<void>();

  /** Every open starts clean. */
  readonly reason = linkedSignal<boolean, string>({ source: this.open, computation: () => '' });
  readonly touched = linkedSignal<boolean, boolean>({
    source: this.open,
    computation: () => false,
  });
  readonly waiverChecked = linkedSignal<boolean, boolean>({
    source: this.open,
    computation: () => this.waivedBefore(),
  });
  readonly confirming = signal<'waiver' | 'belowMinimum' | null>(null);

  readonly aiIntro = computed(() => {
    const grade = this.aiGrade();
    return grade === null
      ? null
      : this.i18n.t('practicalReview.outcome.gradeCorrection.modal.intro', {
          grade: this.regional.number(grade, '1.0-2'),
        });
  });
  readonly minimumsFailed = computed(() => this.requiredMinimumsMet() === false);
  readonly waived = computed(
    () => this.hasScoreEdits() && this.minimumsFailed() && this.waiverChecked(),
  );
  readonly reasonError = computed(() =>
    this.touched() && this.reason().trim() === '' ? 'required' : '',
  );
  readonly canConfirm = computed(() => !this.hasScoreEdits() || this.reason().trim() !== '');

  setReason(value: string): void {
    this.reason.set(value);
    this.touched.set(true);
  }

  /** Publishes, after the confirmations the decision needs (waiver, then unmet minimum). */
  confirm(): void {
    this.touched.set(true);
    if (!this.canConfirm()) return;
    if (this.waived()) {
      this.confirming.set('waiver');
      return;
    }
    if (this.hasScoreEdits() && this.belowMinimum()) {
      this.confirming.set('belowMinimum');
      return;
    }
    this.emit();
  }

  onConfirmed(): void {
    this.confirming.set(null);
    this.emit();
  }

  onConfirmCancelled(): void {
    this.confirming.set(null);
  }

  close(): void {
    this.confirming.set(null);
    this.cancelled.emit();
  }

  private emit(): void {
    this.published.emit({
      reason: this.hasScoreEdits() ? this.reason().trim() : '',
      minimumsWaived: this.waived(),
    });
  }
}
