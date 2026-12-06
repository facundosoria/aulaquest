import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import { GenericButton, GenericCallout, GenericTextarea } from '@2026-p4-fe/ui';

import { focusFirstInvalid } from '../../../../../core/forms';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { MAX_APPEAL_REASON_LENGTH, StudentAppeal } from '../../data-access/appeal.models';
import { formatInScale, GradeScale } from '../../data-access/grade-scale';

/**
 * HU122: the appeal of one corrected open question, on the student's review. It offers "Appeal"
 * (one appeal per question), asks for the reason, and then tells how the appeal stands: sent,
 * kept or modified, with the professor's answer.
 *
 * Presentational (AGENTS.md §2): it does not call the back. It emits `appealed` with the reason
 * and the page sends it, reporting the outcome through `busy` and `errorMessage`. Whatever the
 * back wrote (the reason, the professor's answer) is shown as text, never as HTML. A status this
 * build does not know reads as "under review", never as resolved.
 */
@Component({
  selector: 'app-question-appeal',
  imports: [GenericButton, GenericCallout, GenericTextarea, TPipe],
  templateUrl: './question-appeal.component.html',
  styleUrl: './question-appeal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuestionAppealComponent {
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** The appeal the student already made on this question, if any. */
  readonly appeal = input<StudentAppeal | null>(null);

  /** The question is corrected and its attempt graded, and the deadline did not pass for sure. */
  readonly canAppeal = input(false);

  /** The scale the student reads grades in, 10 or 100. */
  readonly scale = input.required<GradeScale>();

  /** The appeal is being sent. */
  readonly busy = input(false);

  /** Why the last appeal could not be sent, already translated; null when it was fine. */
  readonly errorMessage = input<string | null>(null);

  /** The student sends the appeal with this reason. */
  readonly appealed = output<string>();

  protected readonly formOpen = signal(false);
  protected readonly reason = signal('');
  protected readonly reasonError = signal('');

  /** `PENDING`, `UPHELD`, `MODIFIED`, or `UNKNOWN` for any other text. */
  protected readonly stage = computed(() => {
    const status = this.appeal()?.status;
    return status === 'PENDING' || status === 'UPHELD' || status === 'MODIFIED'
      ? status
      : status === undefined
        ? null
        : 'UNKNOWN';
  });

  protected readonly previousLabel = computed(() =>
    this.pointsLabel(this.appeal()?.previousPoints),
  );
  protected readonly newLabel = computed(() => this.pointsLabel(this.appeal()?.newPoints));

  protected readonly maxLength = MAX_APPEAL_REASON_LENGTH;

  constructor() {
    // An appeal that arrives while the form is open is the one just sent: the form and the button
    // that had the focus go away, so the focus moves to the state of the appeal.
    effect(() => {
      const sent = this.appeal() !== null;
      untracked(() => {
        if (sent && this.formOpen()) {
          this.formOpen.set(false);
          this.reason.set('');
          afterNextRender(
            () => this.host.nativeElement.querySelector<HTMLElement>('[data-outcome]')?.focus(),
            { injector: this.injector },
          );
        }
      });
    });
  }

  protected openForm(): void {
    this.formOpen.set(true);
  }

  protected closeForm(): void {
    this.formOpen.set(false);
    this.reasonError.set('');
  }

  protected typeReason(value: string): void {
    this.reason.set(value);
    this.reasonError.set('');
  }

  protected send(): void {
    const reason = this.reason().trim();
    if (reason.length === 0) {
      this.reasonError.set(this.i18n.t('theoretical.appeal.validation.reasonRequired'));
    } else if ([...reason].length > MAX_APPEAL_REASON_LENGTH) {
      this.reasonError.set(
        this.i18n.t('theoretical.appeal.validation.reasonTooLong', {
          max: MAX_APPEAL_REASON_LENGTH,
        }),
      );
    }
    if (this.reasonError()) {
      focusFirstInvalid(this.host.nativeElement, this.injector);
      return;
    }
    this.appealed.emit(reason);
  }

  private pointsLabel(points: number | null | undefined): string {
    return points === null || points === undefined
      ? ''
      : formatInScale(points, this.scale(), this.i18n.locale());
  }
}
