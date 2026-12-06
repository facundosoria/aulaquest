import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import {
  GenericBadge,
  GenericButton,
  GenericCard,
  GenericIcon,
  GenericInput,
  GenericTextarea,
} from '@2026-p4-fe/ui';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { CorrectionAnswer } from '../../data-access/manual-correction.models';
import { isAlreadySettled } from '../../data-access/correction-grading';
import { formatInScale } from '../../data-access/grade-scale';
import { IntegrityFlagsBadgeComponent } from '../integrity-flags-badge.component';
import {
  StatementTextPipe,
  StatementViewComponent,
} from '../statement-view/statement-view.component';
import { OpenAnswerTextPipe } from '../open-answer-text.pipe';

@Component({
  selector: 'app-correction-card',
  imports: [
    OpenAnswerTextPipe,
    GenericBadge,
    GenericButton,
    GenericCard,
    GenericIcon,
    GenericInput,
    GenericTextarea,
    IntegrityFlagsBadgeComponent,
    StatementTextPipe,
    StatementViewComponent,
    TPipe,
  ],
  templateUrl: './correction-card.component.html',
  styleUrl: './correction-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.is-confirmed]': 'confirmed()' },
})
export class CorrectionCardComponent {
  private readonly i18n = inject(I18nPort);
  readonly item = input.required<CorrectionAnswer>();
  readonly headingLevel = input<2 | 3>(3);
  readonly dueSoon = input(false);
  readonly integrityFlags = input(0);
  readonly historyAvailable = input(true);
  readonly readOnly = input(false);
  readonly grade = input('');
  readonly reason = input('');
  readonly gradeError = input('');
  readonly reasonError = input('');
  readonly busy = input(false);
  readonly saving = input(false);
  /** The grade was just settled: the card lights up and says so next to the button. */
  readonly confirmed = input(false);
  /** The correction period of this answer is over: the service refuses any grade, so the button is off. */
  readonly locked = input(false);
  readonly gradeChange = output<string>();
  readonly reasonChange = output<string>();
  readonly settleRequested = output();
  readonly historyRequested = output();
  protected readonly isSettled = computed(() => isAlreadySettled(this.item()));
  protected readonly maxOf = computed(() =>
    formatInScale(this.item().points, this.item().gradeScale, this.i18n.locale()),
  );
  protected readonly previousScoreOf = computed(() =>
    formatInScale(this.item().currentScore ?? 0, this.item().gradeScale, this.i18n.locale()),
  );
}
