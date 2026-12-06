import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, type ParamMap, Router } from '@angular/router';
import { map } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericSkeleton,
  GenericStep,
  GenericStepper,
  GenericTextarea,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import {
  AnswerSubmission,
  EvaluationFormResponse,
  FormQuestion,
  FormSection,
} from '../../data-access/survey.models';
import { surveyErrorMessage } from '../../data-access/survey-error-message';
import { SurveysService } from '../../data-access/surveys.service';
import { SurveyFrequencyMatrixComponent } from '../../ui/survey-frequency-matrix/survey-frequency-matrix.component';
import { SurveyHeaderComponent } from '../../ui/survey-header/survey-header.component';
import { SurveyImportanceOptionsComponent } from '../../ui/survey-importance-options/survey-importance-options.component';
import { SurveyMatrixComponent } from '../../ui/survey-matrix/survey-matrix.component';
import { SurveyNpsComponent } from '../../ui/survey-nps/survey-nps.component';
import { SurveyProfessorTabsComponent } from '../../ui/survey-professor-tabs/survey-professor-tabs.component';

/**
 * Page where the student completes the mandatory academic evaluation survey.
 * Provides a low-click matrix interface, professor evaluation tabs, and
 * enforces completion of all mandatory questions before unblocking the student.
 */
@Component({
  selector: 'app-survey-respond-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericBadge,
    GenericCallout,
    GenericConfirmModal,
    GenericSkeleton,
    GenericStepper,
    GenericTextarea,
    GenericTitle,
    SurveyHeaderComponent,
    SurveyMatrixComponent,
    SurveyFrequencyMatrixComponent,
    SurveyImportanceOptionsComponent,
    SurveyNpsComponent,
    SurveyProfessorTabsComponent,
    TPipe,
  ],
  template: `
    <div class="survey-respond-page">
      @if (loading()) {
        <div class="loading-state" aria-busy="true">
          <generic-skeleton variant="title" />
          <generic-skeleton variant="card" />
        </div>
      } @else if (loadError()) {
        <generic-callout tone="danger" [title]="'surveys.respond.errorTitle' | t">
          <p>{{ loadError() }}</p>
          <generic-button variant="ghost" size="sm" (click)="loadForm()">
            {{ 'surveys.respond.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else if (form(); as surveyForm) {
        <app-survey-header
          [surveyTitle]="surveyForm.title"
          [subjectName]="surveyForm.subjectName"
        />

        @if (steps().length > 1) {
          <div class="wizard-nav">
            <generic-stepper
              [steps]="steps()"
              [currentIndex]="currentStepIndex()"
              (stepClick)="onStepClick($event.index)"
            />
          </div>
        }

        @if (currentSection(); as section) {
          <section class="section-card">
            <header class="section-header">
              <generic-title [level]="2" class="section-title">
                {{ section.title }}
              </generic-title>
              @if (section.description) {
                <p class="section-description">{{ section.description }}</p>
              }
            </header>

            <div class="section-content">
              @if (section.sectionType === 'PER_PROFESSOR') {
                @if (surveyForm.professors.length > 0) {
                  <app-survey-professor-tabs
                    [professors]="surveyForm.professors"
                    [questions]="section.questions"
                    [answers]="answers()"
                    (answerSelected)="onAnswerSelected($event)"
                  />
                } @else {
                  <generic-callout tone="info" [title]="'surveys.respond.noProfessorsTitle' | t">
                    <p>{{ 'surveys.respond.noProfessorsText' | t }}</p>
                  </generic-callout>
                }
              } @else {
                <!-- Standard Likert questions grouped into matrix -->
                @if (getStandardQuestions(section).length > 0) {
                  <app-survey-matrix
                    [questions]="getStandardQuestions(section)"
                    [answers]="answers()"
                    (answerSelected)="onAnswerSelected($event)"
                  />
                }

                <!-- Frequency questions grouped into matrix -->
                @if (getFrequencyQuestions(section).length > 0) {
                  <app-survey-frequency-matrix
                    [questions]="getFrequencyQuestions(section)"
                    [answers]="answers()"
                    (answerSelected)="onAnswerSelected($event)"
                  />
                }

                <!-- Importance questions -->
                @for (q of getImportanceQuestions(section); track q.questionId) {
                  <app-survey-importance-options
                    [question]="q"
                    [selectedOption]="getAnswerOption(q.questionId)"
                    (answerSelected)="onAnswerSelected($event)"
                  />
                }

                <!-- NPS 1-10 question -->
                @for (q of getNpsQuestions(section); track q.questionId) {
                  <app-survey-nps
                    [question]="q"
                    [selectedValue]="getAnswerNumeric(q.questionId)"
                    (answerSelected)="onAnswerSelected($event)"
                  />
                }

                <!-- Qualitative text questions -->
                @for (q of getTextQuestions(section); track q.questionId) {
                  <div class="text-question-card">
                    <generic-textarea
                      [label]="q.questionText"
                      [required]="q.required"
                      [rows]="3"
                      [placeholder]="'surveys.respond.textPlaceholder' | t"
                      [value]="getAnswerText(q.questionId)"
                      (valueChange)="onTextAnswerChange(q.questionId, $event)"
                    />
                  </div>
                }
              }
            </div>
          </section>
        }

        <!-- Sticky progression and action bar -->
        <footer class="survey-action-bar">
          <div class="action-bar-inner">
            <div class="progress-info">
              @if (requiredMissingCount() === 0) {
                <generic-badge tone="success">
                  {{ 'surveys.respond.allCompleted' | t }}
                </generic-badge>
              } @else {
                <generic-badge tone="primary">
                  {{ 'surveys.respond.missingRequired' | t: { count: requiredMissingCount() } }}
                </generic-badge>
              }
            </div>

            <div class="step-controls">
              @if (currentStepIndex() > 0) {
                <generic-button variant="ghost" (click)="prevStep()" [disabled]="submitting()">
                  {{ 'surveys.respond.prevStep' | t }}
                </generic-button>
              }

              @if (currentStepIndex() < steps().length - 1) {
                <generic-button variant="primary" (click)="nextStep()" [disabled]="submitting()">
                  {{ 'surveys.respond.nextStep' | t }}
                </generic-button>
              } @else {
                <generic-button
                  variant="primary"
                  [disabled]="!canSubmit() || submitting()"
                  (click)="submitSurvey()"
                >
                  @if (submitting()) {
                    {{ 'surveys.respond.submitting' | t }}
                  } @else {
                    {{ 'surveys.respond.submit' | t }}
                  }
                </generic-button>
              }
            </div>
          </div>
        </footer>
      }
    </div>

    <!-- Leaving with answers not sent loses them: the route guard asks here first. -->
    <generic-confirm-modal
      destructive
      [open]="leaving()"
      [title]="'surveys.respond.leave.title' | t"
      [message]="'surveys.respond.leave.message' | t"
      [confirmLabel]="'surveys.respond.leave.confirm' | t"
      [cancelLabel]="'surveys.respond.leave.cancel' | t"
      (confirmed)="answerLeave(true)"
      (cancelled)="answerLeave(false)"
    />
  `,
  styleUrl: './survey-respond-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SurveyRespondPageComponent implements LeaveConfirmable {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly surveysService = inject(SurveysService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  /** A send in flight for the cohort on screen; another cohort opens with its buttons enabled. */
  readonly submitting = linkedSignal({ source: () => this.cohortId(), computation: () => false });
  /** Whether the leave confirmation is open. */
  readonly leaving = signal(false);
  /** Answers the route guard's pending question; set while the confirmation is open. */
  private leaveAnswer?: (canLeave: boolean) => void;
  /** The answers were sent: leaving loses nothing. */
  private sent = false;

  /**
   * Cohort of the survey, from the route (`cohortId`, or the older `surveyId`). It follows the
   * route: Angular may reuse this page when only the cohort changes, and the form must change too.
   */
  readonly cohortId = toSignal(this.route.paramMap.pipe(map(cohortIdOf)), {
    initialValue: cohortIdOf(this.route.snapshot.paramMap),
  });
  /** Evaluation form of the cohort; idle without a cohort in the route. */
  private readonly formResource = this.surveysService.surveyForm(
    () => this.cohortId() || undefined,
  );

  readonly loading = computed(() => this.formResource.isLoading());
  readonly loadError = computed<string | null>(() => {
    this.i18n.lang();
    if (!this.cohortId()) return this.i18n.t('surveys.respond.noCohort');
    const failure: unknown = this.formResource.error();
    return failure ? surveyErrorMessage(failure, this.i18n, 'surveys.respond.loadError') : null;
  });
  readonly form = computed<EvaluationFormResponse | null>(() =>
    this.formResource.hasValue() ? (this.formResource.value() ?? null) : null,
  );
  /** The step and the answers belong to one cohort: another cohort starts the survey over. */
  readonly currentStepIndex = linkedSignal({ source: this.cohortId, computation: () => 0 });

  /** Map of answers keyed by `${questionId}` or `${questionId}_${targetProfessorId}` */
  readonly answers = linkedSignal<string, Record<string, AnswerSubmission>>({
    source: this.cohortId,
    computation: () => ({}),
  });

  readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    const f = this.form();
    if (!f?.sections) return [];
    return f.sections.map((s, idx) => ({
      id: s.sectionId,
      label: s.title || this.i18n.t('surveys.respond.sectionLabel', { n: idx + 1 }),
    }));
  });

  readonly currentSection = computed<FormSection | null>(() => {
    const f = this.form();
    if (!f?.sections) return null;
    return f.sections[this.currentStepIndex()] ?? null;
  });

  /**
   * Computes the number of mandatory questions remaining to be answered.
   */
  readonly requiredMissingCount = computed<number>(() => {
    const f = this.form();
    if (!f?.sections) return 0;

    const answersMap = this.answers();
    let missing = 0;

    for (const section of f.sections) {
      if (section.sectionType === 'PER_PROFESSOR') {
        const profs = f.professors ?? [];
        for (const q of section.questions) {
          if (!q.required) continue;
          for (const prof of profs) {
            const key = `${q.questionId}_${prof.professorId}`;
            const ans = answersMap[key];
            if (!ans?.selectedOption) {
              missing++;
            }
          }
        }
      } else {
        for (const q of section.questions) {
          if (!q.required) continue;
          const ans = answersMap[q.questionId];
          if (!ans) {
            missing++;
            continue;
          }
          if (q.questionType === 'TEXT') {
            if (!ans.textValue?.trim()) missing++;
          } else if (q.questionType === 'SCALE_NPS_1_10') {
            if (ans.numericValue === null || ans.numericValue === undefined) missing++;
          } else {
            if (!ans.selectedOption) missing++;
          }
        }
      }
    }

    return missing;
  });

  readonly canSubmit = computed<boolean>(() => {
    return this.requiredMissingCount() === 0;
  });

  /** Reads the form again, from the retry button. */
  loadForm(): void {
    if (this.cohortId()) this.formResource.reload();
  }

  getStandardQuestions(section: FormSection): FormQuestion[] {
    return section.questions.filter(q => q.questionType === 'SCALE_UTN_STANDARD');
  }

  getFrequencyQuestions(section: FormSection): FormQuestion[] {
    return section.questions.filter(q => q.questionType === 'SCALE_FREQUENCY');
  }

  getImportanceQuestions(section: FormSection): FormQuestion[] {
    return section.questions.filter(q => q.questionType === 'SCALE_IMPORTANCE');
  }

  getNpsQuestions(section: FormSection): FormQuestion[] {
    return section.questions.filter(q => q.questionType === 'SCALE_NPS_1_10');
  }

  getTextQuestions(section: FormSection): FormQuestion[] {
    return section.questions.filter(q => q.questionType === 'TEXT');
  }

  getAnswerOption(questionId: string): string | null {
    return this.answers()[questionId]?.selectedOption ?? null;
  }

  getAnswerNumeric(questionId: string): number | null {
    return this.answers()[questionId]?.numericValue ?? null;
  }

  getAnswerText(questionId: string): string {
    return this.answers()[questionId]?.textValue ?? '';
  }

  onAnswerSelected(answer: AnswerSubmission): void {
    const key = answer.targetProfessorId
      ? `${answer.questionId}_${answer.targetProfessorId}`
      : answer.questionId;
    this.answers.update(prev => ({
      ...prev,
      [key]: answer,
    }));
  }

  onTextAnswerChange(questionId: string, text: string): void {
    this.answers.update(prev => ({
      ...prev,
      [questionId]: {
        questionId,
        textValue: text,
      },
    }));
  }

  onStepClick(index: number): void {
    this.currentStepIndex.set(index);
  }

  prevStep(): void {
    if (this.currentStepIndex() > 0) {
      this.currentStepIndex.update(i => i - 1);
    }
  }

  nextStep(): void {
    if (this.currentStepIndex() < this.steps().length - 1) {
      this.currentStepIndex.update(i => i + 1);
    }
  }

  /**
   * Asked by the route guard before any navigation leaves the page. With answers not sent yet it
   * asks first: leaving drops them, staying keeps them.
   * @returns true when the page can be left right away, otherwise the answer of the confirmation
   */
  canLeave(): boolean | Promise<boolean> {
    if (this.sent || Object.keys(this.answers()).length === 0) return true;
    return new Promise<boolean>(resolve => {
      this.leaveAnswer?.(false);
      this.leaveAnswer = resolve;
      this.leaving.set(true);
    });
  }

  /** The leave confirmation answered: leave (true) or stay with the answers (false). */
  answerLeave(leave: boolean): void {
    this.leaving.set(false);
    this.leaveAnswer?.(leave);
    this.leaveAnswer = undefined;
  }

  submitSurvey(): void {
    if (!this.canSubmit() || this.submitting()) return;

    this.submitting.set(true);
    const answersList = Object.values(this.answers());
    const cohortId = this.cohortId();

    this.surveysService.submitResponses(cohortId, { answers: answersList }).subscribe({
      next: () => {
        // The student moved to another cohort's survey meanwhile: that one is still to answer.
        if (this.cohortId() !== cohortId) return;
        this.sent = true;
        this.toast.success(
          this.i18n.t('surveys.respond.successToastTitle'),
          // Only this survey: others may still be pending, and the guard sends the student there.
          this.i18n.t('surveys.respond.successToastBody'),
        );
        void this.router.navigate(['/dashboard']);
      },
      error: (err: unknown) => {
        if (this.cohortId() !== cohortId) return;
        this.submitting.set(false);
        this.toast.error(
          this.i18n.t('surveys.respond.errorToastTitle'),
          surveyErrorMessage(err, this.i18n, 'surveys.respond.errorToastBody'),
        );
      },
    });
  }
}

/** The cohort a survey route names: `cohortId`, or the older `surveyId`; empty without either. */
function cohortIdOf(params: ParamMap): string {
  return params.get('cohortId') ?? params.get('surveyId') ?? '';
}
