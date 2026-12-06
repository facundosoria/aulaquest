import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { catchError, of } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericPageLoading,
  GenericSubtitle,
  GenericSwitch,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { describeCriterion } from '../../data-access/attempt-review';
import { ReviewAnswerLine } from '../../data-access/attempt-review.models';
import { TeacherContentQuestion } from '../../data-access/content-catalog.models';
import { gradeScaleOf } from '../../data-access/grade-scale';
import { QUIZ_RETURNS, quizReturnOf, quizReturnUrl } from '../../data-access/quiz-links';
import { TeacherContentViewService } from '../../data-access/teacher-content-view.service';
import {
  BreadcrumbService,
  PageCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';
import { readChallengeAuthoringContext } from '../../../utils/challenge-authoring-context.util';
import { errorCodeMessage } from '../../../../../core/http';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { TheoryQuestionViewComponent } from '../../ui/theory-question-view/theory-question-view.component';

/**
 * The professor's preview of a composed content (HU60 CA4): every question
 * rendered the same way the student will see it, with no correct answer
 * ever indicated.
 */
@Component({
  selector: 'app-quiz-preview-page',
  imports: [
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericPageLoading,
    GenericSubtitle,
    GenericSwitch,
    GenericTitle,
    TheoryQuestionViewComponent,
    TPipe,
  ],
  template: `
    <section class="preview-page">
      <header>
        <generic-title [level]="2">{{ 'myQuiz.preview.title' | t }}</generic-title>
        <generic-subtitle>
          {{ (showKey() ? 'myQuiz.preview.subtitleKey' : 'myQuiz.preview.subtitle') | t }}
        </generic-subtitle>
      </header>

      <!-- Off by default: the page is what the student sees. On, each question shows its key too. -->
      <generic-switch
        class="key-switch"
        [label]="'myQuiz.preview.keySwitch' | t"
        [checked]="showKey()"
        (checkedChange)="showKey.set($event)"
      />

      <generic-page-loading
        [title]="'myQuiz.preview.loading' | t"
        [level]="3"
        [loading]="content.isLoading()"
      />
      @if (content.isLoading()) {
        <!-- The page loading above covers the first load. -->
      } @else if (content.error()) {
        <generic-callout tone="danger" [title]="'myQuiz.preview.errorTitle' | t">
          <p>{{ loadError() }}</p>
          <generic-button variant="secondary" size="sm" (click)="content.reload()">
            {{ 'common.actions.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else if (content.value(); as loaded) {
        @if (loaded.questions.length === 0) {
          <generic-empty-state
            appearance="plain"
            [title]="'myQuiz.preview.emptyTitle' | t"
            [description]="'myQuiz.preview.empty' | t"
          />
        } @else {
          @if (drawNote(); as note) {
            <p class="draw-note">{{ note }}</p>
          }
          <div class="questions">
            @for (question of loaded.questions; track question.itemVersionId) {
              <app-theory-question-view
                [statement]="question.statement"
                [type]="question.type"
                [payload]="question.payload"
                [points]="question.points"
                [gradeScale]="gradeScale()"
              />
              @if (showKey()) {
                <div class="answer-key">
                  <strong>{{ 'myQuiz.preview.keyLabel' | t }}</strong>
                  @let key = keyLines(question);
                  @if (key.length > 0) {
                    <ul>
                      @for (answer of key; track $index) {
                        <li>
                          @if (answer.label) {
                            <span class="answer-key-part">{{ answer.label }}:</span>
                          }
                          {{ answer.text }}
                        </li>
                      }
                    </ul>
                  } @else {
                    <p class="answer-key-none">{{ 'myQuiz.preview.keyNone' | t }}</p>
                  }
                </div>
              }
            }
          </div>
        }
      }
    </section>
  `,
  styleUrls: ['./quiz-preview-page.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizPreviewPageComponent {
  private readonly service = inject(TeacherContentViewService);
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly courses = inject(CoursesService);
  private readonly entryContext = readChallengeAuthoringContext(this.route.snapshot.queryParamMap);
  private readonly crumbCourse = rxResource({
    params: () => this.entryContext.courseCohortId ?? undefined,
    stream: ({ params }) =>
      this.courses.getCohortById(params).pipe(catchError(() => of(undefined))),
  });

  /** The content to preview, bound from the `:contentId` route segment. */
  readonly contentId = input.required<string>();
  /** The quiz this version belongs to and the screen that linked here (`editor` or `history`). */
  readonly challengeId = input<string>();
  readonly from = input<string>();

  /** The previewed content, with its questions. */
  readonly content = this.service.content;
  readonly loadError = computed(() => {
    const failure = this.content.error();
    const cause = failure?.cause ?? failure;
    const key =
      httpStatusOf(cause) === 403
        ? 'myQuiz.preview.forbidden'
        : httpStatusOf(cause) === 404
          ? 'myQuiz.preview.notAvailable'
          : 'myQuiz.preview.errorDescription';
    return errorCodeMessage(cause, this.i18n) ?? this.i18n.t(key);
  });

  /** The scale the professor chose for the content (HU71); 100 until it loads. */
  readonly gradeScale = computed(() => gradeScaleOf(this.content.value()?.gradeScale));

  /** Whether each question shows its correct answer too; off until the professor turns it on. */
  readonly showKey = signal(false);

  /**
   * The correct answer of a question, read from its criterion as the professor's view sends it.
   * A type whose key the model does not read gives no lines, which the page shows as no key.
   * @param question the question of the preview
   * @returns the lines of its key, empty when there is none to show
   */
  keyLines(question: TeacherContentQuestion): ReviewAnswerLine[] {
    this.i18n.lang();
    return describeCriterion(question.type, question.criterion, question.payload, (key, params) =>
      this.i18n.t(key, params),
    );
  }

  /**
   * The draw of a question pool with one rule: each student gets K of the N questions, so the preview
   * says so. Null for a fixed quiz, or one with several draw groups.
   */
  readonly drawNote = computed(() => {
    this.i18n.lang();
    const loaded = this.content.value();
    const [rule] = loaded?.drawRules ?? [];
    if (!loaded || loaded.drawRules?.length !== 1 || !rule) return null;
    return this.i18n.t('myQuiz.preview.draw', {
      count: rule.drawCount,
      total: loaded.questions.length,
    });
  });

  constructor() {
    // Place-based trail: Mis cursos > <Course> [> Editar desafío] > <origin screen>.
    inject(BreadcrumbService).bindParentCrumb(() => {
      this.i18n.lang();
      const challengeId = this.challengeId();
      const target = quizReturnOf(this.from());
      if (!challengeId || !target) return null;
      const context = this.entryContext;
      const crumbs: PageCrumb[] = [];
      if (context.courseCohortId) {
        const course = this.crumbCourse.hasValue() ? this.crumbCourse.value() : undefined;
        crumbs.push({ label: this.i18n.t('navbar.items.courses'), path: '/courses' });
        if (course?.id === context.courseCohortId) {
          crumbs.push({
            label: cohortDisplayName(course),
            path: `/courses/${encodeURIComponent(context.courseCohortId)}/general`,
          });
        }
      }
      if (target === 'history' && context.returnTo === 'content' && context.returnUrl) {
        crumbs.push({
          label: this.i18n.t('challengeNodeCreate.editTitle'),
          path: context.returnUrl,
        });
      }
      crumbs.push({
        label: this.i18n.t(QUIZ_RETURNS[target].labelKey),
        path: quizReturnUrl(this.router, target, challengeId, context),
      });
      return crumbs;
    });
    effect(() => this.service.view(this.contentId()));
  }
}
