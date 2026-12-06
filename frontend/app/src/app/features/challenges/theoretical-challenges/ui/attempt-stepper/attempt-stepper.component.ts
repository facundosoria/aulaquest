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
  untracked,
  viewChild,
} from '@angular/core';

import { GenericButton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { GradeScale } from '../../data-access/grade-scale';
import { StudentQuestion } from '../../data-access/student-attempt.models';
import { TheoryQuestionAnswerComponent } from '../theory-question-answer/theory-question-answer.component';

/**
 * The classic attempt: ONE question at a time, with its position ("Pregunta 2 de 5"), the answer
 * area and a bar with three fixed places: "Anterior" on the left, "Siguiente" and "Entregar" on
 * the right. The buttons are disabled at the edges instead of disappearing, so nothing moves
 * (the answer area is the only part that scrolls). Presentational: the page owns the answers and
 * the position, and decides what each button does.
 */
@Component({
  selector: 'app-attempt-stepper',
  imports: [GenericButton, TPipe, TheoryQuestionAnswerComponent],
  template: `
    <section class="stepper">
      <!-- The focus lands here when the question changes, so the position is read out. -->
      <h2 #progressBox class="position" tabindex="-1">
        {{ 'theoretical.attempt.stepper.progress' | t: { current: position(), total: total() } }}
      </h2>

      <div #answerArea class="answer-area">
        @for (current of [question()]; track current.itemVersionId) {
          <app-theory-question-answer
            [itemVersionId]="current.itemVersionId"
            [index]="position()"
            [statement]="current.statement"
            [type]="current.type"
            [payload]="current.payload"
            [points]="current.points"
            [gradeScale]="gradeScale()"
            [disabled]="disabled()"
            [fillHeight]="true"
            [response]="response()"
            (responseChange)="responseChange.emit($event)"
          />
        }
      </div>

      <div class="bar">
        <generic-button
          class="slot-back"
          variant="ghost"
          [disabled]="!canGoBack()"
          (click)="goBack()"
        >
          <span class="arrow" aria-hidden="true">←</span>
          {{ 'theoretical.attempt.stepper.back' | t }}
        </generic-button>
        <!-- A failed save or delivery: in the bar's middle, so it never pushes the question. -->
        @if (notice(); as message) {
          <div class="notice">
            <p class="notice-text" role="alert" [attr.title]="message">{{ message }}</p>
            <!-- A save that failed for a passing reason can be sent again from here, not only by itself. -->
            @if (noticeRetryable()) {
              <generic-button
                variant="ghost"
                size="sm"
                [disabled]="noticeRetrying()"
                (click)="retry.emit()"
              >
                {{ 'common.actions.retry' | t }}
              </generic-button>
            }
          </div>
        }
        <!-- Same place for both: "Siguiente" until the last question, where "Entregar" takes over. -->
        @if (isLast()) {
          <generic-button
            class="slot-next slot-submit"
            [variant]="submitTone()"
            [disabled]="!canDeliver()"
            (click)="goDeliver()"
          >
            {{ 'theoretical.attempt.stepper.submit' | t }}
          </generic-button>
        } @else {
          <generic-button class="slot-next" variant="primary" (click)="goNext()">
            {{ 'theoretical.attempt.stepper.next' | t }}
            <span class="arrow" aria-hidden="true">→</span>
          </generic-button>
        }
      </div>
    </section>
  `,
  styleUrls: ['./attempt-stepper.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptStepperComponent {
  /** The question on screen. */
  readonly question = input.required<StudentQuestion>();

  /** Its position, from 1. */
  readonly position = input.required<number>();

  /** How many questions the attempt has. */
  readonly total = input.required<number>();

  /** What the student answered in it. */
  readonly response = input<unknown>();

  /** Whether the answer can no longer change (submitted, past the deadline, or fixed). */
  readonly disabled = input(false);

  /** Whether "Anterior" is enabled: only in the free navigation, after the first question. */
  readonly canGoBack = input(false);

  /** Whether "Entregar" is enabled: a sequential attempt only once the student reached the last question. */
  readonly canDeliver = input(true);
  /** Colour of «Entregar»: green for an attempt that counts, the primary one for the practice quiz. */
  readonly submitTone = input<'success' | 'primary'>('success');

  /** The scale the points show in (HU71). */
  readonly gradeScale = input<GradeScale>(100);

  /** A failed save or delivery, shown in the middle of the bar; null when there is none. */
  readonly notice = input<string | null>(null);

  /** Whether the notice is a save that can be sent again: it then offers "Reintentar". */
  readonly noticeRetryable = input(false);

  /** Whether that save is on its way again, so "Reintentar" waits. */
  readonly noticeRetrying = input(false);

  /** "Reintentar" of the notice. */
  readonly retry = output<void>();

  /** The student changed the answer. */
  readonly responseChange = output<unknown>();

  /** "Anterior". */
  readonly back = output<void>();

  /** "Siguiente". */
  readonly next = output<void>();

  /** "Entregar". */
  readonly deliver = output<void>();

  /** Whether this is the last question: "Siguiente" has nowhere to go. */
  readonly isLast = computed(() => this.position() >= this.total());

  private readonly progressBox = viewChild<ElementRef<HTMLElement>>('progressBox');
  private readonly answerArea = viewChild<ElementRef<HTMLElement>>('answerArea');
  private readonly injector = inject(Injector);
  private shown = false;

  constructor() {
    // Moving to another question takes the focus to its position, so a keyboard or screen reader
    // user lands on the new question instead of on a button that is gone. Not on the first one.
    effect(() => {
      this.position();
      untracked(() => {
        if (!this.shown) {
          this.shown = true;
          return;
        }
        afterNextRender(
          () => {
            // The scroll box is the same one for every question: the new one starts at its top.
            const area = this.answerArea()?.nativeElement;
            if (area) area.scrollTop = 0;
            this.progressBox()?.nativeElement.focus({ preventScroll: true });
          },
          { injector: this.injector },
        );
      });
    });
  }

  /** "Anterior": a disabled button never asks, even if the click reaches the host. */
  protected goBack(): void {
    if (this.canGoBack()) this.back.emit();
  }

  /** "Entregar": a disabled button never delivers, even if the click reaches the host. */
  protected goDeliver(): void {
    if (this.canDeliver()) this.deliver.emit();
  }

  /** "Siguiente": the last question has no next one. */
  protected goNext(): void {
    if (!this.isLast()) this.next.emit();
  }
}
