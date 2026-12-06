import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
} from '@angular/core';
import { GenericButton, GenericCallout, GenericDrawer, GenericTextarea } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import {
  AffectedContent,
  EditImpactPreview,
  ImpactSummary,
} from '../../data-access/theory-bank.models';
import { I18nPort, TPipe } from '../../../../../core/i18n';

/** HU48: the longest reason the backend accepts. */
export const MAX_REASON_LENGTH = 500;

/** The counts of the impact preview, each with its singular key (`*One`). */
export type ImpactCountKey =
  | 'increased'
  | 'decreased'
  | 'unchanged'
  | 'passedToFailed'
  | 'failedToPassed'
  | 'incompatible'
  | 'manualTotal';

/**
 * HU51 (CI-66, CI-72): asks the professor to confirm an edit that recalculates grades, saying how many
 * submissions it touches, that some grades may go down, and which contents (with their course and
 * submission count, never students) are affected. Only totals are shown: no delivery and no student is
 * listed. Presentational: the page fetches the impact and saves.
 *
 * Built on `GenericDrawer` (a side panel, so the editor stays in sight). X, Esc and the backdrop cancel;
 * the warning is a `GenericCallout` with icon and text, so it does not depend on color.
 */
@Component({
  selector: 'app-recalculation-confirm',
  imports: [
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './recalculation-confirm.component.html',
  styleUrl: './recalculation-confirm.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RecalculationConfirmComponent {
  private readonly i18n = inject(I18nPort);

  /** Two-way open state of the dialog. */
  readonly open = model(false);
  /** The impact to confirm, already added up when several edits are saved together. */
  readonly impact = input.required<ImpactSummary>();
  /**
   * The counts of the deliveries the edit recalculates, from the impact preview of the quiz editor. Absent where
   * the page only has the estimate (the question editor): the panel then shows the estimate alone.
   */
  readonly studentImpact = input<EditImpactPreview | null>(null);
  /** i18n key of the confirm button: the quiz editor says it recalculates, the question editor saves. */
  readonly confirmKey = input<string>('theoryBankUi.impact.confirm');
  /** Whether the panel asks for a reason: a weighting change has none to send. */
  readonly withReason = input(true);
  /** HU48: why the question changed; optional, sent with the recalculation. */
  readonly reason = model('');
  /**
   * Readable names of the courses, by Cursos cohort id. A content whose course has no name here is
   * shown as an unidentified course: the screen never shows the cohort id (UUID-008).
   */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /** The professor confirmed: save the edit with the confirmation. */
  readonly confirmed = output<void>();
  /** The professor cancelled with the button or Esc: nothing is saved. */
  readonly cancelled = output<void>();

  readonly maxReasonLength = MAX_REASON_LENGTH;

  /** Several questions recalculate at once (a composition): counts are per question, not distinct. */
  readonly perQuestion = computed(() => this.impact().questions.length > 1);

  /**
   * The composition names its questions: the professor sees which edit recalculates, also when only one
   * of several does. The question editor edits a single question and passes no label.
   */
  readonly showQuestions = computed(() => this.impact().questions.some(question => question.label));

  /** The main warning, with the count in words, as CI-66 asks for. */
  readonly warning = computed(() => {
    this.i18n.lang();
    const impact = this.impact();
    return this.perQuestion()
      ? this.i18n.t('theoryBankUi.impact.warningMany', { questions: impact.questions.length })
      : this.count('warning', impact.submissions);
  });

  /**
   * A count of the impact preview in words, with its singular when it is one.
   * @param key the key under `theoryBankUi.impact`, which has a `*One` sibling
   * @param count the amount
   * @returns the translated text
   */
  impactCount(key: ImpactCountKey, count: number): string {
    this.i18n.lang();
    return this.i18n.t(`theoryBankUi.impact.${key}${count === 1 ? 'One' : ''}`, { count });
  }

  /**
   * A count in words, with its singular when it is one ("1 entrega", not "1 entregas"), like `flagCountOne`.
   * @param key the plural key under `theoryBankUi.impact`, which has a `*One` sibling
   * @param count the amount
   * @returns the translated text
   */
  count(key: 'warning' | 'requeued' | 'submissions' | 'recalculations', count: number): string {
    this.i18n.lang();
    return this.i18n.t(`theoryBankUi.impact.${key}${count === 1 ? 'One' : ''}`, { count });
  }

  /**
   * How a content is named in the list: its position and the name of its course, or that the course
   * is not identified. Only the course is shown, never students (security of the HU), and never the
   * cohort id, not even shortened.
   * @param content the affected content
   * @param index its position in the list
   * @returns the label
   */
  contentLabel(content: AffectedContent, index: number): string {
    this.i18n.lang();
    const course = content.courseCohortId
      ? this.courseNames().get(content.courseCohortId)?.trim()
      : undefined;
    return course
      ? this.i18n.t('theoryBankUi.impact.content', { number: index + 1, course })
      : this.i18n.t('theoryBankUi.impact.contentWithoutCourse', { number: index + 1 });
  }

  /** Closes the panel and saves the edit with the confirmation. */
  confirm(): void {
    this.open.set(false);
    this.confirmed.emit();
  }

  /** Closes the panel with the button: nothing is saved (X and Esc go through `closed`). */
  cancel(): void {
    this.open.set(false);
    this.cancelled.emit();
  }
}
