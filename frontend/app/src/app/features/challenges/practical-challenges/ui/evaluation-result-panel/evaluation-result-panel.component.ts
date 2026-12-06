import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericCallout, GenericSpinner, type GenericStatusTone } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { EvaluationViewState } from '../../data-access/attempt-workspace.state';
import { EvaluationStatus, EvaluationVerdict } from '../../data-access/practical-challenges.models';

/**
 * Presentational panel that presents the evaluation of a submitted attempt.
 *
 * While the evaluation is pending it shows an "evaluating" indicator; once the
 * verdict is available it shows the outcome only. It is a dumb component: the
 * container resolves the state and passes it down.
 */
@Component({
  selector: 'app-evaluation-result-panel',
  imports: [GenericCallout, GenericSpinner, TPipe],
  template: `
    @switch (state()) {
      @case ('evaluating') {
        <section class="result-panel result-panel-evaluating" aria-live="polite">
          <div class="result-panel-head">
            <generic-spinner size="md" [label]="evaluatingMessage()" />
            <div>
              <h3 class="result-panel-title">{{ evaluatingMessage() }}</h3>
              <p class="result-panel-status">
                {{ 'practicalUi.evaluation.waitingBody' | t }}
              </p>
            </div>
          </div>
          <ol class="result-panel-stages">
            <li class="is-done">{{ 'practicalUi.evaluation.stageReceived' | t }}</li>
            <li class="is-current">{{ 'practicalUi.evaluation.stageRunning' | t }}</li>
            <li>{{ 'practicalUi.evaluation.stageResult' | t }}</li>
          </ol>
          <p class="result-panel-hint">
            {{ 'practicalUi.evaluation.waitingHint' | t }}
          </p>
        </section>
      }
      @case ('evaluated') {
        <generic-callout
          class="result-panel-revealed"
          [tone]="verdictTone()"
          [title]="verdictTitle()"
        >
          @if (qualityLabel(); as grade) {
            <p class="result-panel-grade">{{ 'practicalUi.evaluation.grade' | t: { grade } }}</p>
          }
          <p>{{ verdictMessage() }}</p>
          @if (feedback()?.length) {
            <ul class="result-panel-feedback">
              @for (item of feedback() ?? []; track $index) {
                <li>{{ item }}</li>
              }
            </ul>
          }
          <p class="result-panel-hint">{{ 'practicalUi.evaluation.reviewHint' | t }}</p>
        </generic-callout>
      }
      @case ('unavailable') {
        <generic-callout tone="info" [title]="'practicalUi.evaluation.unavailableTitle' | t">
          <p>{{ 'practicalUi.evaluation.unavailableBody' | t }}</p>
        </generic-callout>
      }
    }
  `,
  styleUrls: ['./evaluation-result-panel.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvaluationResultPanelComponent {
  protected readonly i18n = inject(I18nPort);

  /**
   * Evaluation presentation state resolved by the container.
   */
  readonly state = input.required<EvaluationViewState>();

  /**
   * Status of the evaluation, or null while it is still pending. It lets the
   * panel tell apart a completed verdict from a compile failure or a runner
   * that could not evaluate the delivery.
   */
  readonly status = input<EvaluationStatus | null>(null);

  /**
   * Verdict of the evaluation, or null while it is still pending.
   */
  readonly verdict = input<EvaluationVerdict | null>(null);

  /**
   * Overall quality (grade, 0-100) of the evaluation, or null while it is still
   * pending or when the correction closed without a grade.
   */
  readonly quality = input<number | null>(null);

  /**
   * Student-facing feedback of the evaluation, or null while it is still
   * pending or when the correction has none.
   */
  readonly feedback = input<readonly string[] | null>(null);

  /**
   * Grade rendered with two decimals out of 100, or null when there is none.
   */
  readonly qualityLabel = computed(() => {
    const quality = this.quality();
    return quality === null ? null : `${quality.toFixed(2)} / 100`;
  });

  /**
   * Message shown while the evaluation is still running.
   */
  readonly evaluatingMessage = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`practicalUi.evaluationStatus.${EvaluationStatus.PartialPending}`);
  });

  /**
   * Tone of the verdict callout: success when passed, warning when the runner
   * could not evaluate, danger otherwise.
   */
  readonly verdictTone = computed<GenericStatusTone>(() => {
    if (this.verdict() === EvaluationVerdict.Passed) {
      return 'success';
    }
    if (this.status() === EvaluationStatus.Error) {
      return 'warning';
    }
    return 'danger';
  });

  /**
   * Title of the verdict callout: the compile/runner failure when the
   * evaluation could not complete, the verdict label otherwise.
   */
  readonly verdictTitle = computed(() => {
    this.i18n.lang();
    const status = this.status();
    if (status === EvaluationStatus.NoCompile || status === EvaluationStatus.Error) {
      return this.i18n.t(`practicalUi.evaluationStatus.${status}`);
    }
    const verdict = this.verdict();
    return verdict
      ? this.i18n.t(`practicalUi.evaluationVerdict.${verdict}`)
      : this.i18n.t('practicalUi.evaluation.resultTitle');
  });

  /**
   * Short message that explains the outcome to the student.
   */
  readonly verdictMessage = computed(() => {
    this.i18n.lang();
    const status = this.status();
    if (status === EvaluationStatus.NoCompile) {
      return this.i18n.t('practicalUi.evaluation.noCompile');
    }
    if (status === EvaluationStatus.Error) {
      return this.i18n.t('practicalUi.evaluation.error');
    }
    return this.i18n.t(
      this.verdict() === EvaluationVerdict.Passed
        ? 'practicalUi.evaluation.passed'
        : 'practicalUi.evaluation.notPassed',
    );
  });
}
